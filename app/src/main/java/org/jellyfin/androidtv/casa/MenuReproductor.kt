package org.jellyfin.androidtv.casa

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import java.util.Locale

const val COLUMNA_AUDIO = "Audio"
const val COLUMNA_SUBTITULOS = "Subtítulos"
private const val RENGLONES_ANTES = 4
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
 * Options in columns on top of the video. It is controlled with the keys that the player receives.
 */
class MenuReproductor {
	private var columnas by mutableStateOf<List<Columna>?>(null)
	private var columna by mutableIntStateOf(0)
	private var filas by mutableStateOf(emptyList<Int>())

	val abierto get() = columnas != null

	// Shown below the columns
	private var pie by mutableStateOf<(@Composable () -> Unit)?>(null)

	fun abrir(nuevas: List<Columna>, inicial: String? = null, pie: (@Composable () -> Unit)? = null) {
		if (nuevas.isEmpty()) return
		this.pie = pie
		filas = nuevas.map { columna -> columna.renglones.indexOfFirst { it.marcado }.coerceAtLeast(0) }
		columna = nuevas.indexOfFirst { it.titulo == inicial }.coerceAtLeast(0)
		columnas = nuevas
	}

	/**
	 * Change the content and keep what was selected.
	 */
	fun actualizar(nuevas: List<Columna>) {
		if (!abierto || nuevas.isEmpty()) return
		filas = nuevas.mapIndexed { indice, columna -> (filas.getOrNull(indice) ?: 0).coerceIn(0, columna.renglones.lastIndex.coerceAtLeast(0)) }
		columna = columna.coerceAtMost(nuevas.lastIndex)
		columnas = nuevas
	}

	fun cerrar() {
		columnas = null
	}

	fun aceptar() {
		columnas?.getOrNull(columna)?.renglones?.getOrNull(filas.getOrElse(columna) { 0 })?.accion?.invoke()
	}

	fun costado(paso: Int) {
		columna = (columna + paso).coerceIn(0, columnas?.lastIndex ?: 0)
	}

	fun vertical(paso: Int) {
		val actuales = columnas ?: return
		filas = filas.mapIndexed { indice, fila ->
			if (indice == columna) (fila + paso).coerceIn(0, actuales[indice].renglones.lastIndex.coerceAtLeast(0)) else fila
		}
	}

	@Composable
	fun Contenido() = AnimatedVisibility(abierto, enter = fadeIn(), exit = fadeOut()) {
		// Keep the last content while it disappears
		var visible by remember { mutableStateOf(columnas.orEmpty()) }
		columnas?.let { visible = it }
		Box(Modifier.fillMaxSize()) {
		Row(
			modifier = Modifier
				.fillMaxSize()
				.background(Color.Black.copy(alpha = 0.82f))
				.padding(start = 90.dp, end = 60.dp, top = 56.dp, bottom = 30.dp),
			horizontalArrangement = Arrangement.spacedBy(36.dp),
		) {
			visible.forEachIndexed { indice, actual ->
				Column(Modifier.weight(if (actual.titulo == COLUMNA_SUBTITULOS) 1.3f else 1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
					Text(
						actual.titulo,
						color = if (indice == columna) Color.White else CasaColores.textoSuave,
						fontSize = 22.sp,
						fontWeight = FontWeight.Bold,
						maxLines = 1,
						modifier = Modifier.padding(start = 40.dp),
					)
					Renglones(actual.renglones, filas.getOrElse(indice) { 0 }, indice == columna)
				}
			}
		}
		// The columns change after a choice, so the content is drawn again too
		pie?.let { contenido -> androidx.compose.runtime.key(columnas) { Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp)) { contenido() } } }
		}
	}

	@Composable
	private fun Renglones(renglones: List<Renglon>, fila: Int, activa: Boolean) {
		val primero = (fila - RENGLONES_ANTES).coerceAtLeast(0)
		val listState = rememberLazyListState(primero)
		LaunchedEffect(primero) { listState.animateScrollToItem(primero) }
		LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 60.dp)) {
			itemsIndexed(renglones) { numero, renglon ->
				val elegido = activa && numero == fila
				val color = when {
					elegido -> CasaColores.fondo
					renglon.marcado -> Color.White
					else -> CasaColores.textoSuave
				}
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.clip(RoundedCornerShape(8.dp))
						.background(if (elegido) Color.White else Color.Transparent)
						.padding(horizontal = 12.dp, vertical = 9.dp),
					horizontalArrangement = Arrangement.spacedBy(10.dp),
					verticalAlignment = Alignment.CenterVertically,
				) {
					Box(Modifier.size(18.dp)) {
						if (renglon.marcado) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
					}
					Text(
						renglon.texto,
						color = color,
						fontSize = 17.sp,
						fontWeight = if (renglon.marcado) FontWeight.Bold else FontWeight.Normal,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
					)
				}
			}
		}
	}
}

/**
 * A button below the progress bar, drawn as focused when it is the selected one.
 */
@Composable
fun BotonReproductor(texto: String, icono: Int, elegido: Boolean) {
	val color = if (elegido) CasaColores.fondo else Color.White
	Row(
		modifier = Modifier
			.clip(CircleShape)
			.background(if (elegido) Color.White else Color.Transparent)
			.padding(horizontal = 14.dp, vertical = 8.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Icon(painterResource(icono), contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
		Text(texto, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
	}
}
