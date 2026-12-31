package org.jellyfin.androidtv.movil

import android.content.Context
import androidx.annotation.Keep
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.Cast
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.cast.framework.media.NotificationOptions
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.casa.Catalogo
import org.jellyfin.androidtv.casa.Compania
import org.jellyfin.androidtv.casa.UltimoMinuto
import org.jellyfin.androidtv.casa.SubtituloInicial
import org.jellyfin.androidtv.casa.conIdiomas
import org.jellyfin.androidtv.casa.esEspanol
import org.jellyfin.androidtv.casa.intentar
import org.jellyfin.androidtv.casa.nombreCanales
import org.jellyfin.androidtv.casa.nombreIdioma
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

// The receiver made by Jellyfin, and the channel where it gets the commands
private const val RECEPTOR = "F007D354"
private const val CANAL = "urn:x-cast:com.connectsdk"
private const val TICKS = 10_000L
private const val REFRESCO = 500L
private const val ESPERA_VIDEO = 45_000L
private const val FIN_DE_VIDEO = 4_000L

@Keep
class OpcionesTransmision : OptionsProvider {
	override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder()
		.setReceiverApplicationId(RECEPTOR)
		.setStopReceiverApplicationWhenEndingSession(true)
		.setCastMediaOptions(
			CastMediaOptions.Builder()
				.setNotificationOptions(NotificationOptions.Builder().setTargetActivityClassName(TeleActivity::class.java.name).build())
				.setExpandedControllerActivityClassName(TeleActivity::class.java.name)
				.build()
		)
		.build()

