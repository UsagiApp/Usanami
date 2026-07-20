package org.draken.usanami.core.model

import androidx.room.withTransaction
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.filter.data.SavedFiltersRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PluginKeyResolver @Inject constructor() {

	fun uniqueLegacyShortToCompound(): Map<String, String> {
		val sources = MediaSourceRegistry.snapshot.sources
		if (sources.isEmpty()) return emptyMap()
		val plugins = sources.filterIsInstance<PluginMediaSource>()
		val byShort = plugins.groupBy { it.sourceName }
		val out = LinkedHashMap<String, String>()
		for ((short, list) in byShort) {
			if (list.size != 1) continue
			if (':' in short) continue
			val compound = list.single().name
			if (compound != short) out[short] = compound
		}
		return out
	}

	suspend fun normalize(database: MediaDatabase, savedFiltersRepository: SavedFiltersRepository) {
		val map = uniqueLegacyShortToCompound()
		if (map.isEmpty()) return
		database.withTransaction {
			for ((short, compound) in map) {
				database.getSourcesDao().mergeLegacyPluginSourceKeys(short, compound)
				database.getMediaDao().rewriteStoredSourceKey(short, compound)
				database.getEpisodesDao().rewriteStoredSourceKey(short, compound)
			}
		}
		for ((short, compound) in map) {
			savedFiltersRepository.remapFiltersStorageKey(short, compound)
		}
	}
}
