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
