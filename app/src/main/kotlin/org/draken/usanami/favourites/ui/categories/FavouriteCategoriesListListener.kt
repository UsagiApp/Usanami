package org.draken.usanami.favourites.ui.categories

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import org.draken.usanami.core.model.FavouriteCategory
import org.draken.usanami.core.ui.list.OnListItemClickListener

interface FavouriteCategoriesListListener : OnListItemClickListener<FavouriteCategory?> {

	fun onDragHandleTouch(holder: RecyclerView.ViewHolder): Boolean

	fun onEditClick(item: FavouriteCategory, view: View)

	fun onShowAllClick(isChecked: Boolean)
}
