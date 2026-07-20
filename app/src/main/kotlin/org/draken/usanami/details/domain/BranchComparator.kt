package org.draken.usanami.details.domain

import org.draken.usanami.core.util.LocaleStringComparator
import org.draken.usanami.details.ui.model.MediaBranch

class BranchComparator : Comparator<MediaBranch> {

	private val delegate = LocaleStringComparator()

	override fun compare(o1: MediaBranch, o2: MediaBranch): Int = delegate.compare(o1.name, o2.name)
}
