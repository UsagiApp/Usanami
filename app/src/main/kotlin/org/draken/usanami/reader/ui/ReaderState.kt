package org.draken.usanami.reader.ui

data class ReaderState(
	val chapterId: Long = 0,
	val page: Int = 0,
	val scroll: Float = 0f,
)
