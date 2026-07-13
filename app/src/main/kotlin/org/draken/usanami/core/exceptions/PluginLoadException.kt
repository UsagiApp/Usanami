package org.draken.usanami.core.exceptions

data class PluginLoadException(
	val name: String,
	val e: Throwable,
)