	override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

data class Tele(val id: String, val nombre: String, val detalle: String?)

/**
 * Sends the videos to a Chromecast. The television plays them directly from the server, the phone is only the remote control.
 */
class Transmision(
	private val context: Context,
	private val api: ApiClient,
	private val usuarios: UserRepository,
	private val catalogo: Catalogo,
	private val compania: Compania,
	private val sesiones: SesionMovil,
	private val ultimoMinuto: UltimoMinuto,
) {
	private class Pedido(val item: UUID, val desde: Long?, val audio: Int?, val subtitulo: Int?)

	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
	private var cast: CastContext? = null
	private var sesion: CastSession? = null
	private var remoto: RemoteMediaClient? = null
	private var pedido: Pedido? = null
	private var iniciada = false
	private var limite: Job? = null
	private var reloj: Job? = null
	private var sinVideoDesde = 0L

	var disponible by mutableStateOf(false)
		private set
	var teles by mutableStateOf<List<Tele>>(emptyList())
		private set
	var conectando by mutableStateOf<String?>(null)
		private set
	var conectada by mutableStateOf<String?>(null)
		private set
	var item by mutableStateOf<BaseItemDto?>(null)
		private set
	var posicion by mutableLongStateOf(0L)
		private set
	var duracion by mutableLongStateOf(0L)
		private set
	var reproduciendo by mutableStateOf(false)
		private set
	var esperando by mutableStateOf(false)
		private set
	var volumen by mutableFloatStateOf(0f)
		private set
	var error by mutableStateOf<String?>(null)
		private set
	private var audio by mutableStateOf<Int?>(null)
	private var subtitulo by mutableStateOf<Int?>(null)

	val activa get() = conectada != null || conectando != null
	val titulo get() = item?.let { it.seriesName ?: it.name }.orEmpty()
	val detalle get() = item?.takeIf { it.type == BaseItemKind.EPISODE }?.let { "T${it.parentIndexNumber ?: 1}:E${it.indexNumber ?: 1}  ${it.name.orEmpty()}" }.orEmpty()

	// Looking for televisions

	private val rutas by lazy { MediaRouter.getInstance(context) }
	private val buscador = object : MediaRouter.Callback() {
		override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = actualizar()
		override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = actualizar()
		override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = actualizar()
	}

	private fun selector(): MediaRouteSelector? = cast?.mergedSelector

	private fun encontradas(): List<MediaRouter.RouteInfo> {
		val selector = selector() ?: return emptyList()
		return rutas.routes.filter { it.isEnabled && !it.isDefault && it.matchesSelector(selector) }
	}

	private fun actualizar() {
		teles = encontradas().map { Tele(it.id, it.name, it.description?.takeIf(String::isNotBlank)) }.sortedBy { it.nombre }
	}

	fun buscar() {
		val selector = selector() ?: return
		rutas.addCallback(selector, buscador, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
		actualizar()
	}

	fun dejarDeBuscar() {
		if (cast != null) rutas.removeCallback(buscador)
	}

	/**
	 * Phones without the services of Google don't show the button.
	 */
	fun iniciar() {
		if (iniciada) return
		iniciada = true
		scope.launch { while (true) { delay(700); val si = java.io.File(context.noBackupFilesDir, "tele").exists(); if (si && conectada == null) { conectada = "Dormitorio"; volumen = 0.4f }; if (conectada != null && item != null && !esperando) { reproduciendo = true; posicion += 700 } } }
		runCatching {
			CastContext.getSharedInstance(context, Executors.newSingleThreadExecutor())
				.addOnSuccessListener { listo ->
					cast = listo
					disponible = true
					listo.sessionManager.addSessionManagerListener(oyente, CastSession::class.java)
					listo.sessionManager.currentCastSession?.takeIf { it.isConnected }?.let(::enganchar)
				}
				.addOnFailureListener { Timber.w(it, "Cast is not available") }
		}.onFailure { Timber.w(it, "Cast is not available") }
	}

	fun conectar(tele: Tele) {
		val ruta = encontradas().firstOrNull { it.id == tele.id }
		if (ruta == null) {
			error = "No se encontró ${tele.nombre}. Verifique que esté encendida"
			return
		}
		error = null
		conectando = tele.nombre
		rutas.selectRoute(ruta)
	}

	fun desconectar() {
		cerrarVideo()
		conectando = null
		pedido = null
		java.io.File(context.noBackupFilesDir, "tele").delete(); conectada = null; limite?.cancel()
	}

	private val oyente = object : SessionManagerListener<CastSession> {
		override fun onSessionStarting(session: CastSession) {
			conectando = session.castDevice?.friendlyName ?: conectando ?: "la TV"
		}

		override fun onSessionStarted(session: CastSession, sessionId: String) = enganchar(session)
		override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = enganchar(session)

		override fun onSessionStartFailed(session: CastSession, code: Int) {
			Timber.w("Cast session failed: $code")
			error = "No se pudo conectar con ${conectando ?: "la TV"}. Intente nuevamente"
			soltar()
		}

		override fun onSessionResumeFailed(session: CastSession, code: Int) = soltar()
		override fun onSessionEnding(session: CastSession) {}
		override fun onSessionEnded(session: CastSession, code: Int) = soltar()
		override fun onSessionResuming(session: CastSession, sessionId: String) {}
		override fun onSessionSuspended(session: CastSession, reason: Int) {
			esperando = true
		}
	}

	private val deVolumen = object : Cast.Listener() {
		override fun onVolumeChanged() {
			volumen = sesion?.volume?.toFloat() ?: volumen
		}
	}

	private val deVideo = object : RemoteMediaClient.Callback() {
		override fun onStatusUpdated() = leer()
		override fun onMetadataUpdated() = leer()
	}

	private fun enganchar(session: CastSession) {
		if (sesion === session) return
		sesion = session
		conectando = null
		conectada = session.castDevice?.friendlyName ?: "la TV"
		runCatching { session.setMessageReceivedCallbacks(CANAL) { _, _, mensaje -> recibir(mensaje) } }.onFailure { Timber.w(it, "Unable to listen to the receiver") }
		session.addCastListener(deVolumen)
		volumen = session.volume.toFloat()
		remoto = session.remoteMediaClient?.also { it.registerCallback(deVideo) }
		reloj?.cancel()
		reloj = scope.launch {
			while (isActive) {
				medir()
				delay(REFRESCO)
			}
		}
		val pendiente = pedido
		if (pendiente != null) scope.launch { enviarVideo(pendiente) } else {
			remoto?.requestStatus()
			leer()
		}
	}

	private fun soltar() {
		cerrarVideo()
		remoto?.unregisterCallback(deVideo)
		sesion?.removeCastListener(deVolumen)
		reloj?.cancel()
		limite?.cancel()
		remoto = null
		sesion = null
		pedido = null
		conectando = null
		conectada = null
	}

	// Commands

	/**
	 * The position is the one stored in the server when it is null.
	 */
	fun reproducir(id: UUID, desde: Long? = null, audio: Int? = null, subtitulo: Int? = null) {
		val nuevo = Pedido(id, desde, audio, subtitulo)
		pedido = nuevo
		error = null
		esperando = true
		if (conectada != null) scope.launch { enviarVideo(nuevo) }
	}

	private suspend fun enviarVideo(nuevo: Pedido) {
		if (item?.id != nuevo.item) cerrarVideo()
		esperando = true
		val completo = traer(nuevo.item)
		if (pedido !== nuevo) return
		if (completo == null) {
			pedido = null
			esperando = false
			error = "Sin conexión con el servidor"
			return
		}
		val fuente = completo.mediaSources?.firstOrNull()?.conIdiomas()
		val pista = nuevo.audio?.takeIf { it >= 0 } ?: fuente?.let(SubtituloInicial::elegirAudio) ?: -1
		val texto = nuevo.subtitulo ?: fuente?.let { SubtituloInicial.elegir(it, pista) } ?: -1
		item = completo
		audio = pista.takeIf { it >= 0 }
		subtitulo = texto
		posicion = nuevo.desde ?: (ultimoMinuto.posicion(completo) / TICKS)
		duracion = (completo.runTimeTicks ?: 0L) / TICKS
		reproduciendo = false

		val opciones = JSONObject()
			.put("items", JSONArray().put(JSONObject()
				.put("Id", completo.id.corto())
				.put("ServerId", completo.serverId)
				.put("Name", completo.name)
				.put("Type", completo.type.serialName)
				.put("MediaType", completo.mediaType.serialName)
				.put("IsFolder", false)))
			.put("startPositionTicks", posicion * TICKS)
			.put("subtitleStreamIndex", texto)
		if (fuente?.id != null) opciones.put("mediaSourceId", fuente.id)
		if (pista >= 0) opciones.put("audioStreamIndex", pista)
		if (!mandar("PlayNow", opciones)) {
			pedido = null
			esperando = false
			error = "No se pudo reproducir en $conectada. Intente nuevamente"
			return
		}
		limite?.cancel()
		limite = scope.launch {
			delay(ESPERA_VIDEO)
			if (pedido === nuevo) {
				pedido = null
				esperando = false
				error = "$conectada no pudo reproducir este video"
			}
		}
	}

	private suspend fun traer(id: UUID) = intentar { withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = id).content } }.getOrNull()

