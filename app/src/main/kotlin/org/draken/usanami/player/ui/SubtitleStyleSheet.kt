package org.draken.usanami.player.ui

import android.content.DialogInterface
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.chip.Chip
import org.draken.usanami.R
import org.draken.usanami.databinding.BottomSheetSubtitleStyleBinding
import kotlin.math.roundToInt

/**
 * Detailed subtitle customization sheet. Every change is applied live to the preview and
 * forwarded to the player through [onStyleChanged]; the view model persists the style.
 */
@UnstableApi
class SubtitleStyleSheet : BottomSheetDialogFragment() {

	private var style = SubtitleStyle()
	private var listener: ((SubtitleStyle) -> Unit)? = null
	private var updatingUi = false
	private var _binding: BottomSheetSubtitleStyleBinding? = null
	private val binding get() = _binding!!

	private val edgeOptions = listOf(
		SubtitleStyle.EDGE_OUTLINE to R.string.player_subtitle_edge_outline,
		SubtitleStyle.EDGE_SHADOW to R.string.player_subtitle_edge_shadow,
		SubtitleStyle.EDGE_NONE to R.string.player_subtitle_edge_none,
		SubtitleStyle.EDGE_RAISED to R.string.player_subtitle_edge_raised,
		SubtitleStyle.EDGE_DEPRESSED to R.string.player_subtitle_edge_depressed,
	)

	private val fontOptions = listOf(
		SubtitleStyle.FONT_DEFAULT to R.string.player_subtitle_font_default,
		SubtitleStyle.FONT_SERIF to R.string.player_subtitle_font_serif,
		SubtitleStyle.FONT_MONOSPACE to R.string.player_subtitle_font_monospace,
		SubtitleStyle.FONT_CONDENSED to R.string.player_subtitle_font_condensed,
		SubtitleStyle.FONT_MEDIUM to R.string.player_subtitle_font_medium,
	)

	fun configure(initialStyle: SubtitleStyle, onStyleChanged: (SubtitleStyle) -> Unit): SubtitleStyleSheet {
		this.style = initialStyle
		this.listener = onStyleChanged
		return this
	}

