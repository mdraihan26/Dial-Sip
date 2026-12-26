package com.example.sip

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Real SIP transport supporting UDP, TCP, and TLS sockets.
 */
class SipTransportClient(
    private val host: String,
    private val port: Int,
    private val transport: SipTransport,
    private val onMessageReceived: (String) -> Unit,
    private val onTransportError: (String) -> Unit
) {
    private val running = AtomicBoolean(false)
    private val closedByCaller = AtomicBoolean(false)
    private var udpSocket: DatagramSocket? = null
    private var tcpSocket: Socket? = null
    private var tcpOut: OutputStream? = null
    private var remoteAddress: InetAddress? = null
    private var readThread: Thread? = null
    private val sendLock = Any()

    var localIp: String = "0.0.0.0"
        private set
    var localPort: Int = 0
        private set

    val isConnected: Boolean
        get() = running.get() && !closedByCaller.get() && when (transport) {
            SipTransport.UDP, SipTransport.AUTO -> udpSocket?.isClosed == false
            SipTransport.TCP, SipTransport.TLS -> tcpSocket?.isConnected == true && tcpSocket?.isClosed == false
        }

    suspend fun connect(timeoutMs: Int = 5_000): Result<Unit> = withContext(Dispatchers.IO) {
        closeSocketsOnly()
        closedByCaller.set(false)
        runCatching {
            val resolved = resolveRemoteAddress(host)
            remoteAddress = resolved
            when (transport) {
                SipTransport.UDP, SipTransport.AUTO -> {
                    val outboundIp = resolveOutboundIp(resolved, port)
                    val sock = DatagramSocket(null).apply {
                        reuseAddress = true
                        soTimeout = 1500
                        bind(InetSocketAddress(0))
                    }
                    localIp = outboundIp
                    localPort = sock.localPort
                    udpSocket = sock
                }
                SipTransport.TCP -> {
                    val sock = Socket()
                    sock.connect(InetSocketAddress(resolved, port), timeoutMs)
                    sock.tcpNoDelay = true
                    sock.keepAlive = true
                    sock.soTimeout = 1500
                    localIp = sanitizeLocalAddress(sock.localAddress, resolved)
                    localPort = sock.localPort
                    tcpSocket = sock
                    tcpOut = sock.getOutputStream()
                }
                SipTransport.TLS -> {
                    val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                    val raw = Socket()
                    raw.connect(InetSocketAddress(resolved, port), timeoutMs)
                    raw.tcpNoDelay = true
                    val ssl = factory.createSocket(raw, host, port, true) as SSLSocket
                    ssl.soTimeout = timeoutMs
                    ssl.startHandshake()
                    ssl.soTimeout = 1500
                    localIp = sanitizeLocalAddress(ssl.localAddress, resolved)
                    localPort = ssl.localPort
                    tcpSocket = ssl
                    tcpOut = ssl.getOutputStream()
                }
            }
            if (closedByCaller.get()) {
                closeSocketsOnly()
                error("Connection cancelled")
            }
            running.set(true)
            startReaderLoop()
            SipLogger.info(
                "SIP-TXP",
                "Connected ${transport.sipValue} socket -> $host (${resolved.hostAddress}):$port (local $localIp:$localPort)"
            )
        }.onFailure { err ->
            if (!closedByCaller.get()) {
                SipLogger.error("SIP-TXP", "Connect failed (${transport.sipValue} $host:$port): ${err.message}")
            }
            closeSocketsOnly()
        }
    }

    suspend fun send(rawMessage: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = rawMessage.toByteArray(Charsets.UTF_8)
            synchronized(sendLock) {
                if (closedByCaller.get()) error("Transport closed")
                when (transport) {
                    SipTransport.UDP, SipTransport.AUTO -> {
                        val sock = udpSocket ?: error("UDP socket closed")
                        val addr = remoteAddress ?: error("Remote address unresolved")
                        sock.send(DatagramPacket(bytes, bytes.size, addr, port))
                    }
                    SipTransport.TCP, SipTransport.TLS -> {
                        val out = tcpOut ?: error("${transport.sipValue} stream closed")
                        out.write(bytes)
                        out.flush()
                    }
                }
            }
        }
    }

    suspend fun sendKeepAlive(): Result<Unit> = send("\r\n\r\n")

    fun disconnect() {
        closedByCaller.set(true)
        closeSocketsOnly()
    }

    private fun closeSocketsOnly() {
        running.set(false)
        runCatching { udpSocket?.close() }
        udpSocket = null
        runCatching { tcpOut?.close() }
        tcpOut = null
        runCatching { tcpSocket?.close() }
        tcpSocket = null
        readThread?.interrupt()
        readThread = null
    }

    private fun startReaderLoop() {
        readThread = Thread({
            when (transport) {
                SipTransport.UDP, SipTransport.AUTO -> readUdpLoop()
                SipTransport.TCP, SipTransport.TLS -> readStreamLoop()
            }
        }, "DialSip-Reader-${transport.sipValue}").apply {
            isDaemon = true
            start()
        }
    }

    private fun readUdpLoop() {
        val buf = ByteArray(8192)
        while (running.get() && !closedByCaller.get()) {
            val sock = udpSocket ?: break
            try {
                val packet = DatagramPacket(buf, buf.size)
                sock.receive(packet)
                val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                if (text.isNotBlank()) {
                    onMessageReceived(text)
                }
            } catch (_: SocketTimeoutException) {
                // Poll running flag cleanly
            } catch (e: Exception) {
                if (running.get() && !closedByCaller.get()) {
                    val msg = e.message ?: "UDP socket error"
                    SipLogger.error("SIP-TXP", "UDP read error: $msg")
                    onTransportError(msg)
                    break
                }
            }
        }
    }

    private fun readStreamLoop() {
        val sock = tcpSocket ?: return
        val input = try {
            BufferedInputStream(sock.getInputStream())
        } catch (e: Exception) {
            if (running.get() && !closedByCaller.get()) {
                onTransportError(e.message ?: "Stream open error")
            }
            return
        }

        while (running.get() && !closedByCaller.get()) {
            try {
                val headerBytes = readUntilHeaderEnd(input) ?: run {
                    if (running.get() && !closedByCaller.get()) {
                        onTransportError("Server closed ${transport.sipValue} connection")
                    }
                    return
                }
                val headerStr = String(headerBytes, Charsets.UTF_8)
                if (headerStr.isBlank()) continue

                val contentLength = Regex("(?im)^(?:Content-Length|l)\\s*:\\s*(\\d+)")
                    .find(headerStr)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val bodyBytes = if (contentLength > 0) readExact(input, contentLength) else ByteArray(0)
                val fullMessage = headerStr + "\r\n\r\n" + String(bodyBytes, Charsets.UTF_8)
                onMessageReceived(fullMessage)
            } catch (_: SocketTimeoutException) {
                // Continue polling
            } catch (e: Exception) {
                if (running.get() && !closedByCaller.get()) {
                    val msg = e.message ?: "${transport.sipValue} read error"
                    SipLogger.error("SIP-TXP", "${transport.sipValue} read error: $msg")
                    onTransportError(msg)
                    break
                }
            }
        }
    }

    private fun readUntilHeaderEnd(input: BufferedInputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var state = 0 // looking for \r\n\r\n
        while (running.get() && !closedByCaller.get()) {
            val b = try {
                input.read()
            } catch (e: SocketTimeoutException) {
                if (out.size() == 0) throw e
                continue
            }
            if (b == -1) return null
            // Skip leading CRLF keep-alive pings
            if (out.size() == 0 && (b == '\r'.code || b == '\n'.code)) continue
            out.write(b)
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) return out.toByteArray().dropLast(4).toByteArray() else 0
                else -> 0
            }
            if (out.size() > 32768) return null
        }
        return null
    }

    private fun readExact(input: BufferedInputStream, length: Int): ByteArray {
        val buf = ByteArray(length)
        var read = 0
        var timeoutRetries = 0
        while (read < length && running.get() && !closedByCaller.get()) {
            try {
                val n = input.read(buf, read, length - read)
                if (n == -1) break
                read += n
                timeoutRetries = 0
            } catch (_: SocketTimeoutException) {
                timeoutRetries++
                if (timeoutRetries >= 3) break
            }
        }
        return if (read == length) buf else buf.copyOf(read)
    }

    private fun resolveRemoteAddress(host: String): InetAddress {
        val all = InetAddress.getAllByName(host)
        // Prefer IPv4 for broad SIP server compatibility when both A and AAAA exist
        return all.firstOrNull { it is Inet4Address } ?: all.first()
    }

    private fun resolveOutboundIp(remote: InetAddress, remotePort: Int): String {
        val preferIpv4 = remote is Inet4Address
        val routed = runCatching {
            DatagramSocket().use { probe ->
                probe.connect(remote, remotePort)
                sanitizeLocalAddress(probe.localAddress, remote)
            }
        }.getOrNull()
        if (!routed.isNullOrBlank() && routed != "0.0.0.0" && routed != "127.0.0.1") {
            return routed
        }
        return findInterfaceIp(preferIpv4) ?: "127.0.0.1"
    }

    private fun sanitizeLocalAddress(addr: InetAddress?, remote: InetAddress): String {
        val raw = addr?.hostAddress?.substringBefore('%').orEmpty()
        val isWildcardOrLoopback = raw.isBlank() || raw == "0.0.0.0" || raw == "::" || raw == "127.0.0.1" || raw == "::1"
        if (!isWildcardOrLoopback) {
            if (remote is Inet4Address && raw.contains(':')) {
                return findInterfaceIp(preferIpv4 = true) ?: raw
            }
            return raw
        }
        return findInterfaceIp(preferIpv4 = remote is Inet4Address) ?: "127.0.0.1"
    }

    private fun findInterfaceIp(preferIpv4: Boolean): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = interfaces
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            val chosen = if (preferIpv4) {
                candidates.firstOrNull { it is Inet4Address } ?: candidates.firstOrNull()
            } else {
                candidates.firstOrNull()
            }
            chosen?.hostAddress?.substringBefore('%')
        }.getOrNull()
    }
}
