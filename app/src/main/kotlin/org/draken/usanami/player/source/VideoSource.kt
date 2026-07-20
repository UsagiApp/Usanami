package org.draken.usanami.player.source

import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.Video

interface VideoSource {
	val id: Long
	val name: String
	val lang: String
	val isNsfw: Boolean

	suspend fun getAnimeDetails(anime: SAnime): SAnime
	suspend fun getEpisodeList(anime: SAnime): List<SEpisode>
	suspend fun getSeasonList(anime: SAnime): List<SAnime>
	suspend fun getHosterList(episode: SEpisode): List<Hoster>
	suspend fun getVideoList(hoster: Hoster): List<Video>

	suspend fun search(query: String, page: Int = 1): List<SAnime>
	suspend fun getPopular(page: Int = 1): List<SAnime>
	suspend fun getLatest(page: Int = 1): List<SAnime>
}
