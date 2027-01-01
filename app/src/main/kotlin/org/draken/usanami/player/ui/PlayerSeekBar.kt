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
 * Nami seek bar: 6dp rounded track with a vertical rounded-pill handle. While the
 * horizontal seek gesture previews a target the track thickens to 12dp and the pill grows.
 */
class PlayerSeekBar @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : View(context, attrs) {

	private val density = resources.displayMetrics.density
	private val normalTrackHeight = 6f * density
	private val previewTrackHeight = 12f * density
	private val normalHandleWidth = 5f * density
	private val previewHandleWidth = 7f * density
	private val normalHandleHeight = 22f * density
	private val previewHandleHeight = 30f * density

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
		// The pill's own half width is the only inset: 0 travels edge to edge, 1
		// lands the pill flush against the track's right end.
		val pillHalf = if (showHandle) handleHalfWidth() else 0f
		val startInset = pillHalf
		val usable = if (showHandle) (w - pillHalf * 2f).coerceAtLeast(1f) else w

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
			drawPillHandle(canvas, activeRight, cy)
		}
	}

	private fun drawPillHandle(canvas: Canvas, cx: Float, cy: Float) {
		val halfW = (if (previewActive) previewHandleWidth else normalHandleWidth) / 2f
		val halfH = (if (previewActive) previewHandleHeight else normalHandleHeight) / 2f
		canvas.drawRoundRect(
			cx - halfW,
			cy - halfH,
			cx + halfW,
			cy + halfH,
			halfW,
			halfW,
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

	private fun handleHalfWidth(): Float =
		(if (previewActive) previewHandleWidth else normalHandleWidth) / 2f

	private fun updateFromTouch(x: Float) {
		val pillHalf = if (showHandle) handleHalfWidth() else 0f
		val usable = (width - pillHalf * 2f).coerceAtLeast(1f)
		val fraction = ((x - pillHalf) / usable).coerceIn(0f, 1f)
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
