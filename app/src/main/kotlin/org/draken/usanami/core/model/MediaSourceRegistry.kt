package org.draken.usanami.core.model

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import tsuki.model.MediaSource

object MediaSourceRegistry {

	@Volatile
	var snapshot: SourceSnapshot = SourceSnapshot.EMPTY
		private set

	val sources: List<MediaSource>
		get() = snapshot.sources

	val version: Int
		get() = snapshot.version

	val entries: List<MediaSource>
		get() = snapshot.sources

	val updates = MutableSharedFlow<Unit>(
		replay = 1,
		onBufferOverflow = BufferOverflow.DROP_OLDEST,
	)

	fun publish(newSources: List<MediaSource>) {
		val sources = newSources.distinctBy { it.name }
		val name = HashMap<String, MediaSource>(sources.size * 2)
		val shortName = HashMap<String, MediaSource>(sources.size)
		for (source in sources) {
			if (!name.containsKey(source.name)) name[source.name] = source
			if (source is PluginMediaSource && !shortName.containsKey(source.sourceName)) {
				shortName[source.sourceName] = source
			}
		}
		snapshot = SourceSnapshot(
			sources = sources,
			version = snapshot.version + 1,
			byName = name,
			byShortName = shortName,
		)
		updates.tryEmit(Unit)
	}

	fun resolveByName(name: String): MediaSource? {
		val snap = snapshot
		return snap.byName[name] ?: snap.byShortName[name]
	}
}
