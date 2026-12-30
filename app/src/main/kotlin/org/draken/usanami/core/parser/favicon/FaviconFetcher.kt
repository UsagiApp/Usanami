package org.draken.usanami.core.parser.favicon

import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.pxOrElse
import coil3.toAndroidUri
import coil3.toBitmap
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import okio.FileSystem
import okio.IOException
import okio.Path.Companion.toOkioPath
import org.draken.tsukimix.core.parser.external.ExtensionSourceSettings
import org.draken.usanami.R
import org.draken.usanami.core.exceptions.CloudFlareProtectedException
import org.draken.usanami.core.model.MediaSource
import org.draken.usanami.core.parser.EmptyMediaRepository
import org.draken.usanami.core.parser.MediaParserRepository
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.parser.external.ExternalMediaRepository
import org.draken.usanami.core.util.MimeTypes
import org.draken.usanami.core.util.ext.fetch
import org.draken.usanami.core.util.ext.printStackTraceDebug
import org.draken.usanami.core.util.ext.toMimeTypeOrNull
import org.draken.usanami.local.data.FaviconCache
import org.draken.usanami.local.data.LocalMediaRepository
import org.draken.usanami.local.data.LocalStorageCache
import tsuki.util.runCatchingCancellable
import java.io.File
import javax.inject.Inject
import coil3.Uri as CoilUri
import org.draken.tsukimix.core.parser.external.model.Anime as ExtensionMediaSource

