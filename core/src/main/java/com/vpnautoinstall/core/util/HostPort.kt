package com.vpnautoinstall.core.util

/** Formats a host already validated by its caller; never resolves it. */
object HostPort {
    fun bracketIpv6(host: String): String {
        if (':' !in host) return host
        return "[${host.trim('[', ']')}]"
    }

    fun format(host: String, port: Int): String = "${bracketIpv6(host)}:$port"
}
