package org.draken.usanami.core.model

import android.content.Context
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.style.ImageSpan
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.text.inSpans
import org.draken.usanami.R
import org.draken.usanami.core.parser.external.ExternalMediaSource
import org.draken.usanami.core.util.ext.getDisplayName
import org.draken.usanami.core.util.ext.toLocale
import org.draken.usanami.core.util.ext.toLocaleOrNull
import tsuki.model.ContentType
import tsuki.model.MediaSource
import tsuki.util.splitTwoParts
import java.util.Locale

data class PluginMediaSource(val delegate: MediaSource, val jarName: String) : MediaSource {
    override val name: String
        get() = "$jarName:${delegate.name}"

    val sourceName: String
        get() = delegate.name

    override val locale: String
        get() = delegate.locale

    override val contentType: ContentType
        get() = delegate.contentType

    override val title: String
        get() = delegate.title

    override val isBroken: Boolean
        get() = delegate.isBroken
}

data object LocalMediaSource : MediaSource {
	override val name = "LOCAL"
}

data object UnknownMediaSource : MediaSource {
	override val name = "UNKNOWN"
}

data class UnresolvedMediaSource(override val name: String) : MediaSource {
    override val locale: String get() = ""
    override val contentType: ContentType get() = ContentType.OTHER
    override val title: String get() = name
    override val isBroken: Boolean get() = true
}

data object TestMediaSource : MediaSource {
	override val name = "TEST"
}

fun MediaSource(name: String?): MediaSource {
	when (name ?: return UnknownMediaSource) {
		UnknownMediaSource.name -> return UnknownMediaSource
		LocalMediaSource.name -> return LocalMediaSource
		TestMediaSource.name -> return TestMediaSource
	}
	if (name.startsWith("content:")) {
		val parts = name.substringAfter(':').splitTwoParts('/') ?: return UnknownMediaSource
		return ExternalMediaSource(packageName = parts.first, authority = parts.second)
	}
	MediaSourceRegistry.resolveByName(name)?.let { return it }
	// Backward compatibility for loaded database items saved as '1.jar:MANGADEX'
	if (name.contains(':')) {
		val name = name.substringAfter(":")
		MediaSourceRegistry.resolveByName(name)?.let { return it }
	}
	return UnresolvedMediaSource(name)
}

fun String.toBackupSourceName(): String {
	return when (val src = MediaSource(this)) {
		is PluginMediaSource -> src.sourceName
		is UnresolvedMediaSource -> if (this.contains(':') && !this.startsWith("content:")) this.substringAfter(':') else this
		else -> this
	}
}

fun Collection<String>.toMediaSources() = map(::MediaSource)

fun MediaSource.isNsfw(): Boolean = contentType == ContentType.HENTAI

@get:StringRes
val ContentType.titleResId
	get() = when (this) {
		ContentType.ANIME -> R.string.content_type_anime
		ContentType.MOVIE -> R.string.content_type_movie
		ContentType.TV_SERIES -> R.string.content_type_tv_series
		ContentType.HENTAI -> R.string.content_type_hentai
		ContentType.OVA -> R.string.content_type_ova
		ContentType.SPECIAL -> R.string.content_type_special
		ContentType.MUSIC_VIDEO -> R.string.content_type_music_video
		ContentType.LIVE_ACTION -> R.string.content_type_live_action
		ContentType.DOCUMENTARY -> R.string.content_type_documentary
		ContentType.SHORT_FILM -> R.string.content_type_short_film
		ContentType.GAME_CG -> R.string.content_type_game_cg
		ContentType.OTHER -> R.string.content_type_other
	}

tailrec fun MediaSource.unwrap(): MediaSource = when (this) {
    is MediaSourceInfo -> mangaSource.unwrap()
    is PluginMediaSource -> delegate.unwrap()
    else -> this
}

fun MediaSource.getLocale(): Locale? = locale.toLocaleOrNull()

fun MediaSource.getSummary(context: Context): String? {
	val baseSummary = when {
		this is MediaSourceInfo && mangaSource is ExternalMediaSource -> context.getString(R.string.external_source)
		this is ExternalMediaSource -> context.getString(R.string.external_source)
		this === LocalMediaSource || this === TestMediaSource || this === UnknownMediaSource -> null
		else -> {
			val type = context.getString(contentType.titleResId)
			val loc = locale.toLocale().getDisplayName(context)
			context.getString(R.string.source_summary_pattern, type, loc)
		}
	}
	val pluginSource = when (this) {
		is PluginMediaSource -> this
		is MediaSourceInfo -> mangaSource as? PluginMediaSource
		else -> null
	}
	return if (pluginSource != null && baseSummary != null) {
		"$baseSummary • ${pluginSource.jarName}"
	} else pluginSource?.jarName ?: baseSummary
}

fun MediaSource.getTitle(context: Context): String = when {
	this === LocalMediaSource -> context.getString(R.string.local_storage)
	this === TestMediaSource -> context.getString(R.string.test_parser)
	this is ExternalMediaSource -> this.resolveName(context)
	this is MediaSourceInfo && mangaSource is ExternalMediaSource -> mangaSource.resolveName(context)
	this === UnknownMediaSource -> context.getString(R.string.unknown)
	else -> title
}

fun SpannableStringBuilder.appendIcon(textView: TextView, @DrawableRes resId: Int): SpannableStringBuilder {
	val icon = ContextCompat.getDrawable(textView.context, resId) ?: return this
	icon.setTintList(textView.textColors)
	val size = textView.lineHeight
	icon.setBounds(0, 0, size, size)
	val alignment = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
		ImageSpan.ALIGN_CENTER
	} else {
		ImageSpan.ALIGN_BOTTOM
	}
	return inSpans(ImageSpan(icon, alignment)) { append(' ') }
}
