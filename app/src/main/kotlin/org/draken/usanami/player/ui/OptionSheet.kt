package org.draken.usanami.player.ui

import android.graphics.Rect
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import org.draken.usanami.R
import org.draken.usanami.databinding.BottomSheetOptionsBinding
import org.draken.usanami.databinding.ItemOptionRadioBinding

/**
 * Simple radio list bottom sheet used for speed, quality and subtitle pickers.
 */
class OptionSheet : BottomSheetDialogFragment() {

	private var sheetTitle: String = ""
	private var options: List<String> = emptyList()
	private var selectedIndex: Int = -1
	private var listener: ((Int) -> Unit)? = null
	private var footerText: String? = null
	private var footerListener: (() -> Unit)? = null
	private var viewBinding: BottomSheetOptionsBinding? = null

	fun configureFooter(text: String, onClick: () -> Unit): OptionSheet {
		this.footerText = text
		this.footerListener = onClick
		return this
	}

	fun configure(
		title: String,
		options: List<String>,
		selectedIndex: Int,
		onSelect: (Int) -> Unit,
	): OptionSheet {
		this.sheetTitle = title
		this.options = options
		this.selectedIndex = selectedIndex
		this.listener = onSelect
		return this
	}

	override fun getTheme(): Int = R.style.ThemeOverlay_Usanami_Player_BottomSheet

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	): View {
		val binding = BottomSheetOptionsBinding.inflate(inflater, container, false)
		viewBinding = binding
		binding.tvSheetTitle.text = sheetTitle
		binding.rvOptions.layoutManager = LinearLayoutManager(requireContext())
		binding.rvOptions.adapter = OptionAdapter()
		val footer = footerText
		if (footer != null) {
			binding.btnSheetFooter.visibility = View.VISIBLE
			binding.btnSheetFooter.text = footer
			binding.btnSheetFooter.setOnClickListener {
				dismissAllowingStateLoss()
				footerListener?.invoke()
			}
		} else {
			binding.btnSheetFooter.visibility = View.GONE
		}
		binding.root.post { clampListHeight() }
		return binding.root
	}

	override fun onStart() {
		super.onStart()
		val dialog = dialog as? BottomSheetDialog ?: return
		val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet) ?: return
		val dm = resources.displayMetrics
		val width = minOf(dm.widthPixels, (480 * dm.density).toInt())
		sheet.layoutParams = sheet.layoutParams.apply {
			this.width = width
		}
	}

	/**
	 * Long lists (e.g. 12 subtitle tracks) would otherwise push the footer below the
	 * navigation bar. Shrink the RecyclerView just enough so the whole sheet fits the
	 * visible window, letting the list scroll instead.
	 */
	private fun clampListHeight() {
		val binding = viewBinding ?: return
		val root = binding.root
		if (root.height <= 0) return
		val frame = Rect()
		root.getWindowVisibleDisplayFrame(frame)
		val density = root.resources.displayMetrics.density
		val maxHeight = frame.height() - (16 * density).toInt()
		if (root.height > maxHeight) {
			val excess = root.height - maxHeight
			binding.rvOptions.layoutParams = binding.rvOptions.layoutParams.apply {
				height = (binding.rvOptions.height - excess).coerceAtLeast((120 * density).toInt())
			}
		}
	}

	private inner class OptionAdapter : RecyclerView.Adapter<OptionAdapter.Holder>() {

		override fun getItemCount(): Int = options.size

		override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
			Holder(ItemOptionRadioBinding.inflate(LayoutInflater.from(parent.context), parent, false))

		override fun onBindViewHolder(holder: Holder, position: Int) {
			holder.bind(position)
		}

		inner class Holder(
			private val binding: ItemOptionRadioBinding,
		) : RecyclerView.ViewHolder(binding.root) {

			fun bind(position: Int) {
				binding.tvOptionLabel.text = options[position]
				binding.rbOption.isChecked = position == selectedIndex
				binding.root.isActivated = position == selectedIndex
				binding.root.setOnClickListener {
					if (position != selectedIndex) {
						selectedIndex = position
						@Suppress("NotifyDataSetChanged")
						notifyDataSetChanged()
					}
					listener?.invoke(position)
					dismissAllowingStateLoss()
				}
			}
		}
	}
}
