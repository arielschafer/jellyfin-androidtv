package org.jellyfin.androidtv.movil

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.casa.CasaColores
import org.jellyfin.androidtv.casa.reloj
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.koin.compose.koinInject

private const val SALTO = 10_000L
private const val ESPERA_TELES = 7_000L

/**
 * The remote control of what is on the television.
 */
class TeleActivity : ComponentActivity() {
	companion object {
		fun abrir(context: Context) = context.startActivity(Intent(context, TeleActivity::class.java))
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
		setContent { TemaMovil { ControlTele(onCerrar = ::finish) } }
	}
}

/**
 * Not shown when the phone can't use a Chromecast.
 */
@Composable
fun BotonTransmitir(modifier: Modifier = Modifier, onElegir: (() -> Unit)? = null) {
	val tele = koinInject<Transmision>()
	val context = LocalContext.current
	var eligiendo by remember { mutableStateOf(false) }
	if (!tele.disponible) return
	Icono(if (tele.conectada != null) R.drawable.ic_movil_transmitiendo else R.drawable.ic_movil_transmitir, "Transmitir a la TV", modifier, tint = if (tele.activa) CasaColores.violeta else Color.White) {
		if (tele.activa && onElegir == null) TeleActivity.abrir(context) else if (tele.activa) onElegir?.invoke() else eligiendo = true
	}
	if (eligiendo) ElegirTele(onCerrar = { eligiendo = false }) { eleccion ->
		eligiendo = false
		tele.conectar(eleccion)
		if (onElegir != null) onElegir() else TeleActivity.abrir(context)
	}
}

