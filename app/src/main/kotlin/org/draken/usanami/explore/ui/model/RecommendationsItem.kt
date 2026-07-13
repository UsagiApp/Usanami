package org.draken.usanami.explore.ui.model

import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.MangaCompactListModel

data class RecommendationsItem(
	val manga: List<MangaCompactListModel>
) : ListModel {

	override fun areItemsTheSame(other: ListModel): Boolean {
		return other is RecommendationsItem
	}
}
