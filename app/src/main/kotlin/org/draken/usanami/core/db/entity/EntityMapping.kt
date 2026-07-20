package org.draken.usanami.core.db.entity

import org.draken.usanami.core.model.MediaSource
import tsuki.model.ContentRating
import tsuki.model.Media
import tsuki.model.Episode
import tsuki.model.MediaState
import tsuki.model.MediaTag
import tsuki.model.SortOrder
import tsuki.util.longHashCode
import tsuki.util.mapToSet
import tsuki.util.nullIfEmpty
import tsuki.util.toArraySet
import tsuki.util.toTitleCase

private const val VALUES_DIVIDER = '\n'

// Entity to model

fun TagEntity.toMediaTag() = MediaTag(
	key = this.key,
	title = this.title.toTitleCase(),
	source = MediaSource(this.source),
)

fun Collection<TagEntity>.toMediaTags() = mapToSet(TagEntity::toMediaTag)

fun Collection<TagEntity>.toMediaTagsList() = map(TagEntity::toMediaTag)

fun MediaEntity.toMedia(tags: Set<MediaTag>, episodes: List<EpisodeEntity>?) = Media(
	id = this.id,
	title = this.title,
	altTitles = this.altTitles?.split(VALUES_DIVIDER)?.toArraySet().orEmpty(),
	state = this.state?.let { MediaState(it) },
	rating = this.rating,
	contentRating = ContentRating(this.contentRating)
		?: if (isNsfw) ContentRating.ADULT else null,
	url = this.url,
	publicUrl = this.publicUrl,
	coverUrl = this.coverUrl,
	largeCoverUrl = this.largeCoverUrl,
	authors = this.authors?.split(VALUES_DIVIDER)?.toArraySet().orEmpty(),
	source = MediaSource(this.source),
	tags = tags,
	episodes = episodes?.toMediaEpisodes(),
)

fun MediaWithTags.toMedia(episodes: List<EpisodeEntity>? = null) = manga.toMedia(tags.toMediaTags(), episodes)

fun Collection<MediaWithTags>.toMediaList() = map { it.toMedia() }

fun EpisodeEntity.toMediaEpisode() = Episode(
	id = episodeId,
	title = title.nullIfEmpty(),
	number = number,
	volume = volume,
	url = url,
	scanlator = scanlator,
	uploadDate = uploadDate,
	branch = branch,
	source = MediaSource(source),
)

fun Collection<EpisodeEntity>.toMediaEpisodes() = map { it.toMediaEpisode() }

// Model to entity
@Suppress("DEPRECATION")
fun Media.toEntity() = MediaEntity(
	id = id,
	url = url,
	publicUrl = publicUrl,
	source = source.name,
	largeCoverUrl = largeCoverUrl,
	coverUrl = coverUrl.orEmpty(),
	altTitles = altTitles.joinToString(VALUES_DIVIDER.toString()),
	rating = rating,
	isNsfw = isNsfw,
	contentRating = contentRating?.name,
	state = state?.name,
	title = title,
	authors = authors.joinToString(VALUES_DIVIDER.toString()),
)

fun MediaTag.toEntity() = TagEntity(
	title = title,
	key = key,
	source = source.name,
	id = "${key}_${source.name}".longHashCode(),
	isPinned = false, // for future use
)

fun Collection<MediaTag>.toEntities() = map(MediaTag::toEntity)

fun Iterable<IndexedValue<Episode>>.toEntities(mediaId: Long) = map { (index, chapter) ->
	EpisodeEntity(
		episodeId = chapter.id,
		mediaId = mediaId,
		title = chapter.title.orEmpty(),
		number = chapter.number,
		volume = chapter.volume,
		url = chapter.url,
		scanlator = chapter.scanlator,
		uploadDate = chapter.uploadDate,
		branch = chapter.branch,
		source = chapter.source.name,
		index = index,
	)
}

// Other

fun SortOrder(name: String, fallback: SortOrder): SortOrder = runCatching {
	SortOrder.valueOf(name)
}.getOrDefault(fallback)

fun MediaState(name: String): MediaState? = runCatching {
	MediaState.valueOf(name)
}.getOrNull()

fun ContentRating(name: String?): ContentRating? = runCatching {
	ContentRating.valueOf(name ?: return@runCatching null)
}.getOrNull()
