package org.jellyfin.androidtv.casa

import android.content.Context
import android.widget.Toast
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

private const val ESPERA_CIERRE = 1_500L
private const val ESPERA_RESPUESTA = 25_000L
private const val ESPERA_BORRADO = 60_000
private const val ESPERA_BIBLIOTECA = 25_000L
private const val PEDIDO_ACTIVO = 2

// Pending, processing, partially available and available
private val ESTADOS_PEDIDA = 2..5

/**
 * What was watched is deleted by the server after a few days, except for favorites. Asks what to keep, without an
 * answer nothing changes and with a negative answer it is deleted immediately.
 */
class Terminados(private val api: ApiClient, private val mutation: ItemMutationRepository, private val casa: CasaApi, private val catalogo: Catalogo) {
	private suspend fun esFavorito(item: BaseItemDto) = withContext(Dispatchers.IO) {
		api.userLibraryApi.getItem(itemId = item.id).content.userData?.isFavorite == true ||
			item.seriesId?.let { api.userLibraryApi.getItem(itemId = it).content.userData?.isFavorite } == true
	}

	fun preguntar(context: Context, vistos: List<BaseItemDto>) {
		if (vistos.isEmpty()) return
		ProcessLifecycleOwner.get().lifecycleScope.launch {
			delay(ESPERA_CIERRE)
			// Look for it now, the episode could be deleted after the first question
			val proxima = vistos.lastOrNull { it.type == BaseItemKind.EPISODE }?.let { ultimo -> async { intentar { proximaTemporada(ultimo) }.getOrNull() } }
			preguntarConservar(context, vistos)
			proxima?.await()?.let { preguntarTemporada(context, it) }
		}
	}

	private suspend fun preguntarConservar(context: Context, vistos: List<BaseItemDto>) {
		val borrables = vistos.filter { visto -> !intentar { esFavorito(visto) }.getOrDefault(true) }
		if (borrables.isEmpty()) return
		val pregunta = when {
			borrables.size > 1 -> "¿Quieres conservar estos ${borrables.size} episodios?"
			borrables.single().type == BaseItemKind.EPISODE -> "¿Quieres conservar este episodio?"
			else -> "¿Quieres conservar esta película?"
		}
		preguntar(context, pregunta, listOf(
			"Sí, conservar" to { conservar(context.applicationContext, borrables) },
			(if (casa.hayPerfiles) "No, eliminar para todos" else "No, eliminar ahora") to { borrar(context.applicationContext, borrables) },
		))
	}

	/**
	 * Shows a question and waits until it is closed, by itself when there is no answer.
	 */
	private suspend fun preguntar(context: Context, pregunta: String, opciones: List<Pair<String, () -> Unit>>) {
		val cerrado = CompletableDeferred<Unit>()
		val dialogo = runCatching { mostrarMenuTitulo(context, pregunta, opciones) }.getOrNull() ?: return
		dialogo.setOnDismissListener { cerrado.complete(Unit) }
		withTimeoutOrNull(ESPERA_RESPUESTA) { cerrado.await() }
		runCatching { dialogo.dismiss() }
	}

	private class Proxima(val nombre: String, val tmdb: Int, val numero: Int, val estrenada: Boolean)

