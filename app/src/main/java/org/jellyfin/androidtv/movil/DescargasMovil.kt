package org.jellyfin.androidtv.movil

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.StatFs
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.casa.BuscadorSubtitulos
import org.jellyfin.androidtv.casa.CasaApi
import org.jellyfin.androidtv.casa.SubtituloInicial
import org.jellyfin.androidtv.casa.VideoConSubtitulos
import org.jellyfin.androidtv.casa.conIdiomas
import org.jellyfin.androidtv.casa.esEspanol
import org.jellyfin.androidtv.casa.intentar
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.apiclient.parentBackdropImages
import org.jellyfin.androidtv.util.apiclient.seriesPrimaryImage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.dynamicHlsApi
import org.jellyfin.sdk.api.client.extensions.hlsSegmentApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import timber.log.Timber

private const val TICKS_MS = 10_000L
private const val TICKS_SEGUNDO = 10_000_000L
private const val AUDIO_BITS = 160_000
private const val VISTO = 0.93f
private const val REFRESCO = 1_000L
private const val SEGMENTO = 6
private const val PARALELAS = 2
private const val REINTENTOS = 12
private const val ESPERA_CONEXION = 15_000
// The server starts to convert a part of the video when it is requested
private const val ESPERA_LECTURA = 180_000
private const val RESERVA = 500L * 1024 * 1024

/**
 * The quality of what is stored in the phone. The server converts the video, except for the original one.
 */
enum class CalidadMovil(val texto: String, val detalle: String, val ancho: Int, val bits: Int) {
	ESTANDAR("Estándar", "720p, recomendada para el celular", 1280, 1_800_000),
	ALTA("Alta", "1080p, para tablets o ver en la tele", 1920, 4_500_000),
	AHORRO("Ahorro de espacio", "480p, ocupa lo mínimo", 854, 800_000),
	ORIGINAL("Original", "Sin comprimir, como está en el servidor", 0, 0),
}

@Serializable
data class Descargado(
	val id: String,
	val usuario: String,
	val nombre: String,
	val serie: String? = null,
	val serieId: String? = null,
	val temporada: Int? = null,
	val episodio: Int? = null,
	val resumen: String = "",
	val duracion: Long = 0,
	val calidad: CalidadMovil = CalidadMovil.ESTANDAR,
	val estimado: Long = 0,
	val fuente: String? = null,
	val sesion: String = "",
	val fecha: Long = 0,
	val posicion: Long = 0,
	val visto: Boolean = false,
	val sincronizado: Boolean = true,
	val subtitulo: String? = null,
) {
	val codigo get() = if (temporada != null && episodio != null) "T$temporada:E$episodio" else null
	val avance get() = if (duracion > 0 && posicion > 0) (posicion.toFloat() / duracion).coerceIn(0f, 1f) else 0f
}

enum class Paso { EN_COLA, DESCARGANDO, ESPERANDO_WIFI, EN_PAUSA, LISTO, CON_ERROR }

data class EstadoDescarga(val paso: Paso, val avance: Float, val bytes: Long)

data class OpcionDescarga(val calidad: CalidadMovil, val bytes: Long)

private class VideoQueSeDescarga(override val item: BaseItemDto, override val fuente: MediaSourceInfo) : VideoConSubtitulos {
	override val subtitulo = -1
	var encontrado: MediaStream? = null
	override fun usar(stream: MediaStream) {
		encontrado = stream
	}
}

