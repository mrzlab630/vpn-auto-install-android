package com.vpnautoinstall.core.ssh

import org.junit.Assert.*
import org.junit.Test

class SshSessionFactoryTest {
    @Test fun authOrderAndAndroidLightweightBindings() {
        assertEquals("password,keyboard-interactive", preferredAuthentications(false))
        assertEquals("publickey,password,keyboard-interactive", preferredAuthentications(true))
        assertEquals(setOf("xdh", "ssh-ed25519", "ssh-ed448", "keypairgen.eddsa"), BC_ALGORITHMS.keys)
        BC_ALGORITHMS.values.forEach {
            assertTrue(it.startsWith("com.jcraft.jsch.bc."))
            Class.forName(it).getDeclaredConstructor().newInstance()
        }
    }

    @Test fun singleHiddenPromptSharesOneAttemptWithPassword() {
        val ui = OneShotKeyboardInteractive("test-input")
        assertFalse(ui.toString().contains("test-input"))
        assertFalse(ui.promptYesNo(""))
        assertFalse(ui.promptPassword(""))
        assertFalse(ui.promptPassphrase(""))
        assertNull(ui.getPassphrase())
        assertNull(ui.promptKeyboardInteractive("", "", "", arrayOf("one", "two"), booleanArrayOf(false, false)))
        assertNull(ui.promptKeyboardInteractive("", "", "", arrayOf("echo"), booleanArrayOf(true)))
        assertEquals("test-input", ui.promptKeyboardInteractive("", "", "", arrayOf("PAM"), booleanArrayOf(false))?.single())
        assertNull(ui.getPassword())
        assertNull(ui.promptKeyboardInteractive("", "", "", arrayOf("PAM"), booleanArrayOf(false)))
        val second = OneShotKeyboardInteractive("second")
        assertEquals("second", second.getPassword())
        assertNull(second.promptKeyboardInteractive("", "", "", arrayOf("PAM"), booleanArrayOf(false)))
        assertNull(OneShotKeyboardInteractive(null).getPassword())
    }
}
