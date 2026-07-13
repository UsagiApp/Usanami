package org.draken.usanami.details.domain

import org.draken.usanami.core.util.LocaleStringComparator
import org.draken.usanami.details.ui.model.MangaBranch

class BranchComparator : Comparator<MangaBranch> {

	private val delegate = LocaleStringComparator()

	override fun compare(o1: MangaBranch, o2: MangaBranch): Int = delegate.compare(o1.name, o2.name)
}
