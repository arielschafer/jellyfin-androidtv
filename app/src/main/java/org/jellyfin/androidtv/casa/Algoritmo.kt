package org.jellyfin.androidtv.casa

import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.displayPreferencesApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder

private const val ID_SERVIDOR = "casa-gustos"
private const val CLIENTE = "casa"
private const val CAMPO_HUELLAS = "huellas"
private const val CAMPO_PREGUNTADO = "preguntado"
private const val VIGENCIA = 20 * 60_000L
private const val MAX_HUELLAS = 500
private const val MAX_CAPITULOS = 400
private const val DETALLES_POR_VEZ = 14
private const val ESPERA_DETALLES = 14_000L
private const val DIAS_ABANDONO = 21L
private const val ABANDONADA = -0.3f
private const val PELICULA_VISTA = 0.8f
private const val FAVORITA = 0.9f
private const val PARTE_VISTA = 60.0

/**
 * Learns what each profile likes. It is stored by Jellyfin for every user, so it is the same in all televisions and stays
 * when the videos are deleted.
 */
class Algoritmo(private val api: ApiClient, private val gustos: Gustos, private val compania: Compania) {
	private val json = Json { ignoreUnknownKeys = true }
	private val mutex = Mutex()
	@Volatile
	private var huellas: Map<String, Huella> = emptyMap()

	// What was changed here and is not stored in the server yet
	private val cambiadas = mutableSetOf<String>()

	// Marks that are being stored, to hide the title immediately
	private val marcando = ConcurrentHashMap<String, Long>()
	@Volatile
	private var leido = false
	private var preparado = false
	private var momento = 0L
	private var preguntado = true

	@Volatile
	var afinidad: Afinidad? = null
		private set

	// The taste of the people that are watching together
	@Volatile
	private var otros: List<Pair<Afinidad, Set<String>>> = emptyList()

	/**
	 * Titles that are similar to a liked one according to TMDB, with the name of that one.
	 */
	val recomendadoPor: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap()

	/**
	 * There is nothing to learn from yet and the first question was not answered.
	 */
	val faltaPreguntar get() = preparado && !preguntado && afinidad?.suficiente != true

	suspend fun usarPerfil() = mutex.withLock {
		huellas = emptyMap()
		cambiadas.clear()
		marcando.clear()
		preparado = false
		recomendadoPor.clear()
		otros = emptyList()
		afinidad = null
		leido = false
		preguntado = true
		momento = 0L
	}

	/**
	 * Learn from what was watched since the last time.
	 */
	suspend fun preparar(biblioteca: Map<String, BaseItemDto>, detalles: suspend (String) -> JsonObject?) = mutex.withLock {
		if (afinidad != null && System.currentTimeMillis() - momento < VIGENCIA) return@withLock
		intentar { leer() }.onFailure { if (!leido) return@withLock }
		intentar { observar(biblioteca) }

		val faltan = huellas.values.filter { it.rasgos.isEmpty() && it.valor != 0f }.sortedByDescending { kotlin.math.abs(it.valor) * 1000 + it.dia % 1000 }.take(DETALLES_POR_VEZ)
		withTimeoutOrNull(ESPERA_DETALLES) {
			coroutineScope {
				faltan.map { huella ->
					async {
						val tipo = TipoTitulo.entries.firstOrNull { huella.clave.startsWith("${it.ruta}:") } ?: return@async null
						intentar { detalles(huella.clave) }.getOrNull()?.let { huella.copy(rasgos = rasgos(it, tipo)) }
					}
				}.awaitAll().filterNotNull().forEach(::poner)
			}
		}
		if (cambiadas.isNotEmpty()) intentar { guardar() }
		calcular()
		otros = compania.actuales.value.mapNotNull { acompanante ->
			val suyas = intentar { interpretar(pedir(acompanante.api).customPrefs[CAMPO_HUELLAS]) }.getOrNull() ?: return@mapNotNull null
			Afinidad(suyas, LocalDate.now().toEpochDay()) to suyas.filter { it.visto != 0f || it.elegido || it.gusto < 0 || it.vista != 0L }.map { it.clave }.toSet()
		}
		momento = System.currentTimeMillis()
		preparado = true
	}

	/**
	 * What was marked is needed for all lists, also when there are no recommendations.
	 */
	suspend fun cargar() {
		if (!leido) mutex.withLock { if (!leido) intentar { leer() } }
	}

	private fun poner(huella: Huella) {
		cambiadas += huella.clave
		huellas = huellas + (huella.clave to huella)
	}

	private fun calcular() {
		afinidad = Afinidad(huellas.values.toList(), LocalDate.now().toEpochDay())
	}

