package nl.sba.cam

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.*
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.content.pm.ServiceInfo
import android.location.*
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import androidx.car.app.connection.CarConnection
import androidx.car.app.notification.CarNotificationManager
import androidx.lifecycle.Observer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/** Keeps the cameras connected and the GPS running while the screen is off. */
@SuppressLint("MissingPermission")
class RideService : Service(), LocationListener {
    companion object {
        const val TOGGLE = "nl.sba.cam.TOGGLE"
        const val END = "nl.sba.cam.END"
        const val MARK = "nl.sba.cam.MARK"
        fun settings(c: Context): SharedPreferences = c.getSharedPreferences("settings", MODE_PRIVATE)
        private fun labels(c: Context) = c.getSharedPreferences("labels", MODE_PRIVATE)
        private fun logFile(c: Context) = File(c.filesDir, "cameras.log")
        fun cameraLog(c: Context): String = try { logFile(c).readText() } catch (_: Exception) { "" }
        private const val CHANNEL = "ride"
        private const val CAR = "car"
        @Volatile var me: RideService? = null
        @Volatile var lastFile: Uri? = null
        @Volatile var lastFileName = ""
        @Volatile var message = ""
        /** A ride just ended, so opening the app to share it must not switch everything back on. After half an hour it's a new ride. */
        @Volatile var endedAt = 0L
        val ended get() = endedAt > 0 && SystemClock.elapsedRealtime() - endedAt < 30 * 60_000L
        /** When the app left the screen (elapsedRealtime), 0 while it's visible. */
        @Volatile var awaySince = 0L
        /** Open on Android Auto, and open on the phone. */
        @Volatile var inCar = false
        @Volatile var phoneOpen = false
        private const val IDLE = 15 * 60_000L

        fun allowed(c: Context, p: String) = c.checkSelfPermission(p) == PERMISSION_GRANTED
        fun canBluetooth(c: Context) = Build.VERSION.SDK_INT < 31 || allowed(c, BLUETOOTH_CONNECT)
        private fun live(c: Context) = File(c.filesDir, "ride.csv")

        /** Turns a ride left over from a crash or restart into a GPX file. */
        fun recover(c: Context) {
            if (me == null && live(c).exists() && export(c)) message = "Your last ride wasn't ended, so I saved it: $lastFileName"
        }

        /** Every ride this app has saved, newest first. Android only shows an app its own files. */
        fun rides(c: Context): List<Pair<Uri, String>> = try {
            val l = ArrayList<Pair<Uri, String>>()
            c.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?", arrayOf("%/SBA Cam/%", "%.gpx"),
                "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { q ->
                while (q.moveToNext()) l += ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, q.getLong(0)) to q.getString(1) }
            l
        } catch (_: Exception) { emptyList() }

        private fun save(c: Context, name: String, gpx: String): Uri {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/gpx+xml")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SBA Cam")
            }
            val uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
            c.contentResolver.openOutputStream(uri)!!.use { it.write(gpx.toByteArray()) }
            return uri
        }

        /** Saves a copy without the start and finish. The full ride stays as it is. Null when nothing would be left. */
        fun trimmed(c: Context, ride: Uri, name: String): Uri? {
            val gpx = Trim.gpx(c.contentResolver.openInputStream(ride)!!.bufferedReader().use { it.readText() }) ?: return null
            val to = name.removeSuffix(".gpx") + TRIMMED
            rides(c).filter { it.second == to }.forEach { c.contentResolver.delete(it.first, null, null) }
            return save(c, to, gpx)
        }
        const val TRIMMED = " trimmed.gpx"

        private fun export(c: Context): Boolean {
            val f = live(c)
            val first = f.useLines { l -> l.firstOrNull { it.startsWith("P,") }?.split(",")?.get(1)?.toLongOrNull() }
            if (first == null) { f.delete(); message = "Nothing saved: no GPS position was received"; return false }
            val name = "SBA ride " + SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(Date(first))
            return try {
                val gpx = f.useLines { RideFile.toGpx(it, name) }
                val uri = save(c, "$name.gpx", gpx)
                f.delete()
                lastFile = uri; lastFileName = "$name.gpx"
                message = "Saved in Downloads/SBA Cam: $lastFileName"
                true
            } catch (e: Exception) { message = "Could not save the ride yet: ${e.message}"; false }
        }
    }

    val cams = CopyOnWriteArrayList<GoPro>()
    @Volatile var logging = false; private set
    @Volatile var logSince = 0L; private set
    @Volatile var points = 0; private set
    @Volatile var metres = 0.0; private set
    @Volatile var fix: Location? = null; private set

    private lateinit var thread: HandlerThread
    private lateinit var h: Handler
    private var wake: PowerManager.WakeLock? = null
    private var out: java.io.Writer? = null
    @Volatile private var gpsTime = false
    @Volatile private var clockOffset = 0L          // GPS time minus phone time, in ms
    private var prev: Location? = null
    private var noteText = ""
    private val watch = Watch()
    private val confirm = Confirm()
    private val auto = AutoStart()
    private val together = Together()
    private var armedAt = 0L
    private var autoAt = 0L
    private var speaker: Speaker? = null
    private var lastTick = 0L
    private var born = 0L
    @Volatile var marks = 0; private set

    private val bondWatch = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            @Suppress("DEPRECATION") val d: BluetoothDevice? = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            val s = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)
            cams.find { it.device.address == d?.address }?.bondChanged(s)
        }
    }

    private val tick = object : Runnable {
        override fun run() { if (idle()) return; note(); checkClocks(); countX3(); follow(); warn(); byItself(); keepButton(); keepGps(); guard(); h.postDelayed(this, 5000) }
    }

    private var gpsAskedAt = 0L
    private var gpsQuiet = false
    private fun askGps() {
        gpsAskedAt = SystemClock.elapsedRealtime()
        try {
            getSystemService(LocationManager::class.java)
                .requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, thread.looper)
        } catch (e: Exception) { message = "GPS isn't available: ${e.message}" }
    }
    /** Android can drop the request without a word, just after an update for one. Asking again replaces it, so a search for satellites goes on. */
    private fun keepGps() {
        if ((fix?.let { age(it) } ?: Long.MAX_VALUE) < 20_000) { gpsQuiet = false; return }
        if (SystemClock.elapsedRealtime() - gpsAskedAt < 20_000) return
        if (!gpsQuiet) trace("No GPS for 20 seconds, asking for it again")
        gpsQuiet = true; askGps()
    }

    /** Nothing is running and nobody is looking: let go of GPS and the cameras. Never during a ride. */
    private fun idle(): Boolean {
        val a = awaySince
        if (logging || inCar || a == 0L || SystemClock.elapsedRealtime() - a < IDLE || cams.any { it.erasing }) return false
        trace("Closed by itself: no ride for 15 minutes"); stopSelf(); return true
    }
    /** The app was swiped away. A ride carries on, anything else stops. */
    override fun onTaskRemoved(i: Intent?) { if (!logging) { trace("Closed: app swiped away"); stopSelf() } }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("ride").apply { start() }
        h = Handler(thread.looper)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Ride recording", NotificationManager.IMPORTANCE_LOW))
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CAR, "Android Auto", NotificationManager.IMPORTANCE_LOW))
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        if (canBluetooth(this)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        try { startForeground(1, build("Getting ready"), type) }
        catch (e: Exception) { message = "Android wouldn't start the ride service: ${e.message}"; stopSelf(); return }
        me = this; born = SystemClock.elapsedRealtime()
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sbacam:ride").apply { acquire() }
        askGps()
        val f = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(bondWatch, f, null, h, RECEIVER_EXPORTED)
        else registerReceiver(bondWatch, f, null, h)
        h.post { if (settings(this).getBoolean("speak", true)) speaker = Speaker(this); restore(); useButton() }
        h.post(tick)
        watchCar()
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) { TOGGLE -> toggle(); MARK -> mark(); END -> end() }
        return START_NOT_STICKY
    }

    // ---- cameras
    private fun adapter() = getSystemService(BluetoothManager::class.java)?.adapter
    private fun prefs() = getSharedPreferences("cams", MODE_PRIVATE)

    private fun restore() {
        val a = adapter() ?: return
        if (!canBluetooth(this)) return
        for ((addr, name) in prefs().all) if (cams.none { it.device.address == addr })
            cams.add(camera(a.getRemoteDevice(addr), name.toString()).also { it.connect(true) })
    }

    private fun camera(d: BluetoothDevice, name: String) = GoPro(this, d, name, h, ::changed, ::trace)
        .also { it.label = labels(this).getString(d.address, null) ?: name }
    fun rename(c: GoPro, to: String) = h.post {
        c.label = to.ifBlank { c.name }
        labels(this).edit().putString(c.device.address, c.label).apply()
    }
    fun pairAgain(c: GoPro) = h.post { c.pairAgain() }
    fun beep(c: GoPro) = h.post { c.beep(!c.beeping) }

    private var waking: AdvertiseCallback? = null
    private val wakeEnd = Runnable { stopWaking() }
    /** Broadcasts what Insta360's remote sends to switch the X3 on. The app is already listening for it, so then it connects by itself. */
    fun wakeX3(c: GoPro) = h.post {
        stopWaking()
        val code = Insta.wakeCode(c.name) ?: return@post run { message = "${c.label} can't be woken: its Bluetooth name has no code" }
        val a = getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }?.bluetoothLeAdvertiser
            ?: return@post run { message = "This phone can't send the wake signal, or Bluetooth is off" }
        val cb = object : AdvertiseCallback() {
            override fun onStartFailure(e: Int) { message = "The wake signal could not be sent ($e)"; trace("${c.label}: wake signal failed ($e)") }
        }
        try {
            a.startAdvertising(AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setConnectable(true).build(),
                AdvertiseData.Builder().addManufacturerData(0x4C, Insta.wakeSignal(code)).build(), cb)
            waking = cb; h.postDelayed(wakeEnd, 20_000)
            message = "Waking ${c.label}. This can take 20 seconds"; trace("${c.label}: wake signal sent")
        } catch (e: SecurityException) { message = "Allow nearby devices for SBA Cam GPS in the phone's settings" }
    }
    private fun stopWaking() {
        h.removeCallbacks(wakeEnd)
        val cb = waking ?: return; waking = null
        try { getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeAdvertiser?.stopAdvertising(cb) } catch (_: Exception) {}
    }

    /** Small diary of what each camera connection did, to find out why one dropped or lost its pairing. */
    private fun trace(text: String) {
        try {
            val f = logFile(this)
            if (f.length() > 200_000) f.writeText(f.readText().takeLast(100_000))
            f.appendText(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()) + "  " + text + "\n")
        } catch (_: Exception) {}
    }

    // ---- warnings
    private fun warn() {
        val t = SystemClock.elapsedRealtime()
        val s = settings(this)
        val l = fix?.takeIf { age(it) < 10_000 }
        val gps = if (logging) minOf(fix?.let { age(it) } ?: Long.MAX_VALUE, t - logSince) else null
        val said = watch.check(t, seen(), l?.let { if (it.hasSpeed()) it.speed else null }, gps, s.getInt("x3limit", 45), s.getBoolean("forgot", true))
        val again = watch.resend.toList()
        said.forEach { warning(it) }
        confirm.check(t, seen())?.let { if (s.getBoolean("confirm", true)) tell(it) }
        cams.filter { it.device.address in again }.forEach { event("${it.label}: STOP sent again"); trace("${it.label}: STOP sent again"); it.shutter(false) }
    }
    fun seen() = cams.map { seen(it) }
    private fun seen(c: GoPro) = Cam(c.device.address, c.label, c.insta, c.ready && !c.x3Wait, c.recording, if (c.insta) c.x3Level?.toLong() else c.status[Status.BATTERY],
        c.status[Status.VIDEO_LEFT], c.status[Status.HOT] == 1L, if (c.insta) used(c) else 0, c.x3FreeGb)
    /** Good news: shown and said, without the buzz of a warning. */
    private fun tell(text: String) {
        message = SimpleDateFormat("HH:mm", Locale.US).format(Date()) + "  " + text
        trace("Said: $text")
        if (settings(this).getBoolean("speak", true)) speaker?.say(text)
    }
    private fun warning(text: String) {
        message = SimpleDateFormat("HH:mm", Locale.US).format(Date()) + "  " + text
        trace("Warning: $text")
        if (settings(this).getBoolean("speak", true)) speaker?.say(text)
        carWarning(text)
        speaker?.problem?.takeIf { it.isNotEmpty() }?.let { message += "\n$it" }
        getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 200, 100, 200), -1))
    }
    /** Before you set off: battery, card and connection of every camera, out loud and on the screen. */
    fun preRide() { h.removeCallbacks(preRideNow); h.post(preRideNow) }
    private val preRideNow: Runnable = Runnable { preRideCheck() }
    private fun preRideCheck() {
        if (logging) return
        if (cams.any { !it.ready } && SystemClock.elapsedRealtime() - born < 15_000) {   // just opened: let the cameras connect first
            message = "Connecting to your cameras…"; h.postDelayed(preRideNow, 2000); return
        }
        val l = PreRide.report(cams.map { seen(it) }, fix?.let { age(it) < 10_000 } == true)
        message = l.joinToString("\n"); trace("Pre-ride check: " + l.joinToString("; "))
        if (settings(this).getBoolean("speak", true)) l.forEach { speaker?.say(it) }
    }
    fun setSpeak(on: Boolean) = h.post {
        if (on && speaker == null) speaker = Speaker(this)
        if (!on) { speaker?.close(); speaker = null }
    }
    fun testVoice() = h.post {
        val s = speaker ?: Speaker(this).also { speaker = it }
        s.say("SBA Cam here. This is how warnings sound. Ride more, worry less")
        h.postDelayed({ if (s.problem.isNotEmpty()) message = s.problem }, 3000)
    }

    /** For when the X3 doesn't say how full its battery is: count how long it films on it. A night off counts as charged. */
    private fun used(c: GoPro) = settings(this).getLong("used" + c.device.address, 0)
    fun usedMinutes(c: GoPro) = used(c) / 60_000
    fun newBattery(c: GoPro) = h.post { settings(this).edit().putLong("used" + c.device.address, 0).apply(); warn() }
    private fun countX3() {
        val t = SystemClock.elapsedRealtime()
        val step = if (lastTick == 0L) 0 else t - lastTick
        lastTick = t
        for (c in cams) if (c.insta && c.ready && c.recording) {
            val s = settings(this); val k = c.device.address; val now = System.currentTimeMillis()
            val before = if (now - s.getLong("filmed$k", now) > 6 * 3600_000L) 0 else used(c)
            s.edit().putLong("used$k", before + step).putLong("filmed$k", now).apply()
        }
    }

    /** "Good bit": tags the moment in every GoPro that is recording, and on the map. */
    fun mark() = h.post {
        if (!logging) { message = "Press REC first, then you can mark good bits"; return@post }
        val tagged = cams.filter { it.ready && it.recording && it.gopro }
        tagged.forEach { it.hilight() }
        marks++
        event("GOOD BIT $marks" + if (tagged.isEmpty()) "" else " (${tagged.joinToString { it.label }})")
        message = "Good bit $marks marked"
        if (settings(this).getBoolean("speak", true)) speaker?.say("Marked")
        getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(250, -1))
    }

    fun add(d: BluetoothDevice, name: String) = h.post {
        prefs().edit().putString(d.address, name).apply()
        val c = cams.find { it.device.address == d.address } ?: camera(d, name).also { cams.add(it) }
        c.connect(false)
    }
    fun forget(c: GoPro) = h.post { prefs().edit().remove(c.device.address).apply(); c.disconnect(); cams.remove(c); watch.forget(c.device.address); together.forget(c.device.address) }
    fun reconnect(c: GoPro) = h.post { c.connect(false) }
    fun disconnect(c: GoPro) = h.post { c.disconnect() }
    fun one(c: GoPro) = h.post {
        if (!c.recording) { startLog(); watch.atStart(listOf(seen(c))).forEach { warning(it) } }
        else together.riderStopped(c.device.address)
        confirm.expect(listOf(c.device.address), !c.recording, SystemClock.elapsedRealtime())
        shutter(c, !c.recording)
    }
    private fun shutter(c: GoPro, on: Boolean) { watch.asked(c.device.address, on, SystemClock.elapsedRealtime()); c.shutter(on) }
    /** Never during a ride, and never while anything records. */
    fun eraseCard(c: GoPro) = h.post {
        if (logging || cams.any { it.recording && it.ready }) { message = "End the ride and stop the cameras first. Nothing was erased"; return@post }
        message = "Erasing the SD card in ${c.label}. Leave the camera on"
        c.eraseCard { message = it }
    }
    fun hilight(c: GoPro) = h.post { c.hilight(); event("${c.label}: HiLight") }

    private fun changed(c: GoPro, e: String?) {
        if (e != null) {
            if (c.recording && e.endsWith("started")) startLog()   // also when REC is pressed on the camera itself
            event(e)
            // a STOP it missed still has to be sent, so then it stays as it was
            if (c.insta && c.ready && c.recording && !c.x3Reports && !c.x3Wait && (e.endsWith(": connected") || e.endsWith("if it's filming")) && c.device.address !in watch.owed) c.countAsStopped()
            note()
            if (me != null) { follow(); warn() }
        }
    }

    /** One camera started, so the others follow. Also for a GoPro that connects while the others are filming. */
    private fun follow() {
        val t = SystemClock.elapsedRealtime()
        val ids = together.check(t, cams.filter { !it.erasing }.map { seen(it) }, watch.owed, settings(this).getBoolean("together", true))
        if (ids.isEmpty()) return
        val go = cams.filter { it.device.address in ids }
        event("Started with the others: " + go.joinToString { it.label }); trace("Started with the others: " + go.joinToString { it.label })
        confirm.expect(cams.filter { it.ready && (it.recording || it in go) }.map { it.device.address }, true, t)
        watch.atStart(go.map { seen(it) }).forEach { warning(it) }
        go.forEach { shutter(it, true) }
    }

    /** An X3 that doesn't say whether it records only counts when no other camera is connected. */
    fun isRecording(): Boolean {
        val live = cams.filter { it.ready }
        // every link is down: STOP still has to be possible, and is sent once a camera is back
        if (live.isEmpty()) return cams.any { it.recording && it.device.address !in watch.owed }
        return (live.filter { !it.insta || it.x3Reports }.ifEmpty { live }).any { it.recording }
    }

    fun stopOwed(c: GoPro) = c.device.address in watch.owed

    /** The big button: all cameras together. Without cameras it only starts the GPS log. */
    fun toggle() = h.post {
        val rec = isRecording()
        // pressed just as the cameras started by themselves: that was meant as REC, not as STOP
        if (rec && autoAt > 0 && SystemClock.elapsedRealtime() - autoAt < 5000) tell("Already recording") else all(!rec, if (rec) "STOP pressed" else "REC pressed")
    }
    private fun all(on: Boolean, why: String) {
        val live = cams.filter { it.ready }
        val rec = !on
        val newRide = !logging
        if (!logging) startLog()
        event(why)
        if (rec) { auto.stopped(); together.stopped(SystemClock.elapsedRealtime()) }
        else together.started(live.map { it.device.address }, SystemClock.elapsedRealtime())
        // the X3 can't always say whether it records (a new battery, say), so then it gets the command anyway. A STOP always
        val go = live.filter { it.recording == rec || it.insta && (rec || !it.x3Reports) }
        confirm.expect(go.map { it.device.address }, on, SystemClock.elapsedRealtime())
        go.forEach { shutter(it, !rec) }
        val away = cams.filter { !it.ready && it.recording }
        if (rec) away.forEach { watch.asked(it.device.address, false, SystemClock.elapsedRealtime()); event("${it.label}: missed STOP, not connected") }
        else { away.forEach { watch.dropStop(it.device.address) }
            val gone = watch.missing(cams.map { seen(it) }, newRide)?.also { event(it) }
            val say = listOfNotNull(gone) + watch.atStart(live.map { seen(it) })
            say.forEach { warning(it) }
            if (say.size > 1) message = say.joinToString("\n")
        }
        getSystemService(Vibrator::class.java)?.vibrate(
            if (rec) VibrationEffect.createWaveform(longArrayOf(0, 60, 60, 60), -1) else VibrationEffect.createOneShot(120, -1))
        note()
        if (rec) warn()
    }

    // ---- start by itself when the ride begins
    private fun byItself() {
        val t = SystemClock.elapsedRealtime()
        val v = fix?.takeIf { age(it) < 10_000 && it.hasSpeed() }?.speed
        val ready = cams.any { it.ready } && cams.none { it.erasing }
        val s = settings(this)
        val limit = if (s.getBoolean("auto", false)) s.getInt("autoSpeed", 20) / 3.6f else 0f
        if (!auto.check(t, v, isRecording(), ready, limit, s.getInt("autoHold", 10) * 1000L, s.getInt("autoRest", 5) * 60_000L)) return
        autoAt = t
        trace("Started by speed"); tell("Starting the cameras"); all(true, "Started by speed")
    }

    // ---- Bluetooth button on the handlebar. It broadcasts its presses, so this only has to listen, also with the screen off
    private var ear: ScanCallback? = null
    private var earSince = 0L
    private val once = BtHome.Once()
    fun useButton() { h.post { deaf(); listen() } }
    private fun ears() = adapter()?.takeIf { it.isEnabled }?.bluetoothLeScanner
    private fun deaf() { val e = ear ?: return; ear = null; try { ears()?.stopScan(e) } catch (_: Exception) {} }
    private fun listen() {
        val addr = settings(this).getString("button", null) ?: return
        if (Build.VERSION.SDK_INT >= 31 && !allowed(this, BLUETOOTH_SCAN)) return
        val e = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult) {
                val m = BtHome.parse(r.scanRecord?.getServiceData(ParcelUuid.fromString(BtHome.SHORT))) ?: return
                h.post { if (ear === this && me != null) pressed(once.take(m, SystemClock.elapsedRealtime())) }
            }
            override fun onScanFailed(code: Int) { h.post { if (ear === this) { ear = null; trace("Handlebar button: search failed ($code)") } } }
        }
        try {
            val s = ears() ?: return
            ear = e; earSince = SystemClock.elapsedRealtime()
            // a press is only on the air for a second or so, too short for the slower ways of listening
            s.startScan(listOf(ScanFilter.Builder().setDeviceAddress(addr).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), e)
        } catch (x: Exception) { ear = null; trace("Handlebar button: $x") }
    }
    /** Android slows a search down after ten minutes, and Bluetooth may have been off, so start afresh now and then. */
    private fun keepButton() {
        if (settings(this).getString("button", null) == null) return
        if (ear == null || SystemClock.elapsedRealtime() - earSince > 8 * 60_000) { deaf(); listen() }
    }
    private fun pressed(e: Int) {
        if (e == 0) return
        trace("Handlebar button: $e")
        when (e) { BtHome.PRESS -> toggle(); BtHome.DOUBLE -> mark(); BtHome.LONG -> tell(Confirm.status(seen())) }
    }

    // ---- clocks: GPS time once there has been a fix, else phone time
    private fun now() = System.currentTimeMillis() + clockOffset
    private fun checkClocks() {
        if (gpsTime) cams.filter { it.ready && it.gopro && !it.recording && it.clock.isEmpty() && !it.clockBusy && it.clockTries < 3 }
            .forEach { it.clockTries++; it.checkClock("GPS", ::now) }
        // by itself: only with GPS time, and never while something is filming
        if (gpsTime && settings(this).getBoolean("autoClock", false) && cams.none { it.recording })
            cams.filter { it.ready && it.clockOff && !it.clockBusy && !it.erasing }.forEach { trace("${it.label}: ${it.clock}, setting it"); it.setClock("GPS", ::now) }
    }
    fun setClocks() = h.post {
        val live = cams.filter { it.ready && it.gopro }
        message = when {
            live.isEmpty() -> "Connect a GoPro first"
            live.any { it.recording } -> "Stop recording before changing the clocks"
            else -> { live.forEach { it.setClock(if (gpsTime) "GPS" else "phone", ::now) }
                if (gpsTime) "" else "No GPS yet, so I used the phone's time" }
        }
    }

    // ---- GPS log: runs from the first REC until End ride, so a dropped camera link never stops it
    private fun startLog() {
        if (logging) return
        if (live(this).exists() && !export(this)) if (live(this).exists()) return
        out = live(this).bufferedWriter()
        logging = true; logSince = SystemClock.elapsedRealtime(); points = 0; marks = 0; metres = 0.0; prev = null; message = ""
        fix?.let { if (age(it) < 5000) log(it) }
        cams.filter { it.clock.startsWith("Clock ") }.forEach { event("${it.label}: ${it.clock}") }
        note()
    }

    /** If Android shuts the app down during a ride, an alarm that is no longer put off tells the rider. */
    private fun guard() {
        val t = SystemClock.elapsedRealtime()
        if (!logging || armedAt > 0 && t - armedAt < 60_000) return
        armedAt = t; Guard.arm(this)
    }

    private fun age(l: Location) = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000

    override fun onLocationChanged(l: Location) {
        fix = l
        gpsTime = true
        clockOffset = l.time - (System.currentTimeMillis() - age(l))
        if (logging) log(l)
        // the X3 has no GPS of its own. Nothing vague, that would draw a wrong line in the video
        if (!l.hasAccuracy() || l.accuracy < 50) h.post { cams.forEach { it.sendGps(l.time, l.latitude, l.longitude, l.speed.toDouble(), l.bearing.toDouble(), l.altitude) } }
    }
    override fun onProviderEnabled(p: String) {}
    override fun onProviderDisabled(p: String) { message = "Location is switched off on the phone" }

    private fun log(l: Location) {
        put(RideFile.point(l.time, l.latitude, l.longitude, if (l.hasAltitude()) l.altitude else null,
            if (l.hasSpeed()) l.speed else null, if (l.hasAccuracy()) l.accuracy else null))
        val good = !l.hasAccuracy() || l.accuracy < 30
        val moving = !l.hasSpeed() || l.speed > 0.8f
        if (good) { prev?.let { if (moving) metres += it.distanceTo(l) }; prev = l }
        points++
    }

    private fun event(text: String) {
        if (!logging) return
        val l = fix?.takeIf { age(it) < 10_000 }
        put(RideFile.event(System.currentTimeMillis() + clockOffset, l?.latitude, l?.longitude, text))
    }

    private fun put(s: String) {
        try { out?.run { write(s + "\n"); flush() } } catch (e: Exception) { message = "Can't write the ride: ${e.message}" }
    }

    /** Saves the ride and lets go of the cameras and the GPS. It doesn't stop a camera that is still recording. */
    fun end() = h.post {
        if (logging) {
            endedAt = SystemClock.elapsedRealtime()
            event("Ride ended")
            logging = false; armedAt = 0; Guard.cancel(this)
            out?.close(); out = null
            export(this)
            // the command needs a moment to get there before Bluetooth is let go
            if (settings(this).getBoolean("switchOff", false) && cams.count { it.switchOff() } > 0) {
                h.postDelayed({ if (!logging) stopSelf() }, 1500); return@post
            }
        }
        stopSelf()
    }

    // ---- notification
    private fun build(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun act(a: String, n: Int) = PendingIntent.getService(this, n, Intent(this, RideService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)
        val rec = isRecording()
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_note)
            .setContentTitle(if (logging) "SBA Cam is recording GPS" else "SBA Cam is ready").setContentText(text)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(null, if (rec) "STOP cameras" else "REC", act(TOGGLE, 1)).build())
            .also { if (logging) it.addAction(Notification.Action.Builder(null, "GOOD BIT", act(MARK, 3)).build()) }
            .addAction(Notification.Action.Builder(null, if (logging) "End ride" else "Close", act(END, 2)).build())
            .build()
    }

    // ---- Android Auto's notifications: the phone stays quiet, the importance is only for the car
    private var car: CarConnection? = null
    private val carWatch = Observer<Int> { type -> h.post { inAuto = type == CarConnection.CONNECTION_TYPE_PROJECTION; carNote() } }
    private var inAuto = false
    private var carShown: CarCard? = null
    private fun watchCar() = try { car = CarConnection(this).also { it.type.observeForever(carWatch) } } catch (e: Exception) { trace("Android Auto can't be watched: ${e.message}") }

    private fun carNote() {
        val c = if (inAuto && settings(this).getBoolean("carNote", true)) CarCard.of(logging, isRecording(), marks, seen()) else null
        if (c == carShown) return
        carShown = c
        try { CarNotificationManager.from(this).run { if (c == null) { cancel(2); cancel(3) } else notify(2, CarCard.notice(this@RideService, CAR, c.title, c.text, false, c)) } }
        catch (e: Exception) { trace("Android Auto notification failed: ${e.message}") }
    }
    /** A problem comes up over the map for a moment. */
    private fun carWarning(text: String) {
        if (carShown == null) return
        try { CarNotificationManager.from(this).notify(3, CarCard.notice(this, CAR, "SBA Cam", text, true, null)) }
        catch (e: Exception) { trace("Android Auto warning failed: ${e.message}") }
    }

    private fun note() {
        carNote()
        val on = cams.count { it.ready }; val rec = cams.count { it.recording }
        val gps = fix?.takeIf { age(it) < 10_000 }?.let { "GPS OK" } ?: "waiting for GPS"
        val s = "$gps · $on of ${cams.size} cameras connected" + (if (rec > 0) " · $rec recording" else "") + "|$logging"
        if (s == noteText) return
        noteText = s
        getSystemService(NotificationManager::class.java).notify(1, build(s.substringBefore("|")))
    }

    override fun onDestroy() {
        me = null
        car?.type?.removeObserver(carWatch)
        try { getSystemService(LocationManager::class.java).removeUpdates(this) } catch (_: Exception) {}
        try { unregisterReceiver(bondWatch) } catch (_: Exception) {}
        h.removeCallbacks(tick)
        h.post { deaf(); stopWaking(); speaker?.close(); cams.forEach { it.disconnect() }; try { out?.close() } catch (_: Exception) {}; thread.quitSafely() }
        wake?.let { if (it.isHeld) it.release() }
        getSystemService(NotificationManager::class.java).run { cancel(1); cancel(2); cancel(3) }
        super.onDestroy()
    }
}
