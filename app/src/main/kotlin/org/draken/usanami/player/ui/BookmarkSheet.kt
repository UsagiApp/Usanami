package org.draken.usanami.player.ui

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import org.draken.usanami.databinding.BottomSheetBookmarksBinding
import org.draken.usanami.databinding.ItemBookmarkBinding

/**
 * Lists the bookmarks of the current episode with captured frame, title and timestamp.
 * Tapping a row seeks to its position; the trash button removes it.
 */
class BookmarkSheet : BottomSheetDialogFragment() {

	private var episodeLabel: String = ""
	private var addLabel: String = ""
	private val bookmarks = mutableListOf<PlayerBookmark>()
	private var onAdd: (() -> Unit)? = null
	private var onSeek: ((PlayerBookmark) -> Unit)? = null
	private var onDelete: ((PlayerBookmark) -> Unit)? = null
	private var _binding: BottomSheetBookmarksBinding? = null
	private var adapter: BookmarkAdapter? = null

	fun configure(
		episodeLabel: String,
		addLabel: String,
		bookmarks: List<PlayerBookmark>,
		onAdd: () -> Unit,
		onSeek: (PlayerBookmark) -> Unit,
		onDelete: (PlayerBookmark) -> Unit,
	): BookmarkSheet {
		this.episodeLabel = episodeLabel
		this.addLabel = addLabel
		this.bookmarks.clear()
		this.bookmarks.addAll(bookmarks)
		this.onAdd = onAdd
		this.onSeek = onSeek
		this.onDelete = onDelete
		return this
	}

	override fun getTheme(): Int = org.draken.usanami.R.style.ThemeOverlay_Usanami_Player_BottomSheet

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	): View {
		val binding = BottomSheetBookmarksBinding.inflate(inflater, container, false)
		_binding = binding
		binding.tvBookmarkEpisode.text = episodeLabel
		binding.btnAddBookmark.text = addLabel
		binding.btnAddBookmark.setOnClickListener {
			onAdd?.invoke()
		}
		binding.rvBookmarks.layoutManager = LinearLayoutManager(requireContext())
		adapter = BookmarkAdapter()
		binding.rvBookmarks.adapter = adapter
		updateEmptyState()
		return binding.root
	}

	/** Replaces the shown rows (e.g. after adding a bookmark from the player button). */
	fun submit(bookmarks: List<PlayerBookmark>) {
		this.bookmarks.clear()
		this.bookmarks.addAll(bookmarks)
		@Suppress("NotifyDataSetChanged")
		adapter?.notifyDataSetChanged()
		updateEmptyState()
	}

	override fun onStart() {
		super.onStart()
		val dialog = dialog as? BottomSheetDialog ?: return
		val sheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet) ?: return
		val dm = resources.displayMetrics
		val width = minOf(dm.widthPixels, (480 * dm.density).toInt())
		sheet.layoutParams = sheet.layoutParams.apply { this.width = width }
	}

	override fun onDestroyView() {
		super.onDestroyView()
		_binding = null
		adapter = null
	}

	private fun updateEmptyState() {
		val binding = _binding ?: return
		val empty = bookmarks.isEmpty()
		binding.tvBookmarkEmpty.visibility = if (empty) View.VISIBLE else View.GONE
		binding.rvBookmarks.visibility = if (empty) View.GONE else View.VISIBLE
	}

	private inner class BookmarkAdapter : RecyclerView.Adapter<BookmarkAdapter.Holder>() {

		override fun getItemCount(): Int = bookmarks.size

		override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
			Holder(ItemBookmarkBinding.inflate(LayoutInflater.from(parent.context), parent, false))

		override fun onBindViewHolder(holder: Holder, position: Int) {
			holder.bind(bookmarks[position])
		}

		inner class Holder(
			private val binding: ItemBookmarkBinding,
		) : RecyclerView.ViewHolder(binding.root) {

			fun bind(bookmark: PlayerBookmark) {
				binding.tvBookmarkTitle.text = bookmark.title
				binding.tvBookmarkTime.text = PlayerFormat.formatTime(bookmark.positionMs)
				val bitmap = bookmark.imagePath?.let { path ->
					runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
				}
				if (bitmap != null) {
					binding.ivBookmarkThumb.setImageBitmap(bitmap)
				} else {
					binding.ivBookmarkThumb.setImageDrawable(null)
				}
				binding.root.setOnClickListener {
					onSeek?.invoke(bookmark)
					dismissAllowingStateLoss()
				}
				binding.btnBookmarkDelete.setOnClickListener {
					val index = bookmarks.indexOfFirst { it.id == bookmark.id }
					if (index >= 0) {
						bookmarks.removeAt(index)
						@Suppress("NotifyDataSetChanged")
						notifyDataSetChanged()
						updateEmptyState()
					}
					onDelete?.invoke(bookmark)
				}
			}
		}
	}
}
