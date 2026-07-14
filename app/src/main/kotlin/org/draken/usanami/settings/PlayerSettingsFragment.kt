package org.draken.usanami.settings

import android.os.Bundle
import dagger.hilt.android.AndroidEntryPoint
import org.draken.usanami.R
import org.draken.usanami.core.ui.BasePreferenceFragment

@AndroidEntryPoint
class PlayerSettingsFragment :
	BasePreferenceFragment(R.string.player_settings) {

	override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
		addPreferencesFromResource(R.xml.pref_player)
	}
}
