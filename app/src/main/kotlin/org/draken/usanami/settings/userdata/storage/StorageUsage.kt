package org.draken.usanami.settings.userdata.storage

data class StorageUsage(
	val savedMedia: Item,
	val pagesCache: Item,
	val otherCache: Item,
	val available: Item,
) {
	data class Item(
		val bytes: Long,
		val percent: Float,
	)
}
