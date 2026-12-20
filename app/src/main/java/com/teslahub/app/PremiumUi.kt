package com.teslahub.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** Presentation-only components. All service decisions remain in their existing controllers. */
object PremiumUi {
    enum class Tab(val title: String, val icon: String) {
        HOME("Home", "home"), SETTINGS("Settings", "settings"), DIAGNOSTICS("Diagnostics", "pulse")
    }

    class Shell(val body: LinearLayout, private val scroll: ScrollView, private val navigation: LinearLayout,
                private val activity: Activity, private val onTab: (Tab) -> Unit) {
        fun show(page: LinearLayout, tab: Tab) {
            body.removeAllViews()
            (page.parent as? android.view.ViewGroup)?.removeView(page)
            val pageWidth = if (activity.resources.configuration.screenWidthDp > 700) DriveUi.dp(activity, 660) else -1
            body.addView(page, LinearLayout.LayoutParams(pageWidth, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
            navigation.removeAllViews()
            populateNav(activity, navigation, tab, onTab)
            scroll.scrollTo(0, 0)
        }
    }

    fun shell(a: Activity, onTab: (Tab) -> Unit): Shell {
        val p = DriveUi.colors(a)
        a.window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(p.bg))
        WindowCompat.setDecorFitsSystemWindows(a.window, false)
        a.window.statusBarColor = Color.TRANSPARENT
        a.window.navigationBarColor = Color.TRANSPARENT
        WindowCompat.getInsetsController(a.window, a.window.decorView).apply {
            isAppearanceLightStatusBars = !p.dark
            isAppearanceLightNavigationBars = !p.dark
        }
        val root = DriveUi.column(a).apply { setBackgroundColor(p.bg) }
        val scroll = ScrollView(a).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }
        val body = DriveUi.column(a)
        scroll.addView(body, FrameLayout.LayoutParams(-1, -2))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(View(a).apply { setBackgroundColor(p.border) }, LinearLayout.LayoutParams(-1, DriveUi.dp(a, 1)))
        val nav = DriveUi.row(a).apply { setBackgroundColor(p.bg); gravity = Gravity.CENTER }
        root.addView(nav, LinearLayout.LayoutParams(-1, -2))
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val edge = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(edge.left, edge.top, edge.right, edge.bottom)
            insets
        }
        a.setContentView(root)
        ViewCompat.requestApplyInsets(root)
        return Shell(body, scroll, nav, a, onTab)
    }

    fun page(c: Context) = DriveUi.column(c).apply {
        val pad = DriveUi.dp(c, if (c.resources.configuration.screenWidthDp >= 600) 26 else 15)
        setPadding(pad, DriveUi.dp(c, 12), pad, DriveUi.dp(c, 18))
    }

    fun goToMain(a: Activity, tab: Tab) {
        a.startActivity(Intent(a, MainActivity::class.java).putExtra("screen_tab", tab.name)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        a.finish()
    }

    private fun populateNav(c: Context, nav: LinearLayout, selected: Tab, onTab: (Tab) -> Unit) {
        val p = DriveUi.colors(c)
        Tab.entries.forEach { tab ->
            val active = tab == selected
            val item = DriveUi.column(c).apply {
                gravity = Gravity.CENTER
                minimumHeight = DriveUi.dp(c, 60)
                setPadding(DriveUi.dp(c, 3), DriveUi.dp(c, 7), DriveUi.dp(c, 3), DriveUi.dp(c, 5))
                isClickable = true
                isFocusable = true
                isSelected = active
                contentDescription = tab.title + if (active) ", selected" else ""
                background = RippleDrawable(ColorStateList.valueOf(0x20FFFFFF), DriveUi.round(c, Color.TRANSPARENT, 8), null)
                setOnClickListener { onTab(tab) }
            }
            item.addView(icon(c, tab.icon, if (active) p.accent else p.muted), LinearLayout.LayoutParams(DriveUi.dp(c, 23), DriveUi.dp(c, 23)))
            item.addView(DriveUi.text(c, tab.title, 12f, if (active) p.text else p.muted, active).apply {
                gravity = Gravity.CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(-1, -2))
            DriveUi.gap(c, item, 3)
            item.addView(View(c).apply { background = DriveUi.round(c, if (active) p.accent else Color.TRANSPARENT, 2) },
                LinearLayout.LayoutParams(DriveUi.dp(c, 30), DriveUi.dp(c, 2)))
            nav.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    fun divider(c: Context, parent: LinearLayout) {
        parent.addView(View(c).apply { setBackgroundColor(DriveUi.colors(c).border) },
            LinearLayout.LayoutParams(-1, DriveUi.dp(c, 1)).apply { topMargin = DriveUi.dp(c, 5); bottomMargin = DriveUi.dp(c, 2) })
    }

    fun icon(c: Context, name: String, color: Int = DriveUi.colors(c).text) = OutlineIcon(c, name, color).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun iconButton(c: Context, name: String, description: String, action: () -> Unit) =
        FrameLayout(c).apply {
            minimumHeight = DriveUi.dp(c, 48); minimumWidth = DriveUi.dp(c, 48)
            val art = icon(c, name)
            addView(art, FrameLayout.LayoutParams(DriveUi.dp(c, 23), DriveUi.dp(c, 23), Gravity.CENTER))
            contentDescription = description; isClickable = true; isFocusable = true
            background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), DriveUi.round(c, Color.TRANSPARENT, 10), null)
            setOnClickListener { action() }
        }

    fun title(c: Context, parent: LinearLayout, value: String, back: (() -> Unit)? = null) {
        val row = DriveUi.row(c)
        if (back != null) row.addView(iconButton(c, "back", "Back", back), LinearLayout.LayoutParams(DriveUi.dp(c, 48), DriveUi.dp(c, 48)))
        row.addView(DriveUi.text(c, value, 26f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        parent.addView(row)
        DriveUi.gap(c, parent, 12)
    }

    fun controlHeader(c: Context, card: LinearLayout, name: String, glyph: String,
                      action: (() -> Unit)? = null): Pair<LinearLayout, TextView> {
        val row = DriveUi.row(c)
        row.addView(icon(c, glyph), LinearLayout.LayoutParams(DriveUi.dp(c, 28), DriveUi.dp(c, 28)))
        row.addView(View(c).apply { setBackgroundColor(DriveUi.colors(c).border) },
            LinearLayout.LayoutParams(DriveUi.dp(c, 1), DriveUi.dp(c, 27)).apply {
                marginStart = DriveUi.dp(c, 9); marginEnd = DriveUi.dp(c, 9)
            })
        val labels = DriveUi.column(c)
        labels.addView(DriveUi.text(c, name, 15f, bold = true))
        val status = DriveUi.text(c, "", 13f, DriveUi.colors(c).muted)
        labels.addView(status)
        row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(row, LinearLayout.LayoutParams(-1, -2))
        if (action != null) row.addView(iconButton(c, "chevron", "$name settings", action), LinearLayout.LayoutParams(DriveUi.dp(c, 48), DriveUi.dp(c, 48)))
        return row to status
    }

    fun available(button: Button, enabled: Boolean) { button.isEnabled = enabled; button.alpha = if (enabled) 1f else .55f }

    fun statusColor(c: Context, tone: StatusTone): Int = DriveUi.colors(c).let { p ->
        when (tone) { StatusTone.ACTIVE -> p.good; StatusTone.WAITING -> p.warning; StatusTone.INACTIVE -> p.muted; StatusTone.ERROR -> p.accent }
    }

    fun status(view: TextView, text: String, tone: StatusTone) {
        view.text = text
        view.setTextColor(statusColor(view.context, tone))
    }
}

enum class StatusTone { ACTIVE, WAITING, INACTIVE, ERROR }

/** Resolution-independent outline icons drawn as native vectors; no extra font or dependency. */
class OutlineIcon(context: Context, var glyph: String, var tint: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.65f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = minOf(width, height) / 24f
        canvas.save()
        canvas.translate((width - scale * 24f) / 2f, (height - scale * 24f) / 2f)
        canvas.scale(scale, scale)
        paint.color = tint
        fun line(vararg points: Float) {
            val path = Path().apply { moveTo(points[0], points[1]); for (i in 2 until points.size step 2) lineTo(points[i], points[i+1]) }
            canvas.drawPath(path, paint)
        }
        fun rect(l: Float, t: Float, r: Float, b: Float, radius: Float) = canvas.drawRoundRect(l,t,r,b,radius,radius,paint)
        fun circle(x: Float, y: Float, r: Float) = canvas.drawCircle(x,y,r,paint)
        when(glyph) {
            "home" -> { line(3f,10f,12f,2.7f,21f,10f,21f,21f,15f,21f,15f,14f,9f,14f,9f,21f,3f,21f,3f,10f) }
            "settings" -> {
                val path = Path()
                for (i in 0 until 40) {
                    val angle = (i * Math.PI / 20) - Math.PI / 2
                    val radius = if (i % 5 in 1..3) 10f else 8f
                    val x = 12f + (kotlin.math.cos(angle)*radius).toFloat()
                    val y = 12f + (kotlin.math.sin(angle)*radius).toFloat()
                    if (i == 0) path.moveTo(x,y) else path.lineTo(x,y)
                }
                path.close(); canvas.drawPath(path,paint); circle(12f,12f,3.8f)
            }
            "pulse" -> line(2f,12f,6f,12f,9f,4f,13f,20f,16f,10f,18f,12f,22f,12f)
            "wifi" -> {
                canvas.drawArc(1f,5f,23f,28f,225f,90f,false,paint)
                canvas.drawArc(5f,10f,19f,24f,225f,90f,false,paint)
                canvas.drawArc(9f,15f,15f,21f,225f,90f,false,paint)
                paint.style=Paint.Style.FILL; circle(12f,20f,1.3f); paint.style=Paint.Style.STROKE
            }
            "phone" -> { rect(6f,2f,18f,22f,2f); line(10f,19f,14f,19f) }
            "display" -> { rect(2f,4f,22f,17f,2.4f); line(8f,21f,16f,21f) }
            "link" -> { canvas.rotate(-45f,12f,12f); rect(1.5f,8f,11.5f,16f,4f); rect(12.5f,8f,22.5f,16f,4f); line(7f,12f,17f,12f) }
            "help" -> { circle(12f,12f,10f); canvas.drawArc(8.5f,6f,15.5f,13f,180f,235f,false,paint); line(12f,13f,12f,15f); circle(12f,18f,.6f) }
            "chevron" -> line(9f,6f,15f,12f,9f,18f)
            "back" -> line(15f,5f,8f,12f,15f,19f)
            "check" -> line(5f,12f,10f,17f,20f,7f)
            "pause" -> { circle(12f,12f,9f); line(10f,8f,10f,16f); line(14f,8f,14f,16f) }
            "dot" -> { paint.style=Paint.Style.FILL; circle(12f,12f,5f); paint.style=Paint.Style.STROKE }
            "car" -> { line(3f,11f,5f,5f,19f,5f,21f,11f); rect(2f,11f,22f,19f,2f); line(5f,19f,5f,21f); line(19f,19f,19f,21f); line(5f,15f,8f,15f); line(16f,15f,19f,15f) }
        }
        canvas.restore()
    }
}
