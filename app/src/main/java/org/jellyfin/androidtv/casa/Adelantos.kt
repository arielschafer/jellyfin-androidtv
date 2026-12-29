package org.jellyfin.androidtv.casa

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import java.time.LocalTime
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.integration.dream.composable.DreamHeader
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.ZoomBox
import org.koin.compose.koinInject
import timber.log.Timber

private const val ORIGEN = "https://${BuildConfig.APPLICATION_ID}"
private const val DURACION_TOTAL = 40 * 60_000L
private const val DURACION_IMAGEN = 15_000L
private const val DURACION_VIDEO = 180_000L
private const val ESPERA_COMIENZO = 15_000L
private const val ESPERA_ERROR = 5_000L
private const val MAX_VIDEOS = 3
internal const val ANCHO_PAGINA = 1920
private const val VOLUMEN = 25
private val HORAS_SONIDO = 8..21

// Not zero, a view that is never drawn could stop playing
private const val ALFA_OCULTO = 0.01f
private val VIDEO_REGEX = Regex("[A-Za-z0-9_-]{11}")

private enum class Aviso { COMIENZO, FIN }

private data class Adelanto(val titulo: Titulo, val fondo: String?, val datos: String, val videos: List<String>)

/**
 * Shows trailers of series while nobody is using the app. Ends after a while so the television doesn't use the network all night,
 * [respaldo] is used from that moment on and when there is nothing to show.
 */
@Composable
fun Adelantos(onCambio: (Titulo?) -> Unit, respaldo: @Composable () -> Unit) {
	val casa = koinInject<CasaApi>()
	val catalogo = koinInject<Catalogo>()
	val avisos = remember { Channel<Aviso>(Channel.UNLIMITED) }
	var actual by remember { mutableStateOf<Adelanto?>(null) }
	var video by remember { mutableStateOf(false) }
	var terminado by remember { mutableStateOf(!casa.adelantos || !casa.conectada.value) }

	suspend fun esperar(aviso: Aviso): Boolean {
		while (true) {
			val recibido = avisos.receive()
			if (recibido == aviso) return true
			if (recibido == Aviso.FIN) return false
		}
	}

	suspend fun pasar(titulo: Titulo): Boolean {
		val tipo = titulo.tipo ?: return false
		val datos = intentar { catalogo.seerr("${tipo.ruta}/${titulo.tmdb}") }.getOrNull() ?: return false
		val temporadas = datos.lista("seasons").count { (it.numero("seasonNumber") ?: 0) > 0 }
		val adelanto = Adelanto(
			titulo = titulo,
			fondo = datos.texto("backdropPath")?.let { "https://image.tmdb.org/t/p/w1280$it" } ?: titulo.fondo ?: return false,
			datos = listOfNotNull(
				datos.texto("firstAirDate")?.take(4),
				datos.lista("genres").firstOrNull()?.texto("name"),
				temporadas.takeIf { it > 0 }?.let { if (it == 1) "1 temporada" else "$it temporadas" },
			).joinToString("  •  "),
			videos = datos.lista("videos").mapNotNull { it.texto("clave") }.filter { it.matches(VIDEO_REGEX) }.take(MAX_VIDEOS),
		)

		while (avisos.tryReceive().isSuccess) Unit
		video = false
		actual = adelanto
		onCambio(titulo)
		val comenzo = adelanto.videos.isNotEmpty() && withTimeoutOrNull(ESPERA_COMIENZO) { esperar(Aviso.COMIENZO) } == true
		if (comenzo) {
			video = true
			withTimeoutOrNull(DURACION_VIDEO) { esperar(Aviso.FIN) }
			video = false
		} else {
			delay(DURACION_IMAGEN)
		}
		return true
	}

	LaunchedEffect(Unit) {
		if (terminado) return@LaunchedEffect
		withTimeoutOrNull(DURACION_TOTAL) {
			val titulos = intentar { catalogo.adelantos() }.getOrNull().orEmpty()
			for (titulo in titulos) if (!pasar(titulo)) delay(ESPERA_ERROR)
		}
		onCambio(null)
		actual = null
		terminado = true
	}

	val adelanto = actual
	if (terminado || adelanto == null) {
		respaldo()
		return
	}

	Box(Modifier.fillMaxSize().background(Color.Black)) {
		Crossfade(adelanto, animationSpec = tween(1_000), label = "Adelanto") { visible ->
			key(visible.titulo.clave) {
				ZoomBox(initialValue = 1f, targetValue = 1.08f, delayMillis = 0, durationMillis = 30_000) {
					AsyncImage(model = visible.fondo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
				}
			}
		}

		val alfa by animateFloatAsState(if (video) 1f else ALFA_OCULTO, tween(800), label = "Video")
		if (adelanto.videos.isNotEmpty()) key(adelanto.titulo.clave) {
			AndroidView(
				factory = { context -> VideoAdelanto(context, adelanto.videos, casa.adelantosConSonido && LocalTime.now().hour in HORAS_SONIDO) { avisos.trySend(it) } },
				onRelease = { it.liberar() },
				modifier = Modifier.fillMaxSize().graphicsLayer { alpha = alfa },
			)
		}

		// Darker behind the text, the video stays visible
		Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f))))
		Column(
			Modifier.align(Alignment.BottomStart).fillMaxWidth(0.62f).padding(start = 48.dp, bottom = 36.dp),
			verticalArrangement = Arrangement.spacedBy(6.dp),
		) {
			Text(adelanto.titulo.nombre, color = Color.White, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
			Text(adelanto.datos, color = Color.White, fontSize = 13.sp)
			if (!video && adelanto.titulo.resumen.isNotBlank()) Text(
				adelanto.titulo.resumen,
				color = CasaColores.textoSuave,
				fontSize = 13.sp,
				lineHeight = 18.sp,
				maxLines = 3,
				overflow = TextOverflow.Ellipsis,
			)
			Text("OK: ver detalles", color = CasaColores.violeta, fontSize = 12.sp, fontWeight = FontWeight.Bold)
		}
		DreamHeader(showClock = true)
	}
}

