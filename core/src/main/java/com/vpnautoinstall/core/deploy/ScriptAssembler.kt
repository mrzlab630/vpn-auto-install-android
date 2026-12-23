package com.vpnautoinstall.core.deploy

import com.vpnautoinstall.core.config.CoreConfig.Scripts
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
        val EXPECTED_SHA256 = Scripts.EXPECTED_SHA256
    }
}
