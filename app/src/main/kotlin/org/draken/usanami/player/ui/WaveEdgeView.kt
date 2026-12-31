package org.draken.usanami.player.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View

/**
 * Nami's wave-shaped bottom edge. The phase advances only from the player's own
 * playback position, driven by a Choreographer frame callback. It never runs an
 * independent timer: when playback is paused, buffering, in PiP, in the background
 * or with reduced motion enabled the wave freezes on the last frame.
 */
class WaveEdgeView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : View(context, attrs) {

	private val density = resources.displayMetrics.density
	private val amplitude = 8f * density
	private val baseY = 13f * density
	private val stepPx = 3f * density

	private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val backPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		style = Paint.Style.FILL
		alpha = 110
	}
	private val path = Path()
	private val backPath = Path()

	/** Supplies the current playback position in milliseconds. */
	var positionProvider: (() -> Long)? = null

	var fillColor: Int = Color.BLACK
		set(value) {
			if (field != value) {
				field = value
				fillPaint.color = value
				backPaint.color = value
				invalidate()
			}
		}

	private var active = false
	private var reducedMotion = false

	private val frameCallback = object : Choreographer.FrameCallback {
		override fun doFrame(frameTimeNanos: Long) {
			if (!active || reducedMotion) return
			invalidate()
			Choreographer.getInstance().postFrameCallback(this)
		}
	}

	fun setActive(active: Boolean) {
		if (this.active == active) return
		this.active = active
		if (active && !reducedMotion) {
			Choreographer.getInstance().postFrameCallback(frameCallback)
		} else {
			Choreographer.getInstance().removeFrameCallback(frameCallback)
			invalidate()
		}
	}

	fun setReducedMotion(enabled: Boolean) {
		if (reducedMotion == enabled) return
		reducedMotion = enabled
		if (enabled) {
			Choreographer.getInstance().removeFrameCallback(frameCallback)
			invalidate()
		} else if (active) {
			Choreographer.getInstance().postFrameCallback(frameCallback)
		}
	}

	/** Redraws once without starting the animation loop. */
	fun refresh() {
		invalidate()
	}

	override fun onAttachedToWindow() {
		super.onAttachedToWindow()
		if (active && !reducedMotion) {
			Choreographer.getInstance().postFrameCallback(frameCallback)
		}
	}

	override fun onDetachedFromWindow() {
		Choreographer.getInstance().removeFrameCallback(frameCallback)
		super.onDetachedFromWindow()
	}

	override fun onDraw(canvas: Canvas) {
		super.onDraw(canvas)
		val w = width.toFloat()
		val h = height.toFloat()
		if (w <= 0f || h <= 0f) return

		val positionMs = positionProvider?.invoke()?.coerceAtLeast(0L) ?: 0L
		val phase = (positionMs / 1000f) * PHASE_PER_SECOND

		buildPath(backPath, w, h, phase + 1.4f, amplitude * 0.55f, baseY + amplitude * 0.35f)
		canvas.drawPath(backPath, backPaint)
		buildPath(path, w, h, phase, amplitude, baseY)
		canvas.drawPath(path, fillPaint)
	}

	private fun buildPath(target: Path, w: Float, h: Float, phase: Float, amp: Float, base: Float) {
		target.reset()
		target.moveTo(0f, h)
		val steps = (w / stepPx).toInt().coerceAtLeast(8)
		for (i in 0..steps) {
			val x = w * i / steps
			val y = base + kotlin.math.sin(phase + (x / w) * WAVE_CYCLES * Math.PI).toFloat() * amp
			if (i == 0) target.lineTo(x, y) else target.lineTo(x, y)
		}
		target.lineTo(w, h)
		target.close()
	}

	private companion object {
		/** Radians of phase per second of playback: 0.55. */
		const val PHASE_PER_SECOND = 0.55f
		/** 4.4 half-wavelengths across the edge → 4.4π radians. */
		const val WAVE_CYCLES = 4.4f
	}
}