/**
 * Player of YouTube without controls. It never takes the focus.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
private class VideoAdelanto(context: Context, videos: List<String>, private val conSonido: Boolean, private val avisar: (Aviso) -> Unit) : FrameLayout(context) {
	private var webView: WebView? = null

	init {
		isFocusable = false
		descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
		try {
			webView = WebView(context).apply {
				setBackgroundColor(android.graphics.Color.BLACK)
				isFocusable = false
				settings.javaScriptEnabled = true
				// YouTube chooses the quality by the size of the page, use the one of the screen and not a smaller one
				settings.useWideViewPort = true
				settings.loadWithOverviewMode = true
				settings.mediaPlaybackRequiresUserGesture = false
				webChromeClient = WebChromeClient()
				webViewClient = object : WebViewClient() {
					// Same as in the trailers, YouTube needs a page with a real address
					override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
						if (request.url.toString() != "$ORIGEN/adelanto") null
						else WebResourceResponse("text/html", "utf-8", pagina(videos).byteInputStream())
				}
				addJavascriptInterface(Puente(), "Puente")
				loadUrl("$ORIGEN/adelanto")
			}
			addView(webView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
		} catch (@Suppress("TooGenericExceptionCaught") err: RuntimeException) {
			// Thrown when the device has no web view
			Timber.w(err, "Unable to create web view")
			avisar(Aviso.FIN)
		}
	}

	fun liberar() {
		webView?.let {
			removeView(it)
			it.destroy()
		}
		webView = null
	}

	private inner class Puente {
		@JavascriptInterface
		fun comienzo() = avisar(Aviso.COMIENZO)

		@JavascriptInterface
		fun fin() = avisar(Aviso.FIN)
	}

	// The name of the video is visible in the first seconds and suggestions at the end, skip both
	private fun pagina(videos: List<String>) = """
		<!doctype html>
		<html><head><meta name="viewport" content="width=$ANCHO_PAGINA"><meta name="referrer" content="strict-origin-when-cross-origin">
		<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#v{width:100%;height:100%;border:0}</style></head>
		<body><div id="v"></div><script>
		var p,videos='${videos.joinToString(",")}'.split(','),n=0,anda=false;
		function onYouTubeIframeAPIReady(){
			p=new YT.Player('v',{width:'100%',height:'100%',videoId:videos[n],
				playerVars:{autoplay:1,mute:1,controls:0,rel:0,playsinline:1,fs:0,disablekb:1,iv_load_policy:3,hl:'es',cc_lang_pref:'es',cc_load_policy:1,origin:location.origin},
				events:{onReady:function(e){e.target.mute();e.target.playVideo()},
					onStateChange:function(e){
						if(e.data===1&&!anda){anda=true;setTimeout(function(){if($conSonido){p.setVolume($VOLUMEN);p.unMute()}Puente.comienzo()},3500);
							setInterval(function(){if(p.getDuration()>0&&p.getDuration()-p.getCurrentTime()<2)Puente.fin()},500)}
						if(e.data===0&&anda)Puente.fin()},
					onError:function(e){if(++n<videos.length)p.loadVideoById(videos[n]);else Puente.fin()}}});
		}
		</script><script src="https://www.youtube.com/iframe_api" onerror="Puente.fin()"></script></body></html>
	""".trimIndent()
}
