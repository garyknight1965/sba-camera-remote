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
