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
	private var headerActionText: String? = null
	private var headerActionListener: (() -> Unit)? = null
	private var emptyMessage: String? = null
	private var viewBinding: BottomSheetOptionsBinding? = null

	fun configureHeaderAction(text: String, onClick: () -> Unit): OptionSheet {
		this.headerActionText = text
		this.headerActionListener = onClick
		return this
	}

	/** Text shown instead of the option list when [options] is empty. */
	fun configureEmptyMessage(text: String): OptionSheet {
		this.emptyMessage = text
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
		val empty = emptyMessage
		if (options.isEmpty() && empty != null) {
			binding.tvSheetEmpty.text = empty
			binding.tvSheetEmpty.visibility = View.VISIBLE
			binding.rvOptions.visibility = View.GONE
		} else {
			binding.tvSheetEmpty.visibility = View.GONE
		}
		val action = headerActionText
		if (action != null) {
			binding.btnSheetHeaderAction.visibility = View.VISIBLE
			binding.btnSheetHeaderAction.text = action
			binding.btnSheetHeaderAction.setOnClickListener {
				dismissAllowingStateLoss()
				headerActionListener?.invoke()
			}
		} else {
			binding.btnSheetHeaderAction.visibility = View.GONE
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
		val rv = binding.rvOptions
		val nonListHeight = (root.height - rv.height).coerceAtLeast(0)
		val available = (maxHeight - nonListHeight).coerceAtLeast((120 * density).toInt())
		if (rv.height > available) {
			rv.layoutParams = rv.layoutParams.apply { height = available }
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
