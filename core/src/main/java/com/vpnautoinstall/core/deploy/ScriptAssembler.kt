package com.vpnautoinstall.core.deploy

import com.vpnautoinstall.core.model.VpnProtocol
import java.security.MessageDigest

fun interface ScriptSource {
    fun read(name: String): ByteArray
}

class ScriptAssembler(private val source: ScriptSource) {
    fun verifyChecksums() {
        for ((name, hash) in EXPECTED_SHA256) {
            val actual = MessageDigest.getInstance("SHA-256").digest(source.read(name))
            check(actual.joinToString("") { "%02x".format(it) } == hash) {
                "Контрольная сумма $name не совпадает."
            }
        }
    }

    private fun read(name: String) = source.read(name)
        .decodeToString(throwOnInvalidSequence = true).replace("\r\n", "\n")

    fun assembleInstaller(protocol: VpnProtocol): ByteArray {
        val template = read(protocol.installer)
        val marker = template.indexOf(MARKER)
        require(marker >= 0 && marker == template.lastIndexOf(MARKER) &&
            (marker == 0 || template[marker - 1] == '\n')) { "Неверная метка общего кода." }
        val common = read("remote_common.sh").substringAfter("\n\n", "")
        require(common.isNotBlank()) { "Нет общего кода установки." }
        return checked(template.replace(MARKER, common))
    }

    fun assembleDetector(): ByteArray {
        val detector = read("remote_detect.sh").trimEnd('\n')
        return checked("{\n$detector\n} </dev/null\n")
    }

    private fun checked(script: String): ByteArray {
        require(script.lineSequence().map { it.trimStart() }.none {
            // In the pinned [[ ... ]] identity checks, "." is the left operand of -ef.
            val commands = it.removePrefix("[[ ! -L \$dir && . -ef \$dir && ")
            !it.startsWith('#') && FORBIDDEN.containsMatchIn(commands)
        }) { "В сценарии найдена запрещённая команда." }
        return script.encodeToByteArray()
    }

    companion object {
        private const val MARKER = "# ___HY2_COMMON___\n"
        private val FORBIDDEN = Regex("""(?:^|[;&|]\s*)(?:source\s+|\.\s+|eval\s+)""")
        val EXPECTED_SHA256 = mapOf(
            "remote_common.sh" to "66e1a0e8dad58f4aec3387128a1395861ce81785c7b069adb33debe6e3f7498a",
            "remote_detect.sh" to "886af7ac3a106dbabd1d7b04b74c29469cdb17a82cee56893f178b2d27460a02",
            "remote_install_naive.sh" to "693ceb87212f224ceb61269ce43a0dce536c2f0acf75b38759f2505b70c1c97f",
            "remote_install.sh" to "450ab47ac07c9b6ebd55cead909cdbc707562f5f542a17ba1d82dd0e10359772",
            "remote_install_xray.sh" to "1049a8f9c247e6b83b486078fc4ec077cbf45e8973f4139c82a45ded7a25554e",
        )
    }
}
