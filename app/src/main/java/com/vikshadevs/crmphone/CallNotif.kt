package com.vikshadevs.crmphone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder

/**
 * The "call is on" notification. It stays in the notification shade (and on the lock screen) while a call is going on,
 * even when the app screen is closed: who, how long, whether it is being recorded, a Hang up button, tap = back to the call screen.
 */
object CallNotif {
    const val CH = "crm_oncall"
    const val NID = 22
    const val ACT_HANGUP = "com.vikshadevs.crmphone.HANGUP"

    fun channel(c: Context) {
        try {
            c.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CH, "Call in progress", NotificationManager.IMPORTANCE_LOW))
        } catch (e: Exception) { }
    }

    fun build(c: Context): Notification {
        val open = PendingIntent.getActivity(c, 2, Intent(c, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val hang = PendingIntent.getBroadcast(c, 3, Intent(c, CallActionReceiver::class.java).setAction(ACT_HANGUP), PendingIntent.FLAG_IMMUTABLE)
        val who = when {
            Live.name.isNotEmpty() -> Live.name
            Live.phone.isNotEmpty() -> Live.phone
            else -> "Call"
        }
        val st = if (Live.status.isNotEmpty()) Live.status else "On call"
        val b = Notification.Builder(c, CH)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle(who)
            .setContentText(if (Rec.active) "$st  \u00b7  \u25CF Recording" else st)
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(Icon.createWithResource(c, android.R.drawable.ic_menu_close_clear_cancel), "Hang up", hang).build())
        if (Live.phase == "active" && Live.connectedAt > 0) b.setUsesChronometer(true).setWhen(Live.connectedAt).setShowWhen(true)
        else b.setShowWhen(false)
        return b.build()
    }
}

class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == CallNotif.ACT_HANGUP) {
            try { CrmInCallService.primary()?.disconnect() } catch (e: Exception) { }
        }
    }
}

/**
 * Keeps the app alive and allowed to use the microphone while a call is recorded (Android requires a visible notification for that).
 * It shows the same "call is on" notification.
 */
class RecService : Service() {
    companion object {
        fun start(c: Context) {
            try {
                val i = Intent(c, RecService::class.java)
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
            } catch (e: Exception) { AppLog.add("rec service: ${e.message}") }
        }

        fun stop(c: Context) {
            try { c.stopService(Intent(c, RecService::class.java)) } catch (e: Exception) { }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        CallNotif.channel(this)
        val n = CallNotif.build(this)
        var ok = false
        try {
            if (Build.VERSION.SDK_INT >= 30) startForeground(CallNotif.NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(CallNotif.NID, n)
            ok = true
        } catch (e: Exception) {
            AppLog.add("microphone service refused: ${e.message}")
        }
        if (!ok && Build.VERSION.SDK_INT >= 34) {
            try { startForeground(CallNotif.NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE); ok = true } catch (e: Exception) { AppLog.add("service refused: ${e.message}") }
        }
        if (!ok) stopSelf()
        return START_NOT_STICKY
    }
}