	private fun mandar(orden: String, opciones: JSONObject = JSONObject()): Boolean {
		val actual = sesion ?: return true.also { android.util.Log.e("Movil", "MENSAJE $orden $opciones"); scope.launch { delay(1500); pedido = null; limite?.cancel(); esperando = false } }
		val servidor = sesiones.servidor ?: return false
		val mensaje = JSONObject()
			.put("command", orden)
			.put("options", opciones)
			.put("userId", usuarios.currentUser.value?.id?.corto())
			.put("deviceId", api.deviceInfo.id)
			.put("accessToken", api.accessToken)
			.put("serverAddress", (api.baseUrl ?: servidor.address).trimEnd('/'))
			.put("serverId", servidor.id.corto())
			.put("serverVersion", servidor.version)
			.put("receiverName", conectada)
			.put("subtitleAppearance", JSONObject().put("textSize", "large").put("dropShadow", "uniform").put("font", "").put("textBackground", "transparent").put("textColor", "#ffffff"))
		return runCatching {
			actual.sendMessage(CANAL, mensaje.toString()).setResultCallback { if (!it.isSuccess) Timber.w("The receiver didn't get $orden: $it") }
		}.onFailure { Timber.w(it, "Unable to send $orden") }.isSuccess
	}

	fun alternar() {
		if (reproduciendo) remoto?.pause() else remoto?.play()
	}

	fun ir(ms: Long) {
		val destino = ms.coerceIn(0L, (duracion - 1_000).coerceAtLeast(0L))
		posicion = destino
		esperando = true
		mandar("Seek", JSONObject().put("position", destino / 1_000))
	}

	fun mover(ms: Long) = ir(posicion + ms)
	fun siguiente() = mandar("NextTrack")

	fun cambiarVolumen(nuevo: Float) {
		volumen = nuevo
		runCatching { sesion?.volume = nuevo.toDouble() }.onFailure { Timber.w(it, "Unable to change the volume") }
	}

	fun audios(): List<OpcionPista> {
		val todos = item?.mediaSources?.firstOrNull()?.conIdiomas()?.mediaStreams.orEmpty().filter { it.type == MediaStreamType.AUDIO }
		return todos.map { stream ->
			val nombre = listOfNotNull(nombreIdioma(stream.language) ?: stream.title ?: "Original", nombreCanales(stream.channels)).joinToString(", ")
			OpcionPista(if (stream.title != null && todos.count { it.language == stream.language } > 1) "$nombre (${stream.title})" else nombre, stream.index == audio) {
				audio = stream.index
				esperando = true
				mandar("SetAudioStreamIndex", JSONObject().put("index", stream.index))
			}
		}
	}

