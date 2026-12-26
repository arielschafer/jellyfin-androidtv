package org.jellyfin.androidtv.casa

import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.koin.android.ext.android.inject
import timber.log.Timber
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Plays a video while it is still being downloaded. The server waits when a part is not available yet.
 */
@OptIn(UnstableApi::class)
class VivoFragment : Fragment() {
	companion object {
		const val DIRECCION = "direccion"
		const val NOMBRE = "nombre"
		const val DETALLE = "detalle"

		private const val ESPERA_DATOS = 900_000
		private const val ESPERA_CONEXION = 8_000
		private const val SALTO = 10_000L
		private const val MARGEN_FINAL = 15_000L
		private const val OCULTAR = 4_000L
		private const val REFRESCO_ESTADO = 6
		private const val SUBTITULOS_ARRIBA = 0.26f

		// Where each video was left, only until the app is closed
		private val posiciones = mutableMapOf<String, Long>()
	}

	private val navigationRepository by inject<NavigationRepository>()
	private val direccion get() = arguments?.getString(DIRECCION).orEmpty()
	private var player: ExoPlayer? = null
	private var subtitulosElegidos = false
	private var subtitulos: SubtitleView? = null
	private var ocultarEn = 0L

	private var posicion by mutableLongStateOf(0L)
	private var duracion by mutableLongStateOf(0L)
	private var disponible by mutableFloatStateOf(0f)
	private var pausado by mutableStateOf(false)
	private var esperando by mutableStateOf(true)
	private var controles by mutableStateOf(true)

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val context = requireContext()
		val nuevo = ExoPlayer.Builder(context)
			.setRenderersFactory(DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
			.setMediaSourceFactory(DefaultMediaSourceFactory(
				DefaultHttpDataSource.Factory().setConnectTimeoutMs(ESPERA_CONEXION).setReadTimeoutMs(ESPERA_DATOS)
			))
			.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
			.build()
		player = nuevo
		nuevo.addListener(listener)
		nuevo.setMediaItem(MediaItem.fromUri(direccion), posiciones[direccion] ?: 0L)
		nuevo.prepare()
		nuevo.play()

		val completo = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
		return object : FrameLayout(context) {
			override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(
				MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
				MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(heightMeasureSpec), MeasureSpec.EXACTLY),
			)
		}.apply {
			setBackgroundColor(android.graphics.Color.BLACK)
			keepScreenOn = true
			isFocusable = true
			isFocusableInTouchMode = true
			descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
			setOnKeyListener { _, keyCode, event -> onKey(keyCode, event) }
			addView(PlayerView(context).apply {
				useController = false
				player = nuevo
				subtitulos = subtitleView
				subtitleView?.setApplyEmbeddedStyles(false)
				subtitleView?.setStyle(CaptionStyleCompat(
					android.graphics.Color.WHITE,
					android.graphics.Color.TRANSPARENT,
					android.graphics.Color.TRANSPARENT,
					CaptionStyleCompat.EDGE_TYPE_OUTLINE,
					android.graphics.Color.BLACK,
					null,
				))
			}, completo)
			addView(ComposeView(context).apply {
				setContent { JellyfinTheme { Controles() } }
			}, completo)
		}
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		view.requestFocus()
		mostrarControles()
		viewLifecycleOwner.lifecycleScope.launch {
			var vuelta = 0
			while (true) {
				if (vuelta++ % REFRESCO_ESTADO == 0) launch { actualizarDisponible() }
				player?.let {
					posicion = it.currentPosition
					duracion = it.duration.coerceAtLeast(0L)
				}
				if (controles && !pausado && !esperando && System.currentTimeMillis() > ocultarEn) controles = false
				subtitulos?.setBottomPaddingFraction(if (controles || pausado) SUBTITULOS_ARRIBA else SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
				delay(1_000)
			}
		}
	}

	override fun onPause() {
		super.onPause()
		player?.pause()
	}

	override fun onResume() {
		super.onResume()
		view?.requestFocus()
	}

