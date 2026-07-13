package org.draken.usanami.player.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.viewModels
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import dagger.hilt.android.AndroidEntryPoint
import org.draken.usanami.R
import org.draken.usanami.core.ui.BaseFullscreenActivity
import org.draken.usanami.core.util.ext.observeEvent
import org.draken.usanami.databinding.ActivityPlayerBinding

@UnstableApi
@AndroidEntryPoint
class PlayerActivity : BaseFullscreenActivity<ActivityPlayerBinding>() {

	private val viewModel: PlayerViewModel by viewModels()
	private var player: Player? = null

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContentView(ActivityPlayerBinding.inflate(layoutInflater))
		setSupportActionBar(viewBinding.toolbar)
		supportActionBar?.setDisplayHomeAsUpEnabled(true)

		viewModel.mediaItem.observe(this) { item ->
			initializePlayer(item)
		}
		viewModel.title.observe(this) { title ->
			supportActionBar?.title = title
		}
		viewModel.onError.observeEvent(this) { /* handle errors */ }
	}

	private fun initializePlayer(mediaItem: MediaItem) {
		player = viewModel.createPlayer(this)
		viewBinding.playerView.player = player
		player?.setMediaItem(mediaItem)
		player?.prepare()
		player?.play()
	}

	override fun onStart() {
		super.onStart()
		player?.play()
	}

	override fun onStop() {
		super.onStop()
		player?.pause()
	}

	override fun onDestroy() {
		super.onDestroy()
		player?.release()
	}
}
