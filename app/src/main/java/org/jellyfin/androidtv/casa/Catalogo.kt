package org.jellyfin.androidtv.casa

import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.apiclient.parentBackdropImages
import org.jellyfin.androidtv.util.apiclient.parentImages
import org.jellyfin.androidtv.util.apiclient.seriesPrimaryImage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userViewsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SortOrder

enum class Seccion(val texto: String) {
	BUSCAR("Buscar"),
	INICIO("Inicio"),
	SERIES("Series"),
	PELICULAS("Películas"),
	MI_CINE("Mi lista"),
	DESCARGANDO("Descargando"),
}

enum class TipoTitulo(val ruta: String, val descubrir: String) {
	SERIE("tv", "discover/tv"),
	PELICULA("movie", "discover/movies"),
}

enum class EstadoTitulo { DISPONIBLE, DESCARGABLE, PEDIDO, SIN_ESTRENAR, AGENDADO }

data class Titulo(
	val clave: String,
	val tipo: TipoTitulo?,
	val tmdb: Int?,
	val nombre: String,
	val detalle: String,
	val resumen: String,
	val imagen: String?,
	val fondo: String?,
	val afiche: String?,
	val logo: String?,
	val datos: List<String>,
	val estado: EstadoTitulo,
	val progreso: Float? = null,
	val item: BaseItemDto? = null,
	val sobrelinea: String? = null,
	val etiqueta: String? = null,
	val puesto: Int? = null,
	val rasgos: List<String> = emptyList(),
	val voto: Float? = null,
) {
	/**
	 * Everything that is visible in a card, used to find titles that did not change.
	 */
	val firma get() = listOf(clave, nombre, detalle, estado, progreso, imagen, afiche, etiqueta, puesto).hashCode()
}

/**
 * Without the country of the age rating: MX-B-15 is B-15.
 */
fun String.sinPais() = replaceFirst(Regex("^(MX|AR|ES|BR|CL|CO)-"), "")

data class Fila(val clave: String, val titulo: String, val titulos: List<Titulo>, val verMas: Boolean = false)

/**
 * A streaming platform. Those that don't exist in this country have no [id], only the network that makes their series.
 */
private data class Plataforma(val nombre: String, val id: Int?, val red: Int?) {
	val clave get() = if (id != null) "plataforma-$id" else "red-$red"
}

private const val NETFLIX = 8
private val REGIONES_NETFLIX = listOf("ES", "US")
private val ULTIMAS = listOf(
	Plataforma("Hulu", null, 453),
	Plataforma("AMC", null, 174),
)

private data class Plataformas(val region: String, val lista: List<Plataforma>, val excluir: List<Int>) {
	val todas get() = lista.mapNotNull { it.id }.joinToString("%7C")
}

/**
 * A row with titles of a kind. An empty genre only uses the filter, without a genre there are no titles of that type.
 */
private class Genero(val nombre: String, val serie: String?, val pelicula: String?, val palabras: List<String> = emptyList(), val filtro: String = "") {
	fun consulta(tipo: TipoTitulo): String? {
		val id = (if (tipo == TipoTitulo.SERIE) serie else pelicula) ?: return null
		return listOfNotNull("genre=$id".takeIf { id.isNotEmpty() }, filtro.takeIf { it.isNotEmpty() }).joinToString("&")
	}
}

private val GENEROS = listOf(
	Genero("suspenso", "9648", "53", listOf("suspens", "thriller", "mister", "myster")),
	Genero("comedia", "35", "35", listOf("comed")),
	Genero("acción", "10759", "28", listOf("acci", "action")),
	Genero("ciencia ficción", "10765", "878", listOf("ciencia fic", "science fiction", "sci-fi")),
	Genero("drama", "18", "18", listOf("drama")),
	Genero("crimen", "80", "80", listOf("crim")),
	Genero("terror", null, "27", listOf("terror", "horror")),
	Genero("animación", "16", "16", listOf("animaci", "animation")),
	Genero("documentales", "99", "99", listOf("documental", "documentary")),
)

private const val Y = "%2C"

// More specific than a genre, some of them use the keywords of TMDB
private val CATEGORIAS = GENEROS + listOf(
	Genero("policiales con misterio", "80${Y}9648", "80${Y}9648"),
	Genero("basadas en hechos reales", "", "", filtro = "keywords=9672"),
	Genero("abogados y tribunales", "", "", filtro = "keywords=10909"),
	Genero("asesinos seriales", "", "", filtro = "keywords=10714"),
	Genero("espías", "", "", filtro = "keywords=470"),
	Genero("superhéroes", "", "", filtro = "keywords=9715"),
	Genero("viajes en el tiempo", "", "", filtro = "keywords=4379"),
	Genero("zombis", "", "", filtro = "keywords=12377"),
	Genero("comedias dramáticas", "35${Y}18", "35${Y}18"),
	Genero("comedias románticas", null, "35${Y}10749"),
	Genero("romance", null, "10749", listOf("romanc")),
	Genero("acción con humor", "10759${Y}35", "28${Y}35"),
	Genero("aventura", null, "12", listOf("aventur", "adventure")),
	Genero("fantasía", "10765${Y}10759", "14", listOf("fantas")),
	Genero("para la familia", "10751", "10751", listOf("famil")),
	Genero("infantiles", "10762", "16${Y}10751", listOf("infantil", "kids")),
	Genero("terror sobrenatural", null, "27${Y}14"),
	Genero("thrillers psicológicos", null, "53${Y}9648"),
	Genero("bélicas", "10768", "10752", listOf("bélic", "war")),
	Genero("históricas", null, "36", listOf("histor")),
	Genero("westerns", "37", "37", listOf("western")),
	Genero("musicales", null, "10402", listOf("músic", "music")),
	Genero("reality", "10764", null, listOf("reality")),
	Genero("novelas", "10766", null, listOf("telenovela", "soap")),
	Genero("coreanas", "", "", filtro = "language=ko"),
	Genero("animé", "16", "16", filtro = "language=ja"),
	Genero("europeas: Francia", "", "", filtro = "language=fr"),
	Genero("europeas: Italia", "", "", filtro = "language=it"),
)
private const val MINIMO_CATEGORIA = 4

/**
 * Series of a country that are spoken in Spanish, [lugares] are the names used in the library.
 */
private enum class Pais(val clave: String, val titulo: String, val codigo: String, val lugares: List<String>) {
	ARGENTINA("argentinas", "Series argentinas", "AR", listOf("argentin")),
	ESPANIA("espanolas", "Series españolas", "ES", listOf("spain", "españa")),
}

private const val PAGINAS_PAIS = 6
private const val SORPRESAS = 3
private val FILTRO_FECHA = Regex("&(firstAirDateGte|primaryReleaseDateGte)=[^&]*")
private const val TENDENCIAS = "todo"
private const val NOVEDADES = "novedades"
private const val MAX_SEMILLAS = 6
private const val MAX_GENEROS_TI = 3
private const val MAX_POR_GENERO = 7
private const val MAX_CONOCIDOS = 14
private const val VARIACION = 6
private const val VOTO_DISTINTO = 7.5f
private const val TRAMO_PUNTAJE = 12
private const val MESES_ADELANTOS = 8L
private const val PAGINAS_ROTACION = 5
private const val ESTRENO_PAIS = 2014
private const val PAGINAS_BUSQUEDA = 3
private const val PAGINAS_BUSQUEDA_SOLA = 6
private const val MAX_CONSULTAS = 14
private const val DIAS_CAPITULO_NUEVO = 4L
private const val MAX_RECIEN = 15
private const val DIAS_RECIEN = 2L

/**
 * What to look for when something is downloaded, no matter the language of the audio.
 */
enum class Calidad(val texto: String, val codigo: String) {
	AUTOMATICA("Automática", "auto"),
	CUATRO_K("4K", "4k"),
	FULL_HD("1080p", "1080"),
}

/**
 * The language that is searched first. When it's not available the best of the others is downloaded.
 */
enum class IdiomaAudio(val texto: String, val codigo: String) {
	LATINO("Español latino", "latino"),
	ESPANA("Español (España)", "espana"),
	INGLES("Inglés", "ingles"),
}

/**
 * What was chosen in the download menu. With [siguientes] the rest of the season and the new episodes are downloaded too.
 */
data class OpcionesDescarga(
	val calidad: Calidad = Calidad.AUTOMATICA,
	val idioma: IdiomaAudio = IdiomaAudio.LATINO,
	val siguientes: Boolean = false,
)

// Names for the genre ids of TMDB
private val NOMBRES_GENEROS = mapOf(
	28 to "Acción", 12 to "Aventura", 16 to "Animación", 35 to "Comedia", 80 to "Crimen", 99 to "Documental", 18 to "Drama",
	10751 to "Familia", 14 to "Fantasía", 36 to "Historia", 27 to "Terror", 10402 to "Música", 9648 to "Misterio", 10749 to "Romance",
	878 to "Ciencia ficción", 53 to "Suspenso", 10752 to "Bélica", 37 to "Western", 10759 to "Acción y aventura", 10762 to "Infantil",
	10764 to "Reality", 10765 to "Ciencia ficción y fantasía", 10766 to "Telenovela", 10768 to "Guerra y política",
)

private const val MAX_FILA = 24
private const val PAGINAS_EXCLUIDAS = 5
private const val CANDIDATOS_NETFLIX = 30
private const val CACHE_MS = 30 * 60 * 1000L
private const val VIGENCIA_MS = 10 * 60 * 1000L
private const val STATUS_PENDING = 2
private const val STATUS_PROCESSING = 3
private const val STATUS_PARTIAL = 4
private const val STATUS_AVAILABLE = 5
private const val REQUEST_DECLINED = 3
private const val MESES_NOVEDADES = 12L
private const val TICKS_PER_MINUTE = 600_000_000L
private const val DIAS_NUEVO = 10L
private const val DIAS_ESTRENO = 21L
private const val MAX_NUEVOS = 100
private const val PAGINAS_TOP = 3
private const val CANTIDAD_TOP = 10
private const val MAX_VISTOS = 2
private const val MAX_GUSTADOS = 2
private const val MIN_RECOMENDADOS = 5

