package com.vpnautoinstall.app.ui.util

import java.text.Collator
import java.util.Locale

internal object HostFilter {
    fun matches(query: String, vararg fields: String): Boolean {
        val term = query.trim()
        return term.isEmpty() || fields.any { it.contains(term, ignoreCase = true) }
    }

    fun <T> byName(hosts: List<T>, ascending: Boolean = true, name: (T) -> String): List<T> {
        val alphabet = Collator.getInstance(Locale.forLanguageTag("ru")).apply { strength = Collator.SECONDARY }
        val order = Comparator<T> { a, b -> alphabet.compare(name(a), name(b)) }
        return hosts.sortedWith(if (ascending) order else order.reversed())
    }
}
