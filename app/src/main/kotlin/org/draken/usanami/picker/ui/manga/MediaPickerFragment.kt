package org.draken.usanami.picker.ui.manga

import android.view.View
import androidx.fragment.app.viewModels
import dagger.hilt.android.AndroidEntryPoint
import org.draken.usanami.R
import org.draken.usanami.list.ui.MediaListFragment
import org.draken.usanami.list.ui.model.MediaListModel
import org.draken.usanami.picker.ui.PageImagePickActivity

@AndroidEntryPoint
class MediaPickerFragment : MediaListFragment() {

	override val isSwipeRefreshEnabled = false

	override val viewModel by viewModels<MediaPickerViewModel>()

	override fun onScrolledToEnd() = Unit

	override fun onItemClick(item: MediaListModel, view: View) {
		(activity as PageImagePickActivity).onMediaPicked(item.manga)
	}

	override fun onResume() {
		super.onResume()
		activity?.setTitle(R.string.pick_manga_page)
	}

	override fun onItemLongClick(item: MediaListModel, view: View): Boolean = false

	override fun onItemContextClick(item: MediaListModel, view: View): Boolean = false
}
