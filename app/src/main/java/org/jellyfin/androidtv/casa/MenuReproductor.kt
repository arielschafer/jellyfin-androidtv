package org.jellyfin.androidtv.casa

import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text

const val COLUMNA_AUDIO = "Audio"
const val COLUMNA_SUBTITULOS = "Subtítulos"
private const val RENGLONES_ANTES = 5
private const val MAXIMO_RENGLONES = 8
private const val ANCHO_PANEL = 0.36f
private const val VIDEO_CHICO = 0.6f
private const val DURACION_PANEL = 260
private const val DURACION_BOTON = 180
private val HORA_PANEL = DateTimeFormatter.ofPattern("HH:mm")
private const val HORA = 3_600
private const val MINUTO = 60
private val CASTELLANO = Locale.forLanguageTag("es-AR")

// Codes of three letters that are used in files
private val CODIGOS = mapOf(
	"spa" to "es", "eng" to "en", "por" to "pt", "ita" to "it", "fre" to "fr", "fra" to "fr", "ger" to "de", "deu" to "de",
	"jpn" to "ja", "kor" to "ko", "chi" to "zh", "zho" to "zh", "rus" to "ru", "dut" to "nl", "nld" to "nl", "swe" to "sv",
	"nor" to "no", "dan" to "da", "fin" to "fi", "pol" to "pl", "tur" to "tr", "ara" to "ar", "heb" to "he", "hin" to "hi",
	"cze" to "cs", "ces" to "cs", "gre" to "el", "ell" to "el", "hun" to "hu", "rum" to "ro", "ron" to "ro", "ukr" to "uk",
)

fun nombreIdioma(idioma: String?) = idioma?.takeIf { it.isNotBlank() && it != "und" }
	?.let { Locale.forLanguageTag(CODIGOS[it] ?: it).getDisplayLanguage(CASTELLANO) }
	?.takeIf { it.isNotBlank() }
	?.replaceFirstChar { it.uppercase() }

fun nombreCanales(canales: Int?) = when (canales) {
	1 -> "mono"
	2 -> "estéreo"
	6 -> "5.1"
	8 -> "7.1"
	else -> null
}

fun tituloSincronizar(desfase: Long) =
	if (desfase == 0L) "Sincronizar" else String.format(CASTELLANO, "Sincronizar (%+.1f s)", desfase / 1_000f)

fun reloj(ms: Long): String {
	val segundos = ms / 1_000
	return if (segundos >= HORA) String.format(Locale.ROOT, "%d:%02d:%02d", segundos / HORA, segundos / MINUTO % MINUTO, segundos % MINUTO)
	else String.format(Locale.ROOT, "%d:%02d", segundos / MINUTO, segundos % MINUTO)
}

class Renglon(val texto: String, val marcado: Boolean = false, val accion: () -> Unit)
class Columna(val titulo: String, val renglones: List<Renglon>)

/**
 * Options at the right of the video, one section below the other. It is controlled with the keys that the player receives.
 */
class MenuReproductor(private val alCambiar: (abierto: Boolean) -> Unit = {}) {
	private sealed interface Linea {
		class Titulo(val texto: String) : Linea
		class Opcion(val columna: Int, val renglon: Renglon) : Linea
	}

	private var columnas by mutableStateOf<List<Columna>?>(null)

	// Sections where all the options are visible
	private var expandidas by mutableStateOf(emptySet<Int>())
	private var elegida by mutableIntStateOf(0)

	val abierto get() = columnas != null

	// Shown over the video
	private var pie by mutableStateOf<(@Composable () -> Unit)?>(null)

	private fun lineas(columnas: List<Columna>): List<Linea> = columnas.flatMapIndexed { indice, columna ->
		val todas = columna.renglones
		val visibles = if (indice in expandidas || todas.size <= MAXIMO_RENGLONES + 1) todas
		else todas.take(MAXIMO_RENGLONES) + Renglon("Mostrar más (${todas.size - MAXIMO_RENGLONES})") { expandidas = expandidas + indice }
		listOf(Linea.Titulo(columna.titulo)) + visibles.map { Linea.Opcion(indice, it) }
	}

	private fun opciones() = lineas(columnas.orEmpty()).filterIsInstance<Linea.Opcion>()

	private fun ir(columna: Int) {
		val todas = opciones()
		val propias = todas.withIndex().filter { it.value.columna == columna }
		elegida = (propias.firstOrNull { it.value.renglon.marcado } ?: propias.firstOrNull())?.index ?: 0
	}

	fun abrir(nuevas: List<Columna>, inicial: String? = null, pie: (@Composable () -> Unit)? = null) {
		if (nuevas.isEmpty()) return
		this.pie = pie
		// The current option is always visible
		expandidas = nuevas.withIndex().filter { (_, columna) -> columna.renglones.indexOfFirst { it.marcado } >= MAXIMO_RENGLONES }.map { it.index }.toSet()
		columnas = nuevas
		ir(nuevas.indexOfFirst { it.titulo == inicial }.coerceAtLeast(0))
		alCambiar(true)
	}

	/**
	 * Change the content and keep what was selected.
	 */
	fun actualizar(nuevas: List<Columna>) {
		if (!abierto || nuevas.isEmpty()) return
		columnas = nuevas
		elegida = elegida.coerceIn(0, opciones().lastIndex.coerceAtLeast(0))
	}

	fun cerrar() {
		if (!abierto) return
		columnas = null
		alCambiar(false)
	}

