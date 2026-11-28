package com.vikshadevs.crmphone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.telephony.TelephonyManager
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Keeps running in the background:
 *  - listens to the phone state (ringing / dialling / ended) and reports it to the CRM, like the MacroDroid macros did
 *  - asks the CRM every few seconds if a call has to be placed (PC call button)
 *  - shows the caller popup when a customer calls
 */
class CallService : Service() {

    companion object {
        const val CH_SVC = "crm_svc"
        const val CH_IN = "crm_in"
        const val NID = 11
        const val NID_IN = 12

        @Volatile
        var running = false

        fun start(c: Context) {
            val i = Intent(c, CallService::class.java)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, CallService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var worker: Thread? = null
    private var nextBoot = 0L
    private var nextRec = 0L
    private var rxOn = false
    private var status = "Starting"

    // phone state
    private var ringing = false
    private var inCall = false
    private var incomingCall = false
    private var number = ""
    private var shownFor = ""
    private var outStart = 0L

    private val phoneRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val st = i.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
            @Suppress("DEPRECATION")
            val num = i.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER) ?: ""
            onPhone(st, num)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_SVC, "CRM connection", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_IN, "Incoming customer", NotificationManager.IMPORTANCE_HIGH))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Prefs.token(this).isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val n = notif(status)
        if (Build.VERSION.SDK_INT >= 34) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NID, n)

        if (!rxOn) {
            val f = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(phoneRx, f, Context.RECEIVER_EXPORTED) else registerReceiver(phoneRx, f)
            rxOn = true
        }
        if (!running) {
            running = true
            worker = Thread { loop() }.also { it.start() }
        }
        AppLog.add("service started")
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        worker?.interrupt()
        if (rxOn) {
            try { unregisterReceiver(phoneRx) } catch (e: Exception) { }
            rxOn = false
        }
        Overlay.hide(this)
        io.shutdownNow()
        AppLog.add("service stopped")
        super.onDestroy()
    }

    // ---------- notification ----------
    private fun notif(text: String): Notification {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CH_SVC)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle("CRM Phone")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    private fun setStatus(s: String) {
        if (s == status) return
        status = s
        try { getSystemService(NotificationManager::class.java).notify(NID, notif(s)) } catch (e: Exception) { }
    }

    // ---------- polling for PC calls ----------
    private fun loop() {
        val wl = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "crm:poll")
        while (running) {
            try {
                wl.acquire(15000)
                val r = Api.app(this, "poll")
                if (r.ok) {
                    val dial = JSONObject(r.body).optString("dial", "")
                    setStatus("Connected \u00b7 " + Calls.hhmm())
                    if (System.currentTimeMillis() >= nextBoot) {          // disposition buttons: fetched ahead, so the screen after a call never waits
                        val b = Api.boot(this)
                        val arr = b.optJSONArray("statuses")
                        if (arr != null) Live.saveStatuses(this, arr)
                        nextBoot = System.currentTimeMillis() + (if (arr != null) 6 * 3600 * 1000L else 30 * 1000L)
                    }
                    if (System.currentTimeMillis() >= nextRec) { nextRec = System.currentTimeMillis() + 30000L; Rec.kick(this) }   // call recordings still waiting to upload
                    if (dial.isNotEmpty() && dial != "null") {
                        AppLog.add("PC call: $dial")
                        Calls.place(this, dial)
                    }
                } else if (r.code == 403) {
                    AppLog.add("logged out by the CRM")
                    Prefs.logout(this)
                    running = false
                    stopSelf()
                    break
                } else {
                    setStatus("Offline (" + r.code + ")")
                }
            } catch (e: Exception) {
                setStatus("Error: " + (e.message ?: e.javaClass.simpleName))
            } finally {
                if (wl.isHeld) wl.release()
            }
            try { Thread.sleep(2500) } catch (e: InterruptedException) { break }
        }
    }

    // ---------- phone state ----------
    private fun onPhone(st: String, num: String) {
        if (CrmInCallService.inst != null) return                  // default Phone app: CrmInCallService reports exact states
        when (st) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                ringing = true
                incomingCall = true
                if (num.isNotEmpty()) number = num
                if (number.isNotEmpty() && shownFor != number) {
                    shownFor = number
                    onIncoming(number)
                }
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                if (!ringing && !inCall) {              // we are dialling out
                    incomingCall = false
                    outStart = System.currentTimeMillis()
                    io.execute { Api.event(this, "started") }
                }
                ringing = false
                inCall = true
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                val wasOutgoing = inCall && !incomingCall
                val since = outStart
                if (wasOutgoing) io.execute { finishOutgoing(since) }
                ringing = false
                inCall = false
                incomingCall = false
                number = ""
                shownFor = ""
                Overlay.hide(this)
                try { getSystemService(NotificationManager::class.java).cancel(NID_IN) } catch (e: Exception) { }
            }
        }
    }

    /** Sends "ended" with the real talk time read from the call log (0 = customer did not pick up). */
    private fun finishOutgoing(since: Long) {
        var dur = -1
        for (i in 0 until 4) {
            try { Thread.sleep(if (i == 0) 1500L else 1200L) } catch (e: InterruptedException) { return }
            dur = Calls.lastOutgoingDuration(this, since)
            if (dur >= 0 || dur == -2) break
        }
        Api.event(this, "ended", d = if (dur > 0) dur else null)
    }

    private fun onIncoming(num: String) {
        AppLog.add("incoming call $num")
        io.execute { Api.event(this, "incoming", n = num) }
        if (Prefs.overlay(this)) Overlay.show(this, Card("", num, "Checking CRM...", "info", emptyList()))
        io.execute {
            val r = Api.app(this, "card", "&n=" + URLEncoder.encode(num, "UTF-8"))
            var card = Card("", num, "CRM not reachable", "info", emptyList())
            if (r.ok) {
                try {
                    val j = JSONObject(r.body)
                    val arr = j.optJSONArray("lines")
                    val lines = ArrayList<String>()
                    if (arr != null) for (k in 0 until arr.length()) lines.add(arr.optString(k))
                    card = Card(j.optString("name", ""), num, j.optString("badge", ""), j.optString("tone", "info"), lines)
                } catch (e: Exception) { }
            }
            main.post { if (shownFor.isNotEmpty()) showCard(card) }
        }
    }

    private fun showCard(card: Card) {
        if (Prefs.overlay(this) && Overlay.canDraw(this)) {
            Overlay.show(this, card)
            return
        }
        // no popup permission: a normal heads-up notification instead
        val title = if (card.name.isNotBlank()) card.name else card.phone
        val n = Notification.Builder(this, CH_IN)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(title)
            .setContentText(card.badge)
            .setStyle(Notification.BigTextStyle().bigText(card.phone + "\n" + card.lines.joinToString("\n")))
            .setAutoCancel(true)
            .build()
        try { getSystemService(NotificationManager::class.java).notify(NID_IN, n) } catch (e: Exception) { }
    }
}
