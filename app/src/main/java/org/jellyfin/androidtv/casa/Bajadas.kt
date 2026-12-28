package org.jellyfin.androidtv.casa

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.net.URL
import java.net.HttpURLConnection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.koin.compose.koinInject

private const val REFRESCO_BAJADAS = 6_000L

// Seconds of video that should be available, and the extra time in case the download gets slower
private const val INICIO_MINIMO = 60
private const val RESERVA = 1.15
private const val ESPERA_ESTADO = 5_000
const val ESPERA_CORTA = 5.0
const val ESPERA_MAXIMA = 3 * 3600.0

/**
 * A download, it has more than one episode when a whole season is downloaded at once.
 */
data class Bajada(
	val hash: String,
	val origen: String,
	val nombre: String,
	val detalle: String,
	val afiche: String?,
	val total: Double,
	val falta: Double,
	val minutos: Int?,
	val estado: String,
	val paso: String,
	val aviso: String?,
	val vivo: Vivo?,
	val tmdb: Int?,
	val temporada: Int?,
	val episodio: Int?,
	// Where to ask for the episodes when they are downloaded all at once
	val paquete: String? = null,
	val duracion: Int? = null,
	// Only for a whole season
	val capitulos: List<Bajada> = emptyList(),
) {
	val progreso get() = if (total > 0) (1 - falta / total).toFloat().coerceIn(0f, 1f) else 0f

	/**
	 * Seconds to wait before it can be watched, null when that is unknown or not possible.
	 */
	val espera get() = vivo?.takeIf { estado != "paused" }?.let { it.espera(minOf(falta, it.total - it.listo)) }
	val terminada get() = estado == "completed" || paso.startsWith("import")

	/**
	 * Complete, but it isn't the video. It stays like this until something is done.
	 */
	val fallida get() = terminada && aviso != null && (paso == "importPending" || paso == "importBlocked" || paso == "failedPending")
}

/**
 * What is needed to watch a video before it is complete.
 */
data class Vivo(val url: String, val total: Double, val listo: Double, val velocidad: Double, val completo: Boolean, val final: Boolean, val segundos: Double, val antes: Double = 0.0) {
	/**
	 * Seconds to wait before it can be watched without interruptions, null when that is unknown.
	 */
	fun espera(falta: Double): Double? {
		if (completo) return 0.0
		if (velocidad <= 0 || total <= 0) return null
		val inicio = (total / segundos * INICIO_MINIMO - listo + antes) / velocidad
		val resto = (falta + antes) / velocidad * RESERVA - segundos
		return maxOf(inicio, resto, if (final) 0.0 else 30.0)
	}
}

private fun vivo(datos: JsonObject?, minutos: Int?, pelicula: Boolean): Vivo? {
	val url = datos?.texto("url") ?: return null
	fun valor(clave: String) = datos.texto(clave)?.toDoubleOrNull() ?: 0.0
	return Vivo(
		url = url,
		total = valor("total"),
		listo = valor("listo"),
		velocidad = valor("velocidad"),
		completo = datos.booleano("completo"),
		final = datos.booleano("final"),
		segundos = 60.0 * (minutos?.takeIf { it > 0 } ?: if (pelicula) 110 else 40),
		antes = valor("antes"),
	)
}

fun bajadas(datos: JsonObject): List<Bajada> = datos.lista("lista").groupBy { it.texto("hash") ?: it.texto("id").orEmpty() }.map { (hash, partes) ->
	val una = partes.first()
	val temporada = una.numero("temporada")
	val episodios = partes.mapNotNull { it.numero("episodio") }.sorted()
	Bajada(
		hash = hash,
		origen = una.texto("origen").orEmpty(),
		nombre = una.texto("nombre").orEmpty(),
		detalle = when {
			temporada == null -> "Película"
			partes.size == 1 -> listOfNotNull("T$temporada:E${episodios.firstOrNull() ?: "?"}", una.texto("capitulo")).joinToString("  ")
			else -> "Temporada $temporada, episodios ${episodios.firstOrNull()} a ${episodios.lastOrNull()}"
		},
		afiche = una.texto("afiche"),
		total = partes.sumOf { it.texto("total")?.toDoubleOrNull() ?: 0.0 },
		falta = partes.sumOf { it.texto("falta")?.toDoubleOrNull() ?: 0.0 },
		minutos = partes.mapNotNull { minutosRestantes(it.texto("tiempo")) }.maxOrNull(),
		estado = una.texto("estado").orEmpty(),
		paso = una.texto("paso").orEmpty(),
		aviso = una.texto("aviso"),
		tmdb = una.numero("tmdb"),
		temporada = temporada,
		episodio = episodios.singleOrNull(),
		vivo = if (partes.size == 1) vivo(una.objeto("vivo"), una.numero("duracion"), temporada == null) else null,
		paquete = if (partes.size > 1) una.objeto("vivo")?.texto("url") else null,
		duracion = una.numero("duracion"),
	)
}

