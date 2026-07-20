package org.draken.usanami.local.data.output

import androidx.core.net.toFile
import androidx.core.net.toUri
import org.draken.usanami.core.model.isLocal
import tsuki.model.Media

class LocalMediaUtil(
	private val manga: Media,
) {

	init {
		require(manga.isLocal) { "Expected LOCAL source but ${manga.source} found" }
	}

	suspend fun deleteEpisodes(ids: Set<Long>) {
		val file = manga.url.toUri().toFile()
		if (file.isDirectory) {
			LocalMediaDirOutput(file, manga).use { output ->
				output.deleteEpisodes(ids)
				output.finish()
			}
		} else {
			LocalMediaZipOutput.filterEpisodes(file, manga, ids)
		}
	}
}
