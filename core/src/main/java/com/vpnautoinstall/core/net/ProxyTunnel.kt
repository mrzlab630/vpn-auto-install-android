package com.vpnautoinstall.core.net

import com.jcraft.jsch.Proxy
import com.vpnautoinstall.core.config.CoreConfig.Ssh
import com.vpnautoinstall.core.model.ProxyConfig
import com.vpnautoinstall.core.model.ProxyType
import com.vpnautoinstall.core.util.HostPort
import java.io.IOException
import java.io.InputStream
import java.net.IDN
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.util.Base64
import javax.net.SocketFactory

class ProxyException(message: String) : IOException(message)

object ProxyTunnel {
    private const val HEADER_LIMIT = 16 * 1024
    private val statusLine = Regex("""HTTP/1\.[01] ([0-9]{3})(?: .*)?""")

    fun openTunnel(
        config: ProxyConfig,
        targetHost: String,
        targetPort: Int,
        timeoutMs: Int = Ssh.CONNECT_TIMEOUT_MS,
    ): Socket = TunnelSocket(config, timeoutMs).apply {
        connect(InetSocketAddress.createUnresolved(targetHost, checkedPort(targetPort)))
    }

    /** OkHttp creates an unconnected socket and calls connect(address, timeout) later. */
    fun asSocketFactory(config: ProxyConfig, timeoutMs: Int = Ssh.CONNECT_TIMEOUT_MS): SocketFactory =
        object : SocketFactory() {
            override fun createSocket(): Socket = TunnelSocket(config, timeoutMs)

            override fun createSocket(host: String, port: Int) = openTunnel(config, host, port, timeoutMs)

            override fun createSocket(host: InetAddress, port: Int) =
                createSocket(host.hostAddress!!, port)

            override fun createSocket(host: String, port: Int, local: InetAddress?, localPort: Int): Socket =
                createSocket().apply {
                    try {
                        bind(InetSocketAddress(local, localPort))
                        connect(InetSocketAddress.createUnresolved(host, checkedPort(port)))
                    } catch (e: Exception) {
                        close()
                        throw e
                    }
                }

            override fun createSocket(host: InetAddress, port: Int, local: InetAddress?, localPort: Int) =
                createSocket(host.hostAddress!!, port, local, localPort)
        }

    fun asJschProxy(config: ProxyConfig, timeoutMs: Int = Ssh.CONNECT_TIMEOUT_MS): Proxy = object : Proxy {
        private var tunnel: Socket? = null

        override fun connect(factory: com.jcraft.jsch.SocketFactory?, host: String, port: Int, timeout: Int) {
            close()
            tunnel = openTunnel(config, host, port, timeout.takeIf { it > 0 } ?: timeoutMs)
        }

        override fun getSocket() = checkNotNull(tunnel)
        override fun getInputStream() = getSocket().getInputStream()
        override fun getOutputStream() = getSocket().getOutputStream()

        override fun close() {
            runCatching { tunnel?.close() }
            tunnel = null
        }
    }

    private class TunnelSocket(private val proxy: ProxyConfig, private val defaultTimeout: Int) :
        Socket(java.net.Proxy.NO_PROXY) {
        override fun connect(endpoint: SocketAddress) = connect(endpoint, defaultTimeout)

        override fun connect(endpoint: SocketAddress, timeout: Int) {
            try {
                if (endpoint !is InetSocketAddress) throw ProxyException("Неверный адрес назначения.")
                val host = asciiHost(endpoint.hostString)
                val port = checkedPort(endpoint.port)
                val timeoutMs = timeout.takeIf { it > 0 } ?: defaultTimeout
                val previous = soTimeout
                super.connect(InetSocketAddress(asciiHost(proxy.host), checkedPort(proxy.port)), timeoutMs)
                soTimeout = timeoutMs
                when (proxy.type) {
                    ProxyType.HTTP -> http(this, proxy, host, port)
                    ProxyType.SOCKS5, ProxyType.SOCKS5H -> socks(this, proxy, host, port)
                }
                soTimeout = previous
            } catch (e: Exception) {
                runCatching { close() }
                throw when (e) {
                    is ProxyException -> e
                    is SocketTimeoutException -> ProxyException("Истекло время ожидания прокси.")
                    else -> ProxyException("Не удалось установить соединение через прокси.")
                }
            }
        }
    }

    private fun checkedPort(port: Int): Int {
        if (port !in 1..65535) throw ProxyException("Неверный порт.")
        return port
    }

