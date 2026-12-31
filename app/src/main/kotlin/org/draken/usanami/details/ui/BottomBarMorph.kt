package org.draken.usanami.details.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.core.view.updateLayoutParams
import com.google.android.material.card.MaterialCardView
import kotlin.math.roundToInt

/**
 * Morphs the floating bottom bar into a docked sheet-like surface while the user
 * drags it up: the bottom corners turn square, the bar docks to the screen edges
 * and it zooms in. Releasing without enough distance restores the floating pill.
 */
class BottomBarMorph(
	private val container: ViewGroup,
	private val card: MaterialCardView,
	private val onOpen: () -> Unit,
) {
	private val density = container.resources.displayMetrics.density
	private val floatingRadius = 32f * density
	private val dockGap = 8f * density

	private var captured = false
	private var startMarginStart = 0
	private var startMarginEnd = 0
	private var startMarginBottom = 0
	private var morphFraction = 0f
	private var morphAnimator: ValueAnimator? = null

	private val decelerate = DecelerateInterpolator(1.6f)

	init {
		applyMorph(0f)
	}

	fun onDragStart() {
		cancelMorphAnimator()
		if (!captured) {
			container.updateLayoutParams<ViewGroup.MarginLayoutParams> {
				startMarginStart = marginStart
				startMarginEnd = marginEnd
				startMarginBottom = bottomMargin
			}
			captured = true
		}
		container.animate().cancel()
		container.pivotX = container.width / 2f
		container.pivotY = container.height.toFloat()
		container.alpha = 1f
		container.translationY = 0f
		animateMorphTo(1f, 140)
	}

	fun onDrag(progress: Float) {
		// Keep the bar edge-to-edge while dragging; the zoom plays as it hands off
		// to the sheet so the buttons are never pushed off screen mid-gesture.
	}

	fun onDragEnd(triggered: Boolean) {
		if (triggered) {
			// Zoom into the sheet while it opens, then restore the bar under it.
			container.animate()
				.translationY(-container.height * 0.35f)
				.scaleX(1.22f)
				.scaleY(1.22f)
				.alpha(0f)
				.setDuration(220)
				.setInterpolator(decelerate)
				.setListener(object : AnimatorListenerAdapter() {
					override fun onAnimationEnd(animation: Animator) {
						resetInstant()
					}
				})
				.start()
			onOpen()
		} else {
			container.animate()
				.translationY(0f)
				.scaleX(1f)
				.scaleY(1f)
				.alpha(1f)
				.setDuration(160)
				.setInterpolator(decelerate)
				.start()
			animateMorphTo(0f, 180)
		}
	}

	/** Restores the floating pill immediately (e.g. when the sheet is dismissed). */
	fun resetInstant() {
		cancelMorphAnimator()
		container.animate().cancel()
		container.translationY = 0f
		container.scaleX = 1f
		container.scaleY = 1f
		container.alpha = 1f
		applyMorph(0f)
	}

	private fun animateMorphTo(target: Float, duration: Long) {
		cancelMorphAnimator()
		val animator = ValueAnimator.ofFloat(morphFraction, target)
		animator.duration = duration
		animator.interpolator = if (target > morphFraction) decelerate else LinearInterpolator()
		animator.addUpdateListener { applyMorph(it.animatedValue as Float) }
		morphAnimator = animator
		animator.start()
	}

	private fun cancelMorphAnimator() {
		morphAnimator?.cancel()
		morphAnimator = null
	}

	private fun applyMorph(fraction: Float) {
		morphFraction = fraction.coerceIn(0f, 1f)
		val f = morphFraction
		// Bottom corners square off first, the top corners follow slightly later.
		val bottomRadius = lerp(floatingRadius, 0f, (f / 0.55f).coerceIn(0f, 1f))
		val topRadius = lerp(floatingRadius, 0f, ((f - 0.45f) / 0.55f).coerceIn(0f, 1f))
		val model = card.shapeAppearanceModel.toBuilder()
			.setTopLeftCornerSize(topRadius)
			.setTopRightCornerSize(topRadius)
			.setBottomLeftCornerSize(bottomRadius)
			.setBottomRightCornerSize(bottomRadius)
			.build()
		card.shapeAppearanceModel = model

		if (captured) {
			container.updateLayoutParams<ViewGroup.MarginLayoutParams> {
				marginStart = lerp(startMarginStart.toFloat(), 0f, f).roundToInt()
				marginEnd = lerp(startMarginEnd.toFloat(), 0f, f).roundToInt()
				val dockedBottom = (startMarginBottom - dockGap).coerceAtLeast(0f)
				bottomMargin = lerp(startMarginBottom.toFloat(), dockedBottom, f).roundToInt()
			}
		}
	}

	private fun lerp(from: Float, to: Float, fraction: Float) = from + (to - from) * fraction
}
