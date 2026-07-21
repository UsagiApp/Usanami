package org.draken.usanami.core.parser

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.AnimeSourceFactory
import org.draken.usanami.R
import org.draken.usanami.core.exceptions.PluginLoadException
import org.draken.usanami.core.model.MediaSourceRegistry
import org.draken.usanami.core.model.PluginMediaSource
import tsuki.MediaLoaderContext
import tsuki.MediaParser
import tsuki.config.ConfigKey
import tsuki.model.ContentType
import tsuki.model.MediaSource
import java.io.File
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaDynamicRepository @Inject constructor(
	@ApplicationContext private val context: Context,
) {
	private val cL = ConcurrentHashMap<String, ClassLoader>()
	private val methodMap = ConcurrentHashMap<String, Method>()
	private val methodCache = ConcurrentHashMap<Pair<Method, Class<*>>, Method>()
	private val animeSourceMap = ConcurrentHashMap<String, AnimeSource>()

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
			} catch (_: Throwable) { temp.delete() }
			val load = if (temp.exists()) temp else jar
			val cl = PluginClassLoader(load.absolutePath, dir, null, parent)
			try {
				// First try: Tsuki-style plugins
				val loaded = loadTsukiPlugin(cl, jar.name, sources, methods, loaders)
				if (!loaded) {
					// Second try: Aniyomi-style extensions
					loadAnimeSourcePlugin(cl, jar.name, sources, loaders)
				}
			} catch (t: Throwable) {
				e.add(PluginLoadException(jar.name, t))
			}
		}
		methodMap.clear()
		methodCache.clear()
		cL.clear()
		methodMap.putAll(methods)
		cL.putAll(loaders)
		MediaSourceRegistry.publish(sources)
		return e
	}

	/**
	 * Try to load a Tsuki-style plugin from the classloader.
	 * Returns true if successful, false if not a Tsuki plugin.
	 */
	private fun loadTsukiPlugin(
		cl: ClassLoader,
		jarName: String,
		sources: MutableList<MediaSource>,
		methods: MutableMap<String, Method>,
		loaders: MutableMap<String, ClassLoader>,
	): Boolean {
		return try {
			val (factory, enumC, ctxC) = try {
				// New plugins use tsuki.* package
				Triple(
					cl.loadClass("tsuki.MediaParserFactoryKt"),
					cl.loadClass("tsuki.model.MediaParserSource"),
					cl.loadClass("tsuki.MediaLoaderContext")
				)
			} catch (_: ClassNotFoundException) {
				// Oldest plugins use org.koitharu.kotatsu.parsers.*
				Triple(
					cl.loadClass("org.koitharu.kotatsu.parsers.MediaParserFactoryKt"),
					cl.loadClass("org.koitharu.kotatsu.parsers.model.MediaParserSource"),
					cl.loadClass("org.koitharu.kotatsu.parsers.MediaLoaderContext")
				)
			}
			val parser = factory.getMethod("newParser", enumC, ctxC)
			enumC.enumConstants?.forEach { c ->
				if (c is MediaSource) {
					val w = PluginMediaSource(c, jarName)
					sources.add(w)
					methods[w.name] = parser
				}
			}
			loaders[jarName] = cl
			true
		} catch (_: ClassNotFoundException) {
			false
		}
	}

	/**
	 * Try to load an Aniyomi-style AnimeSource extension from the classloader.
	 * Supports both single AnimeSource and AnimeSourceFactory patterns.
	 */
	private fun loadAnimeSourcePlugin(
		cl: ClassLoader,
		jarName: String,
		sources: MutableList<MediaSource>,
		loaders: MutableMap<String, ClassLoader>,
	) {
		val animeSourceClass = try {
			cl.loadClass("eu.kanade.tachiyomi.animesource.AnimeSource")
		} catch (_: ClassNotFoundException) {
			return // Not an Aniyomi extension
		}

		// Find all classes that implement AnimeSource
		val candidates = findAnimeSourceImplementations(cl, animeSourceClass)

		for (candidate in candidates) {
			val source = try {
				val instance = candidate.getDeclaredConstructor().newInstance()
				instance as AnimeSource
			} catch (_: Throwable) {
				continue
			}

			// Wrap as a MediaSource for the registry
			val mediaSource = AnimeSourceMediaSourceAdapter(source, jarName)
			sources.add(mediaSource)
			animeSourceMap[mediaSource.name] = source
		}

		loaders[jarName] = cl
	}

	/**
	 * Find classes implementing AnimeSource using ServiceLoader or reflection
	 */
	private fun findAnimeSourceImplementations(cl: ClassLoader, animeSourceClass: Class<*>): List<Class<*>> {
		val implementations = mutableListOf<Class<*>>()

		// Try ServiceLoader first
		try {
			val serviceLoaderClass = Class.forName("java.util.ServiceLoader")
			val loadMethod = serviceLoaderClass.getMethod("load", Class::class.java, ClassLoader::class.java)
			val serviceLoader = loadMethod.invoke(null, animeSourceClass, cl)
			val iteratorMethod = serviceLoaderClass.getMethod("iterator")
			val iterator = iteratorMethod.invoke(serviceLoader) as Iterator<*>
			while (iterator.hasNext()) {
				val provider = iterator.next()
				val providerClass = provider.javaClass
				val getMethod = providerClass.getMethod("get")
				val instance = getMethod.invoke(provider)
				implementations.add(instance.javaClass)
			}
		} catch (_: Throwable) {
			// ServiceLoader not available or failed, try reflection
		}

		// If ServiceLoader didn't find anything, scan for AnimeSourceFactory or direct implementations
		if (implementations.isEmpty()) {
			// Check for AnimeSourceFactory implementations
			try {
				val factoryClass = cl.loadClass("eu.kanade.tachiyomi.animesource.AnimeSourceFactory")
				val packageClasses = scanPackageForAnimeSource(cl, animeSourceClass)
				implementations.addAll(packageClasses)
			} catch (_: ClassNotFoundException) {
				// No factory found, continue scanning
			}

			// Also scan for direct AnimeSource implementations
			if (implementations.isEmpty()) {
				val packageClasses = scanPackageForAnimeSource(cl, animeSourceClass)
				implementations.addAll(packageClasses)
			}
		}

		return implementations
	}

	/**
	 * Scan package for AnimeSource implementations
	 */
	private fun scanPackageForAnimeSource(cl: ClassLoader, animeSourceClass: Class<*>): List<Class<*>> {
		val implementations = mutableListOf<Class<*>>()

		// Try common package patterns for extensions
		val packages = listOf(
			"eu.kanade.tachiyomi.animesource",
			"eu.kanade.tachiyomi.extension.anime",
			"eu.kanade.tachiyomi.extension",
		)

		for (pkg in packages) {
			try {
				val packageUrl = cl.getResource("$pkg/") ?: continue
				if (packageUrl.protocol != "jar") continue

				val jarConnection = packageUrl.openConnection() as java.net.JarURLConnection
				val jarFile = jarConnection.jarFile
				val entries = jarFile.entries()

				while (entries.hasMoreElements()) {
					val entry = entries.nextElement()
					if (entry.isDirectory || !entry.name.endsWith(".class")) continue

					val className = entry.name
						.replace('/', '.')
						.removeSuffix(".class")

					if (!className.startsWith(pkg)) continue

					val clazz = try {
						cl.loadClass(className)
					} catch (_: Throwable) {
						continue
					}

					if (animeSourceClass.isAssignableFrom(clazz) && !Modifier.isAbstract(clazz.modifiers)) {
						implementations.add(clazz)
					}
				}
			} catch (_: Throwable) {
				continue
			}
		}

		return implementations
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
		PluginFileLoader.pluginsDir(context).listFiles { it.extension == "jar" }?.map { it.name } ?: emptyList()

	fun getDir() = PluginFileLoader.pluginsDir(context)

	/** Should not crash under any circumstances */
	@Throws(IOException::class)
	fun create(source: MediaSource, loaderContext: MediaLoaderContext): MediaParser {
		val ps = resolve(source)
			?: throw IOException(context.getString(R.string.unsupported_source))

		// Check if this is an AnimeSource-based source
		val animeSource = animeSourceMap[ps.name]
		if (animeSource != null) {
			return AnimeSourceParser(
				delegate = animeSource,
				loaderContext = loaderContext,
				configKeyDomain = ConfigKey.Domain(extractDomain(animeSource)),
				isNsfw = source.contentType == ContentType.HENTAI,
			)
		}

		// Otherwise use the standard Tsuki plugin loading
		val cl = cL[ps.jarName]
		val factoryMethod = methodMap[ps.name]
		if (cl == null || factoryMethod == null) throw IOException(context.getString(R.string.load_failed))
		val enumC = runCatching { cl.loadClass("tsuki.model.MediaParserSource") }
			.getOrElse { cl.loadClass("org.koitharu.kotatsu.parsers.model.MediaParserSource") }
		val constant = enumC.enumConstants?.firstOrNull { (it as MediaSource).name == ps.sourceName }
			?: throw IOException(context.getString(R.string.unsupported_source))
		val delegate = try {
			factoryMethod.invoke(null, constant, loaderContext)
		} catch (e: InvocationTargetException) {
			throw IOException(context.getString(R.string.error_occurred)
				+ ": ${e.targetException.message}", e.targetException)
		} catch (e: IOException) { throw e } catch (e: Throwable) {
			throw IOException(context.getString(R.string.error_occurred) + ": ${e.message}", e)
		}
		return Proxy.newProxyInstance(MediaParser::class.java.classLoader, arrayOf(MediaParser::class.java)) { _, m, a ->
			when (m.name) {
				"toString" -> "PluginParser[${ps.name}]"
				"hashCode" -> delegate.hashCode()
				"equals" -> delegate == a?.firstOrNull()
				else -> {
					val args = a ?: emptyArray()
					try {
						val dm = methodCache.getOrPut(Pair(m, delegate.javaClass)) {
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

	private fun extractDomain(source: AnimeSource): String {
		// Try to extract domain from source name or use a placeholder
		return source.name.lowercase().replace("\\s+".toRegex(), "")
	}

	private fun resolve(source: MediaSource): PluginMediaSource? {
		(source as? PluginMediaSource)?.let { return it }
		val sourceClassLoader = source.javaClass.classLoader
		val jarName = cL.entries.firstOrNull { it.value == sourceClassLoader }?.key
		val snap = MediaSourceRegistry.snapshot
		if (jarName != null) {
			val matching = snap.sources.firstOrNull {
				it is PluginMediaSource && it.jarName == jarName && it.sourceName == source.name
			} as? PluginMediaSource
			if (matching != null) return matching
		}
		return MediaSourceRegistry.resolveByName(source.name) as? PluginMediaSource
	}

	private fun findMethod(target: Class<*>, name: String, paramTypes: Array<Class<*>>): Method {
		runCatching { return target.getMethod(name, *paramTypes) }
		val c = target.methods.filter { it.name == name && it.parameterCount == paramTypes.size }
		return when (c.size) {
			0 -> throw NoSuchMethodException(context.getString(R.string.operation_not_supported))
			1 -> c[0]
			else -> c.firstOrNull { matchesParams(it.parameterTypes, paramTypes) } ?: c[0]
		}
	}

	private fun matchesParams(a: Array<Class<*>>, b: Array<Class<*>>): Boolean {
		if (a.size != b.size) return false
		for (i in a.indices) if (a[i].name != b[i].name) return false
		return true
	}

	/**
	 * Wrapper that implements MediaSource for an AnimeSource
	 */
	private class AnimeSourceMediaSourceAdapter(
		private val delegate: AnimeSource,
		private val jarName: String,
	) : MediaSource {
		override val name: String = "$jarName:${delegate.name}"
		val sourceName: String get() = delegate.name
	}
}
