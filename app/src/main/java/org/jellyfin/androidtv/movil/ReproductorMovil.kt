package org.jellyfin.androidtv.movil

import android.content.Context
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.casa.BuscadorSubtitulos
import org.jellyfin.androidtv.casa.CasaApi
import org.jellyfin.androidtv.casa.Catalogo
import org.jellyfin.androidtv.casa.Compania
import org.jellyfin.androidtv.casa.UltimoMinuto
import org.jellyfin.androidtv.casa.SubtituloInicial
import org.jellyfin.androidtv.casa.SubtituloPropio
import org.jellyfin.androidtv.casa.VideoConSubtitulos
import org.jellyfin.androidtv.casa.conIdiomas
import org.jellyfin.androidtv.casa.esEspanol
import org.jellyfin.androidtv.casa.intentar
import org.jellyfin.androidtv.casa.mensajeCasa
import org.jellyfin.androidtv.casa.nombreCanales
import org.jellyfin.androidtv.casa.nombreIdioma
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepository
import org.jellyfin.androidtv.util.profile.MediaCodecCapabilitiesTest
import org.jellyfin.androidtv.util.profile.createDeviceProfile
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.hlsSegmentApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.RepeatMode
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.core.Koin
import timber.log.Timber

private const val TICKS = 10_000L
private const val SIN_LIMITE = 200_000_000
private const val CADA_AVISO = 10_000L
private const val REFRESCO_POSICION = 250L
private const val MARGEN_FINAL = 8_000L
private const val FINAL_CAPITULO = 45_000L
private const val ESPERA_SUBTITULO = 900_000
private const val ESPERA_AUTOMATICA = 6_000L
private const val MAX_FALLAS = 5

/**
 * The quality while watching, a lower one is useful outside of the house.
 */
enum class CalidadReproduccion(val texto: String, val detalle: String, val bits: Int) {
	ORIGINAL("Original", "La mejor imagen, para el Wi-Fi de la casa", SIN_LIMITE),
	ALTA("Alta", "1080p", 8_000_000),
	MEDIA("Media", "720p", 3_000_000),
	BAJA("Ahorro de datos", "480p", 1_200_000),
}

class OpcionPista(val nombre: String, val elegida: Boolean, val elegir: () -> Unit)

/**
 * Plays a video from the server or from the phone, and tells the server what was watched.
 */
