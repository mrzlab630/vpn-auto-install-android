package com.vpnautoinstall.app.ui.vultr

import com.vpnautoinstall.app.ui.components.AppToastState
import com.vpnautoinstall.core.model.VultrInstance
import org.junit.Assert.*
import org.junit.Test

class VultrSessionStateTest {
    private val first = InstanceKey("account", "one")
    private val second = InstanceKey("account", "two")
    private val other = InstanceKey("other", "one")

    @Test fun lateRecoveryCannotNotifyAnotherInspectorOrAReopenedVisit() {
        val toast = AppToastState()
        val previous = InspectorNotices(first, toast)
        previous.show(second, "wrong instance")
        previous.show(other, "wrong account")
        assertNull(toast.current)
        previous.show(first, "saved")
        assertEquals("saved", toast.current?.text)
        previous.close()
        assertNull(toast.current)

        val reopened = InspectorNotices(first, toast)
        reopened.show(first, "new")
        previous.show(first, "late")
        assertEquals("new", toast.current?.text)
        toast.show("unrelated")
        reopened.close()
        assertEquals("unrelated", toast.current?.text)
    }

    @Test fun successfulInventoryPrunesOnlyMissingIdsInThatAccount() {
        val flags = mutableMapOf(first to "A", second to "B", other to "C")
        flags.pruneFlags("account", listOf(VultrInstance("two", "test", "ams", "plan", "active")))
        assertEquals(mapOf(second to "B", other to "C"), flags)
        flags.pruneFlags("account", emptyList())
        assertEquals(mapOf(other to "C"), flags)
    }

    @Test fun explicitRetryBypassesCachedListsAndPriorErrors() {
        for (cached in listOf(false, true)) {
            for (failed in listOf(false, true)) {
                assertTrue(shouldRequestInstances(true, cached, failed))
                assertEquals(!cached && !failed, shouldRequestInstances(false, cached, failed))
            }
        }
    }
}
