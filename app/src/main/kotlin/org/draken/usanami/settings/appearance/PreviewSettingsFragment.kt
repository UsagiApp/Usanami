package org.draken.usanami.settings.appearance

import android.os.Bundle
import androidx.preference.ListPreference
import dagger.hilt.android.AndroidEntryPoint
import org.draken.usanami.R
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.prefs.DetailsUiMode
import org.draken.usanami.core.ui.BasePreferenceFragment
import org.draken.usanami.core.util.ext.setDefaultValueCompat
import tsuki.util.names
import org.draken.usanami.settings.utils.PercentSummaryProvider
import org.draken.usanami.settings.utils.SliderPreference

@AndroidEntryPoint
class PreviewSettingsFragment :
    BasePreferenceFragment(R.string.details_appearance) {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.pref_details_appearance)

        findPreference<ListPreference>(AppSettings.KEY_DETAILS_UI)?.run {
            entryValues = DetailsUiMode.entries.names()
            setDefaultValueCompat(DetailsUiMode.MODERN.name)
        }

        findPreference<SliderPreference>(AppSettings.KEY_DETAILS_BACKDROP_BLUR_AMOUNT)
            ?.summaryProvider = PercentSummaryProvider()
    }
}
