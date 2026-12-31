package org.jellyfin.androidtv.casa

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.ComponentDialog
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import coil3.ImageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.maxBitmapSize
import coil3.request.transformations
import coil3.size.Dimension
import coil3.toBitmap
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.getQualityProfiles
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.ZoomMode
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.playback.CustomPlaybackOverlayFragment
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.PlaybackControllerContainer
import org.jellyfin.androidtv.ui.playback.VideoSpeedController
import org.jellyfin.androidtv.ui.playback.isBurningSubtitles
import org.jellyfin.androidtv.ui.playback.isUltraHd
import org.jellyfin.androidtv.ui.playback.setSubtitleIndex
import org.jellyfin.androidtv.ui.playback.subtitle.storeSubtitleDelay
import org.jellyfin.androidtv.ui.playback.subtitleDelayMs
import org.jellyfin.androidtv.util.coil.SubsetTransformation
import org.jellyfin.androidtv.util.sdk.end
import org.jellyfin.androidtv.util.sdk.start
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.trickplayApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.extensions.ticks
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

private const val OCULTAR = 5_000L
private const val REFRESCO_CONTROLES = 250L
private const val ESPERA_SALTO = 700L
private const val SALTO = 10_000L
private const val SALTO_LARGO = 30_000L
private const val REPETICIONES_LARGO = 30
private const val ENTRE_SALTOS = 100L
private const val ASENTAR = 1_500L
private const val OMITIR_VISIBLE = 9_000L
private const val CUENTA_SIGUIENTE = 10_000L
private const val FINAL_SIN_DATOS = 25_000L
private const val FINAL_MARGEN = 5_000L
private const val DESPUES_DE_CREDITOS = 30_000L
private const val DURACION_MINIMA = 300_000L
private const val AJUSTE = 500L
private const val INGLES = "Inglés"
private const val ESPERA_NOCHE = 15_000L
private const val PARTE_VISTA = 0.92f
private const val SUBIR_SUBTITULOS = 0.24f
private val HORA_TERMINA = DateTimeFormatter.ofPattern("HH:mm")

/**
 * Controls for videos of the library, with the same look as the ones for a video that is being downloaded.
 */
class ControlesCine(private val fragment: CustomPlaybackOverlayFragment, contenedor: ViewGroup) : KoinComponent {
	private enum class Boton(val texto: String, @param:DrawableRes val icono: Int?, val soloIcono: Boolean = false) {
		OMITIR("Omitir intro", R.drawable.ic_next),
		SIN_SUBTITULOS("Sin subtítulos", null),
		CON_SUBTITULOS("Con subtítulos", null),
		SUBTITULOS("Otro…", null),
		SIGUIENTE("Próximo episodio", R.drawable.ic_next),
		INICIO("Reiniciar", R.drawable.ic_loop, true),
		LUCES("Luces", R.drawable.ic_lightbulb, true),
		CASA("Casa", R.drawable.ic_house, true),
		DORMIR("Temporizador de apagado", R.drawable.ic_time, true),
		MAS("Más", R.drawable.ic_settings, true),
	}

	private val controllers by inject<PlaybackControllerContainer>()
	private val casa by inject<CasaApi>()
	private val api by inject<ApiClient>()
	private val imageLoader by inject<ImageLoader>()
	private val userPreferences by inject<UserPreferences>()

	private val controller: PlaybackController? get() = controllers.playbackController?.takeIf { it.hasFragment() }
	private val menu = MenuReproductor { abierto -> fragment.view?.findViewById<View>(R.id.exoPlayerView)?.dejarLugarMenu(abierto) }

	// For the buttons that change the subtitles without opening the menu
	private var idioma by mutableStateOf("")
	private var subtituloRapido by mutableStateOf<Int?>(null)
	private var conSubtitulos by mutableStateOf(false)
	private var columnas: () -> List<Columna> = { emptyList() }
	private var dialogo: ComponentDialog? = null

	private var item by mutableStateOf<BaseItemDto?>(null)
	private var haySiguiente by mutableStateOf(false)
	private var posicion by mutableLongStateOf(0L)
	private var duracion by mutableLongStateOf(0L)
	private var cargado by mutableFloatStateOf(0f)
	private var pausado by mutableStateOf(false)
	private var controles by mutableStateOf(false)
	private var ocultarEn = 0L
	private var boton by mutableStateOf<Boton?>(null)

	// Where the video will continue when the user stops pressing the keys
	private var buscando by mutableStateOf<Long?>(null)
	private var buscarEn = 0L
	private var asentarHasta = 0L
	private var ultimoSalto = 0L

