package com.vikshadevs.crmphone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.DisconnectCause
import android.telecom.InCallService
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Android tells this service the real state of every call: connecting, ringing at the customer, ACTIVE (the customer picked up),
 * and why a call ended (busy, rejected, not answered ...). That is what the CRM needed all along.
 */
class CrmInCallService : InCallService() {

    companion object {
        @Volatile var inst: CrmInCallService? = null
        const val CH_RING = "crm_ring"
        const val NID_RING = 21

        fun calls(): List<Call> = inst?.calls?.toList() ?: emptyList()

        fun primary(): Call? {
            val l = calls()
            return l.firstOrNull { it.state == Call.STATE_RINGING } ?: l.firstOrNull { it.state != Call.STATE_DISCONNECTED } ?: l.firstOrNull()
        }

        fun causeText(cause: DisconnectCause?, wasActive: Boolean): String {
            if (cause == null) return "Call ended"
            return when (cause.code) {
                DisconnectCause.LOCAL -> if (wasActive) "You ended the call" else "You cut the call"
                DisconnectCause.REMOTE -> if (wasActive) "Customer ended the call" else "Customer cut the call"
                DisconnectCause.REJECTED -> "Customer rejected the call"
                DisconnectCause.BUSY -> "Line busy"
                DisconnectCause.MISSED -> "Not answered"
                DisconnectCause.CANCELED -> "Call cancelled"
                DisconnectCause.ERROR -> "Network error or number not reachable"
                DisconnectCause.RESTRICTED -> "Call not allowed"
                else -> "Call ended"
            }
        }
    }

    val calls = CopyOnWriteArrayList<Call>()
    private val incomingCalls = HashSet<Call>()
    private val answeredSent = HashSet<Call>()
    private val wasActive = HashSet<Call>()

