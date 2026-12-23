package com.vpnautoinstall.core.ssh

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpException
import com.vpnautoinstall.core.config.CoreConfig.Ssh
import com.vpnautoinstall.core.deploy.DeployAction
import com.vpnautoinstall.core.deploy.DeployPlan
import com.vpnautoinstall.core.deploy.InstallBundle
import com.vpnautoinstall.core.model.DeployResult
import com.vpnautoinstall.core.model.ServerRecord
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Timer
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.concurrent.schedule

object SshExecutor {
    private const val DIRECTORY_MODE = 0x1c0 // 0700
    private const val FILE_MODE = 0x180 // 0600

    fun executePlan(
        factory: SshSessionFactory,
        endpoint: ServerRecord,
        plan: DeployPlan,
        onLog: (String) -> Unit = {},
    ): DeployResult {
        plan.donor?.check(endpoint.proxy)
        val session = factory.connect(endpoint)
        try {
            val root = endpoint.sshUser == "root"
            val output = RemoteOutput.forDeployment(endpoint, plan.protocol, plan.bundle, onLog)
            fun run(dir: String?) = execute(
                session, endpoint, plan.command(root, dir), output::onLine,
                plan.stdinBytes(root), plan.isInstall, plan.maxBytes,
            )
            val code = if (plan.bundle == null) run(null)
            else uploadBundle(session, plan.bundle, plan.scriptBytes, root) { run(it) }
            return when (plan.action) {
                DeployAction.DETECT -> output.toDetectionReport(code)
                DeployAction.STATUS -> output.toVpnStatus(code)
                else -> output.toRemoteResult(code, requireRemoved = plan.action == DeployAction.UNINSTALL)
            }
        } finally {
            session.disconnect()
        }
    }

    fun <T> uploadBundle(
        session: Session,
        bundle: InstallBundle,
        scriptBytes: ByteArray,
        isRoot: Boolean,
        block: (remoteDir: String) -> T,
    ): T {
        val dir = "/tmp/hy2-autoinstall-${UUID.randomUUID().toString().replace("-", "")}"
        val sftp = try {
            session.openChannel("sftp") as ChannelSftp
        } catch (e: JSchException) {
            throw sshError(e)
        }
        var created = false
        var owner: Int? = null
        val uploaded = mutableListOf<String>()
        try {
            try {
                sftp.connect(Ssh.CONNECT_TIMEOUT_MS)
                sftp.mkdir(dir)
                created = true
                val initial = sftp.lstat(dir)
                if (initial.isLink || !initial.isDir ||
                    initial.flags and SftpATTRS.SSH_FILEXFER_ATTR_UIDGID == 0 ||
                    (isRoot && initial.getUId() != 0)) unsafeUpload()
                owner = initial.getUId()
                sftp.chmod(DIRECTORY_MODE, dir)
                val attrs = sftp.lstat(dir)
                if (attrs.isLink || !attrs.isDir || attrs.getUId() != initial.getUId() ||
                    attrs.flags and SftpATTRS.SSH_FILEXFER_ATTR_UIDGID == 0 ||
                    attrs.permissions and 0xfff != DIRECTORY_MODE ||
                    sftp.ls(dir).any { it.filename != "." && it.filename != ".." }) unsafeUpload()

                fun upload(name: String, contents: ByteArray) {
                    val path = "$dir/$name"
                    uploaded.add(path) // remove even a partially written file
                    sftp.put(contents.inputStream(), path)
                    sftp.chmod(FILE_MODE, path)
                    val file = sftp.lstat(path)
                    if (file.isLink || !file.isReg || file.getUId() != attrs.getUId() ||
                        file.flags and SftpATTRS.SSH_FILEXFER_ATTR_UIDGID == 0 ||
                        file.permissions and 0xfff != FILE_MODE) unsafeUpload()
                }
                upload(bundle.protocol.installer, scriptBytes)
                upload("install.env", bundle.env.encodeToByteArray())
                val config = bundle.config.reveal().encodeToByteArray()
                try {
                    upload(bundle.configName, config)
                } finally {
                    config.fill(0)
                }
                bundle.indexHtml?.let { upload("index.html", it.encodeToByteArray()) }
            } catch (_: SftpException) {
                throw InstallError("upload", "Не удалось подготовить файлы на сервере через SFTP.")
            } catch (e: JSchException) {
                throw sshError(e)
            }
            return block(dir)
        } finally {
            // The EXIT trap usually removed it. A different user might have reused its /tmp name.
            if (created && uploaded.isEmpty()) {
                runCatching { sftp.rmdir(dir) }
            } else if (created) {
                val current = runCatching { sftp.lstat(dir) }.getOrNull()
                if (current != null && current.isDir && !current.isLink && current.getUId() == owner &&
                    current.flags and SftpATTRS.SSH_FILEXFER_ATTR_UIDGID != 0) {
                    uploaded.forEach { path -> runCatching { sftp.rm(path) } }
                    runCatching { sftp.rmdir(dir) }
                }
            }
            sftp.disconnect()
        }
    }

