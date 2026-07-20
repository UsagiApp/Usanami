package org.draken.usanami.local.domain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import org.draken.usanami.core.model.isLocal
import org.draken.usanami.local.data.index.LocalMediaIndex
import tsuki.model.Media

abstract class LocalObserveMapper<E : Any, R : Any>(
	private val localMediaIndex: LocalMediaIndex,
) {

	protected fun Flow<Collection<E>>.mapToLocal() = onStart {
		localMediaIndex.updateIfRequired()
	}.mapLatest {
		it.mapToLocal()
	}

	private suspend fun Collection<E>.mapToLocal(): List<R> = coroutineScope {
		val dispatcher = Dispatchers.IO.limitedParallelism(6)
		map { item ->
			val m = toMedia(item)
			async(dispatcher) {
				val mapped = if (m.isLocal) {
					m
				} else {
					localMediaIndex.get(m.id, withDetails = false)?.manga
				}
				mapped?.let { mm -> toResult(item, mm) }
			}
		}.awaitAll().filterNotNull()
	}

	protected abstract fun toMedia(e: E): Media

	protected abstract fun toResult(e: E, manga: Media): R
}
