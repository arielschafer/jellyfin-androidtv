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
import org.koin.compose.koinInject
import java.util.Locale

private const val REFRESCO_DESCARGAS = 5_000L

// The download programs need some time before they report a change
private const val ESPERA_CAMBIO = 90_000L
private const val ESPERA_CONFIRMAR = 5_000L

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
			else -> "falta 1 min"
		}
	}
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

	suspend fun pedir(paso: String, bajada: Bajada?): JsonObject {
		val respuesta = casa.script("cine_descargas", buildJsonObject {
			put("paso", paso)
			if (bajada != null) {
				put("origen", bajada.origen)
				put("hash", bajada.hash)
			}
		}, timeout = 60_000)
		if (!respuesta.booleano("ok")) throw CasaException(respuesta.texto("mensaje") ?: "No se pudo completar la operación")
		return respuesta
	}

	LaunchedEffect(Unit) {
		while (true) {
			intentar { bajadas(pedir("lista", null)) }
				.onSuccess { nuevas ->
					error = null
					lista = nuevas
					cambios = cambios.filter { (hash, cambio) ->
						val real = nuevas.firstOrNull { it.hash == hash }?.let { it.estado == "paused" }
						real != null && real != cambio.first && System.currentTimeMillis() - cambio.second < ESPERA_CAMBIO
					}
				}
				.onFailure { if (lista == null) error = it.mensajeCasa() }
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
					} else {
						cambios = cambios + (bajada.hash to ((paso == "detener") to System.currentTimeMillis()))
					}
				}
				.onFailure { Toast.makeText(context, it.mensajeCasa(), Toast.LENGTH_LONG).show() }
			ocupada = null
		}
	}

	val visibles = lista?.filter { it.hash !in eliminadas }
	val hayLista = !visibles.isNullOrEmpty()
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
		if (visibles != null && hayLista) LazyColumn(
			contentPadding = PaddingValues(start = MARGEN, end = MARGEN, top = 8.dp, bottom = 40.dp),
			verticalArrangement = Arrangement.spacedBy(12.dp),
			modifier = Modifier
				.fillMaxSize()
				.padding(top = 76.dp)
				.focusGroup(),
		) {
			items(visibles, key = { it.hash }) { bajada ->
				val detenida = cambios[bajada.hash]?.first ?: (bajada.estado == "paused")
				FilaBajada(
					bajada = bajada,
					detenida = detenida,
					ocupada = ocupada == bajada.hash,
					requester = primero.takeIf { bajada.hash == visibles.first().hash },
					onVer = { bajada.vivo?.let { navigation.navigate(Destinations.vivo(it.url, bajada.nombre, bajada.detalle, bajada.origen)) } },
					onCambiar = { ejecutar(if (detenida) "seguir" else "detener", bajada) },
					onEliminar = { ejecutar("eliminar", bajada) },
				)
			}
		} else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
			if (visibles == null && error == null) CircularProgressIndicator(Modifier.size(36.dp), color = CasaColores.violeta)
			else Text(error ?: "No hay descargas activas", color = CasaColores.textoSuave, fontSize = 17.sp)
		}

		CineMenu(Seccion.DESCARGANDO, focusRequester = menuRequester)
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
) {
	var conFoco by remember { mutableStateOf(false) }
	var confirmar by remember { mutableStateOf(false) }
	val espera = bajada.espera.takeIf { !detenida }
	// Keep the button once it is shown, the speed changes all the time
	var seVe by remember { mutableStateOf(false) }
	LaunchedEffect(espera, detenida) {
		if (espera != null && espera <= ESPERA_CORTA) seVe = true
		if (detenida || bajada.vivo == null) seVe = false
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
			texto = if (detenida) "Reanudar" else "Pausar",
			icono = if (detenida) R.drawable.ic_play else R.drawable.ic_pause,
			onClick = { if (!ocupada && !bajada.terminada) onCambiar() },
			modifier = Modifier
				.width(130.dp)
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
