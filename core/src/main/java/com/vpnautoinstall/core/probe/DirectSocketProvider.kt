package com.vpnautoinstall.core.probe

import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Proxy
import java.net.Socket
import javax.net.ssl.SSLSocketFactory

/** One network snapshot per check. TLS wraps an already connected, direct TCP socket. */
interface DirectSocketProvider {
    fun createTcpSocket(): Socket = Socket(Proxy.NO_PROXY)
    fun createSslSocketFactory(): SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
    fun createUdpSocket(): DatagramSocket = DatagramSocket()
    fun resolveAll(host: String): Array<InetAddress> = InetAddress.getAllByName(host)
}
