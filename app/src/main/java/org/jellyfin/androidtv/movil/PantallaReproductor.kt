package org.jellyfin.androidtv.movil

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.casa.CasaColores
import org.jellyfin.androidtv.casa.reloj

private const val OCULTAR = 4_000L
private const val PASO_RETRASO = 500L
private const val SALTO = 10_000L

private enum class MenuVideo { PISTAS, CALIDAD }

@OptIn(UnstableApi::class)
@Composable
internal fun PantallaReproductor(reproductor: ReproductorMovil, enVentana: Boolean, onVentana: () -> Unit, onTele: () -> Unit, onCerrar: () -> Unit) {
	var controles by remember { mutableStateOf(true) }
	var bloqueado by remember { mutableStateOf(false) }
	var menu by remember { mutableStateOf<MenuVideo?>(null) }
	var ampliado by remember { mutableStateOf(false) }
	var toques by remember { mutableIntStateOf(0) }
	var salto by remember { mutableStateOf<Int?>(null) }
	var ajuste by remember { mutableStateOf<Pair<Int, Float>?>(null) }

	LaunchedEffect(controles, toques, reproductor.reproduciendo, menu) {
		if (controles && reproductor.reproduciendo && menu == null) {
			delay(OCULTAR)
			controles = false
		}
	}
	LaunchedEffect(salto, toques) {
		if (salto != null) {
			delay(600)
			salto = null
		}
	}
	LaunchedEffect(ajuste) {
		if (ajuste != null) {
			delay(900)
			ajuste = null
		}
	}
	BackHandler {
		when {
			menu != null -> menu = null
			bloqueado -> controles = true
			else -> onCerrar()
		}
	}

	Box(Modifier.fillMaxSize().background(Color.Black)) {
		AndroidView(
			factory = { context ->
				PlayerView(context).apply {
					useController = false
					setShutterBackgroundColor(android.graphics.Color.BLACK)
					subtitleView?.apply {
						setApplyEmbeddedStyles(false)
						setFractionalTextSize(0.055f)
						setStyle(CaptionStyleCompat(android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null))
					}
				}
			},
			update = {
				it.player = reproductor.player
				it.resizeMode = if (ampliado) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
			},
			modifier = Modifier.fillMaxSize(),
		)

		reproductor.texto?.let { texto ->
			Text(
				texto.replace(Regex("<[^>]*>"), ""),
				color = Color.White,
				fontSize = if (enVentana) 9.sp else 21.sp,
				lineHeight = if (enVentana) 11.sp else 27.sp,
				fontWeight = FontWeight.SemiBold,
				textAlign = TextAlign.Center,
				style = TextStyle(shadow = Shadow(Color.Black, blurRadius = 8f)),
				modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (enVentana) 4.dp else if (controles) 96.dp else 26.dp).widthIn(max = 680.dp),
			)
		}
		if (enVentana) return@Box

		Gestos(
			habilitado = !bloqueado,
			onToque = {
				controles = !controles
				toques++
			},
			onDoble = { adelante ->
				reproductor.mover(if (adelante) SALTO else -SALTO)
				salto = if (adelante) 1 else -1
				toques++
			},
			onAjuste = { icono, valor -> ajuste = icono to valor },
		)

		salto?.let { lado ->
			Text(
				if (lado > 0) "+10 s" else "−10 s",
				fontSize = 20.sp,
				fontWeight = FontWeight.Bold,
				modifier = Modifier.align(if (lado > 0) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 90.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 18.dp, vertical = 10.dp),
			)
		}
		ajuste?.let { (icono, valor) -> Medidor(icono, valor) }

		if (reproductor.esperando && reproductor.error == null) CircularProgressIndicator(color = CasaColores.borde, modifier = Modifier.align(Alignment.Center).size(54.dp))

		AnimatedVisibility(controles && reproductor.error == null, enter = fadeIn(), exit = fadeOut()) {
			if (bloqueado) Box(Modifier.fillMaxSize()) {
				Row(
					Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp).clip(CircleShape).background(Color.White).clickable { bloqueado = false }.padding(horizontal = 20.dp, vertical = 12.dp),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(8.dp),
				) {
					Icon(painterResource(R.drawable.ic_movil_bloquear), null, Modifier.size(20.dp), tint = Color.Black)
					Text("Desbloquear", color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold)
				}
			} else Controles(
				reproductor,
				ampliado = ampliado,
				onAmpliar = { ampliado = !ampliado },
				onMenu = { menu = it },
				onBloquear = { bloqueado = true },
				onVentana = onVentana,
				onTele = onTele,
				onCerrar = onCerrar,
				onUso = { toques++ },
			)
		}

		if (!bloqueado) Column(
			Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.displayCutout).padding(end = 24.dp, bottom = if (controles) 104.dp else 32.dp),
			horizontalAlignment = Alignment.End,
			verticalArrangement = Arrangement.spacedBy(10.dp),
		) {
			reproductor.saltar?.let { (nombre, fin) -> BotonFlotante(nombre) { reproductor.ir(fin) } }
			if (reproductor.cercaDelFinal) BotonFlotante("Siguiente episodio") { reproductor.pasarAlSiguiente() }
		}

		reproductor.aviso?.let {
			Text(
				it,
				fontSize = 14.sp,
				textAlign = TextAlign.Center,
				modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp).widthIn(max = 520.dp).background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 10.dp),
			)
		}

		reproductor.error?.let {
			Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
				Text(it, fontSize = 17.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 460.dp))
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
					BotonGrande("Reintentar", R.drawable.ic_loop, Modifier.width(170.dp), principal = true, onClick = reproductor::reintentar)
					BotonGrande("Cerrar", null, Modifier.width(130.dp), onClick = onCerrar)
				}
			}
		}

		menu?.let { Menu(it, reproductor) { menu = null } }
	}
}

