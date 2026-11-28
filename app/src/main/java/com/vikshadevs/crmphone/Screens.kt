package com.vikshadevs.crmphone

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Actions {
    fun canCall(c: Context): Boolean = c.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    fun fmtPhone(p: String): String = if (p.length == 10) p.substring(0, 5) + " " + p.substring(5) else p

    fun fmtDate(s: String): String {
        return try {
            val d = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(s)
            SimpleDateFormat("d MMM, h:mm a", Locale.US).format(d!!)
        } catch (e: Exception) { s }
    }

    /** Starts the CRM call (so the website, sheet and reports all see it) and dials the customer straight away. */
    fun callLead(a: Activity, lead: JSONObject) {
        if (!canCall(a)) { Ui.toast(a, "Allow the Call permission first (Me tab)"); return }
        if (Live.phase == "active" || Live.phase == "ringing" || Live.phase == "connecting") { Ui.toast(a, "A call is already on"); return }
        val id = lead.optInt("id")
        Ui.toast(a, "Calling " + lead.str("name").ifEmpty { lead.str("phone") } + "...")
        Bg.pool.execute {
            val r = Api.call(a, "call_start", JSONObject().put("lead_id", id))
            Bg.ui {
                if (!r.optBoolean("ok")) {
                    Ui.toast(a, r.str("error").ifEmpty { "Could not start the call" })
                } else {
                    val ld = r.optJSONObject("lead") ?: lead
                    val callId = r.optJSONObject("call")?.optInt("id") ?: 0
                    val name = ld.str("name")
                    val phone = ld.str("phone")
                    if (r.optBoolean("resumed")) {
                        Live.setPending(callId, ld.optInt("id"), name, phone, -1, "")
                        Ui.toast(a, "First save the disposition of the previous call")
                        a.startActivity(Intent(a, DispositionActivity::class.java))
                    } else {
                        Live.begin(callId, ld.optInt("id"), name, phone)
                        Calls.place(a, r.str("dial").ifEmpty { phone })
                    }
                }
            }
        }
    }

    fun leadDetail(a: Activity, lead: JSONObject) {
        val sv = ScrollView(a)
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(Ui.dp(a, 20), Ui.dp(a, 16), Ui.dp(a, 20), Ui.dp(a, 8))
        sv.addView(box)
        val title = lead.str("name").ifEmpty { lead.str("phone") }
        box.addView(Ui.text(a, title, 20f, Ui.INK, true))
        box.addView(Ui.text(a, fmtPhone(lead.str("phone")), 15f, Ui.MUT))
        val st = (lead.str("status") + (if (lead.str("sub_status").isNotEmpty()) " / " + lead.str("sub_status") else "")).trim()
        if (st.isNotEmpty()) box.addView(Ui.text(a, st, 14f, Ui.statusColor(lead.str("status")), true).also { it.setPadding(0, Ui.dp(a, 6), 0, 0) })
        if (lead.str("product").isNotEmpty()) box.addView(Ui.text(a, lead.str("product"), 14f, Ui.INK).also { it.setPadding(0, Ui.dp(a, 4), 0, 0) })
        if (lead.str("remark").isNotEmpty()) box.addView(Ui.text(a, "Remark: " + lead.str("remark"), 13f, Ui.MUT).also { it.setPadding(0, Ui.dp(a, 4), 0, 0) })
        val more = LinearLayout(a)
        more.orientation = LinearLayout.VERTICAL
        box.addView(more)
        box.addView(Ui.text(a, "Loading history...", 12f, Ui.MUT).also { it.setPadding(0, Ui.dp(a, 10), 0, 0) })
        val dlg = AlertDialog.Builder(a).setView(sv).setPositiveButton("Call") { _, _ -> callLead(a, lead) }.setNegativeButton("Close", null).create()
        dlg.show()
        Bg.pool.execute {
            val r = Api.call(a, "lead", JSONObject().put("id", lead.optInt("id")))
            Bg.ui {
                if (box.childCount > 0) box.removeViewAt(box.childCount - 1)
                if (!r.optBoolean("ok")) return@ui
                val addr = r.str("address")
                if (addr.isNotEmpty()) more.addView(Ui.text(a, "Address: $addr", 13f, Ui.INK).also { it.setPadding(0, Ui.dp(a, 8), 0, 0) })
                val orders = r.optJSONArray("orders")
                if (orders != null && orders.length() > 0) {
                    more.addView(Ui.text(a, "SHOPIFY ORDERS", 11f, Ui.MUT, true).also { it.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 2)) })
                    for (i in 0 until minOf(4, orders.length())) {
                        val o = orders.optJSONObject(i) ?: continue
                        more.addView(Ui.text(a, o.str("name") + " \u00b7 " + o.str("status") + " \u00b7 Rs " + o.str("total"), 13f, Ui.INK))
                    }
                }
                val hist = r.optJSONArray("history")
                if (hist != null && hist.length() > 0) {
                    more.addView(Ui.text(a, "CALL HISTORY", 11f, Ui.MUT, true).also { it.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 2)) })
                    for (i in 0 until minOf(6, hist.length())) {
                        val h = hist.optJSONObject(i) ?: continue
                        val line = fmtDate(h.str("started_at")) + " \u00b7 " + h.str("status") + (if (h.str("sub_status").isNotEmpty()) " / " + h.str("sub_status") else "") + (if (h.str("talk_secs").isNotEmpty() && h.str("talk_secs") != "0") " \u00b7 " + Ui.secs(h.optInt("talk_secs")) else "")
                        more.addView(Ui.text(a, line, 13f, Ui.INK))
                        if (h.str("remark").isNotEmpty()) more.addView(Ui.text(a, h.str("remark"), 12f, Ui.MUT))
                    }
                }
            }
        }
    }
}

