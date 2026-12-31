package org.draken.usanami.player.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import org.draken.usanami.core.util.ext.getThemeColor
import androidx.appcompat.R as appcompatR
import com.google.android.material.R as materialR

/**
 * Nami seek bar: 6dp rounded track, teardrop primary handle. While the horizontal
 * seek gesture previews a target the track thickens to 12dp and the drop grows.
 */
class PlayerSeekBar @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : View(context, attrs) {

	private val density = resources.displayMetrics.density
	private val normalTrackHeight = 6f * density
	private val previewTrackHeight = 12f * density
	private val normalHandleRadius = 7.5f * density
	private val previewHandleRadius = 10.5f * density
	private val handleWidth = 22f * density
	private val handleHalf = handleWidth / 2f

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
	private val handlePath = Path()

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

	var showHandle: Boolean = true
		set(value) {
			if (field != value) {
				field = value
				invalidate()
			}
		}

	var previewActive: Boolean = false
		private set

	var onSeekStart: (() -> Unit)? = null
	var onSeekProgress: ((Float) -> Unit)? = null
	var onSeekEnd: ((Float) -> Unit)? = null

	private var dragging = false

	fun setSeekPreviewActive(active: Boolean) {
		if (previewActive == active) return
		previewActive = active
		invalidate()
	}

	override fun onDraw(canvas: Canvas) {
		super.onDraw(canvas)
		val w = width.toFloat()
		if (w <= 0f) return
		val cy = height / 2f
		val trackHalf = (if (previewActive) previewTrackHeight else normalTrackHeight) / 2f
		val top = cy - trackHalf
		val bottom = cy + trackHalf
		val startInset = if (showHandle) handleHalf else 0f
		val usable = if (showHandle) (w - handleWidth).coerceAtLeast(1f) else w

		trackPaint.color = inactiveColor
		canvas.drawRoundRect(0f, top, w, bottom, trackHalf, trackHalf, trackPaint)

		if (bufferedProgress > 0f) {
			val bufferedRight = startInset + bufferedProgress * usable
			trackPaint.color = bufferedColor
			canvas.drawRoundRect(0f, top, bufferedRight, bottom, trackHalf, trackHalf, trackPaint)
		}

		val activeRight = startInset + progress * usable
		trackPaint.color = activeColor
		canvas.drawRoundRect(0f, top, activeRight, bottom, trackHalf, trackHalf, trackPaint)

		if (showHandle) {
			drawTeardrop(canvas, activeRight, cy)
		}
	}

	private fun drawTeardrop(canvas: Canvas, cx: Float, cy: Float) {
		val r = if (previewActive) previewHandleRadius else normalHandleRadius
		val bulbCy = cy - r * 0.35f
		val tipY = cy + r * 1.25f
		handlePath.reset()
		handlePath.addCircle(cx, bulbCy, r, Path.Direction.CW)
		handlePath.moveTo(cx, tipY)
		handlePath.lineTo(cx - r * 0.6f, bulbCy + r * 0.5f)
		handlePath.lineTo(cx + r * 0.6f, bulbCy + r * 0.5f)
		handlePath.close()
		canvas.drawPath(handlePath, handlePaint)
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
		val usable = if (showHandle) (width - handleWidth).coerceAtLeast(1f) else width.toFloat().coerceAtLeast(1f)
		val startInset = if (showHandle) handleHalf else 0f
		val fraction = ((x - startInset) / usable).coerceIn(0f, 1f)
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