@Composable
private fun BotonFlotante(texto: String, onClick: () -> Unit) = Text(
	texto,
	color = Color.Black,
	fontSize = 15.sp,
	fontWeight = FontWeight.Bold,
	modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color.White).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 11.dp),
)

@Composable
private fun BoxScope.Medidor(icono: Int, valor: Float) = Row(
	Modifier.align(Alignment.TopCenter).padding(top = 28.dp).background(Color.Black.copy(alpha = 0.65f), CircleShape).padding(horizontal = 18.dp, vertical = 11.dp),
	verticalAlignment = Alignment.CenterVertically,
	horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
	Icon(painterResource(icono), null, Modifier.size(20.dp))
	Barra(valor, Modifier.width(150.dp), Color.White)
}

/**
 * Tap to show the controls, twice to jump, and slide up or down for the brightness (left) and the volume (right).
 */
@Composable
private fun Gestos(habilitado: Boolean, onToque: () -> Unit, onDoble: (Boolean) -> Unit, onAjuste: (Int, Float) -> Unit) {
	val activity = LocalActivity.current
	val audio = LocalContext.current.getSystemService(Context.AUDIO_SERVICE) as AudioManager
	Box(
		Modifier
			.fillMaxSize()
			.pointerInput(habilitado) {
				detectTapGestures(
					onTap = { onToque() },
					onDoubleTap = if (habilitado) { lugar -> onDoble(lugar.x > size.width / 2) } else null,
				)
			}
			.pointerInput(habilitado) {
				if (!habilitado) return@pointerInput
				var izquierda = false
				var valor = 0f
				detectVerticalDragGestures(
					onDragStart = { lugar ->
						izquierda = lugar.x < size.width / 2
						valor = if (izquierda) activity.brillo() else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
					},
				) { cambio, cuanto ->
					cambio.consume()
					valor = (valor - cuanto / (size.height * 0.7f)).coerceIn(0f, 1f)
					if (izquierda) activity?.window?.let { ventana -> ventana.attributes = ventana.attributes.apply { screenBrightness = valor.coerceAtLeast(0.01f) } }
					else audio.setStreamVolume(AudioManager.STREAM_MUSIC, (valor * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).toInt(), 0)
					onAjuste(if (izquierda) R.drawable.ic_movil_brillo else R.drawable.ic_movil_volumen, valor)
				}
			}
	)
}

private fun Activity?.brillo(): Float = this?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f

@Composable
private fun Controles(
	reproductor: ReproductorMovil,
	ampliado: Boolean,
	onAmpliar: () -> Unit,
	onMenu: (MenuVideo) -> Unit,
	onBloquear: () -> Unit,
	onVentana: () -> Unit,
	onTele: () -> Unit,
	onCerrar: () -> Unit,
	onUso: () -> Unit,
) = Box(Modifier.fillMaxSize()) {
	Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(110.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent))))
	Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(170.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f)))))

	Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout).padding(horizontal = 16.dp, vertical = 10.dp)) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			Icono(R.drawable.ic_movil_volver, "Volver", onClick = onCerrar)
			Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
				Text(reproductor.titulo, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
				if (reproductor.detalle.isNotBlank()) Text(reproductor.detalle, color = Negros.suave, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
			if (reproductor.identificador != null) BotonTransmitir(onElegir = onTele)
			Icono(R.drawable.ic_movil_bloquear, "Bloquear la pantalla", onClick = onBloquear)
			Icono(R.drawable.ic_movil_ventana, "Ver en ventana", onClick = onVentana)
			Icono(R.drawable.ic_aspect_ratio, if (ampliado) "Ajustar a la pantalla" else "Ampliar", tint = if (ampliado) CasaColores.violeta else Color.White, onClick = onAmpliar)
		}
		Spacer(Modifier.weight(1f))
		Progreso(reproductor, onUso)
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
			AccionVideo(R.drawable.ic_subtitles, "Audio y subtítulos") { onMenu(MenuVideo.PISTAS) }
			if (!reproductor.enCelular && reproductor.item != null) AccionVideo(R.drawable.ic_select_quality, "Calidad: ${reproductor.calidad.texto}") { onMenu(MenuVideo.CALIDAD) }
			if (reproductor.haySiguiente) AccionVideo(R.drawable.ic_next, "Siguiente episodio") { reproductor.pasarAlSiguiente() }
		}
	}

	Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(56.dp), verticalAlignment = Alignment.CenterVertically) {
		Icono(R.drawable.ic_rewind, "Retroceder 10 segundos", Modifier.size(60.dp), 36.dp) {
			reproductor.mover(-SALTO)
			onUso()
		}
		if (reproductor.esperando) Spacer(Modifier.size(76.dp)) else Icono(if (reproductor.reproduciendo) R.drawable.ic_pause else R.drawable.ic_play, if (reproductor.reproduciendo) "Pausar" else "Reproducir", Modifier.size(76.dp), 58.dp) {
			reproductor.alternar()
			onUso()
		}
		Icono(R.drawable.ic_fast_forward, "Adelantar 10 segundos", Modifier.size(60.dp), 36.dp) {
			reproductor.mover(SALTO)
			onUso()
		}
	}
}

