package org.draken.usanami.core.parser

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import org.draken.usanami.R
import org.draken.usanami.core.exceptions.PluginLoadException
import org.draken.usanami.core.model.MediaSourceRegistry
import org.draken.usanami.core.model.PluginMediaSource
import tsuki.MediaLoaderContext
import tsuki.MediaParser
import tsuki.model.MediaSource
import java.io.File
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import org.draken.tsukimix.core.parser.external.model.Anime as External

@Singleton
class MediaDynamicRepository
	@Inject
	constructor(
		@ApplicationContext private val context: Context,
	) {
		private val cL = ConcurrentHashMap<String, ClassLoader>()
		private val methodMap = ConcurrentHashMap<String, Method>()
		private val methodCache = ConcurrentHashMap<Pair<Method, Class<*>>, Method>()

		@Throws(Exception::class)
		fun load(pluginDir: File): List<PluginLoadException> {
			val dir = context.codeCacheDir.absolutePath
			val parent = context.classLoader
			val sources = mutableListOf<MediaSource>()
			val methods = mutableMapOf<String, Method>()
			val loaders = mutableMapOf<String, ClassLoader>()
			val e = mutableListOf<PluginLoadException>()

			if (!pluginDir.exists()) pluginDir.mkdirs()
			val cache = context.codeCacheDir
			cache.listFiles { it.name.startsWith("load_") && it.extension == "jar" }?.forEach {
				it.setWritable(true, true)
				it.delete()
			}

			val jarFiles = (pluginDir.listFiles { it.extension == "jar" } ?: emptyArray()).sortedBy { it.name }
			for (jar in jarFiles) {
				jar.setReadOnly()
				val temp = File(cache, "load_${jar.name.removeSuffix(".jar")}_${jar.lastModified()}.jar")
				try {
					jar.copyTo(temp, true)
					temp.setReadOnly()
				} catch (_: Throwable) {
					temp.delete()
				}
				val load = if (temp.exists()) temp else jar
				val cl = PluginClassLoader(load.absolutePath, dir, null, parent)
				try {
					val (factory, enumC, ctxC) =
						try {
							// New plugins use tsuki.* package
							Triple(
								cl.loadClass("tsuki.MangaParserFactoryKt"),
								cl.loadClass("tsuki.model.MangaParserSource"),
								cl.loadClass("tsuki.MediaLoaderContext"),
							)
						} catch (_: ClassNotFoundException) {
							// Oldest plugins use org.koitharu.kotatsu.parsers.*
							Triple(
								cl.loadClass("org.koitharu.kotatsu.parsers.MangaParserFactoryKt"),
								cl.loadClass("org.koitharu.kotatsu.parsers.model.MangaParserSource"),
								cl.loadClass("org.koitharu.kotatsu.parsers.MediaLoaderContext"),
							)
						}
					val parser = factory.getMethod("newParser", enumC, ctxC)
					enumC.enumConstants?.forEach { c ->
						if (c is MediaSource) {
							val w = PluginMediaSource(c, jar.name)
							sources.add(w)
							methods[w.name] = parser
						}
					}
					loaders[jar.name] = cl
				} catch (t: Throwable) {
					e.add(PluginLoadException(jar.name, t))
				}
			}
			methodMap.clear()
			methodCache.clear()
			cL.clear()
			methodMap.putAll(methods)
			cL.putAll(loaders)
			MediaSourceRegistry.publish(MediaSourceRegistry.sources.filterIsInstance<External>() + sources)
			return e
		}

		fun deletePlugin(name: String) {
			val dir = PluginFileLoader.pluginsDir(context)
			this.delete(name)
			load(dir)
		}

		fun delete(name: String) {
			val file = File(getDir(), name)
			if (file.exists()) {
				file.setWritable(true, true)
				file.delete()
			}
		}

		fun get(): List<String> =
			PluginFileLoader
				.pluginsDir(context)
				.listFiles { it.extension == "jar" }
				?.map { it.name } ?: emptyList()

		fun getDir() = PluginFileLoader.pluginsDir(context)

		/** Should not crash under any circumstances */
		@Throws(IOException::class)
		fun create(
			source: MediaSource,
			loaderContext: MediaLoaderContext,
		): MediaParser {
			val ps =
				resolve(source)
					?: throw IOException(context.getString(R.string.unsupported_source))
			val cl = cL[ps.jarName]
			val factoryMethod = methodMap[ps.name]
			if (cl == null || factoryMethod == null) throw IOException(context.getString(R.string.load_failed))
			val enumC =
				runCatching { cl.loadClass("tsuki.model.MangaParserSource") }
					.getOrElse { cl.loadClass("org.koitharu.kotatsu.parsers.model.MangaParserSource") }
			val constant =
				enumC.enumConstants?.firstOrNull { (it as MediaSource).name == ps.sourceName }
					?: throw IOException(context.getString(R.string.unsupported_source))
			val delegate =
				try {
					factoryMethod.invoke(null, constant, loaderContext)
				} catch (e: InvocationTargetException) {
					throw IOException(
						context.getString(R.string.error_occurred) +
							": ${e.targetException.message}",
						e.targetException,
					)
				} catch (e: IOException) {
					throw e
				} catch (e: Throwable) {
					throw IOException(context.getString(R.string.error_occurred) + ": ${e.message}", e)
				}
			return Proxy.newProxyInstance(MediaParser::class.java.classLoader, arrayOf(MediaParser::class.java)) { _, m, a ->
				when (m.name) {
					"toString" -> {
						"PluginParser[${ps.name}]"
					}

					"hashCode" -> {
						delegate.hashCode()
					}

					"equals" -> {
						delegate == a?.firstOrNull()
					}

					else -> {
						val args = a ?: emptyArray()
						try {
							val dm =
								methodCache.getOrPut(Pair(m, delegate.javaClass)) {
									findMethod(delegate.javaClass, m.name, m.parameterTypes)
								}
							dm.invoke(delegate, *args)
						} catch (e: InvocationTargetException) {
							throw e.targetException
						}
					}
				}
			} as MediaParser
		}

		private fun resolve(source: MediaSource): PluginMediaSource? {
			(source as? PluginMediaSource)?.let { return it }
			val sourceClassLoader = source.javaClass.classLoader
			val jarName = cL.entries.firstOrNull { it.value == sourceClassLoader }?.key
			val snap = MediaSourceRegistry.snapshot
			if (jarName != null) {
				val matching =
					snap.sources.firstOrNull {
						it is PluginMediaSource && it.jarName == jarName && it.sourceName == source.name
					} as? PluginMediaSource
				if (matching != null) return matching
			}
			return MediaSourceRegistry.resolveByName(source.name) as? PluginMediaSource
		}

		private fun findMethod(
			target: Class<*>,
			name: String,
			paramTypes: Array<Class<*>>,
		): Method {
			runCatching { return target.getMethod(name, *paramTypes) }
			val c = target.methods.filter { it.name == name && it.parameterCount == paramTypes.size }
			return when (c.size) {
				0 -> throw NoSuchMethodException(context.getString(R.string.operation_not_supported))
				1 -> c[0]
				else -> c.firstOrNull { matchesParams(it.parameterTypes, paramTypes) } ?: c[0]
			}
		}

		private fun matchesParams(
			a: Array<Class<*>>,
			b: Array<Class<*>>,
		): Boolean {
			if (a.size != b.size) return false
			for (i in a.indices) if (a[i].name != b[i].name) return false
			return true
		}
	}
