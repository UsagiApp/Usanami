package org.draken.usanami.list.ui.adapter

import android.view.View
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.list.ui.model.MediaListModel
import tsuki.model.Media
import tsuki.model.MediaTag

interface MediaDetailsClickListener : OnListItemClickListener<MediaListModel> {

	fun onReadClick(manga: Media, view: View)

	fun onTagClick(manga: Media, tag: MediaTag, view: View)
}
