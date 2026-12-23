package com.vpnautoinstall.app.ui.vultr

import org.junit.Assert.*
import org.junit.Test

class VpsDestroyGuardTest {
    @Test fun onlyExactNonblankHostnameIsAccepted() {
        assertTrue(VpsDestroyGuard.canExecute("My-VPS", "My-VPS", "id", "id", true))
        for (typed in listOf("", " ", "my-vps", " My-VPS", "My-VPS ")) {
            assertFalse(VpsDestroyGuard.canExecute(typed, "My-VPS", "id", "id", true))
        }
        assertFalse(VpsDestroyGuard.canExecute(" ", " ", "id", "id", true))
    }

    @Test fun requiresLiveSelectionAndUnlockedVault() {
        for (selection in listOf(null, "old", "ID", "id ")) {
            assertFalse(VpsDestroyGuard.canExecute("host", "host", "id", selection, true))
        }
        assertFalse(VpsDestroyGuard.canExecute("host", "host", " ", " ", true))
        assertFalse(VpsDestroyGuard.canExecute("host", "host", "id", "id", false))
    }
}
