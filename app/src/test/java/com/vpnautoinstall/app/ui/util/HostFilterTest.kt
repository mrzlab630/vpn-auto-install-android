package com.vpnautoinstall.app.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostFilterTest {
    @Test fun caseInsensitiveTrimmedQuerySearchesEveryField() {
        val fields = arrayOf("Москва", "2001:db8::1", "VLESS REALITY", "ams")
        for (query in listOf("  ", " МОСК ", "db8", "Reality", "AMS")) {
            assertTrue(HostFilter.matches(query, *fields))
        }
        assertFalse(HostFilter.matches("Москва-2", *fields))
    }

    @Test fun namesSortInRussianOrderInBothDirectionsWithoutChangingInput() {
        val names = listOf("Ярославль", "ёж", "антон", "Жуков", "Борис")
        val sorted = listOf("антон", "Борис", "ёж", "Жуков", "Ярославль")
        assertEquals(sorted, HostFilter.byName(names) { it })
        assertEquals(sorted.reversed(), HostFilter.byName(names, ascending = false) { it })
        assertEquals("Ярославль", names.first())
        assertEquals(listOf("а", "А"), HostFilter.byName(listOf("а", "А")) { it })
    }
}