/**
 * The state of the videos that are being downloaded, directly from the server that has them.
 */
suspend fun estadoVivo(direccion: String): JsonObject? = withContext(Dispatchers.IO) {
	val connection = URL(direccion.substringBefore("/v/") + "/estado").openConnection() as HttpURLConnection
	connection.connectTimeout = ESPERA_ESTADO
	connection.readTimeout = ESPERA_ESTADO
	try {
		Json.parseToJsonElement(connection.inputStream.use { it.readBytes().decodeToString() }).jsonObject.objeto("videos")
	} finally {
		connection.disconnect()
	}
}

/**
 * Replaces a whole season with its episodes, so each one can be watched when it is ready.
 */
private suspend fun List<Bajada>.separadas(): List<Bajada> = flatMap { bajada ->
	val direccion = bajada.paquete ?: return@flatMap listOf(bajada)
	val capitulos = intentar { estadoVivo(direccion) }.getOrNull()?.objeto(direccion.substringAfterLast('/').lowercase())?.lista("capitulos").orEmpty()
	capitulos.mapNotNull { datos ->
		val clave = datos.texto("clave") ?: return@mapNotNull null
		val conUrl = JsonObject(datos + ("url" to JsonPrimitive(direccion.substringBefore("/v/") + "/v/" + clave)))
		val vivo = vivo(conUrl, bajada.duracion, pelicula = false) ?: return@mapNotNull null
		val temporada = datos.numero("temporada") ?: bajada.temporada
		val episodio = datos.numero("episodio") ?: return@mapNotNull null
		bajada.copy(
			detalle = "T$temporada:E$episodio",
			temporada = temporada,
			episodio = episodio,
			total = vivo.total,
			falta = (vivo.total - vivo.listo).coerceAtLeast(0.0),
			vivo = vivo,
			paquete = null,
		)
	}.ifEmpty { listOf(bajada) }
}

/**
 * Keeps a whole season as a single download, with its episodes inside.
 */
suspend fun List<Bajada>.conCapitulos(): List<Bajada> = map { bajada ->
	if (bajada.paquete == null) bajada else bajada.copy(capitulos = listOf(bajada).separadas().filter { it.vivo != null }.sortedBy { it.episodio })
}

/**
 * A download of the title that is shown, [lista] is true when it can be watched already.
 */
data class EnVivo(val bajada: Bajada, val lista: Boolean) {
	val minutos get() = bajada.espera?.takeIf { !lista && it < ESPERA_MAXIMA }?.let { (it / 60).toInt() + 1 }
}

/**
 * Follows the downloads of a title while it is on the screen.
 */
@Composable
fun rememberEnVivo(ficha: Ficha, activo: Boolean): List<EnVivo> {
	val casa = koinInject<CasaApi>()
	var bajadas by remember(ficha.tipo, ficha.tmdb) { mutableStateOf(emptyList<EnVivo>()) }
	LaunchedEffect(ficha.tipo, ficha.tmdb, activo) {
		if (!activo || ficha.tmdb == null || !casa.conectada.value) {
			bajadas = emptyList()
			return@LaunchedEffect
		}
		val origen = if (ficha.tipo == TipoTitulo.SERIE) "serie" else "pelicula"
		while (true) {
			intentar { bajadas(casa.script("cine_descargas", buildJsonObject { put("paso", "lista") })) }.onSuccess { nuevas ->
				// The speed changes all the time, so what could be watched stays that way
				val listas = bajadas.filter { it.lista }.map { it.bajada.vivo?.url }.toSet()
				bajadas = nuevas.filter { it.origen == origen && it.tmdb == ficha.tmdb }.separadas().map { bajada ->
					val espera = bajada.espera
					EnVivo(bajada, bajada.vivo != null && bajada.estado != "paused" && (bajada.vivo.url in listas || espera != null && espera <= ESPERA_CORTA))
				}
			}
			delay(REFRESCO_BAJADAS)
		}
	}
	return bajadas
}
