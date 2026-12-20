package com.teslahub.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.*

/** Paint selection is entirely local; no connection or service side effects. */
object VehicleAppearance {
    fun image(c: Context, surface: Int): ImageView = StudioImage(c, surface).apply {
        scaleType = ImageView.ScaleType.FIT_XY
        adjustViewBounds = true
    }

    /** Fade the dark photo edges into the host surface; the vehicle paint itself is untouched. */
    private class StudioImage(context: Context, private val surface: Int) : ImageView(context) {
        private val edge = Paint()
        private val blend = DriveUi.colors(context).dark
        private val fade = DriveUi.dp(context, 15).toFloat()
        private var gradients = emptyArray<Shader>()

        init {
            if (!blend) {
                background = DriveUi.round(context, context.getColor(R.color.teslink_dark_background), 12)
                clipToOutline = true
            }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w == 0 || h == 0 || !blend) return
            val clear = surface and 0x00FFFFFF
            gradients = arrayOf(
                LinearGradient(0f, 0f, fade, 0f, surface, clear, Shader.TileMode.CLAMP),
                LinearGradient(w - fade, 0f, w.toFloat(), 0f, clear, surface, Shader.TileMode.CLAMP),
                LinearGradient(0f, 0f, 0f, fade, surface, clear, Shader.TileMode.CLAMP),
                LinearGradient(0f, h - fade, 0f, h.toFloat(), clear, surface, Shader.TileMode.CLAMP)
            )
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (gradients.isEmpty()) return
            edge.shader = gradients[0]; canvas.drawRect(0f, 0f, fade, height.toFloat(), edge)
            edge.shader = gradients[1]; canvas.drawRect(width - fade, 0f, width.toFloat(), height.toFloat(), edge)
            edge.shader = gradients[2]; canvas.drawRect(0f, 0f, width.toFloat(), fade, edge)
            edge.shader = gradients[3]; canvas.drawRect(0f, height - fade, width.toFloat(), height.toFloat(), edge)
        }
    }

    /** Preserve photo proportions and give longer names / larger system fonts room to wrap. */
    fun showcase(c: Context, name: LinearLayout, image: ImageView, overlay: Boolean) = object : ViewGroup(c) {
        private var imageTop = 0

        init { addView(image); addView(name) }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val photoWidth = minOf(if (overlay) (width * .80f).toInt() else width, DriveUi.dp(c, 510))
            val photoHeight = (photoWidth * 358f / 720f).toInt()
            val nameWidth = if (overlay) (width * .48f).toInt() else width
            name.measure(MeasureSpec.makeMeasureSpec(nameWidth, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            image.measure(MeasureSpec.makeMeasureSpec(photoWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(photoHeight, MeasureSpec.EXACTLY))
            imageTop = if (overlay) (name.measuredHeight - DriveUi.dp(c, 42)).coerceAtLeast(0) else name.measuredHeight
            setMeasuredDimension(width, maxOf(name.measuredHeight, imageTop + photoHeight) + DriveUi.dp(c, 5))
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val imageLeft = if (overlay) width - image.measuredWidth else (width - image.measuredWidth) / 2
            image.layout(imageLeft, imageTop, imageLeft + image.measuredWidth, imageTop + image.measuredHeight)
            name.layout(0, 0, name.measuredWidth, name.measuredHeight)
        }
    }

    fun display(image: ImageView, paint: VehiclePaint, animate: Boolean = false) {
        if (image.tag == paint.key) return
        val next = image.context.assets.open(paint.asset).use { Drawable.createFromStream(it, paint.asset) }
        val previous = (image.drawable as? TransitionDrawable)?.let { it.getDrawable(it.numberOfLayers - 1) } ?: image.drawable
        if (animate && previous != null && next != null) {
            image.setImageDrawable(TransitionDrawable(arrayOf(previous, next)).apply {
                isCrossFadeEnabled = true
                startTransition(220)
            })
        } else image.setImageDrawable(next)
        image.tag = paint.key
        image.contentDescription = "Model 3 in ${paint.label}. Change vehicle appearance."
    }

    fun show(a: Activity, prefs: HubPreferences, changed: (VehiclePaint) -> Unit = {}) {
        val p = DriveUi.colors(a)
        val dialog = Dialog(a)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val sheet = DriveUi.column(a).apply {
            setPadding(DriveUi.dp(a, 20), DriveUi.dp(a, 12), DriveUi.dp(a, 20), DriveUi.dp(a, 20))
            background = DriveUi.round(a, p.card, 20, p.border)
        }
        sheet.addView(View(a).apply { background = DriveUi.round(a, p.inactive, 3) },
            LinearLayout.LayoutParams(DriveUi.dp(a, 36), DriveUi.dp(a, 4)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        DriveUi.gap(a, sheet, 14)
        sheet.addView(DriveUi.text(a, "Vehicle appearance", 23f, bold = true))
        DriveUi.gap(a, sheet, 12)
        val preview = image(a, p.card)
        val previewWidth = (a.resources.configuration.screenWidthDp - 40).coerceIn(200, 510)
        sheet.addView(preview, LinearLayout.LayoutParams(DriveUi.dp(a, previewWidth), DriveUi.dp(a, (previewWidth * 358f / 720f).toInt())).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        val label = DriveUi.text(a, "", 18f, bold = true).apply { gravity = Gravity.CENTER }
        sheet.addView(label, LinearLayout.LayoutParams(-1, -2))
        DriveUi.gap(a, sheet, 14)
        val swatches = mutableListOf<Pair<VehiclePaint, FrameLayout>>()
        fun render(animated: Boolean) {
            val selected = prefs.vehiclePaint
            display(preview, selected, animated)
            preview.contentDescription = "Model 3 in ${selected.label}"
            label.text = selected.label
            swatches.forEach { (paint, target) ->
                val isSelected = paint == selected
                target.isSelected = isSelected
                target.contentDescription = paint.label + if (isSelected) ", selected" else ""
                target.background = DriveUi.round(a, Color.TRANSPARENT, 50, if (isSelected) p.accent else p.border)
                target.getChildAt(1).visibility = if (isSelected) View.VISIBLE else View.INVISIBLE
            }
        }
        val columns = PremiumLayout(a.resources.configuration.screenWidthDp, a.resources.configuration.fontScale).paintColumns
        VehiclePaint.entries.chunked(columns).forEach { group ->
            val row = DriveUi.row(a).apply { gravity = Gravity.CENTER }
            group.forEach { paint ->
                val target = FrameLayout(a).apply {
                    isClickable = true; isFocusable = true
                    setOnClickListener {
                        prefs.vehiclePaint = paint
                        render(true)
                        changed(paint)
                    }
                }
                val disk = View(a).apply { background = DriveUi.round(a, paint.swatch, 50) }
                target.addView(disk, FrameLayout.LayoutParams(DriveUi.dp(a, 34), DriveUi.dp(a, 34), Gravity.CENTER))
                val checkColor = if (paint == VehiclePaint.PEARL_WHITE || paint == VehiclePaint.QUICKSILVER) Color.BLACK else Color.WHITE
                target.addView(PremiumUi.icon(a, "check", checkColor), FrameLayout.LayoutParams(DriveUi.dp(a, 20), DriveUi.dp(a, 20), Gravity.CENTER))
                row.addView(target, LinearLayout.LayoutParams(DriveUi.dp(a, 48), DriveUi.dp(a, 48)).apply { leftMargin = DriveUi.dp(a, 2); rightMargin = DriveUi.dp(a, 2) })
                swatches.add(paint to target)
            }
            sheet.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        DriveUi.gap(a, sheet, 16)
        sheet.addView(DriveUi.button(a, "Done", true) { dialog.dismiss() }, LinearLayout.LayoutParams(-1, -2))
        val scroll = ScrollView(a).apply { addView(sheet); isFillViewport = false }
        render(false)
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setGravity(Gravity.BOTTOM)
            setDimAmount(.6f)
            setLayout(-1, -2)
        }
        dialog.show()
        dialog.window?.setLayout(if (a.resources.configuration.screenWidthDp > 600) DriveUi.dp(a, 600) else -1, -2)
    }
}
