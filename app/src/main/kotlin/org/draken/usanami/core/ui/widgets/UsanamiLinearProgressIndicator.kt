package org.draken.usanami.core.ui.widgets

import android.content.Context
import android.util.AttributeSet
import com.google.android.material.progressindicator.LinearProgressIndicator

/**
 * LinearProgressIndicator that stops Material's infinite wavy phase animator when detached.
 * See [UsanamiCircularProgressIndicator] for the underlying library leak.
 */
class UsanamiLinearProgressIndicator : LinearProgressIndicator {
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