	private var segmentos = emptyList<MediaSegmentDto>()
	private var omitible by mutableStateOf<MediaSegmentDto?>(null)
	private var omitirHasta by mutableLongStateOf(0L)
	private var ahora by mutableLongStateOf(0L)
	private var descartados = emptySet<UUID>()

	// Between 0 and 1 while the next episode is offered
	private var siguiente by mutableStateOf<Float?>(null)
	private var cuenta = 0L
	private var siguienteDescartado = false

	// The next video was requested, but it is not loaded yet
	private var cambiando = false

	// To ask at night if the tv has to be turned off
	private var reproducido = 0L
	private var preguntado: UUID? = null
	private val terminados = mutableListOf<BaseItemDto>()
	private val alTerminar by inject<Terminados>()

	init {
		contenedor.addView(
			ComposeView(contenedor.context).apply {
				isFocusable = false
				descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
				setContent { JellyfinTheme { Contenido() } }
			},
			ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
		)
		fragment.viewLifecycleOwner.lifecycleScope.launch {
			while (true) {
				actualizar()
				delay(REFRESCO_CONTROLES)
			}
		}
	}

	private val visible get() = controles || pausado || buscando != null

	fun usarSegmentos(nuevos: List<MediaSegmentDto>) {
		// The previous video could still be the known one
		controller?.let(::revisarItem)
		segmentos = nuevos
	}

	/**
	 * True when the next episode was already announced, so there is no need to ask again when the video ends.
	 */
	val sigueSolo get() = siguiente != null && !siguienteDescartado

	fun cerrar() {
		dialogo?.dismiss()
		dialogo = null
		fragment.activity?.let { alTerminar.preguntar(it, terminados.toList()) }
		terminados.clear()
	}

	/**
	 * Returns true when the tv will be turned off now, so nothing else has to be played.
	 */
	fun dormirAlTerminar(): Boolean {
		if (Dormir.modo != Dormir.Modo.AL_TERMINAR) return false
		dormir()
		return true
	}

	private fun dormir() {
		Dormir.elegir(Dormir.Modo.NO)
		terminados.clear()
		val context = fragment.context?.applicationContext
		ProcessLifecycleOwner.get().lifecycleScope.launch {
			intentar { casa.dormir() }.onFailure { error -> context?.let { Toast.makeText(it, error.mensajeCasa(), Toast.LENGTH_LONG).show() } }
		}
	}

	private fun revisarDormir(actual: PlaybackController) {
		if (Dormir.hayQueAvisar()) aviso("El dispositivo se apagará en 1 minuto. Se puede modificar en Temporizador de apagado")
		if (!Dormir.vencido) return
		dormir()
		actual.endPlayback(true)
	}

	// Wait a bit because the lights can be asked first
	private fun revisarNoche() {
		val actual = item ?: return
		val listo = actual.type == BaseItemKind.EPISODE && casa.conectada.value && duracion > DURACION_MINIMA && !pausado && buscando == null && !menu.abierto
		if (!listo || preguntado == actual.id || !fragment.isResumed || fragment.view?.hasWindowFocus() != true) return
		reproducido += REFRESCO_CONTROLES
		if (reproducido < ESPERA_NOCHE) return
		preguntado = actual.id
		if (!Dormir.convienePreguntar) return
		val context = fragment.context ?: return
		dialogo?.dismiss()
		dialogo = mostrarPregunta(
			context = context,
			icono = R.drawable.ic_time,
			titulo = "¿Apagar el televisor al finalizar?",
			detalle = "Se apagará con las luces cuando termine este episodio",
			opciones = listOf(
				"Sí, apagar" to { Dormir.elegir(Dormir.Modo.AL_TERMINAR) },
				"No por esta noche" to { Dormir.rechazar() },
			),
		)
	}

	// The end is not always reached, so the credits are enough
	private fun revisarTerminado() {
		val visto = item ?: return
		if (visto.type != BaseItemKind.MOVIE && visto.type != BaseItemKind.EPISODE) return
		if (duracion > DURACION_MINIMA && posicion > duracion * PARTE_VISTA && terminados.none { it.id == visto.id }) terminados += visto
	}

	private fun revisarItem(actual: PlaybackController) {
		val nuevo = actual.currentlyPlayingItem
		if (nuevo?.id != item?.id) {
			item = nuevo
			segmentos = emptyList()
			descartados = emptySet()
			siguienteDescartado = false
			cambiando = false
			siguiente = null
			cuenta = 0L
			buscando = null
			subtituloRapido = null
			reproducido = 0L
			omitible = null
			menu.cerrar()
			boton = null
			controles = false
		}
	}

