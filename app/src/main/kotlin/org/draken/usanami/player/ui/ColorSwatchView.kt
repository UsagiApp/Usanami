package org.draken.usanami.player.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.appcompat.R as appcompatR
import org.draken.usanami.core.util.ext.getThemeColor

/**
 * Circular color swatch used by the subtitle customization sheet. Renders a check mark
 * when selected, and a diagonal slash for the transparent option.
 */
class ColorSwatchView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : View(context, attrs) {

	private val density = resources.displayMetrics.density
	private val accentColor = context.getThemeColor(appcompatR.attr.colorPrimary)
	private val subtleRing = 0x33FFFFFF
	private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
	private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.STROKE
		strokeCap = Paint.Cap.ROUND
		strokeJoin = Paint.Join.ROUND
	}
	private val checkPath = Path()

	var swatchColor: Int = Color.WHITE
		set(value) {
			field = value
			invalidate()
		}

	var checked: Boolean = false
		set(value) {
			if (field != value) {
				field = value
				invalidate()
			}
		}

	init {
		isClickable = true
		isFocusable = true
	}

	override fun onDraw(canvas: Canvas) {
		super.onDraw(canvas)
		val cx = width / 2f
		val cy = height / 2f
		val outer = minOf(cx, cy) - 2f * density
		val radius = outer - 4f * density
		if (radius <= 0f) return

		val transparent = Color.alpha(swatchColor) == 0
		if (transparent) {
			fillPaint.color = 0x33000000
			canvas.drawCircle(cx, cy, radius, fillPaint)
		} else {
			fillPaint.color = swatchColor
			canvas.drawCircle(cx, cy, radius, fillPaint)
		}

		ringPaint.strokeWidth = if (checked) 2.5f * density else 1.2f * density
		ringPaint.color = if (checked) accentColor else subtleRing
		canvas.drawCircle(cx, cy, radius + 1.5f * density, ringPaint)

		if (transparent) {
			ringPaint.strokeWidth = 2f * density
			ringPaint.color = 0xCCFFFFFF.toInt()
			val offset = radius * 0.62f
			canvas.drawLine(cx - offset, cy + offset, cx + offset, cy - offset, ringPaint)
			return
		}

		if (checked) {
			val luminance = (0.299f * Color.red(swatchColor) + 0.587f * Color.green(swatchColor) +
				0.114f * Color.blue(swatchColor)) / 255f
			checkPaint.color = if (luminance > 0.6f) Color.BLACK else Color.WHITE
			checkPaint.strokeWidth = 2.4f * density
			checkPath.reset()
			checkPath.moveTo(cx - radius * 0.42f, cy + radius * 0.02f)
			checkPath.lineTo(cx - radius * 0.1f, cy + radius * 0.32f)
			checkPath.lineTo(cx + radius * 0.45f, cy - radius * 0.3f)
			canvas.drawPath(checkPath, checkPaint)
		}
	}

	override fun performClick(): Boolean {
		super.performClick()
		return true
	}
}
