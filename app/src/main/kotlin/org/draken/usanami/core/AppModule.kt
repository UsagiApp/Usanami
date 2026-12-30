package org.draken.usanami.core

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.SearchRecentSuggestions
import android.text.Html
import androidx.collection.arraySetOf
import androidx.core.content.ContextCompat
import androidx.room.InvalidationTracker
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowRgb565
import coil3.svg.SvgDecoder
import coil3.util.DebugLogger
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.ElementsIntoSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.OkHttpClient
import org.draken.tsukimix.core.parser.external.ExtRuntime
import org.draken.tsukimix.core.parser.external.ExtensionProvider
import org.draken.tsukimix.core.parser.external.NativeExtManager
import org.draken.tsukimix.core.parser.external.RuntimeInitializer
import org.draken.tsukimix.core.parser.external.model.Anime
import org.draken.usanami.BuildConfig
import org.draken.usanami.backups.domain.BackupObserver
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.exceptions.resolve.CaptchaHandler
import org.draken.usanami.core.image.AvifImageDecoder
import org.draken.usanami.core.image.CbzFetcher
import org.draken.usanami.core.image.ExternalSourceFetcher
import org.draken.usanami.core.image.MediaSourceHeaderInterceptor
import org.draken.usanami.core.model.MediaSourceRegistry
import org.draken.usanami.core.network.BaseHttpClient
import org.draken.usanami.core.network.MediaHttpClient
import org.draken.usanami.core.network.imageproxy.ImageProxyInterceptor
import org.draken.usanami.core.os.AppShortcutManager
import org.draken.usanami.core.os.NetworkState
import org.draken.usanami.core.network.webview.WebViewExecutor
import org.draken.usanami.core.parser.MediaLoaderContextImpl
import org.draken.usanami.core.parser.favicon.FaviconFetcher
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.ui.image.CoilImageGetter
import org.draken.usanami.core.ui.util.ActivityRecreationHandle
import org.draken.usanami.core.util.FileSize
import org.draken.usanami.core.util.ext.connectivityManager
import org.draken.usanami.core.util.ext.isLowRamDevice
import org.draken.usanami.details.ui.pager.pages.MediaPageFetcher
import org.draken.usanami.details.ui.pager.pages.MediaPageKeyer
import org.draken.usanami.local.data.CacheDir
import org.draken.usanami.local.data.FaviconCache
import org.draken.usanami.local.data.LocalStorageCache
import org.draken.usanami.local.data.LocalStorageChanges
import org.draken.usanami.local.data.PageCache
import org.draken.usanami.local.domain.model.LocalMedia
import org.draken.usanami.main.domain.CoverRestoreInterceptor
import org.draken.usanami.main.ui.protect.AppProtectHelper
import org.draken.usanami.main.ui.protect.ScreenshotPolicyHelper
import tsuki.MediaLoaderContext
import tsuki.network.UserAgents
import org.draken.usanami.search.ui.MediaSuggestionsProvider
import org.draken.usanami.sync.domain.SyncController
import org.draken.usanami.widget.WidgetUpdater
import javax.inject.Provider
import javax.inject.Singleton
import org.draken.tsukimix.core.parser.external.ExtensionBridge as Bridge
import org.draken.tsukimix.core.parser.external.ExtensionLoader as Loader
import org.draken.tsukimix.core.parser.external.ExtensionManager as Manager
import org.draken.usanami.core.model.DirectExternalPluginMetadata as Metadata

@Module
@InstallIn(SingletonComponent::class)
interface AppModule {

	@Binds
	fun bindMediaLoaderContext(mangaLoaderContextImpl: MediaLoaderContextImpl): MediaLoaderContext

	@Binds
	fun bindImageGetter(coilImageGetter: CoilImageGetter): Html.ImageGetter

	companion object {

		@Provides
		@LocalizedAppContext
		fun provideLocalizedContext(
			@ApplicationContext context: Context,
		): Context = ContextCompat.getContextForLanguage(context)

		@Provides
		@Singleton
		fun provideNetworkState(
			@ApplicationContext context: Context,
			settings: AppSettings,
		) = NetworkState(context.connectivityManager, settings)

		@Provides
		@Singleton
		fun provideMediaDatabase(
			@ApplicationContext context: Context,
		): MediaDatabase = MediaDatabase(context)

		@Provides
		@Singleton
		fun provideCoil(
			@LocalizedAppContext context: Context,
			@MediaHttpClient okHttpClientProvider: Provider<OkHttpClient>,
			faviconFetcherFactory: FaviconFetcher.Factory,
			imageProxyInterceptor: ImageProxyInterceptor,
			pageFetcherFactory: MediaPageFetcher.Factory,
			coverRestoreInterceptor: CoverRestoreInterceptor,
			networkStateProvider: Provider<NetworkState>,
			captchaHandler: CaptchaHandler,
		): ImageLoader {
			val diskCacheFactory = {
				val rootDir = context.externalCacheDir ?: context.cacheDir
				DiskCache.Builder()
					.directory(rootDir.resolve(CacheDir.THUMBS.dir))
					.build()
			}
			val okHttpClientLazy = lazy {
				okHttpClientProvider.get().newBuilder().cache(null).build()
			}
			return ImageLoader.Builder(context)
				.interceptorCoroutineContext(Dispatchers.Default)
				.diskCache(diskCacheFactory)
				.logger(if (BuildConfig.DEBUG) DebugLogger() else null)
				.allowRgb565(context.isLowRamDevice())
				.eventListener(captchaHandler)
				.components {
					add(ExternalSourceFetcher.Factory())
					add(
						OkHttpNetworkFetcherFactory(
							callFactory = okHttpClientLazy::value,
							connectivityChecker = { networkStateProvider.get() },
						),
					)
					if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
						add(AnimatedImageDecoder.Factory())
					} else {
						add(GifDecoder.Factory())
					}
					add(SvgDecoder.Factory())
					add(CbzFetcher.Factory())
					add(AvifImageDecoder.Factory())
					add(faviconFetcherFactory)
					add(MediaPageKeyer())
					add(pageFetcherFactory)
					add(imageProxyInterceptor)
					add(coverRestoreInterceptor)
					add(MediaSourceHeaderInterceptor())
				}.build()
		}

