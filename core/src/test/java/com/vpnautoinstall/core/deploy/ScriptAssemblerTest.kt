package com.vpnautoinstall.core.deploy

import com.vpnautoinstall.core.model.VpnProtocol
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

internal val assetScripts = ScriptSource { name -> File("../app/src/main/assets/scripts", name).readBytes() }

class ScriptAssemblerTest {
    private val scripts = ScriptAssembler(assetScripts)

    @Test fun allFiveRawAssetsMatchPinnedDigests() {
        assertEquals(
            setOf("remote_common.sh", "remote_detect.sh", "remote_install.sh", "remote_install_xray.sh",
                "remote_install_naive.sh"),
            ScriptAssembler.EXPECTED_SHA256.keys,
        )
        scripts.verifyChecksums()
        ScriptAssembler.EXPECTED_SHA256.keys.forEach { modified ->
            val changed = ScriptAssembler { name ->
                assetScripts.read(name).also { if (name == modified) it[0] = 0 }
            }
            assertThrows(IllegalStateException::class.java) { changed.verifyChecksums() }
        }
    }

    @Test fun installersInlineOnlyTheBodyAndKeepTheOriginalBytes() {
        val common = assetScripts.read("remote_common.sh").decodeToString().substringAfter("\n\n")
        val crlf = ScriptAssembler { name ->
            assetScripts.read(name).decodeToString().replace("\n", "\r\n").encodeToByteArray()
        }
        VpnProtocol.entries.forEach { protocol ->
            val actual = scripts.assembleInstaller(protocol)
            val original = assetScripts.read(protocol.installer).decodeToString()
            assertArrayEquals(original.replace("# ___HY2_COMMON___\n", common).encodeToByteArray(), actual)
            assertArrayEquals(actual, crlf.assembleInstaller(protocol))
            assertTrue("prepare_staging ${protocol.installer}" in actual.decodeToString())
            assertFalse("___HY2_COMMON___" in actual.decodeToString())
            assertFalse("Inlined by ssh" in actual.decodeToString())
        }
    }

    @Test fun detectorIsOneGroupWithClosedStandardInput() {
        val detector = assetScripts.read("remote_detect.sh").decodeToString().trimEnd('\n')
        assertEquals("{\n$detector\n} </dev/null\n", scripts.assembleDetector().decodeToString())
    }

    @Test fun refusesMissingRepeatedOrInlineMarker() {
        val marker = "# ___HY2_COMMON___\n"
        for (bad in listOf("echo test\n", marker + marker, "echo $marker")) {
            val assembler = ScriptAssembler { name ->
                if (name == "remote_install.sh") bad.encodeToByteArray() else assetScripts.read(name)
            }
            assertThrows(IllegalArgumentException::class.java) { assembler.assembleInstaller(VpnProtocol.HYSTERIA2) }
        }
    }

    @Test fun guardsAllInputsButNotCommentsOrSubstrings() {
        for (injection in listOf(" source bad", ". /tmp/bad", "eval bad", "true; eval bad", "true && . bad",
            "x | source bad", "false || eval\tbad")) {
            for (file in listOf("remote_common.sh", "remote_install_xray.sh", "remote_detect.sh")) {
                val assembler = ScriptAssembler { name ->
                    if (name == file) assetScripts.read(name) + "\n$injection\n".encodeToByteArray()
                    else assetScripts.read(name)
                }
                assertThrows(IllegalArgumentException::class.java) {
                    if (file == "remote_detect.sh") assembler.assembleDetector()
                    else assembler.assembleInstaller(VpnProtocol.VLESS_REALITY)
                }
            }
        }
        ScriptAssembler { "# source ok; eval example\nreevaluate data\n".encodeToByteArray() }.assembleDetector()
    }
}
