package org.draken.usanami.core.ui.widgets

import android.content.Context
import android.util.AttributeSet
import com.google.android.material.progressindicator.CircularProgressIndicator

/**
 * CircularProgressIndicator that stops Material's infinite wavy phase animator when detached.
 * Material 1.14.0-alpha08 keeps that ValueAnimator in the global AnimationHandler after the
 * window is destroyed, retaining the Activity through DrawableWithAnimatedVisibilityChange.context.
 */
class UsanamiCircularProgressIndicator : CircularProgressIndicator {
	private var savedWaveSpeed = -1

	constructor(context: Context) : super(context)
	constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)
	constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr)

	override fun onDetachedFromWindow() {
		val speed = waveSpeed
		if (speed != 0) {
			savedWaveSpeed = speed
			setWaveSpeed(0)
		}
		super.onDetachedFromWindow()
	}

	override fun onAttachedToWindow() {
		super.onAttachedToWindow()
		if (savedWaveSpeed > 0) {
			val speed = savedWaveSpeed
			savedWaveSpeed = -1
			setWaveSpeed(speed)
		}
	}
}
