package nl.sba.cam

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.*
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*

@SuppressLint("SetTextI18n", "MissingPermission")
class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val ink = Color.parseColor("#F4F6FB"); private val mute = Color.parseColor("#A9B6D8")
    private val gold = Color.parseColor("#F2C14E"); private val red = Color.parseColor("#E5383B")
    private val card = Color.parseColor("#0F2459"); private val line = Color.parseColor("#2A4288")
    private lateinit var rec: Button; private lateinit var timer: TextView; private lateinit var sub: TextView
    private lateinit var gps: TextView; private lateinit var box: LinearLayout; private lateinit var end: Button
    private lateinit var share: Button; private lateinit var msg: TextView; private lateinit var battery: Button
    private lateinit var clocks: Button; private lateinit var good: Button; private lateinit var update: Button
    private lateinit var home: ScrollView; private lateinit var setup: ScrollView; private lateinit var setBox: LinearLayout
    private lateinit var addFirst: Button; private lateinit var setMsg: TextView; private lateinit var pre: Button; private lateinit var close: Button
    private var shown = ""

    private fun settings(open: Boolean) {
        home.visibility = if (open) View.GONE else View.VISIBLE; setup.visibility = if (open) View.VISIBLE else View.GONE
        if (open) setup.scrollTo(0, 0)
    }
    @Deprecated("Fine for one extra screen")
    override fun onBackPressed() { @Suppress("DEPRECATION") if (setup.visibility == View.VISIBLE) settings(false) else super.onBackPressed() }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun shape(fill: Int, stroke: Int, r: Int, w: Int = 1) = GradientDrawable().apply { setColor(fill); setStroke(dp(w), stroke); cornerRadius = dp(r).toFloat() }
    private fun text(size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        textSize = size; setTextColor(color); if (bold) typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }
    private fun button(label: String, main: Boolean = false, tap: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 17f; minHeight = dp(56)
        setTextColor(if (main) Color.parseColor("#1B1503") else ink)
        background = shape(if (main) gold else card, if (main) gold else line, 12); stateListAnimator = null
        setOnClickListener { tap() } }
    /** A setting that is on or off, saved as soon as it's tapped. */
    private fun option(label: String, key: String, usual: Boolean) = Switch(this).apply {
        text = label; textSize = 17f; setTextColor(ink); minHeight = dp(56); isChecked = RideService.settings(this@MainActivity).getBoolean(key, usual)
        setOnCheckedChangeListener { _, v -> RideService.settings(this@MainActivity).edit().putBoolean(key, v).apply() } }
    private fun LinearLayout.put(v: View, top: Int = 12, w: Int = MATCH_PARENT, hgt: Int = WRAP_CONTENT) {
        addView(v, LinearLayout.LayoutParams(w, hgt).apply { topMargin = dp(top); gravity = Gravity.CENTER_HORIZONTAL }) }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        fun page() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(40)) }
        fun top(title: String, b: Button) = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL
            addView(text(26f, ink, true).apply { text = title }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)); addView(b) }
        val col = page(); val set = page()
        home = ScrollView(this).apply { addView(col) }
        setup = ScrollView(this).apply { addView(set); visibility = View.GONE }
        setContentView(FrameLayout(this).apply { fitsSystemWindows = true; addView(home); addView(setup) })

        // what's needed on a ride
        col.put(top("SBA Cam GPS", button("Settings") { settings(true) }.apply { setPadding(dp(18), 0, dp(18), 0) }), 0)
        gps = text(16f, mute); col.put(gps, 4)
        update = button("") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(newUrl))) }.apply { visibility = View.GONE }; col.put(update)
        rec = Button(this).apply { textSize = 34f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            stateListAnimator = null; setOnClickListener { if (RideService.me == null) startAgain() else withService { it.toggle() } } }
        col.put(rec, 24, dp(220), dp(220))
        timer = text(44f, ink, true).apply { gravity = Gravity.CENTER }; col.put(timer, 14)
        sub = text(16f, mute).apply { gravity = Gravity.CENTER }; col.put(sub, 2)
        pre = button("Pre-ride check") { withService { it.preRide() } }; col.put(pre, 14)
        good = button("GOOD BIT") { withService { it.mark() } }.apply { textSize = 24f; minHeight = dp(76); background = shape(Color.parseColor("#1F6FEB"), line, 12) }
        col.put(good, 14)
        end = button("End ride and save GPX", true) { confirmEnd() }; col.put(end, 18)
        msg = text(15f, gold).apply { gravity = Gravity.CENTER }; col.put(msg)
        share = button("Share last GPX") { shareLast() }; col.put(share)
        close = button("Close app") { closeApp() }; col.put(close)
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; col.put(box, 0)
        addFirst = button("+ Add camera") { addCamera() }; col.put(addFirst, 14)
        battery = button("Let it run with the screen off") { openSettings() }; col.put(battery)

        // everything else
        set.put(top("Settings", button("Done", true) { settings(false) }.apply { setPadding(dp(18), 0, dp(18), 0) }), 0)
        setBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; set.put(setBox, 0)
        set.put(button("+ Add camera") { addCamera() }, 14)
        set.put(button("Share an older ride") { olderRides() })
        clocks = button("Set camera clocks to GPS time") { withService { it.setClocks() } }; set.put(clocks)
        set.put(option("Set GoPro clocks by itself when they connect", "autoClock", false))
        setMsg = text(15f, gold).apply { gravity = Gravity.CENTER }; set.put(setMsg)
        if (otherApps().isNotEmpty()) set.put(button("Close other camera apps") { closeOthers() })
        set.put(button("Spoken warnings") { warnings() })
        set.put(option("Start one camera, start them all", "together", true))
        set.put(button("Start by itself when I ride off") { autoStart() })
        set.put(button("Handlebar button") { handlebar() })
        set.put(text(17f, gold, true).apply { text = "New, still being tested" }, 18)
        set.put(option("Switch the GoPros off when I end a ride", "switchOff", false))
        set.put(option("Beep button to find a GoPro", "beep", false))
        set.put(option("Wake button for the X3", "wake", false))
        set.put(option("Read the X3's battery and status", "x3read", false))
        set.put(option("Send the phone's GPS to the X3", "x3gps", false))
        set.put(button("Share camera log") { shareLog() })
        if (!BuildConfig.STORE) set.put(button("Check for updates") { Toast.makeText(this, "Checking…", Toast.LENGTH_SHORT).show(); lookForUpdate(true) })
        set.put(button("Privacy policy") { privacy() })
        set.put(button("Contact: Scottishbikerabroad@gmail.com") { contact() }.apply { textSize = 15f })
        set.put(text(14f, mute).apply {
            text = "GPS records from the first REC until you end the ride. You can lock the phone: REC and End ride are also in the notification. " +
                "Without cameras, REC only records GPS. Close the web version and other camera apps first. The X3 can only be started and stopped. GOOD BIT tags the moment in the GoPros and on the GPX.\n\n${if (BuildConfig.STORE) "Version" else "Test version"} ${BuildConfig.VERSION_NAME}" }, 20)
        askPermissions()
        if (!BuildConfig.STORE) lookForUpdate()
    }

    // ---- new version? Asks GitHub when the app opens; without a connection nothing happens
    @Volatile private var newName = ""; @Volatile private var newUrl = ""
    private fun lookForUpdate(asked: Boolean = false) = Thread {
        var ok = false
        try {
            val c = java.net.URL("https://api.github.com/repos/garyknight1965/sba-camera-remote/releases?per_page=100").openConnection()
            c.connectTimeout = 8000; c.readTimeout = 8000
            val all = org.json.JSONArray(c.getInputStream().bufferedReader().use { it.readText() })
            val files = (0 until all.length()).map { all.getJSONObject(it) }.filter { it.getJSONArray("assets").length() > 0 }
                .associate { it.getString("tag_name") to it.getJSONArray("assets").getJSONObject(0).getString("browser_download_url") }
            Version.latest(files.keys.toList(), BuildConfig.VERSION_NAME)?.let { newUrl = files.getValue("android-v$it"); newName = it }
            ok = true
        } catch (_: Exception) {}
        if (asked) ui.post { if (!isFinishing && !isDestroyed) tellUpdate(ok) }
    }.start()
    private fun tellUpdate(ok: Boolean) {
        val d = AlertDialog.Builder(this)
        if (newName.isNotEmpty()) d.setTitle("Version $newName is ready")
            .setMessage("You have ${BuildConfig.VERSION_NAME}. Download it, then open the file to install it over this one." +
                if (RideService.me?.logging == true) " End the ride first: installing closes the app." else "")
            .setPositiveButton("Download") { _, _ -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(newUrl))) }.setNegativeButton("Later", null)
        else d.setMessage(if (ok) "You have the latest version (${BuildConfig.VERSION_NAME})." else "Couldn't check for updates. Is the phone online?").setPositiveButton("OK", null)
        d.show()
    }

    private fun warnings() {
        val s = RideService.settings(this)
        val on = booleanArrayOf(s.getBoolean("speak", true), s.getBoolean("forgot", true), s.getBoolean("confirm", true))
        AlertDialog.Builder(this).setTitle("Warnings in your headset")
            .setMultiChoiceItems(arrayOf("Say warnings out loud", "Tell me if I forget to record or to stop", "Say when the cameras have started and stopped"), on) { _, i, v ->
                s.edit().putBoolean(listOf("speak", "forgot", "confirm")[i], v).apply()
                if (i == 0) withService { it.setSpeak(v) } }
            .setNeutralButton("Test voice") { _, _ -> withService { it.testVoice() } }
            .setPositiveButton("Done", null).show()
    }
    /** Quik, Mimo and Insta360 can hold on to a camera. Android lets nobody but the user stop another app, so go straight to the right screen. */
    private fun otherApps(): List<Pair<String, String>> {
        val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(launch, 0).map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .filter { (n, p) -> OtherApps.isCameraApp(n, p) }.distinctBy { it.second }
    }
    private fun closeOthers() {
        val apps = otherApps()
        AlertDialog.Builder(this).setTitle("Tap an app, then Force stop")
            .setItems(apps.map { it.first }.toTypedArray()) { _, i ->
                Toast.makeText(this, "Tap Force stop, then go back", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${apps[i].second}"))) }
            .setNegativeButton("Done", null).show()
    }
    /** On or off, and the three numbers behind it. Everything is saved as it is changed. */
    private fun autoStart() {
        val s = RideService.settings(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(12), dp(24), 0) }
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun look(on: Boolean) { rows.visibility = if (on) View.VISIBLE else View.GONE }
        @Suppress("DEPRECATION")
        col.put(Switch(this).apply { text = "Start by itself"; textSize = 18f; minHeight = dp(56); isChecked = s.getBoolean("auto", false)
            setOnCheckedChangeListener { _, v -> s.edit().putBoolean("auto", v).apply(); look(v) } }, 0)
        fun slider(key: String, usual: Int, from: Int, to: Int, step: Int, words: (Int) -> String) {
            val t = TextView(this).apply { textSize = 16f; text = words(s.getInt(key, usual)) }
            rows.put(t, 14)
            rows.put(SeekBar(this).apply { max = (to - from) / step; progress = (s.getInt(key, usual) - from) / step; minimumHeight = dp(48)
                contentDescription = key
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(b: SeekBar, p: Int, user: Boolean) { val v = from + p * step; t.text = words(v); if (user) s.edit().putInt(key, v).apply() }
                    override fun onStartTrackingTouch(b: SeekBar) {}
                    override fun onStopTrackingTouch(b: SeekBar) {} }) }, 4)
        }
        slider("autoSpeed", 20, 10, 100, 5) { "When I ride $it km/h or faster" }
        slider("autoHold", 10, 5, 60, 5) { "For at least $it seconds" }
        slider("autoRest", 5, 1, 30, 1) { "After I press STOP: again once I've stood still for $it minute${if (it == 1) "" else "s"}" }
        rows.put(TextView(this).apply { textSize = 14f; text = "Open SBA Cam before you set off. It only starts the cameras, it never stops them." }, 14)
        col.put(rows, 0); look(s.getBoolean("auto", false))
        AlertDialog.Builder(this).setTitle("Start when I ride off").setView(ScrollView(this).apply { addView(col) }).setPositiveButton("Done", null).show()
    }
    private fun handlebar() {
        val s = RideService.settings(this)
        val has = s.getString("button", null) != null
        val d = AlertDialog.Builder(this).setTitle("Handlebar button")
            .setMessage((if (has) "A button is set up.\n\n" else "") + "1 press: REC or STOP\n2 presses: GOOD BIT\nLong press: tells you what each camera is doing\n\n" +
                "It works with the screen off. You need a Bluetooth button that uses BTHome, such as a Shelly BLU Button. Selfie and music remotes don't work.")
            .setPositiveButton(if (has) "Use another button" else "Set up") { _, _ -> findButton() }.setNegativeButton("Close", null)
        if (has) d.setNeutralButton("Remove") { _, _ -> s.edit().remove("button").apply(); RideService.me?.useButton() }
        d.show()
    }
    private fun findButton() {
        if (Build.VERSION.SDK_INT >= 31 && !RideService.allowed(this, BLUETOOTH_SCAN)) return askPermissions()
        val sc = scanner() ?: run { Toast.makeText(this, "Switch Bluetooth on first", Toast.LENGTH_LONG).show(); return }
        val d = AlertDialog.Builder(this).setTitle("Press your button now").setMessage("Listening…").setNegativeButton("Cancel", null).setOnDismissListener { stopScan() }.create()
        val cb = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult) {
                if (scan !== this) return
                val m = BtHome.parse(r.scanRecord?.getServiceData(ParcelUuid.fromString(BtHome.SHORT))) ?: return
                if (m.locked) return d.setMessage("Found a button with encryption on. Switch encryption off in the button's own app, then try again.")
                if (m.event == 0) return
                stopScan(); d.dismiss()
                RideService.settings(this@MainActivity).edit().putString("button", r.device.address).apply()
                withService { it.useButton() }
                Toast.makeText(this@MainActivity, "Button found and saved", Toast.LENGTH_LONG).show()
            }
            override fun onScanFailed(e: Int) { d.setMessage("Bluetooth search failed ($e)") }
        }
        stopScan(); scan = cb
        d.show()
        sc.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
    }
    private fun x3Limit() {
        val s = RideService.settings(this)
        val n = intArrayOf(30, 45, 60, 75, 0)
        AlertDialog.Builder(this).setTitle("Remind me to check the X3 battery after")
            .setSingleChoiceItems(n.map { if (it == 0) "Never" else "$it minutes of filming" }.toTypedArray(), n.indexOf(s.getInt("x3limit", 45))) { d, i ->
                s.edit().putInt("x3limit", n[i]).apply(); d.dismiss() }.show()
    }
    private fun rename(c: GoPro) {
        val e = EditText(this).apply { setText(c.label); setSingleLine(); selectAll() }
        AlertDialog.Builder(this).setTitle("Name for this camera").setMessage("This is the name you hear in your headset, such as HERO13.").setView(e)
            .setPositiveButton("Save") { _, _ -> withService { it.rename(c, e.text.toString().trim()) } }.setNegativeButton("Cancel", null).show()
    }
    private fun eraseCard(c: GoPro) {
        val v = c.status[Status.SPACE_KB]
        val copied = CheckBox(this).apply { text = "I've copied everything I want to keep"; textSize = 16f }
        val d = AlertDialog.Builder(this).setTitle("Erase the SD card in ${c.label}?")
            .setMessage("This deletes ALL videos and photos on this camera's card, for good. You can't undo it." + (v?.let { "\n\nFree space now: %.0f GB".format(it / 1048576.0) } ?: ""))
            .setView(FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(copied) })
            .setPositiveButton("Next") { _, _ ->
                AlertDialog.Builder(this).setTitle("Last check: ${c.label}").setMessage("Erase everything on this card now?")
                    .setPositiveButton("Erase everything") { _, _ -> RideService.me?.eraseCard(c) }.setNegativeButton("Cancel", null).show() }
            .setNegativeButton("Cancel", null).show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
        copied.setOnCheckedChangeListener { _, on -> d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = on }
    }
    private fun privacy() {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://garyknight1965.github.io/sba-camera-remote/privacy.html"))) }
        catch (_: android.content.ActivityNotFoundException) { Toast.makeText(this, "No browser found on this phone", Toast.LENGTH_LONG).show() }
    }
    private fun contact() {
        try { startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:Scottishbikerabroad@gmail.com?subject=" + Uri.encode("SBA Cam GPS ${BuildConfig.VERSION_NAME}")))) }
        catch (_: android.content.ActivityNotFoundException) { Toast.makeText(this, "No email app found on this phone", Toast.LENGTH_LONG).show() }
    }
    private fun shareLog() {
        val t = RideService.cameraLog(this).takeLast(60_000)
        if (t.isEmpty()) { Toast.makeText(this, "The log is still empty", Toast.LENGTH_SHORT).show(); return }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), "Share camera log"))
    }

    // ---- permissions
    private fun askPermissions() {
        val need = mutableListOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 31) need += listOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 33) need += POST_NOTIFICATIONS
        if (need.all { RideService.allowed(this, it) }) return
        if (RideService.allowed(this, ACCESS_FINE_LOCATION)) return requestPermissions(need.toTypedArray(), 1)
        // Google Play wants this said before Android asks for location
        AlertDialog.Builder(this).setTitle("Your location")
            .setMessage("SBA Cam GPS collects location data to record your ride as a GPX track and to start the cameras when you ride off, if you switch that on. " +
                "It does this even when the app is in the background or the screen is off, until you end the ride or close the app.\n\n" +
                "Your rides stay on this phone unless you share them, or choose to send GPS to your Insta360 X3.")
            .setPositiveButton("Continue") { _, _ -> requestPermissions(need.toTypedArray(), 1) }
            .setNeutralButton("Privacy policy") { _, _ -> privacy() }
            .setNegativeButton("Not now", null).show()
    }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        if (c == 2) { val w = toWake; toWake = null
            if (w != null && r.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) withService { it.wakeX3(w) }
            else RideService.message = "Allow nearby devices for SBA Cam GPS in the phone's settings"
            return }
        startRide()
    }
    private var toWake: GoPro? = null
    /** Broadcasting is a permission of its own, asked for the first time it's used. */
    private fun wake(c: GoPro) {
        if (Build.VERSION.SDK_INT >= 31 && !RideService.allowed(this, BLUETOOTH_ADVERTISE)) { toWake = c; requestPermissions(arrayOf(BLUETOOTH_ADVERTISE), 2) }
        else withService { it.wakeX3(c) }
    }

    private fun startRide(): Boolean {
        if (!RideService.allowed(this, ACCESS_FINE_LOCATION)) {
            RideService.message = "Allow precise location for SBA Cam GPS in the phone's settings"; return false }
        if (RideService.me == null) startForegroundService(Intent(this, RideService::class.java))
        return true
    }
    private fun withService(tries: Int = 20, f: (RideService) -> Unit) {
        val s = RideService.me
        if (s != null) f(s) else if (startRide() && tries > 0) ui.postDelayed({ withService(tries - 1, f) }, 150)
    }

    override fun onResume() {
        super.onResume()
        RideService.recover(this); Guard.clear(this)
        RideService.phoneOpen = true; RideService.awaySince = 0
        if (!RideService.ended && RideService.allowed(this, ACCESS_FINE_LOCATION)) startRide()
        ui.post(refresh)
    }
    override fun onPause() { super.onPause(); RideService.phoneOpen = false; RideService.awaySince = SystemClock.elapsedRealtime(); ui.removeCallbacks(refresh); stopScan() }
    private fun startAgain() { RideService.endedAt = 0; RideService.message = ""; if (RideService.allowed(this, ACCESS_FINE_LOCATION)) startRide() else askPermissions() }
    private fun closeApp() { RideService.me?.end(); finishAndRemoveTask() }

    private fun confirmEnd() {
        val busy = RideService.me?.cams?.any { it.recording } == true
        AlertDialog.Builder(this).setTitle("End the ride?")
            .setMessage((if (busy) "A camera is still recording. Ending the ride saves the GPX but does not stop the camera." else "This saves the GPX and switches GPS off.") +
                if (RideService.settings(this).getBoolean("switchOff", false)) "\n\nThe GoPros are switched off too, except one that is still recording." else "")
            .setPositiveButton("End ride") { _, _ -> RideService.me?.end() }
            .setNegativeButton("Keep riding", null).show()
    }
    private fun shareLast() {
        share(RideService.lastFile ?: return, RideService.lastFileName)
    }
    private fun olderRides() {
        val l = RideService.rides(this)
        if (l.isEmpty()) { Toast.makeText(this, "No saved rides found. Rides from before a reinstall are still in Downloads/SBA Cam", Toast.LENGTH_LONG).show(); return }
        AlertDialog.Builder(this).setTitle("Share an older ride").setItems(l.map { it.second.removeSuffix(".gpx") }.toTypedArray()) { _, i -> share(l[i].first, l[i].second) }
            .setNegativeButton("Cancel", null).show()
    }
    private fun share(u: Uri, name: String) {
        if (name.endsWith(RideService.TRIMMED)) return send(u)
        AlertDialog.Builder(this).setTitle("Share this ride?")
            .setMessage("$name\n\nThe full ride shows exactly where you started and finished. Trimming leaves out everything within 500 m of those two places.")
            .setPositiveButton("Trim and share") { _, _ -> Thread {
                val t = try { Result.success(RideService.trimmed(this, u, name)) } catch (e: Exception) { Result.failure(e) }
                ui.post { if (!isFinishing && !isDestroyed) t.getOrNull()?.let { send(it) } ?: Toast.makeText(this,
                    if (t.isSuccess) "Nothing left to share: the whole ride is within 500 m of its start or finish" else "Couldn't trim this ride", Toast.LENGTH_LONG).show() }
            }.start() }
            .setNeutralButton("Share full ride") { _, _ -> send(u) }.setNegativeButton("Cancel", null).show()
    }
    private fun send(u: Uri) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/gpx+xml")
            .putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share GPX"))
    }
    private fun openSettings() {
        Toast.makeText(this, "Tap Battery, then Unrestricted", Toast.LENGTH_LONG).show()
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    // ---- find a camera
    private var scan: ScanCallback? = null
    private fun scanner() = getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
    private fun addCamera() {
        if (Build.VERSION.SDK_INT >= 31 && !RideService.allowed(this, BLUETOOTH_SCAN)) return askPermissions()
        val sc = scanner() ?: run { RideService.message = "Switch Bluetooth on first"; return }
        val found = ArrayList<Pair<BluetoothDevice, String>>()
        val list = ArrayAdapter<String>(this, android.R.layout.simple_list_item_1)
        val cb = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult) {
                if (found.any { it.first.address == r.device.address }) return
                val ids = r.scanRecord?.serviceUuids?.map { it.uuid } ?: emptyList()
                val raw = r.scanRecord?.deviceName ?: r.device.name ?: ""
                val x3 = Insta.isName(raw) || GoPro.INSTA in ids
                val dji = Dji.isCamera(r.scanRecord?.getManufacturerSpecificData(Dji.COMPANY)) || raw.startsWith("Osmo")
                if (!x3 && !dji && GoPro.SERVICE !in ids && !raw.startsWith("GoPro")) return
                val n = if (x3 && !Insta.isName(raw)) "Insta360 $raw".trim() else if (dji && !Dji.isName(raw)) "DJI $raw".trim() + if (raw.isEmpty()) " Osmo" else "" else raw.ifEmpty { "GoPro" }
                found.add(r.device to n); list.add(n)
            }
            override fun onScanFailed(e: Int) { RideService.message = "Bluetooth search failed ($e)" }
        }
        stopScan(); scan = cb
        sc.startScan(null,
            ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
        AlertDialog.Builder(this).setTitle("Looking for cameras…")
            .setAdapter(list) { _, i -> val (d, n) = found[i]; withService { it.add(d, n) } }
            .setNegativeButton("Cancel", null).setOnDismissListener { stopScan() }.show()
        Toast.makeText(this, "First time with a GoPro: Preferences > Connections > Connect Device > GoPro Quik App. DJI: switch on Wireless Connection, then tap Allow on the camera", Toast.LENGTH_LONG).show()
    }
    private fun stopScan() { scan?.let { try { scanner()?.stopScan(it) } catch (_: Exception) {} }; scan = null }

    // ---- screen
    private fun hms(ms: Long): String { val s = maxOf(0, ms / 1000); return "%02d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) }
    private val refresh = object : Runnable { override fun run() { draw(); ui.postDelayed(this, 500) } }

    private fun TextView.show(t: String) { if (text.toString() != t) text = t }
    private var recLook = ""

    private fun draw() {
        val s = RideService.me
        val cams = s?.cams ?: emptyList<GoPro>()
        val live = cams.filter { it.ready }; val on = cams.count { it.recording }
        val log = s?.logging == true
        val stop = s?.isRecording() == true
        rec.show(if (stop) "STOP" else if (log && live.isEmpty()) "GPS ON" else if (s == null) "START" else "REC")
        rec.isEnabled = stop || !(log && live.isEmpty())
        val look = "${on > 0}${log && live.isEmpty()}"
        if (look != recLook) { recLook = look; rec.background = shape(if (on > 0 || log && live.isEmpty()) Color.parseColor("#2B0B10") else red, if (on > 0) red else ink, 200, 8) }
        timer.show(if (log) hms(SystemClock.elapsedRealtime() - s!!.logSince) else "00:00:00")
        sub.show(if (log) "%.1f km · %d GPS points · %d recording".format(s!!.metres / 1000, s.points, on)
            else if (s == null) "Everything is off. START connects your cameras and GPS"
            else if (cams.isEmpty()) "No cameras added: REC records GPS only" else "${live.size} of ${cams.size} cameras ready")
        val l = s?.fix
        val age = l?.let { (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000_000 }
        gps.show(when { s == null -> "GPS off"; l == null -> "Waiting for GPS (works best outside)"
            age!! > 10 -> "GPS lost ${age}s ago"; else -> "GPS OK, about ${l.accuracy.toInt()} m" })
        gps.setTextColor(if (l != null && age!! <= 10) Color.parseColor("#4CD28A") else gold)
        pre.visibility = if (log || cams.isEmpty()) View.GONE else View.VISIBLE
        good.visibility = if (log) View.VISIBLE else View.GONE
        if (newName.isNotEmpty() && !log) { update.show("Get version $newName"); update.visibility = View.VISIBLE } else update.visibility = View.GONE
        end.visibility = if (log) View.VISIBLE else View.GONE
        share.visibility = if (RideService.lastFile != null && !log) View.VISIBLE else View.GONE
        clocks.visibility = if (live.none { it.gopro }) View.GONE else View.VISIBLE
        msg.show(RideService.message)
        msg.visibility = if (RideService.message.isEmpty()) View.GONE else View.VISIBLE
        setMsg.show(RideService.message); setMsg.visibility = msg.visibility
        close.visibility = if (log) View.GONE else View.VISIBLE
        addFirst.visibility = if (s != null && cams.isEmpty() && !log) View.VISIBLE else View.GONE
        battery.visibility = if (log || getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) View.GONE else View.VISIBLE
        val sig = cams.joinToString("|") { "${it.device.address}${s?.stopOwed(it)}${it.label}${it.needsPairing}${if (it.insta) s?.usedMinutes(it) else 0}${RideService.settings(this).getInt("x3limit", 45)}${it.state}${it.x3Says}${it.x3Reports}${it.beeping}${RideService.settings(this).getBoolean("wake", false)}${RideService.settings(this).getBoolean("beep", false)}${it.clock}${it.ready}${it.recording}${it.erasing}$log${it.status[Status.BATTERY]}${it.status[Status.SPACE_KB]}${it.status[Status.HOT]}${(it.status[Status.VIDEO_LEFT] ?: 0) / 60}" }
        if (sig != shown) { shown = sig; box.removeAllViews(); setBox.removeAllViews()
            cams.forEach { box.put(camCard(it, s!!), 14); setBox.put(camSettings(it, s), 14) } }
    }

    private fun camCard(c: GoPro, s: RideService) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = shape(card, line, 16); setPadding(dp(14), dp(12), dp(14), dp(14))
        put(text(20f, ink, true).apply { text = c.label }, 0)
        put(text(15f, if (c.recording) red else mute).apply { text = if (c.ready && c.recording) (if (c.insta && !c.x3Reports) "Start sent" else "Recording") else if (c.recording) (if (s.stopOwed(c)) "Missed the stop, may still be recording · " else "Was recording · ") + c.state else c.state }, 2)
        if (c.ready && c.insta && !c.x3Reports) put(text(15f, gold).apply { text = "Start and stop only. The X3 doesn't report back, so check its screen. Filmed ${s.usedMinutes(c)} min on this battery" }, 4)
        if (c.ready && c.x3Says.isNotEmpty()) put(text(16f, ink).apply { text = c.x3Says }, 4)
        if (c.ready && !c.insta) {
            val b = c.status[Status.BATTERY]; val g = c.status[Status.SPACE_KB]; val v = c.status[Status.VIDEO_LEFT]
            put(text(16f, ink).apply { text = "Battery ${b?.let { "$it%" } ?: "–"} · SD ${g?.let { "%.0f GB".format(it / 1048576.0) } ?: "–"} · ${v?.let { "${it / 3600}h ${it / 60 % 60}m left" } ?: "–"}" }, 6)
            if (c.clock.isNotEmpty()) put(text(16f, if (c.clock.startsWith("Clock matches")) Color.parseColor("#4CD28A") else gold).apply { text = c.clock }, 4)
            if (c.status[Status.HOT] == 1L) put(text(15f, gold).apply { text = "Camera is running hot" }, 4)
        }
        val row = LinearLayout(this@MainActivity)
        fun b(t: String, f: () -> Unit) = row.addView(button(t) { f() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        if (c.ready) { b(if (c.recording) "Stop" else "Record") { s.one(c) }; if (c.insta) b("New battery") { s.newBattery(c) } }
        else if (c.needsPairing) { b("Pair again") { s.pairAgain(c) } }
        else { b("Reconnect") { s.reconnect(c) }; if (c.insta && RideService.settings(this@MainActivity).getBoolean("wake", false)) b("Wake") { wake(c) } }
        put(row, 10)
    }

    private fun camSettings(c: GoPro, s: RideService) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = shape(card, line, 16); setPadding(dp(14), dp(12), dp(14), dp(14))
        put(text(20f, ink, true).apply { text = c.label }, 0)
        put(text(15f, mute).apply { text = c.state }, 2)
        val more = LinearLayout(this@MainActivity)
        fun m(t: String, f: () -> Unit) = more.addView(button(t) { f() }.apply { textSize = 14f; minHeight = dp(44) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        m("Rename") { rename(c) }
        if (c.insta) {
            val n = RideService.settings(this@MainActivity).getInt("x3limit", 45)
            m(if (n == 0) "Reminder off" else "Reminder $n min") { x3Limit() }
        } else if (c.gopro && !c.ready && !c.needsPairing) m("Pair again") {
            AlertDialog.Builder(this@MainActivity).setTitle("Pair ${c.label} again?")
                .setMessage("Put the camera in pairing mode first: Preferences > Connections > Connect Device > GoPro Quik App.")
                .setPositiveButton("Pair again") { _, _ -> s.pairAgain(c) }.setNegativeButton("Cancel", null).show() }
        if (c.ready && c.gopro && !c.recording && RideService.settings(this@MainActivity).getBoolean("beep", false)) m(if (c.beeping) "Stop beep" else "Beep") { s.beep(c) }
        put(more, 10)
        val last = LinearLayout(this@MainActivity)
        fun l(t: String, f: () -> Unit) = last.addView(button(t) { f() }.apply { textSize = 14f; minHeight = dp(44) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        if (c.ready && c.recording && c.gopro) l("HiLight") { s.hilight(c) }
        if (c.ready) l("Disconnect") { s.disconnect(c) }
        l("Forget") {
            AlertDialog.Builder(this@MainActivity).setTitle("Forget ${c.label}?").setMessage("You'll have to add it again to use it.")
                .setPositiveButton("Forget") { _, _ -> s.forget(c) }.setNegativeButton("Cancel", null).show() }
        put(last, 6)
        if (c.ready && c.gopro && !c.recording && s.logging == false) put(button(if (c.erasing) "Erasing…" else "Erase SD card") { eraseCard(c) }.apply {
            textSize = 14f; minHeight = dp(44); setTextColor(Color.parseColor("#FF9A9C")); isEnabled = !c.erasing }, 6)
    }
}
