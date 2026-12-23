package com.vpnautoinstall.app.probe

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.vpnautoinstall.core.probe.DirectSocketProvider
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket

/** Keep DNS, TCP (including the TLS underlay) and UDP on the same active network. */
class AndroidDirectSocketProvider internal constructor(private val network: Network?) : DirectSocketProvider {
    constructor(context: Context) : this(context.getSystemService(ConnectivityManager::class.java)?.activeNetwork)

    internal val available get() = network != null

    // DirectProber resolves before opening any socket. Never fall back to a later
    // default network when this snapshot was offline.
    override fun resolveAll(host: String): Array<InetAddress> =
        network?.getAllByName(host) ?: emptyArray()

    override fun createTcpSocket(): Socket = super.createTcpSocket().also { socket ->
        try {
            checkNotNull(network).bindSocket(socket)
        } catch (e: Exception) {
            socket.close()
            throw e
        }
    }

    override fun createUdpSocket(): DatagramSocket = super.createUdpSocket().also { socket ->
        try {
            checkNotNull(network).bindSocket(socket)
        } catch (e: Exception) {
            socket.close()
            throw e
        }
    }
}
