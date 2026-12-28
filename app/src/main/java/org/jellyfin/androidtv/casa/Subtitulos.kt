package org.jellyfin.androidtv.casa

import android.content.Context
import android.view.Gravity
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.reiniciarConSubtitulo
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemRefreshApi
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.MetadataRefreshMode
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import java.net.URL
import java.util.UUID

private const val POLL = 3_000L
private const val BAZARR_TIMEOUT = 300_000L
private const val JELLYFIN_TIMEOUT = 100_000L
private const val BUSQUEDA_TIMEOUT = 100_000L
private const val MAX_VERSIONES = 4
private const val LISTO = "Subtítulos en español activados"
// Not everything that is opened is going to be watched
private const val ESPERA_AUTOMATICA = 15_000L
private const val REFERENCIA_TIMEOUT = 90_000
// Bazarr reads the whole file to listen to its audio
private const val MAXIMO_AUDIO = 12_000_000_000L
private val IDIOMAS = listOf("ea", "es")
private val IDIOMAS_TRADUCIBLES = mapOf("en" to "inglés", "fr" to "francés", "pt" to "portugués", "it" to "italiano")

// The versions that were already used for each video, to continue with the next one
private val probadas = mutableMapOf<UUID, Int>()

internal data class ArchivoSubtitulo(val idioma: String, val path: String, val peso: Int) {
	val nombre get() = path.substringAfterLast('/')
}

/**
 * The video that needs subtitles, it doesn't matter which player is used.
 */
internal interface VideoConSubtitulos {
	val item: BaseItemDto?
	val fuente: MediaSourceInfo?
	val subtitulo: Int
	fun usar(stream: MediaStream)
}

private class VideoDelControlador(private val controller: PlaybackController) : VideoConSubtitulos {
	override val item get() = controller.currentlyPlayingItem
	override val fuente get() = controller.currentMediaSource
	override val subtitulo get() = controller.subtitleStreamIndex
	override fun usar(stream: MediaStream) = controller.reiniciarConSubtitulo(stream)
}

/**
 * Searches subtitles using Bazarr (through Home Assistant) and waits until Jellyfin knows about them.
 */
