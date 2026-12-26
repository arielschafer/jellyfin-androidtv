package org.jellyfin.androidtv.casa

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject
import timber.log.Timber
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val ESPERA_FOCO = 250L

@Serializable
data class TextoCastellano(val nombre: String, val resumen: String)

/**
 * Spanish names and descriptions for titles in the library, because the server can have them in another language. They are requested
 * once and stored on the device.
 */
class Castellano(
	context: Context,
	private val casa: CasaApi,
	private val catalogo: Catalogo,
) {
	private val archivo = File(context.filesDir, "castellano.json")
	private val textos = mutableStateMapOf<String, TextoCastellano>()
	private val sinTexto = ConcurrentHashMap.newKeySet<String>()
	private val mutex = Mutex()
	private var leido = false

	operator fun get(clave: String?) = clave?.let { textos[it] }

	fun clave(titulo: Titulo): String? {
		val item = titulo.item ?: return null
		if (item.type != BaseItemKind.EPISODE) return titulo.clave.takeIf { titulo.tipo != null && titulo.tmdb != null }
		val serie = catalogo.serieTmdb(item.seriesId) ?: return null
		return claveCapitulo(serie, item.parentIndexNumber ?: return null, item.indexNumber ?: return null)
	}

	private fun claveCapitulo(serie: Int, temporada: Int, numero: Int) = "tv:$serie:$temporada:$numero"

	private suspend fun leer() {
		if (leido) return
		val guardados = withContext(Dispatchers.IO) {
			runCatching { if (archivo.exists()) Json.decodeFromString<Map<String, TextoCastellano>>(archivo.readText()) else emptyMap() }
				.onFailure { Timber.w(it, "Unable to read texts") }
				.getOrDefault(emptyMap())
		}
		withContext(Dispatchers.Main) { textos.putAll(guardados) }
		leido = true
	}

	private suspend fun guardar(nuevos: Map<String, TextoCastellano>) {
		if (nuevos.isEmpty()) return
		withContext(Dispatchers.Main) { textos.putAll(nuevos) }
		val todos = textos.toMap()
		withContext(Dispatchers.IO) { runCatching { archivo.writeText(Json.encodeToString(todos)) }.onFailure { Timber.w(it, "Unable to store texts") } }
	}

	/**
	 * Load the text of a title when it isn't known yet.
	 */
	suspend fun pedir(titulo: Titulo) {
		val clave = clave(titulo) ?: return
		if (!casa.conectada.value) return
		mutex.withLock {
			leer()
			if (clave in textos || clave in sinTexto) return
			val partes = clave.split(':')
			val datos = intentar { catalogo.seerr(if (partes.size > 2) "tv/${partes[1]}/season/${partes[2]}" else "${partes[0]}/${partes[1]}") }.getOrNull() ?: return
			val nuevos = if (partes.size > 2) datos.lista("episodes").mapNotNull { capitulo ->
				val numero = capitulo.numero("episodeNumber") ?: return@mapNotNull null
				capitulo.castellano()?.let { claveCapitulo(partes[1].toInt(), partes[2].toInt(), numero) to it }
			}.toMap() else datos.castellano()?.let { mapOf(clave to it) }.orEmpty()
			if (clave !in nuevos) sinTexto += clave
			guardar(nuevos)
		}
	}
}

/**
 * The name and description, or null when there is no translation.
 */
fun JsonObject.castellano(): TextoCastellano? {
	val nombre = texto("name") ?: texto("title") ?: return null
	return TextoCastellano(nombre, texto("overview") ?: return null)
}

/**
 * The title with its texts in Spanish when available.
 */
@Composable
fun Titulo.enCastellano(pedir: Boolean = true): Titulo {
	val castellano = koinInject<Castellano>()
	if (pedir && item != null) LaunchedEffect(clave) {
		delay(ESPERA_FOCO)
		castellano.pedir(this@enCastellano)
	}
	val texto = castellano[castellano.clave(this)] ?: return this
	return when {
		// The name is the name of the series
		item?.type == BaseItemKind.EPISODE -> copy(resumen = texto.resumen)
		else -> copy(nombre = texto.nombre, resumen = texto.resumen)
	}
}

private val GENEROS_INGLES = mapOf(
	"action" to "Acción", "adventure" to "Aventura", "action & adventure" to "Acción y aventura", "animation" to "Animación",
	"comedy" to "Comedia", "crime" to "Crimen", "documentary" to "Documental", "drama" to "Drama", "family" to "Familia",
	"fantasy" to "Fantasía", "history" to "Historia", "horror" to "Terror", "kids" to "Infantil", "music" to "Música",
	"mystery" to "Misterio", "news" to "Noticias", "reality" to "Reality", "romance" to "Romance", "science fiction" to "Ciencia ficción",
	"sci-fi & fantasy" to "Ciencia ficción y fantasía", "soap" to "Telenovela", "talk" to "Entrevistas", "thriller" to "Suspenso",
	"tv movie" to "Película para TV", "war" to "Bélica", "war & politics" to "Guerra y política", "western" to "Western",
)

fun generoEnCastellano(genero: String) = GENEROS_INGLES[genero.lowercase()] ?: genero
