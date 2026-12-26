package org.jellyfin.androidtv.casa

import android.content.Context
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStreamType
import org.koin.compose.koinInject
import timber.log.Timber

private const val TICKS_PER_MS = 10_000L
private const val DURACION_MAXIMA = 90_000L
private const val ANCHO_MAXIMO = 1920
private const val COMIENZO_CAPITULO = 120_000L
private const val COMIENZO_PELICULA = 480_000L

enum class ModoPrevia(val texto: String) {
	CON_SONIDO("Con sonido"),
	SIN_SONIDO("Sin sonido"),
	NUNCA("No mostrar"),
}

val LocalVistaPrevia = staticCompositionLocalOf<VistaPrevia?> { null }

/**
 * Plays a part of a title inside its card. There is a single player for the whole screen, so moving to another card is fast.
 */
@OptIn(UnstableApi::class)
class VistaPrevia(
	private val context: Context,
	private val api: ApiClient,
	private val casa: CasaApi,
) {
	private var player: ExoPlayer? = null

	/**
	 * The title that owns the player.
	 */
	var clave by mutableStateOf<String?>(null)
		private set
	var visible by mutableStateOf(false)
		private set
	var proporcion by mutableFloatStateOf(16f / 9f)
		private set

	private val listener = object : Player.Listener {
		override fun onRenderedFirstFrame() {
			if (clave != null) visible = true
		}

		override fun onVideoSizeChanged(videoSize: VideoSize) {
			if (videoSize.height > 0) proporcion = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
		}

		override fun onPlayerError(error: PlaybackException) {
			Timber.w(error, "Unable to show preview")
			parar()
		}

		override fun onPlaybackStateChanged(playbackState: Int) {
			if (playbackState == Player.STATE_ENDED) parar()
		}
	}

	private fun crear() = player ?: ExoPlayer.Builder(context)
		.setRenderersFactory(DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
		.setMediaSourceFactory(DefaultMediaSourceFactory(DefaultHttpDataSource.Factory().setDefaultRequestProperties(mapOf(
			"Authorization" to AuthorizationHeaderBuilder.buildHeader(
				api.clientInfo.name,
				api.clientInfo.version,
				api.deviceInfo.id,
				api.deviceInfo.name,
				api.accessToken,
			)
		))))
		// A preview is short, so don't download more than needed
		.setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(5_000, 10_000, 500, 1_000).build())
		.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
		.build()
		.also {
			it.addListener(listener)
			player = it
		}

	private suspend fun video(item: BaseItemDto): BaseItemDto? = withContext(Dispatchers.IO) {
		when (item.type) {
			BaseItemKind.MOVIE, BaseItemKind.EPISODE -> item
			BaseItemKind.SERIES -> api.tvShowsApi.getNextUp(seriesId = item.id, limit = 1).content.items.firstOrNull()
				?: api.tvShowsApi.getEpisodes(seriesId = item.id, isMissing = false, limit = 1).content.items.firstOrNull()
			else -> null
		}?.let { api.userLibraryApi.getItem(itemId = it.id).content }
	}

	/**
	 * Shows a title until the coroutine is cancelled.
	 */
	suspend fun mostrar(titulo: Titulo) {
		val modo = casa.modoPrevia
		if (modo == ModoPrevia.NUNCA) return
		val item = intentar { titulo.item?.let { video(it) } }.getOrNull() ?: return
		val source = item.mediaSources?.firstOrNull() ?: return
		// Bigger videos need too much of the device to be shown inside a card
		val ancho = source.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO }?.width ?: return
		if (ancho > ANCHO_MAXIMO) return

		val duracion = (item.runTimeTicks ?: 0L) / TICKS_PER_MS
		val visto = (item.userData?.playbackPositionTicks ?: 0L) / TICKS_PER_MS
		val comienzo = if (item.type == BaseItemKind.MOVIE) COMIENZO_PELICULA else COMIENZO_CAPITULO
		val posicion = if (visto > 0) visto else if (duracion > comienzo * 2) comienzo else 0L

		val actual = crear()
		clave = titulo.clave
		actual.trackSelectionParameters = actual.trackSelectionParameters.buildUpon()
			.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, modo == ModoPrevia.SIN_SONIDO)
			.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
			.build()
		actual.setMediaItem(MediaItem.fromUri(api.videosApi.getVideoStreamUrl(itemId = item.id, static = true, mediaSourceId = source.id)), posicion)
		actual.prepare()
		actual.play()
		delay(DURACION_MAXIMA)
		parar()
	}

	fun conectar(view: TextureView) = player?.setVideoTextureView(view)
	fun desconectar(view: TextureView) = player?.clearVideoTextureView(view)

	fun parar() {
		if (clave == null) return
		clave = null
		visible = false
		player?.stop()
		player?.clearMediaItems()
	}

	fun liberar() {
		clave = null
		visible = false
		player?.release()
		player = null
	}
}

@Composable
fun rememberVistaPrevia(): VistaPrevia {
	val context = LocalContext.current
	val api = koinInject<ApiClient>()
	val casa = koinInject<CasaApi>()
	val previa = remember { VistaPrevia(context, api, casa) }
	LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { previa.parar() }
	DisposableEffect(Unit) { onDispose { previa.liberar() } }
	return previa
}

/**
 * The video of the card, covers it completely.
 */
@Composable
fun BoxScope.VideoPrevio(titulo: Titulo, ancho: Dp, alto: Dp) {
	val previa = LocalVistaPrevia.current ?: return
	if (previa.clave != titulo.clave) return
	val alfa by animateFloatAsState(if (previa.visible) 1f else 0f, tween(180))
	val masAncho = previa.proporcion >= ancho / alto
	Box(
		Modifier
			.fillMaxSize()
			.graphicsLayer { alpha = alfa },
		contentAlignment = Alignment.Center,
	) {
		AndroidView(
			factory = { context -> TextureView(context).apply { isFocusable = false }.also(previa::conectar) },
			onRelease = { previa.desconectar(it) },
			modifier = Modifier.requiredSize(
				width = if (masAncho) alto * previa.proporcion else ancho,
				height = if (masAncho) alto else ancho / previa.proporcion,
			),
		)
	}
}
