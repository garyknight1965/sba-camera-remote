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
        assertFalse(Clock.isOff(499)); assertTrue(Clock.isOff(-500)); assertEquals("Clock 0.5 s behind GPS", Clock.describe(-500, "GPS"))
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

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun djiReadsAndMakesDjisOwnSample() {   // a frame from DJI's demo code
        val f = hex("AA330002000000000100982F00197856341206383456789ABC00000000000000000000000000000000FE1F00000000796C667C")
        val got = Dji.Reader().add(f).single()
        assertEquals(0x00, got.set); assertEquals(0x19, got.id); assertEquals(1, got.seq)
        assertArrayEquals(f, Dji.frame(0x00, 0x19, got.d, 0x02, 1))
        val hello = Dji.hello(hex("383456789ABC"), 0x1FFE, true)
        assertArrayEquals(f, Dji.frame(0x00, 0x19, hello, 0x02, 1))
    }

    @Test fun djiFramesSplitJoinedAndDamaged() {
        val a = Dji.frame(0x1D, 0x03, Dji.shutter(true), 1, 7); val c = Dji.frame(0x1D, 0x03, Dji.shutter(false), 1, 8)
        val r = Dji.Reader(); val both = b(1, 2, 0xAA) + a + c
        val out = both.toList().chunked(5).flatMap { r.add(it.toByteArray()) }
        assertEquals(listOf(7, 8), out.map { it.seq })
        assertEquals(0, out[0].d[4].toInt()); assertEquals(1, out[1].d[4].toInt())
        val bad = a.copyOf(); bad[15] = 99
        assertEquals(listOf(8), Dji.Reader().add(bad + c).map { it.seq })
    }

    @Test fun djiStatus() {
        val d = ByteArray(38); d[0] = 1; d[1] = 3; d[5] = 65; d[16] = 4; d[23] = 0x10; d[24] = 0x0E; d[30] = 1; d[37] = 77
        val s = Dji.status(d)!!
        assertEquals(1L, s[Status.ENCODING]); assertEquals(65L, s[Status.DURATION]); assertEquals(1048576L, s[Status.SPACE_KB])
        assertEquals(3600L, s[Status.VIDEO_LEFT]); assertEquals(1L, s[Status.HOT]); assertEquals(77L, s[Status.BATTERY])
        assertNull(Dji.status(ByteArray(10)))
        assertTrue(Dji.isCamera(b(0x12, 0, 0xFA))); assertFalse(Dji.isCamera(b(0x12, 0, 1)))
    }

    /** Runs the watch every 5 s and gives what it said, with the second it said it. */
    private fun run(w: Watch, from: Int, to: Int, speed: Float? = 20f, gps: Long? = 0, limit: Int = 45, cams: (Int) -> List<Cam>) =
        (from..to step 5).flatMap { s -> w.check(1_000_000L + s * 1000, cams(s), speed, gps, limit, true).map { s to it } }
    private fun g(ready: Boolean = true, rec: Boolean = true, bat: Long? = 80, left: Long? = 9000) = Cam("a", "HERO13", false, ready, rec, bat, left)

    @Test fun saysWhenACameraStopsByItself() {
        val w = Watch()
        assertEquals(listOf(30 to "HERO13 stopped recording"), run(w, 0, 60) { listOf(g(rec = it < 30)) })
        val x = Watch(); run(x, 0, 25) { listOf(g()) }; x.asked("a", false, 1_026_000)
        assertEquals(emptyList<Any>(), run(x, 30, 90) { listOf(g(rec = false)) })
        val y = Watch(); y.asked("a", true, 1_000_000)
        assertEquals("HERO13 did not start recording", run(y, 0, 60) { listOf(g(rec = false)) }.single().second)
    }

    @Test fun saysWhenTheLinkIsLostButNotForAShortDrop() {
        assertEquals(emptyList<Any>(), run(Watch(), 0, 60) { listOf(g(ready = it !in 20..30)) })
        val said = run(Watch(), 0, 90) { listOf(g(ready = it !in 20..60)) }.map { it.second }
        assertEquals(listOf("Lost connection to HERO13. Check its battery", "HERO13 is connected again"), said)
    }

    @Test fun missedStopIsSentWhenTheCameraIsBack() {
        val w = Watch(); run(w, 0, 20) { listOf(g()) }
        run(w, 25, 25) { listOf(g(ready = false)) }
        w.asked("a", false, 1_026_000); assertEquals(setOf("a"), w.owed)
        val said = run(w, 30, 400) { listOf(g(ready = false)) }.map { it.second }
        assertEquals(List(3) { "HERO13 missed the stop. It may still be recording" }, said)
        assertEquals("HERO13 is connected again", run(w, 405, 405) { listOf(g()) }.single().second)
        assertEquals(emptyList<String>(), w.resend)
        run(w, 410, 410) { listOf(g()) }; assertEquals(listOf("a"), w.resend)
        assertEquals("HERO13 has stopped now", run(w, 415, 500) { listOf(g(rec = false)) }.single().second)
        assertTrue(w.owed.isEmpty() && w.resend.isEmpty())
    }

    @Test fun missedStopIsDroppedOrGivenUp() {
        val w = Watch(); run(w, 0, 20) { listOf(g()) }; w.asked("a", false, 1_021_000); w.asked("a", true, 1_022_000)
        run(w, 25, 100) { listOf(g()) }; assertTrue(w.owed.isEmpty() && w.resend.isEmpty())
        w.asked("a", false, 1_100_000); w.dropStop("a"); assertTrue(w.owed.isEmpty())
        w.asked("a", false, 1_100_000); var n = 0
        val said = (105..200 step 5).flatMap { s -> run(w, s, s) { listOf(g()) }.also { n += w.resend.size } }.map { it.second }
        assertEquals(3, n); assertEquals(listOf("HERO13 won't stop. Stop it by hand"), said)
    }

    @Test fun batteryCheckAtRec() {
        val w = Watch(); val l = listOf(g(rec = false, bat = 18), Cam("b", "Hero 4K", false, true, false, 80), Cam("x", "X3", true, true, false))
        assertEquals(listOf("HERO13 battery is only 18 percent"), w.atStart(l))
        assertEquals(emptyList<Any>(), run(w, 0, 60) { listOf(g(bat = 18)) })
        assertEquals("HERO13 battery 10 percent", run(w, 65, 90) { listOf(g(bat = 10)) }.single().second)
    }

    @Test fun batteryAndCardOnceEach() {
        val said = run(Watch(), 0, 400) { listOf(g(bat = 25L - it / 20, left = 2100L - it * 4)) }.map { it.second }
        assertEquals(2, said.count { "battery" in it }); assertEquals(2, said.count { "card" in it })
        assertTrue("HERO13 battery 20 percent" in said)
    }

    @Test fun x3Reminder() {
        val said = run(Watch(), 0, 4000, limit = 45) { listOf(Cam("x", "X3", true, true, true, usedMs = it * 1000L)) }.map { it.second }
        assertEquals(listOf("Check the X3 battery. It has filmed for 45 minutes", "Check the X3 battery. It has filmed for 60 minutes"), said)
        assertEquals(emptyList<Any>(), run(Watch(), 0, 4000, limit = 0) { listOf(Cam("x", "X3", true, true, true, usedMs = it * 1000L)) })
    }

    @Test fun forgotToRecordOrToStop() {
        val w = Watch()
        assertEquals(listOf(120 to "You're riding and no camera is recording"), run(w, 0, 1200) { listOf(g(rec = false)) })
        assertEquals("You're riding and no cameras are connected", run(Watch(), 0, 600) { listOf(g(false, false)) }.single().second)
        assertEquals(emptyList<Any>(), run(Watch(), 0, 600) { emptyList() })
        assertEquals(listOf(600 to "You've been stopped for 10 minutes and a camera is still recording"), run(Watch(), 0, 1500, speed = 0f) { listOf(g()) })
    }

    @Test fun gpsLostAndBack() {
        val w = Watch()
        assertEquals("GPS lost", run(w, 0, 100, speed = null, gps = 61_000) { listOf(g()) }.single().second)
        assertEquals("GPS is back", run(w, 105, 200) { listOf(g()) }.single().second)
        assertEquals(emptyList<Any>(), run(Watch(), 0, 100, speed = null, gps = null) { emptyList() })
    }

    @Test fun onlyErasesListedModels() {
        fun info(vararg model: Int) = b(0x3C, 0, model.size) + b(*model) + b(5) + "HERO?".toByteArray()
        assertEquals("HERO13 Black", Erase.model(info(0, 0, 0, 65))); assertEquals("HERO9 Black", Erase.model(info(55)))
        assertNull(Erase.model(info(0, 0, 0, 66))); assertNull(Erase.model(info(1, 0, 0, 65)))
        assertNull(Erase.model(null)); assertNull(Erase.model(b(0x3C, 2))); assertNull(Erase.model(b(0x3C, 0, 4, 0, 0, 65))); assertNull(Erase.model(b(0x41, 0, 1, 65)))
    }

    @Test fun versions() {
        assertTrue(Version.newer("0.10", "0.9")); assertTrue(Version.newer("0.4.1", "0.4")); assertFalse(Version.newer("0.4", "0.4")); assertFalse(Version.newer("0.3", "0.4"))
    }

    @Test fun offersTheNewestVersion() {
        val tags = listOf("signing-key", "android-v0.8", "android-v0.6", "android-v0.5", "android-v0.10", "android-v0.9", "android-v0.4")
        assertEquals("0.10", Version.latest(tags, "0.6")); assertEquals("0.10", Version.latest(tags, "0.9")); assertNull(Version.latest(tags, "0.10"))
    }

    @Test fun preRideCheck() {
        val x3 = Cam("x", "X3", true, true, false, usedMs = 1_200_000); val off = Cam("b", "Hero 4K", false, false, false, 80, 9000)
        assertEquals(listOf("Ready to ride", "HERO13 battery 80 percent, room for 2 hours 30 minutes", "GPS is ready"), PreRide.report(listOf(g(rec = false)), true))
        assertEquals(listOf("Nearly ready", "X3 is connected. Check its battery and card yourself. It has filmed for 20 minutes on this battery", "GPS is ready"), PreRide.report(listOf(x3), true))
        assertEquals(listOf("Not ready yet", "HERO13 battery 25 percent, that's low, room for 10 minutes, that's not much", "Hero 4K is not connected", "No GPS yet"),
            PreRide.report(listOf(g(rec = false, bat = 25, left = 600), off), false))
        assertEquals("HERO13 battery unknown, card unknown", PreRide.report(listOf(g(bat = 0, left = null)), true)[1])
    }

    @Test fun missingCameraAtRec() {
        val w = Watch(); val off = Cam("b", "Hero 4K", false, false, false); val x = Cam("x", "X3", true, false, false)
        assertEquals("Hero 4K and X3 are not connected", w.missing(listOf(g(), off, x), true))
        assertNull(w.missing(listOf(g(), off, x), false))
        assertNull(w.missing(listOf(g(), Cam("b", "Hero 4K", false, true, false), x), false))
        assertEquals("Hero 4K is not connected", w.missing(listOf(g(), off, x), false))
        assertEquals("Hero 4K is not connected", w.missing(listOf(g(), off), true))
    }

    @Test fun trimHidesStartAndFinish() {
        // 5 km east, then back past the start (home) and 3 km west
        val lon = (0..100).map { 5.9 + it * 0.00073 } + (1..160).map { 5.973 - it * 0.00073 }
        val l = sequenceOf(RideFile.event(1000, 52.0, 5.9, "REC pressed"), RideFile.event(1500, null, null, "early")) +
            lon.asSequence().mapIndexed { i, x -> RideFile.point(2000L + i * 1000, 52.0, x, 10.0, 14f, 5f) } + sequenceOf(RideFile.event(60000, 52.0, 5.95, "GOOD BIT 1"))
        val full = RideFile.toGpx(l, "Ride"); val cut = Trim.gpx(full)!!
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(cut.byteInputStream())
        val p = doc.getElementsByTagName("trkpt"); assertTrue(p.length in 150..250)
        for (i in 0 until p.length) { val e = p.item(i) as org.w3c.dom.Element; val here = e.getAttribute("lat").toDouble() to e.getAttribute("lon").toDouble()
            assertTrue(Trim.metres(here, 52.0 to 5.9) >= 500 && Trim.metres(here, 52.0 to lon.last()) >= 500) }
        assertEquals(2, doc.getElementsByTagName("trkseg").length)
        assertEquals(1, doc.getElementsByTagName("wpt").length); assertFalse(cut.contains("early"))
        assertNull(Trim.gpx(RideFile.toGpx((0..50).asSequence().map { RideFile.point(it * 1000L, 52.0, 5.9, null, null, null) }, "Home")))
    }

    @Test fun lateCameraIsMentionedOnce() {
        fun late(ready: Boolean, rec: Boolean = false) = Cam("b", "Hero 4K", false, ready, rec, 80)
        val w = Watch()
        assertEquals(listOf(40 to "Hero 4K is connected but not recording"), run(w, 0, 200) { listOf(g(), late(it >= 30)) })
        val started = Watch(); run(started, 0, 30) { listOf(g(), late(it >= 30)) }; started.asked("b", true, 1_031_000)
        assertEquals(emptyList<Any>(), run(started, 35, 100) { listOf(g(), late(true, true)) })
        val before = Watch(); assertEquals(emptyList<Any>(), run(before, 0, 60) { listOf(g(rec = false), late(true)) })
        val x = Watch(); assertEquals("X3 is connected. Check if it is recording", run(x, 0, 60) { listOf(g(), Cam("x", "X3", true, it >= 20, false)) }.single().second)
    }

    @Test fun otherCameraApps() {
        assertTrue(OtherApps.isCameraApp("GoPro Quik", "x")); assertTrue(OtherApps.isCameraApp("Quik", "com.gopro.smarty")); assertTrue(OtherApps.isCameraApp("DJI Mimo", "x"))
        assertFalse(OtherApps.isCameraApp("DJI Fly", "dji.go.v5")); assertFalse(OtherApps.isCameraApp("SBA Cam GPS", "nl.sba.cam"))
    }

    @Test fun x3ThatReports() {
        fun x(bat: Long?, free: Long? = 510, rec: Boolean = false, used: Long = 0, ready: Boolean = true) = Cam("x", "X3", true, ready, rec, bat, usedMs = used, freeGb = free)
        assertEquals(listOf("Ready to ride", "X3 battery 80 percent, 510 gigabytes free", "GPS is ready"), PreRide.report(listOf(x(80)), true))
        assertEquals(listOf("Not ready yet", "X3 battery 25 percent, that's low, 12 gigabytes free, that's not much", "GPS is ready"), PreRide.report(listOf(x(25, 12)), true))
        assertEquals("Nearly ready", PreRide.report(listOf(x(80, null)), true)[0])
        // the real level instead of the 45 minutes
        assertEquals(listOf("X3 battery 20 percent", "X3 battery 10 percent"), run(Watch(), 0, 4000, limit = 45) { listOf(x(100L - it / 40, rec = true, used = it * 1000L)) }.map { it.second })
        // its connection drops and comes back after an hour of filming: no old reminder in between
        assertEquals(emptyList<Any>(), run(Watch(), 0, 60, limit = 45) { listOf(x(if (it in 20..34) null else 70, ready = it !in 20..29, used = 3_600_000)) })
        // it stops reporting: back to counting
        assertEquals("Check the X3 battery. It has filmed for 60 minutes", run(Watch(), 0, 100, limit = 45) { listOf(x(if (it < 20) 70 else null, rec = true, used = 3_600_000)) }.single().second)
        assertEquals(listOf("X3 battery is only 28 percent"), Watch().atStart(listOf(x(28))))
        assertEquals("X3 is not recording, battery 80 percent", Confirm.status(listOf(x(80))))
    }
    private val x3on = Cam("x", "X3", true, true, true); private val hero = Cam("b", "Hero 4K", false, true, true, 70)

    @Test fun saysThatItWorked() {
        val c = Confirm(); assertNull(c.check(0, listOf(g())))
        c.expect(listOf("a", "b", "x"), true, 1000)
        assertNull(c.check(2000, listOf(g(), Cam("b", "Hero 4K", false, true, false), x3on)))
        assertEquals("2 cameras recording. Start sent to X3", c.check(3000, listOf(g(), hero, x3on))); assertNull(c.check(4000, listOf(g(), hero, x3on)))
        c.expect(listOf("a", "b"), true, 1000)
        assertEquals("Only HERO13 recording", c.check(9000, listOf(g(), Cam("b", "Hero 4K", false, true, false))))
        c.expect(listOf("a"), true, 1000); assertNull(c.check(9000, listOf(g(rec = false))))
        c.expect(listOf("a"), false, 1000); assertEquals("HERO13 has stopped", c.check(1500, listOf(g(rec = false))))
        c.expect(listOf("x"), true, 1000); assertEquals("Start sent to X3", c.check(1500, listOf(x3on)))
        assertEquals("HERO13 is recording, battery 80 percent. Start was sent to X3. Hero 4K is not connected", Confirm.status(listOf(g(), x3on, Cam("b", "Hero 4K", false, false, false))))
    }

    @Test fun startsBySpeed() {
        fun at(a: AutoStart, from: Int, to: Int, v: Float?, rec: Boolean = false, ready: Boolean = true, limit: Float = 8f) =
            (from..to step 5).filter { a.check(1000L + it * 1000, v, rec, ready, limit) }
        val a = AutoStart()
        assertEquals(emptyList<Int>(), at(a, 0, 60, 3f)); assertEquals(listOf(75), at(a, 65, 200, 15f))
        a.stopped(); assertEquals(emptyList<Int>(), at(a, 205, 500, 15f))                     // never undoes a STOP
        assertEquals(emptyList<Int>(), at(a, 505, 600, 0f) + at(a, 605, 700, 15f))             // a traffic light isn't a break
        assertEquals(emptyList<Int>(), at(a, 705, 1010, 0f)); assertEquals(listOf(1025), at(a, 1015, 1100, 15f))
        assertEquals(emptyList<Int>(), at(AutoStart(), 0, 600, 30f, limit = 0f))               // off
        assertEquals(emptyList<Int>(), at(AutoStart(), 0, 600, 30f, rec = true)); assertEquals(emptyList<Int>(), at(AutoStart(), 0, 600, null))
        val own = AutoStart(); assertEquals(listOf(30), (0..100 step 5).filter { own.check(1000L + it * 1000, 15f, false, true, 8f, 30_000, 60_000) })
        (105..165 step 5).forEach { own.check(1000L + it * 1000, 0f, false, true, 8f, 30_000, 60_000) }
        assertEquals(listOf(200), (170..300 step 5).filter { own.check(1000L + it * 1000, 15f, false, true, 8f, 30_000, 60_000) })   // a break of one minute
        val late = AutoStart(); at(late, 0, 100, 15f, ready = false); assertEquals(listOf(105), at(late, 105, 200, 15f))
    }

    private fun a(rec: Boolean, ready: Boolean = true) = Cam("a", "HERO13", false, ready, rec)
    private fun c4(rec: Boolean, ready: Boolean = true) = Cam("b", "Hero 4K", false, ready, rec)
    private fun x(rec: Boolean, ready: Boolean = true) = Cam("x", "X3", true, ready, rec)
    private fun Together.at(s: Int, vararg l: Cam, owed: Set<String> = emptySet(), on: Boolean = true) = check(100_000L + s * 1000, l.toList(), owed, on)
    private val none = emptyList<String>()

    @Test fun oneStartsAll() {
        val w = Together(); assertEquals(none, w.at(0, a(false), c4(false), x(false))); assertEquals(none, w.at(5, a(false), c4(false), x(false)))
        assertEquals(listOf("b", "x"), w.at(7, a(true), c4(false), x(false)))
        assertEquals(none, w.at(8, a(true), c4(false), x(true))); assertEquals(none, w.at(9, a(true), c4(true), x(true)))
        assertEquals(none, w.at(60, a(false), c4(true), x(true)))                                        // stops by itself: stays off
        w.riderStopped("b"); assertEquals(none, w.at(70, a(false), c4(false), x(true)))
        val y = Together(); y.at(0, a(false), x(false)); y.at(5, a(false), x(false)); assertEquals(listOf("a"), y.at(6, a(false), x(true)))   // X3 started in the app
        val off = Together(); off.at(0, a(false), c4(false), on = false); off.at(5, a(false), c4(false), on = false)
        assertEquals(none, off.at(6, a(true), c4(false), on = false))
        val before = Together(); before.at(0, a(false), c4(false)); assertEquals(none, before.at(1, a(true), c4(false))); assertEquals(none, before.at(20, a(true), c4(false)))  // was filming when it connected
    }

    @Test fun recAndStopForAllAreLeftAlone() {
        val w = Together(); w.at(0, a(false), c4(false)); w.at(5, a(false), c4(false)); w.started(listOf("a", "b"), 106_000)
        assertEquals(none, w.at(7, a(true), c4(false))); assertEquals(none, w.at(12, a(true), c4(false))); assertEquals(none, w.at(30, a(true), c4(false)))
        w.at(35, a(true), c4(true)); w.stopped(140_000)
        assertEquals(none, w.at(41, a(false), c4(true), owed = setOf("b"))); assertEquals(none, w.at(60, a(false), c4(true)))   // b won't stop
        w.at(65, a(false), c4(false)); assertEquals(listOf("b"), w.at(70, a(true), c4(false)))
        val q = Together(); q.at(0, a(false), c4(false)); q.at(5, a(false), c4(false)); q.stopped(106_000); assertEquals(none, q.at(7, a(true), c4(false)))
    }

    @Test fun lateGoProJoins() {
        fun go(): Together { val w = Together(); w.at(0, a(false), c4(false), x(false)); w.at(5, a(false), c4(false), x(false)); w.at(6, a(true), c4(false), x(false)); w.at(8, a(true), c4(true), x(true)); return w }
        val w = go(); w.at(20, a(true), c4(false), x(true)); w.at(25, a(true), c4(false, false), x(true))   // empty battery: stops, then gone
        assertEquals(none, w.at(90, a(true), c4(false), x(true))); assertEquals(listOf("b"), w.at(94, a(true), c4(false), x(true)))
        assertEquals(none, w.at(99, a(true), c4(false), x(true)))                                          // tries once
        val cut = go(); cut.at(20, a(true), c4(true, false), x(true)); cut.at(80, a(true), c4(true), x(true))   // battery pulled out: old answer first
        assertEquals(none, cut.at(81, a(true), c4(false), x(true))); assertEquals(listOf("b"), cut.at(85, a(true), c4(false), x(true)))
        val mine = go(); mine.riderStopped("b"); mine.at(20, a(true), c4(false), x(true)); mine.at(25, a(true), c4(false, false), x(true)); mine.at(90, a(true), c4(false), x(true))
        assertEquals(none, mine.at(95, a(true), c4(false), x(true)))
        val x3 = go(); x3.at(20, a(true), c4(true), x(true, false)); x3.at(80, a(true), c4(true), x(false)); assertEquals(none, x3.at(90, a(true), c4(true), x(false)))
        val home = go(); home.at(20, a(true, false), c4(false), x(false)); home.at(90, a(true, false), c4(false, false), x(false)); home.at(200, a(true, false), c4(false), x(false))
        assertEquals(none, home.at(210, a(true, false), c4(false), x(false)))                              // nothing is filming any more
    }

    @Test fun x3AfterABatteryChange() {
        val w = Watch(); run(w, 0, 20) { listOf(g(), x(true)) }
        assertEquals("Lost connection to X3. Check its battery", run(w, 25, 60) { listOf(g(), x(true, false)) }.single().second)
        assertEquals(listOf(65 to "X3 is connected again. Check that it is recording"), run(w, 65, 200) { listOf(g(), x(false)) })
        val short = Watch(); run(short, 0, 20) { listOf(g(), x(true)) }; run(short, 25, 25) { listOf(g(), x(true, false)) }
        assertEquals(listOf(30 to "X3 is connected again. Check that it is recording"), run(short, 30, 200) { listOf(g(), x(false)) })
    }

    private fun r(rec: Boolean, ready: Boolean = true) = Cam("x", "X3", true, ready, rec, if (ready) 80 else null)   // an X3 that reports
    @Test fun x3SaysWhetherItFilms() {
        val own = Together(); own.at(0, a(false), c4(false), r(false)); own.at(5, a(false), c4(false), r(false))
        assertEquals(listOf("a", "b"), own.at(6, a(false), c4(false), r(true)))                            // its own button
        assertEquals(none, own.at(8, a(true), c4(true), r(true))); assertEquals(none, own.at(60, a(true), c4(true), r(false)))   // stopped on the camera: stays off
        own.at(65, a(true), c4(true), r(false, false)); assertEquals(none, own.at(120, a(true), c4(true), r(false)))
        assertEquals(listOf("x"), own.at(125, a(true), c4(true), r(false)))                                // back with a new battery
        val late = Together(); late.at(0, a(false), x(false)); late.at(5, a(false), x(false))
        assertEquals(none, late.at(10, a(false), r(true))); assertEquals(none, late.at(20, a(false), r(true)))   // was filming already when it began to report

        val c = Confirm(); c.expect(listOf("a", "x"), true, 1000); assertNull(c.check(2000, listOf(a(true), r(false))))
        assertEquals("2 cameras recording", c.check(3000, listOf(a(true), r(true))))
        c.expect(listOf("a", "x"), true, 1000); assertEquals("Only HERO13 recording", c.check(9000, listOf(a(true), r(false))))
        c.expect(listOf("x"), false, 1000); assertEquals("X3 has stopped", c.check(2000, listOf(r(false))))

        val w = Watch(); w.asked("x", true, 1000); assertEquals(listOf("X3 did not start recording"), run(w, 1, 30) { listOf(r(false)) }.map { it.second })
        assertEquals(listOf("X3 stopped recording"), run(Watch(), 0, 60) { listOf(r(it < 20)) }.map { it.second })
        val gone = Watch(); run(gone, 0, 10) { listOf(a(true), r(true)) }; run(gone, 15, 60) { listOf(a(true), r(true, false)) }
        assertEquals(listOf("X3 is connected again"), run(gone, 65, 120) { listOf(a(true), r(true)) }.map { it.second })   // went on filming: no need to look
    }

    @Test fun readingTheX3() {
        assertArrayEquals(b(0x10, 0, 0, 0, 4, 0, 0, 15, 0, 2, 7, 0, 0, 0x80, 0, 0), Insta.ask(Insta.STATUS, 7))
        val q = Insta.ask(Insta.OPTIONS, 300, Insta.BATTERY_AND_CARD)
        assertEquals(20, q.size); assertEquals(20, q[0].toInt()); assertEquals(0x2C.toByte(), q[10]); assertEquals(1.toByte(), q[11]); assertEquals(17, Insta.HELLO.size)
        fun msg(code: Int, seq: Int, body: String) = hex("%02x000000040000%02x%02x02%02x%02x00000000".format(16 + body.length / 2, code and 255, code shr 8, seq and 255, seq shr 8) + body)
        // an answer with battery 82% and 64 GB free, cut up the way Bluetooth does, with the next message stuck to it
        val card = "0800" + "108080cab5ee01" ; val options = "5a0608001052" + "1864" + "a201" + "%02x".format(card.length / 2) + card
        val all = msg(200, 5, "080b0814" + "12" + "%02x".format(options.length / 2) + options) + msg(0x2010, 9, "08011000")
        val r = Insta.Reader(); val got = all.toList().chunked(20).flatMap { r.add(it.toByteArray()) }
        assertEquals(listOf(200, 0x2010), got.map { it.code }); assertEquals(listOf(5, 9), got.map { it.seq })
        assertEquals(82 to 64_000_000_000L, Insta.batteryAndCard(got[0].body))
        assertEquals(1, Insta.state(got[1].body)); assertTrue(Insta.filming(1))
        assertEquals(0, Insta.state(ByteArray(0))); assertFalse(Insta.filming(0))
        assertEquals(1, Insta.state(hex("0a0408011005"))); assertEquals(0, Insta.state(hex("0a00")))   // wrapped, as in an answer
        assertEquals(50, Insta.batteryNews(hex("0a0410321864"))); assertNull(Insta.batteryNews(hex("0a")))
        assertNull(Insta.fields(hex("12ff01"))); assertEquals(null to null, Insta.batteryAndCard(hex("0801")))
        // what Gary's X3 did on 31 Dec 2026: a 24 byte answer cut off at 20, then other messages
        val cut = Insta.Reader(); assertEquals(0, cut.add(hex("18000000040000c80002030000000000" + "0a060800")).size)
        assertEquals(0, cut.add(hex("07000000050000")).size)
        assertEquals(1, Insta.state(cut.add(msg(200, 4, "0a06080110051800")).single().body))
        val lost = Insta.Reader(); assertEquals(0, lost.add(hex("ffffffff0102")).size); assertEquals(1, lost.add(msg(200, 2, "")).size)
    }

    @Test fun wakingTheX3() {
        assertEquals("ABC123", Insta.wakeCode("X3 ABC123")); assertNull(Insta.wakeCode("X3 AB")); assertNull(Insta.wakeCode("Insta360"))
        assertArrayEquals(hex("0215094f5242495409ff0f0041424331323300000000e401"), Insta.wakeSignal("ABC123"))
    }

    @Test fun gpsForTheX3() {
        val f = Insta.gps(60_001, 1_798_748_400_250, 51.98, -5.91, 22.5, 270.0, 41.0)
        assertEquals(71, f.size); assertArrayEquals(b(71, 0, 0, 0, 4, 0, 0, 53, 0, 2, 0x61, 0xEA, 0, 0x80, 0, 0, 0x0A, 53), f.copyOf(18))
        val p = java.nio.ByteBuffer.wrap(f, 18, 53).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(1_798_748_400L, p.getLong()); assertEquals(250, p.getShort().toInt()); assertEquals('A'.code, p.get().toInt())
        assertEquals(51.98, p.getDouble(), 0.0); assertEquals('N'.code, p.get().toInt()); assertEquals(5.91, p.getDouble(), 0.0); assertEquals('W'.code, p.get().toInt())
        assertEquals(22.5, p.getDouble(), 0.0); assertEquals(270.0, p.getDouble(), 0.0); assertEquals(41.0, p.getDouble(), 0.0)
        val r = Insta.Reader(); assertEquals(listOf(53), f.toList().chunked(20).flatMap { r.add(it.toByteArray()) }.map { it.code })
    }

    @Test fun handlebarButton() {
        val m = BtHome.parse(b(0x44, 0x00, 7, 0x01, 100, 0x3A, 1))!!
        assertEquals(7, m.packet); assertEquals(BtHome.PRESS, m.event); assertFalse(m.locked)
        assertEquals(BtHome.DOUBLE, BtHome.parse(b(0x44, 0x02, 0xCA, 0x09, 0x3A, 0, 0x3A, 2))!!.event)
        assertEquals(0, BtHome.parse(b(0x44, 0x00, 8, 0x01, 100))!!.event)
        assertTrue(BtHome.parse(b(0x45, 1, 2, 3))!!.locked)
        assertNull(BtHome.parse(null)); assertNull(BtHome.parse(b(0x20, 0x3A, 1))); assertEquals(0, BtHome.parse(b(0x44, 0x3A))!!.event)
        val o = BtHome.Once(); fun p(n: Int?, e: Int) = BtHome.Msg(n, e, false)
        assertEquals(listOf(1, 0, 1, 0, 2), listOf(o.take(p(1, 1), 1000), o.take(p(1, 1), 1400), o.take(p(2, 1), 1900), o.take(p(2, 1), 5000), o.take(p(3, 2), 6000)))
        val q = BtHome.Once(); assertEquals(listOf(1, 0, 1), listOf(q.take(p(null, 1), 1000), q.take(p(null, 1), 2000), q.take(p(null, 1), 9000)))
    }

    @Test fun carTexts() {
        assertEquals("Tap to connect", CarView.of(false, false, false, 0, emptyList()).record)
        val v = CarView.of(true, true, true, 2, listOf(g(), x3on, Cam("b", "Hero 4K", false, false, false, 60)))
        assertEquals("Tap to stop", v.record); assertEquals("2 marked", v.good)
        assertEquals(listOf("REC · 80%", "Sent", "Not connected"), v.cams.map { it.text })
        assertEquals("1/1 ready", CarView.of(true, false, false, 0, listOf(g(rec = false))).record)
        assertEquals(CarCard("1 of 1 cameras ready", "Cameras are off", "REC", false), CarCard.of(false, false, 0, listOf(g(rec = false))))
        assertEquals(CarCard("1 of 1 recording", "Good bits: 2", "STOP", true), CarCard.of(true, true, 2, listOf(g())))
        assertEquals("GPS only", CarCard.of(true, false, 0, emptyList()).title)
    }
}