/** Lead list with instant search and one-tap calling. */
class LeadsView(private val act: MainActivity) : LinearLayout(act) {
    private var all = ArrayList<JSONObject>()
    private var extra = ArrayList<JSONObject>()
    private var shown = ArrayList<JSONObject>()
    private var tabs = JSONArray()
    private var newCount = 0
    private var uncCount = 0
    private var fTab: String? = null
    private var fNew = false
    private var fUnc = false
    private var query = ""
    private var loading = false
    private val h = Handler(Looper.getMainLooper())
    private var searchRun: Runnable? = null
    private lateinit var count: TextView
    private lateinit var chipRow: LinearLayout
    private lateinit var banner: TextView
    private lateinit var empty: TextView
    private val adapter = LeadAdapter()

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.BG)
        val head = LinearLayout(act)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(Ui.dp(act, 16), Ui.dp(act, 18), Ui.dp(act, 16), Ui.dp(act, 6))
        val t = LinearLayout(act)
        t.orientation = VERTICAL
        t.addView(Ui.text(act, "Leads", 26f, Ui.INK, true))
        count = Ui.text(act, "", 13f, Ui.MUT)
        t.addView(count)
        head.addView(t, LayoutParams(0, -2, 1f))
        val ref = Ui.text(act, "\u21BB", 24f, Ui.GREEN, true)
        ref.setPadding(Ui.dp(act, 12), Ui.dp(act, 4), Ui.dp(act, 12), Ui.dp(act, 4))
        ref.setOnClickListener { load() }
        head.addView(ref)
        addView(head)

        val s = EditText(act)
        s.hint = "Search name, phone or order"
        s.setSingleLine(true)
        s.inputType = InputType.TYPE_CLASS_TEXT
        s.textSize = 15f
        s.setPadding(Ui.dp(act, 16), Ui.dp(act, 12), Ui.dp(act, 16), Ui.dp(act, 12))
        s.background = Ui.shape(act, Color.WHITE, 14, Ui.LINE, 1)
        val slp = LayoutParams(-1, -2)
        slp.setMargins(Ui.dp(act, 14), Ui.dp(act, 4), Ui.dp(act, 14), Ui.dp(act, 8))
        addView(s, slp)
        s.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun afterTextChanged(e: Editable?) { onQuery(e?.toString() ?: "") }
        })

        val hs = HorizontalScrollView(act)
        hs.isHorizontalScrollBarEnabled = false
        chipRow = LinearLayout(act)
        chipRow.setPadding(Ui.dp(act, 12), 0, Ui.dp(act, 12), Ui.dp(act, 8))
        hs.addView(chipRow)
        addView(hs)

        banner = Ui.text(act, "", 14f, Ui.GOLD, true)
        banner.setPadding(Ui.dp(act, 16), Ui.dp(act, 12), Ui.dp(act, 16), Ui.dp(act, 12))
        banner.background = Ui.shape(act, Ui.GOLD_S, 12)
        banner.visibility = GONE
        val blp = LayoutParams(-1, -2)
        blp.setMargins(Ui.dp(act, 14), 0, Ui.dp(act, 14), Ui.dp(act, 8))
        banner.setOnClickListener { act.startActivity(Intent(act, DispositionActivity::class.java)) }
        addView(banner, blp)

        val list = ListView(act)
        list.divider = null
        list.dividerHeight = 0
        list.setPadding(Ui.dp(act, 12), 0, Ui.dp(act, 12), Ui.dp(act, 12))
        list.clipToPadding = false
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ -> Actions.leadDetail(act, shown[pos]) }
        empty = Ui.text(act, "No leads", 15f, Ui.MUT)
        empty.gravity = Gravity.CENTER
        empty.setPadding(0, Ui.dp(act, 40), 0, 0)
        val frame = android.widget.FrameLayout(act)
        frame.addView(list, android.widget.FrameLayout.LayoutParams(-1, -1))
        frame.addView(empty, android.widget.FrameLayout.LayoutParams(-1, -2))
        addView(frame, LayoutParams(-1, 0, 1f))

        loadCache()
        load()
    }

    fun showPending(text: String?) {
        if (text == null) banner.visibility = GONE else { banner.text = text; banner.visibility = VISIBLE }
    }

    private fun loadCache() {
        val c = act.getSharedPreferences("crm", Context.MODE_PRIVATE).getString("queue_cache", "") ?: ""
        if (c.isEmpty()) return
        try { apply(JSONObject(c), false) } catch (e: Exception) { }
    }

    fun load() {
        if (loading) return
        loading = true
        val body = JSONObject()
        if (fTab != null) body.put("tabs", JSONArray().put(fTab))
        if (fNew) body.put("only_new", true)
        if (fUnc) body.put("only_uncalled", true)
        if (all.isEmpty()) count.text = "Loading..."
        Bg.pool.execute {
            val r = Api.call(act, "queue", body)
            Bg.ui {
                loading = false
                if (r.optBoolean("auth")) { act.loggedOut(); return@ui }
                if (r.optBoolean("ok")) {
                    apply(r, true)
                    if (fTab == null && !fNew && !fUnc) act.getSharedPreferences("crm", Context.MODE_PRIVATE).edit().putString("queue_cache", r.toString()).apply()
                } else if (all.isEmpty()) count.text = r.str("error")
            }
        }
    }

    private fun apply(r: JSONObject, fresh: Boolean) {
        val a = r.optJSONArray("leads") ?: JSONArray()
        all = ArrayList()
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { all.add(it) }
        if (fTab == null && !fNew && !fUnc) { tabs = r.optJSONArray("tabs") ?: JSONArray() }
        newCount = r.optInt("new_count"); uncCount = r.optInt("uncalled_count")
        buildChips()
        refilter()
    }

    private fun chip(label: String, on: Boolean, click: () -> Unit): TextView {
        val t = Ui.text(act, label, 13f, if (on) Color.WHITE else Ui.INK, true)
        t.setPadding(Ui.dp(act, 14), Ui.dp(act, 8), Ui.dp(act, 14), Ui.dp(act, 8))
        t.background = Ui.shape(act, if (on) Ui.GREEN else Color.WHITE, 20, if (on) Ui.GREEN else Ui.LINE, 1)
        t.isClickable = true
        Ui.press(t)
        t.setOnClickListener { click() }
        val lp = LayoutParams(-2, -2)
        lp.setMargins(Ui.dp(act, 3), 0, Ui.dp(act, 3), 0)
        t.layoutParams = lp
        return t
    }

    private fun buildChips() {
        chipRow.removeAllViews()
        chipRow.addView(chip("All", fTab == null && !fNew && !fUnc) { fTab = null; fNew = false; fUnc = false; load() })
        chipRow.addView(chip("New $newCount", fNew) { fTab = null; fNew = true; fUnc = false; load() })
        chipRow.addView(chip("No call yet $uncCount", fUnc) { fTab = null; fNew = false; fUnc = true; load() })
        for (i in 0 until tabs.length()) {
            val o = tabs.optJSONObject(i) ?: continue
            val name = o.str("src_tab")
            chipRow.addView(chip("$name ${o.str("c")}", fTab == name) { fTab = name; fNew = false; fUnc = false; load() })
        }
    }

    private fun onQuery(q: String) {
        query = q.trim()
        extra = ArrayList()
        refilter()
        searchRun?.let { h.removeCallbacks(it) }
        if (query.length >= 3) {
            val run = Runnable {
                val qq = query
                Bg.pool.execute {
                    val r = Api.call(act, "search", JSONObject().put("q", qq))
                    Bg.ui {
                        if (qq != query || !r.optBoolean("ok")) return@ui
                        val a = r.optJSONArray("leads") ?: return@ui
                        extra = ArrayList()
                        for (i in 0 until a.length()) a.optJSONObject(i)?.let { extra.add(it) }
                        refilter()
                    }
                }
            }
            searchRun = run
            h.postDelayed(run, 300)
        }
    }

    private fun refilter() {
        val q = query.lowercase()
        val out = ArrayList<JSONObject>()
        val ids = HashSet<Int>()
        for (l in all) {
            if (q.isEmpty() || l.str("name").lowercase().contains(q) || l.str("phone").contains(q) || l.str("order_no").lowercase().contains(q)) { out.add(l); ids.add(l.optInt("id")) }
        }
        for (l in extra) if (!ids.contains(l.optInt("id"))) out.add(l)
        shown = out
        count.text = if (q.isEmpty()) "${all.size} leads to call" else "${out.size} found"
        empty.visibility = if (out.isEmpty() && !loading) VISIBLE else GONE
        adapter.notifyDataSetChanged()
    }

    private inner class LeadAdapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(p: Int): Any = shown[p]
        override fun getItemId(p: Int): Long = shown[p].optLong("id")
        override fun getView(p: Int, cv: View?, parent: ViewGroup?): View {
            val l = shown[p]
            val card = LinearLayout(act)
            card.gravity = Gravity.CENTER_VERTICAL
            card.setPadding(Ui.dp(act, 12), Ui.dp(act, 12), Ui.dp(act, 10), Ui.dp(act, 12))
            card.background = Ui.shape(act, Color.WHITE, 16, Ui.LINE, 1)
            val lp = android.widget.AbsListView.LayoutParams(-1, -2)
            card.layoutParams = lp
            val col = Ui.statusColor(l.str("status"))
            val av = Ui.text(act, (l.str("name").ifEmpty { "#" }).take(1).uppercase(), 18f, Color.WHITE, true)
            av.gravity = Gravity.CENTER
            av.background = Ui.shape(act, col, 22)
            card.addView(av, LayoutParams(Ui.dp(act, 44), Ui.dp(act, 44)))
            val mid = LinearLayout(act)
            mid.orientation = VERTICAL
            mid.setPadding(Ui.dp(act, 12), 0, Ui.dp(act, 8), 0)
            val nm = Ui.text(act, l.str("name").ifEmpty { "No name" }, 16f, Ui.INK, true)
            nm.maxLines = 1; nm.ellipsize = TextUtils.TruncateAt.END
            mid.addView(nm)
            val sub = Ui.text(act, Actions.fmtPhone(l.str("phone")) + (if (l.str("product").isNotEmpty()) "  \u00b7  " + l.str("product") else ""), 13f, Ui.MUT)
            sub.maxLines = 1; sub.ellipsize = TextUtils.TruncateAt.END
            mid.addView(sub)
            val tags = LinearLayout(act)
            tags.setPadding(0, Ui.dp(act, 5), 0, 0)
            fun tag(s: String, fg: Int, bg: Int) { val t = Ui.pill(act, s, fg, bg); val tl = LayoutParams(-2, -2); tl.rightMargin = Ui.dp(act, 5); tags.addView(t, tl) }
            val dnc = l.optString("dnc", "0") == "1"
            if (l.optString("is_new", "0") == "1") tag("NEW", Ui.GREEN, Ui.GREEN_S)
            if (l.optString("cb_due", "0") == "1") tag("Callback due", Ui.GOLD, Ui.GOLD_S)
            val st = l.str("status")
            if (st.isNotEmpty() && st != "YET TO TALK") tag(st + (if (l.str("sub_status").isNotEmpty()) " \u00b7 " + l.str("sub_status") else ""), Ui.statusColor(st), Ui.BG)
            if (l.optInt("attempts") > 0) tag(l.optInt("attempts").toString() + (if (l.optInt("attempts") == 1) " try" else " tries"), Ui.MUT, Ui.BG)
            if (l.optInt("dnp_count") > 0) tag("DNP " + l.optInt("dnp_count"), Ui.MUT, Ui.BG)
            if (dnc) tag("Order running", Ui.RED, Ui.RED_S) else if (l.optString("month_order", "0") == "1") tag("Ordered this month", Ui.RED, Ui.RED_S)
            mid.addView(tags)
            card.addView(mid, LayoutParams(0, -2, 1f))
            val call = Ui.text(act, "\uD83D\uDCDE", 22f, Color.WHITE, true)
            call.gravity = Gravity.CENTER
            call.background = Ui.shape(act, if (dnc) Color.parseColor("#B8BDB8") else Ui.GREEN, 26)
            call.isClickable = true
            Ui.press(call)
            call.setOnClickListener { if (dnc) Ui.toast(act, "This customer has an order running. Only the Confirmation department calls now.") else Actions.callLead(act, l) }
            card.addView(call, LayoutParams(Ui.dp(act, 52), Ui.dp(act, 52)))
            // gap between cards
            val wrap = LinearLayout(act)
            wrap.setPadding(0, Ui.dp(act, 4), 0, Ui.dp(act, 4))
            wrap.addView(card, LayoutParams(-1, -2))
            wrap.layoutParams = android.widget.AbsListView.LayoutParams(-1, -2)
            return wrap
        }
    }
}

