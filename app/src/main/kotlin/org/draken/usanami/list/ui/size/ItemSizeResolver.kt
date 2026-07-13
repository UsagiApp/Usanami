package org.draken.usanami.list.ui.size

import android.view.View
import android.widget.TextView
import org.draken.usanami.history.ui.util.ReadingProgressView

interface ItemSizeResolver {

	val cellWidth: Int

	fun attachToView(
		view: View,
		textView: TextView?,
		progressView: ReadingProgressView?,
	)
}
