package org.draken.usanami.download.video

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.app.PendingIntentCompat
import org.draken.usanami.download.ui.worker.PausingHandle
import java.util.UUID

/**
 * Lightweight pause/resume receiver for video downloads.
 * Uses the same [PausingHandle] mechanism as the manga download worker.
 */
class PausingReceiverCompat(
	private val workId: UUID,
	private val handle: PausingHandle,
) : BroadcastReceiver() {

	override fun onReceive(context: Context, intent: Intent) {
		when (intent.action) {
			ACTION_PAUSE -> handle.pause()
			ACTION_RESUME -> handle.resume()
			ACTION_SKIP -> handle.skip()
			ACTION_SKIP_ALL -> handle.skipAll()
		}
	}

	companion object {
		internal const val ACTION_PAUSE = "org.draken.usanami.action.PAUSE_VIDEO"
		internal const val ACTION_RESUME = "org.draken.usanami.action.RESUME_VIDEO"
		private const val ACTION_SKIP = "org.draken.usanami.action.SKIP_VIDEO"
		private const val ACTION_SKIP_ALL = "org.draken.usanami.action.SKIP_ALL_VIDEO"

		fun getPauseIntent(context: Context, id: UUID): Intent =
			Intent(ACTION_PAUSE).setPackage(context.packageName)

		fun getResumeIntent(context: Context, id: UUID): Intent =
			Intent(ACTION_RESUME).setPackage(context.packageName)

		fun createPausePendingIntent(context: Context, id: UUID): PendingIntent =
			PendingIntentCompat.getBroadcast(
				context,
				id.hashCode(),
				getPauseIntent(context, id),
				PendingIntent.FLAG_UPDATE_CURRENT,
				false,
			)!!

		fun createResumePendingIntent(context: Context, id: UUID): PendingIntent =
			PendingIntentCompat.getBroadcast(
				context,
				id.hashCode() + 1,
				getResumeIntent(context, id),
				PendingIntent.FLAG_UPDATE_CURRENT,
				false,
			)!!

		fun createSkipPendingIntent(context: Context, id: UUID): PendingIntent {
			return PendingIntentCompat.getBroadcast(
				context,
				id.hashCode() + 2,
				Intent(ACTION_SKIP).setPackage(context.packageName),
				PendingIntent.FLAG_UPDATE_CURRENT,
				false,
			)!!
		}

		fun createSkipAllIntent(context: Context, id: UUID): PendingIntent {
			return PendingIntentCompat.getBroadcast(
				context,
				id.hashCode() + 3,
				Intent(ACTION_SKIP_ALL).setPackage(context.packageName),
				PendingIntent.FLAG_UPDATE_CURRENT,
				false,
			)!!
		}

		fun createIntentFilter(id: UUID): IntentFilter {
			return IntentFilter().apply {
				addAction(ACTION_PAUSE)
				addAction(ACTION_RESUME)
				addAction(ACTION_SKIP)
				addAction(ACTION_SKIP_ALL)
			}
		}
	}
}
