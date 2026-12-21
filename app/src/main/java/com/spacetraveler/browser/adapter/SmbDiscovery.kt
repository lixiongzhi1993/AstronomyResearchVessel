package com.spacetraveler.browser.adapter

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal data class SmbDevice(val address: String, val name: String)

internal fun discoverSmbDevices(nsd: NsdManager): Flow<SmbDevice> =
    merge(
        windowsComputers().catch { android.util.Log.w("SMB", "WS-Discovery unavailable", it) },
        advertisedShares(nsd).catch { android.util.Log.w("SMB", "DNS-SD unavailable", it) },
    ).flowOn(Dispatchers.IO)

// Windows Function Discovery replies to the sender's ephemeral UDP port.
private fun windowsComputers() = callbackFlow<SmbDevice> {
    val socket = DatagramSocket()
    val reader = launch {
        socket.use {
            socket.soTimeout = 500
            val bytes = ByteArray(16384)
            val group = InetAddress.getByName("239.255.255.250")
            val id = "urn:uuid:${UUID.randomUUID()}"
            val probe = """
                <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope"
                    xmlns:a="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                    xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
                    xmlns:p="http://schemas.microsoft.com/windows/pub/2005/07">
                  <s:Header>
                    <a:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</a:Action>
                    <a:MessageID>$id</a:MessageID>
                    <a:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</a:To>
                  </s:Header>
                  <s:Body><d:Probe><d:Types>p:Computer</d:Types></d:Probe></s:Body>
                </s:Envelope>
            """.trimIndent().toByteArray()
            socket.send(DatagramPacket(probe, probe.size, group, 3702))
            while (isActive) {
                val packet = DatagramPacket(bytes, bytes.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (e: java.net.SocketException) {
                    if (!isActive) break
                    throw e
                }
                val body = String(bytes, 0, packet.length, Charsets.UTF_8)
                val ip = packet.address.hostAddress ?: continue
                if (id in body && "ProbeMatch" in body && "Computer" in body) {
                    trySend(SmbDevice(ip, "Windows 网络设备"))
                }
            }
        }
    }
    awaitClose { reader.cancel(); socket.close() }
}

@Suppress("DEPRECATION")
private fun advertisedShares(nsd: NsdManager) = callbackFlow<SmbDevice> {
    val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(type: String) = Unit
        override fun onDiscoveryStopped(type: String) = Unit
        override fun onStartDiscoveryFailed(type: String, code: Int) { close() }
        override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
        override fun onServiceLost(service: NsdServiceInfo) = Unit
        override fun onServiceFound(service: NsdServiceInfo) {
            if (!isActive) return
            runCatching {
                nsd.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, code: Int) = Unit
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val ip = info.hostAddresses.filterIsInstance<Inet4Address>()
                            .firstOrNull()?.hostAddress ?: return
                        val address = if (info.port == 445) ip else "$ip:${info.port}"
                        trySend(SmbDevice(address, info.serviceName))
                    }
                })
            }
        }
    }
    nsd.discoverServices("_smb._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
    awaitClose { runCatching { nsd.stopServiceDiscovery(listener) } }
}
