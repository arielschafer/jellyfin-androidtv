package org.jellyfin.androidtv.casa

import android.content.Context
import android.widget.Toast
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

private const val ESPERA_CIERRE = 1_500L
private const val ESPERA_BORRADO = 60_000

/**
 * Offers to delete a movie or a season after the end was watched. Nothing is deleted without an answer.
 */
class Terminados(context: Context, private val api: ApiClient, private val casa: CasaApi, private val catalogo: Catalogo) {
	private class Terminado(val clave: String, val nombre: String, val tipo: TipoTitulo, val tmdb: Int, val temporada: Int?)

	private val preferences = context.getSharedPreferences("terminados", Context.MODE_PRIVATE)
	private var conservar: Set<String>
		get() = preferences.getStringSet("conservar", null).orEmpty().toSet()
		set(value) = preferences.edit().putStringSet("conservar", value).apply()

	private suspend fun item(id: UUID) = withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = id).content }

	private fun BaseItemDto.tmdb() = providerIds?.get("Tmdb")?.toIntOrNull()

	private suspend fun buscar(visto: BaseItemDto): Terminado? {
		if (visto.type == BaseItemKind.MOVIE) {
			val pelicula = item(visto.id)
			return Terminado("${pelicula.id}", pelicula.name.orEmpty(), TipoTitulo.PELICULA, pelicula.tmdb() ?: return null, null)
		}
		val serie = visto.seriesId ?: return null
		val temporada = visto.parentIndexNumber?.takeIf { it > 0 } ?: return null
		val capitulos = withContext(Dispatchers.IO) { api.tvShowsApi.getEpisodes(seriesId = serie, season = temporada, isMissing = false).content.items }
		val ultimo = capitulos.maxByOrNull { it.indexNumber ?: 0 }
		// Only when nothing is left to watch
		if (capitulos.size < 2 || ultimo?.id != visto.id || capitulos.any { it.id != visto.id && it.userData?.played != true }) return null
		return Terminado("$serie:$temporada", "${visto.seriesName.orEmpty()}, temporada $temporada", TipoTitulo.SERIE, item(serie).tmdb() ?: return null, temporada)
	}

	fun preguntar(context: Context, vistos: List<BaseItemDto>) {
		if (vistos.isEmpty() || !casa.conectada.value) return
		ProcessLifecycleOwner.get().lifecycleScope.launch {
			delay(ESPERA_CIERRE)
			val terminado = vistos.reversed().firstNotNullOfOrNull { visto -> intentar { buscar(visto) }.getOrNull() } ?: return@launch
			if (terminado.clave in conservar) return@launch
			runCatching {
				mostrarMenuTitulo(context, "Terminaste ${terminado.nombre}. ¿La borro del disco? No se puede recuperar", listOf(
					"Dejarla" to { conservar = conservar + terminado.clave },
					"Borrarla para liberar espacio" to { borrar(context.applicationContext, terminado) },
				))
			}
		}
	}

	private fun borrar(context: Context, terminado: Terminado) = ProcessLifecycleOwner.get().lifecycleScope.launch {
		val respuesta = intentar {
			casa.script("cine_borrar", buildJsonObject {
				put("tipo", terminado.tipo.ruta)
				put("tmdb", terminado.tmdb)
				if (terminado.temporada != null) put("temporada", terminado.temporada)
			}, timeout = ESPERA_BORRADO)
		}
		val mensaje = respuesta.fold({ it.texto("mensaje") ?: if (it.booleano("ok")) "Listo, se borró" else "No se pudo borrar" }, { it.mensajeCasa() })
		Toast.makeText(context, mensaje, Toast.LENGTH_LONG).show()
		if (respuesta.getOrNull()?.booleano("ok") == true) catalogo.recargar(todo = true)
	}
}
