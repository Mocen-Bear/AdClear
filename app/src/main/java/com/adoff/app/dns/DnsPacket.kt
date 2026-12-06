package com.adoff.app.dns

data class DnsQueryPacket(
    val srcIp: ByteArray,
    val dstIp: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    val payload: ByteArray
)

object DnsPacket {

    fun parse(buffer: ByteArray, length: Int): DnsQueryPacket? {
        if (length < 28) return null

        val versionAndIhl = buffer[0].toInt() and 0xff
        if ((versionAndIhl ushr 4) != 4) return null
        val ihl = (versionAndIhl and 0x0f) * 4
        if (ihl < 20 || ihl + 8 > length) return null

        val totalLength = u16(buffer, 2)
        if (totalLength < ihl + 8 || totalLength > length) return null
        if ((buffer[9].toInt() and 0xff) != 17) return null // UDP

        val udpLength = u16(buffer, ihl + 4)
        if (udpLength < 8 || ihl + udpLength > totalLength) return null

        return DnsQueryPacket(
            srcIp = buffer.copyOfRange(12, 16),
            dstIp = buffer.copyOfRange(16, 20),
            srcPort = u16(buffer, ihl),
            dstPort = u16(buffer, ihl + 2),
            payload = buffer.copyOfRange(ihl + 8, ihl + udpLength)
        )
    }

    fun buildResponse(query: DnsQueryPacket, payload: ByteArray): ByteArray {
        val totalLength = 20 + 8 + payload.size
        val out = ByteArray(totalLength)

        out[0] = 0x45 // IPv4, IHL 5
        out[1] = 0
        out[2] = ((totalLength ushr 8) and 0xff).toByte()
        out[3] = (totalLength and 0xff).toByte()
        out[4] = 0
        out[5] = 0
        out[6] = 0 // 允许分片
        out[7] = 0
        out[8] = 64
        out[9] = 17

        // 回包源地址 = 请求目的地址（本机 DNS 10.111.0.2）
        query.dstIp.copyInto(out, 12)
        query.srcIp.copyInto(out, 16)

        val udp = 20
        out[udp] = ((query.dstPort ushr 8) and 0xff).toByte()
        out[udp + 1] = (query.dstPort and 0xff).toByte()
        out[udp + 2] = ((query.srcPort ushr 8) and 0xff).toByte()
        out[udp + 3] = (query.srcPort and 0xff).toByte()
        val udpLength = 8 + payload.size
        out[udp + 4] = ((udpLength ushr 8) and 0xff).toByte()
        out[udp + 5] = (udpLength and 0xff).toByte()
        out[udp + 6] = 0
        out[udp + 7] = 0

        payload.copyInto(out, 28)

        var sum = 0L
        var i = 0
        while (i < 20) {
            sum += ((out[i].toInt() and 0xff) shl 8) or (out[i + 1].toInt() and 0xff)
            i += 2
        }
        while ((sum shr 16) != 0L) {
            sum = (sum and 0xffff) + (sum shr 16)
        }
        val checksum = (sum.inv() and 0xffff).toInt()
        out[10] = ((checksum ushr 8) and 0xff).toByte()
        out[11] = (checksum and 0xff).toByte()

        return out
    }

    private fun u16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xff) shl 8) or (data[offset + 1].toInt() and 0xff)
}
