package org.draken.usanami.core

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.annotation.WorkerThread
import androidx.appcompat.app.AppCompatDelegate
import androidx.hilt.work.HiltWorkerFactory
import androidx.room.InvalidationTracker
import androidx.work.Configuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.internal.platform.PlatformRegistry
import org.conscrypt.Conscrypt
import org.draken.tsukimix.core.parser.external.RuntimeInitializer as RuntimeInit
import org.draken.usanami.core.db.MediaDatabase
import org.draken.usanami.core.os.AppValidator
import org.draken.usanami.core.model.PluginKeyResolver
import org.draken.usanami.core.parser.MediaDynamicRepository
import org.draken.usanami.filter.data.SavedFiltersRepository
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.ui.GlobalExceptionHandler
import org.draken.usanami.core.util.ext.processLifecycleScope
import org.draken.usanami.local.data.LocalStorageChanges
import org.draken.usanami.local.data.index.LocalMediaIndex
import org.draken.usanami.local.domain.model.LocalMedia
import org.draken.usanami.settings.work.WorkScheduleManager
import java.security.Security
import javax.inject.Inject
import javax.inject.Provider

open class BaseApp : Application(), Configuration.Provider {

	@Inject
	lateinit var databaseObserversProvider: Provider<Set<@JvmSuppressWildcards InvalidationTracker.Observer>>

	@Inject
	lateinit var activityLifecycleCallbacks: Set<@JvmSuppressWildcards ActivityLifecycleCallbacks>

	@Inject
	lateinit var database: Provider<MediaDatabase>

	@Inject
	lateinit var settings: AppSettings

	@Inject
	lateinit var workerFactory: HiltWorkerFactory

	@Inject
	lateinit var appValidator: AppValidator

	@Inject
	lateinit var workScheduleManager: WorkScheduleManager

	@Inject
	lateinit var savedFiltersRepository: SavedFiltersRepository

	@Inject
	lateinit var localMediaIndexProvider: Provider<LocalMediaIndex>

	@Inject
	lateinit var mangaDynamicRepository: MediaDynamicRepository

	@Inject
	lateinit var pluginKeyResolver: PluginKeyResolver

	@Inject
	lateinit var runtimeInit: dagger.Lazy<RuntimeInit>

	@Inject
	@LocalStorageChanges
	lateinit var localStorageChanges: MutableSharedFlow<LocalMedia?>

	override val workManagerConfiguration: Configuration
		get() = Configuration.Builder()
			.setWorkerFactory(workerFactory)
			.build()

	override fun onCreate() {
		super.onCreate()
		PlatformRegistry.applicationContext = this // TODO replace with OkHttp.initialize
		Thread.setDefaultUncaughtExceptionHandler(
			GlobalExceptionHandler(this, settings, Thread.getDefaultUncaughtExceptionHandler())
		)
		AppCompatDelegate.setDefaultNightMode(settings.theme)
		// TLS 1.3 support for Android < 10
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
			Security.insertProviderAt(Conscrypt.newProvider(), 1)
		}
		setupActivityLifecycleCallbacks()
		processLifecycleScope.launch(Dispatchers.Default) {
			setupDatabaseObservers()
			localStorageChanges.collect(localMediaIndexProvider.get())
		}

		processLifecycleScope.launch(Dispatchers.IO) {
			runCatching { runtimeInit.get().initialize() }
			mangaDynamicRepository.load(mangaDynamicRepository.getDir())
			withContext(Dispatchers.Default) {
				pluginKeyResolver.normalize(database.get(), savedFiltersRepository)
			}
		}
		workScheduleManager.init()
	}

	override fun attachBaseContext(base: Context) {
		super.attachBaseContext(base)
	}

	@WorkerThread
	private fun setupDatabaseObservers() {
		val tracker = database.get().invalidationTracker
		databaseObserversProvider.get().forEach {
			tracker.addObserver(it)
		}
	}

	private fun setupActivityLifecycleCallbacks() {
		activityLifecycleCallbacks.forEach {
			registerActivityLifecycleCallbacks(it)
		}
	}
}