@Composable
private fun AccionVideo(icono: Int, texto: String, onClick: () -> Unit) = Row(
	Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp),
	verticalAlignment = Alignment.CenterVertically,
	horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
	Icon(painterResource(icono), null, Modifier.size(20.dp))
	Text(texto, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Progreso(reproductor: ReproductorMovil, onUso: () -> Unit) {
	var arrastrando by remember { mutableStateOf<Float?>(null) }
	val total = reproductor.duracion.coerceAtLeast(1L)
	val actual = arrastrando ?: (reproductor.posicion.toFloat() / total).coerceIn(0f, 1f)
	Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
		Text(reloj((actual * total).toLong()), fontSize = 13.sp)
		Slider(
			value = actual,
			onValueChange = {
				arrastrando = it
				onUso()
			},
			onValueChangeFinished = {
				arrastrando?.let { reproductor.ir((it * total).toLong()) }
				arrastrando = null
			},
			thumb = { Box(Modifier.size(16.dp).background(CasaColores.borde, CircleShape)) },
			track = { estado ->
				SliderDefaults.Track(
					sliderState = estado,
					modifier = Modifier.height(4.dp),
					colors = SliderDefaults.colors(activeTrackColor = CasaColores.borde, inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
					drawStopIndicator = null,
					thumbTrackGapSize = 0.dp,
				)
			},
			modifier = Modifier.weight(1f),
		)
		Text("−" + reloj(total - (actual * total).toLong()), fontSize = 13.sp)
	}
}

@Composable
private fun BoxScope.Menu(menu: MenuVideo, reproductor: ReproductorMovil, onCerrar: () -> Unit) {
	Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).clickable(onClick = onCerrar))
	Column(
		Modifier
			.align(Alignment.CenterEnd)
			.fillMaxHeight()
			.width(if (menu == MenuVideo.PISTAS) 600.dp else 380.dp)
			.background(CasaColores.panel)
			.clickable(enabled = false) {}
			.windowInsetsPadding(WindowInsets.displayCutout)
			.padding(vertical = 10.dp),
	) {
		Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
			Text(if (menu == MenuVideo.PISTAS) "Audio y subtítulos" else "Calidad", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
			Icono(R.drawable.ic_movil_cerrar, "Cerrar", onClick = onCerrar)
		}
		when (menu) {
			MenuVideo.CALIDAD -> Column(Modifier.verticalScroll(rememberScrollState())) {
				for (calidad in CalidadReproduccion.entries) RenglonHoja(calidad.texto, calidad.detalle, marcado = calidad == reproductor.calidad) {
					reproductor.cambiarCalidad(calidad)
					onCerrar()
				}
			}

			MenuVideo.PISTAS -> Row(Modifier.fillMaxSize()) {
				var version by remember { mutableIntStateOf(0) }
				Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
					Text("Audio", color = Negros.suave, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
					for (opcion in remember(version, reproductor.fuente) { reproductor.audios() }) RenglonHoja(opcion.nombre, marcado = opcion.elegida) {
						opcion.elegir()
						version++
						onCerrar()
					}
				}
				Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
					Text("Subtítulos", color = Negros.suave, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
					val opciones = remember(version, reproductor.fuente, reproductor.subtitulo) { reproductor.subtitulos() }
					if (opciones.isEmpty()) Text("Este video no tiene subtítulos", color = Negros.suave, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp))
					for (opcion in opciones) RenglonHoja(opcion.nombre, marcado = opcion.elegida) {
						opcion.elegir()
						version++
						onCerrar()
					}
					if (reproductor.puedeBuscar) RenglonHoja("Buscar otros en español", icono = R.drawable.ic_search, color = CasaColores.violeta) {
						reproductor.buscarSubtitulos()
						onCerrar()
					}
					if (reproductor.conRetraso) Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
						Text("Sincronizar", fontSize = 14.sp, modifier = Modifier.weight(1f))
						Pastilla("−", false) { reproductor.retraso -= PASO_RETRASO }
						Text(String.format(java.util.Locale.forLanguageTag("es-AR"), "%+.1f s", reproductor.retraso / 1_000f), fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.width(62.dp))
						Pastilla("+", false) { reproductor.retraso += PASO_RETRASO }
					}
				}
			}
		}
	}
}
