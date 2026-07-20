package org.draken.usanami.search.ui.suggestion

import android.text.TextWatcher
import android.widget.TextView
import tsuki.model.Media
import tsuki.model.MediaSource
import tsuki.model.MediaTag
import org.draken.usanami.search.domain.SearchKind

interface SearchSuggestionListener : TextWatcher, TextView.OnEditorActionListener {

	fun onMediaClick(manga: Media)

	fun onQueryClick(query: String, kind: SearchKind, submit: Boolean)

	fun onSourceToggle(source: MediaSource, isEnabled: Boolean)

	fun onSourceClick(source: MediaSource)

	fun onTagClick(tag: MediaTag)
}