    private fun unsafeUpload(): Nothing = throw InstallError("upload", "Небезопасный каталог или файл установки.")

    fun execute(
        session: Session,
        endpoint: ServerRecord,
        command: String,
        onLine: (String) -> Unit,
        stdinBytes: ByteArray = ByteArray(0),
        isInstall: Boolean = false,
        maxBytes: Int? = null,
    ): Int {
        val root = endpoint.sshUser == "root"
        val timeoutMs = if (isInstall) Ssh.INSTALL_TIMEOUT_MS else Ssh.ACTION_TIMEOUT_MS
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        require(maxBytes == null || maxBytes >= 0)
        var remaining = if (command.endsWith(" --detect")) {
            minOf(maxBytes ?: Ssh.DETECT_OUTPUT_CAP_BYTES, Ssh.DETECT_OUTPUT_CAP_BYTES)
        } else maxBytes
        val timer = Timer("ssh-command-timeout", true)

        fun attempt(interactive: Boolean): Int? {
            val channel = session.openChannel("exec") as ChannelExec
            val timeout = timer.schedule(remainingMillis(deadline)) { channel.disconnect() }
            try {
                val sudo = if (interactive) "sudo -S -p '\n${Ssh.SUDO_PROMPT_MARKER}\n'" else "sudo -n"
                val wrapper = """bash -c 'echo; echo ${Ssh.SUDO_READY_MARKER}; exec "$@"' --"""
                val remote = if (root) command else "$sudo -- $wrapper $command"
                // sudo writes the prompt to stderr; preserve ordering with stdout on one pipe.
                channel.setCommand("$remote 2>&1")
                val input = channel.inputStream
                val stdin = channel.outputStream
                channel.connect(minOf(Ssh.CONNECT_TIMEOUT_MS.toLong(), remainingMillis(deadline)).toInt())
                var ready = root
                var prompted = false
                fun sendInput() {
                    stdin.use { it.write(stdinBytes) }
                }
                if (root) sendInput()
                val line = ByteArrayOutputStream()
                fun emit() {
                    val text = line.toString("UTF-8").trimEnd('\r')
                    line.reset()
                    when {
                        ready -> onLine(text)
                        text == Ssh.SUDO_READY_MARKER -> {
                            ready = true
                            sendInput()
                        }
                        interactive && text == Ssh.SUDO_PROMPT_MARKER -> {
                            val password = endpoint.sshPassword?.reveal()
                            if (prompted || password.isNullOrEmpty() || '\n' in password || '\r' in password) {
                                throw InstallError("sudo", "Нужен корректный пароль sudo или доступ без пароля.")
                            }
                            prompted = true
                            val bytes = password.encodeToByteArray()
                            try {
                                stdin.write(bytes)
                                stdin.write(10)
                                stdin.flush()
                            } finally {
                                bytes.fill(0)
                            }
                        }
                    }
                }
                val buffer = ByteArray(4096)
                while (true) {
                    remainingMillis(deadline)
                    val request = remaining?.let { minOf(buffer.size - 1, it) + 1 } ?: buffer.size
                    val count = input.read(buffer, 0, request)
                    if (count < 0) break
                    remaining?.let {
                        if (count > it) throw InstallError("detect", "Слишком большой ответ сервера.")
                        remaining = it - count
                    }
                    for (i in 0 until count) {
                        if (buffer[i] == 10.toByte()) emit()
                        else {
                            if (line.size() >= 65536) throw InstallError("ssh", "Слишком длинная строка ответа.")
                            line.write(buffer[i].toInt())
                        }
                    }
                }
                if (line.size() != 0) emit()
                while (!channel.isClosed) {
                    remainingMillis(deadline)
                    Thread.sleep(10)
                }
                remainingMillis(deadline)
                if (ready) return channel.exitStatus
                // Only retry before READY. A failing installer must never be executed twice.
                if (!interactive && channel.exitStatus > 0) return null
                throw InstallError("sudo", "Не удалось получить права root через sudo.")
            } finally {
                timeout.cancel()
                channel.disconnect()
            }
        }

        try {
            return attempt(false) ?: checkNotNull(attempt(true))
        } catch (e: JSchException) {
            remainingMillis(deadline)
            throw sshError(e)
        } catch (e: IOException) {
            remainingMillis(deadline)
            throw sshError(e)
        } finally {
            timer.cancel()
        }
    }

    private fun remainingMillis(deadline: Long): Long {
        val nanos = deadline - System.nanoTime()
        if (nanos <= 0) throw InstallError("ssh", "Истекло время выполнения команды SSH.")
        return TimeUnit.NANOSECONDS.toMillis(nanos - 1) + 1
    }
}