	override fun onDestroyView() {
		player?.let {
			posiciones[direccion] = it.currentPosition
			it.release()
		}
		player = null
		subtitulos = null
		super.onDestroyView()
	}

	private val listener = object : Player.Listener {
		override fun onPlaybackStateChanged(playbackState: Int) {
			esperando = playbackState == Player.STATE_BUFFERING
			if (playbackState == Player.STATE_ENDED) {
				posiciones.remove(direccion)
				player?.seekTo(0)
				cerrar()
			}
		}

		override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
			pausado = !playWhenReady
		}

		override fun onTracksChanged(tracks: Tracks) {
			if (subtitulosElegidos || tracks.isEmpty) return
			subtitulosElegidos = true
			val audio = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }?.getTrackFormat(0)?.language
			val castellano = if (audio.esEspanol()) null else subtitulos(tracks).firstOrNull { grupo ->
				val formato = grupo.getTrackFormat(0)
				formato.language.esEspanol() && formato.selectionFlags and C.SELECTION_FLAG_FORCED == 0
			}
			elegirSubtitulo(castellano)
		}

		override fun onPlayerError(error: PlaybackException) {
			Timber.w(error, "Unable to play unfinished download")
			context?.let { Toast.makeText(it, "No se puede seguir por ahora. Probá de nuevo en unos minutos", Toast.LENGTH_LONG).show() }
			cerrar()
		}
	}

	private fun String?.esEspanol() = this != null && (startsWith("es") || startsWith("spa"))

	private fun subtitulos(tracks: Tracks) = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isTrackSupported(0) }

	private fun elegirSubtitulo(grupo: Tracks.Group?) {
		val actual = player ?: return
		actual.trackSelectionParameters = actual.trackSelectionParameters.buildUpon()
			.clearOverridesOfType(C.TRACK_TYPE_TEXT)
			.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, grupo == null)
			.apply { if (grupo != null) addOverride(TrackSelectionOverride(grupo.mediaTrackGroup, 0)) }
			.build()
	}

	private fun siguienteSubtitulo() {
		val tracks = player?.currentTracks ?: return
		val opciones = subtitulos(tracks)
		val siguiente = opciones.getOrNull(opciones.indexOfFirst { it.isSelected } + 1)
		elegirSubtitulo(siguiente)
		val formato = siguiente?.getTrackFormat(0)
		val nombre = when {
			opciones.isEmpty() -> "Este video no trae subtítulos"
			formato == null -> "Sin subtítulos"
			else -> "Subtítulos: " + listOfNotNull(
				formato.language?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.forLanguageTag("es-AR")) },
				formato.label,
			).joinToString(", ").ifEmpty { "sin nombre" }
		}
		Toast.makeText(requireContext(), nombre, Toast.LENGTH_SHORT).show()
	}

	private suspend fun actualizarDisponible() {
		val hash = direccion.substringAfterLast('/')
		intentar {
			withContext(Dispatchers.IO) {
				val connection = URL(direccion.substringBefore("/v/") + "/estado").openConnection() as HttpURLConnection
				connection.connectTimeout = ESPERA_CONEXION
				connection.readTimeout = ESPERA_CONEXION
				try {
					connection.inputStream.use { it.readBytes().decodeToString() }
				} finally {
					connection.disconnect()
				}
			}
		}.onSuccess { texto ->
			val video = Json.parseToJsonElement(texto).jsonObject.objeto("videos")?.objeto(hash) ?: return@onSuccess
			val total = video.texto("total")?.toFloatOrNull() ?: return@onSuccess
			if (total > 0) disponible = ((video.texto("listo")?.toFloatOrNull() ?: 0f) / total).coerceIn(0f, 1f)
		}
	}

	private fun mostrarControles() {
		controles = true
		subtitulos?.setBottomPaddingFraction(SUBTITULOS_ARRIBA)
		ocultarEn = System.currentTimeMillis() + OCULTAR
	}

	private fun saltar(cambio: Long) {
		val actual = player ?: return
		val total = actual.duration.takeIf { it > 0 } ?: return
		// Don't go to a part that is not available yet
		val limite = if (disponible >= 1f) total - 1_000 else (total * disponible).toLong() - MARGEN_FINAL
		val destino = actual.currentPosition + cambio
		if (cambio > 0 && destino > limite) {
			Toast.makeText(requireContext(), "Esa parte todavía no bajó", Toast.LENGTH_SHORT).show()
			return
		}
		actual.seekTo(destino.coerceAtLeast(0L))
		posicion = actual.currentPosition
	}

	private fun onKey(keyCode: Int, event: KeyEvent): Boolean {
		val accion: () -> Unit = when (keyCode) {
			KeyEvent.KEYCODE_DPAD_CENTER,
			KeyEvent.KEYCODE_ENTER,
			KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
			KeyEvent.KEYCODE_MEDIA_PLAY,
			KeyEvent.KEYCODE_MEDIA_PAUSE -> {
				{ player?.let { it.playWhenReady = !it.playWhenReady } }
			}

			KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
				{ saltar(-SALTO) }
			}
			KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
				{ saltar(SALTO) }
			}
			KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CAPTIONS -> {
				{ siguienteSubtitulo() }
			}
			KeyEvent.KEYCODE_DPAD_UP -> {
				{ }
			}
			else -> return false
		}
		if (event.action == KeyEvent.ACTION_DOWN) {
			mostrarControles()
			accion()
		}
		return true
	}

	private fun cerrar() {
		view?.post { if (isAdded) navigationRepository.goBack() }
	}

	@Composable
	private fun Controles() = Box(Modifier.fillMaxSize()) {
		if (esperando) Column(
			modifier = Modifier.align(Alignment.Center),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(14.dp),
		) {
			CircularProgressIndicator(Modifier.size(40.dp), color = CasaColores.violeta)
			Text("Esperando que baje…", color = Color.White, fontSize = 15.sp)
		}
		AnimatedVisibility(controles || pausado, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
					.padding(start = MARGEN, end = MARGEN, top = 60.dp, bottom = 28.dp),
				verticalArrangement = Arrangement.spacedBy(8.dp),
			) {
				Text(arguments?.getString(NOMBRE).orEmpty(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
				Text(arguments?.getString(DETALLE).orEmpty(), color = CasaColores.textoSuave, fontSize = 15.sp, maxLines = 1)
				Box(
					Modifier
						.fillMaxWidth()
						.height(6.dp)
						.clip(CircleShape)
						.background(Color.White.copy(alpha = 0.2f))
				) {
					Box(Modifier.fillMaxWidth(disponible).height(6.dp).background(Color.White.copy(alpha = 0.4f)))
					Box(Modifier.fillMaxWidth(if (duracion > 0) (posicion.toFloat() / duracion).coerceIn(0f, 1f) else 0f).height(6.dp).background(CasaColores.violeta))
				}
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
					Icon(
						painterResource(if (pausado) R.drawable.ic_play else R.drawable.ic_pause),
						contentDescription = null,
						tint = Color.White,
						modifier = Modifier.size(18.dp),
					)
					Text("${reloj(posicion)} / ${reloj(duracion)}", color = Color.White, fontSize = 14.sp)
					if (disponible < 1f) Text("Descargado ${(disponible * 100).toInt()}%", color = CasaColores.textoSuave, fontSize = 14.sp)
					Text("Flecha abajo: subtítulos", color = CasaColores.textoSuave, fontSize = 14.sp)
				}
			}
		}
	}

	private fun reloj(ms: Long): String {
		val segundos = ms / 1_000
		return if (segundos >= 3_600) String.format(Locale.ROOT, "%d:%02d:%02d", segundos / 3_600, segundos / 60 % 60, segundos % 60)
		else String.format(Locale.ROOT, "%d:%02d", segundos / 60, segundos % 60)
	}
}