	private fun actualizar() {
		val actual = controller ?: return
		revisarItem(actual)
		ahora = System.currentTimeMillis()
		haySiguiente = actual.hasNextItem()
		duracion = actual.duration
		pausado = actual.isPaused
		cargado = if (duracion > 0) (actual.bufferedPosition.toFloat() / duracion).coerceIn(0f, 1f) else 0f

		val destino = buscando
		if (destino != null && ahora > buscarEn) irA(destino)
		if (ahora > asentarHasta && buscando == null) posicion = actual.currentPosition

		if (controles && !pausado && buscando == null && !menu.abierto && ahora > ocultarEn) {
			controles = false
			boton = null
		}
		if (menu.abierto) menu.actualizar(columnas())
		if (visible) actualizarRapidos(actual)
		actualizarSegmento()
		actualizarSiguiente(actual)
		revisarTerminado()
		revisarNoche()
		revisarDormir(actual)
		if (boton != null && boton !in botones()) boton = null

		val subtitulos = fragment.vistaSubtitulos
		subtitulos?.translationY = if (visible) -subtitulos.height * SUBIR_SUBTITULOS else 0f
	}

	private fun actualizarRapidos(actual: PlaybackController) {
		val source = actual.currentMediaSource ?: return
		val audios = source.mediaStreams.orEmpty().filter { it.type == MediaStreamType.AUDIO }
		val audio = audios.firstOrNull { it.index == actual.audioStreamIndex } ?: audios.firstOrNull()
		idioma = audio?.let { nombreIdioma(it.language) } ?: "Original"
		val elegido = actual.subtitleStreamIndex
		conSubtitulos = elegido != -1
		subtituloRapido = when {
			elegido != -1 -> elegido
			// Keep the one that was used before turning them off
			subtituloRapido != null && source.mediaStreams.orEmpty().any { it.type == MediaStreamType.SUBTITLE && it.index == subtituloRapido } -> subtituloRapido
			else -> SubtituloInicial.mejor(source)?.takeIf { indice -> subtitulos(actual).any { it.first.index == indice } }
		}
	}

	private fun textoBoton(cual: Boton) = when (cual) {
		Boton.OMITIR -> textoOmitir(omitible?.type)
		Boton.SIN_SUBTITULOS -> idioma
		Boton.CON_SUBTITULOS -> "$idioma con subtítulos"
		Boton.SUBTITULOS -> if (subtituloRapido == null) "Audio y subtítulos" else cual.texto
		else -> cual.texto
	}

	private fun MediaSegmentDto.contiene(ms: Long) = ms >= start.inWholeMilliseconds && ms < end.inWholeMilliseconds - SALTO / 10

	private fun actualizarSegmento() {
		val actual = segmentos.firstOrNull { it.contiene(posicion) && !(it.type == MediaSegmentType.OUTRO && (haySiguiente && sonFinales(it) || llegaAlFinal(it))) }
		if (actual?.id != omitible?.id) {
			omitible = actual
			omitirHasta = System.currentTimeMillis() + OMITIR_VISIBLE
		}
	}

	// There is nothing to see after the credits
	private fun llegaAlFinal(segmento: MediaSegmentDto) = segmento.end.inWholeMilliseconds > duracion - FINAL_MARGEN

	// Sometimes the credits, or what looks like them, are followed by more scenes
	private fun sonFinales(creditos: MediaSegmentDto) = creditos.end.inWholeMilliseconds > duracion - DESPUES_DE_CREDITOS

	private fun actualizarSiguiente(actual: PlaybackController) {
		val creditos = segmentos.lastOrNull { it.type == MediaSegmentType.OUTRO && sonFinales(it) }
		val inicio = creditos?.start?.inWholeMilliseconds ?: (duracion - FINAL_SIN_DATOS)
		if (cambiando) return
		val corresponde = haySiguiente && Dormir.modo != Dormir.Modo.AL_TERMINAR && item?.type == BaseItemKind.EPISODE && duracion > DURACION_MINIMA && posicion >= inicio && buscando == null
		if (!corresponde || siguienteDescartado) {
			siguiente = null
			cuenta = 0L
			return
		}
		if (creditos == null) {
			// It could still be the last scene, so wait until the real end
			siguiente = ((posicion - inicio).toFloat() / FINAL_SIN_DATOS).coerceIn(0f, 1f)
			return
		}
		if (!pausado && !menu.abierto && dialogo?.isShowing != true) cuenta += REFRESCO_CONTROLES
		siguiente = (cuenta.toFloat() / CUENTA_SIGUIENTE).coerceIn(0f, 1f)
		if (cuenta >= CUENTA_SIGUIENTE) {
			// Nobody pressed a key, so this can also ask if someone is still watching
			cambiando = true
			actual.nextAuto()
		}
	}

