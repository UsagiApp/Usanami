package org.draken.usanami.explore.ui.adapter

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.carousel.CarouselLayoutManager
import com.google.android.material.carousel.CarouselSnapHelper
import com.google.android.material.carousel.HeroCarouselStrategy
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usanami.core.util.ext.resolveDp
import org.draken.usanami.R
import org.draken.usanami.core.model.getSummary
import org.draken.usanami.core.model.getTitle
import org.draken.usanami.core.ui.BaseListAdapter
import org.draken.usanami.core.ui.list.AdapterDelegateClickListenerAdapter
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.core.util.ext.drawableStart
import org.draken.usanami.core.util.ext.getThemeColor
import org.draken.usanami.core.util.ext.setProgressIcon
import org.draken.usanami.core.util.ext.setTooltipCompat
import org.draken.usanami.core.util.ext.textAndVisible
import org.draken.usanami.databinding.ItemExploreButtonsBinding
import org.draken.usanami.databinding.ItemExploreSourceGridBinding
import org.draken.usanami.databinding.ItemExploreSourceListBinding
import org.draken.usanami.databinding.ItemRecommendationBinding
import org.draken.usanami.databinding.ItemRecommendationMediaBinding
import org.draken.usanami.explore.ui.model.ExploreButtons
import org.draken.usanami.explore.ui.model.MediaSourceItem
import org.draken.usanami.explore.ui.model.RecommendationsItem
import org.draken.usanami.list.ui.adapter.ListItemType
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.MediaCompactListModel
import tsuki.model.Media
import kotlin.math.abs

fun exploreButtonsAD(
	clickListener: View.OnClickListener,
) = adapterDelegateViewBinding<ExploreButtons, ListModel, ItemExploreButtonsBinding>(
	{ layoutInflater, parent -> ItemExploreButtonsBinding.inflate(layoutInflater, parent, false) },
) {

	binding.buttonBookmarks.setOnClickListener(clickListener)
	binding.buttonDownloads.setOnClickListener(clickListener)
	binding.buttonLocal.setOnClickListener(clickListener)
	binding.buttonRandom.setOnClickListener(clickListener)

	bind {
		if (item.isRandomLoading) {
			binding.buttonRandom.setProgressIcon()
		} else {
			binding.buttonRandom.setIconResource(R.drawable.ic_dice)
		}
		binding.buttonRandom.isClickable = !item.isRandomLoading
	}
}

fun exploreRecommendationItemAD(
	itemClickListener: OnListItemClickListener<Media>,
) = adapterDelegateViewBinding<RecommendationsItem, ListModel, ItemRecommendationBinding>(
	{ layoutInflater, parent -> ItemRecommendationBinding.inflate(layoutInflater, parent, false) },
) {

	val adapter = BaseListAdapter<MediaCompactListModel>()
	adapter.addDelegate(
		ListItemType.MANGA_LIST,
		recommendMediaItemAD(itemClickListener) { adapter.items.size },
	)

	val snapHelper = CarouselSnapHelper()
	binding.recyclerViewCarousel.apply {
		this.adapter = adapter
		isNestedScrollingEnabled = false
		setChildDrawingOrderCallback { n, i ->
			val c = width / 2
			(0 until n).sortedByDescending {
				getChildAt(it)?.run { abs((left + right) / 2 - c) } ?: 0
			}.getOrElse(i) { i }
		}
		binding.dots.bindToRecyclerView(this)
	}

	bind {
		adapter.items = item.manga
		val h = (context.resources.displayMetrics.widthPixels * 0.6f).coerceIn(
			context.resources.resolveDp(180f), context.resources.resolveDp(300f)).toInt()
		binding.recyclerViewCarousel.updateLayoutParams { height = h }
		if (adapter.items.size < 3) {
			snapHelper.attachToRecyclerView(null)
			binding.recyclerViewCarousel.layoutManager = LinearLayoutManager(
				context,
				LinearLayoutManager.HORIZONTAL,
				false,
			)
		} else {
			binding.recyclerViewCarousel.layoutManager = CarouselLayoutManager(HeroCarouselStrategy()).apply {
				carouselAlignment = CarouselLayoutManager.ALIGNMENT_CENTER
			}
			snapHelper.attachToRecyclerView(binding.recyclerViewCarousel)
		}
	}
}