/** Dial pad. A number that is a CRM lead is called as a CRM call, so everything stays in sync. */
class DialView(private val act: MainActivity) : LinearLayout(act) {
    private val num = StringBuilder()
    private val disp: TextView
    private val info: TextView
    private val h = Handler(Looper.getMainLooper())
    private var run: Runnable? = null

    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.BG)
        setPadding(Ui.dp(act, 20), Ui.dp(act, 24), Ui.dp(act, 20), Ui.dp(act, 12))
        addView(Ui.text(act, "Dial", 26f, Ui.INK, true))
        disp = Ui.text(act, "", 32f, Ui.INK, true)
        disp.gravity = Gravity.CENTER
        disp.setPadding(0, Ui.dp(act, 20), 0, Ui.dp(act, 4))
        disp.maxLines = 1
        addView(disp, LayoutParams(-1, -2))
        info = Ui.text(act, " ", 14f, Ui.MUT)
        info.gravity = Gravity.CENTER
        addView(info, LayoutParams(-1, -2))
        val grid = GridLayout(act)
        grid.columnCount = 3
        for (k in arrayOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#")) {
            val b = Ui.text(act, k, 26f, Ui.INK, true)
            b.gravity = Gravity.CENTER
            b.background = Ui.shape(act, Color.WHITE, 16, Ui.LINE, 1)
            b.isClickable = true
            Ui.press(b)
            b.setOnClickListener { num.append(k); changed() }
            val lp = GridLayout.LayoutParams()
            lp.width = 0; lp.height = Ui.dp(act, 62)
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            lp.setMargins(Ui.dp(act, 5), Ui.dp(act, 5), Ui.dp(act, 5), Ui.dp(act, 5))
            grid.addView(b, lp)
        }
        val glp = LayoutParams(-1, -2)
        glp.topMargin = Ui.dp(act, 14)
        addView(grid, glp)
        val row = LinearLayout(act)
        row.gravity = Gravity.CENTER_VERTICAL
        val del = Ui.text(act, "\u232B", 26f, Ui.MUT, true)
        del.gravity = Gravity.CENTER
        del.isClickable = true
        del.setOnClickListener { if (num.isNotEmpty()) num.deleteCharAt(num.length - 1); changed() }
        del.setOnLongClickListener { num.setLength(0); changed(); true }
        row.addView(del, LayoutParams(0, Ui.dp(act, 62), 1f))
        val call = Ui.text(act, "\uD83D\uDCDE  Call", 18f, Color.WHITE, true)
        call.gravity = Gravity.CENTER
        call.background = Ui.shape(act, Ui.GREEN, 31)
        call.isClickable = true
        Ui.press(call)
        call.setOnClickListener { callNow() }
        row.addView(call, LayoutParams(0, Ui.dp(act, 62), 2f))
        row.addView(View(act), LayoutParams(0, 1, 1f))
        val rlp = LayoutParams(-1, -2)
        rlp.topMargin = Ui.dp(act, 10)
        addView(row, rlp)
    }

    fun setNumber(n: String) { num.setLength(0); num.append(n.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }); changed() }

    private fun digits(): String = num.toString().filter { it.isDigit() }.takeLast(10)

    private fun changed() {
        disp.text = num.toString()
        info.text = " "
        run?.let { h.removeCallbacks(it) }
        if (digits().length == 10) {
            val d = digits()
            val r = Runnable {
                Bg.pool.execute {
                    val rr = Api.app(act, "card", "&n=$d")
                    if (rr.ok) try {
                        val j = JSONObject(rr.body)
                        Bg.ui { if (digits() == d) info.text = (j.str("name").ifEmpty { "" } + "  " + j.str("badge")).trim() }
                    } catch (e: Exception) { }
                }
            }
            run = r
            h.postDelayed(r, 250)
        }
    }

    private fun callNow() {
        val n = num.toString()
        if (n.isEmpty()) return
        if (!Actions.canCall(act)) { Ui.toast(act, "Allow the Call permission first (Me tab)"); return }
        val d = digits()
        if (d.length == 10 && n.filter { it.isDigit() }.length <= 13) {
            Bg.pool.execute {
                val r = Api.call(act, "search", JSONObject().put("q", d))
                Bg.ui {
                    val a = r.optJSONArray("leads")
                    if (r.optBoolean("ok") && a != null && a.length() >= 1) Actions.callLead(act, a.getJSONObject(0)) else Calls.place(act, n)
                }
            }
        } else Calls.place(act, n)
    }
}