	private fun pasarAlSiguiente(actual: PlaybackController) {
		siguienteDescartado = true
		siguiente = null
		controles = false
		boton = null
		actual.next()
	}

	private fun irA(destino: Long, saltarFinal: Boolean = false) {
		buscando = null
		posicion = destino
		asentarHasta = System.currentTimeMillis() + ASENTAR
		controller?.seek(destino, saltarFinal)
	}

	private fun omitir(segmento: MediaSegmentDto) {
		descartados = descartados + segmento.id
		boton = null
		controles = false
		irA(segmento.end.inWholeMilliseconds, true)
	}

	private fun mostrar() {
		controles = true
		ocultarEn = System.currentTimeMillis() + OCULTAR
	}

	private fun botones() = Boton.entries.filter {
		when (it) {
			Boton.OMITIR -> omitible != null
			Boton.SIN_SUBTITULOS, Boton.CON_SUBTITULOS -> subtituloRapido != null
			Boton.SIGUIENTE -> haySiguiente
			Boton.LUCES, Boton.CASA, Boton.DORMIR -> casa.conectada.value
			else -> true
		}
	}

	private val ofreceOmitir get() = omitible?.takeIf { !visible && !menu.abierto && ahora < omitirHasta && it.id !in descartados }

	// Keys

	fun onKey(keyCode: Int, event: KeyEvent): Boolean {
		val volver = keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_BUTTON_B
		if (volver) return event.action == KeyEvent.ACTION_DOWN && atras()

		val accion: () -> Unit = when (keyCode) {
			KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
				{ if (event.repeatCount == 0) aceptar() }
			}
			KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> ::pausar
			KeyEvent.KEYCODE_MEDIA_PLAY -> {
				{ if (pausado) pausar() }
			}
			KeyEvent.KEYCODE_MEDIA_PAUSE -> {
				{ if (!pausado) pausar() }
			}
			KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_L2 -> {
				{ saltar(-1, event.repeatCount) }
			}
			KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_R2 -> {
				{ saltar(1, event.repeatCount) }
			}
			KeyEvent.KEYCODE_MEDIA_NEXT -> {
				{ controller?.let { if (haySiguiente) pasarAlSiguiente(it) } }
			}
			KeyEvent.KEYCODE_DPAD_LEFT -> {
				{ costado(-1, event.repeatCount) }
			}
			KeyEvent.KEYCODE_DPAD_RIGHT -> {
				{ costado(1, event.repeatCount) }
			}
			KeyEvent.KEYCODE_DPAD_DOWN -> {
				{ vertical(1) }
			}
			KeyEvent.KEYCODE_DPAD_UP -> {
				{ vertical(-1) }
			}
			KeyEvent.KEYCODE_CAPTIONS, KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> ::abrirSubtitulos
			else -> return false
		}
		if (event.action == KeyEvent.ACTION_DOWN) accion()
		return true
	}

	private fun atras(): Boolean {
		val segmento = ofreceOmitir
		when {
			menu.abierto -> {
				menu.cerrar()
				mostrar()
			}
			buscando != null -> {
				buscando = null
				mostrar()
			}
			boton != null -> {
				boton = null
				mostrar()
			}
			segmento != null -> descartados = descartados + segmento.id
			siguiente != null && !siguienteDescartado -> siguienteDescartado = true
			controles && !pausado -> controles = false
			else -> return false
		}
		return true
	}

	private fun pausar() {
		controller?.playPause()
		mostrar()
	}

	private fun aceptar() {
		val actual = controller ?: return
		val elegido = boton
		val destino = buscando
		val segmento = ofreceOmitir
		when {
			menu.abierto -> {
				menu.aceptar()
				menu.actualizar(columnas())
			}
			destino != null -> irA(destino)
			elegido != null -> usar(elegido, actual)
			segmento != null -> omitir(segmento)
			siguiente != null && !siguienteDescartado -> pasarAlSiguiente(actual)
			else -> pausar()
		}
	}

	private fun costado(paso: Int, repeticiones: Int) {
		val actual = boton
		when {
			menu.abierto -> menu.costado(paso)
			actual != null -> {
				val lista = botones()
				boton = lista[(lista.indexOf(actual) + paso).coerceIn(0, lista.lastIndex)]
				mostrar()
			}
			else -> saltar(paso, repeticiones)
		}
	}

	private fun vertical(paso: Int) {
		when {
			menu.abierto -> menu.vertical(paso)
			!visible -> mostrar()
			paso < 0 -> {
				boton = null
				mostrar()
			}
			else -> {
				if (boton == null) boton = botones().first()
				mostrar()
			}
		}
	}

	private fun saltar(paso: Int, repeticiones: Int) {
		val actual = controller ?: return
		val momento = System.currentTimeMillis()
		if (menu.abierto || !actual.canSeek() || duracion <= 0 || (repeticiones > 0 && momento - ultimoSalto < ENTRE_SALTOS)) return
		ultimoSalto = momento
		val largo = if (repeticiones > REPETICIONES_LARGO) SALTO_LARGO else SALTO
		buscando = ((buscando ?: posicion) + paso * largo).coerceIn(0L, (duracion - 1_000).coerceAtLeast(0L))
		buscarEn = momento + ESPERA_SALTO
		boton = null
		mostrar()
	}

	private fun aviso(texto: String) {
		fragment.context?.let { Toast.makeText(it, texto, Toast.LENGTH_SHORT).show() }
	}

	private fun usar(cual: Boton, actual: PlaybackController) {
		val context = fragment.context ?: return
		when (cual) {
			Boton.OMITIR -> omitible?.let(::omitir)
			Boton.SIN_SUBTITULOS -> actual.setSubtitleIndex(-1)
			Boton.CON_SUBTITULOS -> subtituloRapido?.let { if (actual.subtitleStreamIndex != it) actual.setSubtitleIndex(it) }
			Boton.SUBTITULOS -> abrirSubtitulos()
			Boton.SIGUIENTE -> pasarAlSiguiente(actual)
			Boton.INICIO -> {
				boton = null
				irA(0L)
			}
			Boton.LUCES -> {
				boton = null
				fragment.viewLifecycleOwner.lifecycleScope.launch {
					aviso(intentar {
						if (casa.panel().lucesPrendidas) {
							casa.accion("apagar_luces")
							"Luces apagadas"
						} else {
							"Las luces ya están apagadas"
						}
					}.getOrElse { it.mensajeCasa() })
				}
			}
			Boton.CASA -> abrirDialogo { mostrarPanelCasa(context, casa) }
			Boton.DORMIR -> abrirDormir()
			Boton.MAS -> abrirMas(context, actual)
		}
	}

	private fun abrirDialogo(crear: () -> ComponentDialog?) {
		menu.cerrar()
		boton = null
		controles = false
		dialogo?.dismiss()
		dialogo = crear()
	}

	// Menus

	private fun abrirSubtitulos() {
		columnas = ::columnasSubtitulos
		menu.abrir(columnas(), COLUMNA_SUBTITULOS)
	}

	private fun nombreAudio(stream: MediaStream): String {
		val nombre = nombreIdioma(stream.language) ?: stream.title ?: "Original"
		if ("comment" in stream.title.orEmpty().lowercase()) return "$nombre (comentarios)"
		val titulo = stream.title?.takeIf { "latin" in it.lowercase() || "comment" in it.lowercase() || "comenta" in it.lowercase() || "descrip" in it.lowercase() }
		return listOfNotNull(if (titulo != null && titulo != nombre) "$nombre ($titulo)" else nombre, nombreCanales(stream.channels)).joinToString(", ")
	}

	/**
	 * The subtitles to choose from. Images are left out when there is a text in the same language or when they can't be shown.
	 */
	private fun subtitulos(actual: PlaybackController): List<Pair<MediaStream, String>> {
		val todos = actual.currentMediaSource?.mediaStreams.orEmpty().filter { it.type == MediaStreamType.SUBTITLE }
		val conTexto = todos.filter { it.isTextSubtitleStream }.map { nombreIdioma(it.language) }.toSet()
		val visibles = todos.filter { stream ->
			val convertir = stream.deliveryMethod == SubtitleDeliveryMethod.ENCODE
			stream.index == actual.subtitleStreamIndex || stream.isTextSubtitleStream ||
				nombreIdioma(stream.language) !in conTexto && !(convertir && actual.isUltraHd)
		}
		// The same title for different languages is the name of who made the file
		val repetidos = visibles.groupBy { it.title }.filter { (titulo, lista) -> titulo != null && lista.distinctBy { it.language }.size > 2 }.keys
		val nombres = visibles.map { it to nombreSubtitulo(it, tituloUtil = it.title !in repetidos) }
		val cuenta = mutableMapOf<String, Int>()
		val numerados = nombres.map { (stream, nombre) ->
			val numero = cuenta.merge(nombre, 1, Int::plus) ?: 1
			stream to if (numero > 1) "$nombre $numero" else nombre
		}
		val orden = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("es-AR"))
		return numerados.sortedWith(
			compareBy<Pair<MediaStream, String>> { (stream, _) ->
				when {
					stream.language.esEspanol() -> 0
					nombreIdioma(stream.language) == INGLES -> 1
					else -> 2
				}
			}.thenComparing({ if (it.first.language.esEspanol()) "" else it.second }, orden)
		)
	}

	private fun nombreSubtitulo(stream: MediaStream, tituloUtil: Boolean): String {
		val idioma = nombreIdioma(stream.language)
		val titulo = when {
			stream.isForced -> "forzados"
			tituloUtil && !stream.title.isNullOrBlank() && !stream.title.equals(idioma, ignoreCase = true) -> stream.title
			stream.isHearingImpaired -> "para personas sordas"
			else -> null
		}
		return listOfNotNull(idioma, titulo?.let { if (idioma != null) "($it)" else it }).joinToString(" ")
			.ifEmpty { stream.displayTitle ?: "Sin nombre" }
	}

	private fun columnasSubtitulos(): List<Columna> {
		val actual = controller ?: return emptyList()
		val context = fragment.context ?: return emptyList()
		val streams = actual.currentMediaSource?.mediaStreams.orEmpty()
		val audios = streams.filter { it.type == MediaStreamType.AUDIO }
		val elegido = actual.subtitleStreamIndex
		return buildList {
			add(Columna(COLUMNA_SUBTITULOS, buildList {
				add(Renglon("Desactivados", elegido == -1) { actual.setSubtitleIndex(-1) })
				for ((stream, nombre) in subtitulos(actual)) add(Renglon(nombre, stream.index == elegido) { actual.setSubtitleIndex(stream.index) })
				add(Renglon("Tamaño y color…") { abrirEstilo() })
				if (casa.conectada.value) add(Renglon("Buscar subtítulos en español…") { abrirDialogo { mostrarSubtitulos(context, casa, actual) } })
			}))
			if (audios.isNotEmpty()) add(Columna(COLUMNA_AUDIO, audios.map { audio ->
				Renglon(nombreAudio(audio), audio.index == actual.audioStreamIndex || audios.size == 1) {
					if (audio.index != actual.audioStreamIndex) actual.switchAudioStream(audio.index)
				}
			}))
			if (elegido != -1 && !actual.isBurningSubtitles) {
				fun ajustar(nuevo: Long) {
					actual.subtitleDelayMs = nuevo
					actual.storeSubtitleDelay(nuevo)
				}
				add(Columna(tituloSincronizar(actual.subtitleDelayMs), listOf(
					Renglon("Adelantar 0,5 s") { ajustar(actual.subtitleDelayMs - AJUSTE) },
					Renglon("Retrasar 0,5 s") { ajustar(actual.subtitleDelayMs + AJUSTE) },
					Renglon("Restablecer") { ajustar(0L) },
				)))
			}
		}
	}

	private fun abrirEstilo() {
		columnas = { columnasEstilo(userPreferences) { fragment.aplicarEstiloSubtitulos() } }
		menu.abrir(columnas()) { MuestraSubtitulo(userPreferences) }
	}

	private fun abrirDormir() {
		columnas = {
			listOf(Columna("Apagado automático", Dormir.Modo.entries.map { modo ->
				val texto = when {
					modo != Dormir.Modo.AL_TERMINAR -> modo.texto
					item?.type == BaseItemKind.EPISODE -> "Al finalizar este episodio"
					else -> "Al finalizar la película"
				}
				Renglon(texto, Dormir.modo == modo) {
					Dormir.elegir(modo)
					menu.cerrar()
					aviso(if (modo == Dormir.Modo.NO) "Apagado automático desactivado" else "Apagado automático: ${texto.replaceFirstChar { it.lowercase() }}")
				}
			}))
		}
		menu.abrir(columnas())
	}

	private fun abrirMas(context: Context, actual: PlaybackController) {
		val velocidad = VideoSpeedController(actual)
		val calidades = getQualityProfiles(context)
		columnas = {
			buildList {
				add(Columna("Velocidad", VideoSpeedController.SpeedSteps.entries.map { paso ->
					val nombre = if (paso == VideoSpeedController.SpeedSteps.SPEED_1_00) "Normal" else "${paso.speed}x".replace('.', ',')
					Renglon(nombre, paso == velocidad.currentSpeed) { velocidad.currentSpeed = paso }
				}))
				add(Columna("Imagen", listOf(ZoomMode.FIT to "Original", ZoomMode.AUTO_CROP to "Llenar la pantalla", ZoomMode.STRETCH to "Estirar").map { (modo, nombre) ->
					Renglon(nombre, actual.zoomMode == modo) { actual.setZoom(modo) }
				}))
				val escenas = item?.chapters.orEmpty()
				if (escenas.size > 1) add(Columna("Escenas", escenas.mapIndexed { indice, escena ->
					val desde = escena.startPositionTicks.ticks.inWholeMilliseconds
					val hasta = escenas.getOrNull(indice + 1)?.startPositionTicks?.ticks?.inWholeMilliseconds ?: Long.MAX_VALUE
					Renglon("${reloj(desde)}  ${escena.name.orEmpty()}", posicion in desde until hasta) {
						menu.cerrar()
						irA(desde)
					}
				}))
				add(Columna("Calidad máxima", calidades.map { (valor, nombre) ->
					Renglon(nombre, valor == userPreferences[UserPreferences.maxBitrate]) {
						userPreferences[UserPreferences.maxBitrate] = valor
						actual.refreshStream()
					}
				}))
			}
		}
		menu.abrir(columnas())
	}

	// Content

	@Composable
	private fun Contenido() = Box(Modifier.fillMaxSize()) {
		AnimatedVisibility(visible && !menu.abierto, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) { Cabecera() }
		AnimatedVisibility(visible && !menu.abierto, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) { Barra() }

		val omite = ofreceOmitir != null
		AnimatedVisibility(omite, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomEnd)) {
			var tipo by remember { mutableStateOf(omitible?.type) }
			omitible?.let { tipo = it.type }
			Cartel(textoOmitir(tipo), null)
		}
		val avance = siguiente.takeIf { !visible && !menu.abierto && !omite }
		AnimatedVisibility(avance != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomEnd)) {
			var ultimo by remember { mutableFloatStateOf(0f) }
			avance?.let { ultimo = it }
			Cartel(Boton.SIGUIENTE.texto, ultimo)
		}
		menu.Contenido()
	}

	private fun textoOmitir(tipo: MediaSegmentType?) = when (tipo) {
		MediaSegmentType.RECAP -> "Omitir resumen"
		MediaSegmentType.OUTRO -> "Omitir créditos"
		MediaSegmentType.PREVIEW -> "Omitir avance"
		MediaSegmentType.COMMERCIAL -> "Omitir publicidad"
		else -> Boton.OMITIR.texto
	}

	@Composable
	private fun Cartel(texto: String, avance: Float?) = Row(
		modifier = Modifier
			.padding(end = MARGEN, bottom = 48.dp)
			.clip(RoundedCornerShape(8.dp))
			.background(if (avance == null) Color.White else Color(0xFFB9B5C8))
			.drawBehind { if (avance != null) drawRect(Color.White, size = Size(size.width * avance, size.height)) }
			.padding(horizontal = 16.dp, vertical = 9.dp),
		horizontalArrangement = Arrangement.spacedBy(10.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Icon(painterResource(R.drawable.ic_next), contentDescription = null, tint = CasaColores.fondo, modifier = Modifier.size(16.dp))
		Text(texto, color = CasaColores.fondo, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
	}

	@Composable
	private fun Cabecera() = Row(
		modifier = Modifier
			.fillMaxWidth()
			.background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))
			.padding(start = MARGEN, end = MARGEN, top = 28.dp, bottom = 50.dp),
		horizontalArrangement = Arrangement.SpaceBetween,
	) {
		val actual = item
		val episodio = actual?.type == BaseItemKind.EPISODE
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
			Text((if (episodio) actual?.seriesName else actual?.name).orEmpty(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
			val detalle = if (episodio) "T${actual?.parentIndexNumber ?: 0}: E${actual?.indexNumber ?: 0}  ${actual?.name.orEmpty()}" else actual?.productionYear?.toString().orEmpty()
			Text(detalle, color = CasaColores.textoSuave, fontSize = 12.sp, maxLines = 1)
		}
		Text(LocalTime.now().format(HORA_TERMINA), color = Color.White, fontSize = 13.sp)
	}

	@Composable
	private fun Barra() = Column(
		modifier = Modifier
			.fillMaxWidth()
			.background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
			.padding(start = MARGEN, end = MARGEN, top = 50.dp, bottom = 28.dp),
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		val lugar = buscando ?: posicion
		val avance = if (duracion > 0) (lugar.toFloat() / duracion).coerceIn(0f, 1f) else 0f
		if (buscando != null) Column(
			modifier = Modifier.align(BiasAlignment.Horizontal(avance * 2 - 1)),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(6.dp),
		) {
			Miniatura(lugar)
			Text(reloj(lugar), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
		}
		Box(
			Modifier
				.fillMaxWidth()
				.height(if (boton == null) 6.dp else 4.dp)
				.clip(CircleShape)
				.background(Color.White.copy(alpha = 0.2f))
		) {
			Box(Modifier.matchParentSize().drawBehind {
				drawRect(Color.White.copy(alpha = 0.3f), size = Size(size.width * cargado, size.height))
				drawRect(CasaColores.violeta, size = Size(size.width * avance, size.height))
			})
		}
		Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(
				painterResource(if (pausado) R.drawable.ic_play else R.drawable.ic_pause),
				contentDescription = null,
				tint = Color.White,
				modifier = Modifier.size(14.dp),
			)
			Text("${reloj(lugar)} / ${reloj(duracion)}", color = Color.White, fontSize = 11.sp)
			if (duracion > 0) {
				val falta = ((duracion - lugar) / (controller?.playbackSpeed ?: 1f)).toLong()
				Text("Finaliza a las ${LocalTime.now().plus(falta, ChronoUnit.MILLIS).format(HORA_TERMINA)}", color = CasaColores.textoSuave, fontSize = 11.sp)
			}
		}
		Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			for (cual in botones()) BotonReproductor(
				texto = textoBoton(cual),
				icono = cual.icono,
				elegido = cual == boton,
				marcado = cual == Boton.SIN_SUBTITULOS && !conSubtitulos || cual == Boton.CON_SUBTITULOS && conSubtitulos,
				soloIcono = cual.soloIcono,
			)
		}
	}

	private class Cuadro(val url: String, val x: Int, val y: Int, val ancho: Int, val alto: Int)

	private fun cuadro(ms: Long): Cuadro? {
		val actual = item ?: return null
		val source = controller?.currentMediaSource ?: return null
		val sourceId = source.id?.toUUIDOrNull() ?: return null
		val info = actual.trickplay?.get(source.id)?.values?.firstOrNull() ?: return null
		val numero = (ms / info.interval).toInt()
		val porHoja = info.tileWidth * info.tileHeight
		val lugar = numero % porHoja
		return Cuadro(
			url = api.trickplayApi.getTrickplayTileImageUrl(itemId = actual.id, width = info.width, index = numero / porHoja, mediaSourceId = sourceId),
			x = lugar % info.tileWidth * info.width,
			y = lugar / info.tileWidth * info.height,
			ancho = info.width,
			alto = info.height,
		)
	}

	@Composable
	private fun Miniatura(ms: Long) {
		var imagen by remember { mutableStateOf<ImageBitmap?>(null) }
		val cuadro = cuadro(ms) ?: return
		LaunchedEffect(cuadro.url, cuadro.x, cuadro.y) {
			val context = fragment.context ?: return@LaunchedEffect
			val request = ImageRequest.Builder(context)
				.data(cuadro.url)
				.size(coil3.size.Size.ORIGINAL)
				.maxBitmapSize(coil3.size.Size(Dimension.Undefined, Dimension.Undefined))
				.httpHeaders(NetworkHeaders.Builder().set("Authorization", AuthorizationHeaderBuilder.buildHeader(
					api.clientInfo.name,
					api.clientInfo.version,
					api.deviceInfo.id,
					api.deviceInfo.name,
					api.accessToken,
				)).build())
				.transformations(SubsetTransformation(cuadro.x, cuadro.y, cuadro.ancho, cuadro.alto))
				.build()
			imageLoader.execute(request).image?.let { imagen = it.toBitmap().asImageBitmap() }
		}
		imagen?.let {
			Image(
				it,
				contentDescription = null,
				modifier = Modifier
					.height(130.dp)
					.clip(RoundedCornerShape(8.dp))
					.border(2.dp, Color.White, RoundedCornerShape(8.dp)),
			)
		}
	}
}
