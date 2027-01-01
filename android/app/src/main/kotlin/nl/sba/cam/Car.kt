package nl.sba.cam

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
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
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarPendingIntent
import androidx.core.app.NotificationCompat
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

/** SBA Cam in the notifications of Android Auto, so the cameras can be used while Maps stays on the screen. */
data class CarCard(val title: String, val text: String, val toggle: String, val good: Boolean) {
    companion object {
        fun of(logging: Boolean, recording: Boolean, marks: Int, cams: List<Cam>): CarCard {
            val on = cams.count { it.ready && it.recording }; val ready = cams.count { it.ready }
            return CarCard(if (on > 0) "$on of ${cams.size} recording" else if (recording) "Recording" else if (logging && cams.none { it.ready }) "GPS only" else "$ready of ${cams.size} cameras ready",
                if (marks > 0) "Good bits: $marks" else if (logging) "GPS is recording" else "Cameras are off", if (recording) "STOP" else "REC", logging)
        }
        /** Only the car gets the buttons and the importance. The phone stays quiet, it has its own notification. */
        fun notice(c: Context, channel: String, title: String, text: String, urgent: Boolean, card: CarCard?): NotificationCompat.Builder {
            fun act(a: String, n: Int) = PendingIntent.getService(c, n, Intent(c, RideService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)
            val x = CarAppExtender.Builder().setContentTitle(title).setContentText(text)
                .setImportance(if (urgent) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT)
                .setContentIntent(CarPendingIntent.getCarApp(c, 4, Intent().setComponent(ComponentName(c, CarService::class.java)), PendingIntent.FLAG_UPDATE_CURRENT))
            if (card != null) {
                x.addAction(R.drawable.ic_rec, card.toggle, act(RideService.TOGGLE, 1))
                if (card.good) x.addAction(R.drawable.ic_good, "GOOD BIT", act(RideService.MARK, 3))
            }
            return NotificationCompat.Builder(c, channel).setSmallIcon(R.drawable.ic_note).setContentTitle(title).setContentText(text).setOnlyAlertOnce(!urgent)
                .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
                .also { if (urgent) it.setTimeoutAfter(60_000) }.extend(x.build())
        }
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
                recording -> "Tap to stop"
                logging && cams.none { it.ready } -> "GPS only"
                cams.isEmpty() -> "Add on phone"
                else -> "${cams.count { it.ready }}/${cams.size} ready"
            }, recording, if (!logging) "After Record" else if (marks == 0) "Tap to mark" else "$marks marked",
            cams.take(CAMS).map { c ->
                val b = c.battery?.takeIf { it > 0 && c.ready }?.let { " · $it%" } ?: ""
                Tile(c.name, (if (!c.ready) "Not connected" else if (!c.recording) "Ready" else if (c.mute) "Sent" else "REC") + b, c.ready && c.recording) })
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
