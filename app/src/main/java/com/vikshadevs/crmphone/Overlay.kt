package com.vikshadevs.crmphone

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class Card(val name: String, val phone: String, val badge: String, val tone: String, val lines: List<String>)

/** The Truecaller-style popup drawn over the call screen while a customer is calling. */
object Overlay {
    private val main = Handler(Looper.getMainLooper())
    private var view: View? = null

    fun canDraw(c: Context): Boolean = Settings.canDrawOverlays(c)

    private fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    private fun toneColor(t: String): Int = when (t) {
        "lead" -> Color.parseColor("#3B82F6")
        "ok" -> Color.parseColor("#10B981")
        "warn" -> Color.parseColor("#EF4444")
        "new" -> Color.parseColor("#F59E0B")
        else -> Color.parseColor("#6B7280")
    }

    private fun round(color: Int, r: Float): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = r
        return g
    }

    private fun text(c: Context, s: String, sp: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(c)
        t.text = s
        t.textSize = sp
        t.setTextColor(color)
        if (bold) t.setTypeface(null, Typeface.BOLD)
        return t
    }

    private fun build(c: Context, card: Card): View {
        val wrap = FrameLayout(c)
        wrap.setPadding(dp(c, 12), 0, dp(c, 12), 0)

        val box = LinearLayout(c)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14))
        box.background = round(Color.parseColor("#F2161B26"), dp(c, 18).toFloat())

        val head = LinearLayout(c)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val title = text(c, if (card.name.isNotBlank()) card.name else card.phone, 20f, Color.WHITE, true)
        head.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val x = text(c, "\u2715", 20f, Color.parseColor("#9CA3AF"))
        x.setPadding(dp(c, 14), dp(c, 4), dp(c, 4), dp(c, 4))
        x.setOnClickListener { hideNow(c) }
        head.addView(x)
        box.addView(head)

        if (card.name.isNotBlank()) box.addView(text(c, card.phone, 14f, Color.parseColor("#9CA3AF")))

        val badge = text(c, card.badge, 12f, Color.WHITE, true)
        badge.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4))
        badge.background = round(toneColor(card.tone), dp(c, 20).toFloat())
        val blp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        blp.topMargin = dp(c, 8)
        box.addView(badge, blp)

        for (l in card.lines) {
            val t = text(c, l, 13f, Color.parseColor("#E5E7EB"))
            t.maxLines = 3
            t.setPadding(0, dp(c, 5), 0, 0)
            box.addView(t)
        }

        val open = text(c, "Open CRM", 13f, Color.parseColor("#93C5FD"), true)
        open.setPadding(0, dp(c, 12), 0, 0)
        open.setOnClickListener {
            try {
                val i = Intent(Intent.ACTION_VIEW, Uri.parse(Prefs.base(c))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                c.startActivity(i)
            } catch (e: Exception) { }
        }
        box.addView(open)

        wrap.addView(box, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        return wrap
    }

    fun show(ctx: Context, card: Card) {
        main.post {
            val c = ctx.applicationContext
            if (!canDraw(c)) return@post
            hideNow(c)
            try {
                val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val v = build(c, card)
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT
                )
                lp.gravity = Gravity.TOP
                lp.y = dp(c, 56)
                wm.addView(v, lp)
                view = v
            } catch (e: Exception) {
                AppLog.add("popup failed: ${e.message}")
            }
        }
    }

    fun hide(ctx: Context) {
        main.post { hideNow(ctx.applicationContext) }
    }

    private fun hideNow(c: Context) {
        val v = view ?: return
        view = null
        try {
            (c.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v)
        } catch (e: Exception) { }
    }
}
