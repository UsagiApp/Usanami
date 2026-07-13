package org.draken.usanami.list.ui.adapter

import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegate
import org.draken.usanami.R
import org.draken.usanami.list.ui.model.ListModel
import org.draken.usanami.list.ui.model.LoadingFooter

fun loadingFooterAD() = adapterDelegate<LoadingFooter, ListModel>(R.layout.item_loading_footer) {
}