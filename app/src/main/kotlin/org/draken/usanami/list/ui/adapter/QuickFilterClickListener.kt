package org.draken.usanami.list.ui.adapter

import org.draken.usanami.list.domain.ListFilterOption

interface QuickFilterClickListener {

	fun onFilterOptionClick(option: ListFilterOption)
}
