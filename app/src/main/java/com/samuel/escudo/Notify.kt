package com.samuel.escudo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** Avisos de Escudo (por ejemplo, si alguien quita la protección). */
object Notify {
    private const val CHANNEL_ALERT = "alertas"
    private const val NOTIF_ALERT = 2002

    fun ensureChannels(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ALERT, "Alertas de Escudo", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    fun alert(ctx: Context, title: String, text: String) {
        ensureChannels(ctx)
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            ctx.getSystemService(NotificationManager::class.java).notify(NOTIF_ALERT, n)
        } catch (e: SecurityException) {
        }
    }
}
