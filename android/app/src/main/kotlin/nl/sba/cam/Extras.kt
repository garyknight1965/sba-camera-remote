package nl.sba.cam

/** Starts the cameras by itself once the bike is really moving. No Android in here, so it can be tested. Times in ms, speeds in m/s. */
class AutoStart {
    private var fast = 0L; private var still = 0L
    /** Once something has recorded, it's up to the rider again until a real break. So it never undoes a STOP. */
    private var done = false

    /** [limit] is the speed to start at, 0 for never; [hold] how long to ride that fast first; [rest] how long a stop has to be to count as a break. True means: start the cameras now. */
    fun check(t: Long, speed: Float?, recording: Boolean, ready: Boolean, limit: Float, hold: Long = 10_000, rest: Long = 5 * 60_000): Boolean {
        if (recording) { done = true; still = 0; fast = 0; return false }
        if (speed == null) { fast = 0; still = 0; return false }
        if (speed < 1f) { if (still == 0L) still = t else if (t - still >= rest) done = false } else still = 0
        if (limit <= 0f || speed < limit) { fast = 0; return false }
        if (fast == 0L) fast = t
        if (done || !ready || t - fast < hold) return false
        done = true
        return true
    }
    /** STOP was pressed. */
    fun stopped() { done = true; still = 0 }
}

/**
 * Start one camera and the others start too, also one that connects later. It never stops a camera.
 * No Android in here, so it can be tested. Times in ms.
 */
class Together {
    private class Mem { var here = 0L; var gone = 0L; var rec = false; var asked = 0L; var tried = false; var byRider = false; var byItself = false; var mute = false }
    private val mem = HashMap<String, Mem>()
    /** The cameras are filming together. */
    private var on = false
    private var quiet = 0L

    /** REC was pressed for all of them: these already got their start. */
    fun started(ids: List<String>, t: Long) {
        on = true; quiet = 0
        mem.values.forEach { it.byRider = false; it.byItself = false }
        ids.forEach { val m = mem.getOrPut(it) { Mem() }; m.asked = t; m.tried = true }
    }
    /** STOP was pressed for all of them. One that reports its start just after that mustn't set them all off again. */
    fun stopped(t: Long) { on = false; quiet = t + 5000 }
    /** One camera was stopped in the app: leave that one alone. */
    fun riderStopped(id: String) { mem.getOrPut(id) { Mem() }.byRider = true }
    fun forget(id: String) { mem.remove(id) }

    /** Gives the cameras to start now. [owed] are the ones that still have to stop. */
    fun check(t: Long, cams: List<Cam>, owed: Set<String>, enabled: Boolean): List<String> {
        var first: Cam? = null
        for (c in cams) {
            val m = mem.getOrPut(c.id) { Mem() }
            if (!c.ready) { if (m.here > 0) { m.here = 0; m.gone = t }; continue }
            if (m.here == 0L) {
                m.here = t; m.tried = false
                // an empty battery also looks like a stop. Away this long means it was switched off, so it may start again
                if (m.gone > 0 && t - m.gone >= 20_000) m.byItself = false
            } else if (m.mute && !c.mute) {   // it only now says what it's doing. That isn't the moment it started
            } else if (t - m.here >= SETTLE) {
                if (c.recording && !m.rec) { m.byRider = false; m.byItself = false
                    if (c.id !in owed && t >= quiet && !(m.asked > 0 && t - m.asked < 15_000)) first = c }
                if (!c.recording && m.rec) m.byItself = true
            }
            m.rec = c.recording; m.mute = c.mute
        }
        val filming = cams.filter { it.ready && it.recording && it.id !in owed }
        val start = first?.takeIf { f -> !on || filming.none { it.id != f.id } }
        if (start != null) { on = true; mem.values.forEach { it.byRider = false; it.byItself = false } }
        else if (cams.none { it.recording } && mem.values.none { it.asked > 0 && t - it.asked < 15_000 }) on = false
        if (!enabled || !on || filming.isEmpty()) return emptyList()
        return cams.filter { c -> val m = mem.getValue(c.id)
            c.ready && !c.recording && c.id !in owed && !m.byRider && !m.byItself &&
                // an X3 that doesn't report can't say what it is doing, so when it connects later that is up to the rider
                if (start != null) !(m.asked > 0 && t - m.asked < 8000) else !m.tried && !c.mute && t - m.here >= SETTLE
        }.map { c -> mem.getValue(c.id).let { it.asked = t; it.tried = true }; c.id }
    }
    private companion object { const val SETTLE = 3000L }   // first let a camera tell us what it's doing
}

