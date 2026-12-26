package org.jellyfin.androidtv.casa

import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.koin.android.ext.android.inject
import timber.log.Timber

/**
 * Plays a video while it is still being downloaded. The server waits when a part is not available yet.
 */
@OptIn(UnstableApi::class)
class VivoFragment : Fragment() {
	companion object {
		const val DIRECCION = "direccion"
		const val NOMBRE = "nombre"
		const val DETALLE = "detalle"
		const val ORIGEN = "origen"

		private const val ESPERA_DATOS = 900_000
		private const val ESPERA_CONEXION = 8_000
		private const val SALTO = 10_000L
		private const val MARGEN_FINAL = 15_000L
		private const val OCULTAR = 5_000L
		private const val REFRESCO_ESTADO = 6
		private const val AJUSTE = 500L
		private const val PAUSA_SUBTITULO = 80L
		private const val SUBTITULOS_ARRIBA = 0.34f
		private const val RENGLONES_ANTES = 4
		private const val SUBTITULOS = "Subtítulos"
		private val CASTELLANO = Locale.forLanguageTag("es-AR")

		private const val ESPERA_BUSQUEDA = 70_000
		private val IMAGENES = listOf("pgs", "vobsub", "dvbsubs")

		// Where each video was left, only until the app is closed
		private val posiciones = mutableMapOf<String, Long>()
	}

	private val navigationRepository by inject<NavigationRepository>()
	private val direccion get() = arguments?.getString(DIRECCION).orEmpty()
	private var player: ExoPlayer? = null
	private val casa by inject<CasaApi>()

	// What is shown: a track of the file, the same track translated, or a file found on the internet
	private sealed interface Opcion {
		data object Ninguno : Opcion
		data object Encontrado : Opcion
		data class DelArchivo(val id: String) : Opcion
		data class Traducido(val id: String) : Opcion
	}

	private enum class Boton(val texto: String, @param:DrawableRes val icono: Int) {
		SUBTITULOS("Audio y subtítulos", R.drawable.ic_subtitles),
		INICIO("Ver desde el inicio", R.drawable.ic_loop),
		LUCES("Apagar las luces", R.drawable.ic_lightbulb),
	}

	private class Renglon(val texto: String, val marcado: Boolean = false, val accion: () -> Unit)
	private class Columna(val titulo: String, val renglones: List<Renglon>)

	private var opcion: Opcion = Opcion.Ninguno
	private var tocado = false
	private var subtitulosElegidos = false
	private var subtitulos: SubtitleView? = null
	private var propios: SubtitleView? = null
	private var encontrado: SubtituloPropio? = null
	private var traductor: TraductorEnVivo? = null
	private var traductorListo = false
	private var traduccion: Job? = null
	private var desfase by mutableLongStateOf(0L)
	private var menu by mutableStateOf<List<Columna>?>(null)
	private var columna by mutableIntStateOf(0)
	private var filas by mutableStateOf(emptyList<Int>())

	// The selected button below the progress bar, or none while the bar is used
	private var boton by mutableStateOf<Boton?>(null)
	private var ocultarEn = 0L

