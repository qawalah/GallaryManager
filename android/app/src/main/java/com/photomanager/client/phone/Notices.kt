package com.photomanager.client.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.photomanager.client.MainActivity
import com.photomanager.client.R

/** The notifications Android asks for while work goes on. Silent, every one. */
object Notices {
    const val PHONE = 1
    const val SENDING = 2
    const val TROUBLE = 3
    const val FLOW = 4
    const val TRACK = 5
    const val SYNC = 6
    private const val CHANNEL = "work"
    private const val ALARMS = "trouble"

    /** A backup or a flow that ran by itself and did not work: the one thing worth interrupting for. */
    fun trouble(context: Context, title: String, text: String, id: Int = TROUBLE) {
        val m = context.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(ALARMS, "Problems", NotificationManager.IMPORTANCE_DEFAULT))
        m.notify(id, Notification.Builder(context, ALARMS)
            .setSmallIcon(R.drawable.ic_notice).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
            .setContentIntent(open(context)).build())
    }

    /** As long as the phone writes down where it is, something says so. A channel of its own, so it can be hidden by itself. */
    fun tracking(context: Context): Notification {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("track", "Writing down where this phone is", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(context, "track")
            .setSmallIcon(R.drawable.ic_notice).setContentTitle("Writing down where this phone is")
            .setContentText("For photos from a camera. Turn it off under Timeline, Locations.")
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open(context)).build()
    }

    private fun open(context: Context) = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE)

    fun quiet(context: Context, title: String, text: String, done: Int = 0, total: Int = 0,
              action: Notification.Action? = null): Notification {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Receiving and sending photos", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentTitle(title).setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(open(context))
            .apply {
                if (total > 0) setProgress(total, done, false)
                if (action != null) addAction(action)
            }.build()
    }
}
