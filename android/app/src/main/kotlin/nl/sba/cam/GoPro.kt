package nl.sba.cam

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import java.util.UUID

/** One camera over Bluetooth LE: a GoPro, a DJI Osmo, or an Insta360 X3 (start and stop only). Everything here runs on the service's own thread. */
@SuppressLint("MissingPermission")
class GoPro(
    private val ctx: Context,
    val device: BluetoothDevice,
    val name: String,
    private val h: Handler,
    private val changed: (GoPro, String?) -> Unit,
    private val trace: (String) -> Unit = {},
) {
    companion object {
        private fun u(n: String) = UUID.fromString("b5f900$n-aa8d-11e3-9046-0002a5d5c51b")
        val SERVICE: UUID = UUID.fromString("0000fea6-0000-1000-8000-00805f9b34fb")
        val INSTA: UUID = UUID.fromString("0000be80-0000-1000-8000-00805f9b34fb")
        private val INSTA_W = UUID.fromString("0000be81-0000-1000-8000-00805f9b34fb")
        private val INSTA_N = UUID.fromString("0000be82-0000-1000-8000-00805f9b34fb")
        val DJI: UUID = UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb")
        private val DJI_N = UUID.fromString("0000fff4-0000-1000-8000-00805f9b34fb")
        private val DJI_W = UUID.fromString("0000fff5-0000-1000-8000-00805f9b34fb")
        private val CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private val CMD = u("72"); private val CMD_R = u("73")
        private val SET = u("74"); private val SET_R = u("75")
        /** Bluetooth's ways of saying the pairing keys don't match (any more). */
        private val AUTH = setOf(5, 6, 15, 137)
        private val QUERY = u("76"); private val QUERY_R = u("77")
    }

    @Volatile var ready = false; private set
    @Volatile var state = "Not connected"; private set
    @Volatile var recording = false; private set
    @Volatile var recSince = 0L; private set
    val status = java.util.concurrent.ConcurrentHashMap<Int, Long>()

    /** The X3 has no pairing and doesn't report whether it is recording. */
    val insta = Insta.isName(name)
    val dji = Dji.isName(name)
    val gopro = !insta && !dji
    private val service = if (insta) INSTA else if (dji) DJI else SERVICE

    /** What Gary calls it: shown on screen and said out loud. */
    @Volatile var label = name
    /** The camera has lost the pairing, or refuses it. */
    @Volatile var needsPairing = false; private set
    private var refusals = 0
    private var link = device
    private var scan: ScanCallback? = null
    private var gatt: BluetoothGatt? = null
    private var wanted = false
    private var auto = false
    private var discovering = false
    private val asm = HashMap<UUID, Assembler>()
    private val queue = ArrayDeque<(BluetoothGatt) -> Boolean>()
    private var busy = false

    // ---- clock
    @Volatile var clock = ""; private set
    @Volatile var clockBusy = false; private set
    var clockTries = 0
    /** The clock was checked and is off, and the app may set it by itself. Tried once per connection, or again when a recording got in between. */
    @Volatile var clockOff = false; private set
    private var reply: Pair<Int, (ByteArray?) -> Unit>? = null
    private var readId = 0x0E
    private var latency = 60L
    private val noReply = Runnable { val r = reply; reply = null; r?.second?.invoke(null) }

    private fun ask(p: ByteArray, wait: Long = 3000, f: (ByteArray?) -> Unit) {
        if (!ready) return f(null)
        h.removeCallbacks(noReply)
        reply = p[0].toInt() to f
        h.postDelayed(noReply, wait)
        write(CMD, p)
    }

    /** Gives (camera wall time, moment it was read), or null. */
    private fun readClock(now: () -> Long, second: Boolean = false, f: (Long, Long) -> Unit, bad: () -> Unit) {
        val sent = now()
        ask(byteArrayOf(readId.toByte())) { p ->
            val got = now(); val v = p?.let { Clock.parse(it) }
            if (v != null) { latency = (got - sent) / 2; f(v, (sent + got) / 2) }
            else if (!second) { readId = if (readId == 0x0E) 0x10 else 0x0E; readClock(now, true, f, bad) }
            else bad()
        }
    }

    private fun clockDone(text: String, event: String?) { clockBusy = false; clock = text; changed(this, event) }

    /** The camera only tells whole seconds, so watch for the moment its seconds change. */
    fun checkClock(ref: String, now: () -> Long, wasSet: Boolean = false) {
        if (!ready || !gopro || recording || clockBusy && !wasSet) return
        clockBusy = true
        val stop = SystemClock.elapsedRealtime() + 2500
        val fail = { clockDone("Camera clock can't be read", null) }
        fun step(prev: Long?, prevAt: Long) {
            readClock(now, false, { v, at ->
                if (prev != null && v != prev) {
                    val err = v - Clock.wall((prevAt + at) / 2)
                    val text = Clock.describe(err, ref)
                    clockOff = !wasSet && Clock.isOff(err)
                    clockDone(text, "$label: ${if (wasSet) "clock set. " else ""}$text")
                } else if (SystemClock.elapsedRealtime() > stop) fail() else step(v, at)
            }, fail)
        }
        step(null, 0)
    }

    /** Sends the new time so that it lands on the start of a second. */
    fun setClock(ref: String, now: () -> Long) {
        if (!ready || !gopro || recording || clockBusy) return
        clockBusy = true; clockOff = false; clock = "Setting clock"; changed(this, null)
        fun send(local: Boolean) {
            val w = Clock.wall(now())
            val target = (w + latency + 200 + 999) / 1000 * 1000
            h.postDelayed({
                // recording comes first: never change the time in the middle of a video
                if (recording) { clockOff = true; clockDone("Clock not set, the camera started recording", null) }
                else ask(if (local) Clock.setLocal(target) else Clock.setDateTime(target)) { p ->
                    if (p != null && p.size > 1 && p[1].toInt() == 0) checkClock(ref, now, true)
                    else if (!local) send(true)
                    else clockDone("Camera refused the new time", "$label: clock not set")
                }
            }, target - latency - w)
        }
        readClock(now, false, { _, _ -> send(false) }, { send(false) })
    }

    // ---- erase the SD card
    @Volatile var erasing = false; private set
    private var erased: ((String) -> Unit)? = null
    private fun eraseDone(text: String) { val f = erased; erased = null; erasing = false; clockBusy = false; f?.invoke(text); changed(this, null) }

    /** Asks the camera what it is, then erases once. Never repeats the command: if the answer gets lost, Gary has to look. */
    fun eraseCard(done: (String) -> Unit) {
        if (!ready || !gopro || recording || clockBusy || erasing) return done("$label is busy. Nothing was erased")
        erasing = true; clockBusy = true; erased = done   // clockBusy keeps the clock check from taking the answer
        changed(this, null)
        ask(byteArrayOf(Erase.INFO.toByte())) { p ->
            if (!erasing) return@ask
            if (Erase.model(p) == null) return@ask eraseDone("$label can't be erased from here. Use Format SD Card on the camera. Nothing was erased")
            if (recording) return@ask eraseDone("$label is recording. Nothing was erased")
            trace("$label: erase SD card sent")
            ask(byteArrayOf(Erase.COMMAND.toByte()), 60_000) { r ->
                val code = r?.getOrNull(1)?.toInt()
                trace("$label: erase answer $code")
                eraseDone(when (code) { 0 -> "$label: SD card erased"; null -> "$label didn't answer. Check its SD card on the camera"
                    else -> "$label refused to erase the card ($code). Use Format SD Card on the camera" })
            }
        }
    }

    private val opTimeout = Runnable { drop("Camera stopped answering") }
    private val discoverTimeout = Runnable { if (!ready) drop("Setup timed out") }
    private val keepAlive = object : Runnable {
        override fun run() {
            if (!ready) return
            write(SET, byteArrayOf(0x5B, 0x01, 0x42))
            h.postDelayed(this, 3000)
        }
    }

    /** background = wait quietly until the camera is switched on */
    fun connect(background: Boolean) {
        wanted = true
        auto = background
        if (!background) { refusals = 0; needsPairing = false }
        open()
    }

    private fun open() {
        close()
        if (!wanted) return
        say(if (auto) "Waiting for camera" else "Connecting")
        if (!gopro && auto) return waitForUnpaired()
        openLink()
    }

    private fun scanner() = ctx.getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner

    /** Unpaired cameras can't be waited for by address alone, so listen for the X3 or DJI. Works with the screen off. */
    private fun waitForUnpaired() {
        val cb = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult) { h.post {
                if (scan === this && wanted && gatt == null) { stopScan(); link = r.device; say("Connecting"); openLink() }
            } }
            override fun onScanFailed(e: Int) { h.post { if (scan === this) drop("Bluetooth search failed ($e)") } }
        }
        try {
            val sc = scanner() ?: return drop("Bluetooth is off")
            scan = cb
            sc.startScan(listOf(ScanFilter.Builder().setDeviceAddress(device.address).build(), ScanFilter.Builder().setDeviceName(name).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build(), cb)
        } catch (e: SecurityException) { scan = null; say("Bluetooth not allowed") }
    }
    private fun stopScan() { val s = scan ?: return; scan = null; try { scanner()?.stopScan(s) } catch (_: Exception) {} }

    private fun openLink() {
        gatt = try {
            link.connectGatt(ctx, auto && gopro, cb, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, h)
        } catch (e: SecurityException) { say("Bluetooth not allowed"); null }
    }

    /** Clears the phone's half of the pairing and starts again, so there's no need to go through Android's settings. */
    fun pairAgain() {
        trace("$label: Pair again tapped")
        wanted = false; close(); needsPairing = false; refusals = 0
        ctx.getSharedPreferences("dji", Context.MODE_PRIVATE).edit().remove(device.address).apply()
        if (gopro && device.bondState != BluetoothDevice.BOND_NONE)
            try { BluetoothDevice::class.java.getMethod("removeBond").invoke(device) } catch (e: Exception) { trace("$label: could not clear the old pairing: $e") }
        say("Starting pairing")
        h.postDelayed({ if (gatt == null) connect(false) }, 1500)
    }

    fun disconnect() {
        wanted = false
        close()
        say("Disconnected")
    }

    private fun close() {
        listOf(opTimeout, discoverTimeout, keepAlive, noReply, djiSilent, djiNoAnswer, x3Poll, x3Late).forEach { h.removeCallbacks(it) }
        ready = false; busy = false; discovering = false
        stopScan()
        reply = null; clockBusy = false; clock = ""; clockTries = 0; clockOff = false
        if (erasing) eraseDone("Lost connection to $label while erasing. Check its SD card on the camera")
        x3GpsDone(); x3GpsCode = 0; x3Reader = Insta.Reader(); x3Waiting = 0; x3Missed = 0; x3AskedAt = 0; x3OptionsAt = 0; x3Synced = false; x3Not = 0; x3WaitUntil = 0; x3Lines = 0; x3Battery = null; x3Free = null; x3State = null; x3Says = ""
        queue.clear(); asm.clear(); reader = Dji.Reader(); djiReady = false; mtu = 23; mtuAsked = false; x3Roomy = false
        try { gatt?.disconnect(); gatt?.close() } catch (_: SecurityException) {}
        gatt = null
    }

    private var lastDrop = ""
    private fun drop(why: String) {
        val was = ready
        close()
        if (was || why != lastDrop) trace("$label: $why")   // not the same line every few seconds
        lastDrop = why
        say(why, if (was) "$label: Bluetooth lost" else null)
        if (wanted) { auto = !gopro || device.bondState == BluetoothDevice.BOND_BONDED
            h.postDelayed({ if (wanted && gatt == null && scan == null) open() }, if (gopro) 2000 else 8000) }
    }

    private fun say(s: String, event: String? = null) { state = s; changed(this, event) }

    fun bondChanged(bond: Int) {
        val g = gatt ?: return
        if (!gopro) return
        trace("$label: pairing is now ${when (bond) { BluetoothDevice.BOND_BONDED -> "made"; BluetoothDevice.BOND_BONDING -> "in progress"; else -> "gone" }}")
        if (ready || discovering) return
        if (bond == BluetoothDevice.BOND_BONDED) discover(g)
        else if (bond == BluetoothDevice.BOND_NONE) refused("Pairing failed")
    }

    /** One refusal can be a hiccup, so it tries three times before asking for the camera's pairing mode. */
    private fun refused(why: String) {
        if (++refusals < 3) return drop("$why, trying again")
        wanted = false; close(); needsPairing = true
        say("The camera needs pairing again. Put it in pairing mode, then tap Pair again", "$label: needs pairing again ($why)")
        trace("$label: gave up, $why")
    }

    private fun discover(g: BluetoothGatt) {
        discovering = true
        say("Setting up")
        h.postDelayed({ if (gatt === g) g.discoverServices() }, 600)
        h.postDelayed(discoverTimeout, 20_000)
    }

    private val cb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, st: Int, s: Int) {
            if (g !== gatt) return
            if (s == BluetoothProfile.STATE_CONNECTED) {
                if (!gopro || device.bondState == BluetoothDevice.BOND_BONDED) discover(g)
                else { say("Pairing: accept the request on the phone"); if (!device.createBond()) refused("Pairing could not start") }
            } else if (s == BluetoothProfile.STATE_DISCONNECTED) if (gopro && st in AUTH) refused("The camera refused this phone ($st)") else drop(if (st == 0) "Camera off or out of range" else "Connection dropped ($st)")
        }

        override fun onServicesDiscovered(g: BluetoothGatt, st: Int) {
            if (g !== gatt) return
            if (g.getService(service) == null) return drop("Control service not found")
            if (dji) return djiSetup()
            if (insta) {
                enqueue { gg -> if (!notify(gg, INSTA_N)) skip(); true }   // optional on the X3
                x3Room()
            }
            else {
                for (c in listOf(CMD_R, SET_R, QUERY_R)) enqueue { gg -> notify(gg, c) }
                write(QUERY, byteArrayOf(0x53) + Status.ALL.map { it.toByte() }.toByteArray())
            }
            enqueue {
                h.removeCallbacks(discoverTimeout)
                isReady()
                skip()
                if (gopro) h.postDelayed(keepAlive, 3000)
                true
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, n: Int, st: Int) {
            if (g !== gatt) return
            if (st == 0) mtu = n
            if (insta) trace("$label: packet size $n${if (st != 0) ", refused ($st)" else ""}")
            if (mtuAsked) { mtuAsked = false; done(g, 0) }
        }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, st: Int) = done(g, if (insta) 0 else st)
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, st: Int) = done(g, st)

        @Deprecated("Used by Android 12 and older")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < 33) incoming(g, c.uuid, c.value ?: return)
        }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, v: ByteArray) = incoming(g, c.uuid, v)
    }

    private fun incoming(g: BluetoothGatt, id: UUID, v: ByteArray) {
        if (g !== gatt) return
        if (insta) { if (x3Reading || x3Sending) x3Reader.add(v).forEach { x3Got(it) }; return }
        if (dji) { reader.add(v).forEach { if (g === gatt) djiGot(it) }; return }
        val p = asm.getOrPut(id) { Assembler() }.add(v) ?: return
        if (id == QUERY_R) {
            val s = Status.parse(p) ?: return
            gotStatus(s)
        } else if (id == CMD_R && reply?.first == p[0].toInt()) {
            h.removeCallbacks(noReply)
            val r = reply; reply = null
            r?.second?.invoke(p)
        } else if (id == CMD_R && p.size > 1 && p[1].toInt() != 0) {
            say("Camera refused the command (busy or in a menu?)", "$label: command refused")
        }
    }

    private fun isReady() {
        ready = true; discovering = false; needsPairing = false; refusals = 0
        trace("$label: ready")
        say("Ready", "$label: connected")
        if (insta) {
            x3WaitUntil = if (x3Reading) SystemClock.elapsedRealtime() + 12_000 else 0
            h.postDelayed(x3Poll, 1000); if (x3Reading) h.postDelayed(x3Late, 12_000)
        }
        if (beeping) beep(false)   // the connection was lost before it was told to stop
    }

    private fun gotStatus(s: Map<Int, Long>) {
        status.putAll(s)
        var event: String? = null
        s[Status.ENCODING]?.let {
            val now = it == 1L
            if (now != recording) {
                recording = now
                if (now && beeping) beep(false)   // not in the video
                event = "$label: recording ${if (now) "started" else "stopped"}"
                if (now) recSince = SystemClock.elapsedRealtime() - (status[Status.DURATION] ?: 0) * 1000
            }
        }
        changed(this, event)
    }

    // ---- X3 test: ask what it's doing and write that in the camera log. Its battery and card are used for the warnings and the pre-ride check
    @Volatile var x3Says = ""; private set
    /** It gives its battery and what it's doing, so there's no need to look at its screen. */
    val x3Reports get() = x3Reading && x3Synced && x3Battery != null && x3Missed < 4
    /** Battery in percent and free card space, null when it doesn't report. */
    val x3Level get() = if (x3Reports) x3Battery else null
    val x3FreeGb get() = if (x3Reports) x3Free?.let { it / 1_000_000_000 } else null
    private val x3Reading get() = RideService.settings(ctx).getBoolean("x3read", false)
    private var x3Reader = Insta.Reader()
    private var x3Roomy = false
    /** Bigger packets, once per connection. Without them the X3 cuts every answer off after 20 bytes. */
    private fun x3Room() {
        if (x3Roomy || !(x3Reading || x3Sending)) return
        x3Roomy = true
        enqueue { gg -> mtuAsked = true; if (!gg.requestMtu(247)) { mtuAsked = false; skip() }; true }
    }
    private var x3Seq = 1   // 1 is for start and stop
    private var x3Waiting = 0
    @Volatile private var x3Missed = 0
    private var x3AskedAt = 0L
    private var x3OptionsAt = 0L
    private var x3ToldAt = 0L   // when it last got a start or stop
    @Volatile private var x3Synced = false
    private var x3Not = 0
    @Volatile private var x3WaitUntil = 0L
    /** Just connected and it hasn't said yet what it's doing. Until then nobody should draw conclusions. */
    val x3Wait get() = insta && ready && !x3Reports && SystemClock.elapsedRealtime() < x3WaitUntil
    private val x3Late = Runnable { x3WaitUntil = 0; if (ready && !x3Reports) changed(this, "$label: doesn't say if it's filming") }
    /** What it says is what counts, also when its own button was pressed. It has to say twice that it stopped. */
    private fun x3Sync() {
        val now = Insta.filming(x3State ?: return)
        if (x3Battery == null || x3Missed >= 4) return
        val first = !x3Synced; x3Synced = true
        if (now == recording) { x3Not = 0; return }
        if (!now && !first && ++x3Not < 2) return
        x3Not = 0; recording = now
        if (now) recSince = SystemClock.elapsedRealtime()
        changed(this, "$label: recording ${if (now) "started" else "stopped"}")
    }
    private var x3Lines = 0
    private var x3Options = 0
    @Volatile private var x3Battery: Int? = null
    @Volatile private var x3Free: Long? = null
    @Volatile private var x3State: Int? = null
    private fun x3Ask(code: Int, body: ByteArray = ByteArray(0)): Int {
        x3Seq = if (x3Seq >= 60_000) 2 else x3Seq + 1
        write(INSTA_W, Insta.ask(code, x3Seq, body)); return x3Seq
    }
    private val x3Poll = object : Runnable {
        override fun run() {
            if (!ready) return
            h.postDelayed(this, 1000)
            if (!x3Reading) { if (x3Says.isNotEmpty()) { x3Says = ""; changed(this@GoPro, null) }; return }
            x3Room()   // for when the switch went on after it connected
            if (x3Missed >= 4) return            // it doesn't answer: leave it alone until it connects again
            val t = SystemClock.elapsedRealtime()
            // often right after a start or stop, and when its own button could start the others
            val gap = if (t - x3ToldAt < 10_000 || x3Not > 0 || !x3Synced) 900 else if (recording) 2900 else 1900
            if (t - x3AskedAt < if (x3Waiting != 0) 5000 else gap) return
            if (x3Waiting != 0) {
                x3Missed++
                x3Log("no answer ($x3Missed)")
                if (x3Missed == 1) { x3Log("sending the greeting"); write(INSTA_W, Insta.HELLO) }
                if (x3Missed >= 4) { x3Waiting = 0; x3Says = "The X3 doesn't answer questions"; changed(this@GoPro, null); return }
            }
            if (x3OptionsAt == 0L || t - x3OptionsAt >= if (x3Battery == null) 5000 else 60_000) { x3OptionsAt = t; x3Options = x3Ask(Insta.OPTIONS, Insta.BATTERY_AND_CARD) }
            x3AskedAt = t
            x3Waiting = x3Ask(Insta.STATUS)
        }
    }
    // ---- X3 test: put the phone's GPS in its video
    private val x3Sending get() = RideService.settings(ctx).getBoolean("x3gps", false)
    private var x3GpsSent = 0
    private var x3GpsSkipped = 0
    private var x3GpsCode = 0
    private var x3GpsSeq = 60_000   // these numbers are only for GPS
    fun sendGps(ms: Long, lat: Double, lon: Double, speed: Double, course: Double, height: Double) {
        if (!insta || !ready) return
        if (!x3Sending || !(recording || x3State?.let { Insta.filming(it) } == true)) return x3GpsDone()
        x3Room()
        if (queue.size > 6) { x3GpsSkipped++; return }   // start and stop mustn't have to wait behind GPS
        x3GpsSeq = if (x3GpsSeq >= 65_000) 60_001 else x3GpsSeq + 1
        val f = Insta.gps(x3GpsSeq, ms, lat, lon, speed, course, height); val room = maxOf(20, mtu - 3)
        for (i in f.indices step room) write(INSTA_W, f.copyOfRange(i, minOf(f.size, i + room)))
        if (x3GpsSent++ == 0) trace("$label: sending GPS, ${if (mtu - 3 >= f.size) "in one piece" else "in pieces of $room"}")
    }
    private fun x3GpsDone() {
        if (x3GpsSent > 0) trace("$label: GPS positions sent: $x3GpsSent, skipped: $x3GpsSkipped")
        x3GpsSent = 0; x3GpsSkipped = 0
    }

    private fun x3Log(text: String) { if (x3Lines++ < 300) trace("$label says: $text") }
    private fun x3Got(m: Insta.Msg) {
        if (m.seq > 60_000 && m.code < 0x2000) {   // the answer to a position: only worth a line when it changes
            if (m.code != x3GpsCode) x3Log("GPS ${if (m.code == 200) "accepted" else "refused (${m.code})"} [${m.body.take(48).joinToString("") { "%02x".format(it) }}]")
            x3GpsCode = m.code; return
        }
        if (!x3Reading) return
        val raw = m.body.take(48).joinToString("") { "%02x".format(it) }
        if (m.seq == x3Waiting && m.code < 0x2000) { x3Waiting = 0; x3Missed = 0 }
        val status = m.code == 200 && m.seq == x3Seq || m.code == 0x2010
        when {
            m.code == 0x2003 -> { Insta.batteryNews(m.body)?.let { x3Battery = it }; x3Log("battery changed: $x3Battery% [$raw]") }
            m.code == 200 && m.seq == x3Options -> {
                val (b, free) = Insta.batteryAndCard(m.body)
                if (b != x3Battery || x3Free == null) x3Log("battery $b%, free ${free?.let { it / 1_000_000_000 }} GB [$raw]")
                x3Battery = b ?: x3Battery; x3Free = free ?: x3Free
            }
            status -> { val s = Insta.state(m.body)
                if (s != x3State || s == null) x3Log("state $s, ${if (s != null && Insta.filming(s)) "filming" else "not filming"}, app thinks ${if (recording) "filming" else "not filming"} [$raw]")
                x3State = s }
            m.seq == 1 && m.code < 0x2000 -> x3Log("answer to start or stop: ${m.code} [$raw]")
            else -> x3Log("message ${"0x%04x".format(m.code)} (${m.seq}) [$raw]")
        }
        val text = "Battery ${x3Battery?.let { "$it%" } ?: "–"} · SD ${x3Free?.let { "%.0f GB".format(it / 1e9) } ?: "–"} · ${x3State?.let { if (Insta.filming(it)) "filming" else "not filming" } ?: "–"}"
        if (text != x3Says) { x3Says = text; changed(this, null) }
        if (status) x3Sync()
    }

    // ---- DJI: we say hello, the camera answers and then asks us, and we agree. The first time, Gary taps Allow on the camera
    private var reader = Dji.Reader()
    private var mtu = 23
    private var mtuAsked = false
    private var seq = (0..30000).random()
    private var helloSeq = -1
    private var recSeq = -1
    private var djiReady = false
    private val djiPrefs get() = ctx.getSharedPreferences("dji", Context.MODE_PRIVATE)
    private val djiSilent = Runnable { drop("Camera stopped answering") }
    private val djiNoAnswer = Runnable {
        if (djiPrefs.getBoolean(device.address, false)) {   // it may have forgotten us: ask on its screen next time
            djiPrefs.edit().remove(device.address).apply(); drop("Camera did not answer")
        } else { wanted = false; close(); say("Not allowed in time. Tap Reconnect, then Allow on the camera") }
    }

    private fun djiSetup() {
        enqueue { g -> mtuAsked = true; if (!g.requestMtu(500)) { mtuAsked = false; skip() }; true }
        enqueue { g -> notify(g, DJI_N) }
        enqueue {
            h.removeCallbacks(discoverTimeout)
            val p = djiPrefs; val known = p.getBoolean(device.address, false)
            val mac = p.getString("mac", null) ?: (1..6).joinToString("") { "%02x".format((0..255).random()) }.also { p.edit().putString("mac", it).apply() }
            say(if (known) "Connecting" else "Tap Allow on the camera's screen")
            h.postDelayed(djiNoAnswer, 35_000)
            skip()
            helloSeq = djiSend(0x00, 0x19, Dji.hello(mac.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), (0..9999).random(), known), 0x02)
            true
        }
    }

    private fun djiSend(set: Int, id: Int, data: ByteArray, type: Int, reply: Int? = null): Int {
        val n = reply ?: run { seq = (seq + 1) and 0xFFFF; seq }
        val f = Dji.frame(set, id, data, type, n)
        val room = maxOf(20, mtu - 3)
        for (i in f.indices step room) write(DJI_W, f.copyOfRange(i, minOf(f.size, i + room)))
        return n
    }

    private fun djiRefused(code: Long) {
        trace("$label: DJI refused the connection ($code)")
        djiPrefs.edit().remove(device.address).apply()
        wanted = false; close(); say("The camera refused. Tap Reconnect, then Allow on the camera")
    }

    private fun djiGot(f: Dji.Frame) {
        if (djiReady) { h.removeCallbacks(djiSilent); h.postDelayed(djiSilent, 15_000) }
        if (f.isReply) {
            if (f.seq == helloSeq && !djiReady && f.d.size > 4 && f.d[4].toInt() != 0) djiRefused(f.d[4].toLong())
            else if (f.seq == recSeq && f.d.isNotEmpty()) {
                recSeq = -1
                if (f.d[0].toInt() != 0) { trace("$label: record command refused (${f.d[0]})"); say("Camera refused the command (${f.d[0]})", "$label: command refused") }
            }
        } else if (f.set == 0x00 && f.id == 0x19 && f.d.size >= 29) {
            if (f.d[26].toInt() != 2) return
            val answer = Dji.num(f.d, 27, 2)
            if (answer != 0L) return djiRefused(answer)
            djiSend(0x00, 0x19, Dji.welcome(), 0x20, f.seq)
            h.removeCallbacks(djiNoAnswer)
            djiPrefs.edit().putBoolean(device.address, true).apply()
            djiSend(0x1D, 0x05, Dji.SUBSCRIBE, 0x00)
            if (!djiReady) { djiReady = true; h.postDelayed(djiSilent, 15_000); isReady() }
        } else if (f.set == 0x1D && f.id == 0x02) Dji.status(f.d)?.let { gotStatus(it) }
    }

    // ---- one Bluetooth operation at a time
    private fun enqueue(op: (BluetoothGatt) -> Boolean) { queue.addLast(op); next() }
    private fun next() {
        val g = gatt ?: return
        if (busy) return
        val op = queue.removeFirstOrNull() ?: return
        busy = true
        h.postDelayed(opTimeout, 30_000)
        val ok = try { op(g) } catch (_: SecurityException) { false }
        if (!ok) h.post { if (g === gatt) drop("Bluetooth error") }
    }
    /** For steps that get no answer from Bluetooth. */
    private fun skip() { val g = gatt; h.post { if (g === gatt) { h.removeCallbacks(opTimeout); busy = false; next() } } }
    private fun done(g: BluetoothGatt, st: Int) {
        if (g !== gatt) return
        h.removeCallbacks(opTimeout)
        busy = false
        if (st == BluetoothGatt.GATT_SUCCESS) next()
        else if (gopro && st in AUTH) refused("The camera refused this phone ($st)")
        else drop("Bluetooth error $st")
    }

    @Suppress("DEPRECATION")
    private fun notify(g: BluetoothGatt, id: UUID): Boolean {
        val c = g.getService(service)?.getCharacteristic(id) ?: return false
        if (!g.setCharacteristicNotification(c, true)) return false
        val d = c.getDescriptor(CCCD) ?: return false
        val on = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, on) == BluetoothStatusCodes.SUCCESS
        else { d.value = on; g.writeDescriptor(d) }
    }

    @Suppress("DEPRECATION")
    private fun write(id: UUID, payload: ByteArray) = enqueue { g ->
        val c = g.getService(service)?.getCharacteristic(id) ?: return@enqueue false
        val v = if (!gopro) payload else byteArrayOf(payload.size.toByte()) + payload
        val type = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, v, type) == BluetoothStatusCodes.SUCCESS
        else { c.writeType = type; c.value = v; g.writeCharacteristic(c) }
    }

    fun shutter(on: Boolean) {
        if (!ready || erasing) return
        if (on && beeping) beep(false)
        if (insta) {
            write(INSTA_W, Insta.shutter(on))
            enqueue {   // only reached when the camera took the command
                x3ToldAt = SystemClock.elapsedRealtime()
                // when it reports, it says itself whether that worked
                if (!x3Reports) { recording = on; if (on) recSince = x3ToldAt }
                changed(this, "$label: ${if (on) "start" else "stop"} command sent")
                skip(); true
            }
        } else if (dji) recSeq = djiSend(0x1D, 0x03, Dji.shutter(on), 0x01)
        else write(CMD, byteArrayOf(0x01, 0x01, if (on) 1 else 0))
    }
    /** The X3 was away and can't say whether it is still filming: count it as stopped, so one tap starts it. */
    fun countAsStopped() { if (insta) recording = false }
    // ---- find a lost GoPro
    @Volatile var beeping = false; private set
    private val beepEnd = Runnable { beep(false) }
    fun beep(on: Boolean) {
        h.removeCallbacks(beepEnd)
        if (!ready || !gopro || on && recording) return
        beeping = on
        write(CMD, byteArrayOf(0x16, 0x01, if (on) 1 else 0))
        if (on) h.postDelayed(beepEnd, 20_000)
        changed(this, null)
    }

    /** Switches a GoPro off, never one that is filming. It mustn't be connected to again: that would wake it up. */
    fun switchOff(): Boolean {
        if (!ready || !gopro || recording || erasing) return false
        wanted = false; h.removeCallbacks(keepAlive)
        trace("$label: switched off")
        write(CMD, byteArrayOf(0x05))
        return true
    }
    fun hilight() { if (ready && gopro) write(CMD, byteArrayOf(0x18)) }
}
