package nl.sba.cam

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Open GoPro packets: the header gives the length, continuation packets have the top bit set. */
class Assembler {
    private val buf = ArrayList<Byte>()
    private var need = 0

    fun add(b: ByteArray): ByteArray? {
        if (b.isEmpty()) return null
        val h = b[0].toInt() and 0xFF
        if (h and 0x80 != 0) {
            if (need == 0) return null
            for (i in 1 until b.size) buf.add(b[i])
        } else {
            val u = { i: Int -> if (i < b.size) b[i].toInt() and 0xFF else 0 }
            val skip: Int
            when ((h shr 5) and 3) {
                0 -> { need = h and 0x1F; skip = 1 }
                1 -> { need = ((h and 0x1F) shl 8) or u(1); skip = 2 }
                else -> { need = (u(1) shl 8) or u(2); skip = 3 }
            }
            buf.clear()
            for (i in skip until b.size) buf.add(b[i])
        }
        if (need > 0 && buf.size >= need) {
            val out = buf.subList(0, need).toByteArray()
            buf.clear(); need = 0
            return out
        }
        return null
    }
}

/** Insta360 X3: unofficial commands worked out by hobbyists. Byte 7 is the message: 4 starts video, 5 stops it. */
object Insta {
    fun isName(n: String) = n.startsWith("X3") || n.startsWith("Insta360")
    fun shutter(on: Boolean) = byteArrayOf(0x10, 0, 0, 0, 0x04, 0, 0, if (on) 4 else 5, 0, 0x02, 0x01, 0, 0, 0x80.toByte(), 0, 0)

    // ---- reading what the X3 says. Only questions, nothing here changes anything on the camera
    const val STATUS = 15
    const val OPTIONS = 8
    /** Asks for the battery (11) and the card (20). Just fits in one Bluetooth packet. */
    val BATTERY_AND_CARD = byteArrayOf(0x08, 11, 0x08, 20)
    /** The greeting other apps send first. Only needed when the camera doesn't answer without it. */
    val HELLO = byteArrayOf(17, 0, 0, 0, 6, 0, 0) + "syNceNdinS".toByteArray()

    fun ask(code: Int, seq: Int, body: ByteArray = ByteArray(0)) = byteArrayOf((16 + body.size).toByte(), 0, 0, 0, 0x04, 0, 0, code.toByte(), (code shr 8).toByte(),
        0x02, seq.toByte(), (seq shr 8).toByte(), 0, 0x80.toByte(), 0, 0) + body

    /** The six characters that end its Bluetooth name: "X3 ABC123". */
    fun wakeCode(name: String) = Regex("X3 ([A-Za-z0-9]{6})").matchEntire(name.trim())?.groupValues?.get(1)
    /** What Insta360's own remote broadcasts to switch this camera on. Goes with Apple's company number, 0x4C. */
    fun wakeSignal(code: String) = byteArrayOf(0x02, 0x15, 0x09) + "ORBIT".toByteArray() + byteArrayOf(0x09, 0xFF.toByte(), 0x0F, 0) +
        code.toByteArray() + byteArrayOf(0, 0, 0, 0, 0xE4.toByte(), 0x01)

    /** One GPS position for the X3's video: time, latitude, longitude, speed in m/s, direction and height. */
    fun gps(seq: Int, ms: Long, lat: Double, lon: Double, speed: Double, course: Double, height: Double): ByteArray {
        val p = java.nio.ByteBuffer.allocate(53).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putLong(Math.floorDiv(ms, 1000L)).putShort(Math.floorMod(ms, 1000L).toShort()).put('A'.code.toByte())
            .putDouble(Math.abs(lat)).put((if (lat >= 0) 'N' else 'S').code.toByte())
            .putDouble(Math.abs(lon)).put((if (lon >= 0) 'E' else 'W').code.toByte())
            .putDouble(speed).putDouble(course).putDouble(height).array()
        return ask(53, seq, byteArrayOf(0x0A, 53) + p)
    }

    /** code is 200 for a good answer, or 0x2000 and up for something the camera tells by itself. */
    class Msg(val code: Int, val seq: Int, val body: ByteArray)

