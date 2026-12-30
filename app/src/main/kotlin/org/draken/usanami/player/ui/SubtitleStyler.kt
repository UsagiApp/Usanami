package org.draken.usanami.player.ui

import android.graphics.Color
import android.graphics.Typeface
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView

/**
 * Shared mapping from the persisted [SubtitleStyle] to Media3's SubtitleView, used by both
 * the player and the live preview inside the customization sheet.
 */
@UnstableApi
object SubtitleStyler {

	fun edgeType(edgeStyle: String): Int = when (edgeStyle) {
		SubtitleStyle.EDGE_NONE -> CaptionStyleCompat.EDGE_TYPE_NONE
		SubtitleStyle.EDGE_SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
		SubtitleStyle.EDGE_RAISED -> CaptionStyleCompat.EDGE_TYPE_RAISED
		SubtitleStyle.EDGE_DEPRESSED -> CaptionStyleCompat.EDGE_TYPE_DEPRESSED
		else -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
	}

	fun typeface(style: SubtitleStyle): Typeface {
		val family = when (style.fontFamily) {
			SubtitleStyle.FONT_SERIF -> "serif"
			SubtitleStyle.FONT_MONOSPACE -> "monospace"
			SubtitleStyle.FONT_CONDENSED -> "sans-serif-condensed"
			SubtitleStyle.FONT_MEDIUM -> "sans-serif-medium"
			else -> "sans-serif"
		}
		val typeStyle = when {
			style.bold && style.italic -> Typeface.BOLD_ITALIC
			style.bold -> Typeface.BOLD
			style.italic -> Typeface.ITALIC
			else -> Typeface.NORMAL
		}
		return Typeface.create(family, typeStyle)
	}

	fun captionStyle(style: SubtitleStyle): CaptionStyleCompat = CaptionStyleCompat(
		style.textColor,
		style.backgroundColorArgb,
		Color.TRANSPARENT,
		edgeType(style.edgeStyle),
		style.edgeColor,
		typeface(style),
	)

	fun apply(view: SubtitleView, style: SubtitleStyle) {
		view.setStyle(captionStyle(style))
		view.setBottomPaddingFraction(style.bottomPaddingFraction)
		view.alpha = if (style.isEnabled) 1f else 0f
		view.scaleX = style.fontSizeFraction
		view.scaleY = style.fontSizeFraction
	}
}
