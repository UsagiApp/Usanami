package org.draken.usanami.explore.ui.adapter

import android.view.View
import org.draken.usanami.list.ui.adapter.ListHeaderClickListener
import org.draken.usanami.list.ui.adapter.ListStateHolderListener

interface ExploreListEventListener : ListStateHolderListener, View.OnClickListener, ListHeaderClickListener