	private var posicion by mutableLongStateOf(0L)
	private var duracion by mutableLongStateOf(0L)
	private var disponible by mutableFloatStateOf(0f)
	private var pausado by mutableStateOf(false)
	private var esperando by mutableStateOf(true)
	private var controles by mutableStateOf(true)

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val context = requireContext()
		val nuevo = ExoPlayer.Builder(context)
			.setRenderersFactory(DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON))
			.setMediaSourceFactory(DefaultMediaSourceFactory(
				DefaultHttpDataSource.Factory().setConnectTimeoutMs(ESPERA_CONEXION).setReadTimeoutMs(ESPERA_DATOS)
			))
			.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
			.build()
		player = nuevo
		nuevo.trackSelectionParameters = nuevo.trackSelectionParameters.buildUpon().setPreferredAudioLanguages("es-419", "es-MX", "es").build()
		nuevo.addListener(listener)
		nuevo.setMediaItem(MediaItem.fromUri(direccion), posiciones[direccion] ?: 0L)
		nuevo.prepare()
		nuevo.play()

		val completo = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
		return object : FrameLayout(context) {
			override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(
				MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
				MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(heightMeasureSpec), MeasureSpec.EXACTLY),
			)
		}.apply {
			setBackgroundColor(android.graphics.Color.BLACK)
			keepScreenOn = true
			isFocusable = true
			isFocusableInTouchMode = true
			descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
			setOnKeyListener { _, keyCode, event -> onKey(keyCode, event) }
			addView(PlayerView(context).apply {
				useController = false
				player = nuevo
				subtitulos = subtitleView?.also(::estilo)
			}, completo)
			addView(SubtitleView(context).also {
				estilo(it)
				propios = it
			}, completo)
			addView(ComposeView(context).apply {
				setContent { JellyfinTheme { Controles() } }
			}, completo)
		}
	}

	private fun estilo(view: SubtitleView) {
		view.setApplyEmbeddedStyles(false)
		view.setStyle(CaptionStyleCompat(
			android.graphics.Color.WHITE,
			android.graphics.Color.TRANSPARENT,
			android.graphics.Color.TRANSPARENT,
			CaptionStyleCompat.EDGE_TYPE_OUTLINE,
			android.graphics.Color.BLACK,
			null,
		))
	}

	private fun ubicarSubtitulos() {
		val altura = if (controles || pausado) SUBTITULOS_ARRIBA else SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION
		subtitulos?.setBottomPaddingFraction(altura)
		propios?.setBottomPaddingFraction(altura)
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		view.requestFocus()
		mostrarControles()
		requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, volver)
		viewLifecycleOwner.lifecycleScope.launch {
			var vuelta = 0
			while (true) {
				if (vuelta++ % REFRESCO_ESTADO == 0) launch { actualizarDisponible() }
				player?.let {
					posicion = it.currentPosition
					duracion = it.duration.coerceAtLeast(0L)
				}
				if (controles && !pausado && !esperando && menu == null && System.currentTimeMillis() > ocultarEn) {
					controles = false
					boton = null
				}
				ubicarSubtitulos()
				delay(1_000)
			}
		}
		viewLifecycleOwner.lifecycleScope.launch {
			while (true) {
				if (opcion == Opcion.Encontrado) player?.let { mostrarPropio(encontrado?.texto(it.currentPosition - desfase)) }
				delay(PAUSA_SUBTITULO)
			}
		}
	}

	// Closes the menu first, and only then the video
	private val volver = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() {
			if (menu != null) menu = null else boton = null
			mostrarControles()
			actualizarVolver()
		}
	}

	private fun actualizarVolver() {
		volver.isEnabled = menu != null || boton != null
	}

	private var textoPropio: String? = null

	private fun mostrarPropio(texto: String?) {
		if (texto == textoPropio) return
		textoPropio = texto
		propios?.setCues(if (texto.isNullOrBlank()) emptyList() else listOf(Cue.Builder().setText(texto).build()))
	}

	override fun onPause() {
		super.onPause()
		player?.pause()
	}

	override fun onResume() {
		super.onResume()
		view?.requestFocus()
	}

	override fun onDestroyView() {
		player?.let {
			posiciones[direccion] = it.currentPosition
			it.release()
		}
		player = null
		subtitulos = null
		propios = null
		traductor?.cerrar()
		traductor = null
		super.onDestroyView()
	}

	private val listener = object : Player.Listener {
		override fun onPlaybackStateChanged(playbackState: Int) {
			esperando = playbackState == Player.STATE_BUFFERING
			if (playbackState == Player.STATE_ENDED) {
				posiciones.remove(direccion)
				player?.seekTo(0)
				cerrar()
			}
		}

		override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
			pausado = !playWhenReady
		}

		override fun onTracksChanged(tracks: Tracks) {
			if (menu != null) armarMenu()
			if (subtitulosElegidos || tracks.isEmpty) return
			subtitulosElegidos = true
			val audio = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }?.getTrackFormat(0)?.language
			val castellano = opcionesDelArchivo(tracks).firstOrNull { it.formato().language.esEspanol() }
			val traducible = opcionesDelArchivo(tracks).firstOrNull { it.idioma() != null }
			when {
				audio.esEspanol() -> usar(Opcion.Ninguno)
				castellano != null -> usar(Opcion.DelArchivo(castellano.mediaTrackGroup.id))
				else -> {
					usar(traducible?.let { Opcion.Traducido(it.mediaTrackGroup.id) } ?: Opcion.Ninguno)
					buscarSubtitulo(avisar = traducible == null)
				}
			}
		}

		override fun onCues(cueGroup: CueGroup) = traducir(cueGroup)

		override fun onPlayerError(error: PlaybackException) {
			Timber.w(error, "Unable to play unfinished download")
			context?.let { Toast.makeText(it, "No se puede seguir por ahora. Probá de nuevo en unos minutos", Toast.LENGTH_LONG).show() }
			cerrar()
		}
	}

	private fun String?.esEspanol() = this != null && (startsWith("es") || startsWith("spa"))

	private fun Tracks.Group.formato() = getTrackFormat(0)

	/**
	 * The language to translate from, null when it is not possible because it has no text or is already in Spanish.
	 */
	private fun Tracks.Group.idioma(): String? {
		val formato = formato()
		val tipo = "${formato.sampleMimeType} ${formato.codecs}"
		if (IMAGENES.any { it in tipo }) return null
		return idiomaTraducible(formato.language?.takeIf { it != C.LANGUAGE_UNDETERMINED } ?: "en")
	}

	private fun opcionesDelArchivo(tracks: Tracks) = tracks.groups.filter {
		it.type == C.TRACK_TYPE_TEXT && it.isTrackSupported(0) && it.formato().selectionFlags and C.SELECTION_FLAG_FORCED == 0
	}

	private fun usar(nueva: Opcion) {
		opcion = nueva
		traduccion?.cancel()
		mostrarPropio(null)
		val id = when (nueva) {
			is Opcion.DelArchivo -> nueva.id
			is Opcion.Traducido -> nueva.id
			else -> null
		}
		val actual = player ?: return
		val grupo = actual.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.mediaTrackGroup.id == id }
		actual.trackSelectionParameters = actual.trackSelectionParameters.buildUpon()
			.clearOverridesOfType(C.TRACK_TYPE_TEXT)
			.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, grupo == null)
			.apply { if (grupo != null) addOverride(TrackSelectionOverride(grupo.mediaTrackGroup, 0)) }
			.build()
		if (nueva is Opcion.Traducido) grupo?.idioma()?.let(::prepararTraductor)
		mostrarDelArchivo()
	}

	// The original text is shown until the translator is ready
	private fun mostrarDelArchivo() {
		subtitulos?.visibility = if (opcion is Opcion.Traducido && traductorListo) View.INVISIBLE else View.VISIBLE
	}

	private fun prepararTraductor(idioma: String) {
		traductor?.cerrar()
		traductorListo = false
		val nuevo = TraductorEnVivo(idioma)
		traductor = nuevo
		viewLifecycleOwner.lifecycleScope.launch {
			val listo = intentar { nuevo.preparar() }.isSuccess
			if (traductor !== nuevo) return@launch
			traductorListo = listo
			player?.let { traducir(it.currentCues) }
			mostrarDelArchivo()
		}
	}

	private fun traducir(cueGroup: CueGroup) {
		if (opcion !is Opcion.Traducido) return
		val texto = cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n").trim()
		traduccion?.cancel()
		if (texto.isEmpty() || !traductorListo) return mostrarPropio(null)
		traduccion = viewLifecycleOwner.lifecycleScope.launch {
			mostrarPropio(intentar { traductor?.traducir(texto) }.getOrNull() ?: texto)
		}
	}

	private fun buscarSubtitulo(avisar: Boolean) = viewLifecycleOwner.lifecycleScope.launch {
		val respuesta = intentar {
			casa.script("cine_descargas", buildJsonObject {
				put("paso", "subtitulo")
				put("origen", arguments?.getString(ORIGEN).orEmpty())
				put("hash", direccion.substringAfterLast('/').uppercase())
			}, timeout = ESPERA_BUSQUEDA)
		}.getOrNull()
		val subtitulo = respuesta?.takeIf { it.booleano("ok") }?.texto("texto")
			?.let { withContext(Dispatchers.Default) { SubtituloPropio.leer(it) } }
			?.takeUnless { it.vacio }
		if (subtitulo == null) {
			if (avisar) aviso(respuesta?.texto("mensaje") ?: "No encontré subtítulos")
			return@launch
		}
		encontrado = subtitulo
		if (menu != null) armarMenu()
		// A subtitle for another version is often out of sync, so the translation is better
		val distinto = (respuesta.numero("parecido") ?: 0) < 0
		if (tocado) return@launch
		if (!distinto || opcion == Opcion.Ninguno) {
			usar(Opcion.Encontrado)
			aviso(if (distinto) "Subtítulo de Subdivx para otra versión. Si está corrido, ajustalo en Audio y subtítulos" else "Subtítulo de Subdivx")
		}
	}

	private fun aviso(texto: String) {
		context?.let { Toast.makeText(it, texto, Toast.LENGTH_LONG).show() }
	}

	private fun nombreIdioma(idioma: String?) = idioma?.takeIf { it != C.LANGUAGE_UNDETERMINED }
		?.let { Locale.forLanguageTag(it).getDisplayLanguage(CASTELLANO) }
		?.replaceFirstChar { it.uppercase() }

	private fun nombreSubtitulo(formato: Format): String {
		val idioma = nombreIdioma(formato.language)
		val etiqueta = formato.label?.takeIf { it.isNotBlank() && !it.equals(idioma, ignoreCase = true) }
		return listOfNotNull(idioma, etiqueta?.let { if (idioma != null) "($it)" else it }).joinToString(" ").ifEmpty { "Sin nombre" }
	}

	private fun nombreAudio(formato: Format): String {
		val canales = when (formato.channelCount) {
			1 -> "mono"
			2 -> "estéreo"
			6 -> "5.1"
			8 -> "7.1"
			else -> null
		}
		return listOfNotNull(nombreIdioma(formato.language) ?: formato.label ?: "Original", canales).joinToString(", ")
	}

	private fun usarAudio(grupo: Tracks.Group) {
		val actual = player ?: return
		actual.trackSelectionParameters = actual.trackSelectionParameters.buildUpon()
			.setOverrideForType(TrackSelectionOverride(grupo.mediaTrackGroup, 0))
			.build()
	}

	private fun opcionesSubtitulos(tracks: Tracks): List<Pair<Opcion, String>> {
		val propias = opcionesDelArchivo(tracks)
		val traducible = propias.firstOrNull { it.idioma() != null }
		return buildList {
			add(Opcion.Ninguno to "Desactivados")
			if (encontrado != null) add(Opcion.Encontrado to "Español (Subdivx)")
			val (castellano, otros) = propias.partition { it.formato().language.esEspanol() }
			for (grupo in castellano) add(Opcion.DelArchivo(grupo.mediaTrackGroup.id) to nombreSubtitulo(grupo.formato()))
			if (traducible != null) {
				val idioma = nombreIdioma(traducible.formato().language)?.lowercase() ?: "inglés"
				add(Opcion.Traducido(traducible.mediaTrackGroup.id) to "Español (traducido del $idioma)")
			}
			for (grupo in otros) add(Opcion.DelArchivo(grupo.mediaTrackGroup.id) to nombreSubtitulo(grupo.formato()))
		}
	}

	private fun abrirMenu() {
		armarMenu()
		val columnas = menu ?: return
		filas = columnas.map { columna -> columna.renglones.indexOfFirst { it.marcado }.coerceAtLeast(0) }
		columna = columnas.indexOfFirst { it.titulo == SUBTITULOS }.coerceAtLeast(0)
		actualizarVolver()
	}

	private fun armarMenu() {
		val tracks = player?.currentTracks ?: return
		val audios = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isTrackSupported(0) }
		menu = buildList {
			if (audios.isNotEmpty()) add(Columna("Audio", audios.map { grupo ->
				Renglon(nombreAudio(grupo.formato()), grupo.isSelected) { usarAudio(grupo) }
			}))
			add(Columna(SUBTITULOS, opcionesSubtitulos(tracks).map { (cual, nombre) ->
				Renglon(nombre, cual == opcion) {
					tocado = true
					usar(cual)
				}
			}))
			// Only possible for the file that is shown by the app itself
			if (opcion == Opcion.Encontrado) add(Columna(
				if (desfase == 0L) "Sincronizar" else String.format(CASTELLANO, "Sincronizar (%+.1f s)", desfase / 1_000f),
				listOf(
					Renglon("Mostrar antes") { desfase -= AJUSTE },
					Renglon("Mostrar después") { desfase += AJUSTE },
					Renglon("Volver a cero") { desfase = 0L },
				),
			))
		}.also { columnas ->
			filas = columnas.mapIndexed { indice, columna -> (filas.getOrNull(indice) ?: 0).coerceAtMost(columna.renglones.lastIndex) }
			columna = columna.coerceAtMost(columnas.lastIndex)
		}
	}

	private fun usarBoton(cual: Boton) = when (cual) {
		Boton.SUBTITULOS -> abrirMenu()
		Boton.INICIO -> {
			player?.seekTo(0)
			boton = null
		}
		Boton.LUCES -> {
			viewLifecycleOwner.lifecycleScope.launch {
				intentar { casa.accion("apagar_luces") }.onFailure { aviso(it.mensajeCasa()) }
			}
			boton = null
		}
	}

	private suspend fun actualizarDisponible() {
		val hash = direccion.substringAfterLast('/')
		intentar {
			withContext(Dispatchers.IO) {
				val connection = URL(direccion.substringBefore("/v/") + "/estado").openConnection() as HttpURLConnection
				connection.connectTimeout = ESPERA_CONEXION
				connection.readTimeout = ESPERA_CONEXION
				try {
					connection.inputStream.use { it.readBytes().decodeToString() }
				} finally {
					connection.disconnect()
				}
			}
		}.onSuccess { texto ->
			val video = Json.parseToJsonElement(texto).jsonObject.objeto("videos")?.objeto(hash) ?: return@onSuccess
			val total = video.texto("total")?.toFloatOrNull() ?: return@onSuccess
			if (total > 0) disponible = ((video.texto("listo")?.toFloatOrNull() ?: 0f) / total).coerceIn(0f, 1f)
		}
	}

	private fun mostrarControles() {
		controles = true
		ubicarSubtitulos()
		ocultarEn = System.currentTimeMillis() + OCULTAR
	}

	private fun saltar(cambio: Long) {
		val actual = player ?: return
		val total = actual.duration.takeIf { it > 0 } ?: return
		// Don't go to a part that is not available yet
		val limite = if (disponible >= 1f) total - 1_000 else (total * disponible).toLong() - MARGEN_FINAL
		val destino = actual.currentPosition + cambio
		if (cambio > 0 && destino > limite) {
			Toast.makeText(requireContext(), "Esa parte todavía no bajó", Toast.LENGTH_SHORT).show()
			return
		}
		actual.seekTo(destino.coerceAtLeast(0L))
		posicion = actual.currentPosition
	}

	private val botones get() = Boton.entries.filter { it != Boton.LUCES || casa.conectada.value }

	private fun onKey(keyCode: Int, event: KeyEvent): Boolean {
		val accion: () -> Unit = when (keyCode) {
			KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> ::aceptar
			KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> ::pausar
			KeyEvent.KEYCODE_MEDIA_REWIND -> {
				{ saltar(-SALTO) }
			}
			KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
				{ saltar(SALTO) }
			}
			KeyEvent.KEYCODE_DPAD_LEFT -> {
				{ costado(-1) }
			}
			KeyEvent.KEYCODE_DPAD_RIGHT -> {
				{ costado(1) }
			}
			KeyEvent.KEYCODE_DPAD_DOWN -> {
				{ vertical(1) }
			}
			KeyEvent.KEYCODE_DPAD_UP -> {
				{ vertical(-1) }
			}
			KeyEvent.KEYCODE_CAPTIONS -> ::abrirMenu
			else -> return false
		}
		if (event.action == KeyEvent.ACTION_DOWN) {
			mostrarControles()
			accion()
			actualizarVolver()
		}
		return true
	}

	private fun pausar() {
		player?.let { it.playWhenReady = !it.playWhenReady }
	}

	private fun aceptar() {
		val columnas = menu
		val actual = boton
		when {
			columnas != null -> {
				columnas.getOrNull(columna)?.renglones?.getOrNull(filas.getOrElse(columna) { 0 })?.accion?.invoke()
				armarMenu()
			}
			actual != null -> usarBoton(actual)
			else -> pausar()
		}
	}

	private fun costado(paso: Int) {
		val columnas = menu
		val actual = boton
		when {
			columnas != null -> columna = (columna + paso).coerceIn(0, columnas.lastIndex)
			actual != null -> boton = botones[(botones.indexOf(actual) + paso).coerceIn(0, botones.lastIndex)]
			else -> saltar(SALTO * paso)
		}
	}

	private fun vertical(paso: Int) {
		val columnas = menu
		when {
			columnas != null -> filas = filas.mapIndexed { indice, fila ->
				if (indice == columna) (fila + paso).coerceIn(0, columnas[indice].renglones.lastIndex) else fila
			}
			paso < 0 -> boton = null
			boton == null -> boton = botones.first()
		}
	}

	private fun cerrar() {
		view?.post { if (isAdded) navigationRepository.goBack() }
	}

	@Composable
	private fun Controles() = Box(Modifier.fillMaxSize()) {
		if (esperando) Column(
			modifier = Modifier.align(Alignment.Center),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(14.dp),
		) {
			CircularProgressIndicator(Modifier.size(40.dp), color = CasaColores.violeta)
			Text("Esperando que baje…", color = Color.White, fontSize = 15.sp)
		}
		AnimatedVisibility((controles || pausado) && menu == null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
					.padding(start = MARGEN, end = MARGEN, top = 60.dp, bottom = 28.dp),
				verticalArrangement = Arrangement.spacedBy(8.dp),
			) {
				Text(arguments?.getString(NOMBRE).orEmpty(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
				Text(arguments?.getString(DETALLE).orEmpty(), color = CasaColores.textoSuave, fontSize = 15.sp, maxLines = 1)
				Box(
					Modifier
						.fillMaxWidth()
						.height(6.dp)
						.clip(CircleShape)
						.background(Color.White.copy(alpha = 0.2f))
				) {
					Box(Modifier.fillMaxWidth(disponible).height(6.dp).background(Color.White.copy(alpha = 0.4f)))
					Box(Modifier.fillMaxWidth(if (duracion > 0) (posicion.toFloat() / duracion).coerceIn(0f, 1f) else 0f).height(6.dp).background(CasaColores.violeta))
				}
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
					Icon(
						painterResource(if (pausado) R.drawable.ic_play else R.drawable.ic_pause),
						contentDescription = null,
						tint = Color.White,
						modifier = Modifier.size(18.dp),
					)
					Text("${reloj(posicion)} / ${reloj(duracion)}", color = Color.White, fontSize = 14.sp)
					if (disponible < 1f) Text("Descargado ${(disponible * 100).toInt()}%", color = CasaColores.textoSuave, fontSize = 14.sp)
				}
				Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					for (cual in botones) {
						val elegido = cual == boton
						val color = if (elegido) CasaColores.fondo else Color.White
						Row(
							modifier = Modifier
								.clip(CircleShape)
								.background(if (elegido) Color.White else Color.Transparent)
								.padding(horizontal = 14.dp, vertical = 8.dp),
							horizontalArrangement = Arrangement.spacedBy(8.dp),
							verticalAlignment = Alignment.CenterVertically,
						) {
							Icon(painterResource(cual.icono), contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
							Text(cual.texto, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
						}
					}
				}
			}
		}
		AnimatedVisibility(menu != null, enter = fadeIn(), exit = fadeOut()) {
			// Keep the last content while it disappears
			var visible by remember { mutableStateOf(menu.orEmpty()) }
			menu?.let { visible = it }
			Menu(visible)
		}
	}

	@Composable
	private fun Menu(columnas: List<Columna>) = Row(
		modifier = Modifier
			.fillMaxSize()
			.background(Color.Black.copy(alpha = 0.82f))
			.padding(start = 90.dp, end = 60.dp, top = 56.dp, bottom = 30.dp),
		horizontalArrangement = Arrangement.spacedBy(36.dp),
	) {
		columnas.forEachIndexed { indice, actual ->
			val fila = filas.getOrElse(indice) { 0 }
			val listState = rememberLazyListState((fila - RENGLONES_ANTES).coerceAtLeast(0))
			LaunchedEffect(fila) { listState.animateScrollToItem((fila - RENGLONES_ANTES).coerceAtLeast(0)) }
			Column(Modifier.weight(if (actual.titulo == SUBTITULOS) 1.3f else 1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
				Text(
					actual.titulo,
					color = if (indice == columna) Color.White else CasaColores.textoSuave,
					fontSize = 22.sp,
					fontWeight = FontWeight.Bold,
					maxLines = 1,
					modifier = Modifier.padding(start = 40.dp),
				)
				LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 60.dp)) {
					itemsIndexed(actual.renglones) { numero, renglon ->
						val elegido = indice == columna && numero == fila
						val color = when {
							elegido -> CasaColores.fondo
							renglon.marcado -> Color.White
							else -> CasaColores.textoSuave
						}
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.clip(RoundedCornerShape(8.dp))
								.background(if (elegido) Color.White else Color.Transparent)
								.padding(horizontal = 12.dp, vertical = 9.dp),
							horizontalArrangement = Arrangement.spacedBy(10.dp),
							verticalAlignment = Alignment.CenterVertically,
						) {
							Box(Modifier.size(18.dp)) {
								if (renglon.marcado) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
							}
							Text(
								renglon.texto,
								color = color,
								fontSize = 17.sp,
								fontWeight = if (renglon.marcado) FontWeight.Bold else FontWeight.Normal,
								maxLines = 1,
								overflow = TextOverflow.Ellipsis,
							)
						}
					}
				}
			}
		}
	}

	private fun reloj(ms: Long): String {
		val segundos = ms / 1_000
		return if (segundos >= 3_600) String.format(Locale.ROOT, "%d:%02d:%02d", segundos / 3_600, segundos / 60 % 60, segundos % 60)
		else String.format(Locale.ROOT, "%d:%02d", segundos / 60, segundos % 60)
	}
}