    /** Bluetooth delivers in pieces: the first four bytes of a message are its whole length. */
    class Reader {
        private var buf = ByteArray(0)
        /** On a link with small packets the X3 cuts its messages off. The next one then starts afresh and isn't the missing end. */
        private fun starts(v: ByteArray) = v.size >= 7 && num(v, 0, 4) in 7L..4096L && v[4] in 4..6 && v[5].toInt() == 0 && v[6].toInt() == 0
        fun add(v: ByteArray): List<Msg> {
            if (starts(v)) buf = ByteArray(0)
            buf += v
            val out = ArrayList<Msg>()
            while (buf.size >= 4) {
                val n = num(buf, 0, 4)
                if (n < 7 || n > 4096) { buf = ByteArray(0); break }   // lost a piece: start again
                if (buf.size < n) break
                if (n >= 16 && buf[4].toInt() == 4) out += Msg(num(buf, 7, 2).toInt(), num(buf, 10, 3).toInt(), buf.copyOfRange(16, n.toInt()))
                buf = buf.copyOfRange(n.toInt(), buf.size)
            }
            return out
        }
    }
    private fun num(b: ByteArray, at: Int, n: Int): Long { var v = 0L; for (i in n - 1 downTo 0) v = (v shl 8) or (b[at + i].toLong() and 0xFF); return v }

    /** Field number to value: a Long, or a ByteArray for a part with fields of its own. Null when it isn't readable. */
    fun fields(b: ByteArray): Map<Int, Any>? {
        var i = 0
        fun varint(): Long? { var v = 0L; var s = 0
            while (i < b.size && s < 64) { val x = b[i++].toLong(); v = v or ((x and 0x7F) shl s); if (x and 0x80 == 0L) return v; s += 7 }
            return null }
        val out = HashMap<Int, Any>()
        while (i < b.size) {
            val key = varint() ?: return null; val id = (key shr 3).toInt()
            when ((key and 7).toInt()) {
                0 -> out[id] = varint() ?: return null
                1 -> { if (i + 8 > b.size) return null; i += 8 }
                2 -> { val n = varint() ?: return null; if (n < 0 || n > b.size - i) return null; out[id] = b.copyOfRange(i, i + n.toInt()); i += n.toInt() }
                5 -> { if (i + 4 > b.size) return null; i += 4 }
                else -> return null
            }
        }
        return out
    }

    /** What it is doing: 0 is nothing. In an answer it is wrapped in field 1, in a message of its own it isn't. */
    fun state(body: ByteArray): Int? {
        val f = fields(body) ?: return null
        val inner = (f[1] as? ByteArray)?.let { fields(it) ?: return null } ?: f
        return ((inner[1] as? Long) ?: 0L).toInt()
    }
    private val FILMING = setOf(1, 2, 3, 7, 9, 12, 13, 17, 18, 19, 20, 21, 22, 23, 24)
    fun filming(state: Int) = state in FILMING

    private fun battery(b: Any?): Int? {
        val f = (b as? ByteArray)?.let { fields(it) } ?: return null
        val full = (f[3] as? Long)?.takeIf { it > 0 } ?: 100L
        return ((f[2] as? Long ?: return null) * 100 / full).toInt().takeIf { it in 0..100 }
    }
    /** Battery in percent and free card space in bytes, from the answer to BATTERY_AND_CARD. */
    fun batteryAndCard(body: ByteArray): Pair<Int?, Long?> {
        val o = (fields(body)?.get(2) as? ByteArray)?.let { fields(it) } ?: return null to null
        return battery(o[11]) to ((o[20] as? ByteArray)?.let { fields(it) }?.get(2) as? Long)
    }
    /** Battery from the message the camera sends when it changes. */
    fun batteryNews(body: ByteArray) = battery(fields(body)?.get(1))
}

object Status {
    const val HOT = 6
    const val ENCODING = 10
    const val DURATION = 13
    const val VIDEO_LEFT = 35
    const val SPACE_KB = 54
    const val BATTERY = 70
    val ALL = intArrayOf(HOT, ENCODING, DURATION, VIDEO_LEFT, SPACE_KB, BATTERY)

    /** Status replies are [query id, result, (id, length, value)...]. Null when it isn't one. */
    fun parse(p: ByteArray): Map<Int, Long>? {
        if (p.size < 2 || (p[0].toInt() and 0xFF) !in listOf(0x13, 0x53, 0x93)) return null
        val out = HashMap<Int, Long>()
        var i = 2
        while (i + 1 < p.size) {
            val id = p[i].toInt() and 0xFF
            val len = p[i + 1].toInt() and 0xFF
            if (i + 2 + len > p.size) break
            var v = 0L
            for (j in 0 until len) v = v * 256 + (p[i + 2 + j].toInt() and 0xFF)
            if (len > 0) out[id] = v
            i += 2 + len
        }
        return out
    }
}

/** Camera clocks show local time. "wall" is that local time as if it were UTC, in ms. */
object Clock {
    private val utc = TimeZone.getTimeZone("UTC")
    fun wall(t: Long, tz: TimeZone = TimeZone.getDefault()) = t + tz.getOffset(t)

