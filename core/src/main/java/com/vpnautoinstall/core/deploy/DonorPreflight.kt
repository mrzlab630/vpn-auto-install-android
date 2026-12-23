package com.vpnautoinstall.core.deploy

import android.os.Build
import com.vpnautoinstall.core.config.CoreConfig.Probe
import com.vpnautoinstall.core.model.ProxyConfig
import com.vpnautoinstall.core.net.ProxyException
import com.vpnautoinstall.core.net.ProxyTunnel
import com.vpnautoinstall.core.ssh.InstallError
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Verify the SNI certificate, not the possibly different address used for the TCP connection. */
class DonorPreflight(val host: String, val port: Int, val sni: String) {
    fun check(proxy: ProxyConfig? = null) {
        if (Build.VERSION.SDK_INT < 29) {
            throw InstallError("reality", "Для проверки TLS 1.3 и ALPN нужен Android 10 или новее.")
        }
        try {
            val viaProxy = proxy?.takeIf { it.host.isNotBlank() }
            val raw = if (viaProxy == null) Socket() else ProxyTunnel.openTunnel(viaProxy, host, port, Probe.TLS_BUDGET_MS)
            raw.use {
                if (viaProxy == null) raw.connect(InetSocketAddress(host, port), Probe.TLS_BUDGET_MS)
                raw.soTimeout = Probe.TLS_BUDGET_MS
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                (factory.createSocket(raw, sni, port, true) as SSLSocket).use { tls ->
                    tls.soTimeout = Probe.TLS_BUDGET_MS
                    tls.enabledProtocols = arrayOf("TLSv1.3")
                    tls.sslParameters = tls.sslParameters.apply {
                        endpointIdentificationAlgorithm = "HTTPS"
                        serverNames = listOf(SNIHostName(sni))
                        applicationProtocols = arrayOf("h2")
                    }
                    tls.startHandshake()
                    check(tls.session.protocol == "TLSv1.3" && tls.applicationProtocol == "h2")
                }
            }
        } catch (e: ProxyException) {
            throw InstallError("reality", e.message.orEmpty())
        } catch (_: Exception) {
            throw InstallError("reality", "Не удалось проверить сертификат, TLS 1.3 и ALPN h2 сайта REALITY.")
        }
    }
}
