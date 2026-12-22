package com.vpnautoinstall.core.net

import com.vpnautoinstall.core.model.ProxyConfig
import com.vpnautoinstall.core.model.ProxyType
import com.vpnautoinstall.core.model.SecretString
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyTunnelTest {
    private val banner = "SSH-2.0-example\r\n".encodeToByteArray()

    private fun exchange(
        type: ProxyType,
        server: (DataInputStream, OutputStream) -> Unit,
        client: (ProxyConfig) -> Unit,
    ) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            listener.soTimeout = 4000
            val task = FutureTask {
                listener.accept().use { socket ->
                    socket.soTimeout = 4000
                    server(DataInputStream(socket.getInputStream()), socket.getOutputStream())
                }
            }
            thread(isDaemon = true) { task.run() }
            client(ProxyConfig(type, "127.0.0.1", listener.localPort))
            task.get(5, TimeUnit.SECONDS)
        }
    }

    private fun Socket.checkBanner() {
        soTimeout = 2000
        assertArrayEquals(banner, ByteArray(banner.size).also { DataInputStream(getInputStream()).readFully(it) })
    }

    private fun DataInputStream.expect(vararg bytes: Int) {
        bytes.forEach { assertEquals(it, readUnsignedByte()) }
    }

    private fun DataInputStream.header(): String = buildString {
        while (!endsWith("\r\n\r\n")) append(readUnsignedByte().toChar())
    }

    @Test fun httpConnectSendsExactBasicHeaderAndPreservesBanner() {
        val token = Base64.getEncoder().encodeToString("alice:проверка".encodeToByteArray())
        exchange(ProxyType.HTTP, { input, out ->
            assertEquals(
                "CONNECT [2001:db8::1]:22 HTTP/1.1\r\nHost: [2001:db8::1]:22\r\n" +
                    "Proxy-Authorization: Basic $token\r\n\r\n",
                input.header(),
            )
            out.write("HTTP/1.1 200 OK\r\nX-Test: yes\r\n\r\n".encodeToByteArray() + banner)
        }) { cfg ->
            val config = cfg.copy(username = "alice", password = SecretString("проверка"))
            ProxyTunnel.openTunnel(config, "2001:db8::1", 22).use { it.checkBanner() }
        }
    }

    @Test fun socketFactorySupportsDelayedConnectAndExactHeaderLimit() {
        exchange(ProxyType.HTTP, { input, out ->
            assertEquals("CONNECT api.example:443 HTTP/1.1\r\nHost: api.example:443\r\n\r\n", input.header())
            val header = "HTTP/1.0 200 OK\r\nX-Fill: ".padEnd(16380, 'a') + "\r\n\r\n"
            out.write(header.encodeToByteArray() + banner)
        }) { config ->
            ProxyTunnel.asSocketFactory(config).createSocket().use {
                it.soTimeout = 3000
                it.connect(InetSocketAddress.createUnresolved("api.example", 443), 2000)
                assertEquals(3000, it.soTimeout)
                it.checkBanner()
            }
        }
    }

    @Test fun httpRejects407OtherErrorsMalformedAndOversizeWithoutEchoingTheServer() {
        for (status in listOf("407", "403", "2000", "200")) {
            exchange(ProxyType.HTTP, { input, out ->
                input.header()
                val response = "HTTP/1.1 $status PRIVATE\r\nX: PRIVATE"
                val padded = if (status == "200") response.padEnd(16381, 'z') else response
                out.write("$padded\r\n\r\nPRIVATE".encodeToByteArray())
            }) { config ->
                val error = assertThrows(ProxyException::class.java) {
                    ProxyTunnel.openTunnel(config, "api.example", 443)
                }
                assertFalse(error.stackTraceToString().contains("PRIVATE"))
                if (status == "407" || status == "403") assertTrue(error.message!!.contains(status))
            }
        }
    }

    @Test fun socks5hUsesIdnaWithoutDnsAndRfc1929Credentials() {
        exchange(ProxyType.SOCKS5H, { input, out ->
            input.expect(5, 1, 2)
            out.write(byteArrayOf(5, 2))
            input.expect(1, 3, 98, 111, 98, 2, 112, 119)
            out.write(byteArrayOf(1, 0))
            val host = "xn--e1afmkfd.invalid".encodeToByteArray()
            input.expect(5, 1, 0, 3, host.size)
            assertArrayEquals(host, ByteArray(host.size).also(input::readFully))
            input.expect(1, 187)
            out.write(byteArrayOf(5, 0, 0, 3, 2, 97, 98, 0, 22) + banner)
        }) { cfg ->
            val proxy = ProxyTunnel.asJschProxy(cfg.copy(username = "bob", password = SecretString("pw")))
            try {
                proxy.connect(null, "пример.invalid", 443, 2000)
                proxy.socket.checkBanner()
            } finally {
                proxy.close()
            }
        }
    }

    @Test fun socks5SendsNumericAddressAndDrainsExactBindAddress() {
        for ((target, type) in listOf("127.0.0.1" to 1, "2001:db8::1" to 4, "localhost" to 0)) {
            val ip = InetAddress.getByName(target).address
            exchange(ProxyType.SOCKS5, { input, out ->
                input.expect(5, 1, 0)
                out.write(byteArrayOf(5, 0))
                val atyp = if (type != 0) type else if (ip.size == 4) 1 else 4
                input.expect(5, 1, 0, atyp)
                assertArrayEquals(ip, ByteArray(ip.size).also(input::readFully))
                input.expect(255, 255)
                out.write(byteArrayOf(5, 0, 0, atyp.toByte()) + ip + byteArrayOf(0, 1) + banner)
            }) { config ->
                ProxyTunnel.openTunnel(config, target, 65535).use { it.checkBanner() }
            }
        }
    }

    @Test fun socks5hUsesAnIpLiteralWithoutNameEncodingAndSurfacesFailureCode() {
        exchange(ProxyType.SOCKS5H, { input, out ->
            input.expect(5, 1, 0)
            out.write(byteArrayOf(5, 0))
            input.expect(5, 1, 0, 1, 192, 0, 2, 1, 0, 22)
            out.write(byteArrayOf(5, 5, 0, 1) + ByteArray(6))
        }) { config ->
            val error = assertThrows(ProxyException::class.java) {
                ProxyTunnel.openTunnel(config, "192.0.2.1", 22)
            }
            assertTrue(error.message!!.contains("код 5"))
        }
    }

    @Test fun rejectsDowngradeAndBadPassword() {
        for (method in listOf(0, 2, 255)) {
            exchange(ProxyType.SOCKS5, { input, out ->
                input.expect(5, 1, 2)
                out.write(byteArrayOf(5, method.toByte()))
                if (method == 2) {
                    input.expect(1, 1, 117, 1, 112)
                    out.write(byteArrayOf(1, 1))
                }
            }) { config ->
                assertThrows(ProxyException::class.java) {
                    ProxyTunnel.openTunnel(config.copy(username = "u", password = SecretString("p")), "localhost", 22)
                }
            }
        }
    }
}
