package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import android.view.View
import android.widget.Toast
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.isBurningSubtitles
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.overlay.VideoPlayerAdapter
import org.jellyfin.androidtv.ui.playback.playerPositionMs
import org.jellyfin.androidtv.ui.playback.subtitle.SubtitleDelayDialog
import org.jellyfin.androidtv.ui.playback.subtitle.storeSubtitleDelay
import org.jellyfin.androidtv.ui.playback.subtitleDelayMs

class SubtitleDelayAction(
	context: Context,
	customPlaybackTransportControlGlue: CustomPlaybackTransportControlGlue,
) : CustomAction(context, customPlaybackTransportControlGlue) {
	private var dialog: SubtitleDelayDialog? = null

	init {
		initializeWithIcon(R.drawable.ic_time)
	}

	override fun handleClickAction(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		val unavailableMessage = when {
			playbackController.subtitleStreamIndex == -1 -> R.string.subtitle_delay_no_subtitle
			playbackController.isBurningSubtitles -> R.string.subtitle_delay_burned_in
			else -> null
		}
		if (unavailableMessage != null) {
			Toast.makeText(context, unavailableMessage, Toast.LENGTH_LONG).show()
			return
		}

		// Hide the controls so the subtitles are visible while adjusting
		videoPlayerAdapter.leanbackOverlayFragment.hideOverlay()

		dismissDialog()
		dialog = SubtitleDelayDialog(
			context = context,
			initialDelayMs = playbackController.subtitleDelayMs,
			getPosition = { playbackController.playerPositionMs },
			onDelayChange = { delayMs ->
				playbackController.subtitleDelayMs = delayMs
				playbackController.storeSubtitleDelay(delayMs)
			},
		).apply {
			setOnDismissListener { dialog = null }
			show()
		}
	}

	fun dismissDialog() {
		dialog?.dismiss()
	}
}
