package org.draken.usanami.details.ui

import android.annotation.SuppressLint
import android.app.assist.AssistContent
import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import android.graphics.Rect
import androidx.appcompat.widget.PopupMenu
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.text.method.LinkMovementMethodCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.transition.TransitionManager
import coil3.ImageLoader
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.request.lifecycle
import coil3.request.transformations
import coil3.size.Precision
import coil3.transform.RoundedCornersTransformation
import com.google.android.material.color.MaterialColors
import androidx.core.view.updatePaddingRelative
import androidx.core.text.buildSpannedString
import androidx.core.text.inSpans
import com.google.android.material.chip.Chip
import androidx.core.view.marginBottom
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import org.draken.usanami.R
import org.draken.usanami.bookmarks.domain.Bookmark
import org.draken.usanami.core.image.CoilMemoryCacheKey
import org.draken.usanami.core.model.FavouriteCategory
import org.draken.usanami.core.model.LocalMediaSource
import org.draken.usanami.core.model.UnknownMediaSource
import org.draken.usanami.core.model.getSummary
import org.draken.usanami.core.model.getTitle
import org.draken.usanami.core.model.titleResId
import org.draken.usanami.core.nav.AppRouter
import org.draken.usanami.core.nav.ReaderIntent
import org.draken.usanami.core.nav.router
import org.draken.usanami.core.os.AppShortcutManager
import org.draken.usanami.core.parser.favicon.faviconUri
import org.draken.usanami.core.prefs.AppSettings
import org.draken.usanami.core.ui.BaseActivity
import org.draken.usanami.core.ui.BaseListAdapter
import org.draken.usanami.core.ui.dialog.buildAlertDialog
import org.draken.usanami.core.ui.image.FaviconDrawable
import org.draken.usanami.core.ui.image.TextDrawable
import org.draken.usanami.core.ui.image.TextViewTarget
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.core.ui.util.MenuInvalidator
import org.draken.usanami.core.ui.util.ReversibleActionObserver
import org.draken.usanami.core.ui.widgets.ChipsView
import org.draken.usanami.core.util.FileSize
import org.draken.usanami.core.util.LocaleUtils
import org.draken.usanami.core.util.ext.consume
import org.draken.usanami.core.util.ext.copyToClipboard
import org.draken.usanami.core.util.ext.drawableStart
import org.draken.usanami.core.util.ext.enqueueWith
import org.draken.usanami.core.util.ext.getQuantityStringSafe
import org.draken.usanami.core.util.ext.isAnimationsEnabled
import org.draken.usanami.core.util.ext.isTextTruncated
import org.draken.usanami.core.util.ext.joinToStringWithLimit
import org.draken.usanami.core.util.ext.mangaSourceExtra
import org.draken.usanami.core.util.ext.observe
import org.draken.usanami.core.util.ext.observeEvent
import org.draken.usanami.core.util.ext.parentView
import org.draken.usanami.core.util.ext.setTooltipCompat
import org.draken.usanami.core.util.ext.start
import org.draken.usanami.core.util.ext.textAndVisible
import org.draken.usanami.core.util.ext.toUriOrNull
import org.draken.usanami.databinding.ActivityDetailsBinding
import org.draken.usanami.databinding.LayoutDetailsTableBinding
import org.draken.usanami.databinding.ViewDetailsWaveSheetBinding
import org.draken.usanami.details.data.MediaDetails
import org.draken.usanami.details.service.MediaPrefetchService
import org.draken.usanami.details.ui.model.EpisodeListItem
import org.draken.usanami.details.ui.model.HistoryInfo
import org.draken.usanami.details.ui.pager.EpisodesPagesSheet
import org.draken.usanami.details.ui.ReadButtonDelegate
import org.draken.usanami.details.ui.scrobbling.ScrobblingItemDecoration
import org.draken.usanami.details.ui.scrobbling.ScrollingInfoAdapter
import org.draken.usanami.download.ui.worker.DownloadStartedObserver
import org.draken.usanami.list.domain.ReadingProgress
import org.draken.usanami.list.ui.adapter.ListItemType
import org.draken.usanami.list.ui.adapter.mangaGridItemAD
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.MediaListModel
import org.draken.usanami.list.ui.size.StaticItemSizeResolver
import org.draken.usanami.main.ui.owners.BottomSheetOwner
import tsuki.model.ContentRating
import tsuki.model.Media
import tsuki.model.MediaTag
import tsuki.util.ifNullOrEmpty
import tsuki.util.nullIfEmpty
import tsuki.util.toTitleCase
import org.draken.usanami.scrobbling.common.domain.model.ScrobblingInfo
import javax.inject.Inject
import kotlin.math.roundToInt
import java.util.Locale
import com.google.android.material.R as materialR

