package org.draken.usanami.alternatives.ui

import org.draken.usanami.core.model.episodesCount
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.MediaGridModel
import tsuki.model.Media

data class MediaAlternativeModel(
	val mangaModel: MediaGridModel,
	private val referenceEpisodes: Int,
) : ListModel {

	val manga: Media
		get() = mangaModel.manga

	val episodesCount = manga.episodesCount()

	val chaptersDiff: Int
		get() = if (referenceEpisodes == 0 || episodesCount == 0) 0 else episodesCount - referenceEpisodes

	override fun areItemsTheSame(other: ListModel): Boolean {
		return other is MediaAlternativeModel && other.manga.id == manga.id
	}

	override fun getChangePayload(previousState: ListModel): Any? = if (previousState is MediaAlternativeModel) {
		mangaModel.getChangePayload(previousState.mangaModel)
	} else {
		null
	}
}
