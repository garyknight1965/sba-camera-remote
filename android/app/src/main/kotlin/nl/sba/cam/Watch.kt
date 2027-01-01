package nl.sba.cam

/** What the warnings need to know about one camera. The battery is null for an X3 that doesn't report. */
class Cam(val id: String, val name: String, val insta: Boolean, val ready: Boolean, val recording: Boolean,
    val battery: Long? = null, val secondsLeft: Long? = null, val hot: Boolean = false, val usedMs: Long = 0, val freeGb: Long? = null) {
    /** Takes start and stop, but doesn't say what it is doing. */
    val mute get() = insta && battery == null
}

/** What the pre-ride check says: the verdict first, then one line per camera. */
object PreRide {
    private fun time(s: Long): String { val h = s / 3600; val m = s / 60 % 60
        val a = if (h == 1L) "1 hour" else "$h hours"; val b = if (m == 1L) "1 minute" else "$m minutes"
        return if (h == 0L) b else if (m == 0L) a else "$a $b" }
    fun names(l: List<String>) = if (l.size < 2) l.joinToString() else l.dropLast(1).joinToString() + " and " + l.last()

    fun report(cams: List<Cam>, gps: Boolean): List<String> {
        var bad = !gps; var unknown = false
        val lines = cams.map { c ->
            if (!c.ready) { bad = true; "${c.name} is not connected" }
            else if (c.insta && c.battery == null) { unknown = true; val m = c.usedMs / 60_000
                "${c.name} is connected. Check its battery and card yourself" + if (m > 0) ". It has filmed for $m minutes on this battery" else "" }
            else if (c.insta) {   // it gives free space, not the filming time left. 30 GB is roughly half an hour at its best quality
                val b = c.battery!!; val s = c.freeGb
                if (s == null) unknown = true
                val low = b <= 30; val full = s != null && s < 30
                if (low || full) bad = true
                "${c.name} battery $b percent" + (if (low) ", that's low" else "") + (if (s == null) ", card unknown" else ", $s gigabytes free") + if (full) ", that's not much" else ""
            }
            else {
                val b = c.battery?.takeIf { it > 0 }; val s = c.secondsLeft
                if (b == null || s == null) unknown = true
                val low = b != null && b <= 30; val full = s != null && s < 1800
                if (low || full || c.hot) bad = true
                c.name + (if (b == null) " battery unknown" else " battery $b percent") + (if (low) ", that's low" else "") +
                    (if (s == null) ", card unknown" else ", room for ${time(s)}") + (if (full) ", that's not much" else "") + if (c.hot) ". It is running hot" else ""
            }
        }
        val verdict = if (bad) "Not ready yet" else if (unknown) "Nearly ready" else "Ready to ride"
        return listOf(verdict) + lines + if (gps) "GPS is ready" else "No GPS yet"
    }
}

/** Decides what to say in the headset. No Android in here, so it can be tested. Times are in ms and only ever go up. */
class Watch {
    private class Mem {
        var wasRec = false; var lost = 0L; var lostTold = false
        var askedOn = 0L; var askedOff = 0L
        var stopAt = 0L; var stopTry = 0L; var stopTries = 0; var stopTold = 0; var readyAt = 0L   // a STOP not yet confirmed
        var here = false; var lateAt = 0L   // connected while the others were already recording
        var battery = 100; var left = Long.MAX_VALUE; var hot = false; var used = 0L
        var blind = 0L   // since when the X3 is connected without saying how full its battery is
    }
    private val mem = HashMap<String, Mem>()
    private var gpsTold = false
    private var rideStart = 0L; private var lastFast = 0L; private var rideTold = false
    private var lastMove = 0L; private var lastRec = 0L; private var recStart = 0L; private var parkTold = false

    /** Cameras that were told to stop and haven't confirmed it. */
    @Volatile var owed: Set<String> = emptySet(); private set
    /** Cameras that check() wants the STOP sent to again. */
    var resend: List<String> = emptyList(); private set

    fun asked(id: String, on: Boolean, t: Long) {
        val m = mem.getOrPut(id) { Mem() }
        m.stopAt = 0
        if (on) { m.askedOn = t; m.askedOff = 0 }
        else { m.askedOff = t; m.askedOn = 0; m.stopAt = t; m.stopTry = t; m.stopTries = 0; m.stopTold = 0; m.readyAt = 0 }
        count()
    }
    /** REC was pressed again, so a STOP that never arrived no longer counts. */
    fun dropStop(id: String) { mem[id]?.stopAt = 0; count() }
    fun forget(id: String) { mem.remove(id); count() }
    private fun count() { owed = mem.filterValues { it.stopAt > 0 }.keys.toSet() }

    private fun step(b: Long) = if (b <= 10) 10 else if (b <= 20) 20 else 100
    /** Said when REC is pressed, while there is still time to swap a battery. */
    fun atStart(cams: List<Cam>): List<String> = cams.filter { it.ready && (it.battery ?: 0) in 1..30 }.map { c ->
        val m = mem.getOrPut(c.id) { Mem() }
        m.battery = minOf(m.battery, step(c.battery!!))   // so the normal warning doesn't repeat it straight away
        "${c.name} battery is only ${c.battery} percent"
    }

    private val missingTold = HashSet<String>()
    /** Cameras that REC can't reach. Each is named once per ride, so one left at home doesn't nag. */
    fun missing(cams: List<Cam>, newRide: Boolean): String? {
        if (newRide) missingTold.clear()
        cams.filter { it.ready }.forEach { missingTold.remove(it.id) }
        val l = cams.filter { !it.ready && missingTold.add(it.id) }.map { it.name }
        return if (l.isEmpty()) null else PreRide.names(l) + if (l.size == 1) " is not connected" else " are not connected"
    }

