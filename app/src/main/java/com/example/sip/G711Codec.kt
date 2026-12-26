package com.example.sip

/**
 * Pure-Kotlin ITU-T G.711 μ-law (PCMU, PT 0) and A-law (PCMA, PT 8) codec.
 * Operates at 8 kHz, 16-bit signed linear PCM <-> 8-bit companded samples.
 */
object G711Codec {
    private const val MULAW_BIAS = 0x84
    private const val MULAW_CLIP = 32635
    private const val ALAW_CLIP = 32635

    private val mulawDecodeTable = ShortArray(256) { i -> decodeMuLawSample(i.toByte()) }
    private val alawDecodeTable = ShortArray(256) { i -> decodeALawSample(i.toByte()) }

    fun encodeMuLaw(pcm: ShortArray, length: Int = pcm.size): ByteArray {
        val out = ByteArray(length)
        for (i in 0 until length) {
            out[i] = encodeMuLawSample(pcm[i])
        }
        return out
    }

    fun decodeMuLaw(encoded: ByteArray, offset: Int = 0, length: Int = encoded.size - offset): ShortArray {
        val out = ShortArray(length)
        for (i in 0 until length) {
            out[i] = mulawDecodeTable[encoded[offset + i].toInt() and 0xFF]
        }
        return out
    }

    fun encodeALaw(pcm: ShortArray, length: Int = pcm.size): ByteArray {
        val out = ByteArray(length)
        for (i in 0 until length) {
            out[i] = encodeALawSample(pcm[i])
        }
        return out
    }

    fun decodeALaw(encoded: ByteArray, offset: Int = 0, length: Int = encoded.size - offset): ShortArray {
        val out = ShortArray(length)
        for (i in 0 until length) {
            out[i] = alawDecodeTable[encoded[offset + i].toInt() and 0xFF]
        }
        return out
    }

    fun mixPcm(a: ShortArray, b: ShortArray): ShortArray {
        val len = minOf(a.size, b.size)
        val out = ShortArray(len)
        for (i in 0 until len) {
            val sum = a[i].toInt() + b[i].toInt()
            out[i] = sum.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    fun encodeMuLawSample(sample: Short): Byte {
        var pcm = sample.toInt()
        val sign = if (pcm < 0) {
            pcm = -pcm
            0x80
        } else {
            0x00
        }
        if (pcm > MULAW_CLIP) pcm = MULAW_CLIP
        pcm += MULAW_BIAS

        var exponent = 7
        var mask = 0x4000
        while (exponent > 0 && (pcm and mask) == 0) {
            exponent--
            mask = mask shr 1
        }
        val mantissa = (pcm shr (exponent + 3)) and 0x0F
        return (sign or (exponent shl 4) or mantissa).inv().toByte()
    }

    private fun decodeMuLawSample(muLaw: Byte): Short {
        val u = muLaw.toInt().inv() and 0xFF
        val sign = u and 0x80
        val exponent = (u shr 4) and 0x07
        val mantissa = u and 0x0F
        var t = ((mantissa shl 3) + MULAW_BIAS) shl exponent
        t -= MULAW_BIAS
        return (if (sign != 0) -t else t).toShort()
    }

    fun encodeALawSample(sample: Short): Byte {
        var pcm = sample.toInt()
        val sign = if (pcm >= 0) {
            0xD5
        } else {
            pcm = -pcm - 1
            0x55
        }
        if (pcm > ALAW_CLIP) pcm = ALAW_CLIP

        val comp: Int
        if (pcm >= 256) {
            var exponent = 7
            var mask = 0x4000
            while (exponent > 1 && (pcm and mask) == 0) {
                exponent--
                mask = mask shr 1
            }
            val mantissa = (pcm shr (exponent + 3)) and 0x0F
            comp = (exponent shl 4) or mantissa
        } else {
            comp = pcm shr 4
        }
        return (comp xor sign).toByte()
    }

    private fun decodeALawSample(aLaw: Byte): Short {
        var a = (aLaw.toInt() and 0xFF) xor 0x55
        val sign = a and 0x80
        val exponent = (a and 0x70) shr 4
        var data = (a and 0x0F) shl 4
        data = when (exponent) {
            0 -> data + 8
            1 -> data + 0x108
            else -> (data + 0x108) shl (exponent - 1)
        }
        return (if (sign != 0) data else -data).toShort()
    }
}
