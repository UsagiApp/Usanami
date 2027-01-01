package org.draken.usanami.player.ui

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.draken.usanami.core.util.ext.getThemeColor
import androidx.appcompat.R as appcompatR

/**
 * Large episode number whose changed digits roll vertically like an odometer when
 * switching episodes, passing through the intermediate digits in order (for example
 * 9 -> 8 -> ... -> 1 when decreasing). Unchanged leading digits stay in place.
 */
class RollingEpisodeNumberView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

	private val rollInterpolator = PathInterpolator(0.22f, 0.61f, 0.36f, 1f)
	private val digitHeight: Int
	private val digitWidth: Int
	private val cells = mutableListOf<FrameLayout>()
	private var currentText: String = ""

	/** Currently displayed number text. */
	val number: String
		get() = currentText

	init {
		orientation = HORIZONTAL
		gravity = Gravity.TOP or Gravity.START
		clipChildren = true
		clipToPadding = true
		val sample = makeDigitView('0')
		measureDigit(sample)
		digitHeight = sample.measuredHeight.coerceAtLeast(1)
		digitWidth = ('0'..'9').maxOf { ch ->
			val v = makeDigitView(ch)
			measureDigit(v)
			v.measuredWidth
		}.coerceAtLeast(1)
	}

	/**
	 * Shows [value]. When [animate] is true, each changed digit rolls through the
	 * intermediate digits: [movingUp] rolls forward (1 -> 2 -> ...) with new digits
	 * entering from below, otherwise backward with digits entering from above.
	 */
	fun setNumber(value: String, animate: Boolean, movingUp: Boolean) {
		if (value == currentText) return
		val old = currentText
		currentText = value
		contentDescription = value
		if (!animate || old.isEmpty() || old.length != value.length) {
			val hadOld = old.isNotEmpty()
			rebuild(value)
			if (animate && hadOld) {
				val duration = 520L
				val offset = if (movingUp) digitHeight.toFloat() else -digitHeight.toFloat()
				for (cell in cells) {
					cell.translationY = offset
					cell.alpha = 0f
					cell.animate()
						.translationY(0f)
						.alpha(1f)
						.setDuration(duration)
						.setInterpolator(rollInterpolator)
						.start()
				}
			}
			return
		}
		val changed = value.indices.filter { old[it] != value[it] }
		if (changed.isEmpty()) return
		val maxSteps = changed.maxOf { i ->
			cyclicSteps(old[i], value[i], movingUp)
		}
		val duration = (500L + maxSteps * 65L).coerceAtMost(1050L)
		for (i in changed) {
			rollDigit(cells[i], old[i], value[i], movingUp, duration)
		}
	}

	private fun cyclicSteps(oldChar: Char, newChar: Char, movingUp: Boolean): Int {
		val oldDigit = oldChar - '0'
		val newDigit = newChar - '0'
		val steps = if (movingUp) {
			(newDigit - oldDigit + 10) % 10
		} else {
			(oldDigit - newDigit + 10) % 10
		}
		return if (steps == 0) 10 else steps
	}

	private fun measureDigit(view: TextView) {
		view.measure(
			MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
			MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
		)
	}

	/** Re-applies the bold digit typeface after configuration or theme changes. */
	fun refreshTypeface() {
		fun apply(view: View) {
			if (view is TextView) applyBoldTypeface(view)
			if (view is ViewGroup) {
				for (i in 0 until view.childCount) apply(view.getChildAt(i))
			}
		}
		apply(this)
	}

	private fun applyBoldTypeface(view: TextView) {
		view.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			view.fontVariationSettings = "'wght' 700"
		}
	}

	private fun makeDigitView(ch: Char): TextView = TextView(context).apply {
		text = ch.toString()
		setTextSize(TypedValue.COMPLEX_UNIT_SP, 56f)
		applyBoldTypeface(this)
		includeFontPadding = false
		gravity = Gravity.TOP or Gravity.START
		setTextColor(context.getThemeColor(appcompatR.attr.colorPrimary))
		fontFeatureSettings = "tnum"
		importantForAccessibility = ViewGroup.IMPORTANT_FOR_ACCESSIBILITY_NO
	}

	private fun rebuild(value: String) {
		for (cell in cells) {
			cell.animate().cancel()
			for (i in 0 until cell.childCount) {
				cell.getChildAt(i).animate().cancel()
			}
		}
		cells.clear()
		removeAllViews()
		for (ch in value) {
			val cell = FrameLayout(context).apply {
				clipChildren = true
				layoutParams = LinearLayout.LayoutParams(digitWidth, digitHeight)
			}
			cell.addView(
				makeDigitView(ch),
				FrameLayout.LayoutParams(digitWidth, digitHeight),
			)
			addView(cell)
			cells += cell
		}
	}

	private fun rollDigit(
		cell: FrameLayout,
		oldChar: Char,
		newChar: Char,
		movingUp: Boolean,
		duration: Long,
	) {
		for (i in 0 until cell.childCount) {
			cell.getChildAt(i).animate().cancel()
		}
		cell.removeAllViews()
		val steps = cyclicSteps(oldChar, newChar, movingUp)
		val sequence = ArrayList<Char>(steps + 1)
		sequence += oldChar
		var digit = oldChar - '0'
		repeat(steps) {
			digit = if (movingUp) (digit + 1) % 10 else (digit + 9) % 10
			sequence += ('0' + digit)
		}
		val ordered = if (movingUp) sequence else sequence.reversed()
		val strip = LinearLayout(context).apply {
			orientation = VERTICAL
			clipChildren = false
			layoutParams = FrameLayout.LayoutParams(digitWidth, (steps + 1) * digitHeight)
		}
		for (ch in ordered) {
			strip.addView(
				makeDigitView(ch),
				LinearLayout.LayoutParams(digitWidth, digitHeight),
			)
		}
		cell.addView(strip)
		val distance = steps * digitHeight.toFloat()
		val startY = if (movingUp) 0f else -distance
		val endY = if (movingUp) -distance else 0f
		strip.translationY = startY
		strip.animate()
			.translationY(endY)
			.setDuration(duration)
			.setInterpolator(rollInterpolator)
			.start()
	}
}