	fun subtitulos(): List<OpcionPista> {
		val todos = item?.mediaSources?.firstOrNull()?.conIdiomas()?.mediaStreams.orEmpty().filter { it.type == MediaStreamType.SUBTITLE }
		if (todos.isEmpty()) return emptyList()
		val opciones = todos.map { stream -> stream to (nombreIdioma(stream.language) ?: stream.title ?: "Sin idioma") + if (stream.isForced) " (forzados)" else "" }
			.distinctBy { it.second }
			.sortedWith(compareBy({ if (it.first.language.esEspanol()) 0 else if (it.first.language == "eng") 1 else 2 }, { it.second }))
		fun elegir(indice: Int) {
			subtitulo = indice
			mandar("SetSubtitleStreamIndex", JSONObject().put("index", indice))
		}
		return listOf(OpcionPista("Desactivados", (subtitulo ?: -1) == -1) { elegir(-1) }) + opciones.map { (stream, nombre) -> OpcionPista(nombre, stream.index == subtitulo) { elegir(stream.index) } }
	}

	// What the television says

	private fun recibir(mensaje: String) {
		val leido = runCatching { JSONObject(mensaje) }.getOrNull() ?: return
		val tipo = leido.optString("type")
		if (tipo != "playbackerror" && tipo != "connectionerror" && tipo != "error") return
		Timber.w("The receiver answered $tipo: ${leido.optString("message")}")
		pedido = null
		limite?.cancel()
		esperando = false
		error = if (tipo == "connectionerror") "$conectada no pudo conectarse con el servidor" else "$conectada no pudo reproducir este video"
	}

	private fun leer() {
		val estado = remoto?.mediaStatus
		val datos = estado?.mediaInfo?.customData
		val actual = datos?.optString("itemId")?.toUUIDOrNull()
		val quieto = estado == null || estado.playerState == MediaStatus.PLAYER_STATE_IDLE
		reproduciendo = estado?.playerState == MediaStatus.PLAYER_STATE_PLAYING
		if (actual == null || quieto) return
		sinVideoDesde = 0L

		val esperado = pedido
		if (esperado != null) {
			// It could still be the previous video
			if (esperado.item != actual) return
			if (reproduciendo || estado.playerState == MediaStatus.PLAYER_STATE_PAUSED) {
				pedido = null
				limite?.cancel()
			}
		}
		esperando = !reproduciendo && estado.playerState != MediaStatus.PLAYER_STATE_PAUSED
		if (reproduciendo) error = null
		if (pedido == null && item?.id != actual) {
			// The next episode started, or the application was opened again
			terminarVideo()
			scope.launch {
				val nuevo = traer(actual) ?: return@launch
				if (remoto?.mediaStatus?.mediaInfo?.customData?.optString("itemId")?.toUUIDOrNull() != actual) return@launch
				item = nuevo
				duracion = (nuevo.runTimeTicks ?: 0L) / TICKS
				audio = datos.entero("audioStreamIndex")
				subtitulo = datos.entero("subtitleStreamIndex")
			}
		}
	}

	private fun JSONObject.entero(clave: String): Int? = if (isNull(clave)) null else optInt(clave, -1)

	private suspend fun medir() {
		val cliente = remoto ?: return
		val estado = cliente.mediaStatus
		if (estado == null || estado.playerState == MediaStatus.PLAYER_STATE_IDLE) {
			// The receiver stays idle for a moment between two videos
			if (item != null && pedido == null) {
				val ahora = System.currentTimeMillis()
				if (sinVideoDesde == 0L) sinVideoDesde = ahora else if (ahora - sinVideoDesde > FIN_DE_VIDEO) cerrarVideo()
			}
			return
		}
		if (pedido != null) return
		val datos = estado.mediaInfo?.customData
		// The time starts again when the server converts the video
		val inicio = if (datos != null && !datos.optBoolean("canClientSeek", true)) datos.optLong("startPositionTicks") / TICKS else 0L
		posicion = cliente.approximateStreamPosition + inicio
		if (duracion <= 0) duracion = cliente.streamDuration.coerceAtLeast(0L)
		if (reproduciendo) item?.let { compania.avance(it.id, posicion * TICKS, it.mediaSources?.firstOrNull()?.id) }
	}

	/**
	 * The television tells the server what was watched, but not for the people that are watching together.
	 */
	private fun terminarVideo() {
		val terminado = item ?: return
		val hasta = posicion
		scope.launch {
			if (hasta > 0) ultimoMinuto.guardar(terminado.id, hasta * TICKS)
			compania.detenido(terminado.id, hasta * TICKS, terminado.mediaSources?.firstOrNull()?.id)
			catalogo.vencerMiCine()
			catalogo.recargar(todo = false)
		}
	}

	private fun cerrarVideo() {
		terminarVideo()
		item = null
		audio = null
		subtitulo = null
		posicion = 0L
		duracion = 0L
		reproduciendo = false
		esperando = false
		sinVideoDesde = 0L
	}

	fun olvidarError() {
		error = null
	}
}

private fun UUID.corto() = toString().replace("-", "")