	private fun cambiar(clave: String, nombre: String, dia: Long = LocalDate.now().toEpochDay(), cambio: (Huella) -> Huella) {
		val anterior = huellas[clave] ?: Huella(clave, nombre, dia)
		poner(cambio(anterior).let { it.copy(dia = maxOf(it.dia, dia)) })
	}

	private suspend fun observar(biblioteca: Map<String, BaseItemDto>) {
		val limite = LocalDateTime.now().minusDays(DIAS_ABANDONO)
		fun dia(fecha: LocalDateTime?) = (fecha?.toLocalDate() ?: LocalDate.now()).toEpochDay()

		val capitulos = withContext(Dispatchers.IO) {
			api.itemsApi.getItems(
				recursive = true,
				includeItemTypes = setOf(BaseItemKind.EPISODE),
				filters = setOf(ItemFilter.IS_PLAYED),
				sortBy = setOf(ItemSortBy.DATE_PLAYED),
				sortOrder = setOf(SortOrder.DESCENDING),
				enableImages = false,
				enableTotalRecordCount = false,
				limit = MAX_CAPITULOS,
			).content.items
		}.groupBy { it.seriesId }

		for ((clave, item) in biblioteca) {
			val datos = item.userData ?: continue
			val vistos = capitulos[item.id].orEmpty()
			val fecha = vistos.mapNotNull { it.userData?.lastPlayedDate }.maxOrNull() ?: datos.lastPlayedDate
			val visto = when {
				datos.isFavorite -> FAVORITA
				vistos.size == 1 && !datos.played && fecha?.isBefore(limite) == true -> ABANDONADA
				vistos.isNotEmpty() -> (0.35f + 0.1f * vistos.size).coerceAtMost(1f)
				item.type == BaseItemKind.MOVIE && datos.played -> PELICULA_VISTA
				item.type == BaseItemKind.MOVIE && datos.playbackPositionTicks > 0 && (datos.playedPercentage ?: 100.0) < PARTE_VISTA && fecha?.isBefore(limite) == true -> ABANDONADA
				else -> continue
			}
			val anterior = huellas[clave]
			// The episodes are deleted after some days, so keep the best value
			val nuevo = if (anterior == null) visto else maxOf(visto, anterior.visto)
			val nuevoDia = dia(fecha)
			if (anterior == null || nuevo != anterior.visto || nuevoDia > anterior.dia) cambiar(clave, item.name.orEmpty(), nuevoDia) { it.copy(visto = nuevo) }
		}
		// Likes from before
		for (gusto in gustos.gustados) if (huellas[gusto.clave]?.gusto != 1) cambiar(gusto.clave, gusto.nombre) { it.copy(gusto = 1) }
		for (clave in gustos.rechazados) if (huellas[clave]?.gusto != -1) cambiar(clave, "") { it.copy(gusto = -1) }
	}

	// Actions

	// Always finished, also when the screen is closed. Returns false when it could not be stored
	private suspend fun anotar(clave: String, nombre: String, cambio: (Huella) -> Huella): Boolean = withContext(NonCancellable) {
		mutex.withLock {
			// Another device could have changed something
			intentar { leer(salvo = clave) }.onFailure { if (!leido) return@withLock false }
			cambiar(clave, nombre, cambio = cambio)
			calcular()
			// Load the traits of the title the next time
			momento = 0L
			intentar { guardar() }
			true
		}
	}

	suspend fun gusto(clave: String, nombre: String, gusta: Boolean?) = anotar(clave, nombre) { it.copy(gusto = if (gusta == null) 0 else if (gusta) 1 else -1) }
	suspend fun pedido(clave: String, nombre: String) = anotar(clave, nombre) { it.copy(pedido = true) }
	/**
	 * Hides a title from the lists. The episodes are not marked as played, the server deletes those after some days.
	 */
	suspend fun marcarVista(clave: String, nombre: String, vista: Boolean): Boolean {
		val marca = if (vista) System.currentTimeMillis() / 1000 else 0L
		marcando[clave] = marca
		return try {
			anotar(clave, nombre) { it.copy(vista = marca, visto = if (vista || it.visto < 0f) it.visto else 0f) }
		} finally {
			marcando.remove(clave, marca)
		}
	}

	/**
	 * When it was marked as seen in seconds, zero if it was not.
	 */
	fun vista(clave: String): Long = marcando[clave] ?: huellas[clave]?.vista ?: 0L

	suspend fun dejado(clave: String, nombre: String) = anotar(clave, nombre) { it.copy(visto = ABANDONADA) }

	suspend fun elegidos(titulos: List<Titulo>) = mutex.withLock {
		intentar { leer() }
		preguntado = true
		for (titulo in titulos) cambiar(titulo.clave, titulo.nombre) { it.copy(elegido = true) }
		calcular()
		momento = 0L
		intentar { guardar() }
	}

