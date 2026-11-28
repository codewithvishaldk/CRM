package com.vikshadevs.crmphone

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** Opens by itself when a CRM call ends: result of the call on top, one tap for the disposition, Save. */
class DispositionActivity : Activity() {

    private var sel: JSONObject? = null
    private var sub = ""
    private var cb = ""
    private var pm = "COD"
    private var saving = false
    private lateinit var body: LinearLayout
    private lateinit var remark: EditText
    private lateinit var fOrder: EditText
    private lateinit var fProduct: EditText
    private lateinit var fAmount: EditText
    private lateinit var fPrepaid: EditText
    private lateinit var fName: EditText
    private lateinit var fAddress: EditText

    private fun dp(v: Int) = Ui.dp(this, v)

    private fun field(hint: String, type: Int = InputType.TYPE_CLASS_TEXT, lines: Int = 1): EditText {
        val e = EditText(this)
        e.hint = hint
        e.inputType = type or (if (lines > 1) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        if (lines > 1) { e.minLines = lines; e.gravity = Gravity.TOP or Gravity.START } else e.setSingleLine(true)
        e.textSize = 15f
        e.setPadding(dp(12), dp(10), dp(12), dp(10))
        e.background = Ui.shape(this, Color.WHITE, 10, Ui.LINE, 1)
        return e
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (Live.pendingCallId == 0) { finish(); return }
        remark = field("Remark", lines = 2)
        fOrder = field("Shopify Order ID (e.g. #46892)")
        fProduct = field("Product")
        fAmount = field("Order amount", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        fPrepaid = field("Prepaid amount", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        fName = field("Customer name", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        fAddress = field("Full address (house, area, city, pincode)", lines = 3)
        fName.setText(Live.pendingName)

        val sv = ScrollView(this)
        sv.setBackgroundColor(Ui.BG)
        body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(16), dp(20), dp(16), dp(28))
        sv.addView(body)
        setContentView(sv)

        // suggestion: nobody picked up -> DNP with the matching reason
        val list = Live.statusList(this)
        if (list != null) { preselect(list); render() }
        else loadStatuses()
    }

    private var loadError = ""
    private var attempt = 0

    private fun loadStatuses() {
        loadError = ""
        render()
        val my = ++attempt
        Bg.pool.execute {
            var a: JSONArray? = null
            var err = ""
            for (i in 0 until 3) {                       // a network that just came back after the call gets two more tries
                val r = try { Api.boot(this) } catch (e: Exception) { JSONObject().put("ok", false).put("error", "Could not load") }
                a = r.optJSONArray("statuses")
                if (a != null || r.optBoolean("auth")) { if (a == null) err = r.str("error"); break }
                err = r.str("error")
                try { Thread.sleep(1500) } catch (e: InterruptedException) { break }
            }
            Bg.ui {
                if (isFinishing || my != attempt) return@ui
                if (a != null) { Live.saveStatuses(this, a); preselect(a) } else loadError = err.ifEmpty { "Could not load" }
                render()
            }
        }
        Bg.main.postDelayed({                              // safety: never show "Loading..." for ever
            if (!isFinishing && my == attempt && Live.statusList(this) == null && loadError.isEmpty()) {
                loadError = "The CRM is slow. Check the internet and try again."
                render()
            }
        }, 15000)
    }

    private fun preselect(list: JSONArray) {
        if (sel != null || Live.pendingTalk != 0) return
        for (i in 0 until list.length()) {
            val s = list.optJSONObject(i) ?: continue
            if (s.str("status") == "DNP") {
                sel = s
                val subs = s.optJSONArray("subs")
                val c = Live.pendingCause.lowercase()
                val keys = when {
                    c.contains("busy") -> listOf("busy")
                    c.contains("reject") || c.contains("cut") -> listOf("cut", "reject", "disconnect")
                    c.contains("network") || c.contains("reach") -> listOf("switch", "network", "reach", "out of")
                    else -> listOf("ring")
                }
                if (subs != null) outer@ for (k in keys) for (j in 0 until subs.length()) if (subs.optString(j).lowercase().contains(k)) { sub = subs.optString(j); break@outer }
                return
            }
        }
    }

    private fun detach(v: View) { (v.parent as? LinearLayout)?.removeView(v) }

    private fun label(s: String): TextView {
        val t = Ui.text(this, s, 12f, Ui.MUT, true)
        t.setPadding(0, dp(16), 0, dp(6))
        t.letterSpacing = 0.06f
        return t
    }

    private fun add(v: View, topDp: Int = 0) {
        detach(v)
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.topMargin = dp(topDp)
        body.addView(v, lp)
    }

    private fun render() {
        body.removeAllViews()
        // result of the call
        val talk = Live.pendingTalk
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(dp(16), dp(14), dp(16), dp(14))
        val ok = talk > 0
        val unknown = talk < 0
        card.background = Ui.shape(this, if (unknown) Ui.BLUE_S else if (ok) Ui.GREEN_S else Ui.RED_S, 16)
        val nm = if (Live.pendingName.isNotEmpty()) Live.pendingName else Live.pendingPhone
        card.addView(Ui.text(this, nm, 20f, Ui.INK, true))
        if (Live.pendingName.isNotEmpty()) card.addView(Ui.text(this, Live.pendingPhone, 14f, Ui.MUT))
        val res = if (unknown) "Call result not known" else if (ok) "\u2713 Customer picked up \u00b7 ${Ui.secs(talk)}" else "\u2717 Not answered" + (if (Live.pendingCause.isNotEmpty()) " \u00b7 ${Live.pendingCause}" else "")
        val rt = Ui.text(this, res, 15f, if (unknown) Ui.BLUE else if (ok) Ui.GREEN_D else Ui.RED, true)
        rt.setPadding(0, dp(6), 0, 0)
        card.addView(rt)
        add(card)

        val list = Live.statusList(this)
        add(label("DISPOSITION"))
        if (list == null) {
            if (loadError.isEmpty()) add(Ui.text(this, "Loading...", 14f, Ui.MUT))
            else {
                add(Ui.text(this, loadError, 14f, Ui.RED))
                add(Ui.button(this, "Try again", Ui.GREEN, Color.WHITE) { loadStatuses() }, 10)
            }
            return
        }
        val grid = GridLayout(this)
        grid.columnCount = 2
        for (i in 0 until list.length()) {
            val s = list.optJSONObject(i) ?: continue
            val st = s.str("status")
            val on = sel?.str("status") == st
            val col = Ui.color(s.str("color"), Ui.statusColor(st))
            val b = Ui.text(this, st, 14f, Ui.INK, true)
            b.setPadding(dp(12), dp(13), dp(12), dp(13))
            b.background = Ui.shape(this, if (on) Color.argb(40, Color.red(col), Color.green(col), Color.blue(col)) else Color.WHITE, 12, if (on) col else Ui.LINE, if (on) 2 else 1)
            b.setCompoundDrawablesWithIntrinsicBounds(Ui.shape(this, col, 5).also { it.setSize(dp(10), dp(10)) }, null, null, null)
            b.compoundDrawablePadding = dp(8)
            b.isClickable = true
            Ui.press(b)
            b.setOnClickListener { if (sel?.str("status") != st) { sel = s; sub = ""; render() } }
            val lp = GridLayout.LayoutParams()
            lp.width = 0
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            lp.setMargins(dp(3), dp(3), dp(3), dp(3))
            grid.addView(b, lp)
        }
        add(grid)

        val m = sel ?: return
        val subs = m.optJSONArray("subs")
        if (subs != null && subs.length() > 0) {
            add(label("REASON *"))
            val g2 = GridLayout(this)
            g2.columnCount = 2
            for (j in 0 until subs.length()) {
                val sname = subs.optString(j)
                val on = sub == sname
                val b = Ui.text(this, sname, 13f, if (on) Color.WHITE else Ui.INK, true)
                b.setPadding(dp(10), dp(11), dp(10), dp(11))
                b.background = Ui.shape(this, if (on) Ui.GREEN else Color.WHITE, 10, if (on) Ui.GREEN else Ui.LINE, 1)
                b.isClickable = true
                Ui.press(b)
                b.setOnClickListener { sub = sname; render() }
                val lp = GridLayout.LayoutParams()
                lp.width = 0
                lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                lp.setMargins(dp(3), dp(3), dp(3), dp(3))
                g2.addView(b, lp)
            }
            add(g2)
        }

        if (m.optInt("is_sale") == 1) {
            add(label("ORDER DETAILS *"))
            add(fOrder); add(fProduct, 8); add(fAmount, 8)
            val row = LinearLayout(this)
            for (mode in listOf("COD", "PREPAID")) {
                val on = pm == mode
                val b = Ui.text(this, mode, 14f, if (on) Color.WHITE else Ui.INK, true)
                b.gravity = Gravity.CENTER
                b.setPadding(0, dp(11), 0, dp(11))
                b.background = Ui.shape(this, if (on) Ui.GREEN else Color.WHITE, 10, if (on) Ui.GREEN else Ui.LINE, 1)
                b.isClickable = true
                b.setOnClickListener { pm = mode; render() }
                val lp = LinearLayout.LayoutParams(0, -2, 1f)
                lp.setMargins(dp(3), 0, dp(3), 0)
                row.addView(b, lp)
            }
            add(row, 8)
            if (pm == "PREPAID") add(fPrepaid, 8)
            add(fName, 8); add(fAddress, 8)
        }

        val cbMode = m.str("cb")
        if (cbMode.isNotEmpty()) {
            add(label(if (cbMode == "req") "CALLBACK DATE AND TIME *" else "CALLBACK (OPTIONAL)"))
            val cbBtn = Ui.button(this, if (cb.isEmpty()) "Pick date and time" else cb.replace("T", "  "), Color.WHITE, Ui.INK) { pickCallback() }
            add(cbBtn)
        }
        add(label(if (m.optInt("remark_req") == 1) "REMARK *" else "REMARK"))
        add(remark)

        val save = Ui.button(this, if (saving) "Saving..." else "Save disposition") { save() }
        add(save, 22)
        val later = Ui.button(this, "Fill it later", Color.TRANSPARENT, Ui.MUT) { finish() }
        add(later, 6)
    }

    private fun pickCallback() {
        val c = Calendar.getInstance()
        DatePickerDialog(this, { _, y, mo, d ->
            TimePickerDialog(this, { _, hh, mm ->
                cb = String.format("%04d-%02d-%02dT%02d:%02d", y, mo + 1, d, hh, mm)
                render()
            }, c.get(Calendar.HOUR_OF_DAY) + 1, 0, false).show()
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun save(confirm: Boolean = false) {
        if (saving) return
        val m = sel
        if (m == null) { Ui.toast(this, "Choose a disposition"); return }
        val subs = m.optJSONArray("subs")
        if (subs != null && subs.length() > 0 && sub.isEmpty()) { Ui.toast(this, "Choose a reason"); return }
        if (m.str("cb") == "req" && cb.isEmpty()) { Ui.toast(this, "Choose a callback date and time"); return }
        if (m.optInt("remark_req") == 1 && remark.text.toString().trim().length < 3) { Ui.toast(this, "A remark is required for this status"); return }
        val j = JSONObject()
        j.put("call_id", Live.pendingCallId)
        j.put("status", m.str("status"))
        j.put("sub", sub)
        j.put("remark", remark.text.toString().trim())
        if (cb.isNotEmpty()) j.put("callback_at", cb)
        if (m.optInt("is_sale") == 1) {
            val s = JSONObject()
            s.put("order_id", fOrder.text.toString().trim())
            s.put("product", fProduct.text.toString().trim())
            s.put("amount", fAmount.text.toString().trim())
            s.put("payment_mode", pm)
            if (pm == "PREPAID") s.put("prepaid_amount", fPrepaid.text.toString().trim())
            s.put("name", fName.text.toString().trim())
            s.put("address", fAddress.text.toString().trim())
            j.put("sale", s)
        }
        if (confirm) j.put("confirm_order", true)
        saving = true
        render()
        Bg.pool.execute {
            val r = Api.call(this, "disposition", j)
            Bg.ui {
                saving = false
                if (r.optBoolean("ok")) {
                    Live.clearPending()
                    Ui.toast(this, "Saved")
                    finish()
                } else if (r.optBoolean("confirm") || r.optJSONObject("data")?.optBoolean("confirm") == true) {
                    render()
                    AlertDialog.Builder(this).setMessage(r.str("error") + "\n\nContinue with this Order ID?")
                        .setPositiveButton("Continue") { _, _ -> save(true) }.setNegativeButton("Cancel", null).show()
                } else {
                    render()
                    Ui.toast(this, r.str("error").ifEmpty { "Could not save" })
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { finish() }
}
