package nl.sba.cam

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import java.util.UUID

/** One camera over Bluetooth LE: a GoPro, or an Insta360 X3 (start and stop only). Everything here runs on the service's own thread. */
@SuppressLint("MissingPermission")
class GoPro(
    private val ctx: Context,
    val device: BluetoothDevice,
    val name: String,
    private val h: Handler,
    private val changed: (GoPro, String?) -> Unit,
) {
    companion object {
        private fun u(n: String) = UUID.fromString("b5f900$n-aa8d-11e3-9046-0002a5d5c51b")
        val SERVICE: UUID = UUID.fromString("0000fea6-0000-1000-8000-00805f9b34fb")
        val INSTA: UUID = UUID.fromString("0000be80-0000-1000-8000-00805f9b34fb")
        private val INSTA_W = UUID.fromString("0000be81-0000-1000-8000-00805f9b34fb")
        private val INSTA_N = UUID.fromString("0000be82-0000-1000-8000-00805f9b34fb")
        private val CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private val CMD = u("72"); private val CMD_R = u("73")
        private val SET = u("74"); private val SET_R = u("75")
        private val QUERY = u("76"); private val QUERY_R = u("77")
    }

    @Volatile var ready = false; private set
    @Volatile var state = "Not connected"; private set
    @Volatile var recording = false; private set
    @Volatile var recSince = 0L; private set
    val status = java.util.concurrent.ConcurrentHashMap<Int, Long>()

    /** The X3 has no pairing and doesn't report whether it is recording. */
    val insta = Insta.isName(name)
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
    private var reply: Pair<Int, (ByteArray?) -> Unit>? = null
    private var readId = 0x0E
    private var latency = 60L
    private val noReply = Runnable { val r = reply; reply = null; r?.second?.invoke(null) }

    private fun ask(p: ByteArray, f: (ByteArray?) -> Unit) {
        if (!ready) return f(null)
        reply = p[0].toInt() to f
        h.postDelayed(noReply, 3000)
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
        if (!ready || recording || clockBusy && !wasSet) return
        clockBusy = true
        val stop = SystemClock.elapsedRealtime() + 2500
        val fail = { clockDone("Camera clock can't be read", null) }
        fun step(prev: Long?, prevAt: Long) {
            readClock(now, false, { v, at ->
                if (prev != null && v != prev) {
                    val err = v - Clock.wall((prevAt + at) / 2)
                    val text = Clock.describe(err, ref)
                    clockDone(text, "$name: ${if (wasSet) "clock set. " else ""}$text")
                } else if (SystemClock.elapsedRealtime() > stop) fail() else step(v, at)
            }, fail)
        }
        step(null, 0)
    }

    /** Sends the new time so that it lands on the start of a second. */
    fun setClock(ref: String, now: () -> Long) {
        if (!ready || recording || clockBusy) return
        clockBusy = true; clock = "Setting clock"; changed(this, null)
        fun send(local: Boolean) {
            val w = Clock.wall(now())
            val target = (w + latency + 200 + 999) / 1000 * 1000
            h.postDelayed({
                ask(if (local) Clock.setLocal(target) else Clock.setDateTime(target)) { p ->
                    if (p != null && p.size > 1 && p[1].toInt() == 0) checkClock(ref, now, true)
                    else if (!local) send(true)
                    else clockDone("Camera refused the new time", "$name: clock not set")
                }
            }, target - latency - w)
        }
        readClock(now, false, { _, _ -> send(false) }, { send(false) })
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
        open()
    }

    private fun open() {
        close()
        if (!wanted) return
        say(if (auto) "Waiting for camera" else "Connecting")
        if (insta && auto) return waitForInsta()
        openLink()
    }

    private fun scanner() = ctx.getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner

    /** Unpaired cameras can't be waited for by address alone, so listen for the X3. Works with the screen off. */
    private fun waitForInsta() {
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
            link.connectGatt(ctx, auto && !insta, cb, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, h)
        } catch (e: SecurityException) { say("Bluetooth not allowed"); null }
    }

    fun disconnect() {
        wanted = false
        close()
        say("Disconnected")
    }

    private fun close() {
        listOf(opTimeout, discoverTimeout, keepAlive, noReply).forEach { h.removeCallbacks(it) }
        ready = false; busy = false; discovering = false
        stopScan()
        reply = null; clockBusy = false; clock = ""; clockTries = 0
        queue.clear(); asm.clear()
        try { gatt?.disconnect(); gatt?.close() } catch (_: SecurityException) {}
        gatt = null
    }

    private fun drop(why: String) {
        val was = ready
        close()
        say(why, if (was) "$name: Bluetooth lost" else null)
        if (wanted) { auto = insta || device.bondState == BluetoothDevice.BOND_BONDED
            h.postDelayed({ if (wanted && gatt == null && scan == null) open() }, if (insta) 8000 else 2000) }
    }

    private fun say(s: String, event: String? = null) { state = s; changed(this, event) }

    fun bondChanged(bond: Int) {
        val g = gatt ?: return
        if (insta || ready || discovering) return
        if (bond == BluetoothDevice.BOND_BONDED) discover(g)
        else if (bond == BluetoothDevice.BOND_NONE) { wanted = false; close(); say("Pairing failed. Put the camera in pairing mode and tap Reconnect") }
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
                if (insta || device.bondState == BluetoothDevice.BOND_BONDED) discover(g)
                else { say("Pairing: accept the request on the phone"); device.createBond() }
            } else if (s == BluetoothProfile.STATE_DISCONNECTED) drop(if (st == 0) "Camera off or out of range" else "Connection dropped ($st)")
        }

        override fun onServicesDiscovered(g: BluetoothGatt, st: Int) {
            if (g !== gatt) return
            if (g.getService(if (insta) INSTA else SERVICE) == null) return drop("Control service not found")
            if (insta) enqueue { gg -> if (!notify(gg, INSTA_N)) skip(); true }   // optional on the X3
            else {
                for (c in listOf(CMD_R, SET_R, QUERY_R)) enqueue { gg -> notify(gg, c) }
                write(QUERY, byteArrayOf(0x53) + Status.ALL.map { it.toByte() }.toByteArray())
            }
            enqueue {
                h.removeCallbacks(discoverTimeout)
                ready = true; discovering = false
                say("Ready", "$name: connected")
                skip()
                if (!insta) h.postDelayed(keepAlive, 3000)
                true
            }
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
        if (g !== gatt || insta) return
        val p = asm.getOrPut(id) { Assembler() }.add(v) ?: return
        if (id == QUERY_R) {
            val s = Status.parse(p) ?: return
            status.putAll(s)
            var event: String? = null
            s[Status.ENCODING]?.let {
                val now = it == 1L
                if (now != recording) {
                    recording = now
                    event = "$name: recording ${if (now) "started" else "stopped"}"
                    if (now) recSince = SystemClock.elapsedRealtime() - (status[Status.DURATION] ?: 0) * 1000
                }
            }
            changed(this, event)
        } else if (id == CMD_R && reply?.first == p[0].toInt()) {
            h.removeCallbacks(noReply)
            val r = reply; reply = null
            r?.second?.invoke(p)
        } else if (id == CMD_R && p.size > 1 && p[1].toInt() != 0) {
            say("Camera refused the command (busy or in a menu?)", "$name: command refused")
        }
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
        if (st != BluetoothGatt.GATT_SUCCESS) drop("Bluetooth error $st") else next()
    }

    @Suppress("DEPRECATION")
    private fun notify(g: BluetoothGatt, id: UUID): Boolean {
        val c = g.getService(if (insta) INSTA else SERVICE)?.getCharacteristic(id) ?: return false
        if (!g.setCharacteristicNotification(c, true)) return false
        val d = c.getDescriptor(CCCD) ?: return false
        val on = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        return if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, on) == BluetoothStatusCodes.SUCCESS
        else { d.value = on; g.writeDescriptor(d) }
    }

    @Suppress("DEPRECATION")
    private fun write(id: UUID, payload: ByteArray) = enqueue { g ->
        val c = g.getService(if (insta) INSTA else SERVICE)?.getCharacteristic(id) ?: return@enqueue false
        val v = if (insta) payload else byteArrayOf(payload.size.toByte()) + payload
        val type = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, v, type) == BluetoothStatusCodes.SUCCESS
        else { c.writeType = type; c.value = v; g.writeCharacteristic(c) }
    }

    fun shutter(on: Boolean) {
        if (!ready) return
        if (insta) {
            write(INSTA_W, Insta.shutter(on))
            enqueue {   // only reached when the camera took the command
                recording = on
                if (on) recSince = SystemClock.elapsedRealtime()
                changed(this, "$name: ${if (on) "start" else "stop"} command sent")
                skip(); true
            }
        } else write(CMD, byteArrayOf(0x01, 0x01, if (on) 1 else 0)) 
    }
    fun hilight() { if (ready && !insta) write(CMD, byteArrayOf(0x18)) }
}