	fun aceptar() {
		opciones().getOrNull(elegida)?.renglon?.accion?.invoke()
	}

	/**
	 * Left and right go to the previous or the next section.
	 */
	fun costado(paso: Int) {
		val actual = opciones().getOrNull(elegida)?.columna ?: return
		val nueva = (actual + paso).coerceIn(0, columnas?.lastIndex ?: 0)
		if (nueva != actual) ir(nueva)
	}

	fun vertical(paso: Int) {
		elegida = (elegida + paso).coerceIn(0, opciones().lastIndex.coerceAtLeast(0))
	}

	@Composable
	fun Contenido() = Box(Modifier.fillMaxSize()) {
		// Keep the last content while it disappears
		var visible by remember { mutableStateOf(columnas.orEmpty()) }
		columnas?.let { visible = it }
		AnimatedVisibility(
			abierto,
			enter = slideInHorizontally(tween(DURACION_PANEL)) { it } + fadeIn(tween(DURACION_PANEL)),
			exit = slideOutHorizontally(tween(DURACION_PANEL)) { it } + fadeOut(tween(DURACION_PANEL)),
			modifier = Modifier.align(Alignment.CenterEnd),
		) { Panel(lineas(visible)) }

		// The options change after a choice, so the content is drawn again too
		if (abierto) pie?.let { contenido ->
			androidx.compose.runtime.key(columnas) {
				Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(1f - ANCHO_PANEL).padding(bottom = 34.dp), contentAlignment = Alignment.Center) { contenido() }
			}
		}
	}

	@Composable
	private fun Panel(lineas: List<Linea>) = Box(
		Modifier
			.fillMaxHeight()
			.fillMaxWidth(ANCHO_PANEL)
			.background(CasaColores.panel)
			.drawBehind { drawRect(CasaColores.borde, size = Size(2.dp.toPx(), size.height)) }
	) {
		val opciones = lineas.filterIsInstance<Linea.Opcion>()
		val enfocada = opciones.getOrNull(elegida)
		val lugar = lineas.indexOfFirst { it === enfocada }.coerceAtLeast(0)
		val primero = (lugar - RENGLONES_ANTES).coerceAtLeast(0)
		val listState = rememberLazyListState(primero)
		LaunchedEffect(primero) { listState.animateScrollToItem(primero) }
		LazyColumn(
			state = listState,
			contentPadding = PaddingValues(start = 26.dp, end = 26.dp, top = 30.dp, bottom = 60.dp),
			verticalArrangement = Arrangement.spacedBy(2.dp),
			userScrollEnabled = false,
		) {
			itemsIndexed(lineas) { numero, linea ->
				when (linea) {
					is Linea.Titulo -> Text(
						linea.texto,
						color = Color.White,
						fontSize = 19.sp,
						fontWeight = FontWeight.Bold,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
						modifier = Modifier.padding(start = 6.dp, top = if (numero == 0) 0.dp else 22.dp, bottom = 8.dp),
					)
					is Linea.Opcion -> Opcion(linea.renglon, numero == lugar)
				}
			}
		}
		Text(
			LocalTime.now().format(HORA_PANEL),
			color = Color.White,
			fontSize = 14.sp,
			fontWeight = FontWeight.Bold,
			modifier = Modifier
				.align(Alignment.BottomEnd)
				.padding(end = 26.dp, bottom = 22.dp),
		)
	}

	@Composable
	private fun Opcion(renglon: Renglon, elegido: Boolean) {
		val color = if (elegido) CasaColores.fondo else Color.White
		Row(
			modifier = Modifier
				.fillMaxWidth()
				.clip(CircleShape)
				.background(if (elegido) Color.White else Color.Transparent)
				.padding(horizontal = 18.dp, vertical = 8.dp),
			horizontalArrangement = Arrangement.spacedBy(12.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Box(Modifier.size(18.dp)) {
				if (renglon.marcado) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
			}
			Text(renglon.texto, color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

/**
 * Makes room for the menu at the right of the video.
 */
fun View.dejarLugarMenu(abierto: Boolean) {
	animate()
		.scaleX(if (abierto) VIDEO_CHICO else 1f)
		.scaleY(if (abierto) VIDEO_CHICO else 1f)
		.translationX(if (abierto) -width * ANCHO_PANEL / 2 else 0f)
		.setDuration(DURACION_PANEL.toLong())
		.start()
}

/**
 * A round button below the progress bar, drawn as focused when it is the selected one. Without the focus it can be only an icon.
 */
@Composable
fun BotonReproductor(texto: String, icono: Int?, elegido: Boolean, marcado: Boolean = false, soloIcono: Boolean = false) {
	val fondo by animateColorAsState(if (elegido) Color.White else Color.White.copy(alpha = 0.26f), tween(DURACION_BOTON))
	val color by animateColorAsState(if (elegido) CasaColores.fondo else Color.White, tween(DURACION_BOTON))
	val conTexto = elegido || !soloIcono
	Row(
		modifier = Modifier
			.height(36.dp)
			.clip(CircleShape)
			.background(fondo)
			.animateContentSize(tween(DURACION_BOTON))
			.padding(horizontal = if (conTexto) 16.dp else 9.dp),
		horizontalArrangement = Arrangement.spacedBy(9.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		val dibujo = if (marcado) R.drawable.ic_check else icono
		if (dibujo != null) Icon(painterResource(dibujo), contentDescription = texto, tint = color, modifier = Modifier.size(18.dp))
		if (conTexto) Text(texto, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
	}
}
