package org.draken.usanami.settings.sources

import android.content.SharedPreferences
import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.HttpUrl
import org.draken.tsukimix.core.parser.external.ExtRuntime
import org.draken.usanami.R
import org.draken.usanami.core.model.MediaSource
import org.draken.usanami.core.model.MediaSourceRegistry
import org.draken.usanami.core.model.resolve
import org.draken.usanami.core.nav.AppRouter
import org.draken.usanami.core.network.cookies.MutableCookieJar
import org.draken.usanami.core.parser.CachingMediaRepository
import org.draken.usanami.core.parser.MediaParserRepository
import org.draken.usanami.core.parser.MediaRepository
import org.draken.usanami.core.prefs.SourceSettings
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.core.ui.util.ReversibleAction
import org.draken.usanami.core.util.ext.MutableEventFlow
import org.draken.usanami.core.util.ext.call
import org.draken.usanami.explore.data.MediaSourcesRepository
import tsuki.MediaParserAuthProvider
import tsuki.exception.AuthRequiredException
import javax.inject.Inject
import org.draken.tsukimix.core.parser.external.model.Anime as ExternalSource

@HiltViewModel
class SourceSettingsViewModel
	@Inject
	constructor(
		savedStateHandle: SavedStateHandle,
		mediaRepositoryFactory: MediaRepository.Factory,
		private val cookieJar: MutableCookieJar,
		private val mediaSourcesRepository: MediaSourcesRepository,
		private val extRuntime: ExtRuntime,
	) : BaseViewModel(),
		SharedPreferences.OnSharedPreferenceChangeListener {
		val source = MediaSource(savedStateHandle.get<String>(AppRouter.KEY_SOURCE)).resolve()
		val repository = mediaRepositoryFactory.create(source)

		val onActionDone = MutableEventFlow<ReversibleAction>()
		val username = MutableStateFlow<String?>(null)
		val isAuthorized = MutableStateFlow<Boolean?>(null)
		val browserUrl = MutableStateFlow<String?>(null)
		val isEnabled = mediaSourcesRepository.observeIsEnabled(source)
		private var usernameLoadJob: Job? = null

		init {
			when (repository) {
				is MediaParserRepository -> {
					browserUrl.value = "https://${repository.domain}"
					repository.getConfig().subscribe(this)
					loadUsername(repository.getAuthProvider())
				}

				is org.draken.usanami.core.parser.external.tachiyomi.ExternalMediaRepository -> {
					browserUrl.value = repository.getBrowserUrl()
					repository.getSettingsPreferences().registerOnSharedPreferenceChangeListener(this)
				}
			}
		}

		override fun onCleared() {
			when (repository) {
				is MediaParserRepository -> {
					repository.getConfig().unsubscribe(this)
				}

				is org.draken.usanami.core.parser.external.tachiyomi.ExternalMediaRepository -> {
					repository.getSettingsPreferences().unregisterOnSharedPreferenceChangeListener(this)
				}
			}
			super.onCleared()
		}

		override fun onSharedPreferenceChanged(
			sharedPreferences: SharedPreferences?,
			key: String?,
		) {
			if (repository is CachingMediaRepository) {
				if (key != SourceSettings.KEY_SLOWDOWN && key != SourceSettings.KEY_SORT_ORDER) {
					repository.invalidateCache()
				}
			}
			if (repository is MediaParserRepository) {
				if (key == SourceSettings.KEY_DOMAIN) {
					browserUrl.value = "https://${repository.domain}"
				}
			}
			if (repository is org.draken.usanami.core.parser.external.tachiyomi.ExternalMediaRepository && key == SourceSettings.KEY_DOMAIN) {
				repository.refreshDomainOverride()
				browserUrl.value = repository.getBrowserUrl()
			}
		}

		fun onResume() {
			if (usernameLoadJob?.isActive != true && repository is MediaParserRepository) {
				loadUsername(repository.getAuthProvider())
			}
		}

		fun clearCookies() {
			if (repository !is MediaParserRepository) return
			launchLoadingJob(Dispatchers.Default) {
				val url =
					HttpUrl
						.Builder()
						.scheme("https")
						.host(repository.domain)
						.build()
				cookieJar.removeCookies(url, null)
				onActionDone.call(ReversibleAction(R.string.cookies_cleared, null))
				loadUsername(repository.getAuthProvider())
			}
		}

		fun setEnabled(value: Boolean) {
			launchJob(Dispatchers.Default) {
				mediaSourcesRepository.setSourcesEnabled(setOf(source), value)
				extRuntime.ensureReady(forceRefresh = true)
			}
		}

		fun publish() {
			val e = MediaSourceRegistry.sources.filterNot { it is ExternalSource }
			MediaSourceRegistry.publish(e + extRuntime.getActiveSources())
		}

		private fun loadUsername(authProvider: MediaParserAuthProvider?) {
			launchLoadingJob(Dispatchers.Default) {
				try {
					username.value = null
					isAuthorized.value = null
					isAuthorized.value = authProvider?.isAuthorized()
					username.value = authProvider?.getUsername()
				} catch (_: AuthRequiredException) {
				}
			}
		}
	}
