package org.draken.usanami.main.ui.welcome

import dagger.hilt.android.lifecycle.HiltViewModel
import org.draken.usanami.core.ui.BaseViewModel
import org.draken.usanami.explore.data.MangaSourcesRepository
import javax.inject.Inject

@HiltViewModel
class WelcomeViewModel @Inject constructor(
	private val repository: MangaSourcesRepository,
) : BaseViewModel() {

	init {
		// Mark sources badge as seen so the "new sources" badge
		// doesn't appear right after the welcome screen is dismissed
		launchJob {
			repository.clearNewSourcesBadge()
		}
	}
}
