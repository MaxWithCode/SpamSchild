package de.spamschild

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Kleine Bausteine für den Retro-Pixel-Look: eckige Rahmen, Neon-Farben, Pixel-Schrift. */
class Px(private val ctx: Context) {

    companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        val BG = Color.parseColor("#0B0B1A")
        val PANEL = Color.parseColor("#15153A")
        val GREEN = Color.parseColor("#39FF14")
        val AMBER = Color.parseColor("#FFB000")
        val RED = Color.parseColor("#FF3860")
        val CYAN = Color.parseColor("#00E5FF")
        val TEXT = Color.parseColor("#E6E6FF")
        val DIM = Color.parseColor("#8A8AB8")
    }

    val font: Typeface = try {
        Typeface.createFromAsset(ctx.assets, "pixel.ttf")
    } catch (e: Exception) {
        Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun box(fill: Int, stroke: Int, widthDp: Int = 2): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(fill)
        d.setStroke(dp(widthDp), stroke)
        d.cornerRadius = 0f
        return d
    }

    fun label(text: String, sizeSp: Float = 9f, color: Int = TEXT): TextView {
        val tv = TextView(ctx)
        tv.text = text
        tv.textSize = sizeSp
        tv.setTextColor(color)
        tv.typeface = font
        tv.setLineSpacing(0f, 1.3f)
        tv.setPadding(0, dp(3), 0, dp(3))
        return tv
    }

    fun button(text: String, color: Int = GREEN, filled: Boolean = false, onClick: () -> Unit): TextView {
        val tv = TextView(ctx)
        tv.text = text
        tv.textSize = 9f
        tv.typeface = font
        tv.gravity = Gravity.CENTER
        tv.setPadding(dp(10), dp(12), dp(10), dp(12))
        val sl = StateListDrawable()
        sl.addState(intArrayOf(android.R.attr.state_pressed), box(color, color))
        sl.addState(intArrayOf(), box(if (filled) color else PANEL, color))
        tv.background = sl
        tv.setTextColor(
            ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()),
                intArrayOf(BG, if (filled) BG else color)
            )
        )
        tv.isClickable = true
        tv.setOnClickListener { onClick() }
        return tv
    }

    fun card(color: Int = GREEN): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.VERTICAL
        l.background = box(PANEL, color)
        l.setPadding(dp(10), dp(8), dp(10), dp(8))
        return l
    }

    fun input(hint: String, text: String = ""): EditText {
        val e = EditText(ctx)
        e.setText(text)
        e.hint = hint
        e.setHintTextColor(DIM)
        e.setTextColor(TEXT)
        e.typeface = font
        e.textSize = 9f
        e.background = box(BG, CYAN)
        e.setPadding(dp(10), dp(10), dp(10), dp(10))
        e.setSingleLine(true)
        return e
    }

    fun lp(topDp: Int = 8): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(MATCH, WRAP)
        p.topMargin = dp(topDp)
        return p
    }
}
