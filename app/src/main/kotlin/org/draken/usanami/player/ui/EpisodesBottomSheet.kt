package org.draken.usanami.player.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import dagger.hilt.android.AndroidEntryPoint
import org.draken.usanami.R
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.databinding.BottomSheetEpisodesBinding
import javax.inject.Inject

@AndroidEntryPoint
class EpisodesBottomSheet : BottomSheetDialogFragment() {

	@Inject
	lateinit var settings: AppSettings

	var onEpisodeClick: ((PlayerEpisode) -> Unit)? = null

	private var binding: BottomSheetEpisodesBinding? = null
	private var controller: EpisodesPanelController? = null
	private var pendingState: EpisodesPanelState? = null
	private var pendingProgress: Int? = null

	override fun getTheme(): Int = R.style.ThemeOverlay_Usanami_Player_BottomSheet

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	): View {
		val b = BottomSheetEpisodesBinding.inflate(inflater, container, false)
		binding = b
		return b.root
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		val b = binding ?: return
		val ctrl = EpisodesPanelController(
			context = requireContext(),
			binding = b.sheetEpisodesPanel,
			settings = settings,
			isSheet = true,
			onEpisodeClick = { episode -> onEpisodeClick?.invoke(episode) },
		)
		controller = ctrl
		b.sheetEpisodesPanel.btnEpisodesClose.setOnClickListener { dismissAllowingStateLoss() }
		pendingState?.let { ctrl.submit(it) }
		pendingProgress?.let { ctrl.setCurrentProgress(it) }

		ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
			val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
			v.updatePadding(bottom = bottom)
			insets
		}
		ViewCompat.requestApplyInsets(b.root)
	}

	fun submit(state: EpisodesPanelState) {
		pendingState = state
		controller?.submit(state)
	}

	fun setProgress(progress: Int) {
		pendingProgress = progress
		controller?.setCurrentProgress(progress)
	}

	override fun onStart() {
		super.onStart()
		val dialog = dialog as? BottomSheetDialog ?: return
		val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet) ?: return
		val dm = resources.displayMetrics
		val width = minOf(dm.widthPixels, (580 * dm.density).toInt())
		val height = (dm.heightPixels * 0.88f).toInt()
		sheet.layoutParams = sheet.layoutParams.apply {
			this.width = width
			this.height = height
		}
		BottomSheetBehavior.from(sheet).apply {
			isFitToContents = true
			skipCollapsed = true
			state = BottomSheetBehavior.STATE_EXPANDED
		}
	}

	override fun onDestroyView() {
		super.onDestroyView()
		binding = null
		controller = null
	}
}
