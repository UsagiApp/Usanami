package org.draken.usanami.core.parser

import org.draken.usanami.core.cache.MemoryContentCache
import org.draken.usanami.core.model.TestMangaSource
import tsuki.MangaLoaderContext

@Suppress("unused")
class TestMangaRepository(
	private val loaderContext: MangaLoaderContext,
	cache: MemoryContentCache
) : EmptyMangaRepository(TestMangaSource)
