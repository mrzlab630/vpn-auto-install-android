package com.vpnautoinstall.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppToastStateTest {
    @Test
    fun removesOnlyFinalPeriodsFromToastCopy() {
        val state = AppToastState()
        state.show("Ошибка. Повторите попытку.", ToastTone.ERROR)
        assertEquals("Ошибка. Повторите попытку", state.current?.text)
        state.show("Профиль 1.2…")
        assertEquals("Профиль 1.2…", state.current?.text)
    }

    @Test
    fun showReplacesCurrentAndIgnoresStaleTimeout() {
        val state = AppToastState()
        state.show("First")
        val first = checkNotNull(state.current)
        assertEquals(ToastTone.INFO, first.tone)

        state.show("Second", ToastTone.OK)
        val second = checkNotNull(state.current)
        assertTrue(second.id > first.id)
        assertEquals("Second", second.text)
        assertEquals(ToastTone.OK, second.tone)

        state.dismiss(first.id)
        assertEquals(second, state.current)
        state.dismiss(second.id)
        assertNull(state.current)
    }

    @Test
    fun repeatedMessagesGetFreshIdsEvenAfterDismiss() {
        val state = AppToastState()
        state.show("Retry", ToastTone.ERROR)
        val first = checkNotNull(state.current)
        state.show("Retry", ToastTone.ERROR)
        val second = checkNotNull(state.current)
        assertTrue(second.id > first.id)

        state.dismiss()
        assertNull(state.current)
        state.show("Retry", ToastTone.ERROR)
        assertTrue(checkNotNull(state.current).id > second.id)
    }
}
