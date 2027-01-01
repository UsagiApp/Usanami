package org.draken.usanami.player.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.hypot

/**
 * YouTube-style ambient backdrop.
 *
 * A tiny frame sample is blended into the running frame with a small per-sample weight,
 * so colours drift toward the scene over several seconds and never snap or flicker.
 * The running frame is then downscaled once more into a bloom buffer and stretched
 * over the whole view — two bilinear passes read as a heavy bloom rather than a
 * grainy upscale — and the glow is faded out toward the screen edges.
 */
class AmbientBackgroundView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : View(context, attrs) {

	private val framePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
		colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(SATURATION) })
	}
	private val bloomPaint = Paint(Paint.FILTER_BITMAP_FLAG)
	private val smoothPaint = Paint(Paint.FILTER_BITMAP_FLAG)
	private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val srcRect = Rect()
	private val dstRect = RectF()
	private val sampleDst = Rect(0, 0, SAMPLE_WIDTH, SAMPLE_HEIGHT)
	private val bloomDst = Rect(0, 0, BLOOM_WIDTH, BLOOM_HEIGHT)

	private val current = Bitmap.createBitmap(SAMPLE_WIDTH, SAMPLE_HEIGHT, Bitmap.Config.ARGB_8888)
	private val bloom = Bitmap.createBitmap(BLOOM_WIDTH, BLOOM_HEIGHT, Bitmap.Config.ARGB_8888)
	private val sampleCanvas = Canvas(current)
	private val bloomCanvas = Canvas(bloom)
	private var hasFrame = false

	init {
		setWillNotDraw(false)
	}

	/** Feeds a new sample. The sample is copied, so the caller may reuse its bitmap. */
	fun submitFrame(sample: Bitmap) {
		if (sample.width <= 0 || sample.height <= 0) return
		// Exponential drift: each sample moves the running frame SMOOTH_ALPHA/255
		// of the way toward it. With 200 ms samples that is a ~4 s time constant,
		// so the colour glides instead of jumping.
		smoothPaint.alpha = if (hasFrame) SMOOTH_ALPHA else 255
		sampleCanvas.drawBitmap(sample, null, sampleDst, smoothPaint)
		// Second downscale pass: 32x18 -> 16x9. Stretching this to the screen
		// gives the soft bloom instead of visible texel blocks.
		bloomPaint.alpha = 255
		bloomCanvas.drawBitmap(current, null, bloomDst, bloomPaint)
		hasFrame = true
		invalidate()
	}

	fun clearFrame() {
		hasFrame = false
		current.eraseColor(0)
		invalidate()
	}

	override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
		super.onSizeChanged(w, h, oldw, oldh)
		buildEdgeShader(w, h)
	}

	/** Darkens the outer corners so the glow dies into the bezel instead of a hard edge. */
	private fun buildEdgeShader(w: Int, h: Int) {
		if (w <= 0 || h <= 0) return
		val radius = hypot(w.toFloat(), h.toFloat()) / 2f
		edgePaint.shader = RadialGradient(
			w / 2f,
			h / 2f,
			radius,
			intArrayOf(0x00000000, 0x00000000, 0xD2000000.toInt()),
			floatArrayOf(0f, 0.5f, 1f),
			Shader.TileMode.CLAMP,
		)
	}

	override fun onDraw(canvas: Canvas) {
		val viewWidth = width.toFloat()
		val viewHeight = height.toFloat()
		if (!hasFrame || viewWidth <= 0f || viewHeight <= 0f) return

		// Center-crop the bloom buffer to the view aspect.
		val viewAspect = viewWidth / viewHeight
		val bmpAspect = bloom.width.toFloat() / bloom.height.toFloat()
		if (bmpAspect > viewAspect) {
			val cropWidth = (bloom.height * viewAspect).toInt().coerceIn(1, bloom.width)
			val left = (bloom.width - cropWidth) / 2
			srcRect.set(left, 0, left + cropWidth, bloom.height)
		} else {
			val cropHeight = (bloom.width / viewAspect).toInt().coerceIn(1, bloom.height)
			val top = (bloom.height - cropHeight) / 2
			srcRect.set(0, top, bloom.width, top + cropHeight)
		}
		dstRect.set(0f, 0f, viewWidth, viewHeight)
		framePaint.alpha = (DIM_ALPHA * 255f).toInt().coerceIn(0, 255)
		canvas.drawBitmap(bloom, srcRect, dstRect, framePaint)
		canvas.drawRect(0f, 0f, viewWidth, viewHeight, edgePaint)
	}

	companion object {
		const val SAMPLE_WIDTH = 32
		const val SAMPLE_HEIGHT = 18
		private const val BLOOM_WIDTH = 16
		private const val BLOOM_HEIGHT = 9
		/** Per-sample blend weight at a 200 ms sample rate: ~4 s colour glide. */
		private const val SMOOTH_ALPHA = 12
		private const val SATURATION = 1.25f
		private const val DIM_ALPHA = 0.9f
	}
}
