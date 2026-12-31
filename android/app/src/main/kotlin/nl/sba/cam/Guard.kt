package nl.sba.cam

import android.app.*
import android.content.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File

/** Goes off when the ride service is gone in the middle of a ride. While it runs, it keeps putting this alarm off. */
class Guard : BroadcastReceiver() {
    companion object {
        private const val CHANNEL = "stopped"
        private const val WAIT = 3 * 60_000L
        private fun intent(c: Context) = PendingIntent.getBroadcast(c, 9, Intent(c, Guard::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun arm(c: Context) = c.getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + WAIT, intent(c))
        fun cancel(c: Context) = c.getSystemService(AlarmManager::class.java).cancel(intent(c))
        fun clear(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(2)
    }

    override fun onReceive(c: Context, i: Intent) {
        if (RideService.me != null || !File(c.filesDir, "ride.csv").exists()) return
        val n = c.getSystemService(NotificationManager::class.java)
        n.createNotificationChannel(NotificationChannel(CHANNEL, "Ride recording stopped", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) })
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        n.notify(2, Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_note).setContentTitle("SBA Cam was shut down")
            .setContentText("GPS is no longer recording. Tap to open the app").setContentIntent(open).setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC).build())
        if (!RideService.settings(c).getBoolean("speak", true)) return
        val wait = goAsync()   // a few seconds to say it
        val s = Speaker(c)
        s.say("SBA Cam was shut down. GPS is no longer recording. Open the app when you can stop")
        Handler(Looper.getMainLooper()).postDelayed({ s.close(); wait.finish() }, 9000)
    }
}
