package com.adoff.app.dns

data class DnsQuestion(
    val name: String,
    val type: Int,
    val questionEnd: Int
)

object DnsUtil {

    fun parseQuestion(payload: ByteArray): DnsQuestion? {
        if (payload.size < 12) return null

        val qdCount = u16(payload, 4)
        if (qdCount < 1) return null

        var pos = 12
        val labels = ArrayList<String>()
        var guard = 0
        while (pos < payload.size && guard++ < 128) {
            val len = payload[pos].toInt() and 0xff
            if (len == 0) {
                pos++
                break
            }
            if ((len and 0xC0) != 0) return null
            if (pos + 1 + len > payload.size) return null
            labels += String(payload, pos + 1, len, Charsets.US_ASCII)
            pos += 1 + len
        }
        if (pos + 4 > payload.size) return null

        val type = u16(payload, pos)
        return DnsQuestion(
            name = labels.joinToString(".").lowercase().trimEnd('.'),
            type = type,
            questionEnd = pos + 4
        )
    }

    /**
     * 对广告域名返回 A = 0.0.0.0。AAAA 和其他类型返回空答案，
     * 让应用尽快回退到 A 记录或判定该域名不可用。
     */
    fun blockedResponse(query: ByteArray, type: Int): ByteArray {
        val question = parseQuestion(query) ?: return failResponse(query)

        val header = query.copyOfRange(0, 12)
        header[2] = 0x81.toByte() // QR + RD
        header[3] = 0x80.toByte() // RA, RCODE = NOERROR
        header[4] = 0
        header[5] = 1
        val answerCount = if (type == 1) 1 else 0
        header[6] = ((answerCount ushr 8) and 0xff).toByte()
        header[7] = (answerCount and 0xff).toByte()
        header[8] = 0
        header[9] = 0
        header[10] = 0
        header[11] = 0

        val questionBytes = query.copyOfRange(12, question.questionEnd)
        val answer = if (type == 1) {
            byteArrayOf(
                0xC0.toByte(), 0x0C, // name pointer to question
                0x00, 0x01,          // type A
                0x00, 0x01,          // class IN
                0x00, 0x00, 0x00, 0x3C, // TTL 60
                0x00, 0x04,          // RDLENGTH
                0x00, 0x00, 0x00, 0x00 // 0.0.0.0
            )
        } else {
            ByteArray(0)
        }
        return header + questionBytes + answer
    }

    fun failResponse(query: ByteArray): ByteArray {
        if (query.size < 12) return query
        val question = parseQuestion(query)
        val header = query.copyOfRange(0, 12)
        header[2] = 0x81.toByte()
        header[3] = 0x82.toByte() // SERVFAIL
        header[4] = 0
        header[5] = 1
        header[6] = 0
        header[7] = 0
        header[8] = 0
        header[9] = 0
        header[10] = 0
        header[11] = 0
        return if (question != null) {
            header + query.copyOfRange(12, question.questionEnd)
        } else {
            header
        }
    }

    private fun u16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xff) shl 8) or (data[offset + 1].toInt() and 0xff)
}
