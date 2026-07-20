package org.draken.usanami.tracker.domain

import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.favourites.domain.FavouritesRepository
import org.draken.usanami.list.domain.ListFilterOption
import org.draken.usanami.list.domain.MediaListQuickFilter
import javax.inject.Inject

class UpdatesListQuickFilter @Inject constructor(
	private val favouritesRepository: FavouritesRepository,
	settings: AppSettings,
) : MediaListQuickFilter(settings) {

	override suspend fun getAvailableFilterOptions(): List<ListFilterOption> =
		favouritesRepository.getMostUpdatedCategories(
			limit = 4,
		).map {
			ListFilterOption.Favorite(it)
		}
}