    private val cb = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) { onState(call, state) }
    }

    override fun onCreate() {
        super.onCreate()
        inst = this
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_RING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH))
    }

    override fun onDestroy() {
        inst = null
        super.onDestroy()
    }

    private fun isIncoming(call: Call): Boolean {
        return if (Build.VERSION.SDK_INT >= 29) call.details.callDirection == Call.Details.DIRECTION_INCOMING else call.state == Call.STATE_RINGING
    }

    private fun numberOf(call: Call): String = call.details?.handle?.schemeSpecificPart ?: ""

    override fun onCallAdded(call: Call) {
        calls.add(call)
        call.registerCallback(cb)
        val num = numberOf(call)
        if (isIncoming(call)) {
            incomingCalls.add(call)
            Live.incoming = true
            Live.phase = "incoming"
            Live.status = "Incoming call"
            Live.endNote = ""
            Live.card = null
            Live.name = ""
            Live.phone = num
            Live.crmCallId = 0
            AppLog.add("incoming call $num")
            Bg.events.execute { Api.event(this, "incoming", n = num) }
            Bg.pool.execute {
                val r = Api.app(this, "card", "&n=" + URLEncoder.encode(num, "UTF-8"))
                if (r.ok) try { Live.card = JSONObject(r.body); Live.name = Live.card?.str("name") ?: ""; Live.changed() } catch (e: Exception) { }
            }
            ringNotification(num)
        } else {
            Live.incoming = false
            Live.phase = "connecting"
            Live.status = "Calling..."
            Live.endNote = ""
            if (Live.crmCallId == 0) { Live.name = ""; Live.phone = num }
            Live.connectedAt = 0
            AppLog.add("dialling $num")
            Bg.events.execute { Api.event(this, "started") }
            Bg.pool.execute {                                     // disposition buttons are ready before the call ends
                if (Live.statusList(this) == null) Api.boot(this).optJSONArray("statuses")?.let { Live.saveStatuses(this, it) }
            }
        }
        onState(call, call.state)
        openCallScreen()
        ongoing()
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(cb)
        calls.remove(call)
        incomingCalls.remove(call)
        answeredSent.remove(call)
        wasActive.remove(call)
        cancelRing()
        if (calls.isEmpty()) {
            Rec.stop(this, 0, 0)
            RecService.stop(this)
            try { getSystemService(NotificationManager::class.java).cancel(CallNotif.NID) } catch (e: Exception) { }
            Live.muted = false
            Live.speaker = false
            Prox.update(this)
        }
        Live.changed()
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        Live.muted = audioState.isMuted
        Live.speaker = audioState.route == CallAudioState.ROUTE_SPEAKER
        Live.route = audioState.route
        Prox.update(this)
        Live.changed()
    }

    private fun onState(call: Call, state: Int) {
        val incoming = incomingCalls.contains(call)
        when (state) {
            Call.STATE_NEW, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT -> {
                if (!incoming) { Live.phase = "connecting"; Live.status = "Calling..." }
            }
            Call.STATE_DIALING -> {
                Live.phase = "ringing"; Live.status = "Ringing..."
                if (!incoming) recStart(numberOf(call), true)             // the recording starts with the ringing
            }
            Call.STATE_RINGING -> {
                Live.phase = "incoming"; Live.status = "Incoming call"
            }
            Call.STATE_ACTIVE -> {
                wasActive.add(call)
                val ct = call.details.connectTimeMillis
                Live.connectedAt = if (ct > 0) ct else System.currentTimeMillis()
                Live.phase = "active"; Live.status = "Connected"
                cancelRing()
                recStart(numberOf(call), !incoming)                       // incoming calls are recorded from the moment they are answered
                if (!incoming && answeredSent.add(call)) {
                    AppLog.add("customer picked up")
                    Bg.events.execute { Api.event(this, "answered") }
                }
            }
            Call.STATE_HOLDING -> { Live.phase = "hold"; Live.status = "On hold" }
            Call.STATE_DISCONNECTING -> { Live.status = "Ending..." }
            Call.STATE_DISCONNECTED -> finish(call, incoming)
        }
        ongoing()
        Prox.update(this)
        Live.changed()
    }

    // ---------- recording + the "call is on" notification ----------
    private fun recStart(num: String, outgoing: Boolean) {
        if (Rec.active) return
        val n = if (num.isNotEmpty()) num else Live.phone
        RecService.start(this)
        Rec.begin(this, n, outgoing)
        if (Rec.active) recRoute() else RecService.stop(this)
    }

    /** When the phone line cannot be recorded and the microphone is used, the call goes on speaker so the customer is on the recording too. */
    fun recRoute() {
        if (!Rec.active || !Rec.usingMic || !Prefs.recSpeaker(this) || Rec.speakerDone) return
        Rec.speakerDone = true                                            // only once per call: if the agent switches the speaker off, it stays off
        val r = Live.route
        if (r == CallAudioState.ROUTE_BLUETOOTH || r == CallAudioState.ROUTE_WIRED_HEADSET || r == CallAudioState.ROUTE_SPEAKER) return
        try { setAudioRoute(CallAudioState.ROUTE_SPEAKER) } catch (e: Exception) { }
    }

    private fun ongoing() {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            val live = calls.any { it.state != Call.STATE_DISCONNECTED && it.state != Call.STATE_RINGING }
            if (live) {
                CallNotif.channel(this)
                nm.notify(CallNotif.NID, CallNotif.build(this))
            } else nm.cancel(CallNotif.NID)
        } catch (e: Exception) { }
    }

    private fun finish(call: Call, incoming: Boolean) {
        val ct = call.details.connectTimeMillis
        val talk = if (ct > 0) ((System.currentTimeMillis() - ct) / 1000).toInt() else 0
        val note = causeText(call.details.disconnectCause, ct > 0 || wasActive.contains(call))
        Rec.stop(this, Live.crmCallId, talk)                              // saves the recording and sends it to the CRM
        RecService.stop(this)
        Live.phase = "ended"
        Live.status = if (talk > 0) "$note \u00b7 ${Ui.secs(talk)}" else note
        Live.endNote = note
        cancelRing()
        AppLog.add("call ended: $note" + (if (talk > 0) " ($talk s)" else ""))
        if (incoming) return
        val callId = Live.crmCallId
        Bg.events.execute { Api.event(this, "ended", d = if (talk > 0) talk else null) }
        if (callId != 0) {
            Live.setPending(callId, Live.leadId, Live.name, Live.phone, talk, note)
            Live.crmCallId = 0
            Bg.main.postDelayed({
                try {
                    startActivity(Intent(this, DispositionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) { AppLog.add("could not open disposition: ${e.message}") }
            }, 900)
        }
    }

    private fun openCallScreen() {
        try {
            startActivity(Intent(this, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (e: Exception) { AppLog.add("call screen: ${e.message}") }
    }

    private fun ringNotification(num: String) {
        val pi = PendingIntent.getActivity(this, 1, Intent(this, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CH_RING)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("Incoming call")
            .setContentText(num)
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .build()
        try { getSystemService(NotificationManager::class.java).notify(NID_RING, n) } catch (e: Exception) { }
    }

    private fun cancelRing() {
        try { getSystemService(NotificationManager::class.java).cancel(NID_RING) } catch (e: Exception) { }
    }
}