class FaviconFetcher(
	private val uri: Uri,
	private val options: Options,
	private val imageLoader: ImageLoader,
	private val mediaRepositoryFactory: MediaRepository.Factory,
	private val localStorageCache: LocalStorageCache,
) : Fetcher {
	override suspend fun fetch(): FetchResult? {
		val mediaSource = MediaSource(uri.schemeSpecificPart)

		return when (val repo = mediaRepositoryFactory.create(mediaSource)) {
			is MediaParserRepository -> fetchParserFavicon(repo)
			is ExternalMediaRepository -> fetchPluginIcon(repo)
			is org.draken.usanami.core.parser.external.tachiyomi.ExternalMediaRepository -> fetchExternalIcon(repo.source)
			is EmptyMediaRepository -> throwNSEE(null)
			is LocalMediaRepository -> imageLoader.fetch(R.drawable.ic_storage, options)
			else -> throw IllegalArgumentException("Unsupported repo ${repo.javaClass.simpleName}")
		}
	}

	private suspend fun fetchParserFavicon(repository: MediaParserRepository): FetchResult {
		val sizePx =
			maxOf(
				options.size.width.pxOrElse { FALLBACK_SIZE },
				options.size.height.pxOrElse { FALLBACK_SIZE },
			)
		val cacheKey = options.diskCacheKey ?: "${repository.source.name}_$sizePx"
		if (options.diskCachePolicy.readEnabled) {
			localStorageCache[cacheKey]?.let { file ->
				return SourceFetchResult(
					source = ImageSource(file.toOkioPath(), FileSystem.SYSTEM),
					mimeType = MimeTypes.probeMimeType(file)?.toString(),
					dataSource = DataSource.DISK,
				)
			}
		}
		var favicons = repository.getFavicons()
		var lastError: Exception? = null
		while (favicons.isNotEmpty()) {
			currentCoroutineContext().ensureActive()
			val icon = favicons.find(sizePx) ?: throwNSEE(lastError)
			try {
				val result = imageLoader.fetch(icon.url, options)
				if (result != null) {
					return if (options.diskCachePolicy.writeEnabled) {
						writeToCache(cacheKey, result)
					} else {
						result
					}
				} else {
					favicons -= icon
				}
			} catch (e: CloudFlareProtectedException) {
				throw e
			} catch (e: IOException) {
				lastError = e
				favicons -= icon
			}
		}
		throwNSEE(lastError)
	}

	private suspend fun fetchPluginIcon(repository: ExternalMediaRepository): FetchResult {
		val source = repository.source
		return fetchPackageIcon(source.packageName, source.authority)
	}

	private suspend fun fetchExternalIcon(source: ExtensionMediaSource): FetchResult {
		val configuredUrl =
			runCatchingCancellable {
				ExtensionSourceSettings.browserUrl(options.context, source)
			}.getOrNull()
				?: (source.catalogueSource as? HttpSource)?.baseUrl
		return runCatchingCancellable {
			configuredUrl
				?.takeIf { it.isNotBlank() }
				?.let { fetchDomainFavicon(it, source) }
				?: fetchPackageIcon(source.pkgName)
		}.getOrElse {
			fetchPackageIcon(source.pkgName)
		}
	}

	private suspend fun fetchDomainFavicon(
		configuredUrl: String,
		source: ExtensionMediaSource,
	): FetchResult {
		val sizePx =
			maxOf(
				options.size.width.pxOrElse { FALLBACK_SIZE },
				options.size.height.pxOrElse { FALLBACK_SIZE },
			)
		val cacheKey = options.diskCacheKey ?: "${source.name}_${configuredUrl}_$sizePx"
		if (options.diskCachePolicy.readEnabled) {
			localStorageCache[cacheKey]?.let { file ->
				return file.asFetchResult()
			}
		}
		val faviconUrl = configuredUrl.trimEnd('/') + "/favicon.ico"
		val result = imageLoader.fetch(faviconUrl, options) ?: throwNSEE(null)
		return if (options.diskCachePolicy.writeEnabled) writeToCache(cacheKey, result) else result
	}

	private suspend fun fetchPackageIcon(
		packageName: String,
		authority: String? = null,
	): FetchResult {
		val pm = options.context.packageManager
		val icon =
			runInterruptible {
				val provider = authority?.let { pm.resolveContentProvider(it, 0) }
				provider?.loadIcon(pm) ?: pm.getApplicationIcon(packageName)
			}
		val drawable = icon.nonAdaptive()
		val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: options.size.width.pxOrElse { 192 }
		val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: options.size.height.pxOrElse { 192 }
		val bmp = createBitmap(w, h)
		drawable.setBounds(0, 0, w, h)
		drawable.draw(Canvas(bmp))
		return ImageFetchResult(
			image = bmp.toDrawable(options.context.resources).asImage(),
			isSampled = false,
			dataSource = DataSource.DISK,
		)
	}

	private suspend fun writeToCache(
		key: String,
		result: FetchResult,
	): FetchResult =
		runCatchingCancellable {
			when (result) {
				is ImageFetchResult -> {
					if (result.dataSource == DataSource.NETWORK) {
						localStorageCache.set(key, result.image.toBitmap()).asFetchResult()
					} else {
						result
					}
				}

				is SourceFetchResult -> {
					if (result.dataSource == DataSource.NETWORK) {
						result.source.source().use {
							localStorageCache.set(key, it, result.mimeType?.toMimeTypeOrNull()).asFetchResult()
						}
					} else {
						result
					}
				}
			}
		}.onFailure {
			it.printStackTraceDebug()
		}.getOrDefault(result)

	private fun File.asFetchResult() =
		SourceFetchResult(
			source = ImageSource(toOkioPath(), FileSystem.SYSTEM),
			mimeType = MimeTypes.probeMimeType(this)?.toString(),
			dataSource = DataSource.DISK,
		)

	class Factory
		@Inject
		constructor(
			private val mediaRepositoryFactory: MediaRepository.Factory,
			@FaviconCache private val faviconCache: LocalStorageCache,
		) : Fetcher.Factory<CoilUri> {
			override fun create(
				data: CoilUri,
				options: Options,
				imageLoader: ImageLoader,
			): Fetcher? =
				if (data.scheme == URI_SCHEME_FAVICON) {
					FaviconFetcher(data.toAndroidUri(), options, imageLoader, mediaRepositoryFactory, faviconCache)
				} else {
					null
				}
		}

	private companion object {
		const val FALLBACK_SIZE = 9999 // largest icon

		private fun throwNSEE(lastError: Exception?): Nothing {
			if (lastError != null) {
				throw lastError
			} else {
				throw NoSuchElementException("No favicons found")
			}
		}

		private fun Drawable.nonAdaptive() =
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && this is AdaptiveIconDrawable) {
				LayerDrawable(arrayOf(background, foreground))
			} else {
				this
			}
	}
}