internal class BuscadorSubtitulos(
	private val context: Context,
	private val casa: CasaApi,
	private val controller: VideoConSubtitulos,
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
				val numeros = numerosDelArchivo(api, item)
				put("temporada", JsonPrimitive(numeros?.first ?: 0))
				put("episodio", JsonPrimitive(numeros?.second ?: 0))
			}
		}
	}

	private suspend fun llamar(video: Map<String, JsonPrimitive>, paso: String, idioma: String? = null, texto: String? = null): JsonObject {
		val respuesta = casa.script(
			"cine_subtitulo",
			JsonObject(video + ("paso" to JsonPrimitive(paso)) + (idioma?.let { mapOf("idioma" to JsonPrimitive(it)) }.orEmpty()) + (texto?.let { mapOf("texto" to JsonPrimitive(it)) }.orEmpty())),
			timeout = 250_000,
		)
		if (!respuesta.booleano("ok")) throw CasaException(respuesta.texto("mensaje") ?: "No se pudo completar la operación")
		return respuesta
	}

	private fun JsonObject.archivos() = lista("subs").map {
		ArchivoSubtitulo(it.texto("idioma").orEmpty(), it.texto("path").orEmpty(), it.numero("peso") ?: 0)
	}.toSet()

	private suspend fun esperar(video: Map<String, JsonPrimitive>): Set<ArchivoSubtitulo> {
		val limite = System.currentTimeMillis() + BAZARR_TIMEOUT
		var estado: Result<JsonObject>
		do {
			delay(POLL)
			// Bazarr doesn't answer for a while when it is busy with the audio of a video
			estado = intentar { llamar(video, "estado") }
		} while ((estado.isFailure || estado.getOrThrow().booleano("trabajando")) && System.currentTimeMillis() < limite)
		return estado.getOrThrow().archivos()
	}

	private suspend fun subtitulosJellyfin(item: BaseItemDto): List<MediaStream> = withContext(Dispatchers.IO) {
		api.userLibraryApi.getItem(itemId = item.id).content
	}.mediaSources.orEmpty()
		.firstOrNull { it.id == controller.fuente?.id }
		?.mediaStreams.orEmpty()
		.filter { it.type == MediaStreamType.SUBTITLE && it.isExternal }

	private suspend fun usar(item: BaseItemDto, archivo: ArchivoSubtitulo, avisar: (String) -> Unit) {
		fun List<MediaStream>.buscar() = firstOrNull { it.path?.replace('\\', '/')?.substringAfterLast('/') == archivo.nombre }

		var stream = subtitulosJellyfin(item).buscar()
		if (stream == null) {
			avisar("Agregando los subtítulos…")
			actualizarJellyfin(item)
			val limite = System.currentTimeMillis() + JELLYFIN_TIMEOUT
			while (stream == null && System.currentTimeMillis() < limite) {
				delay(POLL)
				stream = subtitulosJellyfin(item).buscar()
			}
		}
		if (stream == null) throw CasaException("Subtítulos descargados. Estarán disponibles en unos minutos")
		if (controller.item?.id == item.id) controller.usar(stream)
	}

	/**
	 * Waits for the file only. Bazarr synchronizes it afterwards, which takes very long for big videos.
	 */
	private suspend fun esperarNuevo(video: Map<String, JsonPrimitive>, antes: Set<ArchivoSubtitulo>): ArchivoSubtitulo? {
		val limite = System.currentTimeMillis() + BUSQUEDA_TIMEOUT
		while (System.currentTimeMillis() < limite) {
			delay(POLL)
			val estado = intentar { llamar(video, "estado") }.getOrNull() ?: continue
			(estado.archivos() - antes).firstOrNull()?.let { return it }
			if (!estado.booleano("buscando")) return null
		}
		return null
	}

	/**
	 * Does everything that can be done to have subtitles in Spanish that match the video: first the ones that were made
	 * for this version, then the ones of other versions, and at last a translation.
	 */
	suspend fun resolver(avisar: (String) -> Unit): String {
		val item = controller.item ?: throw CasaException("No hay un video en reproducción")
		avisar("Buscando subtítulos en español…")
		val video = datosVideo(item)
		val iniciales = llamar(video, "estado").archivos()
		var desfasado: ArchivoSubtitulo? = null

		suspend fun probar(nuevo: ArchivoSubtitulo): Boolean {
			val (archivo, sincronizado) = ajustar(item, video, nuevo, avisar)
			if (sincronizado == false) {
				desfasado = archivo
				return false
			}
			usar(item, archivo, avisar)
			return true
		}

		if (item.id !in probadas) for (idioma in IDIOMAS) {
			llamar(video, "buscar", idioma)
			val nuevo = esperarNuevo(video, iniciales) ?: continue
			if (probar(nuevo)) return LISTO
			break
		}

		repeat(MAX_VERSIONES) {
			avisar("Buscando una versión mejor…")
			val antes = llamar(video, "estado").archivos()
			// The first one is usually the current one
			val lugar = probadas[item.id] ?: if (antes.isEmpty()) 0 else 1
			val respuesta = intentar { llamar(video + ("saltear" to JsonPrimitive(lugar)), "automatico") }
			if (respuesta.isFailure) return@repeat
			probadas[item.id] = lugar + 1
			val nuevo = esperarNuevo(video, antes) ?: return@repeat
			if (probar(nuevo)) return LISTO
		}

		// A translation of a subtitle of the video is always synchronized
		if (iniciales.isEmpty()) {
			val traducido = intentar { traducir(avisar) }
			if (traducido.isSuccess) return LISTO
		}
		desfasado?.let {
			usar(item, it, avisar)
			return "Subtítulos agregados. El retraso se puede ajustar en Audio y subtítulos"
		}
		throw CasaException(if (iniciales.isEmpty()) "Todavía no hay subtítulos para este video" else "No hay otros subtítulos en español para este video")
	}

	/**
	 * Compares the times with a subtitle that is part of the video, that takes seconds. Without one, Bazarr listens to the audio.
	 * Returns null instead of whether it is synchronized when there is no way to know it.
	 */
	private suspend fun ajustar(item: BaseItemDto, video: Map<String, JsonPrimitive>, archivo: ArchivoSubtitulo, avisar: (String) -> Unit): Pair<ArchivoSubtitulo, Boolean?> {
		avisar("Sincronizando…")
		val referencia = intentar { referencia(item) }.getOrNull()
		if (referencia != null) {
			val lineas = lineas(video, archivo)
			val ajuste = withContext(Dispatchers.Default) { Sincronizador.calcular(referencia, lineas) } ?: return archivo to false
			if (!ajuste.hace) return archivo to true
			val antes = llamar(video, "estado").archivos()
			llamar(video, "guardar", archivo.idioma, Sincronizador.escribir(ajuste.aplicar(lineas)))
			val limite = System.currentTimeMillis() + BUSQUEDA_TIMEOUT
			while (System.currentTimeMillis() < limite) {
				delay(POLL)
				val nuevos = intentar { llamar(video, "estado").archivos() }.getOrNull() ?: continue
				(nuevos - antes).firstOrNull()?.let { return it to true }
				// The same file with the same size
				if (System.currentTimeMillis() > limite - BUSQUEDA_TIMEOUT / 2) return (nuevos.firstOrNull { it.nombre == archivo.nombre } ?: archivo) to true
			}
			return archivo to false
		}
		if ((controller.fuente?.size ?: 0L) > MAXIMO_AUDIO) return archivo to null
		return archivo to sincronizarArchivo(video, archivo).takeIf { it }
	}

	private suspend fun lineas(video: Map<String, JsonPrimitive>, archivo: ArchivoSubtitulo): List<LineaSubtitulo> {
		val respuesta = llamar(video + ("path" to JsonPrimitive(archivo.path)), "leer")
		return (respuesta["lineas"] as? JsonArray).orEmpty().mapNotNull { linea ->
			val partes = (linea as? JsonArray)?.mapNotNull { it as? JsonPrimitive } ?: return@mapNotNull null
			LineaSubtitulo(partes.getOrNull(0)?.intOrNull ?: return@mapNotNull null, partes.getOrNull(1)?.intOrNull ?: return@mapNotNull null, partes.getOrNull(2)?.contentOrNull.orEmpty())
		}
	}

	/**
	 * A complete subtitle of the video itself, in any language.
	 */
	private suspend fun referencia(item: BaseItemDto): List<LineaSubtitulo>? {
		val fuente = controller.fuente?.id ?: return null
		val stream = subtitulos(item)
			.filter { it.isTextSubtitleStream && !it.isExternal && !it.isForced && "forced" !in it.title.orEmpty().lowercase() && "forzado" !in it.title.orEmpty().lowercase() }
			.minByOrNull { if (it.language == "eng") 0 else if (it.language.esEspanol()) 1 else 2 } ?: return null
		val url = api.subtitleApi.getSubtitleUrl(item.id, fuente, stream.index, "srt")
		val texto = withContext(Dispatchers.IO) {
			URL(url).openConnection().apply {
				connectTimeout = REFERENCIA_TIMEOUT
				readTimeout = REFERENCIA_TIMEOUT
			}.getInputStream().use { it.readBytes().decodeToString() }
		}
		return Sincronizador.leer(texto).takeIf { it.isNotEmpty() }
	}

	private suspend fun actualizarJellyfin(item: BaseItemDto) = intentar {
		// Only allowed for some users, otherwise the server will find the new file by itself
		withContext(Dispatchers.IO) {
			api.itemRefreshApi.refreshItem(
				itemId = item.id,
				metadataRefreshMode = MetadataRefreshMode.DEFAULT,
				imageRefreshMode = MetadataRefreshMode.NONE,
			)
		}
	}

	private suspend fun subtitulos(item: BaseItemDto): List<MediaStream> = withContext(Dispatchers.IO) {
		api.userLibraryApi.getItem(itemId = item.id).content
	}.mediaSources.orEmpty()
		.firstOrNull { it.id == controller.fuente?.id }
		?.mediaStreams.orEmpty()
		.filter { it.type == MediaStreamType.SUBTITLE }

	// Prefer English, most translations are better when they start from it
	private suspend fun traducible(item: BaseItemDto) = subtitulos(item)
		.filter { it.isTextSubtitleStream && !it.isForced && idiomaTraducible(it.language) != null }
		.minByOrNull { if (idiomaTraducible(it.language) == "en") 0 else 1 }

	/**
	 * Translates a subtitle in another language, which is downloaded first when the video doesn't have one.
	 */
	suspend fun traducir(avisar: (String) -> Unit): String {
		val item = controller.item ?: throw CasaException("No hay un video en reproducción")
		val fuente = requireNotNull(controller.fuente?.id) { "Missing media source" }
		avisar("Buscando subtítulos para traducir…")

		val video = datosVideo(item)
		var original = traducible(item)
		if (original == null) {
			suspend fun descargado() = intentar { (llamar(video, "estado")["fuentes"] as? JsonArray).orEmpty().isNotEmpty() }.getOrDefault(false)

			var hay = descargado()
			if (!hay) for ((codigo, nombre) in IDIOMAS_TRADUCIBLES) {
				avisar("Buscando subtítulos en $nombre…")
				val busqueda = intentar {
					llamar(video, "buscar", codigo)
					esperar(video)
				}
				hay = descargado() || traducible(item) != null
				if (!hay && busqueda.isFailure) throw CasaException("No disponible en este momento. Intente nuevamente en unos minutos")
				if (hay) break
			}
			if (!hay) throw CasaException("No hay subtítulos de este video en ningún idioma")

			avisar("Agregando los subtítulos…")
			actualizarJellyfin(item)
			val limite = System.currentTimeMillis() + JELLYFIN_TIMEOUT
			while (original == null && System.currentTimeMillis() < limite) {
				delay(POLL)
				original = traducible(item)
			}
		}
		if (original == null) throw CasaException("El subtítulo original aún no está disponible. Intente nuevamente en unos minutos")

		// Keep the translation, so it isn't lost when it can't be stored
		val guardado = File(context.cacheDir, "traducido-${item.id}-${original.index}.srt")
		val traducido = withContext(Dispatchers.IO) { if (guardado.exists()) guardado.readText() else null } ?: run {
			val url = api.subtitleApi.getSubtitleUrl(item.id, fuente, original.index, "srt")
			val texto = withContext(Dispatchers.IO) { URL(url).openStream().use { it.readBytes().decodeToString() } }
			Traductor.traducir(texto, requireNotNull(idiomaTraducible(original.language)), avisar)
				.also { withContext(Dispatchers.IO) { guardado.writeText(it) } }
		}

		// Bazarr is allowed to write next to the video, Jellyfin might not
		avisar("Guardando los subtítulos…")
		val antes = intentar { llamar(video, "estado").archivos() }.getOrDefault(emptySet())
		llamar(video, "guardar", texto = traducido)
		val archivos = esperar(video)
		val nuevo = (archivos - antes).firstOrNull() ?: archivos.firstOrNull { it.idioma == "es" }
			?: throw CasaException("No se pudieron guardar los subtítulos")
		usar(item, nuevo, avisar)
		return "Subtítulos traducidos y agregados"
	}

	private suspend fun sincronizarArchivo(video: Map<String, JsonPrimitive>, archivo: ArchivoSubtitulo) = intentar {
		llamar(video, "sincronizar", archivo.idioma)
		esperar(video)
	}.isSuccess

	suspend fun sincronizar(avisar: (String) -> Unit): String {
		val item = controller.item ?: throw CasaException("No hay un video en reproducción")
		avisar("Sincronizando…")
		val video = datosVideo(item)
		val archivos = llamar(video, "estado").archivos()
		val actual = controller.fuente?.mediaStreams
			?.firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == controller.subtitulo }
			?.path?.replace('\\', '/')?.substringAfterLast('/')
		val archivo = archivos.firstOrNull { it.nombre == actual }
			?: IDIOMAS.firstNotNullOfOrNull { idioma -> archivos.firstOrNull { it.idioma == idioma } }
			?: archivos.firstOrNull()
			?: throw CasaException("No hay subtítulos descargados para sincronizar")
		val (nuevo, sincronizado) = ajustar(item, video, archivo, avisar)
		if (sincronizado != true) throw CasaException("No se pudieron sincronizar. Se puede probar con otros subtítulos")
		usar(item, nuevo, avisar)
		return "Subtítulos sincronizados"
	}
}