	// Server

	private suspend fun pedir(cliente: ApiClient = api) = withContext(Dispatchers.IO) {
		cliente.displayPreferencesApi.getDisplayPreferences(displayPreferencesId = ID_SERVIDOR, client = CLIENTE).content
	}

	private fun interpretar(texto: String?) = runCatching { json.decodeFromString<List<Huella>>(texto ?: "[]") }.getOrDefault(emptyList())

	private suspend fun leer(salvo: String? = null) {
		val datos = pedir().customPrefs
		huellas = interpretar(datos[CAMPO_HUELLAS]).associateBy { it.clave } + huellas.filterKeys { it in cambiadas }
		preguntado = datos[CAMPO_PREGUNTADO] == "true"
		leido = true
		// The likes from another device
		for (huella in huellas.values) if (huella.clave != salvo) {
			val propio = gustos[huella.clave]
			if (huella.gusto == 1 && propio != true) gustos.marcar(huella.clave, huella.nombre, true)
			if (huella.gusto == -1 && propio != false) gustos.marcar(huella.clave, huella.nombre, false)
			if (huella.gusto == 0 && propio != null) gustos.marcar(huella.clave, huella.nombre, null)
		}
	}

	private suspend fun guardar() {
		val datos = pedir()
		// Only replace what was changed here, another device could have added something
		val enviadas = cambiadas.toSet()
		val todas = (interpretar(datos.customPrefs[CAMPO_HUELLAS]).associateBy { it.clave } + huellas.filterKeys { it in enviadas }).values
			.sortedWith(compareByDescending<Huella> { it.vista != 0L || it.gusto != 0 }.thenByDescending { it.dia })
			.take(MAX_HUELLAS)
		huellas = todas.associateBy { it.clave }
		withContext(Dispatchers.IO) {
			api.displayPreferencesApi.updateDisplayPreferences(
				displayPreferencesId = ID_SERVIDOR,
				client = CLIENTE,
				data = datos.copy(customPrefs = datos.customPrefs + mapOf(CAMPO_HUELLAS to json.encodeToString(todas), CAMPO_PREGUNTADO to preguntado.toString())),
			)
		}
		cambiadas -= enviadas
	}

	// Results

	private fun utiles() = (listOf(afinidad) + otros.map { it.first }).filterNotNull().filter { it.suficiente }

	/**
	 * Load everything again the next time, somebody else is watching.
	 */
	suspend fun vencer() = mutex.withLock {
		momento = 0L
		otros = emptyList()
		recomendadoPor.clear()
	}

	val suficiente get() = utiles().isNotEmpty()

	/**
	 * What everyone liked, one of each.
	 */
	fun preferidos(): List<Huella> {
		val listas = utiles().map { it.preferidos }
		return (0 until (listas.maxOfOrNull { it.size } ?: 0)).flatMap { indice -> listas.mapNotNull { it.getOrNull(indice) } }.distinctBy { it.clave }
	}

	fun mejores(clase: Char, cantidad: Int) = utiles().flatMap { it.mejores(clase, cantidad) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(cantidad).map { it.key }

	// When someone doesn't like it, it isn't a good choice for all
	private fun entreTodos(puntajes: List<Int>) = if (puntajes.isEmpty()) null else (puntajes.average() * 2 + puntajes.min()).toInt() / 3

	fun puntaje(titulo: Titulo): Int? {
		if (titulo.rasgos.isEmpty()) return null
		return entreTodos(utiles().map { it.puntaje(titulo.rasgos, titulo.voto, titulo.clave in recomendadoPor) })
	}

	/**
	 * Already seen, or chosen as a known title the first time.
	 */
	fun visto(clave: String) = huellas[clave]?.let { it.visto != 0f || it.elegido } == true || vista(clave) != 0L || otros.any { clave in it.second }

	/**
	 * A percentage and the reason, only for titles that match.
	 */
	fun coincidencia(ficha: Ficha): String? {
		val datos = ficha.datos ?: return null
		val calculos = utiles().ifEmpty { return null }
		val clave = ficha.titulo.clave
		val rasgos = rasgos(datos, ficha.tipo)
		val puntaje = entreTodos(calculos.map { it.puntaje(rasgos, datos.texto("voteAverage")?.toFloatOrNull(), clave in recomendadoPor) }) ?: return null
		if (puntaje < MINIMO_VISIBLE) return null
		val parecido = recomendadoPor[clave] ?: calculos.firstNotNullOfOrNull { it.parecido(clave, rasgos) }?.nombre
		return "$puntaje% de coincidencia" + parecido?.takeIf { it.isNotBlank() }?.let { "  •  Similar a $it" }.orEmpty()
	}

	private companion object {
		const val MINIMO_VISIBLE = 60
	}
}