@Composable
private fun ElegirTele(onCerrar: () -> Unit, onTele: (Tele) -> Unit) {
	val tele = koinInject<Transmision>()
	var demora by remember { mutableStateOf(false) }
	DisposableEffect(Unit) {
		tele.buscar()
		onDispose { tele.dejarDeBuscar() }
	}
	LaunchedEffect(Unit) {
		delay(ESPERA_TELES)
		demora = true
	}
	Hoja("Transmitir a", onCerrar) {
		for (opcion in tele.teles) RenglonHoja(opcion.nombre, opcion.detalle, icono = R.drawable.ic_tv) { onTele(opcion) }
		if (tele.teles.isEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
			if (demora) Icon(painterResource(R.drawable.ic_error), null, Modifier.size(24.dp), tint = Negros.suave)
			else CircularProgressIndicator(color = CasaColores.borde, modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
			Text(
				if (demora) "No se encontraron dispositivos. El celular tiene que estar conectado al mismo Wi-Fi que la TV." else "Buscando dispositivos…",
				color = Negros.suave,
				fontSize = 14.sp,
				lineHeight = 20.sp,
			)
		}
	}
}

/**
 * Stays above the tabs while something is on the television.
 */
@Composable
fun BarraTele() {
	val tele = koinInject<Transmision>()
	val context = LocalContext.current
	if (!tele.activa) return
	Column(Modifier.fillMaxWidth().background(Negros.superficie).clickable { TeleActivity.abrir(context) }) {
		Barra(if (tele.duracion > 0) tele.posicion.toFloat() / tele.duracion else 0f, Modifier.fillMaxWidth())
		Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
			Icon(painterResource(R.drawable.ic_movil_transmitiendo), null, Modifier.size(22.dp), tint = CasaColores.violeta)
			Column(Modifier.weight(1f)) {
				Text(tele.titulo.ifBlank { tele.conectada ?: tele.conectando.orEmpty() }, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text(
					when {
						tele.conectada == null -> "Conectando…"
						tele.item == null -> "Conectado. Elija qué reproducir"
						else -> "Reproduciendo en ${tele.conectada}"
					},
					color = Negros.suave, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
				)
			}
			if (tele.item != null && !tele.esperando) Icono(if (tele.reproduciendo) R.drawable.ic_pause else R.drawable.ic_play, if (tele.reproduciendo) "Pausar" else "Reproducir", onClick = tele::alternar)
			else Spacer(Modifier.size(44.dp))
		}
	}
}

@Composable
private fun ControlTele(onCerrar: () -> Unit) {
	val tele = koinInject<Transmision>()
	val api = koinInject<ApiClient>()
	var pistas by remember { mutableStateOf(false) }
	// Closed from the television, or it was never connected
	LaunchedEffect(tele.activa, tele.error) { if (!tele.activa && tele.error == null) onCerrar() }
	DisposableEffect(Unit) { onDispose { tele.olvidarError() } }

	Column(Modifier.fillMaxSize().background(Negros.fondo)) {
		Encabezado(tele.conectada ?: tele.conectando ?: "Transmitir", onCerrar)
		Column(
			Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
		) {
			val video = tele.item
			val falla = tele.error
			when {
				falla != null -> {
					Icon(painterResource(R.drawable.ic_error), null, Modifier.size(48.dp), tint = Negros.suave)
					Text(falla, fontSize = 17.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)
					BotonGrande("Aceptar", null, Modifier.width(160.dp), principal = true) {
						tele.olvidarError()
						if (tele.item == null) onCerrar()
					}
				}

				video == null -> {
					Box(Modifier.size(110.dp).background(Negros.superficie, CircleShape), contentAlignment = Alignment.Center) {
						if (tele.conectada == null || tele.esperando) CircularProgressIndicator(color = CasaColores.borde, modifier = Modifier.size(110.dp), strokeWidth = 3.dp)
						Icon(painterResource(R.drawable.ic_tv), null, Modifier.size(46.dp), tint = CasaColores.violeta)
					}
					Text(if (tele.conectada == null) "Conectando…" else if (tele.esperando) "Preparando el video…" else "Conectado", fontSize = 20.sp, fontWeight = FontWeight.Bold)
					if (tele.conectada != null && !tele.esperando) {
						Text("Elija una película o un episodio y se reproducirá en la TV.", color = Negros.suave, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
						BotonGrande("Elegir qué ver", R.drawable.ic_search, Modifier.widthIn(max = 320.dp), principal = true, onClick = onCerrar)
					}
				}

				else -> {
					val afiche = remember(video.id) {
						val serie = video.seriesId.takeIf { video.type == BaseItemKind.EPISODE }
						api.imageApi.getItemImageUrl(itemId = serie ?: video.id, imageType = ImageType.PRIMARY, fillWidth = 700)
					}
					Box(Modifier.widthIn(max = 230.dp).fillMaxWidth().proporcionAfiche().clip(RoundedCornerShape(12.dp)).background(Negros.superficie)) {
						AsyncImage(model = afiche, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
					}
					Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
						Text(tele.titulo, fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
						if (tele.detalle.isNotBlank()) Text(tele.detalle, color = Negros.suave, fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
					}
					ProgresoTele(tele)
					Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
						Icono(R.drawable.ic_rewind, "Retroceder 10 segundos", Modifier.size(60.dp), 34.dp) { tele.mover(-SALTO) }
						Box(Modifier.size(76.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
							if (tele.esperando) CircularProgressIndicator(color = CasaColores.borde, modifier = Modifier.size(40.dp))
							else Icono(if (tele.reproduciendo) R.drawable.ic_pause else R.drawable.ic_play, if (tele.reproduciendo) "Pausar" else "Reproducir", Modifier.size(76.dp), 44.dp, Color.Black, tele::alternar)
						}
						Icono(R.drawable.ic_fast_forward, "Adelantar 10 segundos", Modifier.size(60.dp), 34.dp) { tele.mover(SALTO) }
					}
					Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
						BotonIconoMovil(R.drawable.ic_subtitles, "Audio y subtítulos") { pistas = true }
						if (video.type == BaseItemKind.EPISODE) BotonIconoMovil(R.drawable.ic_next, "Siguiente episodio") { tele.siguiente() }
					}
				}
			}
			if (tele.conectada != null && falla == null) {
				Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
					Icon(painterResource(R.drawable.ic_movil_volumen), "Volumen", Modifier.size(22.dp), tint = Negros.suave)
					Deslizador(tele.volumen, Modifier.weight(1f), onCambio = {}, onFin = tele::cambiarVolumen)
				}
			}
			if (tele.activa && falla == null) BotonGrande("Dejar de transmitir", R.drawable.ic_movil_cerrar, Modifier.widthIn(max = 320.dp)) {
				tele.desconectar()
				onCerrar()
			}
		}
	}

	if (pistas) Hoja("Audio y subtítulos", { pistas = false }) {
		Column(Modifier.verticalScroll(rememberScrollState())) {
			val textos = tele.subtitulos()
			Text("Audio", color = Negros.suave, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
			for (opcion in tele.audios()) RenglonHoja(opcion.nombre, marcado = opcion.elegida) {
				if (!opcion.elegida) opcion.elegir()
				pistas = false
			}
			Text("Subtítulos", color = Negros.suave, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
			if (textos.isEmpty()) Text("Este video no tiene subtítulos", color = Negros.suave, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
			for (opcion in textos) RenglonHoja(opcion.nombre, marcado = opcion.elegida) {
				if (!opcion.elegida) opcion.elegir()
				pistas = false
			}
		}
	}
}

@Composable
private fun ProgresoTele(tele: Transmision) {
	var arrastrando by remember { mutableStateOf<Float?>(null) }
	val total = tele.duracion.coerceAtLeast(1L)
	val actual = arrastrando ?: (tele.posicion.toFloat() / total).coerceIn(0f, 1f)
	Column(Modifier.fillMaxWidth()) {
		Deslizador(actual, onCambio = { arrastrando = it }) {
			tele.ir((it * total).toLong())
			arrastrando = null
		}
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
			Text(reloj((actual * total).toLong()), color = Negros.suave, fontSize = 13.sp)
			Text("−" + reloj(total - (actual * total).toLong()), color = Negros.suave, fontSize = 13.sp)
		}
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Deslizador(valor: Float, modifier: Modifier = Modifier, onCambio: (Float) -> Unit, onFin: (Float) -> Unit) {
	var arrastrando by remember { mutableStateOf<Float?>(null) }
	Slider(
		value = (arrastrando ?: valor).coerceIn(0f, 1f),
		onValueChange = {
			arrastrando = it
			onCambio(it)
		},
		onValueChangeFinished = {
			arrastrando?.let(onFin)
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
		modifier = modifier,
	)
}
