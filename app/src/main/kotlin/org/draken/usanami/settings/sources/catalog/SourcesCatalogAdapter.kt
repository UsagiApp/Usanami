package org.draken.usanami.settings.sources.catalog

import android.content.Context
import android.view.View
import org.draken.usanami.core.model.getTitle
import org.draken.usanami.core.ui.BaseListAdapter
import org.draken.usanami.core.ui.list.OnListItemClickListener
import org.draken.usanami.core.ui.list.fastscroll.FastScroller
import org.draken.usanami.list.ui.adapter.ListItemType
import org.draken.usanami.list.ui.adapter.loadingStateAD
import org.draken.usanami.list.ui.model.ListModel

class SourcesCatalogAdapter(
	nativeListener: OnListItemClickListener<SourceCatalogItem.Source>,
	onExtensionClick: (SourceCatalogItem.Extension, View) -> Unit,
	onExtensionInstall: (SourceCatalogItem.Extension, View) -> Unit,
	onExtensionUninstall: (SourceCatalogItem.Extension, View) -> Unit,
	onExtensionSideload: (SourceCatalogItem.Extension, View) -> Unit,
) : BaseListAdapter<ListModel>(),
	FastScroller.SectionIndexer {
	init {
		addDelegate(ListItemType.CHAPTER_LIST, sourceCatalogItemSourceAD(nativeListener))
		addDelegate(
			ListItemType.INFO,
			sourceCatalogItemExtensionAD(
				onExtensionClick,
				onExtensionInstall,
				onExtensionUninstall,
				onExtensionSideload,
			),
		)
		addDelegate(ListItemType.HINT_EMPTY, sourceCatalogItemHintAD())
		addDelegate(ListItemType.STATE_LOADING, loadingStateAD())
	}

	override fun getSectionText(
		context: Context,
		position: Int,
	): CharSequence? =
		when (val item = items.getOrNull(position)) {
			is SourceCatalogItem.Source -> item.source.getTitle(context).take(1)
			is SourceCatalogItem.Extension -> item.displayName.take(1)
			else -> null
		}
}
