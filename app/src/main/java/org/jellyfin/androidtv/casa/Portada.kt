package org.jellyfin.androidtv.casa

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.R
import org.koin.compose.koinInject
import timber.log.Timber

// When the camera is inside of the tunnel and only a few lights are left
private const val INICIO_SALIDA = 2_750L
private const val DURACION_SALIDA = 700L
private const val ESPERA_VIDEO = 2_500L

// Only once each time the app is started
private var vista = false

/**
 * The video fills the view, what does not fit is cut on the sides.
 */
private fun TextureView.llenar(anchoVideo: Int, altoVideo: Int) {
	if (width == 0 || height == 0 || anchoVideo == 0 || altoVideo == 0) return
	val escala = maxOf(width / anchoVideo.toFloat(), height / altoVideo.toFloat())
	setTransform(Matrix().apply {
		setScale(anchoVideo * escala / width, altoVideo * escala / height, width / 2f, height / 2f)
	})
}

private class Intro(private val alFallar: () -> Unit) {
	private var player: MediaPlayer? = null
	private var surface: Surface? = null
	var empezo by mutableStateOf(false)
		private set

	fun preparar(view: TextureView, textura: SurfaceTexture, conSonido: Boolean) {
		runCatching {
			val nueva = Surface(textura).also { surface = it }
			val archivo = view.resources.openRawResourceFd(R.raw.intro_casa)
			player = MediaPlayer().apply {
				archivo.use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
				setSurface(nueva)
				if (!conSonido) setVolume(0f, 0f)
				setOnVideoSizeChangedListener { _, ancho, alto -> view.llenar(ancho, alto) }
				setOnInfoListener { _, que, _ ->
					if (que == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) empezo = true
					false
				}
				setOnErrorListener { _, que, extra ->
					Timber.w("The intro could not be played ($que, $extra)")
					alFallar()
					true
				}
				setOnPreparedListener { it.start() }
				prepareAsync()
			}
		}.onFailure {
			Timber.w(it, "The intro could not be opened")
			alFallar()
		}
	}

	fun ajustar(view: TextureView) {
		player?.let { view.llenar(it.videoWidth, it.videoHeight) }
	}

	fun liberar() {
		player?.release()
		player = null
		surface?.release()
		surface = null
	}
}

/**
 * The video with the logo, the rows are already behind it when the camera gets to the end of the tunnel.
 */
@Composable
fun Portada(conSonido: Boolean = true, alTerminar: () -> Unit) {
	var visible by remember { mutableStateOf(!vista) }
	if (!visible) {
		LaunchedEffect(Unit) { alTerminar() }
		return
	}
	val casa = koinInject<CasaApi>()
	val context = LocalContext.current
	var opacidad by remember { mutableFloatStateOf(1f) }
	val intro = remember { Intro { visible = false } }
	val view = remember {
		TextureView(context).apply {
			surfaceTextureListener = object : TextureView.SurfaceTextureListener {
				override fun onSurfaceTextureAvailable(textura: SurfaceTexture, ancho: Int, alto: Int) =
					intro.preparar(this@apply, textura, conSonido && casa.sonidoInicio)

				override fun onSurfaceTextureSizeChanged(textura: SurfaceTexture, ancho: Int, alto: Int) = intro.ajustar(this@apply)

				override fun onSurfaceTextureDestroyed(textura: SurfaceTexture): Boolean {
					intro.liberar()
					return true
				}

				override fun onSurfaceTextureUpdated(textura: SurfaceTexture) = Unit
			}
		}
	}
	DisposableEffect(Unit) {
		onDispose { intro.liberar() }
	}

	LaunchedEffect(Unit) {
		vista = true
		// Never keep someone waiting for it
		withTimeoutOrNull(ESPERA_VIDEO) {
			while (!intro.empezo) withFrameMillis { }
		}
		if (intro.empezo) {
			val inicio = withFrameMillis { it }
			var avance = 0f
			while (avance < 1f) {
				val ahora = withFrameMillis { it }
				avance = ((ahora - inicio - INICIO_SALIDA) / DURACION_SALIDA.toFloat()).coerceIn(0f, 1f)
				opacidad = 1f - avance
			}
		}
		visible = false
	}

	Box(
		Modifier
			.fillMaxSize()
			.graphicsLayer { alpha = opacidad }
			.background(CasaColores.fondo)
	) {
		// The view is transparent until the first frame is ready
		AndroidView(
			factory = { view },
			modifier = Modifier
				.fillMaxSize()
				.graphicsLayer { alpha = if (intro.empezo) 1f else 0f },
		)
	}
}
