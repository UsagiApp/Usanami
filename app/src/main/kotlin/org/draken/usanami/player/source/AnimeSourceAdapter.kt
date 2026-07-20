package org.draken.usanami.player.source

import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.Video

class AnimeSourceAdapter(
	private val delegate: AnimeSource,
	private val isNsfw: Boolean = false,
) : VideoSource {

	override val id: Long get() = delegate.id
	override val name: String get() = delegate.name
	override val lang: String get() = ""
	override val isNsfw: Boolean get() = isNsfw

	override suspend fun getAnimeDetails(anime: SAnime): SAnime = delegate.getAnimeDetails(anime)
	override suspend fun getEpisodeList(anime: SAnime): List<SEpisode> = delegate.getEpisodeList(anime)
	override suspend fun getSeasonList(anime: SAnime): List<SAnime> = delegate.getSeasonList(anime)
	override suspend fun getHosterList(episode: SEpisode): List<Hoster> = delegate.getHosterList(episode)
	override suspend fun getVideoList(hoster: Hoster): List<Video> = delegate.getVideoList(hoster)

	override suspend fun search(query: String, page: Int): List<SAnime> = emptyList()
	override suspend fun getPopular(page: Int): List<SAnime> = emptyList()
	override suspend fun getLatest(page: Int): List<SAnime> = emptyList()
}
