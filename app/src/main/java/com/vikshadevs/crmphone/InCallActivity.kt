package com.vikshadevs.crmphone

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The call screen: shows ringing, connected (with timer), who is calling, and the controls. */
class InCallActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var nameV: TextView
    private lateinit var phoneV: TextView
    private lateinit var timer: TextView
    private lateinit var badge: TextView
    private lateinit var info: LinearLayout
    private lateinit var ctl: LinearLayout
    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            updateTimer()
            h.postDelayed(this, 500)
        }
    }
    private val listener: () -> Unit = { render() }
    private var closing = false
    private var prox: PowerManager.WakeLock? = null

    /** Screen goes off near the ear (like every phone app). Off again on speaker / bluetooth / headset and when the call is over. */
    private fun wantProximity(): Boolean {
        val ph = Live.phase
        if (!(ph == "connecting" || ph == "ringing" || ph == "active")) return false
        val r = Live.route
        if (Live.speaker || r == CallAudioState.ROUTE_SPEAKER || r == CallAudioState.ROUTE_BLUETOOTH || r == CallAudioState.ROUTE_WIRED_HEADSET) return false
        return true
    }

    private fun proximity(on: Boolean) {
        try {
            if (on) {
                if (prox == null) {
                    val pm = getSystemService(PowerManager::class.java)
                    if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
                    val l = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "crm:prox")
                    l.setReferenceCounted(false)
                    prox = l
                }
                if (prox?.isHeld != true) prox?.acquire()
            } else if (prox?.isHeld == true) {
                prox?.release()
            }
        } catch (e: Exception) { }
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(24), dp(56), dp(24), dp(32))
        val bg = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor("#0F2A20"), Color.parseColor("#14382A"), Color.parseColor("#0B1F17")))
        root.background = bg

        status = Ui.text(this, "", 14f, Color.parseColor("#9FD3B5"), true)
        status.gravity = Gravity.CENTER
        status.letterSpacing = 0.08f
        root.addView(status, LinearLayout.LayoutParams(-1, -2))

        nameV = Ui.text(this, "", 30f, Color.WHITE, true)
        nameV.gravity = Gravity.CENTER
        nameV.setPadding(0, dp(18), 0, 0)
        root.addView(nameV, LinearLayout.LayoutParams(-1, -2))

        phoneV = Ui.text(this, "", 17f, Color.parseColor("#C9DDD0"))
        phoneV.gravity = Gravity.CENTER
        phoneV.setPadding(0, dp(4), 0, 0)
        root.addView(phoneV, LinearLayout.LayoutParams(-1, -2))

        timer = Ui.text(this, "", 40f, Color.WHITE, true)
        timer.gravity = Gravity.CENTER
        timer.setPadding(0, dp(12), 0, 0)
        root.addView(timer, LinearLayout.LayoutParams(-1, -2))

        badge = Ui.text(this, "", 12f, Color.WHITE, true)
        badge.setPadding(dp(12), dp(4), dp(12), dp(4))
        badge.gravity = Gravity.CENTER
        val blp = LinearLayout.LayoutParams(-2, -2)
        blp.gravity = Gravity.CENTER_HORIZONTAL
        blp.topMargin = dp(10)
        root.addView(badge, blp)

        val sv = ScrollView(this)
        info = LinearLayout(this)
        info.orientation = LinearLayout.VERTICAL
        info.setPadding(0, dp(10), 0, 0)
        sv.addView(info)
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))

        ctl = LinearLayout(this)
        ctl.orientation = LinearLayout.VERTICAL
        root.addView(ctl, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        Live.listen(listener)
        render()
        h.post(tick)
    }

    override fun onPause() {
        Live.unlisten(listener)
        h.removeCallbacks(tick)
        proximity(false)
        super.onPause()
    }

    private fun roundBtn(label: String, sub: String, fill: Int, size: Int, onClick: () -> Unit): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        val b = Ui.text(this, label, 22f, Color.WHITE, true)
        b.gravity = Gravity.CENTER
        b.background = Ui.shape(this, fill, size / 2)
        b.isClickable = true
        Ui.press(b)
        b.setOnClickListener { onClick() }
        box.addView(b, LinearLayout.LayoutParams(dp(size), dp(size)))
        val t = Ui.text(this, sub, 12f, Color.parseColor("#C9DDD0"))
        t.gravity = Gravity.CENTER
        t.setPadding(0, dp(6), 0, 0)
        box.addView(t)
        return box
    }

    private fun updateTimer() {
        if (Live.phase == "active" || Live.phase == "hold") {
            val ms = System.currentTimeMillis() - (if (Live.connectedAt > 0) Live.connectedAt else System.currentTimeMillis())
            timer.text = Ui.clock(maxOf(0L, ms))
        }
    }

    private fun render() {
        val call = CrmInCallService.primary()
        val ph = Live.phase
        proximity(wantProximity())
        val incomingRinging = call != null && call.state == Call.STATE_RINGING
        status.text = Live.status.uppercase() + (if (Rec.active) "   \u25CF REC" else "")
        val c = Live.card
        val nm = if (Live.name.isNotEmpty()) Live.name else (c?.str("name") ?: "")
        nameV.text = if (nm.isNotEmpty()) nm else (if (Live.phone.isNotEmpty()) Live.phone else "Unknown")
        phoneV.text = if (nm.isNotEmpty()) Live.phone else ""
        phoneV.visibility = if (nm.isNotEmpty()) View.VISIBLE else View.GONE
        timer.visibility = if (ph == "active" || ph == "hold") View.VISIBLE else View.GONE
        updateTimer()

        val bt = c?.str("badge") ?: ""
        if (incomingRinging || (Live.incoming && bt.isNotEmpty())) {
            badge.visibility = if (bt.isNotEmpty()) View.VISIBLE else View.GONE
            badge.text = bt
            val col = when (c?.str("tone")) { "lead" -> Ui.BLUE; "ok" -> Ui.GREEN; "warn" -> Ui.RED; "new" -> Ui.GOLD; else -> Color.parseColor("#6B7280") }
            badge.background = Ui.shape(this, col, 20)
        } else badge.visibility = View.GONE

        info.removeAllViews()
        val arr = c?.optJSONArray("lines")
        if (Live.incoming && arr != null) for (i in 0 until arr.length()) {
            val t = Ui.text(this, arr.optString(i), 14f, Color.parseColor("#E5E7EB"))
            t.gravity = Gravity.CENTER
            t.setPadding(0, dp(6), 0, 0)
            info.addView(t)
        }
        if (!Live.incoming && Live.crmCallId != 0) {
            val t = Ui.text(this, "CRM call is on. Disposition opens when the call ends.", 13f, Color.parseColor("#9FD3B5"))
            t.gravity = Gravity.CENTER
            info.addView(t)
        }

        ctl.removeAllViews()
        if (ph == "ended") {
            if (!closing) {
                closing = true
                h.postDelayed({ finish() }, 1100)
            }
            return
        }
        closing = false
        if (call == null) {
            if (ph == "idle" || CrmInCallService.inst == null) finish()
            return
        }
        if (incomingRinging) {
            val row = LinearLayout(this)
            row.gravity = Gravity.CENTER
            row.addView(roundBtn("\u2715", "Decline", Ui.RED, 76) { call.reject(false, null) })
            val sp = View(this)
            row.addView(sp, LinearLayout.LayoutParams(dp(70), 1))
            row.addView(roundBtn("\u260E", "Answer", Ui.GREEN, 76) { call.answer(0) })
            ctl.addView(row)
        } else {
            val row = LinearLayout(this)
            row.gravity = Gravity.CENTER
            row.weightSum = 3f
            val mute = roundBtn(if (Live.muted) "\uD83D\uDD07" else "\uD83C\uDFA4", if (Live.muted) "Unmute" else "Mute", if (Live.muted) Ui.GOLD else Color.parseColor("#2B4A3C"), 60) {
                CrmInCallService.inst?.setMuted(!Live.muted)
            }
            val spk = roundBtn("\uD83D\uDD0A", if (Live.speaker) "Speaker on" else "Speaker", if (Live.speaker) Ui.GOLD else Color.parseColor("#2B4A3C"), 60) {
                CrmInCallService.inst?.setAudioRoute(if (Live.speaker) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER)
            }
            val hold = roundBtn("\u23F8", if (call.state == Call.STATE_HOLDING) "Resume" else "Hold", if (call.state == Call.STATE_HOLDING) Ui.GOLD else Color.parseColor("#2B4A3C"), 60) {
                if (call.state == Call.STATE_HOLDING) call.unhold() else call.hold()
            }
            for (v in listOf(mute, spk, hold)) row.addView(v, LinearLayout.LayoutParams(0, -2, 1f))
            ctl.addView(row)
            val end = roundBtn("\u260E", "End call", Ui.RED, 76) { call.disconnect() }
            val lp = LinearLayout.LayoutParams(-2, -2)
            lp.gravity = Gravity.CENTER_HORIZONTAL
            lp.topMargin = dp(26)
            ctl.addView(end, lp)
        }
    }

    override fun onDestroy() {
        proximity(false)
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        moveTaskToBack(true)
    }
}
