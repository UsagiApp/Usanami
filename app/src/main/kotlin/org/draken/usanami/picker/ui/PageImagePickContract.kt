package org.draken.usanami.picker.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import org.draken.usanami.core.model.parcelable.ParcelableMedia
import org.draken.usanami.core.nav.AppRouter
import tsuki.model.Media

class PageImagePickContract : ActivityResultContract<Media?, Uri?>() {

	override fun createIntent(context: Context, input: Media?): Intent =
		Intent(context, PageImagePickActivity::class.java)
			.putExtra(AppRouter.KEY_MANGA, input?.let { ParcelableMedia(it) })

	override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data
}