	override fun getTheme(): Int = R.style.ThemeOverlay_Usanami_Player_BottomSheet

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	): View {
		_binding = BottomSheetSubtitleStyleBinding.inflate(inflater, container, false)
		setupControls()
		render()
		return binding.root
	}

	override fun onStart() {
		super.onStart()
		val dialog = dialog as? BottomSheetDialog ?: return
		val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet) ?: return
		val dm = resources.displayMetrics
		val width = minOf(dm.widthPixels, (480 * dm.density).toInt())
		sheet.layoutParams = sheet.layoutParams.apply { this.width = width }
		val behavior = BottomSheetBehavior.from(sheet)
		behavior.isFitToContents = true
		behavior.skipCollapsed = true
		behavior.state = BottomSheetBehavior.STATE_EXPANDED
	}

	override fun onDestroyView() {
		super.onDestroyView()
		_binding = null
	}

	override fun onDismiss(dialog: DialogInterface) {
		super.onDismiss(dialog)
		listener = null
	}

	private fun setupControls() {
		val b = binding
		b.previewSubtitle.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
		b.previewSubtitle.setCues(
			listOf(Cue.Builder().setText(getString(R.string.player_subtitle_preview_text)).build()),
		)

		b.switchSubtitleEnabled.setOnCheckedChangeListener { _, checked ->
			if (!updatingUi) applyChange(style.copy(isEnabled = checked))
		}
		b.sbFontSize.setOnSeekBarChangeListener(simpleSeekListener { progress ->
			applyChange(style.copy(fontSizeFraction = 0.5f + progress / 100f))
		})
		b.sbPosition.setOnSeekBarChangeListener(simpleSeekListener { progress ->
			applyChange(style.copy(bottomPaddingFraction = progress / 100f))
		})
		b.sbBgOpacity.setOnSeekBarChangeListener(simpleSeekListener { progress ->
			applyChange(style.copy(backgroundOpacity = progress / 100f))
		})

		edgeOptions.forEach { (value, labelRes) ->
			val chip = Chip(requireContext()).apply {
				id = View.generateViewId()
				text = getString(labelRes)
				isCheckable = true
				isCheckedIconVisible = true
				setOnClickListener { applyChange(style.copy(edgeStyle = value)) }
			}
			b.cgEdgeStyle.addView(chip)
		}
		fontOptions.forEach { (value, labelRes) ->
			val chip = Chip(requireContext()).apply {
				id = View.generateViewId()
				text = getString(labelRes)
				isCheckable = true
				isCheckedIconVisible = true
				setOnClickListener { applyChange(style.copy(fontFamily = value)) }
			}
			b.cgFontFamily.addView(chip)
		}
		b.chipBold.setOnClickListener { applyChange(style.copy(bold = !style.bold)) }
		b.chipItalic.setOnClickListener { applyChange(style.copy(italic = !style.italic)) }

		b.btnStyleReset.setOnClickListener {
			applyChange(SubtitleStyle())
			val ctx = context ?: return@setOnClickListener
			android.widget.Toast.makeText(ctx, R.string.player_subtitle_reset_done, android.widget.Toast.LENGTH_SHORT).show()
		}
		b.btnStyleDone.setOnClickListener { dismissAllowingStateLoss() }
	}

	private fun simpleSeekListener(onChange: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
		override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
			if (fromUser && !updatingUi) onChange(progress)
		}

		override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
		override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
	}

	private fun applyChange(newStyle: SubtitleStyle) {
		style = newStyle.copy(
			fontSizeFraction = newStyle.fontSizeFraction.coerceIn(0.5f, 2.0f),
			backgroundOpacity = newStyle.backgroundOpacity.coerceIn(0f, 1f),
			bottomPaddingFraction = newStyle.bottomPaddingFraction.coerceIn(0f, 0.5f),
		)
		render()
		listener?.invoke(style)
	}

	private fun render() {
		val b = _binding ?: return
		updatingUi = true
		try {
			b.switchSubtitleEnabled.isChecked = style.isEnabled
			b.sbFontSize.progress = ((style.fontSizeFraction - 0.5f) * 100f).roundToInt().coerceIn(0, 150)
			b.tvFontSizeValue.text = getString(R.string.player_subtitle_percent, (style.fontSizeFraction * 100f).roundToInt())
			b.sbPosition.progress = (style.bottomPaddingFraction * 100f).roundToInt().coerceIn(0, 50)
			b.tvPositionValue.text = getString(R.string.player_subtitle_percent, (style.bottomPaddingFraction * 100f).roundToInt())
			b.sbBgOpacity.progress = (style.backgroundOpacity * 100f).roundToInt().coerceIn(0, 100)
			b.tvBgOpacityValue.text = getString(R.string.player_subtitle_percent, (style.backgroundOpacity * 100f).roundToInt())

			renderSwatches(b.llTextColors, TEXT_COLORS, style.textColor) { color ->
				applyChange(style.copy(textColor = color))
			}
			renderSwatches(b.llBackgroundColors, BACKGROUND_COLORS, style.backgroundColor) { color ->
				applyChange(style.copy(backgroundColor = color))
			}
			renderSwatches(b.llEdgeColors, EDGE_COLORS, style.edgeColor) { color ->
				applyChange(style.copy(edgeColor = color))
			}

			for (i in 0 until b.cgEdgeStyle.childCount) {
				val chip = b.cgEdgeStyle.getChildAt(i) as? Chip ?: continue
				chip.isChecked = edgeOptions.getOrNull(i)?.first == style.edgeStyle
			}
			for (i in 0 until b.cgFontFamily.childCount) {
				val chip = b.cgFontFamily.getChildAt(i) as? Chip ?: continue
				chip.isChecked = fontOptions.getOrNull(i)?.first == style.fontFamily
			}
			b.chipBold.isChecked = style.bold
			b.chipItalic.isChecked = style.italic

			SubtitleStyler.apply(b.previewSubtitle, style)
		} finally {
			updatingUi = false
		}
	}

	private fun renderSwatches(
		container: LinearLayout,
		colors: List<Int>,
		selected: Int,
		onPick: (Int) -> Unit,
	) {
		container.removeAllViews()
		val size = dp(40)
		colors.forEach { color ->
			val swatch = ColorSwatchView(requireContext()).apply {
				swatchColor = color
				checked = color == selected
				contentDescription = getString(R.string.player_subtitle_color_cd)
				setOnClickListener { onPick(color) }
			}
			val lp = LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(8) }
			container.addView(swatch, lp)
		}
	}

	private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

	companion object {
		private val TEXT_COLORS = listOf(
			Color.WHITE,
			0xFFFFEB3B.toInt(),
			0xFF00E5FF.toInt(),
			0xFF76FF03.toInt(),
			0xFFFF9800.toInt(),
			0xFFFF4081.toInt(),
			0xFF40C4FF.toInt(),
			0xFFFF5252.toInt(),
		)
		private val BACKGROUND_COLORS = listOf(
			Color.TRANSPARENT,
			Color.BLACK,
			0xFF263238.toInt(),
			0xFF424242.toInt(),
			Color.WHITE,
			0xFFB71C1C.toInt(),
			0xFF1B5E20.toInt(),
			0xFF0D47A1.toInt(),
			0xFF4A148C.toInt(),
		)
		private val EDGE_COLORS = listOf(
			Color.BLACK,
			Color.WHITE,
			0xFFFFEB3B.toInt(),
			0xFF00E5FF.toInt(),
			0xFFFF5252.toInt(),
			0xFF448AFF.toInt(),
			0xFF69F0AE.toInt(),
			0xFFFF9800.toInt(),
		)
	}
}
