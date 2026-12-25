package org.jellyfin.androidtv.ui.playback.subtitle

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import io.github.peerless2012.ass.media.render.AssRenderer

/**
 * Wraps the renderers responsible for subtitles so they can run ahead of or behind the other renderers.
 */
@OptIn(UnstableApi::class)
class SubtitleDelayRenderersFactory(
	private val delegate: RenderersFactory,
) : RenderersFactory {
	/**
	 * The active delay in milliseconds. Written from the main thread, read from the playback thread.
	 */
	@Volatile
	var delayMs: Long = 0L

	override fun createRenderers(
		eventHandler: Handler,
		videoRendererEventListener: VideoRendererEventListener,
		audioRendererEventListener: AudioRendererEventListener,
		textRendererOutput: TextOutput,
		metadataRendererOutput: MetadataOutput,
	): Array<Renderer> = delegate.createRenderers(
		eventHandler,
		videoRendererEventListener,
		audioRendererEventListener,
		textRendererOutput,
		metadataRendererOutput,
	).map { renderer ->
		// libass uses its own renderer to keep track of the current position
		if (renderer.trackType == C.TRACK_TYPE_TEXT || renderer is AssRenderer) DelayedRenderer(renderer)
		else renderer
	}.toTypedArray()

	override fun createSecondaryRenderer(
		renderer: Renderer,
		eventHandler: Handler,
		videoRendererEventListener: VideoRendererEventListener,
		audioRendererEventListener: AudioRendererEventListener,
		textRendererOutput: TextOutput,
		metadataRendererOutput: MetadataOutput,
	): Renderer? = delegate.createSecondaryRenderer(
		renderer,
		eventHandler,
		videoRendererEventListener,
		audioRendererEventListener,
		textRendererOutput,
		metadataRendererOutput,
	)

	private inner class DelayedRenderer(renderer: Renderer) : ForwardingRenderer(renderer) {
		override fun render(positionUs: Long, elapsedRealtimeUs: Long) =
			super.render(positionUs - delayMs * 1000L, elapsedRealtimeUs)

		// A delayed renderer reaches the end of its stream after the media ends, don't let it postpone the end of playback
		override fun isEnded(): Boolean = delayMs > 0L || super.isEnded()
	}
}
