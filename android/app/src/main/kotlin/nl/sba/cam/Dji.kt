package nl.sba.cam

/**
 * DJI Osmo Action 4 / 5 Pro / 6 and Osmo 360, from DJI's published protocol (github.com/dji-sdk/Osmo-GPS-Controller-Demo).
 * Frame: AA | length (2) | type | 0 | 0 0 0 | seq (2) | CRC16 | set, id, data | CRC32. Numbers are low byte first.
 */
object Dji {
    const val PHONE = 0x12345678L
    class Frame(val type: Int, val seq: Int, val set: Int, val id: Int, val d: ByteArray) { val isReply get() = type and 0x20 != 0 }

    fun isName(n: String) = n.startsWith("Osmo") || n.startsWith("DJI ")
    /** Manufacturer data without its two company bytes (AA 08): a camera has FA in third place. */
    fun isCamera(m: ByteArray?) = m != null && m.size > 2 && m[2] == 0xFA.toByte()
    const val COMPANY = 0x08AA

    private fun crc(b: ByteArray, n: Int, poly: Int): Int {
        var c = 0x3AA3
        for (i in 0 until n) { c = c xor (b[i].toInt() and 0xFF); repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor poly else c ushr 1 } }
        return c
    }
    private fun crc16(b: ByteArray, n: Int) = crc(b, n, 0xA001) and 0xFFFF
    private fun crc32(b: ByteArray, n: Int) = crc(b, n, 0xEDB88320.toInt())
    fun le(v: Long, n: Int) = ByteArray(n) { (v ushr (8 * it)).toByte() }
    fun num(b: ByteArray, at: Int, n: Int): Long { var v = 0L; for (i in n - 1 downTo 0) v = (v shl 8) or (b[at + i].toLong() and 0xFF); return v }

    fun frame(set: Int, id: Int, data: ByteArray, type: Int, seq: Int): ByteArray {
        val head = byteArrayOf(0xAA.toByte()) + le(data.size + 18L, 2) + byteArrayOf(type.toByte(), 0, 0, 0, 0) + le(seq.toLong(), 2)
        val body = head + le(crc16(head, 10).toLong(), 2) + byteArrayOf(set.toByte(), id.toByte()) + data
        return body + le(crc32(body, body.size).toLong(), 4)
    }

    fun hello(mac: ByteArray, code: Int, known: Boolean) = le(PHONE, 4) + byteArrayOf(6) + mac + ByteArray(10) + ByteArray(4) +
        byteArrayOf(0, if (known) 0 else 1) + le(code.toLong(), 2) + ByteArray(4)
    fun welcome() = le(PHONE, 4) + ByteArray(5)
    fun shutter(on: Boolean) = le(0x33FF0000L, 4) + byteArrayOf(if (on) 0 else 1, 0, 0, 0, 0)
    val SUBSCRIBE = byteArrayOf(3, 20, 0, 0, 0, 0)

    /** Camera status as GoPro status numbers, so the rest of the app needn't care which brand it is. */
    fun status(d: ByteArray): Map<Int, Long>? {
        if (d.size < 31) return null
        val out = HashMap<Int, Long>()
        out[Status.ENCODING] = if (d[1].toInt() == 3 && d[0].toInt() != 5) 1 else 0     // mode 5 is taking a photo
        out[Status.DURATION] = num(d, 5, 2)
        out[Status.SPACE_KB] = num(d, 15, 4) * 1024
        out[Status.VIDEO_LEFT] = num(d, 23, 4)
        out[Status.HOT] = if (d[30] > 0) 1 else 0
        if (d.size > 37) out[Status.BATTERY] = d[37].toLong() and 0xFF
        return out
    }

    /** Bluetooth can split or join frames: this gives back every complete one with good checksums. */
    class Reader {
        private var b = ByteArray(0)
        fun add(v: ByteArray): List<Frame> {
            if (b.isEmpty() && v.isNotEmpty() && v[0].toInt() == 0x55) return emptyList()   // the Action 5 Pro's other messages
            b += v
            val out = ArrayList<Frame>()
            while (true) {
                val s = b.indexOf(0xAA.toByte())
                if (s < 0) { b = ByteArray(0); break }
                if (s > 0) b = b.copyOfRange(s, b.size)
                if (b.size < 12) break
                val n = num(b, 1, 2).toInt() and 0x3FF
                if (n < 18 || crc16(b, 10) != num(b, 10, 2).toInt()) { b = b.copyOfRange(1, b.size); continue }
                if (b.size < n) break
                if (crc32(b, n - 4) == num(b, n - 4, 4).toInt())
                    out.add(Frame(b[3].toInt() and 0xFF, num(b, 8, 2).toInt(), b[12].toInt() and 0xFF, b[13].toInt() and 0xFF, b.copyOfRange(14, n - 4)))
                b = b.copyOfRange(n, b.size)
            }
            return out
        }
    }
}
