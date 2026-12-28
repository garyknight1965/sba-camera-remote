package nl.sba.cam

import org.junit.Assert.*
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

class LogicTest {
    private fun b(vararg v: Int) = v.map { it.toByte() }.toByteArray()

    @Test fun singlePacket() = assertArrayEquals(b(1, 0), Assembler().add(b(2, 1, 0)))

    @Test fun splitPacket() {
        val a = Assembler(); val full = ByteArray(30) { it.toByte() }
        assertNull(a.add(b(0x20, 30) + full.copyOfRange(0, 18)))
        assertArrayEquals(full, a.add(b(0x80) + full.copyOfRange(18, 30)))
    }

    @Test fun statusValues() {
        val s = Status.parse(b(0x53, 0, 10, 1, 1, 70, 1, 88, 54, 4, 0, 16, 0, 0))!!
        assertEquals(1L, s[Status.ENCODING]); assertEquals(88L, s[Status.BATTERY]); assertEquals(1048576L, s[Status.SPACE_KB])
        assertNull(Status.parse(b(2, 0)))
    }

    @Test fun clockRoundTrip() {
        val tz = java.util.TimeZone.getTimeZone("Europe/Amsterdam")
        val t = java.time.Instant.parse("2026-12-27T22:17:05Z").toEpochMilli()
        val w = Clock.wall(t, tz)
        assertArrayEquals(b(0x0D, 7, 0x07, 0xEA, 12, 27, 23, 17, 5), Clock.setDateTime(w))
        assertArrayEquals(b(0x0F, 10, 0x07, 0xEA, 12, 27, 23, 17, 5, 0, 60, 0), Clock.setLocal(w, tz))
        val summer = java.time.Instant.parse("2027-05-01T08:00:00Z").toEpochMilli()
        assertArrayEquals(b(0x0F, 10, 0x07, 0xEB, 5, 1, 10, 0, 0, 0, 120, 1), Clock.setLocal(Clock.wall(summer, tz), tz))
        assertEquals(w, Clock.parse(b(0x0E, 0, 8, 0x07, 0xEA, 12, 27, 23, 17, 5, 7)))
        assertEquals(w, Clock.parse(b(0x0E, 0, 0x07, 0xEA, 12, 27, 23, 17, 5)))
        assertNull(Clock.parse(b(0x0E, 2)))
    }

    @Test fun x3CommandsMatchTheWebApp() {
        assertArrayEquals(b(0x10, 0, 0, 0, 4, 0, 0, 4, 0, 2, 1, 0, 0, 0x80, 0, 0), Insta.shutter(true))
        assertArrayEquals(b(0x10, 0, 0, 0, 4, 0, 0, 5, 0, 2, 1, 0, 0, 0x80, 0, 0), Insta.shutter(false))
        assertTrue(Insta.isName("X3 ABC123")); assertFalse(Insta.isName("GoPro 1234"))
    }

    @Test fun clockWords() {
        assertEquals("Clock matches GPS", Clock.describe(-300, "GPS"))
        assertEquals("Clock 7.2 s behind GPS", Clock.describe(-7200, "GPS"))
        assertEquals("Clock 1h 0m 7s ahead of GPS", Clock.describe(3607000, "GPS"))
    }

    @Test fun gpxIsValidAndSplitsAtGaps() {
        val l = sequenceOf(
            RideFile.event(1000, null, null, "REC -- pressed"),
            RideFile.point(1000, 51.98, 5.91, 20.0, 1f, 4f), RideFile.point(2000, 51.981, 5.91, null, null, null),
            RideFile.event(2500, 51.98, 5.91, "HERO13 & co, <x>: recording started"),
            RideFile.point(90000, 51.99, 5.92, 21.0, 2f, 3f), "P,95")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(RideFile.toGpx(l, "Test & ride").byteInputStream())
        assertEquals(3, doc.getElementsByTagName("trkpt").length)
        assertEquals(2, doc.getElementsByTagName("trkseg").length)
        assertEquals("HERO13 & co, <x>: recording started", (doc.getElementsByTagName("wpt").item(0) as org.w3c.dom.Element).getElementsByTagName("name").item(0).textContent)
        assertEquals("1970-01-01T00:00:01.000Z", doc.getElementsByTagName("time").item(1).textContent)
    }
}
