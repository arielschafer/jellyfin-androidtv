package org.jellyfin.androidtv.casa

import android.content.Context
import android.view.Gravity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.reiniciarConSubtitulo
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemRefreshApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.MetadataRefreshMode
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

private const val POLL = 3_000L
private const val BAZARR_TIMEOUT = 150_000L
private const val JELLYFIN_TIMEOUT = 100_000L
private val IDIOMAS = listOf("ea", "es")

private data class ArchivoSubtitulo(val idioma: String, val path: String, val peso: Int) {
	val nombre get() = path.substringAfterLast('/')
}

/**
 * Searches subtitles using Bazarr (through Home Assistant) and waits until Jellyfin knows about them.
 */
private class BuscadorSubtitulos(
	private val casa: CasaApi,
	private val controller: PlaybackController,
) : KoinComponent {
	private val api by inject<ApiClient>()

	private suspend fun datosVideo(item: BaseItemDto): Map<String, JsonPrimitive> {
		val episodio = item.type == BaseItemKind.EPISODE
		val principal = when {
			episodio -> withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = requireNotNull(item.seriesId)).content }
			item.providerIds == null -> withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = item.id).content }
			else -> item
		}
		return buildMap {
			put("tipo", JsonPrimitive(if (episodio) "episode" else "movie"))
			principal.providerIds?.get("Tvdb")?.let { put("tvdb", JsonPrimitive(it)) }
			principal.providerIds?.get("Imdb")?.let { put("imdb", JsonPrimitive(it)) }
			principal.name?.let { put("titulo", JsonPrimitive(it)) }
			if (episodio) {
				put("temporada", JsonPrimitive(item.parentIndexNumber ?: 0))
				put("episodio", JsonPrimitive(item.indexNumber ?: 0))
			}
		}
	}

	private suspend fun llamar(video: Map<String, JsonPrimitive>, paso: String, idioma: String? = null): JsonObject {
		val respuesta = casa.script(
			"cine_subtitulo",
			JsonObject(video + ("paso" to JsonPrimitive(paso)) + (idioma?.let { mapOf("idioma" to JsonPrimitive(it)) }.orEmpty())),
			timeout = 120_000,
		)
		if (!respuesta.booleano("ok")) throw CasaException(respuesta.texto("mensaje") ?: "Bazarr no pudo hacerlo")
		return respuesta
	}

	private fun JsonObject.archivos() = lista("subs").map {
		ArchivoSubtitulo(it.texto("idioma").orEmpty(), it.texto("path").orEmpty(), it.numero("peso") ?: 0)
	}.toSet()

	private suspend fun esperar(video: Map<String, JsonPrimitive>): Set<ArchivoSubtitulo> {
		val limite = System.currentTimeMillis() + BAZARR_TIMEOUT
		var estado: JsonObject
		do {
			delay(POLL)
			estado = llamar(video, "estado")
		} while (estado.booleano("trabajando") && System.currentTimeMillis() < limite)
		return estado.archivos()
	}

	private suspend fun subtitulosJellyfin(item: BaseItemDto): List<MediaStream> = withContext(Dispatchers.IO) {
		api.userLibraryApi.getItem(itemId = item.id).content
	}.mediaSources.orEmpty()
		.firstOrNull { it.id == controller.currentMediaSource?.id }
		?.mediaStreams.orEmpty()
		.filter { it.type == MediaStreamType.SUBTITLE && it.isExternal }

	private suspend fun usar(item: BaseItemDto, archivo: ArchivoSubtitulo, avisar: (String) -> Unit) {
		fun List<MediaStream>.buscar() = firstOrNull { it.path?.replace('\\', '/')?.substringAfterLast('/') == archivo.nombre }

		var stream = subtitulosJellyfin(item).buscar()
		if (stream == null) {
			avisar("Agregándolo a Jellyfin…")
			// Only allowed for some users, otherwise the server will find the new file by itself
			intentar {
				withContext(Dispatchers.IO) {
					api.itemRefreshApi.refreshItem(
						itemId = item.id,
						metadataRefreshMode = MetadataRefreshMode.DEFAULT,
						imageRefreshMode = MetadataRefreshMode.NONE,
					)
				}
			}
			val limite = System.currentTimeMillis() + JELLYFIN_TIMEOUT
			while (stream == null && System.currentTimeMillis() < limite) {
				delay(POLL)
				stream = subtitulosJellyfin(item).buscar()
			}
		}
		if (stream == null) throw CasaException("El subtítulo se descargó, pero Jellyfin todavía no lo ve. Va a aparecer en unos minutos")
		if (controller.currentlyPlayingItem?.id == item.id) controller.reiniciarConSubtitulo(stream)
	}

	suspend fun buscar(avisar: (String) -> Unit): String {
		val item = controller.currentlyPlayingItem ?: throw CasaException("No hay un video en reproducción")
		avisar("Buscando el mejor subtítulo…")
		val video = datosVideo(item)
		val antes = llamar(video, "estado").archivos()

		var nuevo: ArchivoSubtitulo? = null
		for (idioma in IDIOMAS) {
			llamar(video, "buscar", idioma)
			nuevo = (esperar(video) - antes).firstOrNull()
			if (nuevo != null) break
		}
		if (nuevo == null) throw CasaException(
			if (antes.isEmpty()) "No hay subtítulos en español para este video"
			else "No hay uno mejor que el que ya está. Se puede sincronizar"
		)

		avisar("Sincronizando con el audio…")
		val sincronizado = sincronizarArchivo(video, nuevo)
		usar(item, nuevo, avisar)
		return if (sincronizado) "Subtítulo agregado y sincronizado" else "Subtítulo agregado"
	}

	private suspend fun sincronizarArchivo(video: Map<String, JsonPrimitive>, archivo: ArchivoSubtitulo) = intentar {
		llamar(video, "sincronizar", archivo.idioma)
		esperar(video)
	}.isSuccess

	suspend fun sincronizar(avisar: (String) -> Unit): String {
		val item = controller.currentlyPlayingItem ?: throw CasaException("No hay un video en reproducción")
		avisar("Sincronizando con el audio…")
		val video = datosVideo(item)
		val archivos = llamar(video, "estado").archivos()
		val actual = controller.currentMediaSource?.mediaStreams
			?.firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == controller.subtitleStreamIndex }
			?.path?.replace('\\', '/')?.substringAfterLast('/')
		val archivo = archivos.firstOrNull { it.nombre == actual }
			?: IDIOMAS.firstNotNullOfOrNull { idioma -> archivos.firstOrNull { it.idioma == idioma } }
			?: archivos.firstOrNull()
			?: throw CasaException("No hay un subtítulo descargado para sincronizar")
		if (!sincronizarArchivo(video, archivo)) throw CasaException("No se pudo sincronizar")
		usar(item, archivo, avisar)
		return "Subtítulo sincronizado"
	}
}

