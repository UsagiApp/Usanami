package org.draken.usanami.details.ui

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.coordinatorlayout.widget.CoordinatorLayout
import kotlin.math.abs
import kotlin.math.min

/**
 * Lets the floating bottom bar be dragged up to open the episodes sheet, while
 * leaving taps and horizontal gestures on its buttons untouched. Drag callbacks
 * let the bar morph (square corners, dock, zoom) while the gesture is active.
 */
class SwipeUpBehavior(
	context: Context,
	private val onDragStart: () -> Unit,
	private val onDrag: (progress: Float) -> Unit,
	private val onDragEnd: (triggered: Boolean) -> Unit,
) : CoordinatorLayout.Behavior<View>() {

	private val density = context.resources.displayMetrics.density
	private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
	private val maxDrag = 96f * density
	private val triggerDistance = 40f * density

	private var downX = 0f
	private var downY = 0f
	private var lastDy = 0f
	private var tracking = false
	private var dragging = false

	override fun onInterceptTouchEvent(parent: CoordinatorLayout, child: View, ev: MotionEvent): Boolean {
		when (ev.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				tracking = ev.y >= child.top && ev.y <= child.bottom
				dragging = false
				lastDy = 0f
				downX = ev.x
				downY = ev.y
				if (tracking) child.animate().cancel()
				return false
			}
			MotionEvent.ACTION_MOVE -> {
				if (!tracking) return false
				val dy = downY - ev.y
				val dx = abs(ev.x - downX)
				if (!dragging && dy > touchSlop && dy > dx) {
					dragging = true
					onDragStart()
				}
				if (dragging) {
					lastDy = dy
					child.translationY = -min(maxOf(dy, 0f) * 0.55f, maxDrag)
					onDrag((dy / maxDrag).coerceIn(0f, 1f))
					return true
				}
			}
			MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
				tracking = false
				dragging = false
			}
		}
		return dragging
	}

	override fun onTouchEvent(parent: CoordinatorLayout, child: View, ev: MotionEvent): Boolean {
		if (!dragging) return false
		when (ev.actionMasked) {
			MotionEvent.ACTION_MOVE -> {
				val dy = downY - ev.y
				lastDy = dy
				child.translationY = -min(maxOf(dy, 0f) * 0.55f, maxDrag)
				onDrag((dy / maxDrag).coerceIn(0f, 1f))
				return true
			}
			MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
				dragging = false
				tracking = false
				val triggered = ev.actionMasked == MotionEvent.ACTION_UP && lastDy > triggerDistance
				if (!triggered) {
					child.animate().translationY(0f).setDuration(150).start()
				}
				onDragEnd(triggered)
				return true
			}
		}
		return false
	}
}
