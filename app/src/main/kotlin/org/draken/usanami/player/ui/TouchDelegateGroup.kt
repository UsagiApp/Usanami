package org.draken.usanami.player.ui

import android.graphics.Rect
import android.view.MotionEvent
import android.view.TouchDelegate
import android.view.View

/**
 * Expands the touchable area of several small views that share one parent
 * (e.g. 38dp chips, 32dp pills, 40dp icon buttons) to a minimum of 48dp
 * without changing their visual bounds. Assign the instance as the parent's
 * touch delegate, after the views have been laid out.
 */
class TouchDelegateGroup(host: View) : TouchDelegate(Rect(), host) {

	private val delegates = mutableListOf<TouchDelegate>()
	private var current: TouchDelegate? = null

	fun addHitArea(view: View, minSizePx: Int) {
		val rect = Rect()
		view.getHitRect(rect)
		val dx = ((minSizePx - rect.width()) / 2).coerceAtLeast(0)
		val dy = ((minSizePx - rect.height()) / 2).coerceAtLeast(0)
		rect.inset(-dx, -dy)
		delegates += TouchDelegate(rect, view)
	}

	override fun onTouchEvent(event: MotionEvent): Boolean {
		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				for (delegate in delegates) {
					if (delegate.onTouchEvent(event)) {
						current = delegate
						return true
					}
				}
				current = null
				return false
			}
			MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
				val target = current ?: return false
				current = null
				return target.onTouchEvent(event)
			}
			else -> {
				val target = current ?: return false
				return target.onTouchEvent(event)
			}
		}
	}
}