fun mostrarSubtitulos(context: Context, casa: CasaApi, controller: PlaybackController) = dialogoCasa(
	context = context,
	gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL,
) { cerrar -> SubtitulosContenido(remember { BuscadorSubtitulos(casa, controller) }, cerrar) }.apply { show() }

@Composable
private fun SubtitulosContenido(buscador: BuscadorSubtitulos, cerrar: () -> Unit) {
	val scope = rememberCoroutineScope()
	val focusRequester = remember { FocusRequester() }
	var trabajando by remember { mutableStateOf(false) }
	var mensaje by remember { mutableStateOf("El video sigue mientras tanto. Puede tardar un par de minutos.") }

	LaunchedEffect(trabajando) { if (!trabajando) runCatching { focusRequester.requestFocus() } }

	fun trabajo(block: suspend ((String) -> Unit) -> String) {
		if (trabajando) return
		trabajando = true
		scope.launch {
			mensaje = intentar { block { mensaje = it } }.fold({ it }, { it.mensajeCasa() })
			trabajando = false
		}
	}

	Column(
		modifier = Modifier
			.padding(top = 24.dp)
			.width(520.dp)
			.background(CasaColores.panel, RoundedCornerShape(18.dp))
			.padding(horizontal = 22.dp, vertical = 18.dp),
		verticalArrangement = Arrangement.spacedBy(12.dp),
	) {
		Text("Buscar subtítulo", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
		Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
			if (trabajando) CircularProgressIndicator(Modifier.size(18.dp))
			Text(mensaje, color = CasaColores.textoSuave, fontSize = 14.sp)
		}
		if (!trabajando) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			CasaBoton("Buscar en español", { trabajo(buscador::buscar) }, Modifier.focusRequester(focusRequester))
			CasaBoton("Sincronizar el actual", { trabajo(buscador::sincronizar) })
			CasaBoton("Cerrar", cerrar)
		}
	}
}