@AndroidEntryPoint
class DetailsActivity :
	BaseActivity<ActivityDetailsBinding>(),
	View.OnClickListener,
	View.OnLayoutChangeListener,
	ViewTreeObserver.OnDrawListener,
	ChipsView.OnChipClickListener,
	OnListItemClickListener<Bookmark>,
	SwipeRefreshLayout.OnRefreshListener,
	AuthorSpan.OnAuthorClickListener,
	BottomSheetOwner {

	@Inject lateinit var shortcutManager: AppShortcutManager
	@Inject lateinit var coil: ImageLoader
	@Inject lateinit var settings: AppSettings

	private val viewModel: DetailsViewModel by viewModels()
	private lateinit var menuProvider: DetailsMenuProvider
	private lateinit var infoBinding: LayoutDetailsTableBinding
	private lateinit var waveSheet: DetailsWaveSheet
	private lateinit var readButtonDelegate: ReadButtonDelegate
	private lateinit var backdropController: BackdropController
	private var statusBarInset: Int = 0
	private var faviconDisposable: Disposable? = null
	private var isBannerCover = false
	private var descriptionExpanded = false
	private var lastHistoryInfo: HistoryInfo? = null
	private var episodesLoading: Boolean = false

	override val bottomSheet: View?
		get() = null

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContentView(ActivityDetailsBinding.inflate(layoutInflater))
		infoBinding = LayoutDetailsTableBinding.bind(viewBinding.root)
		infoBinding.progress.showHandle = false
		infoBinding.progress.isEnabled = false
		WindowCompat.setDecorFitsSystemWindows(window, false)
		enableEdgeToEdge()
		WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = false
		backdropController = BackdropController(
			backdrop = viewBinding.backdrop,
			backdropGradient = viewBinding.backdropGradient,
			backdropTopGradient = viewBinding.backdropTopGradient,
			coverView = viewBinding.imageViewCover,
			imageLoader = coil,
			lifecycle = this,
			settings = settings,
		)
		// Static wave edge on the details screen: drawn once, never animated.
		viewBinding.waveEdge.fillColor = MaterialColors.getColor(
			viewBinding.root,
			materialR.attr.colorSurface,
		)
		viewBinding.scrollView.setOnScrollChangeListener(
			NestedScrollView.OnScrollChangeListener { _, _, scrollY, _, _ ->
				if (settings.isBackdropEnabled) {
					viewBinding.backdropContainer.translationY = -scrollY.toFloat()
				}
			},
		)
		viewBinding.imageViewCover.setOnClickListener(this)
		viewBinding.imageViewCover.addImageRequestListener(CoverRatioListener())
		viewBinding.imageViewBanner.setOnClickListener(this)
		viewBinding.chipFavorite.setOnClickListener(this)
		viewBinding.btnDetailsBack.setOnClickListener { finishAfterTransition() }
		viewBinding.btnDetailsShare.setOnClickListener { onShareClicked() }
		viewBinding.btnDetailsDownload.setOnClickListener { onDownloadClicked() }
		viewBinding.btnDetailsMore.setOnClickListener { showOverflowMenu() }
		val waveSheetBinding = ViewDetailsWaveSheetBinding.bind(
			viewBinding.root.findViewById(R.id.waveSheetRoot),
		)
		waveSheet = DetailsWaveSheet(this, waveSheetBinding, viewModel, settings, exceptionResolver)
		viewBinding.btnEpisodesList.setOnClickListener {
			waveSheet.expand(EpisodesPagesSheet.TAB_CHAPTERS)
		}
		viewBinding.btnDetailsBookmark.setOnClickListener {
			waveSheet.expand(EpisodesPagesSheet.TAB_BOOKMARKS)
		}
		val bottomBarMorph = BottomBarMorph(viewBinding.bottomBarContainer, viewBinding.bottomBar)
		(viewBinding.bottomBarContainer.layoutParams as? CoordinatorLayout.LayoutParams)?.behavior =
			SwipeUpBehavior(
				this,
				onDragStart = {
					bottomBarMorph.onDragStart()
					waveSheet.beginDrag()
				},
				onDrag = { progress ->
					bottomBarMorph.onDrag(progress)
					waveSheet.updateDrag(progress)
				},
				onDragEnd = { triggered ->
					bottomBarMorph.onDragEnd(triggered)
					if (triggered) waveSheet.expandFromDrag() else waveSheet.cancelDrag()
				},
			)
		// Let touches on the empty part of the bar reach the behavior so its DOWN is
		// not dropped before the swipe can be recognised.
		viewBinding.bottomBarContainer.isClickable = true
		viewBinding.bottomBarContainer.setOnClickListener {}
		viewBinding.textViewTitle.setOnClickListener(this)
		viewBinding.buttonDescriptionMore.setOnClickListener(this)
		viewBinding.buttonScrobblingMore.setOnClickListener(this)
		viewBinding.buttonRelatedMore.setOnClickListener(this)
		viewBinding.textViewDescription.addOnLayoutChangeListener(this)
		viewBinding.bottomBarContainer.addOnLayoutChangeListener(this)
		viewBinding.textViewDescription.viewTreeObserver.addOnDrawListener(this)
		viewBinding.textViewDescription.movementMethod = LinkMovementMethodCompat.getInstance()
		viewBinding.chipsTags.onChipClickListener = this
		viewModel.tags.observe(this, ::onTagsChanged)
		if (settings.isDescriptionExpanded) {
			descriptionExpanded = true
			viewBinding.textViewDescription.maxLines = Int.MAX_VALUE - 1
		}
		readButtonDelegate = ReadButtonDelegate(viewBinding.splitButtonRead, viewModel, router)
		readButtonDelegate.attach(this)
		viewModel.mangaDetails.filterNotNull().observe(this, ::onMediaUpdated)
		viewModel.coverUrl.observe(this, ::loadCover)
		viewModel.backdropUrl.observe(this, ::loadLargeCover)
		viewModel.onMediaRemoved.observeEvent(this, ::onMediaRemoved)
		viewModel.onError.observeEvent(
			this,
			DetailsErrorObserver(
				activity = this,
				snackbarHost = viewBinding.scrollView,
				bottomSheet = null,
				viewModel = viewModel,
				resolver = exceptionResolver,
			),
		)
		viewModel.onActionDone.observeEvent(this, ReversibleActionObserver(viewBinding.scrollView))
		combine(viewModel.historyInfo, viewModel.isLoading, ::Pair).observe(this) {
			onHistoryChanged(it.first, it.second)
		}
		viewModel.isLoading.observe(this, ::onLoadingStateChanged)
		viewModel.scrobblingInfo.observe(this, ::onScrobblingInfoChanged)
		viewModel.localSize.observe(this, ::onLocalSizeChanged)
		viewModel.relatedMedia.observe(this, ::onRelatedMediaChanged)
		viewModel.favouriteCategories.observe(this, ::onFavoritesChanged)
		viewModel.episodes.observe(this, PrefetchObserver(this))
		viewModel.episodes.observe(this) { refreshEpisodesRow() }
		viewModel.onDownloadStarted.observeEvent(this, DownloadStartedObserver(viewBinding.scrollView))
		menuProvider = DetailsMenuProvider(
			activity = this,
			viewModel = viewModel,
			snackbarHost = viewBinding.scrollView,
			appShortcutManager = shortcutManager,
		)
		addMenuProvider(menuProvider)
	}

	override fun onProvideAssistContent(outContent: AssistContent) {
		super.onProvideAssistContent(outContent)
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			viewModel.getMediaOrNull()?.publicUrl?.toUriOrNull()?.let { outContent.webUri = it }
		}
	}

	override fun onDestroy() {
		faviconDisposable?.dispose()
		faviconDisposable = null
		super.onDestroy()
	}

	override fun isNsfwContent(): Flow<Boolean> = viewModel.manga.map { it?.contentRating == ContentRating.ADULT }

	override fun onClick(v: View) {
		when (v.id) {
			R.id.textView_source -> {
				val manga = viewModel.getMediaOrNull() ?: return
				router.openList(manga.source, null, null)
			}
			R.id.textView_local -> {
				val manga = viewModel.getMediaOrNull() ?: return
				router.showLocalInfoDialog(manga)
			}
			R.id.chip_favorite -> {
				val manga = viewModel.getMediaOrNull() ?: return
				router.showFavoriteDialog(manga)
			}
			R.id.imageView_cover -> openCoverImage()
			R.id.imageView_banner -> openCoverImage()
			R.id.textView_title -> {
				val title = viewModel.getMediaOrNull()?.title?.nullIfEmpty() ?: return
				buildAlertDialog(this) {
					setMessage(title)
					setNegativeButton(R.string.close, null)
					setPositiveButton(androidx.preference.R.string.copy) { _, _ ->
						copyToClipboard(getString(R.string.content_type_media), title)
					}
				}.show()
			}
			R.id.button_description_more -> {
				val tv = viewBinding.textViewDescription
				if (tv.context.isAnimationsEnabled) {
					tv.parentView?.let { TransitionManager.beginDelayedTransition(it) }
				}
				descriptionExpanded = !descriptionExpanded
				tv.maxLines = if (descriptionExpanded) Int.MAX_VALUE else DESCRIPTION_COLLAPSED_LINES
				refreshDescriptionButton()
			}
			R.id.button_scrobbling_more -> {
				router.showScrobblingSelectorSheet(
					manga = viewModel.getMediaOrNull() ?: return,
					scrobblerService = viewModel.scrobblingInfo.value.firstOrNull()?.scrobbler,
				)
			}
			R.id.button_related_more -> {
				val manga = viewModel.getMediaOrNull() ?: return
				router.openRelated(manga)
			}
		}
	}

	private fun openCoverImage() {
		val manga = viewModel.getMediaOrNull() ?: return
		val url = viewModel.coverUrl.value ?: return
		router.openImage(
			url = url,
			source = manga.source,
			preview = CoilMemoryCacheKey.from(viewBinding.imageViewCover),
			anchor = if (isBannerCover) viewBinding.imageViewBanner else viewBinding.imageViewCover,
		)
	}

	private fun onShareClicked() {
		val manga = viewModel.getMediaOrNull() ?: return
		if (AppRouter.isShareSupported(manga)) {
			router.showShareDialog(manga)
		}
	}

	private fun onDownloadClicked() {
		val manga = viewModel.getMediaOrNull() ?: return
		router.showDownloadDialog(manga, viewBinding.scrollView)
	}

	private fun showOverflowMenu() {
		val popup = PopupMenu(this, viewBinding.btnDetailsMore)
		popup.menuInflater.inflate(R.menu.opt_details, popup.menu)
		menuProvider.onPrepareMenu(popup.menu)
		// Share and download already live as glass buttons on the hero top bar.
		popup.menu.findItem(R.id.action_share)?.isVisible = false
		popup.menu.findItem(R.id.action_save)?.isVisible = false
		popup.setOnMenuItemClickListener { menuProvider.onMenuItemSelected(it) }
		popup.show()
	}

	override fun onAuthorClick(author: String) {
		router.showAuthorDialog(author, viewModel.getMediaOrNull()?.source ?: return)
	}

	override fun onChipClick(chip: Chip, data: Any?) {
		val tag = data as? MediaTag ?: return
		router.showTagDialog(tag)
	}

	override fun onItemClick(item: Bookmark, view: View) {
		router.openReader(ReaderIntent.Builder(view.context).bookmark(item).incognito().build())
		Toast.makeText(view.context, R.string.incognito_mode, Toast.LENGTH_SHORT).show()
	}

	override fun onRefresh() = viewModel.reload()

	override fun onDraw() {
		refreshDescriptionButton()
	}

	override fun onLayoutChange(
		v: View?, left: Int, top: Int, right: Int, bottom: Int,
		oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
	) {
		if (v === viewBinding.bottomBarContainer) {
			val padding = viewBinding.bottomBarContainer.height + viewBinding.bottomBarContainer.marginBottom + dp(12)
			if (viewBinding.scrollView.paddingBottom != padding) {
				viewBinding.scrollView.updatePadding(bottom = padding)
			}
			// Exclude the bar from the system back/home gesture so swiping up from it
			// opens the episodes sheet instead of leaving the app.
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
				viewBinding.bottomBarContainer.systemGestureExclusionRects =
					listOf(Rect(0, 0, viewBinding.bottomBarContainer.width, viewBinding.bottomBarContainer.height))
			}
		}
	}

	override fun onApplyWindowInsets(v: View, insets: WindowInsetsCompat): WindowInsetsCompat {
		val barsInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
		statusBarInset = barsInsets.top
		if (::waveSheet.isInitialized) waveSheet.setTopInset(statusBarInset + dp(4))
		viewBinding.topBar.updatePadding(top = statusBarInset + dp(4))
		viewBinding.bottomBarContainer.updateLayoutParams<ViewGroup.MarginLayoutParams> {
			bottomMargin = barsInsets.bottom + dp(8)
		}
		viewBinding.scrollView.updatePadding(bottom = barsInsets.bottom + dp(120))
		viewBinding.swipeRefreshLayout.setProgressViewOffset(false, statusBarInset, statusBarInset + 180)
		return insets
	}

	private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

	private fun refreshDescriptionButton() {
		val tv = viewBinding.textViewDescription
		viewBinding.buttonDescriptionMore.isVisible = descriptionExpanded || tv.isTextTruncated
		viewBinding.buttonDescriptionMore.setText(
			if (descriptionExpanded) R.string.collapse else R.string.more,
		)
	}

	private fun onFavoritesChanged(categories: Set<FavouriteCategory>) {
		val chip = viewBinding.chipFavorite
		chip.setChipIconResource(if (categories.isEmpty()) R.drawable.ic_heart_outline else R.drawable.ic_heart)
		chip.text = categories.takeIf { it.isNotEmpty() }
			?.joinToStringWithLimit(this, FAV_LABEL_LIMIT) { it.title }
			?: getString(R.string.add_to_favourites)
	}

	private fun onLocalSizeChanged(size: Long) {
		val visible = size != 0L
		infoBinding.textViewLocal.isVisible = visible
		infoBinding.textViewLocalLabel.isVisible = visible
		if (visible) infoBinding.textViewLocal.text = FileSize.BYTES.format(this, size)
	}

	private fun onRelatedMediaChanged(related: List<MediaListModel>) {
		if (related.isEmpty()) {
			viewBinding.groupRelated.isVisible = false
			return
		}
		val rv = viewBinding.recyclerViewRelated
		@Suppress("UNCHECKED_CAST")
		val adapter = (rv.adapter as? BaseListAdapter<ListModel>) ?: BaseListAdapter<ListModel>()
			.addDelegate(
				ListItemType.MANGA_GRID,
				mangaGridItemAD(
					sizeResolver = StaticItemSizeResolver(resources.getDimensionPixelSize(R.dimen.smaller_grid_width)),
				) { item, _ -> router.openDetails(item.toMediaWithOverride()) },
			).also { rv.adapter = it }
		adapter.items = related
		viewBinding.groupRelated.isVisible = true
	}

	private fun onLoadingStateChanged(isLoading: Boolean) {
		viewBinding.swipeRefreshLayout.isRefreshing = isLoading
	}

	private fun onScrobblingInfoChanged(scrobblings: List<ScrobblingInfo>) {
		viewBinding.groupScrobbling.isGone = scrobblings.isEmpty()
		val adapter = viewBinding.recyclerViewScrobbling.adapter as? ScrollingInfoAdapter
			?: ScrollingInfoAdapter(router).also { newAdapter ->
				viewBinding.recyclerViewScrobbling.adapter = newAdapter
				viewBinding.recyclerViewScrobbling.addItemDecoration(ScrobblingItemDecoration())
			}
		adapter.items = scrobblings
	}

	private fun onMediaUpdated(details: MediaDetails) {
		val manga = details.toMedia()
		val altTitles = manga.altTitles
			.filter { it.isNotBlank() && !it.equals(manga.title, ignoreCase = true) }
			.take(2)
		val heroLabel = heroLabel(manga)
		val subtitleText = altTitles.joinToString("\n")
		with(viewBinding) {
			textViewTitle.text = manga.title
			textViewSubtitle.textAndVisible = subtitleText
			textViewHeroLabel.textAndVisible = heroLabel
			bannerTitle.text = manga.title
			bannerSubtitle.textAndVisible = subtitleText
			bannerLabel.textAndVisible = heroLabel
			textViewNsfw16.isVisible = manga.contentRating == ContentRating.SUGGESTIVE
			textViewNsfw18.isVisible = manga.contentRating == ContentRating.ADULT
			bannerNsfw16.isVisible = manga.contentRating == ContentRating.SUGGESTIVE
			bannerNsfw18.isVisible = manga.contentRating == ContentRating.ADULT
			groupDescription.isVisible = !details.description.isNullOrBlank()
			if (details.description.isNullOrBlank()) {
				textViewDescription.text = ""
			} else {
				textViewDescription.text = details.description
			}
			if (manga.hasRating) {
				tvDetailsRatingBadge.text = String.format(Locale.US, "%.1f", manga.rating * 10f)
			}
			tvDetailsRatingBadge.isVisible = manga.hasRating
		}
		with(infoBinding) {
			val translation = details.getLocale()
			textViewTranslation.textAndVisible = translation?.getDisplayLanguage(translation)?.toTitleCase(translation)
			textViewTranslation.drawableStart = translation?.let { LocaleUtils.getEmojiFlag(it) }
				?.let { TextDrawable.compound(textViewTranslation, it) }
			textViewTranslationLabel.isVisible = textViewTranslation.isVisible
			textViewAuthor.textAndVisible = manga.getAuthorsString()
			textViewAuthorLabel.isVisible = textViewAuthor.isVisible
			manga.state?.let { state ->
				textViewState.textAndVisible = resources.getString(state.titleResId)
				textViewStateLabel.isVisible = textViewState.isVisible
			} ?: run {
				textViewState.isVisible = false
				textViewStateLabel.isVisible = false
			}
			if (manga.source == LocalMediaSource || manga.source == UnknownMediaSource) {
				textViewSource.isVisible = false
				textViewSourceLabel.isVisible = false
			} else {
				textViewSource.textAndVisible = manga.source.getTitle(this@DetailsActivity)
				textViewSource.setTooltipCompat(manga.source.getSummary(this@DetailsActivity))
				textViewSourceLabel.isVisible = textViewSource.isVisible == true
			}
			val faviconPlaceholderFactory = FaviconDrawable.Factory(R.style.FaviconDrawable_Chip)
			faviconDisposable?.dispose()
			faviconDisposable = ImageRequest.Builder(this@DetailsActivity)
				.data(manga.source.faviconUri())
				.lifecycle(this@DetailsActivity)
				.crossfade(false)
				.precision(Precision.EXACT)
				.size(resources.getDimensionPixelSize(materialR.dimen.m3_chip_icon_size))
				.target(TextViewTarget(textViewSource, Gravity.START))
				.placeholder(faviconPlaceholderFactory)
				.error(faviconPlaceholderFactory)
				.fallback(faviconPlaceholderFactory)
				.mangaSourceExtra(manga.source)
				.transformations(RoundedCornersTransformation(resources.getDimension(R.dimen.chip_icon_corner)))
				.allowRgb565(true)
				.enqueueWith(coil)
		}
		refreshEpisodesRow()
		title = manga.title
		invalidateOptionsMenu()
	}

	private fun heroLabel(manga: Media): CharSequence? {
		val type = manga.source.contentType
		if (type == tsuki.model.ContentType.OTHER) return null
		return getString(type.titleResId)
	}

	private fun onMediaRemoved(manga: Media) {
		Toast.makeText(this, getString(R.string._s_deleted_from_local_storage, manga.title), Toast.LENGTH_SHORT).show()
		finishAfterTransition()
	}

	private fun onHistoryChanged(info: HistoryInfo, isLoading: Boolean) {
		lastHistoryInfo = info
		episodesLoading = isLoading
		refreshEpisodesRow()
		with(infoBinding) {
			progress.progress = info.percent.coerceIn(0f, 1f)
			textViewProgress.textAndVisible = if (info.percent <= 0f) {
				null
			} else {
				val displayPercent = if (ReadingProgress.isCompleted(info.percent)) 100 else (info.percent * 100f).toInt()
				getString(R.string.percent_string_pattern, displayPercent.toString())
			}
			val hasHistory = info.history != null
			textViewProgressLabel.isVisible = hasHistory
			textViewProgress.isVisible = hasHistory
			progress.isVisible = hasHistory
		}
	}

	@SuppressLint("SetTextI18n")
	private fun refreshEpisodesRow() {
		if (!this::infoBinding.isInitialized) return
		val info = lastHistoryInfo ?: return
		val durationSec = viewModel.episodes.value
			?.firstOrNull()?.chapter?.duration?.takeIf { it > 0 }
		val perEpisode = durationSec?.let {
			val minutes = (it + 59) / 60
			getString(R.string.details_episode_duration_per, getString(R.string.minutes_short, minutes))
		}
		infoBinding.textViewEpisodes.text = when {
			episodesLoading -> getString(R.string.loading_)
			info.currentEpisode >= 0 -> buildString {
				append(getString(R.string.episode_d_of_d, info.currentEpisode + 1, info.totalEpisodes))
				if (perEpisode != null) {
					append(" · ")
					append(perEpisode)
				}
			}
			info.totalEpisodes == 0 -> getString(R.string.no_episodes)
			info.totalEpisodes == -1 -> getString(R.string.error_occurred)
			else -> buildString {
				append(
					resources.getQuantityStringSafe(R.plurals.episodes, info.totalEpisodes, info.totalEpisodes),
				)
				if (perEpisode != null) {
					append(" · ")
					append(perEpisode)
				}
			}
		}
	}

	private fun onTagsChanged(tags: Collection<ChipsView.ChipModel>) {
		viewBinding.chipsTags.isVisible = tags.isNotEmpty()
		viewBinding.chipsTags.setChips(tags)
	}

	private fun loadCover(imageUrl: String?) {
		val letter = viewModel.getMediaOrNull()?.title?.trim()?.take(1)?.uppercase() ?: "?"
		viewBinding.coverLetter.text = letter
		viewBinding.bannerLetter.text = letter
		val hasCover = !imageUrl.isNullOrBlank()
		viewBinding.coverLetter.isVisible = !hasCover
		viewBinding.bannerLetter.isVisible = !hasCover
		if (hasCover) {
			viewBinding.imageViewCover.setImageAsync(imageUrl, viewModel.getMediaOrNull())
		} else {
			viewBinding.imageViewCover.setImageAsync(null, viewModel.getMediaOrNull())
		}
	}

	private fun loadLargeCover(imageUrl: String?) {
		if (settings.isBackdropEnabled) {
			backdropController.load(imageUrl, viewModel.getMediaOrNull()?.source)
		} else {
			viewBinding.backdropContainer.isGone = true
		}
	}

	private fun setCoverMode(isBanner: Boolean) {
		if (isBannerCover == isBanner) return
		isBannerCover = isBanner
		viewBinding.headerPortrait.isVisible = !isBanner
		viewBinding.headerBanner.isVisible = isBanner
		if (isBanner) {
			viewBinding.imageViewBanner.setImageAsync(
				viewModel.coverUrl.value,
				viewModel.getMediaOrNull(),
			)
		}
	}

	private inner class CoverRatioListener : coil3.request.ImageRequest.Listener {

		override fun onSuccess(request: ImageRequest, result: coil3.request.SuccessResult) {
			super.onSuccess(request, result)
			viewBinding.imageViewCover.post {
				val drawable: Drawable = viewBinding.imageViewCover.drawable ?: return@post
				val w = drawable.intrinsicWidth
				val h = drawable.intrinsicHeight
				if (w > 0 && h > 0 && w.toFloat() / h >= BANNER_RATIO_THRESHOLD) {
					setCoverMode(isBanner = true)
				}
			}
		}
	}

	private fun Media.getAuthorsString(): android.text.SpannedString? {
		if (authors.isEmpty()) return null
		return buildSpannedString {
			authors.forEach { a ->
				if (a.isNotEmpty()) {
					if (isNotEmpty()) append(", ")
					inSpans(AuthorSpan(this@DetailsActivity)) { append(a) }
				}
			}
		}.nullIfEmpty()
	}

	private class PrefetchObserver(private val context: Context) : FlowCollector<List<EpisodeListItem>?> {
		private var isCalled = false
		override suspend fun emit(value: List<EpisodeListItem>?) {
			if (value.isNullOrEmpty() || isCalled) return
			isCalled = true
			val item = value.find { it.isCurrent } ?: value.first()
			MediaPrefetchService.prefetchPages(context, item.chapter)
		}
	}

	companion object {
		private const val FAV_LABEL_LIMIT = 16
		private const val DESCRIPTION_COLLAPSED_LINES = 2
		/** Covers wider than this ratio are displayed as a full-width banner (image 09). */
		private const val BANNER_RATIO_THRESHOLD = 1.15f
	}
}