/**
 * Keeps working when the window is closed, only one video at a time.
 */
private object TrabajoSubtitulos {
	var mensaje by mutableStateOf("")
	var trabajo by mutableStateOf<Job?>(null)
	var visible = false
	private val automaticos = mutableSetOf<UUID>()

	fun empezar(context: Context, automatico: Boolean, block: suspend ((String) -> Unit) -> String) {
		if (trabajo?.isActive == true) return
		// Started afterwards, it could finish before it is stored
		val nuevo = ProcessLifecycleOwner.get().lifecycleScope.launch(start = CoroutineStart.LAZY) {
			val resultado = intentar { block { mensaje = it } }
			mensaje = resultado.getOrElse { it.mensajeCasa() }
			trabajo = null
			if (!visible && (!automatico || resultado.isSuccess)) Toast.makeText(context, mensaje, Toast.LENGTH_LONG).show()
		}
		trabajo = nuevo
		nuevo.start()
	}

	fun primeraVez(item: UUID) = automaticos.add(item)
}

/**
 * Finds subtitles when a video that isn't in Spanish doesn't have any, without asking.
 */
fun PlaybackController.buscarSubtitulosSolo(context: Context, casa: CasaApi) {
	val item = currentlyPlayingItem ?: return
	if (item.type != BaseItemKind.EPISODE && item.type != BaseItemKind.MOVIE || !casa.conectada.value) return
	ProcessLifecycleOwner.get().lifecycleScope.launch {
		delay(ESPERA_AUTOMATICA)
		val source = currentMediaSource ?: return@launch
		if (!hasFragment() || currentlyPlayingItem?.id != item.id || !SubtituloInicial.faltan(source, audioStreamIndex)) return@launch
		if (!TrabajoSubtitulos.primeraVez(item.id)) return@launch
		TrabajoSubtitulos.empezar(context.applicationContext, automatico = true, BuscadorSubtitulos(context.applicationContext, casa, VideoDelControlador(this@buscarSubtitulosSolo))::resolver)
	}
}

