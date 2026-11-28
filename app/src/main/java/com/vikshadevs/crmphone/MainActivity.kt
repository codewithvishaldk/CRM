package com.vikshadevs.crmphone

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

class MainActivity : Activity() {

    private var leads: LeadsView? = null
    private var dial: DialView? = null
    private var me: MeView? = null
    private var tab = 0
    private var shownLoggedIn = false
    private var resumed = false
    private val navs = ArrayList<TextView>()

    // each setup step is asked once per app start, so a "No" never loops
    private var askedPerms = false
    private var askedDialer = false
    private var askedBattery = false
    private val ui = Handler(Looper.getMainLooper())
    private val wizRun = Runnable { if (resumed) wizard() }
    private val pendingListener: () -> Unit = { updateBanner() }

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun loggedIn(): Boolean = Prefs.token(this).isNotEmpty()

    // ---------------------------------------------------------------- screens
    private fun render() {
        shownLoggedIn = loggedIn()
        navs.clear(); leads = null; dial = null; me = null
        if (shownLoggedIn) setContentView(mainView()) else setContentView(loginView())
    }

    private fun loginView(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Ui.BG)
        root.setPadding(dp(28), dp(90), dp(28), dp(24))
        root.addView(Ui.text(this, "CRM Phone", 32f, Ui.GREEN_D, true))
        root.addView(Ui.text(this, "Login with your CRM username and password.", 15f, Ui.MUT).also { it.setPadding(0, dp(6), 0, dp(24)) })
        fun field(hint: String, pw: Boolean): EditText {
            val e = EditText(this)
            e.hint = hint
            e.setSingleLine(true)
            e.inputType = if (pw) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            e.textSize = 16f
            e.setPadding(dp(16), dp(14), dp(16), dp(14))
            e.background = Ui.shape(this, Color.WHITE, 14, Ui.LINE, 1)
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.bottomMargin = dp(10)
            root.addView(e, lp)
            return e
        }
        val user = field("Username", false)
        val pass = field("Password", true)
        val msg = Ui.text(this, "", 14f, Ui.RED)
        msg.setPadding(0, dp(4), 0, dp(10))
        val why = Prefs.notice(this)
        if (why.isNotEmpty()) { msg.text = why; Prefs.setNotice(this, "") }
        val go = Ui.button(this, "Login") {}
        go.setOnClickListener {
            val u = user.text.toString().trim()
            val p = pass.text.toString()
            if (u.isEmpty() || p.isEmpty()) { msg.text = "Enter username and password"; return@setOnClickListener }
            go.isEnabled = false
            msg.setTextColor(Ui.MUT)
            msg.text = "Logging in..."
            val ctx: Context = this
            Bg.pool.execute {
                val r = Api.login(ctx, u, p)
                var token = ""
                var name = ""
                if (r.ok) try { val j = JSONObject(r.body); token = j.optString("token", ""); name = j.optString("name", "") } catch (e: Exception) { }
                Bg.ui {
                    if (token.isNotEmpty()) {
                        Prefs.save(ctx, Prefs.base(ctx), token)
                        Prefs.setName(ctx, name)
                        AppLog.add("logged in")
                        askedPerms = false; askedDialer = false; askedBattery = false
                        render()
                        ui.postDelayed(wizRun, 400)
                    } else {
                        go.isEnabled = true
                        msg.setTextColor(Ui.RED)
                        msg.text = when (r.code) {
                            401 -> "Wrong username or password"
                            409 -> {
                                val m = try { JSONObject(r.body).optString("model", "") } catch (e: Exception) { "" }
                                "This account is already logged in on " + (if (m.isNotEmpty()) m else "another phone") + ". Log out there first, or ask the admin to free it."
                            }
                            429 -> "Too many wrong tries. Wait 10 minutes."
                            -1 -> "No internet or the CRM is not reachable"
                            else -> "Login failed (" + r.code + ")"
                        }
                    }
                }
            }
        }
        root.addView(go)
        root.addView(msg)
        return root
    }

    private fun mainView(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val content = FrameLayout(this)
        leads = LeadsView(this)
        dial = DialView(this)
        me = MeView(this)
        content.addView(leads, FrameLayout.LayoutParams(-1, -1))
        content.addView(dial, FrameLayout.LayoutParams(-1, -1))
        content.addView(me, FrameLayout.LayoutParams(-1, -1))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))

        val bar = LinearLayout(this)
        bar.setBackgroundColor(Color.WHITE)
        bar.elevation = dp(8).toFloat()
        val items = listOf("\uD83D\uDCCB\nLeads", "\u2328\nDial", "\uD83D\uDC64\nMe")
        for ((i, s) in items.withIndex()) {
            val t = Ui.text(this, s, 12f, Ui.MUT, true)
            t.gravity = Gravity.CENTER
            t.setPadding(0, dp(9), 0, dp(9))
            t.isClickable = true
            t.setOnClickListener { select(i) }
            navs.add(t)
            bar.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))
        select(tab)
        return root
    }

    private fun select(i: Int) {
        tab = i
        leads?.visibility = if (i == 0) View.VISIBLE else View.GONE
        dial?.visibility = if (i == 1) View.VISIBLE else View.GONE
        me?.visibility = if (i == 2) View.VISIBLE else View.GONE
        for ((k, t) in navs.withIndex()) t.setTextColor(if (k == i) Ui.GREEN else Ui.MUT)
        if (i == 2) me?.refresh()
    }

    fun loggedOut() { CallService.stop(this); Prefs.logout(this); render() }
    fun logout() {
        val t = Prefs.token(this)
        if (t.isNotEmpty()) Bg.pool.execute { Api.remoteLogout(this, t) }      // frees the account for another phone
        loggedOut()
    }

    // ---------------------------------------------------------------- lifecycle
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        render()
        handleIntent(intent)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i)
        handleIntent(i)
    }

    private fun handleIntent(i: Intent?) {
        val d = i?.data
        if (d != null && d.scheme == "tel" && loggedIn()) {
            dial?.setNumber(Uri.decode(d.schemeSpecificPart ?: ""))
            select(1)
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (loggedIn() != shownLoggedIn) render()
        Live.listen(pendingListener)
        ui.removeCallbacks(wizRun)
        ui.postDelayed(wizRun, 600)
        if (loggedIn()) {
            me?.refresh()
            Bg.pool.execute {
                val r = Api.boot(this)
                Bg.ui {
                    if (r.optBoolean("auth")) { loggedOut(); return@ui }
                    r.optJSONArray("statuses")?.let { Live.saveStatuses(this, it) }
                    val oc = r.optJSONObject("open_call")
                    if (oc != null && Live.pendingCallId == 0 && CrmInCallService.calls().isEmpty()) {
                        val call = oc.optJSONObject("call")
                        val ld = oc.optJSONObject("lead")
                        if (call != null && ld != null) Live.setPending(call.optInt("id"), ld.optInt("id"), ld.str("name"), ld.str("phone"), -1, "")
                    }
                    updateBanner()
                    leads?.load()
                }
            }
            updateBanner()
        }
    }

    override fun onPause() {
        resumed = false
        Live.unlisten(pendingListener)
        ui.removeCallbacks(wizRun)
        super.onPause()
    }

    private fun updateBanner() {
        if (Live.pendingCallId != 0) {
            val n = if (Live.pendingName.isNotEmpty()) Live.pendingName else Live.pendingPhone
            leads?.showPending("Disposition pending: $n. Tap to fill.")
        } else leads?.showPending(null)
    }

    // ---------------------------------------------------------------- setup steps
    private fun has(p: String): Boolean = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun runtimePerms(): List<String> {
        val l = ArrayList<String>()
        l.add(Manifest.permission.READ_PHONE_STATE)
        l.add(Manifest.permission.READ_CALL_LOG)
        l.add(Manifest.permission.CALL_PHONE)
        l.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        return l
    }

    fun hasRuntime(): Boolean = runtimePerms().all { has(it) }
    fun batteryOk(): Boolean = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    fun askRuntime() { requestPermissions(runtimePerms().toTypedArray(), 1) }
    fun askDialer() { Dialer.request(this, 7) }
    fun askBattery() {
        try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
        catch (e: Exception) { try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (e2: Exception) { } }
    }
    fun askOverlay() {
        try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (e: Exception) { }
    }

    /** After login: asks for everything once, one step at a time, then starts the background service. */
    private fun wizard() {
        if (!loggedIn()) return
        if (!hasRuntime()) {
            if (!askedPerms) {
                askedPerms = true
                Ui.toast(this, "Allow Phone, Call log, Calls and Notifications")
                askRuntime()
            }
        } else if (!Dialer.isDefault(this) && !askedDialer) {
            askedDialer = true
            Ui.toast(this, "Choose CRM Phone as the default Phone app. Then ringing and 'customer picked up' are shown correctly.")
            askDialer()
        } else if (!batteryOk() && !askedBattery) {
            askedBattery = true
            Ui.toast(this, "Choose 'Allow' so calls are tracked in the background")
            askBattery()
        }
        if (has(Manifest.permission.READ_PHONE_STATE) && !CallService.running) CallService.start(this)
        me?.refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        ui.removeCallbacks(wizRun)
        ui.postDelayed(wizRun, 600)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        ui.removeCallbacks(wizRun)
        ui.postDelayed(wizRun, 600)
    }
}
