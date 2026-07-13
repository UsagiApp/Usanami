package org.draken.usanami.list.ui.adapter

import android.view.View
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.list.ui.model.MangaListModel
import tsuki.model.Manga
import tsuki.model.MangaTag

interface MangaDetailsClickListener : OnListItemClickListener<MangaListModel> {

	fun onReadClick(manga: Manga, view: View)

	fun onTagClick(manga: Manga, tag: MangaTag, view: View)
}
