package com.teslahub.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.widget.*

/** Shared native components and visual tokens for the controller screens. */
object DriveUi {
    fun installTheme(a: Activity) {
        a.setTheme(if (colors(a).dark) R.style.TeslinkDark else R.style.TeslinkLight)
    }
    data class Colors(val dark: Boolean, val bg: Int, val card: Int, val text: Int, val muted: Int,
        val border: Int, val accent: Int, val good: Int, val secondary: Int, val warning: Int, val inactive: Int)
    fun dp(c: Context, n: Int) = (n * c.resources.displayMetrics.density + .5f).toInt()
    fun colors(c: Context): Colors {
        val mode = HubPreferences(c).theme
        val dark = mode == "dark" || mode == "system" && c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return if (dark) Colors(true, c.getColor(R.color.teslink_dark_background), c.getColor(R.color.teslink_dark_card),
            c.getColor(R.color.teslink_dark_text), c.getColor(R.color.teslink_dark_muted), c.getColor(R.color.teslink_dark_border),
            c.getColor(R.color.teslink_dark_action), c.getColor(R.color.teslink_dark_success), c.getColor(R.color.teslink_dark_surface),
            c.getColor(R.color.teslink_dark_warning), c.getColor(R.color.teslink_inactive))
        else Colors(false, c.getColor(R.color.teslink_light_background), c.getColor(R.color.teslink_light_card),
            c.getColor(R.color.teslink_light_text), c.getColor(R.color.teslink_light_muted), c.getColor(R.color.teslink_light_border),
            c.getColor(R.color.teslink_light_action), c.getColor(R.color.teslink_light_success), c.getColor(R.color.teslink_light_surface),
            c.getColor(R.color.teslink_light_warning), c.getColor(R.color.teslink_inactive))
    }
    fun round(c: Context, color: Int, radius: Int = 12, border: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(c, radius).toFloat()
        if (border != null) setStroke(dp(c, 1), border)
    }
    fun text(c: Context, value: String, size: Float = 15f, color: Int = colors(c).text, bold: Boolean = false) = TextView(c).apply {
        text = value; textSize = size; setTextColor(color)
        typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        setLineSpacing(dp(c, 2).toFloat(), 1f)
    }
    fun column(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    fun row(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
    fun gap(c: Context, parent: LinearLayout, height: Int = 12) { parent.addView(View(c), LinearLayout.LayoutParams(1, dp(c, height))) }
    fun card(c: Context, parent: LinearLayout): LinearLayout = column(c).apply {
        setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12))
        background = round(c, colors(c).card, border = colors(c).border)
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(c, 10) })
    }
    fun button(c: Context, label: String, primary: Boolean = false, action: () -> Unit): Button {
        return Button(c).apply {
            text = label; isAllCaps = false; textSize = 15f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            minHeight = dp(c, 48); minimumHeight = dp(c, 48)
            stateListAnimator = null; elevation = 0f
            buttonStyle(this, primary)
            setOnClickListener { action() }
        }
    }
    fun buttonStyle(button: Button, primary: Boolean, compact: Boolean = false) {
        val style = primary to compact
        if (button.tag == style) return
        button.tag = style
        val c = button.context
        val p = colors(c)
        button.setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(p.inactive, if (primary) Color.WHITE else p.text)))
        val ripple = RippleDrawable(ColorStateList.valueOf(if (p.dark) 0x22ffffff else 0x16000000),
            round(c, if (primary) p.accent else p.card, 9, if (primary) null else p.border), null)
        button.background = if (compact) InsetDrawable(ripple, 0, dp(c, 5), 0, dp(c, 5)) else ripple
        button.minWidth = dp(c, 64); button.minimumWidth = dp(c, 64)
        button.textSize = if (compact) 14f else 15f
        val horizontal = dp(c, if (compact) 10 else 16)
        button.setPadding(horizontal, dp(c, 8), horizontal, dp(c, 8))
    }
    fun toggle(c: Context, label: String, checked: Boolean, action: (Boolean) -> Unit) = Switch(c).apply {
        val p = colors(c)
        contentDescription = label; isChecked = checked; showText = false
        minHeight = dp(c, 48); minimumHeight = dp(c, 48); minimumWidth = dp(c, 48)
        switchMinWidth = dp(c, 38); splitTrack = false
        fun states(on: Int, off: Int, disabled: Int, width: Int, height: Int) = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), round(c, disabled, 20).apply { setSize(dp(c, width), dp(c, height)) })
            addState(intArrayOf(android.R.attr.state_checked), round(c, on, 20).apply { setSize(dp(c, width), dp(c, height)) })
            addState(intArrayOf(), round(c, off, 20).apply { setSize(dp(c, width), dp(c, height)) })
        }
        thumbTintList = null; trackTintList = null
        thumbDrawable = states(Color.WHITE, p.muted, p.inactive, 20, 20)
        trackDrawable = states(p.accent, p.border, p.secondary, 38, 20)
        setOnCheckedChangeListener { _, value -> action(value) }
    }
    fun setting(c: Context, parent: LinearLayout, title: String, detail: String, action: () -> Unit): LinearLayout {
        val row = row(c).apply {
            minimumHeight = dp(c, 76); setPadding(dp(c, 4), dp(c, 10), dp(c, 4), dp(c, 10))
            isClickable = true; isFocusable = true
            background = RippleDrawable(ColorStateList.valueOf(0x186f7f96), round(c, Color.TRANSPARENT, 12), null)
            setOnClickListener { action() }
        }
        val copy = column(c)
        copy.addView(text(c, title, 16f, bold = true))
        copy.addView(text(c, detail, 13f, colors(c).muted))
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(PremiumUi.icon(c, "chevron", colors(c).muted), LinearLayout.LayoutParams(dp(c, 20), dp(c, 20)))
        parent.addView(row, LinearLayout.LayoutParams(-1, -2)); return row
    }
    fun switchRow(c: Context, parent: LinearLayout, title: String, detail: String, checked: Boolean, change: (Boolean) -> Unit) {
        val row = row(c); val copy = column(c)
        copy.addView(text(c, title, 16f, bold = true)); copy.addView(text(c, detail, 13f, colors(c).muted))
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(toggle(c, title, checked, change)); row.setPadding(0, dp(c, 12), 0, dp(c, 12))
        parent.addView(row)
    }
    fun choose(a: Activity, title: String, choices: Array<String>, selected: Int, change: (Int) -> Unit) {
        AlertDialog.Builder(a)
            .setTitle(title).setSingleChoiceItems(choices, selected) { dialog, index -> change(index); dialog.dismiss() }
            .setNegativeButton("Cancel", null).show()
    }
}
