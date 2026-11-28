package com.vikshadevs.crmphone

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

/** Shared state between the in-call service, the call screen and the disposition screen. */
object Live {
    // the CRM call that the agent started from this phone
    @Volatile var crmCallId = 0
    @Volatile var leadId = 0
    @Volatile var name = ""
    @Volatile var phone = ""

    // what the phone call is doing right now
    @Volatile var phase = "idle"            // idle, connecting, ringing, active, hold, ended, incoming
    @Volatile var status = ""
    @Volatile var connectedAt = 0L
    @Volatile var incoming = false
    @Volatile var muted = false
    @Volatile var speaker = false
    @Volatile var route = 0                 // CallAudioState route: speaker / bluetooth / wired / earpiece
    @Volatile var endNote = ""

    // incoming caller card from the CRM
    @Volatile var card: JSONObject? = null

    // call that is waiting for its disposition
    @Volatile var pendingCallId = 0
    @Volatile var pendingLeadId = 0
    @Volatile var pendingName = ""
    @Volatile var pendingPhone = ""
    @Volatile var pendingTalk = -1          // seconds, -1 = unknown
    @Volatile var pendingCause = ""

    @Volatile var statuses: JSONArray? = null

    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    fun changed() { Bg.ui { for (l in listeners) l() } }

    fun begin(callId: Int, lead: Int, n: String, p: String) {
        crmCallId = callId; leadId = lead; name = n; phone = p
        phase = "connecting"; status = "Calling..."; incoming = false; connectedAt = 0; endNote = ""; card = null
        changed()
    }

    fun setPending(callId: Int, lead: Int, n: String, p: String, talk: Int, cause: String) {
        pendingCallId = callId; pendingLeadId = lead; pendingName = n; pendingPhone = p; pendingTalk = talk; pendingCause = cause
    }

    fun clearPending() { pendingCallId = 0; pendingTalk = -1; pendingCause = "" }

    fun statusList(c: Context): JSONArray? {
        if (statuses != null) return statuses
        val cached = c.getSharedPreferences("crm", Context.MODE_PRIVATE).getString("statuses", "") ?: ""
        if (cached.isNotEmpty()) try { statuses = JSONArray(cached) } catch (e: Exception) { }
        return statuses
    }

    fun saveStatuses(c: Context, a: JSONArray) {
        statuses = a
        c.getSharedPreferences("crm", Context.MODE_PRIVATE).edit().putString("statuses", a.toString()).apply()
    }
}
