package org.draken.usanami.reader.data

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stub kept for compilation compatibility.
 * Reader feature has been stripped for video player functionality.
 * Values are stored in the default shared preferences for backup/restore.
 */
@Deprecated("Reader feature removed - kept for compilation compatibility")
@Singleton
class TapGridSettings @Inject constructor(@ApplicationContext context: Context) {

	private val prefs = PreferenceManager.getDefaultSharedPreferences(context)

	fun getAllValues(): Map<String, Any?> = prefs.all

	fun upsertAll(values: Map<String, Any?>) {
		prefs.edit {
			for ((key, value) in values) {
				when (value) {
					is Boolean -> putBoolean(key, value)
					is Int -> putInt(key, value)
					is Long -> putLong(key, value)
					is Float -> putFloat(key, value)
					is String -> putString(key, value)
					is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
					null -> remove(key)
					else -> putString(key, value.toString())
				}
			}
		}
	}
}
