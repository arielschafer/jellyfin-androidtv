package org.jellyfin.androidtv.ui.playback.subtitle

import android.content.Context
import androidx.core.content.edit
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.sdk.model.api.MediaStreamType

private const val PREFERENCES_NAME = "subtitle_delay"

/**
 * Subtitle delays are stored for each subtitle track of an item.
 */
private fun PlaybackController.getSubtitleDelayKey(): String? {
	val item = currentlyPlayingItem ?: return null
	val source = currentMediaSource ?: return null
	val index = subtitleStreamIndex
	val stream = source.mediaStreams?.firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == index } ?: return null

	return listOf(item.id, source.id, index, stream.displayTitle).joinToString(":")
}

private fun PlaybackController.getSubtitleDelayStore() = fragment?.context
	?.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

fun PlaybackController.getStoredSubtitleDelay(): Long {
	val key = getSubtitleDelayKey() ?: return 0L
	return SubtitleDelay.normalize(getSubtitleDelayStore()?.getLong(key, 0L) ?: 0L)
}

fun PlaybackController.storeSubtitleDelay(delayMs: Long) {
	val key = getSubtitleDelayKey() ?: return
	getSubtitleDelayStore()?.edit {
		if (delayMs == 0L) remove(key)
		else putLong(key, delayMs)
	}
}