fun mostrarSubtitulos(context: Context, casa: CasaApi, controller: PlaybackController) = dialogoCasa(
	context = context,
	gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL,
) { cerrar -> SubtitulosContenido(remember { BuscadorSubtitulos(context.applicationContext, casa, VideoDelControlador(controller)) }, cerrar) }.apply { show() }

@Composable
private fun SubtitulosContenido(buscador: BuscadorSubtitulos, cerrar: () -> Unit) {
	val context = LocalContext.current.applicationContext
	val focusRequester = remember { FocusRequester() }
	val trabajando = TrabajoSubtitulos.trabajo != null

	fun trabajo(block: suspend ((String) -> Unit) -> String) = TrabajoSubtitulos.empezar(context, automatico = false, block)

	DisposableEffect(Unit) {
		TrabajoSubtitulos.visible = true
		trabajo(buscador::resolver)
		onDispose { TrabajoSubtitulos.visible = false }
	}
	LaunchedEffect(trabajando) { runCatching { focusRequester.requestFocus() } }

	Column(
		modifier = Modifier
			.padding(top = 24.dp)
			.width(620.dp)
			.panelCasa(RoundedCornerShape(18.dp))
			.padding(horizontal = 22.dp, vertical = 18.dp),
		verticalArrangement = Arrangement.spacedBy(12.dp),
	) {
		Text("Buscar subtítulos", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
		Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
			if (trabajando) CircularProgressIndicator(Modifier.size(18.dp))
			Text(TrabajoSubtitulos.mensaje, color = CasaColores.textoSuave, fontSize = 14.sp)
		}
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			CasaBoton(if (trabajando) "Seguir viendo" else "Listo", cerrar, Modifier.focusRequester(focusRequester))
			if (!trabajando) {
				CasaBoton("Buscar otros", { trabajo(buscador::resolver) })
				CasaBoton("Sincronizar", { trabajo(buscador::sincronizar) })
			}
		}
	}
}
