package org.draken.usanami.player.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import org.draken.usanami.core.util.ext.getThemeColor
import androidx.appcompat.R as appcompatR
import com.google.android.material.R as materialR

/**
 * Material 3 style seek bar: 8dp rounded track, brighter buffered segment,
 * primary played segment, 5x22dp handle. 48dp tall touch area.
 */
class PlayerSeekBar @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : View(context, attrs) {

	private val density = resources.displayMetrics.density
	private val trackHeight = 8f * density
	private val handleWidth = 5f * density
	private val handleHeight = 22f * density
	private val handleHalf = handleWidth / 2f
	private val trackHalf = trackHeight / 2f

	private val activeColor = context.getThemeColor(appcompatR.attr.colorPrimary)
	private val inactiveColor = context.getThemeColor(materialR.attr.colorSurfaceContainerHighest)
	private val bufferedColor = withAlpha(
		context.getThemeColor(materialR.attr.colorOnSurface),
		0.32f,
	)

	private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.FILL
		color = activeColor
	}

	var progress: Float = 0f
		set(value) {
			val coerced = value.coerceIn(0f, 1f)
			if (field != coerced) {
				field = coerced
				invalidate()
			}
		}

	var bufferedProgress: Float = 0f
		set(value) {
			val coerced = value.coerceIn(0f, 1f)
			if (field != coerced) {
				field = coerced
				invalidate()
			}
		}

	var onSeekStart: (() -> Unit)? = null
	var onSeekProgress: ((Float) -> Unit)? = null
	var onSeekEnd: ((Float) -> Unit)? = null

	private var dragging = false

	override fun onDraw(canvas: Canvas) {
		super.onDraw(canvas)
		val w = width.toFloat()
		if (w <= 0f) return
		val cy = height / 2f
		val top = cy - trackHalf
		val bottom = cy + trackHalf
		val usable = (w - handleWidth).coerceAtLeast(1f)

		// Inactive track
		trackPaint.color = inactiveColor
		canvas.drawRoundRect(0f, top, w, bottom, trackHalf, trackHalf, trackPaint)

		// Buffered segment
		if (bufferedProgress > 0f) {
			val bufferedRight = handleHalf + bufferedProgress * usable
			trackPaint.color = bufferedColor
			canvas.drawRoundRect(0f, top, bufferedRight, bottom, trackHalf, trackHalf, trackPaint)
		}

		// Played segment
		val activeRight = handleHalf + progress * usable
		trackPaint.color = activeColor
		canvas.drawRoundRect(0f, top, activeRight, bottom, trackHalf, trackHalf, trackPaint)

		// Handle
		val cx = handleHalf + progress * usable
		canvas.drawRoundRect(
			cx - handleHalf,
			cy - handleHeight / 2f,
			cx + handleHalf,
			cy + handleHeight / 2f,
			handleHalf,
			handleHalf,
			handlePaint,
		)
	}

	override fun onTouchEvent(event: MotionEvent): Boolean {
		if (!isEnabled) return false
		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				dragging = true
				parent?.requestDisallowInterceptTouchEvent(true)
				onSeekStart?.invoke()
				updateFromTouch(event.x)
				return true
			}
			MotionEvent.ACTION_MOVE -> {
				if (dragging) {
					updateFromTouch(event.x)
					return true
				}
			}
			MotionEvent.ACTION_UP -> {
				if (dragging) {
					dragging = false
					updateFromTouch(event.x)
					parent?.requestDisallowInterceptTouchEvent(false)
					onSeekEnd?.invoke(progress)
					performClick()
					return true
				}
			}
			MotionEvent.ACTION_CANCEL -> {
				if (dragging) {
					dragging = false
					parent?.requestDisallowInterceptTouchEvent(false)
					onSeekProgress?.invoke(progress)
				}
			}
		}
		return super.onTouchEvent(event)
	}

	override fun performClick(): Boolean {
		super.performClick()
		return true
	}

	private fun updateFromTouch(x: Float) {
		val usable = (width - handleWidth).coerceAtLeast(1f)
		val fraction = ((x - handleHalf) / usable).coerceIn(0f, 1f)
		progress = fraction
		onSeekProgress?.invoke(fraction)
	}

	private fun withAlpha(color: Int, factor: Float): Int = Color.argb(
		(255 * factor).toInt().coerceIn(0, 255),
		Color.red(color),
		Color.green(color),
		Color.blue(color),
	)
}
