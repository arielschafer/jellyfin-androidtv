package org.jellyfin.androidtv.casa

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject

private const val REFRESCO_DESCARGAS = 5_000L

// The download programs need some time before they report a change
private const val ESPERA_CAMBIO = 90_000L
private const val ESPERA_CONFIRMAR = 5_000L
private const val ESPERA_BIBLIOTECA = 15 * 60_000L
private const val CASI_COMPLETA = 0.9f
private const val FALLAS_AVISO = 3
private const val MAX_EPISODIOS = 7

private const val GB = 1_073_741_824.0
private const val MB = 1_048_576.0

private fun tamano(bytes: Double) = if (bytes >= GB) String.format(Locale.forLanguageTag("es-AR"), "%.1f GB", bytes / GB) else "${(bytes / MB).toInt()} MB"

private fun Bajada.texto(detenida: Boolean): String {
	val porcentaje = "${(progreso * 100).toInt()}%"
	val hecho = if (total > 0) "${tamano(total - falta)} de ${tamano(total)}" else null
	val tiempo = minutos?.let {
		when {
			it >= 60 * 24 -> "más de ${it / (60 * 24)} días restantes".replace("1 días", "1 día")
			it >= 60 -> "${it / 60} h ${it % 60} min restantes"
			it > 1 -> "$it min restantes"
			else -> "menos de 1 min restante"
		}
	}
	if (fallida) return "No se pudo importar  ·  El archivo no es válido"
	if (terminada) return "Descarga completa · Importando…"
	return when {
		detenida -> listOfNotNull("En pausa", porcentaje, hecho)
		estado == "queued" || estado == "delay" -> listOfNotNull("En cola", porcentaje, hecho)
		aviso != null || estado == "warning" -> listOfNotNull("Sin actividad", porcentaje, hecho)
		else -> listOfNotNull(porcentaje, hecho, tiempo)
	}.joinToString("  ·  ")
}