    /** Reply to Get Date Time: the year sits at byte 3, or 2 on cameras that leave out the length. */
    fun parse(p: ByteArray): Long? {
        if (p.size < 2 || p[1].toInt() != 0) return null
        val u = { i: Int -> if (i < p.size) p[i].toInt() and 0xFF else 0 }
        val o = listOf(3, 2).firstOrNull { (u(it) shl 8 or u(it + 1)) in 2000..2100 && p.size >= it + 7 } ?: return null
        return java.util.GregorianCalendar(utc).apply {
            clear(); set((u(o) shl 8) or u(o + 1), u(o + 2) - 1, u(o + 3), u(o + 4), u(o + 5), u(o + 6))
        }.timeInMillis
    }

    private fun fields(wall: Long): ByteArray {
        val c = java.util.GregorianCalendar(utc).apply { timeInMillis = wall }
        val y = c.get(1)
        return intArrayOf(y shr 8, y and 255, c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH),
            c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE), c.get(java.util.Calendar.SECOND)).map { it.toByte() }.toByteArray()
    }
    fun setDateTime(wall: Long) = byteArrayOf(0x0D, 0x07) + fields(wall)
    /** For cameras that refuse the command above: adds the offset from UTC and summer time. */
    fun setLocal(wall: Long, tz: TimeZone = TimeZone.getDefault()): ByteArray {
        val now = wall - tz.getOffset(wall)
        val off = tz.getOffset(now) / 60000
        return byteArrayOf(0x0F, 0x0A) + fields(wall) + byteArrayOf((off shr 8).toByte(), off.toByte(), if (tz.inDaylightTime(Date(now))) 1 else 0)
    }

    /** Far enough off to be worth setting. */
    fun isOff(err: Long) = Math.abs(err) >= 500

    /** err = camera minus GPS, in ms */
    fun describe(err: Long, ref: String): String {
        val a = Math.abs(err)
        if (!isOff(err)) return "Clock matches $ref"
        val s = (a + 500) / 1000
        val size = if (a < 10_000) String.format(Locale.US, "%.1f s", a / 1000.0) else if (s < 120) "$s s"
            else if (s < 86400) "${s / 3600}h ${s / 60 % 60}m ${s % 60}s" else "${s / 86400} days"
        return "Clock $size ${if (err < 0) "behind" else "ahead of"} $ref"
    }
}

/**
 * The ride is kept as plain lines while it happens, so a crash loses nothing:
 *   P,time,lat,lon,ele,speed,accuracy     E,time,lat,lon,text
 */
object RideFile {
    fun point(t: Long, lat: Double, lon: Double, ele: Double?, speed: Float?, acc: Float?) =
        String.format(Locale.US, "P,%d,%.7f,%.7f,%s,%s,%s", t, lat, lon,
            ele?.let { String.format(Locale.US, "%.1f", it) } ?: "",
            speed?.let { String.format(Locale.US, "%.2f", it) } ?: "",
            acc?.let { String.format(Locale.US, "%.1f", it) } ?: "")

    fun event(t: Long, lat: Double?, lon: Double?, text: String) =
        "E,$t,${lat?.let { String.format(Locale.US, "%.7f", it) } ?: ""}," +
            "${lon?.let { String.format(Locale.US, "%.7f", it) } ?: ""},${text.replace(Regex("[\\r\\n]"), " ")}"

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .filter { it >= ' ' }

    fun iso(t: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(t))

    /** GPX 1.1. A gap of more than 30 s starts a new segment, so gaps aren't drawn as straight lines. */
    fun toGpx(lines: Sequence<String>, name: String): String {
        val wpt = StringBuilder()
        val trk = StringBuilder()
        var last = 0L
        var open = false
        for (l in lines) {
            val f = l.split(",", limit = if (l.startsWith("E")) 5 else 7)
            val t = f.getOrNull(1)?.toLongOrNull() ?: continue
            if (f[0] == "P" && f.size == 7) {
                if (f[2].toDoubleOrNull() == null || f[3].toDoubleOrNull() == null) continue
                if (!open || t - last > 30_000) {
                    if (open) trk.append("</trkseg>\n")
                    trk.append("<trkseg>\n"); open = true
                }
                last = t
                trk.append("<trkpt lat=\"${f[2]}\" lon=\"${f[3]}\">")
                if (f[4].isNotEmpty()) trk.append("<ele>${f[4]}</ele>")
                trk.append("<time>${iso(t)}</time>")
                if (f[5].isNotEmpty() || f[6].isNotEmpty()) {
                    trk.append("<extensions>")
                    if (f[5].isNotEmpty()) trk.append("<sba:speed>${f[5]}</sba:speed>")
                    if (f[6].isNotEmpty()) trk.append("<sba:accuracy>${f[6]}</sba:accuracy>")
                    trk.append("</extensions>")
                }
                trk.append("</trkpt>\n")
            } else if (f[0] == "E" && f.size == 5) {
                if (f[2].isEmpty() || f[3].isEmpty()) wpt.append("<!-- ${iso(t)} ${esc(f[4]).replace("--", "- ")} (no GPS yet) -->\n")
                else wpt.append("<wpt lat=\"${f[2]}\" lon=\"${f[3]}\"><time>${iso(t)}</time><name>${esc(f[4])}</name></wpt>\n")
            }
        }
        if (open) trk.append("</trkseg>\n")
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<gpx version=\"1.1\" creator=\"SBA Cam GPS\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:sba=\"https://garyknight1965.github.io/sba-camera-remote/\">\n" +
            "$wpt<trk><name>${esc(name)}</name>\n$trk</trk>\n</gpx>\n"
    }
}

