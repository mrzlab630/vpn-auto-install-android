package com.vpnautoinstall.app.probe

import android.content.Context
import android.net.ConnectivityManager
import com.vpnautoinstall.core.probe.DirectSocketProvider
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket

/** Keep DNS, TCP (including the TLS underlay) and UDP on the same active network. */
class AndroidDirectSocketProvider(context: Context) : DirectSocketProvider {
    private val network = context.getSystemService(ConnectivityManager::class.java)?.activeNetwork

    override fun resolveAll(host: String): Array<InetAddress> =
        network?.getAllByName(host) ?: super.resolveAll(host)

    override fun createTcpSocket(): Socket = super.createTcpSocket().also { socket ->
        try {
            network?.bindSocket(socket)
        } catch (e: Exception) {
            socket.close()
            throw e
        }
    }

    override fun createUdpSocket(): DatagramSocket = super.createUdpSocket().also { socket ->
        try {
            network?.bindSocket(socket)
        } catch (e: Exception) {
            socket.close()
            throw e
        }
    }
}