@Composable
fun DescargandoPantalla() {
	val casa = koinInject<CasaApi>()
	val catalogo = koinInject<Catalogo>()
	val navigation = koinInject<NavigationRepository>()
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	val primero = remember { FocusRequester() }

	var lista by remember { mutableStateOf<List<Bajada>?>(null) }
	var error by remember { mutableStateOf<String?>(null) }
	// What was changed here, until the server knows about it
	var cambios by remember { mutableStateOf(emptyMap<String, Pair<Boolean, Long>>()) }
	var eliminadas by remember { mutableStateOf(emptySet<String>()) }
	var ocupada by remember { mutableStateOf<String?>(null) }
	var fallas by remember { mutableStateOf(0) }
	var recientes by remember { mutableStateOf(emptyList<BaseItemDto>()) }
	// Complete downloads that are not in the library yet
	var agregando by remember { mutableStateOf(emptyMap<String, Pair<Bajada, Long>>()) }
	val playback = koinInject<PlaybackHelper>()

	suspend fun pedir(paso: String, bajada: Bajada?): JsonObject {
		val respuesta = casa.script("cine_descargas", buildJsonObject {
			put("paso", paso)
			if (bajada != null) {
				put("origen", bajada.origen)
				put("hash", bajada.hash)
			}
		}, timeout = if (bajada == null) 25_000 else 60_000)
		if (!respuesta.booleano("ok")) throw CasaException(respuesta.texto("mensaje") ?: "No se pudo completar la operación")
		return respuesta
	}

	LaunchedEffect(Unit) {
		while (true) {
			intentar { recientes = catalogo.recienDescargados() }
			intentar { bajadas(pedir("lista", null)).conCapitulos() }
				.onSuccess { nuevas ->
					error = null
					fallas = 0
					val ahora = System.currentTimeMillis()
					val terminaron = lista.orEmpty().filter { vieja ->
						vieja.hash !in eliminadas && nuevas.none { it.hash == vieja.hash } && (vieja.terminada || vieja.progreso >= CASI_COMPLETA)
					}
					agregando = (agregando + terminaron.associate { it.hash to (it to ahora) }).filter { (hash, dato) ->
						nuevas.none { it.hash == hash } && ahora - dato.second < ESPERA_BIBLIOTECA && recientes.none { dato.first.es(it, catalogo) }
					}
					lista = nuevas
					cambios = cambios.filter { (hash, cambio) ->
						val real = nuevas.firstOrNull { it.hash == hash }?.let { it.estado == "paused" }
						real != null && real != cambio.first && System.currentTimeMillis() - cambio.second < ESPERA_CAMBIO
					}
				}
				.onFailure {
					fallas++
					if (lista == null) error = it.mensajeCasa()
				}
			delay(REFRESCO_DESCARGAS)
		}
	}

	fun ejecutar(paso: String, bajada: Bajada) {
		if (ocupada != null) return
		ocupada = bajada.hash
		scope.launch {
			intentar { pedir(paso, bajada) }
				.onSuccess {
					if (paso == "eliminar") {
						eliminadas = eliminadas + bajada.hash
						catalogo.vencerMiCine()
						Toast.makeText(context, "${bajada.nombre}: descarga eliminada", Toast.LENGTH_LONG).show()
					} else if (paso == "otra") {
						eliminadas = eliminadas + bajada.hash
						Toast.makeText(context, "${bajada.nombre}: buscando otra versión", Toast.LENGTH_LONG).show()
					} else {
						cambios = cambios + (bajada.hash to ((paso == "detener") to System.currentTimeMillis()))
					}
				}
				.onFailure { Toast.makeText(context, it.mensajeCasa(), Toast.LENGTH_LONG).show() }
			ocupada = null
		}
	}

	val visibles = lista?.filter { it.hash !in eliminadas }
	// Wait for the downloads, otherwise they are added above of what is visible
	val hayLista = !visibles.isNullOrEmpty() || recientes.isNotEmpty() && (visibles != null || error != null)
	LaunchedEffect(hayLista, eliminadas) {
		if (hayLista) repeat(5) {
			delay(60)
			if (runCatching { primero.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
		}
	}

	val menuRequester = remember { FocusRequester() }
	Box(
		Modifier
			.fillMaxSize()
			.background(CasaColores.fondo)
			.mantenerArriba { runCatching { menuRequester.requestFocus() } }
	) {
		if (hayLista) LazyColumn(
			contentPadding = PaddingValues(start = MARGEN, end = MARGEN, top = 8.dp, bottom = 40.dp),
			verticalArrangement = Arrangement.spacedBy(12.dp),
			modifier = Modifier
				.fillMaxSize()
				.padding(top = 76.dp)
				.focusGroup(),
		) {
			if (fallas >= FALLAS_AVISO) item(key = "aviso") {
				Text("Sin conexión con el servidor. Reintentando…", color = CasaColores.amarillo, fontSize = 14.sp)
			}
			items(visibles.orEmpty(), key = { it.hash }) { bajada ->
				val detenida = cambios[bajada.hash]?.first ?: (bajada.estado == "paused")
				FilaBajada(
					bajada = bajada,
					detenida = detenida,
					ocupada = ocupada == bajada.hash,
					requester = primero.takeIf { bajada.hash == visibles?.firstOrNull()?.hash },
					onVer = {
						fun ver(cual: Bajada) = cual.vivo?.let { navigation.navigate(Destinations.vivo(it.url, cual.nombre, cual.detalle, cual.origen)) }
						if (bajada.capitulos.isEmpty()) ver(bajada)
						else mostrarMenuTitulo(context, "Episodios disponibles", bajada.capitulos.filter { it.sePuedeVer }.take(MAX_EPISODIOS).map { capitulo ->
							"Episodio ${capitulo.episodio}" to { ver(capitulo) }
						})
					},
					onCambiar = { ejecutar(if (detenida) "seguir" else "detener", bajada) },
					onEliminar = { ejecutar("eliminar", bajada) },
					onOtra = { ejecutar("otra", bajada) },
				)
			}
			items(agregando.values.map { it.first }, key = { "agregando-${it.hash}" }) { bajada ->
				FilaVideo(bajada.afiche, bajada.nombre, "${bajada.detalle}  ·  Agregando a la biblioteca…")
			}
			if (recientes.isNotEmpty()) {
				item(key = "recientes") {
					Text("Descargados recientemente", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
				}
				items(recientes, key = { it.id.toString() }) { item ->
					val titulo = remember(item) { catalogo.deJellyfin(item) }
					FilaVideo(
						afiche = titulo.afiche,
						nombre = titulo.nombre,
						detalle = if (item.type == BaseItemKind.EPISODE) titulo.sobrelinea.orEmpty() else "Película",
						requester = primero.takeIf { visibles.isNullOrEmpty() && item.id == recientes.first().id },
						onReproducir = { playback.retrieveAndPlay(item.id, false, context) },
					)
				}
			}
		} else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
			if (visibles == null && error == null) CircularProgressIndicator(Modifier.size(36.dp), color = CasaColores.violeta)
			else Text(error ?: "No hay descargas activas", color = CasaColores.textoSuave, fontSize = 17.sp)
		}

		CineMenu(Seccion.DESCARGANDO, focusRequester = menuRequester)
	}
}

private val Bajada.sePuedeVer get() = vivo != null && espera?.let { it <= ESPERA_CORTA } == true

/**
 * True when [item] is the result of this download.
 */
private fun Bajada.es(item: BaseItemDto, catalogo: Catalogo): Boolean {
	if (item.type == BaseItemKind.MOVIE) return temporada == null && item.providerIds?.get("Tmdb")?.toIntOrNull() == tmdb
	val mismaSerie = item.seriesName.equals(nombre, ignoreCase = true) || tmdb != null && catalogo.serieTmdb(item.seriesId) == tmdb
	return mismaSerie && item.parentIndexNumber == temporada && (episodio == null || item.indexNumber == episodio)
}

/**
 * A video that is complete, it can be played when it is in the library.
 */
@Composable
private fun FilaVideo(afiche: String?, nombre: String, detalle: String, requester: FocusRequester? = null, onReproducir: (() -> Unit)? = null) {
	var conFoco by remember { mutableStateOf(false) }
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.onFocusChanged { conFoco = it.hasFocus }
			.clip(RoundedCornerShape(10.dp))
			.background(if (conFoco) CasaColores.control else CasaColores.panel)
			.padding(12.dp),
		horizontalArrangement = Arrangement.spacedBy(16.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		AsyncImage(
			model = rememberImagen(afiche, 44.dp, 66.dp),
			contentDescription = null,
			contentScale = ContentScale.Crop,
			modifier = Modifier
				.size(44.dp, 66.dp)
				.clip(RoundedCornerShape(6.dp))
				.background(CasaColores.boton),
		)
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
			Text(nombre, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Text(detalle, color = CasaColores.textoSuave, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
		if (onReproducir != null) CasaBoton(
			texto = "Reproducir",
			icono = R.drawable.ic_play,
			onClick = onReproducir,
			modifier = Modifier
				.width(150.dp)
				.then(if (requester != null) Modifier.focusRequester(requester) else Modifier),
		)
	}
}

@Composable
private fun FilaBajada(
	bajada: Bajada,
	detenida: Boolean,
	ocupada: Boolean,
	requester: FocusRequester?,
	onVer: () -> Unit,
	onCambiar: () -> Unit,
	onEliminar: () -> Unit,
	onOtra: () -> Unit,
) {
	var conFoco by remember { mutableStateOf(false) }
	var confirmar by remember { mutableStateOf(false) }
	val espera = (if (bajada.capitulos.isEmpty()) bajada.espera else bajada.capitulos.mapNotNull { it.espera }.minOrNull()).takeIf { !detenida }
	// Keep the button once it is shown, the speed changes all the time
	var seVe by remember { mutableStateOf(false) }
	LaunchedEffect(espera, detenida, bajada) {
		if (espera != null && espera <= ESPERA_CORTA) seVe = true
		if (detenida || bajada.vivo == null && bajada.capitulos.isEmpty()) seVe = false
	}
	LaunchedEffect(confirmar) {
		if (confirmar) {
			delay(ESPERA_CONFIRMAR)
			confirmar = false
		}
	}

	Row(
		modifier = Modifier
			.fillMaxWidth()
			.onFocusChanged { conFoco = it.hasFocus }
			.clip(RoundedCornerShape(10.dp))
			.background(if (conFoco) CasaColores.control else CasaColores.panel)
			.padding(12.dp),
		horizontalArrangement = Arrangement.spacedBy(16.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		AsyncImage(
			model = rememberImagen(bajada.afiche, 60.dp, 90.dp),
			contentDescription = null,
			contentScale = ContentScale.Crop,
			modifier = Modifier
				.size(60.dp, 90.dp)
				.clip(RoundedCornerShape(6.dp))
				.background(CasaColores.boton),
		)
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
			Text(bajada.nombre, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Text(bajada.detalle, color = CasaColores.textoSuave, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Box(
				Modifier
					.fillMaxWidth()
					.height(5.dp)
					.clip(CircleShape)
					.background(CasaColores.pista)
			) {
				Box(
					Modifier
						.fillMaxWidth(if (bajada.terminada) 1f else bajada.progreso)
						.height(5.dp)
						.background(if (detenida) CasaColores.textoSuave else CasaColores.amarillo)
				)
			}
			val aviso = espera?.takeIf { !seVe && it > ESPERA_CORTA && it < ESPERA_MAXIMA }?.let { "  ·  disponible para reproducir en ${(it / 60).toInt() + 1} min" }.orEmpty()
			Text(bajada.texto(detenida) + aviso, color = CasaColores.textoSuave, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
		if (seVe) CasaBoton(texto = "Ver ahora", icono = R.drawable.ic_tv_play, onClick = onVer, modifier = Modifier.width(140.dp))
		CasaBoton(
			texto = if (bajada.fallida) "Buscar otra" else if (detenida) "Reanudar" else "Pausar",
			icono = if (bajada.fallida) R.drawable.ic_search else if (detenida) R.drawable.ic_play else R.drawable.ic_pause,
			onClick = { if (!ocupada) if (bajada.fallida) onOtra() else if (!bajada.terminada) onCambiar() },
			modifier = Modifier
				.width(if (bajada.fallida) 150.dp else 130.dp)
				.then(if (requester != null) Modifier.focusRequester(requester) else Modifier),
		)
		CasaBoton(
			texto = if (confirmar) "Confirmar" else "Eliminar",
			icono = R.drawable.ic_trash,
			onClick = {
				if (ocupada) return@CasaBoton
				if (confirmar) onEliminar()
				confirmar = !confirmar
			},
			modifier = Modifier.width(140.dp),
		)
	}
}
