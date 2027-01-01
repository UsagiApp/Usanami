package org.draken.usanami.player.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Two-level portrait content sheet anchored under the video:
 * UPPER keeps the full 16:9 video with the title, action island and description;
 * EPISODES shrinks the video and collapses the description so the pinned upper
 * header and the sticky episode list fill the remaining height.
 */
class PlayerContentSheet(
	private val context: Context,
	private val videoContainer: FrameLayout,
	private val episodesHeaderViews: List<View>,
	private val descriptionCard: View,
) {
	enum class Level { UPPER, EPISODES }

	private val density = context.resources.displayMetrics.density
	private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
	private val flingThreshold = 500f * density

	private var fullVideoHeight = 0
	private var compactVideoHeight = 0
	private var level = Level.UPPER
	private var heightAnimator: ValueAnimator? = null
	private var velocityTracker: VelocityTracker? = null
	private var downX = 0f
	private var downY = 0f
	private var dragStartHeight = 0
	private var dragging = false
	private var horizontalDrag = false
	private var enabled = true
	private var descriptionVisibleInUpper = true

	val currentLevel: Level get() = level

	fun refreshMetrics(applyCurrentLevel: Boolean = true) {
		val width = videoContainer.width
		if (width <= 0) return
		fullVideoHeight = width * 9 / 16
		compactVideoHeight = minOf((fullVideoHeight * 0.58f).roundToInt(), dp(156))
			.coerceAtLeast(dp(112))
		if (applyCurrentLevel) applyHeight(heightFor(level))
	}

	fun setEnabled(value: Boolean) {
		enabled = value
		if (!value) cancelDrag()
	}

	fun settle(target: Level, animated: Boolean = true) {
		if (!enabled || compactVideoHeight <= 0) return
		setDescriptionFor(target)
		level = target
		applyHeight(heightFor(target), animated)
	}

	private fun setDescriptionFor(target: Level) {
		if (target == Level.UPPER) {
			descriptionCard.visibility = if (descriptionVisibleInUpper) View.VISIBLE else View.GONE
		} else {
			if (descriptionCard.visibility == View.VISIBLE) descriptionVisibleInUpper = true
			descriptionCard.visibility = View.GONE
		}
	}

	fun collapseIfExpanded(): Boolean {
		if (!enabled || level != Level.EPISODES) return false
		settle(Level.UPPER)
		return true
	}

	fun installDragHandling() {
		val listener = object : View.OnTouchListener {
			@SuppressLint("ClickableViewAccessibility")
			override fun onTouch(v: View, event: MotionEvent): Boolean {
				if (!enabled || fullVideoHeight <= 0 || compactVideoHeight <= 0) return false
				when (event.actionMasked) {
					MotionEvent.ACTION_DOWN -> {
						heightAnimator?.cancel()
						dragStartHeight = currentVideoHeight()
						downX = event.rawX
						downY = event.rawY
						dragging = false
						horizontalDrag = false
						velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
						return true
					}
					MotionEvent.ACTION_MOVE -> {
						val tracker = velocityTracker ?: return false
						tracker.addMovement(event)
						val dx = event.rawX - downX
						val dy = event.rawY - downY
						if (!dragging) {
							if (abs(dx) > abs(dy) && abs(dx) > touchSlop) {
								horizontalDrag = true
								return false
							}
							if (abs(dy) <= touchSlop) return true
							dragging = true
						}
						if (horizontalDrag) return false
						val target = (dragStartHeight + dy).toInt()
							.coerceIn(compactVideoHeight, fullVideoHeight)
						applyHeight(target, animated = false)
						level = if (target <= (compactVideoHeight + fullVideoHeight) / 2) {
							Level.EPISODES
						} else {
							Level.UPPER
						}
						setDescriptionFor(level)
						return true
					}
					MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
						val tracker = velocityTracker
						if (!dragging || tracker == null || event.actionMasked == MotionEvent.ACTION_CANCEL) {
							cancelDrag()
							return true
						}
						tracker.computeCurrentVelocity(1000)
						val velocityY = tracker.yVelocity
						val target = when {
							velocityY < -flingThreshold -> Level.EPISODES
							velocityY > flingThreshold -> Level.UPPER
							else -> level
						}
						cancelDrag()
						settle(target)
						return true
					}
				}
				return false
			}
		}
		episodesHeaderViews.forEach { it.setOnTouchListener(listener) }
	}

	private fun cancelDrag() {
		velocityTracker?.recycle()
		velocityTracker = null
		dragging = false
		horizontalDrag = false
	}

	private fun heightFor(target: Level): Int =
		if (target == Level.UPPER) fullVideoHeight else compactVideoHeight

	private fun currentVideoHeight(): Int =
		(videoContainer.layoutParams?.height ?: fullVideoHeight).takeIf { it > 0 } ?: fullVideoHeight

	private fun applyHeight(target: Int, animated: Boolean = true) {
		if (fullVideoHeight <= 0) return
		val clamped = target.coerceIn(compactVideoHeight, fullVideoHeight)
		val lp = videoContainer.layoutParams ?: return
		heightAnimator?.cancel()
		if (!animated) {
			if (lp.height != clamped) {
				lp.height = clamped
				videoContainer.layoutParams = lp
			}
			return
		}
		val from = currentVideoHeight()
		if (lp.height != from || from == clamped) {
			lp.height = clamped
			videoContainer.layoutParams = lp
			return
		}
		heightAnimator = ValueAnimator.ofInt(from, clamped).apply {
			duration = if (reducedMotion()) 0L else 240L
			interpolator = DecelerateInterpolator()
			addUpdateListener {
				val current = videoContainer.layoutParams
				val value = it.animatedValue as Int
				if (current.height != value) {
					current.height = value
					videoContainer.layoutParams = current
				}
			}
			start()
		}
	}

	private fun reducedMotion(): Boolean = runCatching {
		Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
	}.getOrDefault(false)

	private fun dp(value: Int): Int = (value * density).roundToInt()
}
