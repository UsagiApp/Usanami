package org.draken.usanami.settings.nav.model

import androidx.annotation.StringRes
import org.draken.usanami.core.prefs.NavItem
import org.draken.usanami.list.ui.model.ListModel

data class NavItemConfigModel(
	val item: NavItem,
	@StringRes val disabledHintResId: Int,
) : ListModel {

	override fun areItemsTheSame(other: ListModel): Boolean {
		return other is NavItemConfigModel && other.item == item
	}
}
