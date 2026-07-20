package org.draken.usanami.explore.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.draken.usanami.core.util.ext.processLifecycleScope
import org.draken.usanami.BuildConfig
import org.draken.usanami.core.LocalizedAppContext
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.db.dao.MediaSourcesDao
import org.draken.usanami.core.db.entity.MediaSourceEntity
import org.draken.usanami.core.model.MediaSourceInfo
import org.draken.usanami.core.model.MediaSourceRegistry
import org.draken.usanami.core.model.PluginMediaSource
import org.draken.usanami.core.model.getTitle
import org.draken.usanami.core.model.isNsfw
import org.draken.usanami.core.parser.external.ExternalMediaSource
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.observeAsFlow
import org.draken.usanami.core.ui.util.ReversibleHandle
import org.draken.usanami.core.util.ext.flattenLatest
import tsuki.model.ContentType
import tsuki.model.MediaSource
import tsuki.network.CloudFlareHelper
import tsuki.util.mapNotNullToSet
import tsuki.util.mapToSet

import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaSourcesRepository @Inject constructor(
	@LocalizedAppContext private val context: Context,
	private val db: MediaDatabase,
	private val settings: AppSettings,
) {

	private var assimilatedVersion = -1
	private val dao: MediaSourcesDao
		get() = db.getSourcesDao()

	init {
		processLifecycleScope.launch(Dispatchers.IO) {
			assimilateNewSources()
			MediaSourceRegistry.updates.collect {
				assimilateNewSources()
			}
		}
	}

	val allMediaSources: List<MediaSource>
		get() = MediaSourceRegistry.sources

	suspend fun getEnabledSources(): List<MediaSource> {
		assimilateNewSources()
		val order = settings.sourcesSortOrder
		return dao.findAll(!settings.isAllSourcesEnabled, order).toSources(
			skipNsfwSources = settings.isNsfwContentDisabled,
			sortOrder = order,
			hideBrokenSources = settings.isBrokenSourcesHidden,
		).let { enabled ->
			val external = getExternalSources()
			val list = ArrayList<MediaSourceInfo>(enabled.size + external.size)
			external.mapTo(list) { MediaSourceInfo(it, isEnabled = true, isPinned = true) }
			list.addAll(enabled)
			list
		}
	}

	suspend fun getPinnedSources(): Set<MediaSource> {
		assimilateNewSources()
		val skipNsfw = settings.isNsfwContentDisabled
		val hideBroken = settings.isBrokenSourcesHidden
		return dao.findAllPinned().mapNotNullToSet {
			it.source.toMediaSourceOrNull()?.takeUnless { x ->
				(skipNsfw && x.isNsfw()) || (hideBroken && x.isBroken)
			}
		}
	}

	suspend fun getTopSources(limit: Int): List<MediaSource> {
		assimilateNewSources()
		return dao.findLastUsed(limit).toSources(
			skipNsfwSources = settings.isNsfwContentDisabled,
			sortOrder = null,
			hideBrokenSources = settings.isBrokenSourcesHidden,
		)
	}

	suspend fun getDisabledSources(): Set<MediaSource> {
		assimilateNewSources()
		if (settings.isAllSourcesEnabled) {
			return emptySet()
		}
		val result = allMediaSources.toMutableSet()
		if (settings.isNsfwContentDisabled) {
			result.removeAll { it.isNsfw() }
		}
		if (settings.isBrokenSourcesHidden) {
			result.removeAll { it.isBroken }
		}
		val enabled = dao.findAllEnabledNames()
		for (name in enabled) {
			val source = name.toMediaSourceOrNull() ?: continue
			result.remove(source)
		}
		return result
	}

	suspend fun queryParserSources(
		isDisabledOnly: Boolean,
		isNewOnly: Boolean,
		excludeBroken: Boolean,
		types: Set<ContentType>,
		query: String?,
		locale: String?,
		plugin: String?,
		sortOrder: SourcesSortOrder?,
	): List<MediaSource> {
		assimilateNewSources()
		val entities = dao.findAll().toMutableList()
		val hideBrokenSources = settings.isBrokenSourcesHidden
		if (isDisabledOnly && !settings.isAllSourcesEnabled) {
			entities.removeAll { it.isEnabled }
		}
		if (isNewOnly) {
			entities.retainAll { it.addedIn == BuildConfig.VERSION_CODE }
		}
		val sources = entities.toSources(
			skipNsfwSources = settings.isNsfwContentDisabled,
			sortOrder = sortOrder,
			hideBrokenSources = hideBrokenSources,
		).run {
			mapNotNullTo(ArrayList(size)) { it.mangaSource }
		}
		if (locale != null) {
			sources.retainAll { it.locale == locale }
		}
		if (excludeBroken && !hideBrokenSources) {
			sources.removeAll { it.isBroken }
		}
		if (plugin != null) {
			sources.retainAll {
				val ps = it as? PluginMediaSource ?: (it as? MediaSourceInfo)?.mangaSource as? PluginMediaSource
				ps?.jarName == plugin
			}
		}
		if (types.isNotEmpty()) {
			sources.retainAll { it.contentType in types }
		}
		if (!query.isNullOrEmpty()) {
			sources.retainAll {
				it.getTitle(context).contains(query, ignoreCase = true) || it.name.contains(query, ignoreCase = true)
			}
		}
		return sources
	}

	private val registryUpdates: Flow<Unit>
		get() = MediaSourceRegistry.updates.onStart { emit(Unit) }

	fun observeIsEnabled(source: MediaSource): Flow<Boolean> {
		return dao.observeIsEnabled(source.name)
	}

	fun observeEnabledSourcesCount(): Flow<Int> {
		return combine(
			observeIsNsfwDisabled(),
			observeHideBrokenSources(),
			observeAllEnabled().flatMapLatest { isAllSourcesEnabled ->
				dao.observeAll(!isAllSourcesEnabled, SourcesSortOrder.MANUAL)
			},
			registryUpdates,
		) { skipNsfw, hideBroken, sources, _ ->
			sources.count {
				it.source.toMediaSourceOrNull()?.let { s ->
					(!skipNsfw || !s.isNsfw()) && (!hideBroken || !s.isBroken)
				} == true
			}
		}.distinctUntilChanged()
	}

	fun observeAvailableSourcesCount(): Flow<Int> {
		return combine(
			observeIsNsfwDisabled(),
			observeHideBrokenSources(),
			observeAllEnabled().flatMapLatest { isAllSourcesEnabled ->
				dao.observeAll(!isAllSourcesEnabled, SourcesSortOrder.MANUAL)
			},
			registryUpdates,
		) { skipNsfw, hideBroken, enabledSources, _ ->
			val enabled = enabledSources.mapToSet { it.source }
			allMediaSources.count { x ->
				x.name !in enabled && (!skipNsfw || !x.isNsfw()) && (!hideBroken || !x.isBroken)
			}
		}.distinctUntilChanged()
	}

	fun observeEnabledSources(): Flow<List<MediaSourceInfo>> = combine(
		observeIsNsfwDisabled(),
		observeHideBrokenSources(),
		observeAllEnabled(),
		observeSortOrder(),
		registryUpdates,
	) { skipNsfw, hideBroken, allEnabled, order, _ ->
		dao.observeAll(!allEnabled, order).map {
			it.toSources(skipNsfw, order, hideBroken)
		}
	}.flattenLatest().combine(observeExternalSources()) { enabled, external ->
		val list = ArrayList<MediaSourceInfo>(enabled.size + external.size)
		external.mapTo(list) { MediaSourceInfo(it, isEnabled = true, isPinned = true) }
		list.addAll(enabled)
		list
	}

	fun observeAll(): Flow<List<Pair<MediaSource, Boolean>>> = combine(
		dao.observeAll(),
		registryUpdates,
	) { entities, _ ->
		val result = ArrayList<Pair<MediaSource, Boolean>>(entities.size)
		for (entity in entities) {
			val source = entity.source.toMediaSourceOrNull() ?: continue
			if (source in allMediaSources) {
				result.add(source to entity.isEnabled)
			}
		}
		result
	}

	suspend fun setSourcesEnabled(sources: Collection<MediaSource>, isEnabled: Boolean): ReversibleHandle {
		setSourcesEnabledImpl(sources, isEnabled)
		return ReversibleHandle {
			setSourcesEnabledImpl(sources, !isEnabled)
		}
	}

	suspend fun disableAllSources() {
		db.withTransaction {
			assimilateNewSources()
			dao.disableAllSources()
		}
	}

	suspend fun setPositions(sources: List<MediaSource>) {
		db.withTransaction {
			for ((index, item) in sources.withIndex()) {
				dao.setSortKey(item.name, index)
			}
		}
	}

	fun observeHasNewSources(): Flow<Boolean> = combine(
		observeIsNsfwDisabled(),
		registryUpdates,
	) { skipNsfw, _ ->
		val sources = dao.findAllFromVersion(BuildConfig.VERSION_CODE).toSources(
			skipNsfwSources = skipNsfw,
			sortOrder = null,
			hideBrokenSources = settings.isBrokenSourcesHidden,
		)
		sources.isNotEmpty() && sources.size != allMediaSources.size
	}

	fun observeHasNewSourcesForBadge(): Flow<Boolean> = combine(
		settings.observeAsFlow(AppSettings.KEY_SOURCES_VERSION) { sourcesVersion },
		observeIsNsfwDisabled(),
		observeHideBrokenSources(),
		registryUpdates,
	) { version, skipNsfw, hideBroken, _ ->
		if (version < BuildConfig.VERSION_CODE) {
			val sources = dao.findAllFromVersion(version).toSources(
				skipNsfwSources = skipNsfw,
				sortOrder = null,
				hideBrokenSources = hideBroken,
			)
			sources.isNotEmpty()
		} else {
			false
		}
	}

	fun clearNewSourcesBadge() {
		settings.sourcesVersion = BuildConfig.VERSION_CODE
	}

	private suspend fun assimilateNewSources(): Boolean {
		if (MediaSourceRegistry.sources.isEmpty()) {
			return false // No plugins loaded yet, preserve existing DB records
		}
		val currentVersion = MediaSourceRegistry.version
		if (assimilatedVersion == currentVersion) {
			return false
		}
		assimilatedVersion = currentVersion
		val new = getNewSources()
		if (new.isEmpty()) {
			return false
		}
		var maxSortKey = dao.getMaxSortKey()
		val isAllEnabled = settings.isAllSourcesEnabled
		val entities = new.map { x ->
			MediaSourceEntity(
				source = x.name,
				isEnabled = isAllEnabled,
				sortKey = ++maxSortKey,
				addedIn = BuildConfig.VERSION_CODE,
				lastUsedAt = 0,
				isPinned = false,
				cfState = CloudFlareHelper.PROTECTION_NOT_DETECTED,
			)
		}
		dao.insertIfAbsent(entities)
		return true
	}

	suspend fun setIsPinned(sources: Collection<MediaSource>, isPinned: Boolean): ReversibleHandle {
		setSourcesPinnedImpl(sources, isPinned)
		return ReversibleHandle {
			setSourcesEnabledImpl(sources, !isPinned)
		}
	}

	suspend fun trackUsage(source: MediaSource) {
		if (!settings.isIncognitoModeEnabled(source.isNsfw())) {
			dao.setLastUsed(source.name, System.currentTimeMillis())
		}
	}

	private suspend fun setSourcesEnabledImpl(sources: Collection<MediaSource>, isEnabled: Boolean) {
		if (sources.size == 1) { // fast path
			dao.setEnabled(sources.first().name, isEnabled)
			return
		}
		db.withTransaction {
			for (source in sources) {
				dao.setEnabled(source.name, isEnabled)
			}
		}
	}

	private suspend fun getNewSources(): MutableSet<out MediaSource> {
		val entities = dao.findAll()
		val result = allMediaSources.toMutableSet()
		for (e in entities) {
			result.remove(e.source.toMediaSourceOrNull() ?: continue)
		}
		return result
	}

	private suspend fun setSourcesPinnedImpl(sources: Collection<MediaSource>, isPinned: Boolean) {
		if (sources.size == 1) { // fast path
			dao.setPinned(sources.first().name, isPinned)
			return
		}
		db.withTransaction {
			for (source in sources) {
				dao.setPinned(source.name, isPinned)
			}
		}
	}

	private fun observeExternalSources(): Flow<List<ExternalMediaSource>> {
		return callbackFlow {
			val receiver = object : BroadcastReceiver() {
				override fun onReceive(context: Context?, intent: Intent?) {
					trySendBlocking(intent)
				}
			}
			ContextCompat.registerReceiver(
				context,
				receiver,
				IntentFilter().apply {
					addAction(Intent.ACTION_PACKAGE_ADDED)
					addAction(Intent.ACTION_PACKAGE_VERIFIED)
					addAction(Intent.ACTION_PACKAGE_REPLACED)
					addAction(Intent.ACTION_PACKAGE_REMOVED)
					addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
					addDataScheme("package")
				},
				ContextCompat.RECEIVER_EXPORTED,
			)
			awaitClose { context.unregisterReceiver(receiver) }
		}.onStart {
			emit(null)
		}.map {
			getExternalSources()
		}.distinctUntilChanged()
			.conflate()
	}

	fun getExternalSources(): List<ExternalMediaSource> = context.packageManager.queryIntentContentProviders(
		Intent("app.kotatsu.parser.PROVIDE_MANGA"), 0,
	).map { resolveInfo ->
		ExternalMediaSource(
			packageName = resolveInfo.providerInfo.packageName,
			authority = resolveInfo.providerInfo.authority,
		)
	}

	private fun List<MediaSourceEntity>.toSources(
		skipNsfwSources: Boolean,
		sortOrder: SourcesSortOrder?,
		hideBrokenSources: Boolean,
	): MutableList<MediaSourceInfo> {
		val isAllEnabled = settings.isAllSourcesEnabled
		val result = ArrayList<MediaSourceInfo>(size)
		for (entity in this) {
			val source = entity.source.toMediaSourceOrNull() ?: continue
			if (skipNsfwSources && source.isNsfw()) {
				continue
			}
			if (hideBrokenSources && source.isBroken) {
				continue
			}
			result.add(
				MediaSourceInfo(
					mangaSource = source,
					isEnabled = entity.isEnabled || isAllEnabled,
					isPinned = entity.isPinned,
				),
			)
		}
		if (sortOrder == SourcesSortOrder.ALPHABETIC) {
			result.sortWith(compareBy<MediaSourceInfo> { !it.isPinned }.thenBy { it.getTitle(context) })
		}
		return result
	}

	private fun observeIsNsfwDisabled() = settings.observeAsFlow(AppSettings.KEY_DISABLE_NSFW) {
		isNsfwContentDisabled
	}

	private fun observeHideBrokenSources() = settings.observeAsFlow(AppSettings.KEY_SOURCES_HIDE_BROKEN) {
		isBrokenSourcesHidden
	}

	private fun observeSortOrder() = settings.observeAsFlow(AppSettings.KEY_SOURCES_ORDER) {
		sourcesSortOrder
	}

	private fun observeAllEnabled() = settings.observeAsFlow(AppSettings.KEY_SOURCES_ENABLED_ALL) {
		isAllSourcesEnabled
	}

	private fun String.toMediaSourceOrNull(): MediaSource? = MediaSourceRegistry.resolveByName(this)
}
