package org.draken.usanami.search.domain

import tsuki.model.Media
import tsuki.model.MediaListFilter
import tsuki.model.SortOrder

data class SearchResults(
	val listFilter: MediaListFilter,
	val sortOrder: SortOrder,
	val manga: List<Media>,
)