		@Provides
		fun provideSearchSuggestions(
			@ApplicationContext context: Context,
		): SearchRecentSuggestions = MediaSuggestionsProvider.createSuggestions(context)

		@Provides
		@ElementsIntoSet
		fun provideDatabaseObservers(
			widgetUpdater: WidgetUpdater,
			appShortcutManager: AppShortcutManager,
			backupObserver: BackupObserver,
			syncController: SyncController,
		): Set<@JvmSuppressWildcards InvalidationTracker.Observer> = arraySetOf(
			widgetUpdater,
			appShortcutManager,
			backupObserver,
			syncController,
		)

		@Provides
		@ElementsIntoSet
		fun provideActivityLifecycleCallbacks(
			appProtectHelper: AppProtectHelper,
			activityRecreationHandle: ActivityRecreationHandle,
			screenshotPolicyHelper: ScreenshotPolicyHelper,
		): Set<@JvmSuppressWildcards Application.ActivityLifecycleCallbacks> = arraySetOf(
			appProtectHelper,
			activityRecreationHandle,
			screenshotPolicyHelper,
		)

		@Provides
		@Singleton
		@LocalStorageChanges
		fun provideMutableLocalStorageChangesFlow(): MutableSharedFlow<LocalMedia?> = MutableSharedFlow()

		@Provides
		@LocalStorageChanges
		fun provideLocalStorageChangesFlow(
			@LocalStorageChanges flow: MutableSharedFlow<LocalMedia?>,
		): SharedFlow<LocalMedia?> = flow.asSharedFlow()

		@Provides
		fun provideWorkManager(
			@ApplicationContext context: Context,
		): WorkManager = WorkManager.getInstance(context)

		@Provides
		@Singleton
		@PageCache
		fun providePageCache(
			@ApplicationContext context: Context,
		) = LocalStorageCache(
			context = context,
			dir = CacheDir.PAGES,
			defaultSize = FileSize.MEGABYTES.convert(200, FileSize.BYTES),
			minSize = FileSize.MEGABYTES.convert(20, FileSize.BYTES),
		)

		@Provides
		@Singleton
		@FaviconCache
		fun provideFaviconCache(
			@ApplicationContext context: Context,
		) = LocalStorageCache(
			context = context,
			dir = CacheDir.FAVICONS,
			defaultSize = FileSize.MEGABYTES.convert(8, FileSize.BYTES),
			minSize = FileSize.MEGABYTES.convert(2, FileSize.BYTES),
		)

		@Provides
		@Singleton
		fun provideInjektBridge(
			@ApplicationContext context: Context,
			@MediaHttpClient httpClient: OkHttpClient,
			webViewExecutor: WebViewExecutor,
		): Bridge =
			Bridge(
				context = context,
				httpClient = httpClient,
				defaultUserAgentProvider = {
					webViewExecutor.defaultUserAgent
						?.replace(Regex("; Android .*?\\)"), "; Android 16; K)")
						?.replace(Regex("Version/.* Chrome/"), "Chrome/")
						?: UserAgents.CHROME_MOBILE
				},
				javaScriptEvaluator = { script -> webViewExecutor.evaluateJs(null, script) },
			)

		@Provides
		@Singleton
		fun provideExternalLoader(injektBridge: Provider<Bridge>): Loader = Loader { injektBridge.get() }

		@Provides
		@Singleton
		fun provideExternalManager(
			@ApplicationContext context: Context,
			loader: Loader,
		): Manager = Manager(context, loader)

		@Provides
		@Singleton
		fun provideNativeExtManager(
			@ApplicationContext context: Context,
			@BaseHttpClient httpClient: OkHttpClient,
			injektBridge: Bridge,
		): NativeExtManager = NativeExtManager(context, httpClient, injektBridge)

		@Provides
		@Singleton
		fun provideExtensionProvider(
			@ApplicationContext context: Context,
			@BaseHttpClient httpClient: OkHttpClient,
		): ExtensionProvider = ExtensionProvider(context, httpClient)

		@Provides
		@Singleton
		fun provideExtRuntime(
			installedManager: Manager,
			directManager: NativeExtManager,
			catalogProvider: ExtensionProvider,
			database: MediaDatabase,
			settings: AppSettings,
		): ExtRuntime =
			ExtRuntime(
				installedManager = installedManager,
				directManager = directManager,
				disabledSourceProvider =
					{
						if (settings.isAllSourcesEnabled) {
							emptySet()
						} else {
							database
								.getSourcesDao()
								.findAll()
								.asSequence()
								.filterNot { it.isEnabled }
								.map { it.source }
								.toSet()
						}
					},
				sourcesPublisher =
					{ sources ->
						Metadata.update(directManager.installed.value) { catalogProvider.repositoryName(it) }
						val non = MediaSourceRegistry.sources.filterNot { it is Anime }
						MediaSourceRegistry.publish(non + sources)
					},
			)

		@Provides
		@Singleton
		fun provideExtRuntimeInitializer(
			extRuntime: Provider<ExtRuntime>,
		): RuntimeInitializer = RuntimeInitializer { extRuntime.get() }
	}
}