	/**
	 * The next season when the last or the second to last episode was watched, only if it exists and was not requested yet.
	 */
	private suspend fun proximaTemporada(episodio: BaseItemDto): Proxima? {
		if (!casa.conectada.value) return null
		val temporada = episodio.parentIndexNumber?.takeIf { it > 0 } ?: return null
		val numero = episodio.indexNumberEnd ?: episodio.indexNumber ?: return null
		val serie = withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = episodio.seriesId ?: return@withContext null).content } ?: return null
		val tmdb = serie.providerIds?.get("Tmdb")?.toIntOrNull() ?: return null
		val datos = catalogo.seerr("${TipoTitulo.SERIE.ruta}/$tmdb")
		val temporadas = datos.lista("seasons").associateBy { it.numero("seasonNumber") }
		val total = temporadas[temporada]?.numero("episodeCount") ?: return null
		val proxima = temporadas[temporada + 1] ?: return null
		if (numero < total - 1) return null

		val media = datos.objeto("mediaInfo")
		val estado = media?.lista("seasons").orEmpty().firstOrNull { it.numero("seasonNumber") == temporada + 1 }?.numero("status") ?: 0
		val pedida = media?.lista("requests").orEmpty().filter { it.numero("status") == PEDIDO_ACTIVO }
			.any { pedido -> pedido.lista("seasons").any { it.numero("seasonNumber") == temporada + 1 } }
		if (estado in ESTADOS_PEDIDA || pedida) return null
		val fecha = proxima.texto("airDate")?.fecha()
		return Proxima(serie.name.orEmpty(), tmdb, temporada + 1, fecha != null && !fecha.isAfter(LocalDate.now()))
	}

	private suspend fun preguntarTemporada(context: Context, proxima: Proxima) {
		val accion = if (proxima.estrenada) "Descargar" else "Programar descarga al estreno"
		preguntar(context, "¿Quieres descargar la temporada ${proxima.numero} de ${proxima.nombre}?", listOf(
			accion to { elegirDescarga(context, "temporada ${proxima.numero}") { opciones -> descargar(context.applicationContext, proxima, opciones) } },
			"Ahora no" to {},
		))
	}

	private fun descargar(context: Context, proxima: Proxima, opciones: OpcionesDescarga) {
		ProcessLifecycleOwner.get().lifecycleScope.launch {
			val resultado = intentar { catalogo.descargar(TipoTitulo.SERIE, proxima.tmdb, proxima.numero, opciones) }
			val mensaje = when {
				resultado.isFailure -> resultado.exceptionOrNull()?.mensajeCasa()
				resultado.getOrDefault(false) -> if (proxima.estrenada) "Temporada ${proxima.numero} solicitada" else "Temporada ${proxima.numero}: descarga programada al estreno"
				else -> "No se pudo solicitar la temporada ${proxima.numero}"
			}
			Toast.makeText(context, mensaje, Toast.LENGTH_LONG).show()
		}
	}

	private suspend fun borrar(item: BaseItemDto): Boolean {
		// The number of the series or movie is required, not the one of the episode
		val principal = withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = item.seriesId ?: item.id).content }
		val tmdb = principal.providerIds?.get("Tmdb")?.toIntOrNull() ?: throw CasaException("Título no identificado. No se eliminó contenido")
		val respuesta = casa.script("cine_borrar", buildJsonObject {
			put("tipo", if (item.type == BaseItemKind.EPISODE) TipoTitulo.SERIE.ruta else TipoTitulo.PELICULA.ruta)
			put("tmdb", tmdb)
			if (item.type == BaseItemKind.EPISODE) {
				val (temporada, episodio) = numerosDelArchivo(api, item) ?: throw CasaException("Episodio no identificado. No se eliminó contenido")
				put("temporada", temporada)
				put("episodio", episodio)
			}
		}, timeout = ESPERA_BORRADO)
		if (!respuesta.booleano("ok")) throw CasaException(respuesta.texto("mensaje") ?: "No se pudo eliminar")
		return true
	}

	private fun borrar(context: Context, items: List<BaseItemDto>) = ProcessLifecycleOwner.get().lifecycleScope.launch {
		val resultados = items.map { item -> intentar { borrar(item) } }
		val error = resultados.firstOrNull { it.isFailure }?.exceptionOrNull()?.mensajeCasa()
		Toast.makeText(context, error ?: if (items.size == 1) "Contenido eliminado" else "Episodios eliminados", Toast.LENGTH_LONG).show()
		if (resultados.any { it.isSuccess }) catalogo.recargar(todo = true)
	}

	/**
	 * Deletes a complete series or movie after asking. Everything runs outside of the screen, so it also finishes when
	 * the screen is closed. [onEliminado] is called once the title is gone.
	 */
	fun preguntarEliminar(context: Context, ficha: Ficha, onEliminado: () -> Unit) {
		mostrarMenuTitulo(context, "¿Eliminar ${ficha.titulo.nombre}?", listOf(
			"Cancelar" to {},
			(if (ficha.tipo == TipoTitulo.SERIE) "Eliminar toda la serie" else "Eliminar la película") to { eliminar(context, ficha, onEliminado) },
		), aclaracionEliminar(ficha))
	}

	fun aclaracionEliminar(ficha: Ficha) = buildString {
		append(if (ficha.tipo == TipoTitulo.SERIE) "Se eliminan todos los episodios descargados y no se descargan los próximos." else "Se elimina la película descargada.")
		if (casa.hayPerfiles) append(" Se elimina para todos los perfiles.")
		append(" Se puede volver a descargar más adelante.")
	}

	fun eliminar(context: Context, ficha: Ficha, onEliminado: () -> Unit) {
		eliminar(context.applicationContext, ficha.tipo, ficha.tmdb ?: return, ficha.item ?: return, onEliminado)
	}

	private fun eliminar(context: Context, tipo: TipoTitulo, tmdb: Int, item: BaseItemDto, onEliminado: () -> Unit) = ProcessLifecycleOwner.get().lifecycleScope.launch {
		Toast.makeText(context, "Eliminando ${item.name.orEmpty()}…", Toast.LENGTH_SHORT).show()
		val resultado = intentar {
			val respuesta = casa.script("cine_eliminar", buildJsonObject {
				put("tipo", tipo.ruta)
				put("tmdb", tmdb)
			}, timeout = ESPERA_BORRADO)
			if (!respuesta.booleano("ok")) throw CasaException(respuesta.texto("mensaje") ?: "No se pudo eliminar")
		}
		if (resultado.isSuccess) {
			// The library needs a moment to notice that the files are gone
			withTimeoutOrNull(ESPERA_BIBLIOTECA) {
				while (intentar { withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = item.id) } }.isSuccess) delay(2_000)
			}
			catalogo.recargar(todo = true)
		}
		Toast.makeText(context, resultado.exceptionOrNull()?.mensajeCasa() ?: "${item.name.orEmpty()}: contenido eliminado", Toast.LENGTH_LONG).show()
		if (resultado.isSuccess) onEliminado()
	}

	private fun conservar(context: Context, items: List<BaseItemDto>) = ProcessLifecycleOwner.get().lifecycleScope.launch {
		val guardados = items.count { item -> intentar { mutation.setFavorite(item.id, true) }.isSuccess }
		val mensaje = when {
			guardados < items.size -> "No se pudo guardar. Intente nuevamente desde la ficha"
			items.size == 1 -> "Episodio conservado"
			else -> "Episodios conservados"
		}
		Toast.makeText(context, mensaje, Toast.LENGTH_LONG).show()
	}
}