/** Takes the start and finish out of a ride made by RideFile, so a shared file doesn't lead to the front door. */
object Trim {
    private val spot = Regex("lat=\"(-?[0-9.]+)\" lon=\"(-?[0-9.]+)\"")
    private fun at(l: String) = spot.find(l)?.let { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }
    fun metres(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val k = Math.cos(Math.toRadians((a.first + b.first) / 2))
        return 111_320 * Math.hypot(a.first - b.first, (a.second - b.second) * k)
    }

    /**
     * Drops everything within [radius] metres of where the ride started or finished, also when it only passed by later.
     * Uses the first and last ten points, because the very first fix can be off. Null when nothing would be left.
     */
    fun gpx(text: String, radius: Double = 500.0): String? {
        val lines = text.lines()
        val pts = lines.filter { it.startsWith("<trkpt") }.mapNotNull { at(it) }
        val near = pts.take(10) + pts.takeLast(10)
        fun hide(l: String): Boolean { val p = at(l) ?: return true; return near.any { metres(it, p) < radius } }
        val out = StringBuilder(); var open = false; var left = 0
        for (l in lines) when {
            l.startsWith("<trkpt") -> if (hide(l)) { if (open) out.append("</trkseg>\n"); open = false }
                else { if (!open) out.append("<trkseg>\n"); open = true; left++; out.append(l).append('\n') }
            l.startsWith("<trkseg") || l.startsWith("</trkseg") -> { if (open) out.append("</trkseg>\n"); open = false }
            l.startsWith("<wpt") -> if (!hide(l)) out.append(l).append('\n')
            l.startsWith("<!--") || l.isEmpty() -> {}
            else -> out.append(l).append('\n')
        }
        return if (left < 2) null else out.toString()
    }
}

/** Erasing the card. Only for models that GoPro lists for this command, so the camera's own answer decides. */
object Erase {
    const val COMMAND = 0x41      // "Delete all files from the SD card by formatting it"
    const val INFO = 0x3C
    private val models = mapOf(55 to "HERO9 Black", 57 to "HERO10 Black", 58 to "HERO11 Black", 60 to "HERO11 Black Mini", 62 to "HERO12 Black", 65 to "HERO13 Black")

    /** The model from a hardware info answer: [0x3C, 0, length, model number, ...]. Null unless it's one we may erase. */
    fun model(p: ByteArray?): String? {
        if (p == null || p.size < 4 || p[0].toInt() != INFO || p[1].toInt() != 0) return null
        val n = p[2].toInt()
        if (n !in 1..4 || p.size < 3 + n) return null
        var v = 0L
        for (i in 0 until n) v = v * 256 + (p[3 + i].toInt() and 0xFF)
        return if (v > Int.MAX_VALUE) null else models[v.toInt()]
    }
}

object Version {
    /** GitHub doesn't list releases in order, so look at all of them. Null when nothing is newer than [current]. */
    fun latest(tags: List<String>, current: String): String? = tags.filter { it.startsWith("android-v") }
        .map { it.removePrefix("android-v") }.filter { newer(it, current) }.reduceOrNull { a, b -> if (newer(b, a)) b else a }
    fun newer(a: String, b: String): Boolean {
        val x = a.split(".").map { it.toIntOrNull() ?: 0 }; val y = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }
}

object OtherApps {
    private val packages = setOf("com.gopro.smarty", "dji.mimo", "mimo.sz", "com.arashivision.insta360akiko")
    private val names = listOf("gopro", "dji mimo", "insta360")
    fun isCameraApp(name: String, pkg: String) = pkg in packages || names.any { name.lowercase().contains(it) }
}
