package com.example.sip

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import java.io.File
import java.io.RandomAccessFile
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.random.Random

/**
 * Real-time UDP RTP audio engine supporting G.711 PCMU (PT 0) / PCMA (PT 8),
 * RFC 4733 DTMF (PT 101), AEC/NS, mute, hold, packet telemetry, and optional local WAV recording.
 */
class RtpAudioEngine(
    private val onStats: (sent: Long, received: Long, jitterMs: Int) -> Unit
) {
    private var rtpSocket: DatagramSocket? = null
    private var remoteAddr: InetAddress? = null
    private var remotePort: Int = 0
    private var payloadType: Int = SipCodec.PCMU.payloadType
    private var dtmfPt: Int = 101

    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val onHold = AtomicBoolean(false)
    private val packetsSent = AtomicLong(0)
    private val packetsReceived = AtomicLong(0)
    private var lastJitterMs = 0

    private var sendThread: Thread? = null
    private var recvThread: Thread? = null
    private var recorder: AudioRecord? = null
    private var player: AudioTrack? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    private var sequenceNumber = Random.nextInt(1, 30000)
    private var rtpTimestamp = Random.nextLong(1000L, 1_000_000L)
    private val ssrc = Random.nextInt(1000, Int.MAX_VALUE)

    private var wavRaf: RandomAccessFile? = null
    private var wavBytesWritten = 0L
    private val wavLock = Any()

    var localRtpPort: Int = 0
        private set

    fun prepareLocalSocket(): Int {
        closeSocketOnly()
        val sock = DatagramSocket()
        sock.soTimeout = 500
        rtpSocket = sock
        localRtpPort = sock.localPort
        return localRtpPort
    }

    fun setMuted(isMuted: Boolean) {
        muted.set(isMuted)
    }

    fun setOnHold(hold: Boolean) {
        onHold.set(hold)
    }

    @SuppressLint("MissingPermission")
    fun start(
        host: String,
        port: Int,
        negotiatedPt: Int,
        telephoneEventPt: Int = 101,
        noiseReductionEnabled: Boolean = true
    ): Result<Unit> = runCatching {
        if (rtpSocket == null || rtpSocket?.isClosed == true) {
            prepareLocalSocket()
        }
        remoteAddr = InetAddress.getByName(host)
        remotePort = port
        payloadType = if (negotiatedPt == SipCodec.PCMA.payloadType) SipCodec.PCMA.payloadType else SipCodec.PCMU.payloadType
        dtmfPt = telephoneEventPt
        packetsSent.set(0)
        packetsReceived.set(0)
        lastJitterMs = 0
        running.set(true)

        val minRecBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_SAMPLES * 4)

        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minRecBuf
        )
        if (rec.state == AudioRecord.STATE_INITIALIZED) {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
            }
            if (noiseReductionEnabled && NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
            }
            rec.startRecording()
            recorder = rec
        } else {
            rec.release()
            SipLogger.warn("RTP", "AudioRecord failed to initialize — check RECORD_AUDIO permission")
        }

        val minPlayBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_SAMPLES * 4)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(minPlayBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track.play()
        player = track

        sendThread = Thread(::sendLoop, "DialSip-RtpSend").apply { isDaemon = true; start() }
        recvThread = Thread(::receiveLoop, "DialSip-RtpRecv").apply { isDaemon = true; start() }
        SipLogger.info("RTP", "Started RTP PT=$payloadType <-> $host:$port (local :$localRtpPort)")
    }

    fun sendDtmf(digit: Char, durationMs: Int = 160) {
        val code = when (digit) {
            in '0'..'9' -> digit - '0'
            '*' -> 10
            '#' -> 11
            'A', 'a' -> 12
            'B', 'b' -> 13
            'C', 'c' -> 14
            'D', 'd' -> 15
            else -> return
        }
        val sock = rtpSocket ?: return
        val addr = remoteAddr ?: return
        if (!running.get() || remotePort <= 0) return

        Thread({
            runCatching {
                val ts = rtpTimestamp
                val steps = (durationMs / 20).coerceIn(3, 12)
                for (i in 0 until steps) {
                    val isEnd = i == steps - 1
                    val durSamples = ((i + 1) * FRAME_SAMPLES).coerceAtMost(65535)
                    val payload = byteArrayOf(
                        code.toByte(),
                        (if (isEnd) 0x8A else 0x0A).toByte(), // E bit + volume=10
                        ((durSamples shr 8) and 0xFF).toByte(),
                        (durSamples and 0xFF).toByte()
                    )
                    val marker = i == 0
                    val pkt = buildRtpPacket(dtmfPt, marker, ts, payload)
                    sock.send(DatagramPacket(pkt, pkt.size, addr, remotePort))
                    if (isEnd) {
                        // Send end packet twice more per RFC 4733 reliability
                        sock.send(DatagramPacket(pkt, pkt.size, addr, remotePort))
                        sock.send(DatagramPacket(pkt, pkt.size, addr, remotePort))
                    }
                    Thread.sleep(20)
                }
            }
        }, "DialSip-DTMF").start()
    }

    fun startRecording(file: File): Result<String> = runCatching {
        stopRecording()
        file.parentFile?.mkdirs()
        val raf = RandomAccessFile(file, "rw")
        raf.setLength(0)
        // Reserve 44-byte WAV header
        raf.write(ByteArray(44))
        synchronized(wavLock) {
            wavRaf = raf
            wavBytesWritten = 0L
        }
        SipLogger.info("REC", "Started local WAV recording: ${file.name}")
        file.absolutePath
    }

    fun stopRecording(): String? {
        synchronized(wavLock) {
            val raf = wavRaf ?: return null
            runCatching {
                writeWavHeader(raf, wavBytesWritten)
                raf.close()
            }
            wavRaf = null
            wavBytesWritten = 0L
            SipLogger.info("REC", "Stopped local WAV recording")
            return "saved"
        }
    }

    fun stop() {
        running.set(false)
        stopRecording()
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        closeSocketOnly()
        sendThread?.interrupt()
        recvThread?.interrupt()
        sendThread = null
        recvThread = null
    }

    private fun closeSocketOnly() {
        runCatching { rtpSocket?.close() }
        rtpSocket = null
    }

    private fun sendLoop() {
        val pcmBuf = ShortArray(FRAME_SAMPLES)
        var lastStatsPush = System.currentTimeMillis()
        while (running.get()) {
            val sock = rtpSocket ?: break
            val addr = remoteAddr ?: break
            val frameStart = System.currentTimeMillis()
            try {
                val rec = recorder
                val readCount = if (rec != null && !muted.get() && !onHold.get()) {
                    rec.read(pcmBuf, 0, FRAME_SAMPLES)
                } else {
                    pcmBuf.fill(0)
                    FRAME_SAMPLES
                }
                if (readCount > 0 && !onHold.get()) {
                    val encoded = if (payloadType == SipCodec.PCMA.payloadType) {
                        G711Codec.encodeALaw(pcmBuf, readCount)
                    } else {
                        G711Codec.encodeMuLaw(pcmBuf, readCount)
                    }
                    val pkt = buildRtpPacket(payloadType, false, rtpTimestamp, encoded)
                    rtpTimestamp = (rtpTimestamp + readCount) and 0xFFFFFFFFL
                    sock.send(DatagramPacket(pkt, pkt.size, addr, remotePort))
                    packetsSent.incrementAndGet()
                    appendWavIfRecording(pcmBuf, readCount)
                }
                val elapsed = System.currentTimeMillis() - frameStart
                if (elapsed < 18L) Thread.sleep(20L - elapsed)

                if (System.currentTimeMillis() - lastStatsPush >= 1000L) {
                    lastStatsPush = System.currentTimeMillis()
                    onStats(packetsSent.get(), packetsReceived.get(), lastJitterMs)
                }
            } catch (_: InterruptedException) {
                break
            } catch (_: Exception) {
                if (!running.get()) break
            }
        }
    }

    private fun receiveLoop() {
        val buf = ByteArray(2048)
        var prevArrivalMs = 0L
        while (running.get()) {
            val sock = rtpSocket ?: break
            try {
                val packet = DatagramPacket(buf, buf.size)
                sock.receive(packet)
                if (packet.length <= 12) continue
                val now = System.currentTimeMillis()
                if (prevArrivalMs > 0) {
                    val delta = abs((now - prevArrivalMs) - 20L).toInt()
                    lastJitterMs = ((lastJitterMs * 7) + delta) / 8
                }
                prevArrivalMs = now

                val pt = buf[1].toInt() and 0x7F
                val csrcCount = buf[0].toInt() and 0x0F
                val headerLen = 12 + (csrcCount * 4)
                if (packet.length <= headerLen) continue
                if (pt != SipCodec.PCMU.payloadType && pt != SipCodec.PCMA.payloadType) continue

                val payloadLen = packet.length - headerLen
                val pcm = if (pt == SipCodec.PCMA.payloadType) {
                    G711Codec.decodeALaw(buf, headerLen, payloadLen)
                } else {
                    G711Codec.decodeMuLaw(buf, headerLen, payloadLen)
                }
                if (!onHold.get()) {
                    player?.write(pcm, 0, pcm.size)
                    appendWavIfRecording(pcm, pcm.size)
                }
                packetsReceived.incrementAndGet()
            } catch (_: SocketTimeoutException) {
                // Keep looping
            } catch (_: Exception) {
                if (!running.get()) break
            }
        }
    }

    private fun buildRtpPacket(pt: Int, marker: Boolean, ts: Long, payload: ByteArray): ByteArray {
        val out = ByteArray(12 + payload.size)
        out[0] = 0x80.toByte() // V=2
        out[1] = ((if (marker) 0x80 else 0) or (pt and 0x7F)).toByte()
        sequenceNumber = (sequenceNumber + 1) and 0xFFFF
        out[2] = ((sequenceNumber shr 8) and 0xFF).toByte()
        out[3] = (sequenceNumber and 0xFF).toByte()
        out[4] = ((ts shr 24) and 0xFF).toByte()
        out[5] = ((ts shr 16) and 0xFF).toByte()
        out[6] = ((ts shr 8) and 0xFF).toByte()
        out[7] = (ts and 0xFF).toByte()
        out[8] = ((ssrc shr 24) and 0xFF).toByte()
        out[9] = ((ssrc shr 16) and 0xFF).toByte()
        out[10] = ((ssrc shr 8) and 0xFF).toByte()
        out[11] = (ssrc and 0xFF).toByte()
        System.arraycopy(payload, 0, out, 12, payload.size)
        return out
    }

    private fun appendWavIfRecording(pcm: ShortArray, count: Int) {
        synchronized(wavLock) {
            val raf = wavRaf ?: return
            runCatching {
                val bb = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until count) bb.putShort(pcm[i])
                raf.write(bb.array())
                wavBytesWritten += (count * 2L)
            }
        }
    }

    private fun writeWavHeader(raf: RandomAccessFile, pcmBytes: Long) {
        val totalDataLen = pcmBytes + 36
        val byteRate = SAMPLE_RATE * 2L
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(totalDataLen.toInt())
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16) // PCM chunk size
            putShort(1) // AudioFormat PCM
            putShort(1) // Mono
            putInt(SAMPLE_RATE)
            putInt(byteRate.toInt())
            putShort(2) // Block align
            putShort(16) // Bits per sample
            put("data".toByteArray())
            putInt(pcmBytes.toInt())
        }.array()
        raf.seek(0)
        raf.write(header)
    }

    companion object {
        const val SAMPLE_RATE = 8000
        const val FRAME_SAMPLES = 160 // 20 ms
    }
}