/** Setup status, SIM choice and logout. */
class MeView(private val act: MainActivity) : ScrollView(act) {
    private val box = LinearLayout(act)
    private val log: TextView

    init {
        setBackgroundColor(Ui.BG)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(Ui.dp(act, 18), Ui.dp(act, 24), Ui.dp(act, 18), Ui.dp(act, 30))
        addView(box)
        log = Ui.text(act, "", 11f, Ui.MUT)
        log.typeface = android.graphics.Typeface.MONOSPACE
        refresh()
    }

    private fun row(title: String, ok: Boolean, action: String?, click: (() -> Unit)?) {
        val r = LinearLayout(act)
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(Ui.dp(act, 14), Ui.dp(act, 12), Ui.dp(act, 14), Ui.dp(act, 12))
        r.background = Ui.shape(act, Color.WHITE, 14, Ui.LINE, 1)
        val dot = Ui.text(act, if (ok) "\u2713" else "!", 16f, Color.WHITE, true)
        dot.gravity = Gravity.CENTER
        dot.background = Ui.shape(act, if (ok) Ui.GREEN else Ui.GOLD, 14)
        r.addView(dot, LinearLayout.LayoutParams(Ui.dp(act, 28), Ui.dp(act, 28)))
        val t = Ui.text(act, title, 14f, Ui.INK, true)
        t.setPadding(Ui.dp(act, 12), 0, Ui.dp(act, 8), 0)
        r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        if (!ok && action != null && click != null) {
            val b = Ui.button(act, action, Ui.GREEN, Color.WHITE) { click() }
            b.setPadding(Ui.dp(act, 12), Ui.dp(act, 7), Ui.dp(act, 12), Ui.dp(act, 7))
            b.textSize = 13f
            r.addView(b)
        }
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.bottomMargin = Ui.dp(act, 8)
        box.addView(r, lp)
    }

