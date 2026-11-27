package com.vikshadevs.crmphone

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

class MainActivity : Activity() {

    private var status: TextView? = null
    private var log: TextView? = null
    private var numberBox: EditText? = null
    private var shownLoggedIn = false
    private var resumed = false

    // each setup step is asked only once per app start, so a "No" never loops
    private var askedPerms = false
    private var askedOverlay = false
    private var askedBattery = false

    private val ui = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1500)
        }
    }
    private val wizRun = Runnable { if (resumed) wizard() }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun label(s: String, size: Float = 14f, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = size
        if (bold) t.setTypeface(null, Typeface.BOLD)
        t.setPadding(0, dp(10), 0, dp(4))
        return t
    }

    private fun button(s: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = s
        b.isAllCaps = false
        b.setOnClickListener { onClick() }
        return b
    }

    private fun loggedIn(): Boolean = Prefs.token(this).isNotEmpty()

    // ---------------------------------------------------------------- screens
    private fun render() {
        shownLoggedIn = loggedIn()
        status = null
        log = null
        numberBox = null
        setContentView(if (shownLoggedIn) mainView() else loginView())
    }

    private fun loginView(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(24), dp(64), dp(24), dp(24))
        root.addView(label("CRM Phone", 28f, true))
        root.addView(label("Login with your CRM username and password.", 14f))

        val user = EditText(this)
        user.hint = "Username"
        user.setSingleLine(true)
        user.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        root.addView(user)

        val pass = EditText(this)
        pass.hint = "Password"
        pass.setSingleLine(true)
        pass.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        root.addView(pass)

        val msg = TextView(this)
        msg.setTextColor(Color.RED)
        msg.setPadding(0, dp(8), 0, dp(8))

        val go = button("Login") {}
        go.setOnClickListener {
            val u = user.text.toString().trim()
            val p = pass.text.toString()
            if (u.isEmpty() || p.isEmpty()) {
                msg.text = "Enter username and password"
                return@setOnClickListener
            }
            go.isEnabled = false
            msg.setTextColor(Color.DKGRAY)
            msg.text = "Logging in..."
            val ctx: Context = this
            Thread {
                val r = Api.login(ctx, u, p)
                var token = ""
                var name = ""
                if (r.ok) {
                    try {
                        val j = JSONObject(r.body)
                        token = j.optString("token", "")
                        name = j.optString("name", "")
                    } catch (e: Exception) { }
                }
                runOnUiThread {
                    if (token.isNotEmpty()) {
                        Prefs.save(ctx, Prefs.base(ctx), token)
                        Prefs.setName(ctx, name)
                        AppLog.add("logged in")
                        askedPerms = false
                        askedOverlay = false
                        askedBattery = false
                        render()
                        ui.postDelayed(wizRun, 400)
                    } else {
                        go.isEnabled = true
                        msg.setTextColor(Color.RED)
                        msg.text = when (r.code) {
                            401 -> "Wrong username or password"
                            429 -> "Too many wrong tries. Wait 10 minutes."
                            -1 -> "No internet or the CRM is not reachable"
                            else -> "Login failed (" + r.code + ")"
                        }
                    }
                }
            }.start()
        }
        root.addView(go)
        root.addView(msg)
        return root
    }

    private fun mainView(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(16), dp(16), dp(16), dp(24))

        val name = Prefs.name(this)
        root.addView(label(if (name.isNotEmpty()) "Hi, $name" else "CRM Phone", 22f, true))
        val st = label("", 12f)
        status = st
        root.addView(st)

        // dial pad
        val nb = EditText(this)
        nb.hint = "Number"
        nb.inputType = InputType.TYPE_CLASS_PHONE
        nb.textSize = 22f
        nb.setSingleLine(true)
        numberBox = nb
        root.addView(nb)
        val grid = GridLayout(this)
        grid.columnCount = 3
        val keys = arrayOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#")
        for (k in keys) {
            val b = Button(this)
            b.text = k
            b.textSize = 22f
            val lp = GridLayout.LayoutParams()
            lp.width = 0
            lp.height = dp(58)
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            lp.setMargins(dp(3), dp(3), dp(3), dp(3))
            b.layoutParams = lp
            b.setOnClickListener { nb.append(k) }
            grid.addView(b)
        }
        root.addView(grid)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val del = button("\u232B Delete") {
            val s = nb.text.toString()
            if (s.isNotEmpty()) nb.setText(s.dropLast(1))
            nb.setSelection(nb.text.length)
        }
        val call = button("Call") {
            val n = nb.text.toString().trim()
            if (n.isEmpty()) return@button
            if (!hasPerm(Manifest.permission.CALL_PHONE)) {
                wizard(true)
                return@button
            }
            Calls.place(this, n)
        }
        row.addView(del, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(call, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row)

        // small settings
        root.addView(label("Calling SIM", 13f))
        val sim = Spinner(this)
        sim.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, arrayOf("Phone default", "SIM 1", "SIM 2"))
        sim.setSelection(Prefs.sim(this))
        sim.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { Prefs.setSim(this@MainActivity, pos) }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        root.addView(sim)
        val pop = CheckBox(this)
        pop.text = "Show caller popup when a customer calls"
        pop.isChecked = Prefs.overlay(this)
        pop.setOnCheckedChangeListener { _, v -> Prefs.setOverlay(this, v) }
        root.addView(pop)

        root.addView(button("Fix permissions / setup again") { wizard(true) })
        root.addView(button("Logout") {
            CallService.stop(this)
            Prefs.logout(this)
            render()
        })

        val lg = TextView(this)
        lg.typeface = Typeface.MONOSPACE
        lg.textSize = 11f
        lg.setTextColor(Color.DKGRAY)
        lg.setPadding(0, dp(12), 0, 0)
        log = lg
        root.addView(lg)

        val sv = ScrollView(this)
        sv.addView(root)
        return sv
    }

    // ---------------------------------------------------------------- lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (loggedIn() != shownLoggedIn) render()
        ui.removeCallbacks(wizRun)
        ui.postDelayed(wizRun, 600)
        ui.post(tick)
    }

    override fun onPause() {
        resumed = false
        ui.removeCallbacks(tick)
        ui.removeCallbacks(wizRun)
        super.onPause()
    }

    // ---------------------------------------------------------------- setup steps
    private fun hasPerm(p: String): Boolean = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun runtimePerms(): List<String> {
        val l = ArrayList<String>()
        l.add(Manifest.permission.READ_PHONE_STATE)
        l.add(Manifest.permission.READ_CALL_LOG)
        l.add(Manifest.permission.CALL_PHONE)
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        return l
    }

    private fun hasAllRuntime(): Boolean = runtimePerms().all { hasPerm(it) }

    private fun batteryOk(): Boolean = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    /** After login: asks for everything once, one step at a time, then starts the background service. */
    private fun wizard(force: Boolean = false) {
        if (!loggedIn()) return
        if (force) {
            askedPerms = false
            askedOverlay = false
            askedBattery = false
        }
        if (!hasAllRuntime()) {
            if (!askedPerms) {
                askedPerms = true
                Toast.makeText(this, "Allow Phone, Call log, Calls and Notifications", Toast.LENGTH_LONG).show()
                requestPermissions(runtimePerms().toTypedArray(), 1)
            }
        } else if (!Overlay.canDraw(this) && !askedOverlay) {
            askedOverlay = true
            Toast.makeText(this, "Turn ON 'Display over other apps' for CRM Phone", Toast.LENGTH_LONG).show()
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } catch (e: Exception) { }
        } else if (!batteryOk() && !askedBattery) {
            askedBattery = true
            Toast.makeText(this, "Choose 'Allow' so calls are tracked in the background", Toast.LENGTH_LONG).show()
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (e: Exception) { }
        }
        if (hasPerm(Manifest.permission.READ_PHONE_STATE) && !CallService.running) CallService.start(this)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        ui.removeCallbacks(wizRun)
        ui.postDelayed(wizRun, 600)
    }

    private fun ok(b: Boolean): String = if (b) "\u2713" else "\u2717"

    private fun refresh() {
        val s = status ?: return
        val notif = Build.VERSION.SDK_INT < 33 || hasPerm(Manifest.permission.POST_NOTIFICATIONS)
        s.text = (if (CallService.running) "Connected, tracking calls" else "Not running") + "\n" +
            "Phone " + ok(hasPerm(Manifest.permission.READ_PHONE_STATE)) +
            "  Call log " + ok(hasPerm(Manifest.permission.READ_CALL_LOG)) +
            "  Call " + ok(hasPerm(Manifest.permission.CALL_PHONE)) +
            "  Popup " + ok(Overlay.canDraw(this)) +
            "  Battery " + ok(batteryOk()) +
            "  Notify " + ok(notif)
        log?.text = AppLog.text()
        if (!loggedIn()) render()
    }
}
