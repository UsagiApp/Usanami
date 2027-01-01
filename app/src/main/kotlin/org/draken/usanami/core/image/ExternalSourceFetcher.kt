package org.draken.usanami.core.image

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.draken.usanami.core.model.unwrap
import org.draken.usanami.core.util.ext.mangaSourceKey
import coil3.Uri as CoilUri
import okio.FileSystem
import org.draken.tsukimix.core.parser.external.model.Anime as External

class ExternalSourceFetcher(
	private val httpSource: AnimeHttpSource,
	private val url: String,
	private val fileSystem: FileSystem,
) : Fetcher {
	override suspend fun fetch(): FetchResult {
		val response =
			withContext(Dispatchers.Default) {
				httpSource.client
					.newCall(
						Request
							.Builder()
							.url(url)
							.headers(httpSource.headers)
							.build(),
					).awaitSuccess()
			}
		return SourceFetchResult(
			source = ImageSource(response.body.source(), fileSystem),
			mimeType = response.body.contentType()?.toString(),
			dataSource = DataSource.NETWORK,
		)
	}

	class Factory : Fetcher.Factory<CoilUri> {
		override fun create(
			data: CoilUri,
			options: Options,
			imageLoader: ImageLoader,
		): Fetcher? {
			if (data.scheme != "http" && data.scheme != "https") return null
			val source = options.extras[mangaSourceKey]?.unwrap() as? External ?: return null
			val httpSource = source.catalogueSource as? AnimeHttpSource ?: return null
			return ExternalSourceFetcher(httpSource, data.toString(), options.fileSystem)
		}
	}
}