@OptIn(UnstableApi::class)
internal class ReproductorMovil(
	private val context: Context,
	private val scope: CoroutineScope,
	koin: Koin,
	private val onTerminar: () -> Unit,
) : VideoConSubtitulos {
	private val api = koin.get<ApiClient>()
	private val casa = koin.get<CasaApi>()
	private val catalogo = koin.get<Catalogo>()
	private val compania = koin.get<Compania>()
	private val ultimoMinuto = koin.get<UltimoMinuto>()
	private val segmentos = koin.get<MediaSegmentRepository>()
	private val descargas = koin.get<DescargasMovil>()

	override var item by mutableStateOf<BaseItemDto?>(null)
		private set
	override var fuente by mutableStateOf<MediaSourceInfo?>(null)
		private set
	override var subtitulo by mutableStateOf(-1)
		private set
	private var audio = -1
	private var local: Descargado? = null

	var titulo by mutableStateOf("")
		private set
	var detalle by mutableStateOf("")
		private set
	var posicion by mutableLongStateOf(0L)
		private set
	var duracion by mutableLongStateOf(0L)
		private set
	var cargado by mutableFloatStateOf(0f)
		private set
	var reproduciendo by mutableStateOf(false)
		private set
	var esperando by mutableStateOf(true)
		private set
	var error by mutableStateOf<String?>(null)
		private set
	var texto by mutableStateOf<String?>(null)
		private set
	var aviso by mutableStateOf<String?>(null)
		private set
	var retraso by mutableLongStateOf(0L)
	var calidad by mutableStateOf(CalidadReproduccion.ORIGINAL)
		private set
	var siguiente by mutableStateOf<BaseItemDto?>(null)
		private set
	private var siguienteLocal by mutableStateOf<Descargado?>(null)
	var saltar by mutableStateOf<Pair<String, Long>?>(null)
		private set
	private var partes: List<Triple<String, Long, Long>> = emptyList()

	private var sesion: String? = null
	private var metodo = PlayMethod.DIRECT_PLAY
	private var propio by mutableStateOf<SubtituloPropio?>(null)
	private var empezado = false
	private var fallas = 0
	private var cerrado = false
	private var buscando: Job? = null

	val conRetraso get() = propio != null
	val enCelular get() = local != null

	/**
	 * What the television needs to continue, the tracks of a stored video are not the same as in the server.
	 */
	val identificador get() = item?.id ?: local?.id?.toUUIDOrNull()
	val audioElegido get() = audio.takeIf { item != null }
	val subtituloElegido get() = subtitulo.takeIf { item != null }
	val haySiguiente get() = siguiente != null || siguienteLocal != null
	val nombreSiguiente get() = siguiente?.let { "T${it.parentIndexNumber}:E${it.indexNumber} ${it.name.orEmpty()}" } ?: siguienteLocal?.let { "${it.codigo.orEmpty()} ${it.nombre}" }
	val cercaDelFinal get() = haySiguiente && duracion > 0 && duracion - posicion < FINAL_CAPITULO
	val puedeBuscar get() = item != null && !enCelular && casa.conectada.value

	val player: ExoPlayer = ExoPlayer.Builder(context)
		.setRenderersFactory(DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON).setEnableDecoderFallback(true))
		.setMediaSourceFactory(DefaultMediaSourceFactory(descargas.desdeCelular()))
		.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
		.setHandleAudioBecomingNoisy(true)
		.setSeekBackIncrementMs(10_000)
		.setSeekForwardIncrementMs(10_000)
		.build()
		.apply {
			trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
			addListener(object : Player.Listener {
				override fun onIsPlayingChanged(isPlaying: Boolean) {
					reproduciendo = isPlaying
					if (empezado) avisar()
				}

				override fun onPlaybackStateChanged(playbackState: Int) {
					esperando = playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE && error == null
					if (playbackState == Player.STATE_READY) {
						fallas = 0
						if (!empezado) {
							empezado = true
							avisarInicio()
						}
					}
					if (playbackState == Player.STATE_ENDED) terminar()
				}

				override fun onTracksChanged(tracks: Tracks) = elegirPistas()
				override fun onPlayerError(error: PlaybackException) = fallar(error)
			})
		}

	init {
		scope.launch {
			var ultimo = 0L
			while (isActive && !cerrado) {
				posicion = player.currentPosition
				duracion = player.duration.takeIf { it > 0 } ?: local?.duracion ?: item?.runTimeTicks?.div(TICKS) ?: 0L
				cargado = if (duracion > 0) player.bufferedPosition.toFloat() / duracion else 0f
				texto = propio?.texto(posicion - retraso)
				saltar = partes.firstOrNull { posicion in it.second until it.third - 1_000 }?.let { it.first to it.third }
				if (empezado && reproduciendo && System.currentTimeMillis() - ultimo > CADA_AVISO) {
					ultimo = System.currentTimeMillis()
					avisar()
				}
				delay(REFRESCO_POSICION)
			}
		}
	}

	fun abrir(id: UUID, desdeElInicio: Boolean) {
		val guardado = descargas[id.toString()]
		if (guardado != null && descargas.estados.value[guardado.id]?.paso == Paso.LISTO) abrirLocal(guardado, desdeElInicio)
		else scope.launch { abrirServidor(id, desdeElInicio) }
	}

	private fun abrirLocal(descargado: Descargado, desdeElInicio: Boolean) {
		local = descargado
		descargas.enUso = descargado.id
		titulo = descargado.serie ?: descargado.nombre
		detalle = if (descargado.serie != null) "${descargado.codigo.orEmpty()}  ${descargado.nombre}" else ""
		scope.launch {
			val media = descargas.video(descargado.id)
			if (media == null) {
				error = "Esta descarga no está disponible"
				return@launch
			}
			descargas.subtitulo(descargado)?.let { archivo ->
				propio = withContext(Dispatchers.IO) { runCatching { SubtituloPropio.leer(archivo.readText()) }.getOrNull() }
				subtitulo = 0
			}
			val lista = descargas.deSerie(descargado.serieId)
			siguienteLocal = lista.getOrNull(lista.indexOfFirst { it.id == descargado.id } + 1)?.takeIf { it.id != descargado.id && descargas.estados.value[it.id]?.paso == Paso.LISTO }
			reproducir(media, if (desdeElInicio || descargado.visto) 0L else descargado.posicion)
		}
	}

	fun abrirVivo(direccion: String, nombre: String, detalle: String) {
		titulo = nombre
		this.detalle = detalle
		reproducir(MediaItem.fromUri(direccion), 0L)
	}

	private suspend fun abrirServidor(id: UUID, desdeElInicio: Boolean) {
		val completo = intentar { withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = id).content } }.getOrNull()
		if (completo == null) {
			error = "Sin conexión con el servidor"
			return
		}
		item = completo
		titulo = completo.seriesName ?: completo.name.orEmpty()
		detalle = if (completo.type == BaseItemKind.EPISODE) "T${completo.parentIndexNumber ?: 1}:E${completo.indexNumber ?: 1}  ${completo.name.orEmpty()}" else ""
		val propia = completo.mediaSources?.firstOrNull()?.conIdiomas()
		audio = propia?.let(SubtituloInicial::elegirAudio) ?: -1
		subtitulo = propia?.let { SubtituloInicial.elegir(it, audio) } ?: -1
		cargar(if (desdeElInicio) 0L else ultimoMinuto.posicion(completo) / TICKS)

		scope.launch {
			partes = segmentos.getSegmentsForItem(completo).mapNotNull { parte ->
				val nombre = when (parte.type) {
					MediaSegmentType.INTRO -> "Omitir introducción"
					MediaSegmentType.RECAP -> "Omitir resumen"
					else -> return@mapNotNull null
				}
				Triple(nombre, parte.startTicks / TICKS, parte.endTicks / TICKS)
			}
		}
		if (completo.type == BaseItemKind.EPISODE) scope.launch {
			siguiente = intentar {
				withContext(Dispatchers.IO) {
					api.tvShowsApi.getEpisodes(seriesId = requireNotNull(completo.seriesId), startItemId = completo.id, isMissing = false, limit = 2).content.items
				}
			}.getOrNull()?.getOrNull(1)
		}
		// Without asking, the same as in the television
		scope.launch {
			delay(ESPERA_AUTOMATICA)
			fuente?.let { if (casa.conectada.value && SubtituloInicial.faltan(it, audio)) buscarSubtitulos(automatico = true) }
		}
	}

	private suspend fun cargar(desde: Long) {
		val actual = item ?: return
		empezado = false
		esperando = true
		error = null
		val perfil = createDeviceProfile(
			mediaTest = MediaCodecCapabilitiesTest(true),
			maxBitrate = calidad.bits,
			// The decoders are part of the app
			isAC3PrefEnabled = true,
			isEAC3PrefEnabled = true,
			isDTSPrefEnabled = true,
			isTrueHDPrefEnabled = true,
			downMixAudio = false,
			assDirectPlay = true,
			pgsDirectPlay = true,
			userAVCLevel = null,
			userHEVCLevel = null,
			forceEnabledHdr = emptySet(),
			forceDisabledHdr = emptySet(),
			fmp4TranscodingEnabled = false,
		)
		val respuesta = intentar {
			withContext(Dispatchers.IO) {
				api.mediaInfoApi.getPostedPlaybackInfo(
					itemId = actual.id,
					data = PlaybackInfoDto(
						mediaSourceId = actual.mediaSources?.firstOrNull()?.id,
						maxStreamingBitrate = calidad.bits,
						startTimeTicks = desde * TICKS,
						deviceProfile = perfil,
						enableDirectPlay = fallas == 0,
						enableDirectStream = fallas < 2,
						audioStreamIndex = audio.takeIf { it >= 0 },
						subtitleStreamIndex = -1,
						allowVideoStreamCopy = true,
						allowAudioStreamCopy = true,
						autoOpenLiveStream = true,
					),
				).content
			}
		}.onFailure { Timber.w(it, "Unable to get the video") }.getOrNull()
		val nueva = respuesta?.mediaSources?.firstOrNull()?.conIdiomas()
		if (respuesta == null || nueva == null) {
			error = "No se pudo reproducir. Intente nuevamente en unos minutos"
			return
		}
		fuente = nueva
		sesion = respuesta.playSessionId
		val directa = nueva.supportsDirectPlay && fallas == 0
		metodo = if (directa) PlayMethod.DIRECT_PLAY else if (nueva.supportsDirectStream) PlayMethod.DIRECT_STREAM else PlayMethod.TRANSCODE
		val media = if (directa) MediaItem.fromUri(
			api.videosApi.getVideoStreamUrl(itemId = actual.id, container = nueva.container?.substringBefore(','), mediaSourceId = nueva.id, static = true, tag = nueva.eTag)
		) else {
			val direccion = nueva.transcodingUrl
			if (direccion == null) {
				error = "Este video no se puede reproducir en el celular"
				return
			}
			MediaItem.Builder().setUri(api.createUrl(direccion, ignorePathParameters = true)).setMimeType(MimeTypes.APPLICATION_M3U8).build()
		}
		reproducir(media, desde)
		aplicarSubtitulo()
	}

	private fun reproducir(media: MediaItem, desde: Long) {
		player.setMediaItem(media, desde)
		player.prepare()
		player.play()
	}

	// Tracks

	private fun pistas(tipo: Int) = player.currentTracks.groups.filter { it.type == tipo }
	private fun MediaSourceInfo.propias(tipo: MediaStreamType) = mediaStreams.orEmpty().filter { it.type == tipo && !it.isExternal }.sortedBy { it.index }

	private fun elegir(tipo: Int, grupo: Tracks.Group?) {
		player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
			.clearOverridesOfType(tipo)
			.setTrackTypeDisabled(tipo, grupo == null)
			.apply { if (grupo != null) addOverride(TrackSelectionOverride(grupo.mediaTrackGroup, 0)) }
			.build()
	}

	/**
	 * The file has the tracks in the same order as the server.
	 */
	private fun elegirPistas() {
		val actual = fuente ?: return
		if (metodo != PlayMethod.DIRECT_PLAY || enCelular) return
		val deAudio = pistas(C.TRACK_TYPE_AUDIO)
		val lugar = actual.propias(MediaStreamType.AUDIO).indexOfFirst { it.index == audio }
		val grupo = deAudio.getOrNull(lugar)
		if (grupo != null && !grupo.isSelected) elegir(C.TRACK_TYPE_AUDIO, grupo)

		val dentro = actual.propias(MediaStreamType.SUBTITLE).indexOfFirst { it.index == subtitulo }
		val texto = pistas(C.TRACK_TYPE_TEXT).getOrNull(dentro)
		if (texto != null && !texto.isSelected) elegir(C.TRACK_TYPE_TEXT, texto)
	}

	private var bajando: Job? = null

	private fun aplicarSubtitulo() {
		bajando?.cancel()
		propio = null
		texto = null
		val actual = fuente ?: return
		val stream = actual.mediaStreams.orEmpty().firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == subtitulo }
		if (stream == null || stream.isExternal || metodo != PlayMethod.DIRECT_PLAY) elegir(C.TRACK_TYPE_TEXT, null) else return elegirPistas()
		if (stream == null || !stream.isTextSubtitleStream) return
		val video = item ?: return
		bajando = scope.launch {
			val leido = intentar {
				withContext(Dispatchers.IO) {
					val conexion = URL(api.subtitleApi.getSubtitleUrl(video.id, requireNotNull(actual.id), stream.index, "srt")).openConnection()
					conexion.readTimeout = ESPERA_SUBTITULO
					conexion.setRequestProperty("Authorization", descargas.autorizacion())
					SubtituloPropio.leer(conexion.getInputStream().use { it.readBytes().decodeToString() })
				}
			}.onFailure { Timber.w(it, "Unable to load the subtitle") }.getOrNull()
			propio = leido?.takeUnless { it.vacio }
		}
	}

	fun audios(): List<OpcionPista> {
		val actual = fuente
		if (actual == null || enCelular) return pistas(C.TRACK_TYPE_AUDIO).map { grupo ->
			val formato = grupo.getTrackFormat(0)
			OpcionPista(listOfNotNull(nombreIdioma(formato.language) ?: formato.label ?: "Audio", nombreCanales(formato.channelCount)).joinToString(", "), grupo.isSelected) { elegir(C.TRACK_TYPE_AUDIO, grupo) }
		}
		val todos = actual.mediaStreams.orEmpty().filter { it.type == MediaStreamType.AUDIO }
		return todos.map { stream ->
			val nombre = listOfNotNull(nombreIdioma(stream.language) ?: stream.title ?: "Original", nombreCanales(stream.channels)).joinToString(", ")
			OpcionPista(if (stream.title != null && todos.count { it.language == stream.language } > 1) "$nombre (${stream.title})" else nombre, stream.index == audio) {
				audio = stream.index
				if (metodo == PlayMethod.DIRECT_PLAY) elegirPistas() else scope.launch { cargar(player.currentPosition) }
			}
		}
	}

	fun subtitulos(): List<OpcionPista> {
		val actual = fuente
		if (local != null) {
			val archivo = descargas.subtitulo(requireNotNull(local)) ?: return emptyList()
			return listOf(
				OpcionPista("Desactivados", propio == null) {
					propio = null
					texto = null
				},
				OpcionPista("Español", propio != null) { scope.launch { propio = withContext(Dispatchers.IO) { runCatching { SubtituloPropio.leer(archivo.readText()) }.getOrNull() } } },
			)
		}
		if (actual == null) return listOf(OpcionPista("Desactivados", pistas(C.TRACK_TYPE_TEXT).none { it.isSelected }) { elegir(C.TRACK_TYPE_TEXT, null) }) +
			pistas(C.TRACK_TYPE_TEXT).map { grupo ->
				val formato = grupo.getTrackFormat(0)
				OpcionPista(nombreIdioma(formato.language) ?: formato.label ?: "Subtítulos", grupo.isSelected) { elegir(C.TRACK_TYPE_TEXT, grupo) }
			}
		val todos = actual.mediaStreams.orEmpty().filter { it.type == MediaStreamType.SUBTITLE && (it.isTextSubtitleStream || metodo == PlayMethod.DIRECT_PLAY) }
		// The same title for different languages is the name of who made the file
		val repetidos = todos.groupBy { it.title }.filter { (titulo, lista) -> titulo != null && lista.distinctBy { it.language }.size > 2 }.keys
		val opciones = todos.map { stream ->
			val extra = when {
				stream.isForced -> "forzados"
				stream.title != null && stream.title !in repetidos -> stream.title
				stream.isHearingImpaired -> "para personas sordas"
				else -> null
			}
			stream to ((nombreIdioma(stream.language) ?: "Sin idioma") + extra?.let { " ($it)" }.orEmpty())
		}.distinctBy { it.second }.sortedWith(compareBy({ if (it.first.language.esEspanol()) 0 else if (it.first.language == "eng") 1 else 2 }, { it.second }))
		return listOf(OpcionPista("Desactivados", subtitulo == -1) { cambiarSubtitulo(-1) }) + opciones.map { (stream, nombre) -> OpcionPista(nombre, stream.index == subtitulo) { cambiarSubtitulo(stream.index) } }
	}

	private fun cambiarSubtitulo(indice: Int) {
		subtitulo = indice
		retraso = 0L
		aplicarSubtitulo()
	}

	/**
	 * A subtitle that was not there when the video started.
	 */
	override fun usar(stream: MediaStream) {
		val actual = fuente ?: return
		scope.launch {
			val completo = intentar { withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = requireNotNull(item).id).content } }.getOrNull()
			val nuevas = completo?.mediaSources?.firstOrNull { it.id == actual.id }?.conIdiomas()?.mediaStreams
			// The numbers of the tracks change when there is a new file
			val desplazamiento = (nuevas?.firstOrNull { it.type == MediaStreamType.AUDIO }?.index ?: 0) - (actual.mediaStreams?.firstOrNull { it.type == MediaStreamType.AUDIO }?.index ?: 0)
			if (nuevas != null) {
				audio += desplazamiento
				fuente = actual.copy(mediaStreams = nuevas)
			}
			cambiarSubtitulo(stream.index)
		}
	}

	fun buscarSubtitulos(automatico: Boolean = false) {
		if (buscando?.isActive == true) return
		buscando = scope.launch {
			val resultado = intentar { BuscadorSubtitulos(context.applicationContext, casa, this@ReproductorMovil).resolver { if (!automatico) aviso = it } }
			aviso = if (automatico && resultado.isFailure) null else resultado.getOrElse { it.mensajeCasa() }
			delay(4_000)
			aviso = null
		}
	}

	fun cambiarCalidad(nueva: CalidadReproduccion) {
		if (nueva == calidad) return
		calidad = nueva
		fallas = 0
		scope.launch {
			liberarServidor()
			cargar(player.currentPosition)
		}
	}

	// Controls

	fun alternar() = if (player.isPlaying) player.pause() else player.play()
	fun pausar() = player.pause()
	fun mover(ms: Long) = ir(player.currentPosition + ms)

	fun ir(ms: Long) {
		player.seekTo(ms.coerceIn(0L, (duracion - 1_000).coerceAtLeast(0L)))
		posicion = player.currentPosition
	}

	fun pasarAlSiguiente() {
		val proximo = siguiente?.id ?: siguienteLocal?.let { UUID.fromString(it.id) } ?: return
		avisarFin()
		siguiente = null
		siguienteLocal = null
		local = null
		item = null
		fuente = null
		propio = null
		texto = null
		partes = emptyList()
		retraso = 0L
		empezado = false
		fallas = 0
		player.stop()
		abrir(proximo, desdeElInicio = false)
	}

	private fun terminar() {
		if (haySiguiente) pasarAlSiguiente() else onTerminar()
	}

	fun reintentar() {
		error = null
		fallas = 0
		val actual = item
		if (actual != null) scope.launch { cargar(posicion) } else {
			player.prepare()
			player.play()
		}
	}

	private fun fallar(problema: PlaybackException) {
		Timber.w(problema, "Playback error")
		fallas++
		if (fallas > MAX_FALLAS) {
			error = "No se pudo reproducir. Intente nuevamente en unos minutos"
			return
		}
		val desde = posicion
		scope.launch {
			delay(1_500L * fallas)
			if (cerrado) return@launch
			if (item != null) cargar(desde) else {
				player.prepare()
				player.play()
			}
		}
	}

	// What the server has to know

	private fun avisarInicio() {
		val actual = item ?: return
		val desde = player.currentPosition * TICKS
		scope.launch {
			intentar {
				withContext(Dispatchers.IO) {
					api.playStateApi.reportPlaybackStart(PlaybackStartInfo(
						itemId = actual.id,
						mediaSourceId = fuente?.id,
						playSessionId = sesion,
						positionTicks = desde,
						isPaused = false,
						isMuted = false,
						canSeek = true,
						playMethod = metodo,
						repeatMode = RepeatMode.REPEAT_NONE,
						playbackOrder = PlaybackOrder.DEFAULT,
					))
				}
			}
		}
	}

	private fun avisar() {
		val ahora = player.currentPosition
		local?.let { descargado ->
			val total = duracion
			// Doesn't depend on this screen, it could be closed
			descargas.recordar(descargado.id, ahora, total)
			return
		}
		val actual = item ?: return
		val pausa = !player.isPlaying
		if (ahora > 0) ultimoMinuto.guardar(actual.id, ahora * TICKS)
		scope.launch {
			intentar {
				withContext(Dispatchers.IO) {
					api.playStateApi.reportPlaybackProgress(PlaybackProgressInfo(
						itemId = actual.id,
						mediaSourceId = fuente?.id,
						playSessionId = sesion,
						positionTicks = ahora * TICKS,
						isPaused = pausa,
						isMuted = false,
						canSeek = true,
						playMethod = metodo,
						repeatMode = RepeatMode.REPEAT_NONE,
						playbackOrder = PlaybackOrder.DEFAULT,
					))
				}
			}
			compania.avance(actual.id, ahora * TICKS, fuente?.id)
		}
	}

	private fun avisarFin() {
		if (!empezado) return
		val total = duracion
		val ahora = if (player.playbackState == Player.STATE_ENDED || total - player.currentPosition in 0 until MARGEN_FINAL) total else player.currentPosition
		local?.let {
			descargas.recordar(it.id, ahora, total, terminado = true)
			return
		}
		val actual = item ?: return
		val origen = fuente?.id
		val reproduccion = sesion
		if (ahora > 0) ultimoMinuto.guardar(actual.id, ahora * TICKS)
		descargas.despues {
			intentar {
				withContext(Dispatchers.IO) {
					api.playStateApi.reportPlaybackStopped(PlaybackStopInfo(itemId = actual.id, mediaSourceId = origen, playSessionId = reproduccion, positionTicks = ahora * TICKS, failed = false))
				}
			}
			compania.detenido(actual.id, ahora * TICKS, origen)
			catalogo.vencerMiCine()
			catalogo.recargar(todo = false)
		}
	}

	private suspend fun liberarServidor() {
		val actual = sesion ?: return
		if (metodo == PlayMethod.DIRECT_PLAY) return
		intentar { withContext(Dispatchers.IO) { api.hlsSegmentApi.stopEncodingProcess(api.deviceInfo.id, actual) } }
	}

	fun cerrar() {
		if (cerrado) return
		cerrado = true
		avisarFin()
		descargas.enUso = null
		if (metodo != PlayMethod.DIRECT_PLAY) descargas.despues { liberarServidor() }
		player.release()
	}
}