fun recommendMediaItemAD(
	itemClickListener: OnListItemClickListener<Media>,
	itemCountProvider: () -> Int,
) = adapterDelegateViewBinding<MediaCompactListModel, MediaCompactListModel, ItemRecommendationMediaBinding>(
	{ layoutInflater, parent -> ItemRecommendationMediaBinding.inflate(layoutInflater, parent, false) },
) {
	binding.root.setLayerType(View.LAYER_TYPE_HARDWARE, null)
	val bgColor = context.getThemeColor(android.R.attr.colorBackground)
	val alpha = { a: Int -> ColorUtils.setAlphaComponent(bgColor, a) }
	binding.gradientOverlay.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
		intArrayOf(Color.TRANSPARENT, alpha(25), alpha(70), alpha(130), alpha(190), alpha(230), bgColor)
	)

	binding.root.setOnClickListener { v ->
		itemClickListener.onItemClick(item.manga, v)
	}
	bind {
		binding.textViewTitle.text = item.manga.title
		binding.textViewSubtitle.textAndVisible = item.subtitle
		binding.imageViewCover.setImageAsync(item.manga.coverUrl, item.manga.source)
		val count = itemCountProvider()
		val h = (binding.root.parent as? View)?.height?.takeIf { it > 0 }
			?: (context.resources.displayMetrics.widthPixels * 0.6f).coerceIn(
				context.resources.resolveDp(180f), context.resources.resolveDp(300f)
			).toInt()
		if (count < 3) {
			binding.root.post {
				val parent = (binding.root.parent as? View)?.width ?: 0
				if (parent > 0) {
					val t = parent / count - context.resources.resolveDp(12f).toInt()
					binding.root.updateLayoutParams { width = t }
					binding.root.maskRectF = android.graphics.RectF(0f, 0f, t.toFloat(), h.toFloat())
				}
			}
		} else binding.root.updateLayoutParams { width = h * 2 / 3 }
	}
}

fun exploreSourceListItemAD(
	listener: OnListItemClickListener<MediaSourceItem>,
) = adapterDelegateViewBinding<MediaSourceItem, ListModel, ItemExploreSourceListBinding>(
	{ layoutInflater, parent ->
		ItemExploreSourceListBinding.inflate(
			layoutInflater,
			parent,
			false,
		)
	},
	on = { item, _, _ -> item is MediaSourceItem && !item.isGrid },
) {

	AdapterDelegateClickListenerAdapter(this, listener).attach(itemView)
	val iconPinned = ContextCompat.getDrawable(context, R.drawable.ic_pin_small)

	bind {
		binding.textViewTitle.text = item.source.getTitle(context)
		binding.textViewTitle.drawableStart = if (item.source.isPinned) iconPinned else null
		binding.textViewSubtitle.text = item.source.getSummary(context)
		binding.imageViewIcon.setImageAsync(item.source)
	}
}

fun exploreSourceGridItemAD(
	listener: OnListItemClickListener<MediaSourceItem>,
) = adapterDelegateViewBinding<MediaSourceItem, ListModel, ItemExploreSourceGridBinding>(
	{ layoutInflater, parent ->
		ItemExploreSourceGridBinding.inflate(
			layoutInflater,
			parent,
			false,
		)
	},
	on = { item, _, _ -> item is MediaSourceItem && item.isGrid },
) {

	AdapterDelegateClickListenerAdapter(this, listener).attach(itemView)
	val iconPinned = ContextCompat.getDrawable(context, R.drawable.ic_pin_small)

	bind {
		val title = item.source.getTitle(context)
		itemView.setTooltipCompat(
			buildSpannedString {
				bold {
					append(title)
				}
				appendLine()
				append(item.source.getSummary(context))
			},
		)
		binding.textViewTitle.text = title
		binding.textViewTitle.drawableStart = if (item.source.isPinned) iconPinned else null
		binding.imageViewIcon.setImageAsync(item.source)
	}
}
