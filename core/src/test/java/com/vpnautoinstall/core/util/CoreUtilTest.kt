package com.vpnautoinstall.core.util

import com.vpnautoinstall.core.model.ServerRecord
import com.vpnautoinstall.core.model.VpnProtocol
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class CoreUtilTest {
    @Test fun authoritiesBracketOnlyIpv6ExactlyOnce() {
        assertEquals("example.org:443", HostPort.format("example.org", 443))
        assertEquals("192.0.2.1:22", HostPort.format("192.0.2.1", 22))
        for (host in listOf("2001:db8::1", "[2001:db8::1]", "[[2001:db8::1]]")) {
            assertEquals("[2001:db8::1]", HostPort.bracketIpv6(host))
            assertEquals("[2001:db8::1]:8443", HostPort.format(host, 8443))
        }
        val server = ServerRecord(name = "ssh", host = "::1", sshPort = 2222)
        assertEquals("[::1]:2222", server.displayHost)
        assertEquals("::1", server.host)
    }

    @Test fun labelsCoverAllProtocolsAndPreserveUnknownIds() {
        assertEquals(listOf("Hysteria 2", "VLESS REALITY", "NaiveProxy"), VpnProtocol.entries.map { it.displayLabel })
        VpnProtocol.entries.forEach { assertEquals(it.displayLabel, protocolLabel(it.id)) }
        assertEquals("SSH", protocolLabel("SSH"))
        assertEquals("custom", protocolLabel("custom"))
    }

    @Test fun ordinaryFailuresAreCapturedButCancellationEscapesUnchanged() {
        assertEquals(42, runCatchingNonCancellation { 42 }.getOrThrow())
        val failure = IllegalStateException("failure")
        assertSame(failure, runCatchingNonCancellation { throw failure }.exceptionOrNull())
        val cancelled = CancellationException("cancelled")
        val thrown = assertThrows(CancellationException::class.java) {
            runCatchingNonCancellation { throw cancelled }
        }
        assertSame(cancelled, thrown)
    }
}
