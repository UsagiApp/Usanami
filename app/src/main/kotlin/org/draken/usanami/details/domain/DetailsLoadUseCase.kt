package org.draken.usanami.details.domain

import android.text.Html
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.core.text.getSpans
import androidx.core.text.parseAsHtml
import coil3.request.CachePolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
import org.draken.usanami.core.model.isLocal
import org.draken.usanami.core.nav.MediaIntent
import org.draken.usanami.core.os.NetworkState
import org.draken.usanami.core.parser.CachingMediaRepository
import org.draken.usanami.core.parser.MediaDataRepository
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.ui.model.MediaOverride
import org.draken.usanami.core.util.ext.sanitize
import org.draken.usanami.details.data.MediaDetails
import org.draken.usanami.explore.domain.RecoverMediaUseCase
import org.draken.usanami.local.data.LocalMediaRepository
import org.draken.usanami.local.domain.model.LocalMedia
import tsuki.exception.NotFoundException
import tsuki.model.Media
import tsuki.util.nullIfEmpty
import tsuki.util.recoverNotNull
import tsuki.util.runCatchingCancellable
import javax.inject.Inject

class DetailsLoadUseCase @Inject constructor(
	private val mediaDataRepository: MediaDataRepository,
	private val localMediaRepository: LocalMediaRepository,
	private val mediaRepositoryFactory: MediaRepository.Factory,
	private val recoverUseCase: RecoverMediaUseCase,
	private val imageGetter: Html.ImageGetter,
	private val networkState: NetworkState,
) {

	operator fun invoke(intent: MediaIntent, force: Boolean): Flow<MediaDetails> = flow {
		val manga = requireNotNull(mediaDataRepository.resolveIntent(intent, withEpisodes = true)) {
			"Cannot resolve intent $intent"
		}
		val override = mediaDataRepository.getOverride(manga.id)
		emit(
			MediaDetails(
				manga = manga,
				localMedia = null,
				override = override,
				description = manga.description?.parseAsHtml(withImages = false),
				isLoaded = false,
			),
		)
		if (manga.isLocal) {
			loadLocal(manga, override, force)
		} else {
			loadRemote(manga, override, force)
		}
	}.distinctUntilChanged()
		.flowOn(Dispatchers.Default)

	/**
	 * Load local manga + try to load the linked remote one if network is not restricted
	 * Suppress any network errors
	 */
	private suspend fun FlowCollector<MediaDetails>.loadLocal(manga: Media, override: MediaOverride?, force: Boolean) {
		val skipNetworkLoad = !force && networkState.isOfflineOrRestricted()
		val localDetails = localMediaRepository.getDetails(manga)
		emit(
			MediaDetails(
				manga = localDetails,
				localMedia = null,
				override = override,
				description = localDetails.description?.parseAsHtml(withImages = false),
				isLoaded = skipNetworkLoad,
			),
		)
		if (skipNetworkLoad) {
			return
		}
		val remoteMedia = localMediaRepository.getRemoteMedia(manga)
		if (remoteMedia == null) {
			emit(
				MediaDetails(
					manga = localDetails,
					localMedia = null,
					override = override,
					description = localDetails.description?.parseAsHtml(withImages = true),
					isLoaded = true,
				),
			)
		} else {
			val remoteDetails = getDetails(remoteMedia, force).getOrNull()
			val mangaDetails = MediaDetails(
				manga = remoteDetails ?: remoteMedia,
				localMedia = LocalMedia(localDetails),
				override = override,
				description = (remoteDetails ?: localDetails).description?.parseAsHtml(withImages = true),
				isLoaded = true,
			)
			emit(mangaDetails)
			if (remoteDetails != null) {
				mediaDataRepository.updateEpisodes(mangaDetails.toMedia())
			}
		}
	}

	/**
	 * Load remote manga + saved one if available
	 * Throw network errors after loading local manga only
	 */
	private suspend fun FlowCollector<MediaDetails>.loadRemote(
		manga: Media,
		override: MediaOverride?,
		force: Boolean
	) = coroutineScope {
		val remoteDeferred = async {
			getDetails(manga, force)
		}
		val localMedia = localMediaRepository.findSavedMedia(manga, withDetails = true)
		if (localMedia != null) {
			emit(
				MediaDetails(
					manga = manga,
					localMedia = localMedia,
					override = override,
					description = localMedia.manga.description?.parseAsHtml(withImages = true),
					isLoaded = false,
				),
			)
		}
		val remoteDetails = remoteDeferred.await().getOrThrow()
		val mangaDetails = MediaDetails(
			manga = remoteDetails,
			localMedia = localMedia,
			override = override,
			description = (remoteDetails.description
				?: localMedia?.manga?.description)?.parseAsHtml(withImages = true),
			isLoaded = true,
		)
		emit(mangaDetails)
		mediaDataRepository.updateEpisodes(mangaDetails.toMedia())
	}

	private suspend fun getDetails(seed: Media, force: Boolean) = runCatchingCancellable {
		val repository = mediaRepositoryFactory.create(seed.source)
		if (repository is CachingMediaRepository) {
			repository.getDetails(seed, if (force) CachePolicy.WRITE_ONLY else CachePolicy.ENABLED)
		} else {
			repository.getDetails(seed)
		}
	}.recoverNotNull { e ->
		if (e is NotFoundException) {
			recoverUseCase(seed)
		} else {
			null
		}
	}

	private suspend fun String.parseAsHtml(withImages: Boolean): CharSequence? = if (withImages) {
		runInterruptible(Dispatchers.IO) {
			parseAsHtml(imageGetter = imageGetter)
		}.filterSpans()
	} else {
		runInterruptible(Dispatchers.Default) {
			parseAsHtml()
		}.filterSpans().sanitize()
	}.trim().nullIfEmpty()

	private fun Spanned.filterSpans(): Spanned {
		val spannable = SpannableString.valueOf(this)
		val spans = spannable.getSpans<ForegroundColorSpan>()
		for (span in spans) {
			spannable.removeSpan(span)
		}
		return spannable
	}
}
