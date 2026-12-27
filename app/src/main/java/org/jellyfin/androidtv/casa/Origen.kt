package org.jellyfin.androidtv.casa

import android.content.Context
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import java.io.File
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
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

private const val ESPERA_FOCO = 200L
private const val PROPORCION_MAXIMA = 6f

// Logos with colors that are visible on a dark background, all others are shown in white
private val CON_COLOR = setOf(
	"/wwemzKWzjKYJFfCeiB57q3r4Bcm.png",
	"/w7HfLNm9CWwRmAMU58udl2L7We7.png",
	"/fi83B1oztoS47xxcemFdPMhIzK.png",
	"/pqUTCleNUiTLAVlelGxUgWn1ELh.png",
)

// The images of TMDB for the rows, the key is the same as the key of the row
private val LOGOS_FILAS = java.util.concurrent.ConcurrentHashMap(mapOf(
	"plataforma-8" to "/wwemzKWzjKYJFfCeiB57q3r4Bcm.png",
	"plataforma-337" to "/1edZOYAfoyZyZ3rklNSiUpXX30Q.png",
	"plataforma-119" to "/w7HfLNm9CWwRmAMU58udl2L7We7.png",
	"plataforma-1899" to "/nmU0UMDJB3dRRQSTUqawzF2Od1a.png",
	"plataforma-531" to "/fi83B1oztoS47xxcemFdPMhIzK.png",
	"plataforma-350" to "/bngHRFi794mnMq34gfVcm9nDxN1.png",
	"red-453" to "/pqUTCleNUiTLAVlelGxUgWn1ELh.png",
	"red-174" to "/pmvRmATOCaDykE6JrVoeYxlFHw3.png",
	"red-6920" to "/tZSV7HC7DVgzXwDSkuu3PkW8C1w.png",
	"red-4884" to "/wCB57GwDRusE9NcYe6yH0sEiQJW.png",
))

/**
 * For the platforms that are added without changing the app.
 */
internal fun agregarLogo(clave: String, ruta: String) = LOGOS_FILAS.putIfAbsent(clave, ruta)

private fun urlLogo(ruta: String): String {
	val filtro = if (ruta in CON_COLOR) "" else "_filter(duotone,ffffff,bababa)"
	return "https://image.tmdb.org/t/p/h100$filtro${ruta.replace(".svg", ".png")}"
}

fun logoFila(clave: String) = LOGOS_FILAS[clave]?.let(::urlLogo)

/**
 * Where a title comes from: the network of a series or the platform that has a movie.
 */
@Serializable
data class Origen(val nombre: String, val logo: String?)

fun JsonObject.origen(): Origen? = objeto("origen")?.let { Origen(it.texto("nombre") ?: return null, it.texto("logo")) }

/**
 * Remembers where titles come from, because it is not part of the lists of Seerr.
 */
class Origenes(
	context: Context,
	private val casa: CasaApi,
	private val catalogo: Catalogo,
) {
	private val archivo = File(context.filesDir, "origenes.json")
	private val conocidos = mutableStateMapOf<String, Origen>()
	private val temporadas = mutableStateMapOf<String, Int>()
	private val pedidos = ConcurrentHashMap.newKeySet<String>()
	private val mutex = Mutex()
	private var leido = false

	operator fun get(clave: String?) = clave?.let { conocidos[it] }

	fun temporadas(clave: String?) = clave?.let { temporadas[it] }

	fun clave(titulo: Titulo): String? = when {
		titulo.item?.type == BaseItemKind.EPISODE -> catalogo.serieTmdb(titulo.item.seriesId)?.let { "${TipoTitulo.SERIE.ruta}:$it" }
		titulo.tipo != null && titulo.tmdb != null -> "${titulo.tipo.ruta}:${titulo.tmdb}"
		else -> null
	}

	private suspend fun leer() {
		if (leido) return
		val guardados = withContext(Dispatchers.IO) {
			runCatching { if (archivo.exists()) Json.decodeFromString<Map<String, Origen>>(archivo.readText()) else emptyMap() }
				.onFailure { Timber.w(it, "Unable to read origins") }
				.getOrDefault(emptyMap())
		}
		withContext(Dispatchers.Main) { conocidos.putAll(guardados) }
		leido = true
	}

	suspend fun pedir(clave: String) {
		if (!casa.conectada.value) return
		mutex.withLock { leer() }
		// The amount of seasons changes, so ask for series once each time the app is used
		val esSerie = clave.startsWith("${TipoTitulo.SERIE.ruta}:")
		if (clave in pedidos || !esSerie && clave in conocidos) return
		val datos = intentar { catalogo.seerr(clave.replace(':', '/')) }.getOrNull() ?: return
		pedidos += clave
		if (esSerie) {
			val todas = datos.lista("seasons").filter { (it.numero("seasonNumber") ?: 0) > 0 }
			val estrenadas = todas.count { temporada -> temporada.texto("airDate")?.fecha()?.isAfter(LocalDate.now()) == false }
			val cantidad = if (estrenadas > 0) estrenadas else todas.size
			if (cantidad > 0) withContext(Dispatchers.Main) { temporadas[clave] = cantidad }
		}
		val origen = datos.origen() ?: return
		if (conocidos[clave] == origen) return
		mutex.withLock {
			withContext(Dispatchers.Main) { conocidos[clave] = origen }
			val todos = conocidos.toMap()
			withContext(Dispatchers.IO) { runCatching { archivo.writeText(Json.encodeToString(todos)) }.onFailure { Timber.w(it, "Unable to store origins") } }
		}
	}
}

@Composable
fun rememberOrigen(titulo: Titulo): Origen? {
	val origenes = koinInject<Origenes>()
	val clave = origenes.clave(titulo) ?: return null
	LaunchedEffect(clave) {
		delay(ESPERA_FOCO)
		origenes.pedir(clave)
	}
	return origenes[clave]
}

/**
 * The amount of seasons of a series, known after [rememberOrigen] asked for it.
 */
@Composable
fun temporadas(titulo: Titulo): String? {
	val origenes = koinInject<Origenes>()
	val cantidad = origenes.temporadas(origenes.clave(titulo)) ?: titulo.item?.takeIf { it.type == BaseItemKind.SERIES }?.childCount?.takeIf { it > 0 } ?: return null
	return if (cantidad == 1) "1 temporada" else "$cantidad temporadas"
}

/**
 * A logo with a fixed height, or something else when there is no logo.
 */
@Composable
fun Logo(url: String?, nombre: String, alto: Dp, modifier: Modifier = Modifier, alfa: Float = 1f, sinLogo: @Composable () -> Unit) {
	var falla by remember(url) { mutableStateOf(false) }
	if (url == null || falla) return sinLogo()
	AsyncImage(
		model = url,
		contentDescription = nombre,
		contentScale = ContentScale.Fit,
		alignment = Alignment.CenterStart,
		alpha = alfa,
		onError = { falla = true },
		modifier = modifier
			.height(alto)
			.widthIn(max = alto * PROPORCION_MAXIMA),
	)
}

@Composable
fun LogoOrigen(origen: Origen, alto: Dp, modifier: Modifier = Modifier, sinLogo: @Composable () -> Unit) =
	Logo(origen.logo?.let(::urlLogo), origen.nombre, alto, modifier, sinLogo = sinLogo)