/** Says that REC or STOP really worked, as soon as every camera has reported it. */
class Confirm {
    private var ids = emptySet<String>(); private var on = false; private var at = 0L
    fun expect(ids: List<String>, on: Boolean, t: Long) { this.ids = ids.toSet(); this.on = on; at = t }

    fun check(t: Long, cams: List<Cam>): String? {
        if (ids.isEmpty()) return null
        val l = cams.filter { it.id in ids }
        fun ok(c: Cam) = c.ready && c.recording == on
        if (!l.all { ok(it) } && t - at < 8000) return null
        ids = emptySet()
        val real = l.filter { !it.mute }; val good = real.filter { ok(it) }
        // an X3 that doesn't report back: never claim that it records
        val x3 = l.filter { it.mute && ok(it) }.takeIf { it.isNotEmpty() }?.let { "${if (on) "Start" else "Stop"} sent to ${PreRide.names(it.map { c -> c.name })}" }
        val said = when {
            good.isEmpty() -> null   // the warnings name the ones that failed
            good.size < real.size -> if (on) "Only ${PreRide.names(good.map { it.name })} recording" else null
            good.size == 1 -> "${good[0].name} ${if (on) "is recording" else "has stopped"}"
            else -> "${good.size} cameras ${if (on) "recording" else "stopped"}"
        }
        return listOfNotNull(said, x3).joinToString(". ").ifEmpty { null }
    }

    companion object {
        /** The answer to a long press on the handlebar button. */
        fun status(cams: List<Cam>): String = if (cams.isEmpty()) "No cameras added" else cams.joinToString(". ") { c ->
            if (!c.ready) "${c.name} is not connected"
            else if (c.mute) if (c.recording) "Start was sent to ${c.name}" else "${c.name} is connected"
            else "${c.name} is ${if (c.recording) "recording" else "not recording"}" + (c.battery?.takeIf { it > 0 }?.let { ", battery $it percent" } ?: "") }
    }
}

/** Bluetooth buttons that speak BTHome version 2 (bthome.io), such as the Shelly BLU Button. They broadcast a press, there's no connection to lose. */
object BtHome {
    const val SHORT = "0000fcd2-0000-1000-8000-00805f9b34fb"
    const val PRESS = 1; const val DOUBLE = 2; const val LONG = 4
    /** event is 0 when no button was pressed. packet counts up with each new message, null when the button doesn't send it. */
    class Msg(val packet: Int?, val event: Int, val locked: Boolean)

    // bytes per value, for everything that can come before the button (0x3A)
    private fun size(id: Int) = when (id) { 0x04, 0x05, 0x0A, 0x0B -> 3; 0x02, 0x03, 0x06, 0x07, 0x08, 0x0C, 0x0D, 0x0E, 0x12, 0x13, 0x14 -> 2; in 0x00..0x2F -> 1; else -> 0 }

    fun parse(d: ByteArray?): Msg? {
        if (d == null || d.isEmpty() || (d[0].toInt() and 0xE0) != 0x40) return null
        if (d[0].toInt() and 1 != 0) return Msg(null, 0, true)
        var i = 1; var packet: Int? = null; var event = 0
        while (i + 1 < d.size) {
            val id = d[i].toInt() and 0xFF
            if (id == 0x3A) { if (event == 0) event = d[i + 1].toInt() and 0xFF; i += 2; continue }
            val n = size(id); if (n == 0) break
            if (id == 0) packet = d[i + 1].toInt() and 0xFF
            i += 1 + n
        }
        return Msg(packet, event, false)
    }

    /** One press is broadcast many times: this lets each press through once. */
    class Once {
        private var packet: Int? = null; private var event = 0; private var at = 0L
        fun take(m: Msg, t: Long): Int {
            if (m.event == 0) return 0
            val same = at > 0 && if (m.packet != null) m.packet == packet && t - at < 60_000 else m.event == event && t - at < 3000
            packet = m.packet; event = m.event; at = t
            return if (same) 0 else m.event
        }
    }
}
