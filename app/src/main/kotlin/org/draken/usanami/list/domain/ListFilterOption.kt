package org.draken.usanami.list.domain

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.draken.usanami.R
import org.draken.usanami.core.db.entity.toEntity
import org.draken.usanami.core.model.FavouriteCategory
import org.draken.usanami.core.model.LocalMediaSource
import org.draken.usanami.core.model.unwrap
import org.draken.usanami.core.parser.external.ExternalMediaSource
import org.draken.usanami.core.parser.favicon.faviconUri
import tsuki.model.MediaSource
import tsuki.model.MediaTag
import org.draken.tsukimix.core.parser.external.model.Anime as ExternalSource

sealed interface ListFilterOption {
	@get:StringRes
	val titleResId: Int

	@get:DrawableRes
	val iconResId: Int

	val titleText: CharSequence?

	val groupKey: String

	fun getIconData(): Any? = null

	data object Downloaded : ListFilterOption {
		override val titleResId: Int
			get() = R.string.on_device

		override val iconResId: Int
			get() = R.drawable.ic_storage

		override val titleText: CharSequence?
			get() = null

		override val groupKey: String
			get() = "_downloaded"
	}

	enum class Macro(
		@StringRes override val titleResId: Int,
		@DrawableRes override val iconResId: Int,
	) : ListFilterOption {
		COMPLETED(R.string.status_completed, R.drawable.ic_state_finished),
		NEW_CHAPTERS(R.string.new_episodes, R.drawable.ic_updated),
		FAVORITE(R.string.favourites, R.drawable.ic_heart_outline),
		NSFW(R.string.nsfw, R.drawable.ic_nsfw),
		;

		override val titleText: CharSequence?
			get() = null

		override val groupKey: String
			get() = name
	}

	data class Branch(
		override val titleText: String?,
		val episodesCount: Int,
	) : ListFilterOption {
		override val titleResId: Int
			get() = if (titleText == null) R.string.system_default else 0

		override val iconResId: Int
			get() = R.drawable.ic_language

		override val groupKey: String
			get() = "_branch"
	}

	data class Tag(
		val tag: MediaTag,
	) : ListFilterOption {
		val tagId: Long = tag.toEntity().id

		override val titleResId: Int
			get() = 0

		override val iconResId: Int
			get() = R.drawable.ic_tag

		override val titleText: String
			get() = tag.title

		override val groupKey: String
			get() = "_tag"
	}

	data class Favorite(
		val category: FavouriteCategory,
	) : ListFilterOption {
		override val titleResId: Int
			get() = 0

		override val iconResId: Int
			get() = R.drawable.ic_heart_outline

		override val titleText: String
			get() = category.title

		override val groupKey: String
			get() = "_favcat"
	}

	data class Source(
		val mangaSource: MediaSource,
	) : ListFilterOption {
		override val titleResId: Int
			get() =
				when (mangaSource.unwrap()) {
					is ExternalMediaSource, is ExternalSource -> R.string.external_source
					LocalMediaSource -> R.string.local_storage
					else -> 0
				}

		override val iconResId: Int
			get() = R.drawable.ic_web

		override val titleText: CharSequence?
			get() =
				when (val source = mangaSource.unwrap()) {
					is ExternalMediaSource, is ExternalSource, LocalMediaSource,
					org.draken.usanami.core.model.TestMediaSource,
					org.draken.usanami.core.model.UnknownMediaSource,
					-> null

					else -> source.title
				}

		override val groupKey: String
			get() = "_source"

		override fun getIconData() = mangaSource.faviconUri()
	}

	data class Inverted(
		val option: ListFilterOption,
		override val iconResId: Int,
		override val titleResId: Int,
		override val titleText: CharSequence?,
	) : ListFilterOption {
		override val groupKey: String
			get() = "_inv" + option.groupKey
	}

	companion object {
		val SFW
			get() =
				Inverted(
					option = Macro.NSFW,
					iconResId = R.drawable.ic_sfw,
					titleResId = R.string.sfw,
					titleText = null,
				)

		val NOT_FAVORITE
			get() =
				Inverted(
					option = Macro.FAVORITE,
					iconResId = R.drawable.ic_heart_off,
					titleResId = R.string.not_in_favorites,
					titleText = null,
				)
	}
}