@OptIn(UnstableApi::class)
class DescargasMovil(
	private val context: Context,
	private val api: ApiClient,
	private val sesiones: SessionRepository,
	private val casa: CasaApi,
) {
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
	private val preferencias = context.getSharedPreferences("movil", Context.MODE_PRIVATE)
	private val carpeta = File(context.filesDir, "descargas")
	private val archivo = File(carpeta, "lista.json")
	private val json = Json { ignoreUnknownKeys = true }
	private val escritura = Mutex()
	private val sincronizacion = Mutex()

	private val _lista = MutableStateFlow(leer())
	val lista = _lista.asStateFlow()

	private val _estados = MutableStateFlow<Map<String, EstadoDescarga>>(emptyMap())
	val estados = _estados.asStateFlow()

	var soloWifi: Boolean
		get() = preferencias.getBoolean("solo_wifi", true)
		set(value) {
			preferencias.edit { putBoolean("solo_wifi", value) }
			manager.requirements = requisitos()
			seguir()
		}

	/**
	 * Removes an episode after it was watched and downloads the next one.
	 */
	var automaticas: Boolean
		get() = preferencias.getBoolean("automaticas", true)
		set(value) = preferencias.edit { putBoolean("automaticas", value) }

	var ultimaCalidad: CalidadMovil
		get() = CalidadMovil.entries.firstOrNull { it.name == preferencias.getString("calidad", null) } ?: CalidadMovil.ESTANDAR
		set(value) = preferencias.edit { putString("calidad", value.name) }

	private fun requisitos() = Requirements(if (soloWifi) Requirements.NETWORK_UNMETERED else Requirements.NETWORK)

	// Video storage

	private val base by lazy { StandaloneDatabaseProvider(context) }
	private val cache by lazy { SimpleCache(File(context.getExternalFilesDir(null) ?: context.filesDir, "videos"), NoOpCacheEvictor(), base) }

	fun autorizacion() = AuthorizationHeaderBuilder.buildHeader(
		api.clientInfo.name,
		api.clientInfo.version,
		api.deviceInfo.id,
		api.deviceInfo.name,
		api.accessToken,
	)

	/**
	 * The token isn't part of the stored addresses, it changes with the profile.
	 */
	fun desdeServidor() = ResolvingDataSource.Factory(
		DefaultHttpDataSource.Factory().setConnectTimeoutMs(ESPERA_CONEXION).setReadTimeoutMs(ESPERA_LECTURA)
	) { pedido -> pedido.withAdditionalHeaders(mapOf("Authorization" to autorizacion())) }

	/**
	 * Reads what is stored, and only what is missing from the server.
	 */
	fun desdeCelular() = CacheDataSource.Factory()
		.setCache(cache)
		.setUpstreamDataSourceFactory(desdeServidor())
		.setCacheWriteDataSinkFactory(null)

	private val _manager = lazy {
		// The parts are requested in order, the server converts the video from the start to the end
		DownloadManager(context, base, cache, desdeServidor(), Runnable::run).apply {
			maxParallelDownloads = PARALELAS
			minRetryCount = REINTENTOS
			requirements = requisitos()
			addListener(object : DownloadManager.Listener {
				override fun onInitialized(downloadManager: DownloadManager) = seguir()
				override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
					if (finalException != null) Timber.w(finalException, "Unable to download")
					if (download.state == Download.STATE_COMPLETED) scope.launch { terminar(download.request.id) }
					seguir()
				}
				override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) = seguir()
				override fun onWaitingForRequirementsChanged(downloadManager: DownloadManager, waitingForRequirements: Boolean) = seguir()
			})
		}
	}
	val manager: DownloadManager by _manager

	private var seguimiento: Job? = null

	/**
	 * Updates the progress while there is something to download.
	 */
	fun seguir() {
		if (seguimiento?.isActive == true) return
		seguimiento = scope.launch {
			do {
				_estados.value = estadosActuales()
				delay(REFRESCO)
			} while (manager.currentDownloads.isNotEmpty())
			_estados.value = estadosActuales()
		}
	}

	private suspend fun estadosActuales(): Map<String, EstadoDescarga> {
		val actuales = manager.currentDownloads.associateBy { it.request.id }
		val esperando = manager.isWaitingForRequirements
		val guardadas = withContext(Dispatchers.IO) {
			runCatching {
				buildList { manager.downloadIndex.getDownloads().use { cursor -> while (cursor.moveToNext()) add(cursor.download) } }
			}.getOrDefault(emptyList())
		}
		return guardadas.associate { guardada ->
			val descarga = actuales[guardada.request.id] ?: guardada
			val paso = when (descarga.state) {
				Download.STATE_COMPLETED -> Paso.LISTO
				Download.STATE_FAILED -> Paso.CON_ERROR
				Download.STATE_STOPPED -> Paso.EN_PAUSA
				Download.STATE_DOWNLOADING, Download.STATE_RESTARTING -> Paso.DESCARGANDO
				else -> if (esperando) Paso.ESPERANDO_WIFI else Paso.EN_COLA
			}
			descarga.request.id to EstadoDescarga(
				paso,
				if (paso == Paso.LISTO) 1f else (descarga.percentDownloaded / 100f).takeIf { it >= 0f } ?: 0f,
				descarga.bytesDownloaded,
			)
		}
	}

	// List

	private fun leer(): List<Descargado> = runCatching {
		if (archivo.exists()) json.decodeFromString<List<Descargado>>(archivo.readText()) else emptyList()
	}.onFailure { Timber.w(it, "Unable to read downloads") }.getOrDefault(emptyList())

	private suspend fun guardar() = escritura.withLock {
		val texto = json.encodeToString(_lista.value)
		withContext(Dispatchers.IO) {
			runCatching {
				carpeta.mkdirs()
				val nuevo = File(carpeta, "lista.nueva")
				nuevo.writeText(texto)
				nuevo.renameTo(archivo)
			}.onFailure { Timber.w(it, "Unable to store downloads") }
		}
	}

	private suspend fun cambiar(id: String, cambio: (Descargado) -> Descargado) {
		_lista.update { lista -> lista.map { if (it.id == id) cambio(it) else it } }
		guardar()
	}

	operator fun get(id: String?) = _lista.value.firstOrNull { it.id == id }

	fun afiche(id: String) = File(carpeta, "$id-afiche.jpg")
	fun fondo(id: String) = File(carpeta, "$id-fondo.jpg")

	fun deSerie(serie: String?) = _lista.value.filter { it.serieId != null && it.serieId == serie }
		.sortedWith(compareBy({ it.temporada }, { it.episodio }))

	fun libre(): Long = runCatching { StatFs((context.getExternalFilesDir(null) ?: context.filesDir).path).availableBytes }.getOrDefault(0L)

	// Download

	private suspend fun completo(id: UUID) = withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = id).content }

	fun opciones(item: BaseItemDto): List<OpcionDescarga> {
		val fuente = item.mediaSources?.firstOrNull() ?: return emptyList()
		val ancho = fuente.mediaStreams.orEmpty().firstOrNull { it.type == MediaStreamType.VIDEO }?.width ?: 0
		val segundos = (item.runTimeTicks ?: fuente.runTimeTicks ?: 0L) / TICKS_SEGUNDO
		val original = fuente.size ?: 0L
		return CalidadMovil.entries.mapNotNull { calidad ->
			if (calidad == CalidadMovil.ORIGINAL) return@mapNotNull OpcionDescarga(calidad, original)
			val bytes = (calidad.bits + AUDIO_BITS) * segundos / 8
			// It isn't useful to convert something that is small already
			if (original in 1..bytes || ancho in 1 until calidad.ancho * 3 / 4) null else OpcionDescarga(calidad, bytes)
		}
	}

	suspend fun opciones(id: UUID) = opciones(completo(id))

	/**
	 * Returns a message when it can't be downloaded.
	 */
	suspend fun agregar(id: UUID, calidad: CalidadMovil): String? {
		if (get(id.toString()) != null) return null
		val item = intentar { completo(id) }.getOrNull() ?: return "Sin conexión con el servidor"
		val fuente = item.mediaSources?.firstOrNull()?.conIdiomas() ?: return "Este video no se puede descargar"
		val opcion = opciones(item).let { opciones -> opciones.firstOrNull { it.calidad == calidad } ?: opciones.last() }
		if (opcion.bytes + RESERVA > libre()) return "No hay espacio suficiente en el celular"

		val sesion = UUID.randomUUID().toString().replace("-", "")
		val audio = SubtituloInicial.elegirAudio(fuente)
		val direccion = if (opcion.calidad == CalidadMovil.ORIGINAL) api.videosApi.getVideoStreamUrl(
			itemId = item.id,
			container = fuente.container?.substringBefore(','),
			mediaSourceId = fuente.id,
			static = true,
		) else api.dynamicHlsApi.getVariantHlsVideoPlaylistUrl(
			itemId = item.id,
			mediaSourceId = fuente.id,
			deviceId = dispositivo(sesion),
			playSessionId = sesion,
			segmentContainer = "ts",
			segmentLength = SEGMENTO,
			minSegments = 1,
			videoCodec = "h264",
			videoBitRate = opcion.calidad.bits,
			maxWidth = opcion.calidad.ancho,
			maxVideoBitDepth = 8,
			audioCodec = "aac",
			audioBitRate = AUDIO_BITS,
			transcodingMaxAudioChannels = 2,
			maxAudioChannels = 2,
			audioStreamIndex = audio,
			allowVideoStreamCopy = false,
			allowAudioStreamCopy = false,
		)
		val nuevo = Descargado(
			id = item.id.toString(),
			usuario = sesiones.currentSession.value?.userId?.toString().orEmpty(),
			nombre = item.name.orEmpty(),
			serie = item.seriesName.takeIf { item.type == BaseItemKind.EPISODE },
			serieId = item.seriesId?.toString(),
			temporada = item.parentIndexNumber.takeIf { item.type == BaseItemKind.EPISODE },
			episodio = item.indexNumber.takeIf { item.type == BaseItemKind.EPISODE },
			resumen = item.overview.orEmpty(),
			duracion = (item.runTimeTicks ?: 0L) / TICKS_MS,
			calidad = opcion.calidad,
			estimado = opcion.bytes,
			fuente = fuente.id,
			sesion = sesion,
			fecha = System.currentTimeMillis(),
			posicion = (item.userData?.playbackPositionTicks ?: 0L) / TICKS_MS,
		)
		_lista.update { it + nuevo }
		guardar()

		val pedido = DownloadRequest.Builder(nuevo.id, Uri.parse(direccion))
			.apply { if (opcion.calidad != CalidadMovil.ORIGINAL) setMimeType(MimeTypes.APPLICATION_M3U8) }
			.build()
		empezar(pedido)
		scope.launch { acompanar(item, fuente, audio) }
		return null
	}

	/**
	 * The service keeps the app alive, but it can't be started when the app isn't visible.
	 */
	private fun empezar(pedido: DownloadRequest) {
		runCatching { DownloadService.sendAddDownload(context, ServicioDescargas::class.java, pedido, false) }.onFailure {
			manager.resumeDownloads()
			manager.addDownload(pedido)
		}
		seguir()
	}

	/**
	 * Continue with what was not finished the last time.
	 */
	fun continuar() {
		if (_lista.value.isEmpty()) return
		runCatching { DownloadService.start(context, ServicioDescargas::class.java) }.onFailure { Timber.w(it, "Unable to start the downloads") }
		seguir()
	}

	private fun dispositivo(sesion: String) = "descarga-${sesion.take(12)}"

	/**
	 * The images and the subtitles, so nothing is missing without a connection.
	 */
	private suspend fun acompanar(item: BaseItemDto, fuente: MediaSourceInfo, audio: Int?) {
		val id = item.id.toString()
		val afiche = item.seriesPrimaryImage.takeIf { item.type == BaseItemKind.EPISODE } ?: item.itemImages[ImageType.PRIMARY]
		val fondo = if (item.type == BaseItemKind.EPISODE) item.itemImages[ImageType.PRIMARY] ?: item.parentBackdropImages.firstOrNull() else item.itemBackdropImages.firstOrNull()
		withContext(Dispatchers.IO) {
			carpeta.mkdirs()
			afiche?.let { bajar(it.getUrl(api, fillWidth = 342), afiche(id)) }
			fondo?.let { bajar(it.getUrl(api, maxWidth = 640), fondo(id)) }
		}

		var stream = SubtituloInicial.mejor(fuente)?.let { indice -> fuente.mediaStreams.orEmpty().firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == indice } }?.takeIf { it.isTextSubtitleStream }
		val idioma = fuente.mediaStreams.orEmpty().firstOrNull { it.type == MediaStreamType.AUDIO && it.index == audio }?.language
		if (stream == null && !idioma.isNullOrBlank() && idioma != "und" && !idioma.esEspanol() && casa.conectada.value) {
			// Also available for the television afterwards
			val video = VideoQueSeDescarga(item, fuente)
			intentar { BuscadorSubtitulos(context, casa, video).resolver {} }.onFailure { Timber.w(it, "No subtitles for the download") }
			stream = video.encontrado
		}
		if (stream == null || get(id) == null) return
		val destino = File(carpeta, "$id.srt")
		val listo = withContext(Dispatchers.IO) { bajar(api.subtitleApi.getSubtitleUrl(item.id, requireNotNull(fuente.id), stream.index, "srt"), destino) }
		if (listo) cambiar(id) { it.copy(subtitulo = destino.name) }
	}

	fun subtitulo(descargado: Descargado) = descargado.subtitulo?.let { File(carpeta, it) }?.takeIf { it.exists() }

	private fun bajar(direccion: String, destino: File): Boolean = runCatching {
		val conexion = URL(direccion).openConnection() as HttpURLConnection
		conexion.connectTimeout = ESPERA_CONEXION
		// The subtitles inside of a big video have to be extracted by the server
		conexion.readTimeout = ESPERA_LECTURA * 5
		conexion.setRequestProperty("Authorization", autorizacion())
		try {
			if (conexion.responseCode != HttpURLConnection.HTTP_OK) return false
			val parcial = File(destino.path + ".parcial")
			conexion.inputStream.use { entrada -> parcial.outputStream().use { entrada.copyTo(it) } }
			parcial.renameTo(destino)
		} finally {
			conexion.disconnect()
		}
	}.onFailure { Timber.w(it, "Unable to store a file") }.getOrDefault(false)

	/**
	 * The server keeps the converted video until it knows that it isn't needed.
	 */
	private suspend fun terminar(id: String) {
		val descargado = get(id) ?: return
		if (descargado.calidad == CalidadMovil.ORIGINAL) return
		intentar { withContext(Dispatchers.IO) { api.hlsSegmentApi.stopEncodingProcess(dispositivo(descargado.sesion), descargado.sesion) } }
	}

	fun pausar(id: String, pausa: Boolean) {
		manager.setStopReason(id, if (pausa) 1 else Download.STOP_REASON_NONE)
		if (!pausa) continuar()
		seguir()
	}

	suspend fun reintentar(id: String) {
		val pedido = withContext(Dispatchers.IO) { manager.downloadIndex.getDownload(id)?.request } ?: return
		empezar(pedido)
	}

	suspend fun eliminar(id: String) {
		val descargado = get(id)
		manager.removeDownload(id)
		_lista.update { lista -> lista.filter { it.id != id } }
		guardar()
		withContext(Dispatchers.IO) { listOf(afiche(id), fondo(id), File(carpeta, "$id.srt")).forEach { it.delete() } }
		if (descargado != null && !descargado.sincronizado) avisar(descargado)
		terminarSesion(descargado)
		seguir()
	}

	private suspend fun terminarSesion(descargado: Descargado?) {
		if (descargado == null || descargado.calidad == CalidadMovil.ORIGINAL) return
		intentar { withContext(Dispatchers.IO) { api.hlsSegmentApi.stopEncodingProcess(dispositivo(descargado.sesion), descargado.sesion) } }
	}

	suspend fun video(id: String): MediaItem? = withContext(Dispatchers.IO) { manager.downloadIndex.getDownload(id)?.request?.toMediaItem() }

	// What was watched without a connection

	suspend fun anotar(id: String, posicion: Long, duracion: Long) {
		val total = duracion.takeIf { it > 0 } ?: get(id)?.duracion ?: return
		val visto = total > 0 && posicion > total * VISTO
		cambiar(id) { it.copy(posicion = if (visto) 0 else posicion, visto = visto || it.visto, sincronizado = false) }
	}

	/**
	 * Work that has to finish even when the player is closed.
	 */
	fun despues(trabajo: suspend () -> Unit) {
		scope.launch { trabajo() }
	}

	fun recordar(id: String, posicion: Long, duracion: Long, terminado: Boolean = false) = despues {
		anotar(id, posicion, duracion)
		if (terminado) sincronizar()
	}

	private suspend fun avisar(descargado: Descargado): Boolean {
		// It belongs to the profile that downloaded it
		if (sesiones.currentSession.value?.userId?.toString() != descargado.usuario) return false
		return intentar {
			withContext(Dispatchers.IO) {
				val id = UUID.fromString(descargado.id)
				if (descargado.visto) api.playStateApi.markPlayedItem(itemId = id)
				else api.playStateApi.reportPlaybackStopped(PlaybackStopInfo(itemId = id, positionTicks = descargado.posicion * TICKS_MS, mediaSourceId = descargado.fuente, failed = false))
			}
		}.isSuccess
	}

	/**
	 * The video that is being watched, it can't be removed.
	 */
	var enUso: String? = null

	/**
	 * Tells the server what was watched, and gets ready the next episodes.
	 */
	suspend fun sincronizar() {
		if (sesiones.currentSession.value == null || !sincronizacion.tryLock()) return
		try {
			seguir()
			for (pendiente in _lista.value.filter { !it.sincronizado }) if (avisar(pendiente)) cambiar(pendiente.id) { it.copy(sincronizado = true) }
			if (automaticas) for (visto in _lista.value.filter { it.visto && it.sincronizado && it.id != enUso }) renovar(visto)
		} finally {
			sincronizacion.unlock()
		}
	}

	private suspend fun renovar(visto: Descargado) {
		if (visto.serieId == null) return
		val capitulos = intentar {
			withContext(Dispatchers.IO) {
				api.tvShowsApi.getEpisodes(seriesId = UUID.fromString(visto.serieId), startItemId = UUID.fromString(visto.id), isMissing = false, limit = PROXIMOS).content.items
			}
		}.getOrNull().orEmpty().drop(1)
		// The last one stays until there is another one
		if (capitulos.isEmpty()) return
		val siguiente = capitulos.firstOrNull { it.userData?.played != true && get(it.id.toString()) == null }
		if (siguiente != null && agregar(siguiente.id, visto.calidad) != null) return
		eliminar(visto.id)
	}

	val conWifi: Boolean
		get() = context.getSystemService(ConnectivityManager::class.java).let { redes ->
			redes.getNetworkCapabilities(redes.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
		}
}

private const val PROXIMOS = 6

fun Long.enTamano(): String = when {
	this >= 1_000_000_000L -> String.format(java.util.Locale.forLanguageTag("es-AR"), "%.1f GB", this / 1_000_000_000.0)
	else -> "${this / 1_000_000L} MB"
}
