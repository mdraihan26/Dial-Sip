package com.example.sip

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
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
        get() = running.get() && when (transport) {
            SipTransport.UDP, SipTransport.AUTO -> udpSocket?.isClosed == false
            SipTransport.TCP, SipTransport.TLS -> tcpSocket?.isConnected == true && tcpSocket?.isClosed == false
        }

    suspend fun connect(timeoutMs: Int = 10_000): Result<Unit> = withContext(Dispatchers.IO) {
        disconnect()
        runCatching {
            val resolved = InetAddress.getByName(host)
            remoteAddress = resolved
            when (transport) {
                SipTransport.UDP, SipTransport.AUTO -> {
                    val sock = DatagramSocket()
                    sock.soTimeout = 1500
                    sock.connect(resolved, port)
                    localIp = sock.localAddress?.hostAddress?.takeIf { it != "0.0.0.0" } ?: resolveLocalIp()
                    localPort = sock.localPort
                    sock.disconnect()
                    udpSocket = sock
                }
                SipTransport.TCP -> {
                    val sock = Socket()
                    sock.connect(InetSocketAddress(resolved, port), timeoutMs)
                    sock.tcpNoDelay = true
                    sock.keepAlive = true
                    sock.soTimeout = 1500
                    localIp = sock.localAddress?.hostAddress ?: resolveLocalIp()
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
                    localIp = ssl.localAddress?.hostAddress ?: resolveLocalIp()
                    localPort = ssl.localPort
                    tcpSocket = ssl
                    tcpOut = ssl.getOutputStream()
                }
            }
            running.set(true)
            startReaderLoop()
            SipLogger.info("SIP-TXP", "Connected ${transport.sipValue} socket -> $host:$port (local $localIp:$localPort)")
        }.onFailure { err ->
            SipLogger.error("SIP-TXP", "Connect failed ($transport $host:$port): ${err.message}")
            disconnect()
        }
    }

    suspend fun send(rawMessage: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = rawMessage.toByteArray(Charsets.UTF_8)
            synchronized(sendLock) {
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
        while (running.get()) {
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
                if (running.get()) {
                    SipLogger.error("SIP-TXP", "UDP read error: ${e.message}")
                    onTransportError(e.message ?: "UDP socket error")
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
            onTransportError(e.message ?: "Stream open error")
            return
        }

        while (running.get()) {
            try {
                val headerBytes = readUntilHeaderEnd(input) ?: run {
                    if (running.get()) onTransportError("Server closed ${transport.sipValue} connection")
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
                if (running.get()) {
                    SipLogger.error("SIP-TXP", "${transport.sipValue} read error: ${e.message}")
                    onTransportError(e.message ?: "${transport.sipValue} read error")
                    break
                }
            }
        }
    }

    private fun readUntilHeaderEnd(input: BufferedInputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var state = 0 // looking for \r\n\r\n
        while (running.get()) {
            val b = input.read()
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
        while (read < length) {
            val n = input.read(buf, read, length - read)
            if (n == -1) break
            read += n
        }
        return buf
    }

    private fun resolveLocalIp(): String {
        return try {
            val socket = DatagramSocket()
            socket.connect(InetAddress.getByName("8.8.8.8"), 53)
            val ip = socket.localAddress?.hostAddress ?: "127.0.0.1"
            socket.close()
            ip
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }
}
