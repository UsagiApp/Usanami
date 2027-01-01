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
import org.draken.tsukimix.core.parser.external.NativeExtManager
import org.draken.tsukimix.core.parser.external.model.ExtInstalled
import org.draken.usanami.R
import org.draken.usanami.core.parser.external.ExternalMediaSource
import org.draken.usanami.core.util.ext.getDisplayName
import org.draken.usanami.core.util.ext.toLocale
import org.draken.usanami.core.util.ext.toLocaleOrNull
import tsuki.model.ContentType
import tsuki.model.MediaSource
import tsuki.util.splitTwoParts
import java.net.URI
import java.util.Locale
import org.draken.tsukimix.core.parser.external.model.Anime as ExternalSource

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

object DirectExternalPluginMetadata {
	@Volatile
	private var names: Map<String, String> = emptyMap()

	fun update(
		installed: Collection<ExtInstalled>,
		resolver: ((String) -> String?)? = null,
	) {
		names =
			installed
				.mapNotNull { r ->
					val name =
						resolver?.invoke(r.repositoryUrl)
							?: if (r.repositoryUrl.startsWith("local:") ||
								r.repositoryUrl.startsWith("installed:")
							) {
								r.name
									.removePrefix("Extension: ")
									.removePrefix("Extension - ")
									.trim()
									.ifBlank { "Local" }
							} else {
								deriveName(r.repositoryUrl)
							}
					name?.let { r.packageName to it }
				}.toMap()
	}

	fun get(packageName: String): String? = names[packageName]

	fun deriveName(url: String): String? =
		runCatching {
			val uri = URI(url)
			val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
			if (host.endsWith(".github.io")) {
				host.removeSuffix(".github.io")
			} else {
				uri.path
					.trim('/')
					.split('/')
					.firstOrNull { it.isNotBlank() }
					?.replaceFirstChar { it.titlecase(Locale.ROOT) } ?: host.takeIf { it.isNotBlank() }
			}
		}.getOrNull()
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
	} else if (name.startsWith("EXTERNAL_")) {
		NativeExtManager.getByName(name)?.let { return it }
		org.draken.tsukimix.core.parser.external.ExtensionManager
			.getByName(name)
			?.let { return it }
	}
	MediaSourceRegistry.resolveByName(name)?.let { return it }
	// Backward compatibility for loaded database items saved as '1.jar:MANGADEX'
	if (name.contains(':')) {
		MediaSourceRegistry.resolveByName(name.substringAfter(":"))?.let { return it }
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

fun MediaSource.isNsfw(): Boolean =
	contentType == ContentType.HENTAI || contentType == ContentType.ADULT_MOVIE

fun MediaSource.resolve(): MediaSource =
	if (this is UnresolvedMediaSource) {
		val resolved = MediaSource(this.name)
		if (resolved !is UnresolvedMediaSource) resolved else this
	} else {
		this
	}

@get:StringRes
val ContentType.titleResId
	get() = when (this) {
		ContentType.ANIME -> R.string.content_type_anime
		ContentType.MOVIE -> R.string.content_type_movie
		ContentType.TV_SERIES -> R.string.content_type_tv_series
		ContentType.HENTAI -> R.string.content_type_hentai
		ContentType.ADULT_MOVIE -> R.string.content_type_adult_movie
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
    is ExternalSource -> this
    else -> this
}

fun MediaSource.getLocale(): Locale? = locale.toLocaleOrNull()

fun MediaSource.isExternalSource(): Boolean =
	when (val source = unwrap()) {
		is ExternalMediaSource, is ExternalSource -> true
		else -> false
	}

fun MediaSource.isManageableSource(): Boolean =
	when (unwrap()) {
		is LocalMediaSource, is TestMediaSource, is UnknownMediaSource -> false
		else -> true
	}

fun MediaSource.externalPackageName(): String? =
	when (val source = unwrap()) {
		is ExternalMediaSource -> source.packageName
		is ExternalSource -> source.pkgName.takeIf { source.isPreInstalled }
		else -> null
	}

fun MediaSource.getSummary(context: Context): String? {
	val baseSummary = when (val source = unwrap()) {
		is ExternalSource -> {
			val type = context.getString(source.contentType.titleResId)
			val language =
				if (source.locale.equals("all", true) || source.hasLanguageSuffix) {
					context.getString(R.string.various_languages)
				} else {
					source.locale.toLocaleOrNull().getDisplayName(context)
				}
			val label =
				if (source.isPreInstalled) {
					context.getString(R.string.external_source)
				} else {
					DirectExternalPluginMetadata.get(source.pkgName)
						?: context.getString(R.string.external_source)
				}
			"$type, $language • $label"
		}

		is ExternalMediaSource -> context.getString(R.string.external_source)

		LocalMediaSource, TestMediaSource, UnknownMediaSource -> null

		else -> {
			val type = context.getString(contentType.titleResId)
			val loc =
				if (locale.equals("all", true) || locale.isBlank()) {
					context.getString(R.string.various_languages)
				} else {
					locale.toLocale().getDisplayName(context)
				}
			context.getString(R.string.source_summary_pattern, type, loc)
		}
	}
	val pluginSource = (this as? PluginMediaSource) ?: (this as? MediaSourceInfo)?.mangaSource as? PluginMediaSource
	val pLabel = pluginSource?.jarName?.removeSuffix(".jar")?.removeSuffix(".apk")
	return if (pLabel != null && baseSummary != null) "$baseSummary • $pLabel" else pLabel ?: baseSummary
}

fun MediaSource.getTitle(context: Context): String = when {
	this === LocalMediaSource -> context.getString(R.string.local_storage)
	this === TestMediaSource -> context.getString(R.string.test_parser)
	this is ExternalMediaSource -> this.resolveName(context)
	this is MediaSourceInfo && mangaSource is ExternalMediaSource -> mangaSource.resolveName(context)
	this is ExternalSource -> this.displayName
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
