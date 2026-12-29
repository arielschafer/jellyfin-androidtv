package org.jellyfin.androidtv.casa

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.apiclient.Response
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.MediaStreamType
import java.time.LocalDate
import java.util.UUID

private const val SEASON_AVAILABLE = 5
private const val SEASON_PENDING = 2
private const val SEASON_PARTIAL = 4
private const val TICKS_PER_MINUTE = 600_000_000L

private const val ANCHO_4K = 3000

/**
 * Whether it is known that the video has less quality than 4K.
 */
fun BaseItemDto.sin4K(): Boolean {
	val ancho = width ?: mediaSources?.firstOrNull()?.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO }?.width ?: return false
	return ancho in 1 until ANCHO_4K
}

/**
 * A file that is being downloaded, one for each episode.
 */
data class Descarga(val temporada: Int?, val episodio: Int?, val progreso: Float, val faltan: Int?) {
	val texto get() = when {
		progreso <= 0f && faltan == null -> "En cola para descargar"
		progreso >= 1f -> "Descarga completa · Preparando para reproducir…"
		faltan == null -> "Descargando, ${(progreso * 100).toInt()}%"
		faltan == 0 -> "Descargando, ${(progreso * 100).toInt()}%, menos de 1 min restante"
		faltan >= 60 -> "Descargando, ${(progreso * 100).toInt()}%, ${faltan / 60} h ${faltan % 60} min restantes"
		faltan == 1 -> "Descargando, ${(progreso * 100).toInt()}%, 1 min restante"
		else -> "Descargando, ${(progreso * 100).toInt()}%, $faltan min restantes"
	}
}

/**
 * Parses the format of Sonarr and Radarr: "[days.]hours:minutes:seconds".
 */
internal fun minutosRestantes(tiempo: String?): Int? {
	val partes = tiempo?.split(':')?.takeIf { it.size == 3 } ?: return null
	val dias = if ('.' in partes[0]) partes[0].substringBefore('.').toIntOrNull() ?: return null else 0
	val horas = partes[0].substringAfter('.').toIntOrNull() ?: return null
	return (dias * 24 + horas) * 60 + (partes[1].toIntOrNull() ?: return null)
}

fun descargas(datos: JsonObject?): List<Descarga> = datos?.objeto("mediaInfo")?.lista("downloadStatus").orEmpty().map(::descarga)

private fun descarga(bajada: JsonObject): Descarga {
	val total = bajada.texto("size")?.toDoubleOrNull() ?: 0.0
	val falta = bajada.texto("sizeLeft")?.toDoubleOrNull() ?: total
	val episodio = bajada.objeto("episode")
	return Descarga(
		temporada = episodio?.numero("seasonNumber"),
		episodio = episodio?.numero("episodeNumber"),
		progreso = if (total > 0) (1.0 - falta / total).toFloat().coerceIn(0f, 1f) else 0f,
		faltan = minutosRestantes(bajada.texto("timeLeft")),
	)
}

data class Trailer(val clave: String, val nombre: String)

data class Temporada(
	val numero: Int,
	val capitulos: Int,
	val propios: List<BaseItemDto>,
	val fecha: LocalDate?,
	val estado: Int,
) {
	val nombre get() = if (numero == 0) "Especiales" else "Temporada $numero"
	val disponible get() = propios.isNotEmpty() || estado == SEASON_AVAILABLE || estado == SEASON_PARTIAL
	val pedida get() = estado in SEASON_PENDING until SEASON_PARTIAL
	val sinEstrenar get() = propios.isEmpty() && (fecha == null || fecha.isAfter(LocalDate.now()))
}

data class Capitulo(
	val numero: Int,
	val nombre: String,
	val resumen: String,
	val minutos: Int?,
	val imagen: String?,
	val item: BaseItemDto?,
	val fecha: LocalDate?,
) {
	val sinEstrenar get() = item == null && (fecha == null || fecha.isAfter(LocalDate.now()))
	val visto get() = item?.userData?.played == true
	val progreso get() = item?.avance()
}

