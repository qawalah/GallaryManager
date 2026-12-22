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
    private const val CHANNEL = "work"

    fun quiet(context: Context, title: String, text: String, done: Int = 0, total: Int = 0,
              action: Notification.Action? = null): Notification {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Receiving and sending photos", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentTitle(title).setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
            .apply {
                if (total > 0) setProgress(total, done, false)
                if (action != null) addAction(action)
            }.build()
    }
}