    /**
     * speed in m/s, null when there is no fresh position. gpsAge = ms since the last position while logging, null when not logging.
     * usedLimit = minutes of filming before the X3 reminder, 0 for never.
     */
    fun check(t: Long, cams: List<Cam>, speed: Float?, gpsAge: Long?, usedLimit: Int, forgot: Boolean): List<String> {
        val say = ArrayList<String>(); val again = ArrayList<String>()
        val filming = cams.any { it.recording }
        for (c in cams) {
            val m = mem.getOrPut(c.id) { Mem() }
            if (c.ready) {
                // an X3 that doesn't report can't say whether it went on filming while it was away
                val unsure = !m.here && c.mute && m.wasRec && !c.recording && m.stopAt == 0L
                if (!m.here) { m.here = true; m.lateAt = if (filming && !c.recording && !m.wasRec) t else 0 }
                if (m.lateAt > 0) {
                    if (!filming || c.recording || m.askedOn > 0 || m.stopAt > 0) m.lateAt = 0
                    else if (t - m.lateAt >= 8000) { m.lateAt = 0   // first let it tell us what it's doing
                        say += if (c.mute) "${c.name} is connected. Check if it is recording" else "${c.name} is connected but not recording" }
                }
                if (m.lostTold || unsure) say += if (c.mute && m.stopAt == 0L) "${c.name} is connected again. Check that it is recording" else "${c.name} is connected again"
                m.lost = 0; m.lostTold = false
                if (unsure) m.wasRec = false
                if (m.wasRec && !c.recording && m.stopAt == 0L && !(m.askedOff > 0 && t - m.askedOff < 15_000)) say += "${c.name} stopped recording"
                if (m.stopAt > 0) {
                    if (m.readyAt == 0L) m.readyAt = t
                    if (!c.recording) {
                        if (m.stopTold > 0) say += if (c.mute) "Stop sent to ${c.name}. Check its screen" else "${c.name} has stopped now"
                        m.stopAt = 0
                    } else if (t - m.readyAt >= 2000 && t - m.stopTry >= 8000) {   // first let it tell us what it's doing
                        if (m.stopTries < 3) { m.stopTries++; m.stopTry = t; again += c.id }
                        else { m.stopAt = 0; say += "${c.name} won't stop. Stop it by hand" }
                    }
                }
                if (c.recording) m.askedOn = 0
                else if (m.askedOn > 0 && t - m.askedOn >= 8000) { m.askedOn = 0; say += "${c.name} did not start recording" }
                m.wasRec = c.recording
                c.battery?.let { b ->
                    if (b > 30) m.battery = 100
                    if (b > 0 && step(b) < m.battery) { m.battery = step(b); say += "${c.name} battery $b percent" }
                }
                if (c.recording) c.secondsLeft?.let { s ->
                    val min = s / 60
                    if (min > 40) m.left = Long.MAX_VALUE
                    val step = if (min <= 10) 10L else if (min <= 30) 30L else Long.MAX_VALUE
                    if (step < m.left) { m.left = step; say += "${c.name} card is nearly full. About $min minutes left" }
                }
                if (c.hot && !m.hot) say += "${c.name} is running hot"
                m.hot = c.hot
            } else if (m.stopAt > 0) {
                m.here = false; m.lateAt = 0; m.readyAt = 0; m.stopTry = 0
                val wait = when (m.stopTold) { 0 -> 0L; 1 -> 60_000L; 2 -> 300_000L; else -> Long.MAX_VALUE }
                if (t - m.stopAt >= wait) { m.stopTold++; m.lostTold = true; say += "${c.name} missed the stop. It may still be recording" }
            } else {
                m.here = false; m.lateAt = 0
                if (!m.wasRec) {}
                else if (m.lost == 0L) m.lost = t
                else if (!m.lostTold && t - m.lost >= 20_000) { m.lostTold = true; say += "Lost connection to ${c.name}. Check its battery" }
            }
            if (c.insta) {
                if (!c.ready || c.battery != null || m.blind == 0L) m.blind = t
                val used = c.usedMs / 60_000
                if (usedLimit == 0 || used < usedLimit) m.used = usedLimit.toLong()
                else if (used >= m.used && t - m.blind >= 30_000) {   // it needs a moment after connecting
                     m.used = used + 15; say += "Check the ${c.name} battery. It has filmed for $used minutes" }
            }
        }

        if (gpsAge == null) gpsTold = false
        else if (gpsAge > 60_000 && !gpsTold) { gpsTold = true; say += "GPS lost" }
        else if (gpsAge < 10_000 && gpsTold) { gpsTold = false; say += "GPS is back" }

        val rec = cams.any { it.recording }
        if (rec) { if (recStart == 0L) recStart = t; lastRec = t; rideTold = false } else recStart = 0
        if (lastMove == 0L) lastMove = t
        if (speed != null) {
            if (speed > 2f) { lastMove = t; parkTold = false }
            if (speed > 7f) {
                if (rideStart == 0L || t - lastFast > 120_000) rideStart = t
                if (t - lastFast > 300_000) rideTold = false
                lastFast = t
                if (forgot && !rec && !rideTold && cams.isNotEmpty() && t - rideStart >= 120_000 && (lastRec == 0L || t - lastRec >= 120_000)) {
                    rideTold = true
                    say += if (cams.any { it.ready }) "You're riding and no camera is recording" else "You're riding and no cameras are connected"
                }
            }
            if (forgot && !parkTold && cams.any { it.ready && it.recording } && t - maxOf(lastMove, recStart) >= 600_000) {
                parkTold = true; say += "You've been stopped for 10 minutes and a camera is still recording"
            }
        }
        resend = again; count()
        return say
    }
}