/**
 * Everything to show for a series or movie. The item is only set when it is in the library.
 */
data class Ficha(
	val tipo: TipoTitulo,
	val tmdb: Int?,
	val titulo: Titulo,
	val item: BaseItemDto?,
	val siguiente: BaseItemDto?,
	val temporadas: List<Temporada>,
	val trailers: List<Trailer>,
	val fondo: String?,
	val datos: JsonObject?,
	val descargas: List<Descarga> = emptyList(),
	val buscando: Set<Pair<Int, Int>> = emptySet(),
) {
	/**
	 * Something can change soon, so the information should be loaded again.
	 */
	val enCamino get() = descargas.isNotEmpty() || titulo.estado == EstadoTitulo.PEDIDO || temporadas.any { it.pedida && !it.sinEstrenar }
}

fun BaseItemDto.avance(): Float? {
	val posicion = userData?.playbackPositionTicks ?: 0L
	val duracion = runTimeTicks ?: 0L
	return if (posicion > 0 && duracion > 0) (posicion.toFloat() / duracion).coerceIn(0f, 1f) else null
}

/**
 * Loads the details of a title, combining Jellyfin and Seerr.
 */
class Fichas(
	private val api: ApiClient,
	private val catalogo: Catalogo,
	private val casa: CasaApi,
	private val playbackHelper: PlaybackHelper,
	private val playbackLauncher: PlaybackLauncher,
) {
	@Volatile
	private var ultima: Pair<String, Ficha>? = null
	@Volatile
	private var estadoSonarr: Pair<String, JsonObject>? = null

	fun olvidar() {
		ultima = null
	}

	private fun clave(tipo: TipoTitulo, tmdb: Int?, item: UUID?) = "$tipo/${item ?: tmdb}"

	fun ultima(tipo: TipoTitulo, tmdb: Int?, item: UUID?) = ultima?.takeIf { it.first == clave(tipo, tmdb, item) }?.second

	private suspend fun item(id: UUID) = withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = id).content }

	private suspend fun capitulos(serie: UUID) = withContext(Dispatchers.IO) {
		api.tvShowsApi.getEpisodes(
			seriesId = serie,
			isMissing = false,
			fields = setOf(ItemFields.OVERVIEW, ItemFields.WIDTH),
			imageTypeLimit = 1,
		).content.items
	}

	private fun temporadas(propios: List<BaseItemDto>, datos: JsonObject?): List<Temporada> {
		val media = datos?.objeto("mediaInfo")
		val estados = media?.lista("seasons").orEmpty().associate { it.numero("seasonNumber") to (it.numero("status") ?: 0) }
		val pedidas = media?.lista("requests").orEmpty().flatMap { it.lista("seasons") }.mapNotNull { it.numero("seasonNumber") }.toSet()
		val seerr = datos?.lista("seasons").orEmpty().associateBy { it.numero("seasonNumber") }
		val jellyfin = propios.groupBy { it.parentIndexNumber ?: 1 }
		return (jellyfin.keys + seerr.keys.filterNotNull().filter { it > 0 }).distinct().sortedBy { if (it == 0) Int.MAX_VALUE else it }.map { numero ->
			val temporada = seerr[numero]
			val capitulos = jellyfin[numero].orEmpty()
			val estado = estados[numero] ?: 0
			Temporada(
				numero = numero,
				capitulos = maxOf(temporada?.numero("episodeCount") ?: 0, capitulos.size),
				propios = capitulos,
				fecha = temporada?.texto("airDate")?.fecha(),
				estado = if (estado < SEASON_PENDING && numero in pedidas) SEASON_PENDING else estado,
			)
		}
	}

	fun cargar(tipo: TipoTitulo, tmdb: Int?, itemId: UUID?): Flow<Ficha> = flow {
		val clave = clave(tipo, tmdb, itemId)
		var sonarr = estadoSonarr?.takeIf { it.first == clave }?.second

		suspend fun armar(item: BaseItemDto?, capitulos: List<BaseItemDto>, datos: JsonObject?, siguiente: BaseItemDto?) {
			val titulo = when {
				item != null -> catalogo.deJellyfin(item)
				datos != null -> catalogo.deSeerr(datos, tipo)
				else -> null
			} ?: throw CasaException("No se encontró este título")
			val castellano = datos?.castellano()?.takeIf { item != null }
			val fondo = if (item != null) catalogo.fondoGrande(item) else null
			val ficha = Ficha(
				tipo = tipo,
				tmdb = tmdb ?: titulo.tmdb,
				titulo = if (castellano != null) titulo.copy(nombre = castellano.nombre, resumen = castellano.resumen) else titulo,
				item = item,
				siguiente = siguiente,
				temporadas = if (tipo == TipoTitulo.SERIE) temporadas(capitulos, datos) else emptyList(),
				trailers = datos?.lista("videos").orEmpty().mapNotNull { video ->
					Trailer(video.texto("clave") ?: return@mapNotNull null, video.texto("nombre") ?: "Tráiler")
				},
				fondo = fondo ?: datos?.texto("backdropPath")?.let { "https://image.tmdb.org/t/p/w1280$it" },
				datos = datos,
				descargas = (sonarr?.lista("bajadas").orEmpty().map(::descarga) + descargas(datos)).distinctBy { it.temporada to it.episodio },
				buscando = sonarr?.lista("buscando").orEmpty().mapNotNull { capitulo ->
					(capitulo.numero("temporada") ?: return@mapNotNull null) to (capitulo.numero("episodio") ?: return@mapNotNull null)
				}.toSet(),
			)
			ultima = clave to ficha
			emit(ficha)
		}

		var id = itemId
		var datos = ultima(tipo, tmdb, itemId)?.datos
		if (id == null && tmdb != null) {
			val nuevos = catalogo.seerr("${tipo.ruta}/$tmdb")
			datos = nuevos
			id = catalogo.deSeerr(nuevos, tipo)?.item?.id
		}
		if (id == null) {
			armar(null, emptyList(), datos, null)
			if (tipo == TipoTitulo.SERIE && tmdb != null) {
				sonarr = intentar { catalogo.estadoCapitulos(tmdb) }.getOrNull()?.also { estadoSonarr = clave to it }
				armar(null, emptyList(), datos, null)
			}
			return@flow
		}

		val (item, capitulos) = coroutineScope {
			val item = async { item(id) }
			val capitulos = async { if (tipo == TipoTitulo.SERIE) capitulos(id) else emptyList() }
			item.await() to capitulos.await()
		}
		// The complete item is required to know its streams
		val siguiente = if (tipo == TipoTitulo.SERIE) proximoCapitulo(capitulos)?.let { item(it.id) } else item
		armar(item, capitulos, datos, siguiente)

		val numero = tmdb ?: item.providerIds?.get("Tmdb")?.toIntOrNull()
		if (itemId != null && numero != null && casa.conectada.value) {
			val nuevos = intentar { catalogo.seerr("${tipo.ruta}/$numero") }.getOrNull()
			if (nuevos != null) armar(item, capitulos, nuevos, siguiente)
			if (nuevos != null && tipo == TipoTitulo.SERIE) {
				sonarr = intentar { catalogo.estadoCapitulos(numero) }.getOrNull()?.also { estadoSonarr = clave to it }
				armar(item, capitulos, nuevos, siguiente)
			}
			if (nuevos != null && tipo == TipoTitulo.SERIE && siguiente != null) {
				val texto = intentar { catalogo.seerr("tv/$numero/season/${siguiente.parentIndexNumber ?: 1}") }.getOrNull()
					?.lista("episodes")
					?.firstOrNull { it.numero("episodeNumber") == siguiente.indexNumber }
					?.castellano()
				if (texto != null) armar(item, capitulos, nuevos, siguiente.copy(name = texto.nombre, overview = texto.resumen))
			}
		}
	}.flowOn(Dispatchers.Default)

	/**
	 * All episodes of a season, including those that are not in the library.
	 */
	suspend fun capitulos(ficha: Ficha, temporada: Temporada): List<Capitulo> = withContext(Dispatchers.Default) {
		val seerr = if (ficha.tmdb == null || !casa.conectada.value || temporada.numero == 0) emptyList()
		else intentar { catalogo.seerr("tv/${ficha.tmdb}/season/${temporada.numero}").lista("episodes") }.getOrDefault(emptyList())
		combinar(temporada, seerr)
	}

	fun capitulosPropios(temporada: Temporada) = combinar(temporada, emptyList())

	private fun combinar(temporada: Temporada, seerr: List<JsonObject>): List<Capitulo> {
		val castellano = seerr.associate { it.numero("episodeNumber") to it.castellano() }
		val propios = temporada.propios.map { item ->
			val texto = castellano[item.indexNumber]
			Capitulo(
				numero = item.indexNumber ?: 0,
				nombre = texto?.nombre ?: item.name.orEmpty(),
				resumen = texto?.resumen ?: item.overview.orEmpty(),
				minutos = item.runTimeTicks?.let { (it / TICKS_PER_MINUTE).toInt() }?.takeIf { it > 0 },
				imagen = item.itemImages[ImageType.PRIMARY]?.getUrl(api, fillWidth = 430),
				item = item,
				fecha = null,
			)
		}
		// A file can contain more than one episode
		val tengo = temporada.propios.flatMap { item ->
			val numero = item.indexNumber ?: return@flatMap emptyList()
			numero..(item.indexNumberEnd ?: numero)
		}.toSet()
		val otros = seerr.mapNotNull { datos ->
			val numero = datos.numero("episodeNumber")?.takeIf { it !in tengo } ?: return@mapNotNull null
			Capitulo(
				numero = numero,
				nombre = datos.texto("name") ?: "Episodio $numero",
				resumen = datos.texto("overview").orEmpty(),
				minutos = null,
				imagen = datos.texto("stillPath")?.let { "https://image.tmdb.org/t/p/w300/${it.substringAfterLast('/')}" },
				item = null,
				fecha = datos.texto("airDate")?.fecha(),
			)
		}
		return (propios + otros).sortedBy { it.numero }
	}

	fun reproducir(context: Context, item: BaseItemDto) = playbackHelper.retrieveAndPlay(item.id, false, context)

	fun reproducirDesdeElInicio(context: Context, item: BaseItemDto) = playbackHelper.getItemsToPlay(
		context,
		item,
		item.type == BaseItemKind.MOVIE,
		false,
		object : Response<List<BaseItemDto>>() {
			override fun onResponse(response: List<BaseItemDto>) = playbackLauncher.launch(context, response, 0)
		},
	)
}

/**
 * The episode to continue with: the one that was left halfway last, or the first one after the last watched episode. An
 * episode that was closed right after it started only counts when there is nothing else, and it is never skipped.
 */
internal fun proximoCapitulo(todos: List<BaseItemDto>): BaseItemDto? {
	val capitulos = todos.filter { it.parentIndexNumber != 0 }.ifEmpty { todos }
	fun List<BaseItemDto>.ultimo() = filter { it.userData?.lastPlayedDate != null }.maxByOrNull { requireNotNull(it.userData?.lastPlayedDate) }
	val ultimo = capitulos.filter { it.userData?.played == true || it.avance() != null }.ultimo()
		?: return capitulos.ultimo() ?: capitulos.firstOrNull { it.userData?.played != true } ?: capitulos.firstOrNull()
	if (ultimo.avance() != null) return ultimo
	return capitulos.dropWhile { it.id != ultimo.id }.drop(1).firstOrNull { it.userData?.played != true }
		?: capitulos.filter { it.avance() != null }.ultimo()
		?: capitulos.firstOrNull { it.userData?.played != true }
		?: capitulos.firstOrNull()
}
