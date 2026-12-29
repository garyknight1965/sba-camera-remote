package nl.sba.cam

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.*
import androidx.car.app.validation.HostValidator
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/** SBA Cam on Android Auto. Only Android Auto itself may connect to it. */
class CarService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        HostValidator.Builder(applicationContext).addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build()
    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = CarScreen(carContext)
    }
}

/** What the bike's screen shows. The tile titles stay the same while riding: Android Auto only allows small changes without a tap. */
data class CarView(val record: String, val recording: Boolean, val good: String, val cams: List<Tile>) {
    data class Tile(val name: String, val text: String, val recording: Boolean)
    companion object {
        /** Android Auto guarantees room for six tiles, and Record and Good bit take two. */
        const val CAMS = 4
        fun of(running: Boolean, logging: Boolean, recording: Boolean, marks: Int, cams: List<Cam>) = CarView(
            when {
                !running -> "Tap to connect"
                recording -> "ON · tap to stop"
                logging && cams.none { it.ready } -> "GPS only"
                cams.isEmpty() -> "Add cameras on the phone"
                else -> "OFF · ${cams.count { it.ready }} of ${cams.size} ready"
            }, recording, if (!logging) "After Record" else if (marks == 0) "Tap to mark" else "$marks marked",
            cams.take(CAMS).map { c ->
                val b = c.battery?.takeIf { it > 0 && c.ready }?.let { " · $it%" } ?: ""
                Tile(c.name, (if (!c.ready) "Not connected" else if (!c.recording) "Ready" else if (c.insta) "Start sent" else "Recording") + b, c.ready && c.recording) })
    }
}

class CarScreen(c: CarContext) : Screen(c), DefaultLifecycleObserver {
    private val ui = Handler(Looper.getMainLooper())
    private var shown: CarView? = null
    private val look = object : Runnable { override fun run() { if (view() != shown) invalidate(); ui.postDelayed(this, 1000) } }

    init { lifecycle.addObserver(this) }
    override fun onStart(owner: LifecycleOwner) {
        RideService.inCar = true
        if (RideService.me == null && !RideService.ended) connect(false)
        ui.post(look)
    }
    override fun onStop(owner: LifecycleOwner) {
        ui.removeCallbacks(look); RideService.inCar = false
        if (!RideService.phoneOpen) RideService.awaySince = SystemClock.elapsedRealtime()
    }

    private fun view(): CarView { val s = RideService.me
        return CarView.of(s != null, s?.logging == true, s?.isRecording() == true, s?.marks ?: 0, s?.seen() ?: emptyList()) }

    private fun connect(asked: Boolean) {
        val ok = RideService.allowed(carContext, ACCESS_FINE_LOCATION) && try {
            carContext.startService(Intent(carContext, RideService::class.java)) != null
        } catch (_: Exception) { false }
        if (asked) RideService.endedAt = 0
        if (asked && !ok) toast("Open SBA Cam on the phone first")
    }
    private fun toast(t: String) = CarToast.makeText(carContext, t, CarToast.LENGTH_LONG).show()
    private fun record() { val s = RideService.me; if (s == null) connect(true) else s.toggle() }
    private fun good() { val s = RideService.me; if (s?.logging == true) s.mark() else toast("Tap Record first") }

    override fun onGetTemplate(): Template { val v = view(); shown = v; return build(v) }

    fun build(v: CarView): Template {
        val list = ItemList.Builder()
            .addItem(tile("Record", v.record, R.drawable.ic_rec, v.recording).setOnClickListener { record() }.build())
            .addItem(tile("Good bit", v.good, R.drawable.ic_good, false).setOnClickListener { good() }.build())
        v.cams.forEach { list.addItem(tile(it.name, it.text, R.drawable.ic_cam, it.recording).build()) }
        @Suppress("DEPRECATION")   // the newer header needs a newer Android Auto
        return GridTemplate.Builder().setTitle("SBA Cam").setHeaderAction(Action.APP_ICON).setSingleList(list.build()).build()
    }
    private fun tile(title: String, text: String, icon: Int, red: Boolean) = GridItem.Builder().setTitle(title.ifBlank { "Camera" }).setText(text)
        .setImage(CarIcon.Builder(IconCompat.createWithResource(carContext, icon)).setTint(if (red) CarColor.RED else CarColor.DEFAULT).build(), GridItem.IMAGE_TYPE_ICON)
}