private val formatoFecha = DateTimeFormatter.ofPattern("d 'de' MMMM", Locale.forLanguageTag("es-AR"))
private val formatoFechaLarga = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", Locale.forLanguageTag("es-AR"))

fun String.fecha(): LocalDate? = runCatching { LocalDate.parse(take(10)) }.getOrNull()
private fun LocalDateTime?.enSegundos() = this?.atZone(ZoneId.systemDefault())?.toEpochSecond() ?: 0L
fun LocalDate.enTexto(): String = format(if (year == LocalDate.now().year) formatoFecha else if (isBefore(LocalDate.now().plusMonths(9))) formatoFecha else formatoFechaLarga)

/**
 * Combines the Jellyfin library with the titles from Seerr.
 */
class Catalogo(
	private val api: ApiClient,
	private val casa: CasaApi,
	private val gustos: Gustos,
	val algoritmo: Algoritmo,
	private val compania: Compania,
) {
	companion object {
		const val SEPARADOR = "~"
		const val BIBLIOTECA = "biblioteca-"
		const val TOP = "top"
		const val MIS_SERIES = "series"
		const val MIS_PELICULAS = "peliculas"
		private const val MI_LISTA = "lista"

		// What is stored in the house or was requested, it is shown completely
		private val COMPLETAS = setOf(MIS_SERIES, MIS_PELICULAS, "seguir", "pedidos", "colecciones", "bibliotecas")
		private val CON_FILA = setOf(CollectionType.PLAYLISTS, CollectionType.TVSHOWS, CollectionType.MOVIES, CollectionType.BOXSETS)
	}

	private val limite = Semaphore(6)
	private val mutex = Mutex()
	private val cache = mutableMapOf<String, Pair<Long, List<JsonObject>>>()
	private var plataformas: Plataformas? = null

	// Increased each time the user asks for other titles, the most popular ones are always the same
	@Volatile
	private var vuelta = 0
	private var excluidos: Set<String>? = null
	@Volatile
	private var biblioteca: Map<String, BaseItemDto> = emptyMap()

	// Labels for what was added recently, for the items in the library
	@Volatile
	private var etiquetas: Map<UUID, String> = emptyMap()

	// When the last episode of each series was added, only for the last days
	@Volatile
	private var agregados: Map<UUID, Long> = emptyMap()

	private val _version = MutableStateFlow(0)

	/**
	 * Changes when the rows should be loaded again.
	 */
	val version = _version.asStateFlow()

	fun recargar(todo: Boolean) {
		if (todo) {
			cargadas.clear()
			esperas.clear()
			filasPlataformas.clear()
		}
		_version.value++
	}

	// Titles that were already seen

	/**
	 * The identifier of a video in the lists, for an episode the one of its series.
	 */
	fun claveDe(item: BaseItemDto): String {
		val serie = item.seriesId
		return if (serie != null) serieTmdb(serie)?.let { "${TipoTitulo.SERIE.ruta}:$it" } ?: serie.toString()
		else claveSeerr(if (item.type == BaseItemKind.SERIES) TipoTitulo.SERIE else TipoTitulo.PELICULA, item.tmdb()) ?: item.id.toString()
	}

	fun estaVista(titulo: Titulo) = algoritmo.vista(titulo.clave) != 0L || titulo.tipo == TipoTitulo.PELICULA && titulo.item?.userData?.played == true

	private fun oculta(titulo: Titulo): Boolean {
		val marca = algoritmo.vista(titulo.clave)
		// A new season is shown again
		if (marca != 0L) return (titulo.item?.let { agregados[it.id] } ?: 0L) <= marca
		return estaVista(titulo)
	}

	private fun terminada(item: BaseItemDto): Boolean {
		val marca = algoritmo.vista(claveDe(item))
		return marca != 0L && item.dateCreated.enSegundos() <= marca && item.userData?.lastPlayedDate.enSegundos() <= marca
	}

	/**
	 * Without the titles that were seen or rejected. They can still be found by searching.
	 */
	fun visibles(fila: String, titulos: List<Titulo>): List<Titulo> = titulos.filter { titulo ->
		when {
			titulo.estado != EstadoTitulo.DISPONIBLE && titulo.clave in gustos.rechazados -> false
			fila == "seguir" -> titulo.item?.let(::terminada) != true
			fila in COMPLETAS || fila.startsWith(BIBLIOTECA) -> true
			// Those are kept because they were chosen
			fila == MI_LISTA -> algoritmo.vista(titulo.clave) == 0L
			else -> !oculta(titulo)
		}
	}

	private fun visible(fila: Fila): Fila? {
		val titulos = visibles(fila.clave, fila.titulos)
		return when {
			titulos.isEmpty() -> null
			titulos.size == fila.titulos.size -> fila
			fila.clave == TOP -> fila.copy(titulos = titulos.mapIndexed { indice, titulo -> titulo.copy(puesto = indice + 1) })
			else -> fila.copy(titulos = titulos)
		}
	}

	/**
	 * Mark a series or movie as seen, it disappears from the lists immediately. Returns false when it could not be stored.
	 */
	suspend fun marcarVista(clave: String, nombre: String, vista: Boolean, pelicula: UUID? = null): Boolean = withContext(NonCancellable) {
		coroutineScope {
			val marcada = async(start = CoroutineStart.UNDISPATCHED) { algoritmo.marcarVista(clave, nombre, vista) }
			if (vista) {
				for ((seccion, filas) in ultimas.entries.toList().map { it.key to it.value }) ultimas[seccion] = filas.mapNotNull(::visible)
				for ((plataforma, anterior) in filasPlataformas.entries.toList().map { it.key to it.value }) filasPlataformas[plataforma] = FilasPlataforma(anterior.filas.mapNotNull(::visible), anterior.momento)
				_version.value++
			}
			if (pelicula != null) intentar {
				withContext(Dispatchers.IO) { if (vista) api.playStateApi.markPlayedItem(itemId = pelicula) else api.playStateApi.markUnplayedItem(itemId = pelicula) }
			}
			marcada.await().also { guardada -> if (!vista || !guardada) recargar(todo = true) }
		}
	}

	// Last known content, used to show a screen without waiting
	private val ultimas = ConcurrentHashMap<Seccion, List<Fila>>()
	private val cargadas = ConcurrentHashMap<Seccion, Long>()
	val ultimoFoco = mutableMapOf<Seccion, Pair<String, String>>()

	/**
	 * What was searched last, the search in a row has its own state.
	 */
	class Busqueda {
		var texto = ""
		var genero: String? = null
		var resultados: List<Titulo> = emptyList()
		var foco: String? = null
	}

	private val busquedas = ConcurrentHashMap<String, Busqueda>()

	fun busqueda(fila: String?) = busquedas.getOrPut(fila.orEmpty()) { Busqueda() }

	/**
	 * Load the personal rows again the next time they are shown.
	 */
	fun vencerMiCine() {
		cargadas.remove(Seccion.MI_CINE)
		cargadas.remove(Seccion.INICIO)
	}

	fun serieTmdb(item: UUID?) = if (item == null) null else biblioteca.values.firstOrNull { it.id == item }?.tmdb()

	fun ultimas(seccion: Seccion) = ultimas[seccion].orEmpty()

	suspend fun cambiarPerfil() {
		busquedas.clear()
		ultimoFoco.clear()
		biblioteca = emptyMap()
		etiquetas = emptyMap()
		algoritmo.usarPerfil()
		olvidar()
		_version.value++
	}

	suspend fun olvidar() = mutex.withLock {
		filasPlataformas.clear()
		esperas.clear()
		cache.clear()
		ultimas.clear()
		cargadas.clear()
		plataformas = null
		excluidos = null
		vuelta++
	}

	// Seerr

	suspend fun seerr(ruta: String): JsonObject = limite.withPermit {
		val respuesta = casa.script("cine_seerr", buildJsonObject { put("ruta", ruta) })
		if (!respuesta.booleano("ok")) throw CasaException("No disponible en este momento. Intente nuevamente en unos minutos")
		respuesta.objeto("datos") ?: JsonObject(emptyMap())
	}

	private suspend fun resultados(ruta: String): List<JsonObject> {
		mutex.withLock { cache[ruta] }?.let { (momento, lista) ->
			if (System.currentTimeMillis() - momento < CACHE_MS) return lista
		}
		val lista = intentar { seerr(ruta).lista("results") }.getOrNull() ?: return emptyList()
		mutex.withLock { cache[ruta] = System.currentTimeMillis() to lista }
		return lista
	}

	suspend fun descargar(tipo: TipoTitulo, tmdb: Int, temporada: Int?, opciones: OpcionesDescarga): Boolean {
		val respuesta = casa.script("cine_descargar", buildJsonObject {
			put("tipo", tipo.ruta)
			put("tmdb", tmdb)
			if (temporada != null) put("temporada", temporada)
			put("calidad", opciones.calidad.codigo)
			put("idioma", opciones.idioma.codigo)
		})
		// The state of the title changed, so ask for it again
		if (respuesta.booleano("ok")) {
			mutex.withLock { cache.clear() }
			cargadas.clear()
			filasPlataformas.clear()
			casa.pedidos += "${tipo.ruta}:$tmdb"
			algoritmo.pedido("${tipo.ruta}:$tmdb", "")
			esperas.remove("${tipo.ruta}:$tmdb")
		}
		return respuesta.booleano("ok")
	}

	/**
	 * Searches in 4K what is in the library with less quality. The current video stays until the new one is complete.
	 * Returns the result to show.
	 */
	suspend fun buscarEn4K(tipo: TipoTitulo, tmdb: Int, temporada: Int?): String {
		val respuesta = casa.script("cine_mejorar", buildJsonObject {
			put("tipo", tipo.ruta)
			put("tmdb", tmdb)
			if (temporada != null) put("temporada", temporada)
		}, timeout = 360_000)
		if (!respuesta.booleano("ok")) throw CasaException(respuesta.texto("mensaje") ?: "No disponible en 4K por el momento")
		mutex.withLock { cache.clear() }
		return respuesta.texto("mensaje") ?: "Descargando en 4K"
	}

	/**
	 * Downloads a single episode, or that one and all the following ones.
	 */
	suspend fun descargarCapitulo(tmdb: Int, temporada: Int, episodio: Int, opciones: OpcionesDescarga) {
		val respuesta = casa.script("cine_capitulo", JsonObject(datosCapitulo(tmdb, temporada, episodio, "pedir") + mapOf(
			"calidad" to JsonPrimitive(opciones.calidad.codigo),
			"idioma" to JsonPrimitive(opciones.idioma.codigo),
			"siguientes" to JsonPrimitive(opciones.siguientes),
		)), timeout = 120_000)
		if (!respuesta.booleano("ok")) throw CasaException(respuesta.texto("mensaje") ?: "No se pudo solicitar")
	}

	/**
	 * The episodes that are being downloaded or searched, including those that Seerr doesn't know about.
	 */
	suspend fun estadoCapitulos(tmdb: Int): JsonObject = casa.script("cine_capitulo", datosCapitulo(tmdb, 0, 0, "estado"))

	private fun datosCapitulo(tmdb: Int, temporada: Int, episodio: Int, paso: String) = buildJsonObject {
		put("tmdb", tmdb)
		put("temporada", temporada)
		put("episodio", episodio)
		put("paso", paso)
	}

	private suspend fun plataformas(): Plataformas = plataformas ?: run {
		val datos = casa.script("cine_plataformas")
		Plataformas(
			region = datos.texto("region") ?: "AR",
			lista = datos.lista("plataformas")
				.mapNotNull { dato ->
					val nombre = dato.texto("nombre") ?: return@mapNotNull null
					val plataforma = Plataforma(nombre, dato.numero("id"), dato.numero("red")).takeIf { it.id != null || it.red != null }
					plataforma?.also { nueva -> dato.texto("logo")?.let { agregarLogo(nueva.clave, it) } }
				}
				.let { lista -> (lista.filter { it.id != NETFLIX } + ULTIMAS).distinctBy { it.clave } },
			excluir = (datos["excluir"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { it.toString().toIntOrNull() }.plus(NETFLIX).distinct(),
		).also { plataformas = it }
	}

	/**
	 * The most popular titles of the platforms that should be hidden, even when they are available somewhere else too.
	 */
	private suspend fun excluidos(plataformas: Plataformas): Set<String> = excluidos ?: coroutineScope {
		if (plataformas.excluir.isEmpty()) return@coroutineScope emptySet<String>()
		val ids = plataformas.excluir.joinToString("%7C")
		TipoTitulo.entries.flatMap { tipo ->
			(1..PAGINAS_EXCLUIDAS).map { pagina ->
				async {
					resultados("${tipo.descubrir}?page=$pagina&watchProviders=$ids&watchRegion=${plataformas.region}&sortBy=popularity.desc")
						.mapNotNull { claveSeerr(tipo, it.numero("id")) }
				}
			}
		}.awaitAll().flatten().toSet()
	}.also { if (it.isNotEmpty()) excluidos = it }

	/**
	 * Titles that Netflix has in other countries and that no platform has here. The lists only give the candidates,
	 * the details of each one tell where it can be watched.
	 */
	private suspend fun netflixDeAfuera(tipos: List<TipoTitulo>, region: String): List<Titulo> = coroutineScope {
		val listas = tipos.map { tipo ->
			async {
				val filtro = "watchProviders=$NETFLIX&sortBy=popularity.desc&${desde(tipo, LocalDate.now().minusYears(3))}"
				suspend fun de(pais: String) = (1..PAGINAS_EXCLUIDAS).map { pagina ->
					async { resultados("${tipo.descubrir}?page=$pagina&$filtro&watchRegion=$pais") }
				}.awaitAll().flatten()

				val aqui = de(region).mapNotNull { it.numero("id") }.toSet()
				val otras = REGIONES_NETFLIX.filter { it != region }.map { de(it) }
				(0 until (otras.maxOfOrNull { it.size } ?: 0))
					.flatMap { index -> otras.mapNotNull { it.getOrNull(index) } }
					.distinctBy { it.numero("id") }
					.filter { it.numero("id") !in aqui }
					.take(CANDIDATOS_NETFLIX)
					.map { datos -> async { datos.takeIf { sinPlataforma(tipo, it.numero("id")) } } }
					.awaitAll().filterNotNull()
					.mapNotNull { deSeerr(it, tipo) }
			}
		}.awaitAll()
		(0 until (listas.maxOfOrNull { it.size } ?: 0))
			.flatMap { index -> listas.mapNotNull { it.getOrNull(index) } }
			.filterNot(::oculta)
			.take(MAX_FILA)
	}

	private suspend fun sinPlataforma(tipo: TipoTitulo, tmdb: Int?): Boolean {
		if (tmdb == null) return false
		val donde = lugares(tipo, tmdb)
		// It is only stored when the details could be loaded
		return "${tipo.ruta}:$tmdb" in lugares.keys && donde.none { it.startsWith("plataforma-") }
	}

	private fun claveSeerr(tipo: TipoTitulo, id: Int?) = id?.let { "${tipo.ruta}:$it" }

	// The season that was requested for a series, only known after its details are loaded
	private class Espera(val temporada: Int, val fecha: LocalDate?) {
		val estrenada get() = fecha != null && !fecha.isAfter(LocalDate.now())
	}

	private val esperas = ConcurrentHashMap<String, Espera>()

	private fun espera(datos: JsonObject): Espera? {
		val media = datos.objeto("mediaInfo") ?: return null
		val estados = media.lista("seasons").associate { it.numero("seasonNumber") to (it.numero("status") ?: 0) }
		val pedidas = media.lista("requests").filter { it.numero("status") != REQUEST_DECLINED }.flatMap { it.lista("seasons") }.mapNotNull { it.numero("seasonNumber") } +
			estados.filterValues { it == STATUS_PENDING || it == STATUS_PROCESSING }.keys.filterNotNull()
		val fechas = datos.lista("seasons").associate { it.numero("seasonNumber") to it.texto("airDate")?.fecha() }
		val faltan = pedidas.distinct().filter { it in fechas && (estados[it] ?: 0) < STATUS_PARTIAL }.sorted().map { Espera(it, fechas[it]) }
		return faltan.firstOrNull { it.estrenada } ?: faltan.firstOrNull()
	}

	private fun Titulo.conEspera(espera: Espera?): Titulo {
		if (estado != EstadoTitulo.PEDIDO || progreso != null || espera == null) return this
		val nombre = "Temporada ${espera.temporada}"
		return when {
			espera.estrenada -> copy(detalle = "$nombre solicitada · En espera de descarga")
			espera.fecha != null -> copy(detalle = "$nombre: descarga programada para el ${espera.fecha.enTexto()}", estado = EstadoTitulo.AGENDADO)
			else -> copy(detalle = "$nombre: descarga automática al estreno", estado = EstadoTitulo.AGENDADO)
		}
	}

	/**
	 * Lists don't tell which season was requested, so load it for the few series that need it.
	 */
	private suspend fun completar(titulos: List<Titulo>): List<Titulo> = coroutineScope {
		titulos.map { titulo ->
			async {
				val tmdb = titulo.tmdb
				if (titulo.tipo != TipoTitulo.SERIE || titulo.estado != EstadoTitulo.PEDIDO || titulo.progreso != null || tmdb == null) return@async titulo
				val conocida = esperas[titulo.clave] ?: intentar { espera(seerr("tv/$tmdb")) }.getOrNull()?.also { esperas[titulo.clave] = it }
				titulo.conEspera(conocida)
			}
		}.awaitAll()
	}

	fun deSeerr(datos: JsonObject, tipo: TipoTitulo): Titulo? {
		val id = datos.numero("id") ?: return null
		val clave = claveSeerr(tipo, id) ?: return null
		val rasgos = rasgos(datos, tipo)
		val voto = datos.texto("voteAverage")?.toFloatOrNull()
		biblioteca[clave]?.let { return deJellyfin(it).copy(rasgos = rasgos, voto = voto) }

		val fecha = (datos.texto("firstAirDate") ?: datos.texto("releaseDate"))?.fecha()
		val media = datos.objeto("mediaInfo")
		val status = media?.numero("status") ?: 0
		val pedido = status == STATUS_PENDING || status == STATUS_PROCESSING
		val sinEstrenar = fecha == null || fecha.isAfter(LocalDate.now())
		val descarga = media?.lista("downloadStatus")?.mapNotNull { bajada ->
			val total = bajada.numeroLargo("size") ?: return@mapNotNull null
			val falta = bajada.numeroLargo("sizeLeft") ?: return@mapNotNull null
			if (total > 0) total to falta else null
		}.orEmpty()
		val progreso = descarga.takeIf { it.isNotEmpty() }?.let { lista -> 1f - lista.sumOf { it.second }.toFloat() / lista.sumOf { it.first } }

		return Titulo(
			clave = clave,
			tipo = tipo,
			tmdb = id,
			nombre = datos.texto("name") ?: datos.texto("title") ?: return null,
			detalle = when {
				progreso != null -> "Descargando, ${(progreso * 100).toInt()}%"
				sinEstrenar && fecha == null -> "Sin fecha de estreno"
				sinEstrenar && pedido -> "Descarga programada: ${fecha?.enTexto()}"
				sinEstrenar -> "Estreno: ${fecha?.enTexto()}"
				pedido -> "Solicitada · En espera de descarga"
				else -> fecha?.year?.toString().orEmpty()
			},
			resumen = datos.texto("overview").orEmpty(),
			imagen = (datos.texto("backdropPath") ?: datos.texto("posterPath"))?.let { "https://image.tmdb.org/t/p/w500$it" },
			fondo = datos.texto("backdropPath")?.let { "https://image.tmdb.org/t/p/w780$it" },
			afiche = datos.texto("posterPath")?.let { "https://image.tmdb.org/t/p/w342$it" },
			logo = null,
			datos = listOfNotNull(
				if (tipo == TipoTitulo.SERIE) "Serie" else "Película",
				(datos["genreIds"] as? kotlinx.serialization.json.JsonArray)?.firstNotNullOfOrNull { NOMBRES_GENEROS[it.toString().toIntOrNull()] },
				fecha?.year?.toString(),
			),
			estado = when {
				sinEstrenar && pedido -> EstadoTitulo.AGENDADO
				sinEstrenar -> EstadoTitulo.SIN_ESTRENAR
				pedido -> EstadoTitulo.PEDIDO
				status == STATUS_PARTIAL || status == STATUS_AVAILABLE -> EstadoTitulo.PEDIDO
				else -> EstadoTitulo.DESCARGABLE
			},
			progreso = progreso,
			etiqueta = if (!sinEstrenar && fecha != null && fecha.isAfter(LocalDate.now().minusDays(DIAS_ESTRENO))) "Estreno" else null,
			sobrelinea = if (tipo == TipoTitulo.SERIE) "Serie" else "Película",
			rasgos = rasgos,
			voto = voto,
		).conEspera(espera(datos)?.also { esperas[clave] = it } ?: esperas[clave])
	}

	private fun JsonObject.numeroLargo(key: String) = texto(key)?.toDoubleOrNull()?.toLong()

	// Jellyfin

	fun deJellyfin(item: BaseItemDto, seguir: Boolean = false): Titulo {
		val tipo = when (item.type) {
			BaseItemKind.SERIES -> TipoTitulo.SERIE
			BaseItemKind.MOVIE -> TipoTitulo.PELICULA
			else -> null
		}
		val episodio = item.type == BaseItemKind.EPISODE
		val fondo = item.itemBackdropImages.firstOrNull() ?: item.parentBackdropImages.firstOrNull()
		val imagen = when {
			episodio -> item.parentImages[ImageType.THUMB] ?: fondo ?: item.itemImages[ImageType.PRIMARY]
			else -> item.itemImages[ImageType.THUMB] ?: fondo ?: item.itemImages[ImageType.PRIMARY]
		}
		val codigo = if (episodio) "T${item.parentIndexNumber ?: 1}:E${item.indexNumber ?: 1}" else null
		val posicion = item.userData?.playbackPositionTicks ?: 0L
		val duracion = item.runTimeTicks ?: 0L
		val quedan = if (duracion > 0 && posicion > 0) ((duracion - posicion) / TICKS_PER_MINUTE).toInt().coerceAtLeast(1) else null
		val quedanTexto = quedan?.let { if (it >= 60) "${it / 60} h ${it % 60} min restantes" else "$it min restantes" }

		return Titulo(
			clave = tipo?.let { claveSeerr(it, item.tmdb()) } ?: item.id.toString(),
			tipo = tipo,
			tmdb = item.tmdb(),
			nombre = (if (episodio) item.seriesName else item.name) ?: item.name.orEmpty(),
			detalle = when {
				seguir -> listOfNotNull(codigo, quedanTexto).joinToString(", ").replaceFirstChar { it.uppercase() }
				item.type == BaseItemKind.SERIES -> item.childCount?.takeIf { it > 0 }?.let { if (it == 1) "1 temporada" else "$it temporadas" }
				else -> null
			}?.takeIf { it.isNotBlank() } ?: item.productionYear?.toString().orEmpty(),
			resumen = item.overview.orEmpty(),
			imagen = imagen?.getUrl(api, fillWidth = 500),
			fondo = fondo?.getUrl(api, maxWidth = 780),
			afiche = (item.seriesPrimaryImage.takeIf { episodio } ?: item.itemImages[ImageType.PRIMARY])?.getUrl(api, fillWidth = 342),
			logo = (item.itemImages[ImageType.LOGO] ?: item.parentImages[ImageType.LOGO])?.getUrl(api, maxWidth = 400),
			datos = listOfNotNull(
				when {
					episodio || tipo == TipoTitulo.SERIE -> "Serie"
					tipo == TipoTitulo.PELICULA -> "Película"
					else -> null
				},
				item.genres?.firstOrNull()?.let(::generoEnCastellano),
				item.productionYear?.toString(),
				item.childCount?.takeIf { it > 0 && item.type == BaseItemKind.SERIES }?.let { if (it == 1) "1 temporada" else "$it temporadas" },
				item.officialRating?.sinPais(),
			),
			estado = EstadoTitulo.DISPONIBLE,
			progreso = if (seguir && duracion > 0 && posicion > 0) (posicion.toFloat() / duracion).coerceIn(0f, 1f) else null,
			item = item,
			rasgos = rasgosPropios(item, tipo),
			voto = item.communityRating,
			etiqueta = etiquetas[item.id].takeIf { !seguir },
			sobrelinea = when {
				episodio -> listOfNotNull(codigo, item.name).joinToString(" ")
				tipo == TipoTitulo.SERIE -> "Serie"
				tipo == TipoTitulo.PELICULA -> "Película"
				else -> null
			},
		)
	}

	private fun rasgosPropios(item: BaseItemDto, tipo: TipoTitulo?): List<String> {
		if (tipo == null) return emptyList()
		val generos = item.genres.orEmpty().map(::generoEnCastellano).mapNotNull { nombre -> NOMBRES_GENEROS.entries.firstOrNull { it.value.equals(nombre, ignoreCase = true) }?.key }
		return generos.map { "g$it" } + listOfNotNull(item.productionYear?.let { "d${it / 10}" }, "t${tipo.ruta}")
	}

	fun fondoGrande(item: BaseItemDto) = (item.itemBackdropImages.firstOrNull() ?: item.parentBackdropImages.firstOrNull())?.getUrl(api, maxWidth = 1280)

	private fun BaseItemDto.tmdb() = providerIds?.get("Tmdb")?.toIntOrNull()

	private val campos = setOf(
		ItemFields.PROVIDER_IDS,
		ItemFields.GENRES,
		ItemFields.OVERVIEW,
		ItemFields.CHILD_COUNT,
		ItemFields.DATE_CREATED,
		ItemFields.PRODUCTION_LOCATIONS,
		ItemFields.PRIMARY_IMAGE_ASPECT_RATIO,
	)

	private suspend fun cargarBiblioteca(): List<BaseItemDto> {
		val items = withContext(Dispatchers.IO) {
			api.itemsApi.getItems(
				recursive = true,
				includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
				fields = campos,
				sortBy = setOf(ItemSortBy.DATE_CREATED),
				sortOrder = setOf(SortOrder.DESCENDING),
				imageTypeLimit = 1,
				enableTotalRecordCount = false,
			).content.items
		}
		biblioteca = items.mapNotNull { item ->
			val tipo = if (item.type == BaseItemKind.SERIES) TipoTitulo.SERIE else TipoTitulo.PELICULA
			claveSeerr(tipo, item.tmdb())?.let { it to item }
		}.toMap()
		etiquetas = intentar { cargarEtiquetas(items) }.getOrDefault(emptyMap())
		return items
	}

	private suspend fun cargarEtiquetas(items: List<BaseItemDto>): Map<UUID, String> {
		val desde = LocalDateTime.now().minusDays(DIAS_NUEVO)
		val capitulos = withContext(Dispatchers.IO) {
			api.itemsApi.getItems(
				recursive = true,
				includeItemTypes = setOf(BaseItemKind.EPISODE),
				fields = setOf(ItemFields.DATE_CREATED),
				sortBy = setOf(ItemSortBy.DATE_CREATED),
				sortOrder = setOf(SortOrder.DESCENDING),
				isMissing = false,
				enableImages = false,
				enableTotalRecordCount = false,
				limit = MAX_NUEVOS,
			).content.items
		}.filter { it.dateCreated?.isAfter(desde) == true }.groupBy { it.seriesId }
		agregados = capitulos.entries.mapNotNull { (serie, nuevos) -> serie?.let { it to nuevos.maxOf { nuevo -> nuevo.dateCreated.enSegundos() } } }.toMap()
		return items.mapNotNull { item ->
			val nuevos = capitulos[item.id].orEmpty()
			val texto = when {
				item.dateCreated?.isAfter(desde) == true -> if (item.type == BaseItemKind.SERIES) "Serie nueva" else "Recién agregada"
				nuevos.any { it.indexNumber == 1 && (it.parentIndexNumber ?: 0) > 1 } -> "Nueva temporada"
				nuevos.size > 1 -> "Nuevos episodios"
				nuevos.size == 1 -> "Nuevo episodio"
				else -> null
			}
			texto?.let { item.id to it }
		}.toMap()
	}

	/**
	 * The most watched titles of the day.
	 */
	private suspend fun top(tipos: List<TipoTitulo>): List<Titulo> = (1..PAGINAS_TOP)
		.flatMap { resultados("discover/trending?page=$it") }
		.mapNotNull { datos -> TipoTitulo.entries.firstOrNull { it.ruta == datos.texto("mediaType") }?.let { deSeerr(datos, it) } }
		.filter { it.tipo in tipos && it.estado != EstadoTitulo.SIN_ESTRENAR && (it.estado != EstadoTitulo.AGENDADO || esperas.containsKey(it.clave)) && it.clave !in gustos.rechazados }
		.distinctBy { it.clave }
		.filterNot(::oculta)
		.take(CANTIDAD_TOP)
		.mapIndexed { indice, titulo -> titulo.copy(puesto = indice + 1, etiqueta = null) }

	suspend fun recomendados(tipo: TipoTitulo, tmdb: Int): List<Titulo> = resultados("${tipo.ruta}/$tmdb/recommendations?page=1")
		.mapNotNull { deSeerr(it, tipo) }
		.filter { it.clave !in gustos.rechazados && !oculta(it) }
		.let { completar(it) }

	/**
	 * Titles for this profile: similar to what was liked and popular ones of the favorite genres, sorted by how well they match.
	 */
	private suspend fun paraTi(tipos: List<TipoTitulo>, plataformas: Plataformas, ocultos: Set<String>, propios: List<Titulo>): List<Titulo> = coroutineScope {
		algoritmo.preparar(biblioteca) { clave -> seerr(clave.replace(':', '/')) }
		if (!algoritmo.suficiente) return@coroutineScope emptyList()

		val similares = algoritmo.preferidos().take(MAX_SEMILLAS).map { huella ->
			async {
				val tipo = TipoTitulo.entries.firstOrNull { huella.clave.startsWith("${it.ruta}:") } ?: return@async emptyList()
				if (tipo !in tipos) return@async emptyList()
				resultados("${huella.clave.replace(':', '/')}/recommendations?page=1").mapNotNull { deSeerr(it, tipo) }
					.onEach { if (huella.nombre.isNotBlank() && it.clave != huella.clave) algoritmo.recomendadoPor.putIfAbsent(it.clave, huella.nombre) }
			}
		}
		val generos = algoritmo.mejores('g', MAX_GENEROS_TI).mapNotNull { id -> GENEROS.firstOrNull { it.pelicula == id } }.map { genero ->
			async {
				descubrir(tipos, ocultos) { tipo -> genero.consulta(tipo)?.let { "$it&watchProviders=${plataformas.todas}&watchRegion=${plataformas.region}&sortBy=popularity.desc" } }
			}
		}
		val paises = algoritmo.mejores('p', 2).mapNotNull { codigo -> Pais.entries.firstOrNull { it.codigo == codigo } }.filter { TipoTitulo.SERIE in tipos }
			.map { async { porPais(it, 1).orEmpty().take(MAX_FILA) } }

		val azar = kotlin.random.Random(LocalDate.now().toEpochDay() * 31 + vuelta)
		val candidatos = ((similares + generos + paises).awaitAll().flatten() + propios)
			.distinctBy { it.clave }
			.filter { it.clave !in gustos.rechazados && it.estado != EstadoTitulo.SIN_ESTRENAR && it.estado != EstadoTitulo.AGENDADO }
			.filter { it.item?.userData?.played != true && !algoritmo.visto(it.clave) && !oculta(it) }
			.mapNotNull { titulo -> algoritmo.puntaje(titulo)?.let { titulo to it + azar.nextInt(VARIACION) } }
			.sortedByDescending { it.second }
			.map { it.first }

		// Not everything of the same genre, and something different from time to time
		val elegidos = mutableListOf<Titulo>()
		val porGenero = mutableMapOf<String, Int>()
		for (titulo in candidatos) {
			val genero = titulo.rasgos.firstOrNull { it.startsWith("g") }.orEmpty()
			if ((porGenero[genero] ?: 0) >= MAX_POR_GENERO) continue
			porGenero[genero] = (porGenero[genero] ?: 0) + 1
			elegidos += titulo
			if (elegidos.size == MAX_FILA) break
		}
		val distintos = candidatos.filter { it !in elegidos && (it.voto ?: 0f) >= VOTO_DISTINTO }.shuffled(azar).take(2)
		distintos.forEachIndexed { indice, titulo -> elegidos.add(minOf(elegidos.size, 6 + indice * 6), titulo) }
		elegidos.take(MAX_FILA)
	}

	/**
	 * Well known titles to choose from the first time.
	 */
	suspend fun conocidos(): List<Titulo> = coroutineScope {
		val listas = listOf(
			async { TipoTitulo.entries.flatMap { tipo -> resultados("${tipo.descubrir}?page=1&sortBy=vote_count.desc").mapNotNull { deSeerr(it, tipo) }.take(MAX_CONOCIDOS) } },
			async { intentar { porPais(Pais.ESPANIA, 1) }.getOrNull().orEmpty().take(MAX_CONOCIDOS / 2) },
			async { intentar { top(TipoTitulo.entries) }.getOrNull().orEmpty() },
		).awaitAll()
		listas.flatten().distinctBy { it.clave }.filter { it.afiche != null }.map { it.copy(puesto = null, etiqueta = null) }.shuffled().take(MAX_CONOCIDOS * 2)
	}

	private suspend fun ultimosVistos(): List<BaseItemDto> = withContext(Dispatchers.IO) {
		api.itemsApi.getItems(
			recursive = true,
			includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
			filters = setOf(ItemFilter.IS_PLAYED),
			sortBy = setOf(ItemSortBy.DATE_PLAYED),
			sortOrder = setOf(SortOrder.DESCENDING),
			enableImages = false,
			enableTotalRecordCount = false,
			limit = MAX_NUEVOS,
		).content.items
	}

	/**
	 * Rows with recommendations, based on what was liked and watched last.
	 */
	private suspend fun porque(tipos: List<TipoTitulo>): List<Fila> = coroutineScope {
		val vistos = intentar { ultimosVistos() }.getOrDefault(emptyList())
			.mapNotNull { visto -> biblioteca.entries.firstOrNull { it.value.id == (visto.seriesId ?: visto.id) } }
			.distinctBy { it.key }
			.map { Triple("Porque viste", it.key, it.value.name.orEmpty()) }
		val gustados = gustos.gustados.map { Triple("Porque te gustó", it.clave, it.nombre) }
		val elegidos = (vistos.take(MAX_VISTOS) + gustados.take(MAX_GUSTADOS))
			.distinctBy { it.second }
			.filter { (_, clave) -> clave !in gustos.rechazados && tipos.any { clave.startsWith("${it.ruta}:") } }
		elegidos.map { (texto, clave, nombre) ->
			async {
				val tipo = TipoTitulo.entries.first { clave.startsWith("${it.ruta}:") }
				val tmdb = clave.substringAfter(':').toIntOrNull() ?: return@async null
				val titulos = recomendados(tipo, tmdb).let { if (vuelta > 0) it.shuffled() else it }
				Fila("porque-$clave", "$texto $nombre", titulos).takeIf { titulos.size >= MIN_RECOMENDADOS }
			}
		}.awaitAll().filterNotNull()
	}

	/**
	 * It isn't possible to ask for a country, so look for it in the series that are spoken in Spanish.
	 */
	private suspend fun porPais(pais: Pais, pagina: Int, filtro: String? = null): List<Titulo>? = coroutineScope {
		val primera = (pagina - 1) * PAGINAS_PAIS + 1
		val base = "language=es" + filtro?.let { "&$it" }.orEmpty()
		// Recent series first, otherwise most of them are old soap operas
		val series = listOf("&firstAirDateGte=$ESTRENO_PAIS-01-01", "")
			.flatMap { desde -> (primera until primera + PAGINAS_PAIS).map { "discover/tv?page=$it&$base$desde" + if ("sortBy" in base) "" else "&sortBy=popularity.desc" } }
			.map { async { resultados(it) } }
			.awaitAll()
			.flatten()
		if (series.isEmpty()) return@coroutineScope null
		val propias = if (pagina > 1 || filtro != null) emptyList() else biblioteca.values
			.filter { it.type == BaseItemKind.SERIES && it.productionLocations.orEmpty().any { lugar -> pais.lugares.any { it in lugar.lowercase() } } }
			.map { deJellyfin(it) }
		val otras = series
			.filter { serie -> (serie["originCountry"] as? kotlinx.serialization.json.JsonArray).orEmpty().any { pais.codigo in it.toString() } }
			.mapNotNull { deSeerr(it, TipoTitulo.SERIE) }
			.let { if (pagina == 1 && vuelta > 0) it.shuffled() else it }
		completar((propias + otras).distinctBy { it.clave })
	}

	/**
	 * Series that are not in the library yet, in a different order each time.
	 */
	suspend fun adelantos(): List<Titulo> = coroutineScope {
		val series = listOf(TipoTitulo.SERIE)
		listOf(
			async { intentar { top(series) }.getOrNull().orEmpty() },
			async { intentar { descubrir(series, emptySet()) { desde(it, LocalDate.now().minusMonths(MESES_ADELANTOS)) } }.getOrNull().orEmpty() },
			async { intentar { porPais(Pais.ESPANIA, 1) }.getOrNull().orEmpty().take(CANTIDAD_TOP) },
		).awaitAll()
			.flatten()
			.filter { it.tmdb != null && it.item == null && it.resumen.isNotBlank() && it.clave !in gustos.rechazados && !oculta(it) }
			.distinctBy { it.clave }
			.shuffled()
			.sortedByDescending { (algoritmo.puntaje(it) ?: 0) / TRAMO_PUNTAJE }
	}

	private suspend fun rotada(fila: String, tipos: List<TipoTitulo>): List<Titulo> {
		val esPais = Pais.entries.any { fila.endsWith(SEPARADOR + it.clave) }
		val fija = esPais || fila.endsWith(SEPARADOR + TENDENCIAS) || fila.endsWith(SEPARADOR + NOVEDADES)
		val numero = if (fija) 1 else 1 + vuelta % PAGINAS_ROTACION
		val titulos = if (numero > 1) pagina(fila, tipos, numero).orEmpty() else emptyList()
		return if (titulos.size >= MINIMO_CATEGORIA) titulos else pagina(fila, tipos, 1).orEmpty()
	}

	private class FilasPlataforma(val filas: List<Fila>, val momento: Long = System.currentTimeMillis())

	private val filasPlataformas = ConcurrentHashMap<String, FilasPlataforma>()

	fun ultimasPlataforma(plataforma: String, tipos: List<TipoTitulo>) = filasPlataformas["$plataforma$tipos"]?.filas.orEmpty()

	/**
	 * Emits the rows for a single platform, one for each genre.
	 */
	fun filasPlataforma(plataforma: String, tipos: List<TipoTitulo>): Flow<List<Fila>> = flow {
		val clave = "$plataforma$tipos"
		filasPlataformas[clave]?.takeIf { System.currentTimeMillis() - it.momento < VIGENCIA_MS }?.let { return@flow emit(it.filas) }

		val opciones = listOf(TENDENCIAS to "Tendencias", NOVEDADES to "Novedades") +
			(if (TipoTitulo.SERIE in tipos) Pais.entries.map { it.clave to it.titulo } else emptyList()) +
			CATEGORIAS.map { "genero-${it.nombre}" to it.nombre.replaceFirstChar { letra -> letra.uppercase() } }
		coroutineScope {
			val pedidas = opciones.map { (parte, nombre) ->
				val fila = plataforma + SEPARADOR + parte
				async { Fila(fila, nombre, rotada(fila, tipos).distinctBy { it.clave }.take(MAX_FILA), verMas = true) }
			}
			val filas = mutableListOf<Fila>()
			for (pedida in pedidas) {
				val fila = pedida.await()
				if (fila.titulos.size < MINIMO_CATEGORIA) continue
				filas += fila
				emit(filas.toList())
			}
			if (filas.isEmpty()) throw CasaException("No se pudo cargar esta plataforma")
			filasPlataformas[clave] = FilasPlataforma(filas)
		}
	}.flowOn(Dispatchers.Default)

	/**
	 * Three titles from the library that were not watched yet: two that match the profile and another one.
	 */
	suspend fun sorpresas(anteriores: Set<String>): List<Titulo> {
		if (biblioteca.isEmpty()) cargarBiblioteca()
		val todas = biblioteca.filter { (clave, item) -> item.userData?.played != true && clave !in gustos.rechazados && algoritmo.vista(clave) == 0L }.values.map { deJellyfin(it) }
		val nuevas = todas.filter { it.clave !in anteriores }.takeIf { it.size >= SORPRESAS } ?: todas
		val ordenadas = nuevas.shuffled().sortedByDescending { (algoritmo.puntaje(it) ?: 0) / TRAMO_PUNTAJE }
		val afines = ordenadas.take(maxOf(ordenadas.size / 2, SORPRESAS - 1)).shuffled().take(SORPRESAS - 1)
		return (afines + (ordenadas - afines.toSet()).shuffled().take(1)).shuffled()
	}

	/**
	 * What to play for a title of the library.
	 */
	suspend fun video(titulo: Titulo): BaseItemDto? {
		val item = titulo.item ?: return null
		if (item.type != BaseItemKind.SERIES) return item
		return withContext(Dispatchers.IO) {
			api.tvShowsApi.getNextUp(seriesId = item.id, limit = 1).content.items.firstOrNull()
				?: api.tvShowsApi.getEpisodes(seriesId = item.id, isMissing = false, limit = 1).content.items.firstOrNull()
		}
	}

	private suspend fun seguirViendo(): List<Titulo> = coroutineScope {
		val empezados = async(Dispatchers.IO) {
			api.itemsApi.getResumeItems(limit = MAX_FILA, fields = campos, mediaTypes = setOf(MediaType.VIDEO), imageTypeLimit = 1, enableTotalRecordCount = false).content.items
		}
		val siguientes = async(Dispatchers.IO) {
			api.tvShowsApi.getNextUp(limit = MAX_FILA, fields = campos, imageTypeLimit = 1, enableResumable = false).content.items
		}
		val primeros = empezados.await()
		val series = primeros.mapNotNull { it.seriesId }.toSet()
		(primeros + siguientes.await().filter { it.seriesId !in series }).filterNot { gustos.oculto(it) || terminada(it) }.map { item ->
			val nuevo = item.type == BaseItemKind.EPISODE && (item.userData?.playbackPositionTicks ?: 0L) == 0L &&
				item.dateCreated?.isAfter(LocalDateTime.now().minusDays(DIAS_CAPITULO_NUEVO)) == true
			deJellyfin(item, seguir = true).copy(etiqueta = if (nuevo) "Nuevo episodio" else null)
		}
	}

	/**
	 * Videos that were added in the last days, the newest first.
	 */
	suspend fun recienDescargados(): List<BaseItemDto> = withContext(Dispatchers.IO) {
		api.itemsApi.getItems(
			recursive = true,
			includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
			fields = campos,
			sortBy = setOf(ItemSortBy.DATE_CREATED),
			sortOrder = setOf(SortOrder.DESCENDING),
			isMissing = false,
			imageTypeLimit = 1,
			enableTotalRecordCount = false,
			limit = MAX_RECIEN,
		).content.items
	}.filter { it.dateCreated?.isAfter(LocalDateTime.now().minusDays(DIAS_RECIEN)) == true }

	private suspend fun miLista(): List<Titulo> = withContext(Dispatchers.IO) {
		api.itemsApi.getItems(
			recursive = true,
			filters = setOf(ItemFilter.IS_FAVORITE),
			includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
			fields = campos,
			imageTypeLimit = 1,
		).content.items
	}.map { deJellyfin(it) }

	// Series, movies and collections have their own row
	private suspend fun bibliotecas(): List<Titulo> = withContext(Dispatchers.IO) {
		api.userViewsApi.getUserViews().content.items
	}.filter { it.collectionType !in CON_FILA }.map { deJellyfin(it).copy(detalle = "") }

	private suspend fun colecciones(): List<Titulo> = withContext(Dispatchers.IO) {
		api.itemsApi.getItems(
			recursive = true,
			includeItemTypes = setOf(BaseItemKind.BOX_SET),
			fields = campos,
			sortBy = setOf(ItemSortBy.SORT_NAME),
			imageTypeLimit = 1,
		).content.items
	}.filter { (it.childCount ?: 1) > 0 }.map { deJellyfin(it).copy(sobrelinea = "Colección", datos = listOf("Colección")) }

	/**
	 * Titles requested with this app that are not available yet.
	 */
	private suspend fun pedidos(): List<Titulo> = coroutineScope {
		casa.pedidos.map { clave ->
			async {
				val tipo = TipoTitulo.entries.firstOrNull { clave.startsWith("${it.ruta}:") } ?: return@async null
				clave to intentar { deSeerr(seerr("${tipo.ruta}/${clave.substringAfter(':')}"), tipo) }.getOrNull()
			}
		}.awaitAll().filterNotNull()
	}.let { lista ->
		// Without a request in Seerr it was cancelled
		val terminados = setOf(EstadoTitulo.DISPONIBLE, EstadoTitulo.DESCARGABLE)
		val listos = lista.filter { (_, titulo) -> titulo?.estado in terminados }.map { it.first }
		if (listos.isNotEmpty()) casa.pedidos -= listos.toSet()
		lista.mapNotNull { it.second }.filter { it.estado !in terminados }
	}

	// Rows

	/**
	 * Alternate titles that can be played with titles that need to be downloaded.
	 */
	private fun mezclar(propios: List<Titulo>, otros: List<Titulo>): List<Titulo> {
		val (tengo, faltan) = (propios + otros).distinctBy { it.clave }.partition { it.estado == EstadoTitulo.DISPONIBLE }
		return buildList {
			addAll(tengo.take(2))
			val resto = tengo.drop(2)
			for (index in 0 until maxOf(resto.size, faltan.size)) {
				faltan.getOrNull(index)?.let(::add)
				resto.getOrNull(index)?.let(::add)
			}
		}.take(MAX_FILA)
	}

	private suspend fun delAnio(tipo: TipoTitulo, filtro: String) =
		resultados("${tipo.descubrir}?page=1&${filtro.replace(FILTRO_FECHA, "")}&${desde(tipo, LocalDate.now().minusYears(1))}")

	/**
	 * What is being watched now, the new titles count more than the old ones that everybody knows.
	 */
	private suspend fun enTendencia(datos: List<JsonObject>, tipo: TipoTitulo): List<JsonObject> {
		val semana = (1..PAGINAS_TOP).flatMap { resultados("discover/trending?page=$it") }.filter { it.texto("mediaType") == tipo.ruta }.mapNotNull { it.numero("id") }.toSet()
		val hoy = LocalDate.now()
		// The lists are sorted by popularity but don't have its value, so use the position
		return datos.distinctBy { it.numero("id") }.mapIndexed { puesto, dato ->
			val fecha = (dato.texto("firstAirDate") ?: dato.texto("releaseDate"))?.fecha()
			val novedad = when {
				fecha == null || fecha.isAfter(hoy) -> 0.1
				fecha.isAfter(hoy.minusMonths(6)) -> 2.5
				fecha.isAfter(hoy.minusYears(1)) -> 2.0
				fecha.isAfter(hoy.minusYears(2)) -> 1.5
				fecha.isAfter(hoy.minusYears(5)) -> 1.0
				else -> 0.5
			}
			dato to novedad * (if (dato.numero("id") in semana) 2.5 else 1.0) / (1 + puesto / 8.0)
		}.sortedByDescending { it.second }.map { it.first }
	}

	private suspend fun descubrir(tipos: List<TipoTitulo>, excluidos: Set<String>, rotar: Boolean = true, tendencia: Boolean = false, filtro: (TipoTitulo) -> String?): List<Titulo> = coroutineScope {
		val pagina = if (rotar) 1 + vuelta % PAGINAS_ROTACION else 1
		val listas = tipos.map { tipo ->
			async {
				val ruta = filtro(tipo) ?: return@async emptyList()
				var datos = resultados("${tipo.descubrir}?page=$pagina&$ruta")
				if (pagina > 1 && datos.size < MINIMO_CATEGORIA) datos = resultados("${tipo.descubrir}?page=1&$ruta").shuffled()
				if (tendencia) datos = enTendencia(datos + if (pagina == 1) delAnio(tipo, ruta) else emptyList(), tipo)
				datos.mapNotNull { deSeerr(it, tipo) }
			}
		}.awaitAll()
		// Interleave series and movies
		(0 until (listas.maxOfOrNull { it.size } ?: 0))
			.flatMap { index -> listas.mapNotNull { it.getOrNull(index) } }
			.filter { (it.estado == EstadoTitulo.DISPONIBLE || it.clave !in excluidos) && !oculta(it) }
			.distinctBy { it.clave }
	}

	private fun desde(tipo: TipoTitulo, fecha: LocalDate) =
		if (tipo == TipoTitulo.SERIE) "firstAirDateGte=$fecha" else "primaryReleaseDateGte=$fecha"

	/**
	 * Emits the rows of a section, the list grows while more rows are loaded.
	 */
	fun filas(seccion: Seccion): Flow<List<Fila>> = flow {
		val filas = mutableListOf<Fila>()
		val anteriores = ultimas[seccion].orEmpty()

		// Reuse what did not change so the screen does not need to draw it again
		fun conservar(nueva: Fila): Fila {
			val anterior = anteriores.firstOrNull { it.clave == nueva.clave } ?: return nueva
			val conocidos = anterior.titulos.associateBy { it.firma }
			val titulos = nueva.titulos.map { conocidos[it.firma] ?: it }
			val igual = titulos.size == anterior.titulos.size && titulos.indices.all { titulos[it] === anterior.titulos[it] }
			return if (igual && nueva.verMas == anterior.verMas) anterior else nueva.copy(titulos = titulos)
		}

		suspend fun agregar(clave: String, titulo: String, titulos: List<Titulo>, verMas: Boolean = false) {
			val fila = visible(Fila(clave, titulo, titulos.distinctBy { it.clave }, verMas)) ?: return
			filas += conservar(fila.copy(titulos = completar(fila.titulos)))
			emit(filas.toList())
		}

		// Only the progress changes often, the other rows stay the same for a while
		if (anteriores.isNotEmpty() && System.currentTimeMillis() - (cargadas[seccion] ?: 0L) < VIGENCIA_MS) {
			if (anteriores.any { it.clave == "seguir" }) {
				val seguir = conservar(Fila("seguir", "Seguir viendo", seguirViendo().distinctBy { it.clave }))
				val lista = anteriores.map { if (it.clave == "seguir") seguir else it }.filter { it.titulos.isNotEmpty() }
				ultimas[seccion] = lista
				emit(lista)
			} else {
				emit(anteriores)
			}
			return@flow
		}

		val tipos = when (seccion) {
			Seccion.SERIES -> listOf(TipoTitulo.SERIE)
			Seccion.PELICULAS -> listOf(TipoTitulo.PELICULA)
			else -> TipoTitulo.entries
		}
		algoritmo.cargar()
		val items = cargarBiblioteca()
		val propios = items.map { deJellyfin(it) }.filter { it.tipo in tipos }

		if (seccion == Seccion.INICIO || seccion == Seccion.MI_CINE) {
			agregar("seguir", "Seguir viendo", intentar { seguirViendo() }.getOrDefault(emptyList()))
		}
		if (seccion == Seccion.INICIO || seccion == Seccion.MI_CINE) {
			agregar(MI_LISTA, "Mi lista", intentar { miLista() }.getOrDefault(emptyList()))
		}
		// The titles that can be recommended or shown as new
		val sinVer = propios.filterNot(::oculta)
		agregar("recientes", "Agregados recientemente", sinVer.take(MAX_FILA), verMas = sinVer.size > MAX_FILA)

		val conSeerr = casa.conectada.value
		val plataformas = if (conSeerr) intentar { plataformas() }.getOrNull() else null
		val ocultos = if (plataformas != null) excluidos(plataformas) else emptySet()
		val hoy = LocalDate.now()

		if (seccion == Seccion.MI_CINE) {
			if (plataformas != null) {
				val pedidos = pedidos()
				agregar("pedidos", "Solicitudes", pedidos)
			}
			agregar(MIS_SERIES, "Mis series", propios.filter { it.tipo == TipoTitulo.SERIE }.take(MAX_FILA), verMas = true)
			agregar(MIS_PELICULAS, "Mis películas", propios.filter { it.tipo == TipoTitulo.PELICULA }.take(MAX_FILA), verMas = true)
			agregar("colecciones", "Colecciones", intentar { colecciones() }.getOrDefault(emptyList()))
			agregar("bibliotecas", "Otras bibliotecas", intentar { bibliotecas() }.getOrDefault(emptyList()))
		} else {
			if (plataformas != null) {
				val region = "watchRegion=${plataformas.region}&sortBy=popularity.desc"
				agregar("parati", if (compania.actuales.value.isEmpty()) "Recomendados para ti" else "Recomendados para ver con ${compania.nombres}", intentar { paraTi(tipos, plataformas, ocultos, propios) }.getOrDefault(emptyList()))
				agregar(TOP, "Top 10 de hoy", top(tipos))
				agregar("novedades", "Novedades", mezclar(emptyList(), descubrir(tipos, ocultos) { tipo ->
					"watchProviders=${plataformas.todas}&$region&${desde(tipo, hoy.minusMonths(6))}"
				}), verMas = true)
				if (TipoTitulo.SERIE in tipos) for (pais in Pais.entries) agregar(pais.clave, pais.titulo, porPais(pais, 1).orEmpty().filterNot(::oculta).take(MAX_FILA), verMas = true)
				for (fila in porque(tipos)) agregar(fila.clave, fila.titulo, fila.titulos)
				for (plataforma in plataformas.lista) {
					agregar(plataforma.clave, "En ${plataforma.nombre}", mezclar(emptyList(), descubrir(tipos, ocultos, tendencia = true) { tipo ->
						when {
							plataforma.id != null -> "watchProviders=${plataforma.id}&$region&${desde(tipo, hoy.minusYears(3))}"
							tipo == TipoTitulo.SERIE -> "network=${plataforma.red}&sortBy=popularity.desc&${desde(tipo, hoy.minusYears(6))}"
							else -> null
						}
					}), verMas = true)
				}
				agregar("netflix-afuera", "En Netflix de otros países", intentar { netflixDeAfuera(tipos, plataformas.region) }.getOrDefault(emptyList()))
				if (TipoTitulo.SERIE in tipos) {
					val proximas = plataformas.lista.mapNotNull { it.red }.flatMap { red ->
						descubrir(listOf(TipoTitulo.SERIE), ocultos, rotar = false) { "network=$red&firstAirDateGte=${hoy.plusDays(1)}&sortBy=popularity.desc" }
					}
					agregar("proximamente", "Próximamente", proximas.filter {
						it.estado == EstadoTitulo.SIN_ESTRENAR || it.estado == EstadoTitulo.AGENDADO
					})
				}
			}

			// The favorite genres first, the others keep their order
			val afinidad = algoritmo.afinidad?.takeIf { it.suficiente }
			val categorias = if (afinidad == null) CATEGORIAS else CATEGORIAS.sortedByDescending { genero ->
				if (genero.filtro.isNotEmpty()) 0 else (afinidad.peso("g${genero.pelicula?.substringBefore(Y)}") * 10).toInt()
			}
			for (genero in categorias) {
				val mios = sinVer.filter { titulo ->
					titulo.item?.genres.orEmpty().any { nombre -> genero.palabras.any { nombre.contains(it, ignoreCase = true) } }
				}
				val otros = if (plataformas == null) emptyList() else descubrir(tipos, ocultos) { tipo ->
					genero.consulta(tipo)?.let { "$it&watchProviders=${plataformas.todas}&watchRegion=${plataformas.region}&sortBy=popularity.desc" }
				}
				val prefijo = when (seccion) {
					Seccion.SERIES -> "Series: "
					Seccion.PELICULAS -> "Películas: "
					else -> ""
				}
				val titulos = mezclar(if (vuelta > 0) mios.shuffled() else mios, otros)
				if (genero !in GENEROS && titulos.size < MINIMO_CATEGORIA) continue
				agregar("genero-${genero.nombre}", (prefijo + genero.nombre).replaceFirstChar { it.uppercase() }, titulos, verMas = plataformas != null)
			}
		}

		// Something could have been marked while it was loaded
		ultimas[seccion] = filas.mapNotNull(::visible)
		if (!conSeerr || plataformas != null) cargadas[seccion] = System.currentTimeMillis()
	}.flowOn(Dispatchers.Default)

	val generos = GENEROS.map { it.nombre }

	/**
	 * Titles shown before searching.
	 */
	fun recomendaciones(): List<Titulo> = ultimas(Seccion.INICIO)
		.filter { it.clave != "seguir" && it.clave != "proximamente" }
		.map { it.titulos.take(6) }
		.let { filas -> (0 until 6).flatMap { index -> filas.mapNotNull { it.getOrNull(index) } } }
		.distinctBy { it.clave }
		.take(MAX_FILA)

	/**
	 * The titles for a row that were not seen yet. Returns null when there are no more pages.
	 */
	suspend fun pagina(fila: String, tipos: List<TipoTitulo>, pagina: Int): List<Titulo>? {
		algoritmo.cargar()
		return paginaCompleta(fila, tipos, pagina)?.let { visibles(fila, it) }
	}

	/**
	 * All titles for a row, 20 for each type and page.
	 */
	private suspend fun paginaCompleta(fila: String, tipos: List<TipoTitulo>, pagina: Int): List<Titulo>? = withContext(Dispatchers.Default) {
		if (biblioteca.isEmpty()) cargarBiblioteca()

		if (fila == "recientes") {
			if (pagina > 1) return@withContext null
			return@withContext cargarBiblioteca().map { deJellyfin(it) }.filter { it.tipo in tipos }
		}

		if (fila == MIS_SERIES || fila == MIS_PELICULAS) {
			if (pagina > 1) return@withContext null
			val tipo = if (fila == MIS_SERIES) TipoTitulo.SERIE else TipoTitulo.PELICULA
			return@withContext cargarBiblioteca().sortedBy { (it.sortName ?: it.name).orEmpty().lowercase() }.map { deJellyfin(it) }.filter { it.tipo == tipo }
		}

		Pais.entries.firstOrNull { it.clave == fila }?.let { return@withContext if (TipoTitulo.SERIE in tipos) porPais(it, pagina) else null }

		val plataformas = plataformas()
		val region = "watchRegion=${plataformas.region}&sortBy=popularity.desc"
		// A platform can be followed by a genre
		val origen = fila.substringBefore(SEPARADOR)
		val parte = fila.substringAfter(SEPARADOR, "")
		Pais.entries.firstOrNull { it.clave == parte }?.let { pais ->
			val filtro = if (origen.startsWith("plataforma-")) "watchProviders=${origen.substringAfter('-')}&$region" else "network=${origen.substringAfter('-')}"
			return@withContext if (TipoTitulo.SERIE in tipos) porPais(pais, pagina, filtro) else null
		}
		val genero = CATEGORIAS.firstOrNull { "genero-${it.nombre}" == parte.ifEmpty { fila } }
		val propios = if (genero == null || parte.isNotEmpty() || pagina > 1) emptyList() else biblioteca.values.filter { item ->
			item.genres.orEmpty().any { nombre -> genero.palabras.any { nombre.contains(it, ignoreCase = true) } }
		}.map { deJellyfin(it) }.filter { it.tipo in tipos }

		val listas = coroutineScope {
			tipos.map { tipo ->
				async {
					val filtro = when {
						fila == "novedades" -> "watchProviders=${plataformas.todas}&$region&${desde(tipo, LocalDate.now().minusMonths(6))}"
						origen.startsWith("red-") || origen.startsWith("plataforma-") -> {
							val base = if (origen.startsWith("plataforma-")) "watchProviders=${origen.substringAfter('-')}&$region"
							else "network=${origen.substringAfter('-')}&sortBy=popularity.desc".takeIf { tipo == TipoTitulo.SERIE }
							when {
								base == null -> null
								genero != null -> genero.consulta(tipo)?.let { "$it&$base" }
								parte == "novedades" -> "$base&${desde(tipo, LocalDate.now().minusMonths(MESES_NOVEDADES))}"
								else -> base
							}
						}
						genero != null -> genero.consulta(tipo)
							?.let { "$it&watchProviders=${plataformas.todas}&$region" }
						else -> null
					} ?: return@async emptyList()
					val datos = resultados("${tipo.descubrir}?page=$pagina&$filtro")
					val ordenados = when {
						pagina > 1 || !(origen.startsWith("red-") || origen.startsWith("plataforma-")) -> datos
						// The newest first
						parte == NOVEDADES -> datos.sortedByDescending { it.texto("firstAirDate") ?: it.texto("releaseDate") }
						// Only the main row asks for more, there are too many genres
						else -> enTendencia(datos + if (genero == null) delAnio(tipo, filtro) else emptyList(), tipo)
					}
					ordenados.mapNotNull { deSeerr(it, tipo) }
				}
			}.awaitAll()
		}
		if (listas.all { it.isEmpty() } && propios.isEmpty()) return@withContext null
		propios + completar((0 until listas.maxOf { it.size }).flatMap { index -> listas.mapNotNull { it.getOrNull(index) } })
	}

	/**
	 * All titles of a library in a single page.
	 */
	suspend fun biblioteca(id: String, recientes: Boolean, sinVer: Boolean, pagina: Int): List<Titulo>? {
		if (pagina > 1) return null
		return withContext(Dispatchers.IO) {
			api.itemsApi.getItems(
				parentId = UUID.fromString(id),
				recursive = true,
				includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
				isPlayed = false.takeIf { sinVer },
				fields = campos,
				sortBy = setOf(if (recientes) ItemSortBy.DATE_CREATED else ItemSortBy.SORT_NAME),
				sortOrder = setOf(if (recientes) SortOrder.DESCENDING else SortOrder.ASCENDING),
				imageTypeLimit = 1,
				enableTotalRecordCount = false,
			).content.items.map { deJellyfin(it) }.filter { !sinVer || !estaVista(it) }
		}
	}

	// The platforms (watch providers and networks) of a title
	private val lugares = ConcurrentHashMap<String, Set<String>>()

	private suspend fun lugares(tipo: TipoTitulo, tmdb: Int): Set<String> = lugares["${tipo.ruta}:$tmdb"] ?: intentar {
		val datos = seerr("${tipo.ruta}/$tmdb")
		fun ids(clave: String, prefijo: String) = (datos[clave] as? kotlinx.serialization.json.JsonArray).orEmpty().map { "$prefijo-$it" }
		(ids("plataformas", "plataforma") + ids("redes", "red")).toSet()
	}.getOrNull()?.also { lugares["${tipo.ruta}:$tmdb"] = it }.orEmpty()

	private fun String.simple() = java.text.Normalizer.normalize(lowercase(), java.text.Normalizer.Form.NFD).filter { it.isLetterOrDigit() }

	/**
	 * Search only the titles that belong to a row: a platform, a genre, a country or a library.
	 */
	suspend fun buscarEn(fila: String, texto: String): List<Titulo> = withContext(Dispatchers.Default) {
		if (biblioteca.isEmpty()) intentar { cargarBiblioteca() }
		val buscado = texto.simple()
		val origen = fila.substringBefore(SEPARADOR)
		val parte = fila.substringAfter(SEPARADOR, "").ifEmpty { fila }
		val plataforma = origen.takeIf { it.startsWith("plataforma-") || it.startsWith("red-") }
		val genero = CATEGORIAS.firstOrNull { "genero-${it.nombre}" == parte }
		val pais = Pais.entries.firstOrNull { it.clave == parte }
		// Keywords are not part of the results, those rows can only be searched by going through their pages
		val conBuscador = plataforma != null && parte.let { it == fila || it == "todo" } || pais != null || genero != null && genero.filtro.isEmpty()

		val encontrados = async {
			if (!conBuscador || !casa.conectada.value) return@async emptyList()
			val consulta = URLEncoder.encode(texto, "UTF-8").replace("+", "%20")
			(1..2).map { pagina -> async { resultados("search?page=$pagina&query=$consulta") } }.awaitAll().flatten().mapNotNull { datos ->
				val tipo = TipoTitulo.entries.firstOrNull { it.ruta == datos.texto("mediaType") } ?: return@mapNotNull null
				if (pais != null && (datos["originCountry"] as? kotlinx.serialization.json.JsonArray).orEmpty().none { pais.codigo in it.toString() }) return@mapNotNull null
				if (genero != null) {
					val pedidos = (if (tipo == TipoTitulo.SERIE) genero.serie else genero.pelicula)?.split(Y) ?: return@mapNotNull null
					val propios = (datos["genreIds"] as? kotlinx.serialization.json.JsonArray).orEmpty().map { it.toString() }
					if (!propios.containsAll(pedidos)) return@mapNotNull null
				}
				deSeerr(datos, tipo)?.let { Triple(it, tipo, datos.numero("id") ?: return@mapNotNull null) }
			}.let { lista ->
				if (plataforma == null) lista.map { it.first }
				else lista.take(MAX_CONSULTAS).map { (titulo, tipo, id) -> async { titulo.takeIf { plataforma in lugares(tipo, id) } } }.awaitAll().filterNotNull()
			}.let { completar(it) }
		}
		val recorridos = async {
			(1..if (conBuscador) PAGINAS_BUSQUEDA else PAGINAS_BUSQUEDA_SOLA).map { pagina ->
				async {
					intentar {
						if (fila.startsWith(BIBLIOTECA)) biblioteca(fila.removePrefix(BIBLIOTECA), recientes = false, sinVer = false, pagina = pagina)
						else paginaCompleta(fila, TipoTitulo.entries, pagina)
					}.getOrNull().orEmpty()
				}
			}.awaitAll().flatten().filter { buscado in it.nombre.simple() }
		}
		(recorridos.await() + encontrados.await()).distinctBy { it.clave }
	}

	suspend fun buscar(texto: String): List<Titulo> = withContext(Dispatchers.Default) {
		if (biblioteca.isEmpty()) intentar { cargarBiblioteca() }
		val mios = async(Dispatchers.IO) {
			intentar {
				api.itemsApi.getItems(
					searchTerm = texto,
					recursive = true,
					includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
					fields = campos,
					limit = MAX_FILA,
					imageTypeLimit = 1,
				).content.items.map { deJellyfin(it) }
			}.getOrDefault(emptyList())
		}
		val otros = async {
			if (!casa.conectada.value) return@async emptyList()
			val consulta = URLEncoder.encode(texto, "UTF-8").replace("+", "%20")
			resultados("search?page=1&query=$consulta").mapNotNull { datos ->
				when (datos.texto("mediaType")) {
					"tv" -> deSeerr(datos, TipoTitulo.SERIE)
					"movie" -> deSeerr(datos, TipoTitulo.PELICULA)
					else -> null
				}
			}.let { completar(it) }
		}
		(mios.await() + otros.await()).distinctBy { it.clave }
	}
}
