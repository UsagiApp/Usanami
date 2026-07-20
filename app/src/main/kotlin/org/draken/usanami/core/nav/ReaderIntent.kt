package org.draken.usanami.core.nav

import android.content.Context
import android.content.Intent
import org.draken.usanami.BuildConfig
import org.draken.usanami.bookmarks.domain.Bookmark
import org.draken.usanami.core.model.parcelable.ParcelableMedia
import tsuki.model.Media
import org.draken.usanami.player.ui.PlayerActivity

@JvmInline
value class ReaderIntent private constructor(
	val intent: Intent,
) {

	class Builder(context: Context) {

		private val intent = Intent(context, PlayerActivity::class.java)

		fun manga(manga: Media) = apply {
			intent.putExtra(AppRouter.KEY_MANGA, ParcelableMedia(manga))
			intent.setData(AppRouter.shortMediaUrl(manga.id))
		}

		fun mediaId(mediaId: Long) = apply {
			intent.putExtra(AppRouter.KEY_ID, mediaId)
			intent.setData(AppRouter.shortMediaUrl(mediaId))
		}

		fun incognito() = apply {
			intent.putExtra(EXTRA_INCOGNITO, true)
		}

		fun branch(branch: String?) = apply {
			intent.putExtra(EXTRA_BRANCH, branch)
		}

		fun state(state: Int?) = apply {
			intent.putExtra(EXTRA_STATE, state)
		}

		fun bookmark(bookmark: Bookmark) = manga(
			bookmark.manga,
		)

		fun build() = ReaderIntent(intent)
	}

	companion object {
		const val ACTION_MANGA_READ = "${BuildConfig.APPLICATION_ID}.action.READ_MANGA"
		const val EXTRA_STATE = "state"
		const val EXTRA_BRANCH = "branch"
		const val EXTRA_INCOGNITO = "incognito"
	}
}