    fun refresh() {
        box.removeAllViews()
        box.addView(Ui.text(act, "Me", 26f, Ui.INK, true))
        val n = Prefs.name(act)
        box.addView(Ui.text(act, if (n.isNotEmpty()) n else "Logged in", 15f, Ui.MUT).also { it.setPadding(0, 0, 0, Ui.dp(act, 14)) })
        val dialer = Dialer.isDefault(act)
        row("Default Phone app (shows ringing and who picked up)", dialer, "Set") { act.askDialer() }
        row("Phone, call log and call permissions", act.hasRuntime(), "Allow") { act.askRuntime() }
        row("Runs in the background", act.batteryOk(), "Allow") { act.askBattery() }
        row("CRM connection", CallService.running, "Start") { CallService.start(act); refresh() }
        if (!dialer) row("Caller popup (works without the default Phone app)", Overlay.canDraw(act), "Allow") { act.askOverlay() }

        row("Call recording: microphone permission", act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED, "Allow") { act.askRuntime() }
        val waiting = Rec.pending(act)
        row("Recordings waiting to upload: $waiting" + (if (Rec.lastMsg.isNotEmpty()) "  (${Rec.lastMsg})" else ""), waiting == 0, "Upload now") { Rec.kick(act); refresh() }
        val spk = android.widget.CheckBox(act)
        spk.text = "Speaker on while recording (records the customer's voice too)"
        spk.textSize = 13f
        spk.isChecked = Prefs.recSpeaker(act)
        spk.setOnCheckedChangeListener { _, v -> Prefs.setRecSpeaker(act, v) }
        box.addView(spk)

        box.addView(Ui.text(act, "Calling SIM", 12f, Ui.MUT, true).also { it.setPadding(0, Ui.dp(act, 14), 0, Ui.dp(act, 4)) })
        val sim = Spinner(act)
        sim.adapter = ArrayAdapter(act, android.R.layout.simple_spinner_dropdown_item, arrayOf("Phone default", "SIM 1", "SIM 2"))
        sim.setSelection(Prefs.sim(act))
        sim.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { Prefs.setSim(act, pos) }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        box.addView(sim)

        val lo = Ui.button(act, "Logout", Color.WHITE, Ui.RED) { act.logout() }
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.topMargin = Ui.dp(act, 18)
        box.addView(lo, lp)
        box.addView(Ui.text(act, "ACTIVITY", 11f, Ui.MUT, true).also { it.setPadding(0, Ui.dp(act, 20), 0, Ui.dp(act, 4)) })
        log.text = AppLog.text()
        (log.parent as? ViewGroup)?.removeView(log)
        box.addView(log)
    }
}
