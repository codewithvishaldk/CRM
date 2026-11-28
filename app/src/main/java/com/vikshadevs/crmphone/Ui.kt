package com.vikshadevs.crmphone

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.util.concurrent.Executors

/** Background work helpers. */
object Bg {
    val pool = Executors.newFixedThreadPool(3)
    val events = Executors.newSingleThreadExecutor()      // call events keep their order
    val main = Handler(Looper.getMainLooper())
    fun ui(work: () -> Unit) { main.post(work) }
}

object Ui {
    val GREEN = Color.parseColor("#1E6B49")
    val GREEN_D = Color.parseColor("#165237")
    val GREEN_S = Color.parseColor("#E4F1E9")
    val BG = Color.parseColor("#F5F3EC")
    val INK = Color.parseColor("#1D2A23")
    val MUT = Color.parseColor("#69746D")
    val LINE = Color.parseColor("#E5E1D4")
    val GOLD = Color.parseColor("#D99A2B")
    val GOLD_S = Color.parseColor("#FBF0D8")
    val RED = Color.parseColor("#C6433A")
    val RED_S = Color.parseColor("#FBE8E6")
    val BLUE = Color.parseColor("#2F6FB5")
    val BLUE_S = Color.parseColor("#E6F0FA")
    val WHITE = Color.WHITE

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    fun shape(c: Context, fill: Int, radiusDp: Int, strokeColor: Int = 0, strokeDp: Int = 0): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(fill)
        g.cornerRadius = dp(c, radiusDp).toFloat()
        if (strokeDp > 0) g.setStroke(dp(c, strokeDp), strokeColor)
        return g
    }

    fun text(c: Context, s: String, sp: Float = 14f, color: Int = INK, bold: Boolean = false): TextView {
        val t = TextView(c)
        t.text = s
        t.textSize = sp
        t.setTextColor(color)
        if (bold) t.setTypeface(null, Typeface.BOLD)
        return t
    }

    fun pill(c: Context, s: String, fg: Int, bg: Int): TextView {
        val t = text(c, s, 11f, fg, true)
        t.setPadding(dp(c, 8), dp(c, 2), dp(c, 8), dp(c, 2))
        t.background = shape(c, bg, 20)
        return t
    }

    fun press(v: View) {
        v.setOnTouchListener { x, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> x.alpha = 0.72f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> x.alpha = 1f
            }
            false
        }
    }

    /** Flat rounded button. */
    fun button(c: Context, s: String, fill: Int = GREEN, fg: Int = WHITE, onClick: () -> Unit): TextView {
        val t = text(c, s, 15f, fg, true)
        t.gravity = android.view.Gravity.CENTER
        t.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12))
        t.background = shape(c, fill, 12, if (fill == WHITE) LINE else 0, if (fill == WHITE) 1 else 0)
        t.isClickable = true
        press(t)
        t.setOnClickListener { onClick() }
        return t
    }

    fun toast(c: Context, s: String) { Toast.makeText(c.applicationContext, s, Toast.LENGTH_LONG).show() }

    fun statusColor(status: String): Int = when (status.uppercase()) {
        "YET TO TALK" -> BLUE
        "POSITIVE", "CLOSE", "MAY BUY LATER" -> GREEN
        "CALL LATER" -> GOLD
        "DNP", "NATC" -> Color.parseColor("#8A6D3B")
        "DISQUALIFIED", "ALREADY CLOSED" -> RED
        else -> MUT
    }

    fun color(hex: String, fallback: Int): Int = try { Color.parseColor(hex) } catch (e: Exception) { fallback }

    fun secs(n: Int): String = if (n >= 60) "${n / 60}m ${n % 60}s" else "${n}s"

    fun clock(ms: Long): String {
        val s = (ms / 1000).toInt()
        return String.format("%02d:%02d", s / 60, s % 60)
    }
}

fun JSONObject.str(k: String): String { val v = optString(k, ""); return if (v == "null") "" else v }