    private val ProxyConfig.hasCredentials: Boolean
        get() = !username.isNullOrEmpty() || password?.isEmpty() == false

    private fun asciiHost(value: String): String {
        val host = value.removeSurrounding("[", "]")
        if (host.isBlank()) throw ProxyException("Не указан адрес.")
        if (':' in host) {
            if (!host.matches(Regex("[a-fA-F0-9:.]+"))) throw ProxyException("Неверный адрес IPv6.")
            InetAddress.getByName(host) // Numeric only; never resolve a SOCKS5H hostname locally.
            return host
        }
        return IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES)
    }

    private fun http(socket: Socket, config: ProxyConfig, host: String, port: Int) {
        val authority = HostPort.format(host, port)
        val request = buildString {
            append("CONNECT $authority HTTP/1.1\r\nHost: $authority\r\n")
            if (config.hasCredentials) {
                val user = config.username.orEmpty()
                if (':' in user) throw ProxyException("Неверное имя пользователя HTTP-прокси.")
                val credentials = "$user:${config.password?.reveal().orEmpty()}".encodeToByteArray()
                append("Proxy-Authorization: Basic ")
                append(Base64.getEncoder().encodeToString(credentials))
                append("\r\n")
            }
            append("\r\n")
        }
        socket.getOutputStream().apply { write(request.encodeToByteArray()); flush() }
        val input = socket.getInputStream()
        val header = StringBuilder()
        // Reading even one byte past this delimiter loses the start of the SSH banner.
        while (!header.endsWith("\r\n\r\n")) {
            if (header.length >= HEADER_LIMIT) throw ProxyException("Слишком большой заголовок HTTP-прокси.")
            header.append(input.octet().toChar())
        }
        val status = statusLine.matchEntire(header.substring(0, header.indexOf("\r\n")))?.groupValues?.get(1)
        when (status) {
            "200" -> Unit
            "407" -> throw ProxyException("HTTP-прокси требует авторизацию (407).")
            null -> throw ProxyException("Некорректный ответ HTTP-прокси.")
            else -> throw ProxyException("HTTP-прокси отклонил соединение ($status).")
        }
    }

    private fun socks(socket: Socket, config: ProxyConfig, host: String, port: Int) {
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        val auth = config.hasCredentials
        val method = if (auth) 2 else 0
        output.write(byteArrayOf(5, 1, method.toByte()))
        output.flush()
        if (input.octet() != 5 || input.octet() != method) {
            throw ProxyException("Прокси SOCKS5 не поддерживает метод авторизации.")
        }
        if (auth) {
            val user = config.username.orEmpty().encodeToByteArray()
            val pass = config.password?.reveal().orEmpty().encodeToByteArray()
            if (user.size !in 1..255 || pass.size !in 1..255) {
                throw ProxyException("Логин и пароль SOCKS5 должны занимать от 1 до 255 байт.")
            }
            output.write(byteArrayOf(1, user.size.toByte()) + user + pass.size.toByte() + pass)
            output.flush()
            if (input.octet() != 1 || input.octet() != 0) throw ProxyException("Ошибка авторизации SOCKS5.")
        }
        val numeric = ':' in host || host.split('.').let { parts ->
            parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }
        }
        val address = if (config.type == ProxyType.SOCKS5H && !numeric) {
            val name = host.toByteArray(Charsets.US_ASCII)
            if (name.size !in 1..255) throw ProxyException("Неверная длина адреса SOCKS5.")
            byteArrayOf(3, name.size.toByte()) + name
        } else {
            val ip = InetAddress.getByName(host).address
            byteArrayOf(if (ip.size == 4) 1 else 4) + ip
        }
        output.write(byteArrayOf(5, 1, 0) + address + byteArrayOf((port ushr 8).toByte(), port.toByte()))
        output.flush()
        if (input.octet() != 5) throw ProxyException("Некорректный ответ SOCKS5.")
        val reply = input.octet()
        if (reply != 0) throw ProxyException("Прокси SOCKS5 отклонил соединение (код $reply).")
        if (input.octet() != 0) throw ProxyException("Некорректный ответ SOCKS5.")
        val length = when (input.octet()) {
            1 -> 4
            4 -> 16
            3 -> input.octet().takeIf { it > 0 } ?: throw ProxyException("Пустой адрес SOCKS5.")
            else -> throw ProxyException("Неизвестный тип адреса SOCKS5.")
        }
        repeat(length + 2) { input.octet() }
    }

    private fun InputStream.octet() = read().also {
        if (it < 0) throw ProxyException("Прокси преждевременно закрыл соединение.")
    }
}
