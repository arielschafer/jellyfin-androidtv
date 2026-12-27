package org.jellyfin.androidtv.casa

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonColors
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.button.IconButton
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.ui.shared.toolbar.ToolbarClock
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.primaryImage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinActivityViewModel

val MARGEN = 42.dp
private val ALTO_ENCABEZADO = 34.dp
private val ALTO_LOGO = 20.dp
private val ROJO = Color(0xFFC8102E)

// The logo of Disney+ has thin lines and a lot of empty space
private const val LOGO_CALADO = "plataforma-337"
private val ALTO_AFICHE = 204.dp
private val ANCHO_AFICHE = 136.dp
private val ANCHO_ABIERTA = 362.dp
private val ALTO_FILA = 340.dp
private val SEPARACION = 10.dp
private const val AFICHES_VISIBLES = 8
private const val DURACION = 350
private const val APAGADO = 40
private const val ENCENDIDO = 180
private const val ESPERA_PRECARGA = 200L
private const val ESPERA_PREVIA = 900L

// Fast at first, with a long slow end
private val FRENADO = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private const val VER_MAS = "ver-mas"
private const val MENU_CHICO = 0.87f
private const val DURACION_MENU = 220
private const val FOCUS_RETRY_DELAY = 120L
private const val FOCO_FIRME = 8
private const val RETRY_DELAY = 5_000L

class CineFragment : Fragment() {
	companion object {
		const val SECCION = "seccion"
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
		val seccion = Seccion.entries.firstOrNull { it.name == arguments?.getString(SECCION) } ?: Seccion.INICIO
		val navigation = koinInject<NavigationRepository>()
		BackHandler { navigation.navigate(Destinations.home, replace = true) }
		JellyfinTheme {
			when (seccion) {
				Seccion.BUSCAR -> BuscarPantalla()
				Seccion.DESCARGANDO -> DescargandoPantalla()
				else -> CinePantalla(seccion)
			}
		}
	}
}

/**
 * Keeps the focused item at a fixed position, only the content behind it moves.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberPosicionFija(posicion: Dp): BringIntoViewSpec {
	val pixeles = with(LocalDensity.current) { posicion.toPx() }
	return remember(pixeles) {
		object : BringIntoViewSpec {
			override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - pixeles
		}
	}
}

private fun BaseItemKind.sePuedeReproducir() = this == BaseItemKind.EPISODE || this == BaseItemKind.MOVIE

/**
 * The background and the text change slowly when the focus moves.
 */
@Composable
private fun coloresMenu(activa: Boolean, conFoco: Boolean): ButtonColors {
	val animacion = tween<Color>(DURACION_MENU, easing = LinearOutSlowInEasing)
	val fondo by animateColorAsState(if (conFoco) Color.White else Color.White.copy(alpha = if (activa) 0.32f else 0f), animacion)
	val texto by animateColorAsState(if (conFoco) CasaColores.fondo else if (activa) Color.White else Color(0xFFDEDAF0), animacion)
	return ButtonDefaults.colors(containerColor = fondo, contentColor = texto, focusedContainerColor = fondo, focusedContentColor = texto)
}

@Composable
private fun BotonMenu(texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, activa: Boolean = false) {
	var conFoco by remember { mutableStateOf(false) }
	Button(
		onClick = onClick,
		colors = coloresMenu(activa, conFoco),
		shape = CircleShape,
		modifier = modifier.onFocusChanged { conFoco = it.hasFocus },
	) { Text(texto, fontWeight = FontWeight.Bold, maxLines = 1) }
}

@Composable
private fun IconoMenu(onClick: () -> Unit, modifier: Modifier = Modifier, activa: Boolean = false, content: @Composable () -> Unit) {
	var conFoco by remember { mutableStateOf(false) }
	IconButton(onClick = onClick, colors = coloresMenu(activa, conFoco), modifier = modifier.onFocusChanged { conFoco = it.hasFocus }) { content() }
}

@Composable
fun CineMenu(activa: Seccion, modifier: Modifier = Modifier, focusRequester: FocusRequester = remember { FocusRequester() }) {
	val navigation = koinInject<NavigationRepository>()
	val casa = koinInject<CasaApi>()
	val catalogo = koinInject<Catalogo>()
	val ajustes = koinActivityViewModel<SettingsViewModel>()
	val context = LocalContext.current
	val playback = koinInject<PlaybackHelper>()
	val scope = rememberCoroutineScope()
	var eligiendo by remember { mutableStateOf(false) }
	// The whole menu grows while it has the focus
	var conFoco by remember { mutableStateOf(false) }
	val escala = animateFloatAsState(if (conFoco) 1f else MENU_CHICO, tween(DURACION_MENU, easing = FRENADO))
	fun Modifier.crecer(origen: Float) = graphicsLayer {
		scaleX = escala.value
		scaleY = escala.value
		transformOrigin = TransformOrigin(origen, 0.5f)
	}

	Row(
		modifier = modifier
			.fillMaxWidth()
			.onFocusChanged { conFoco = it.hasFocus }
			.padding(horizontal = MARGEN, vertical = 16.dp),
		horizontalArrangement = Arrangement.SpaceBetween,
		verticalAlignment = Alignment.CenterVertically,
	) {
		Text(
			remember { casa.nombreApp },
			color = Color.White,
			fontSize = 16.sp,
			fontWeight = FontWeight.Bold,
			maxLines = 1,
			modifier = Modifier.crecer(0f),
		)
		Row(
			modifier = Modifier
				.crecer(0.5f)
				.focusProperties {
					// Always start at the current section, except when coming from the icons
					onEnter = { if (requestedFocusDirection != FocusDirection.Left) focusRequester.requestFocus() }
				}
				.focusGroup(),
			horizontalArrangement = Arrangement.spacedBy(2.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Seccion.entries.forEach { seccion ->
				val requester = if (seccion == activa) Modifier.focusRequester(focusRequester) else Modifier
				val abrir = {
					if (seccion != activa) {
						// Start at the top, the position is only kept when going back
						catalogo.ultimoFoco.remove(seccion)
						navigation.navigate(Destinations.cine(seccion), replace = true)
					}
				}
				if (seccion == Seccion.BUSCAR) {
					IconoMenu(onClick = abrir, activa = seccion == activa, modifier = requester) {
						Icon(painterResource(R.drawable.ic_search), contentDescription = seccion.texto)
					}
				} else {
					BotonMenu(seccion.texto, onClick = abrir, activa = seccion == activa, modifier = requester)
				}
			}
			BotonMenu("Casa", onClick = {
				if (casa.conectada.value) mostrarPanelCasa(context, casa)
				else ajustes.show()
			})
		}
		Row(
			modifier = Modifier.crecer(1f),
			horizontalArrangement = Arrangement.spacedBy(6.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			IconoMenu(
				onClick = {
					if (!eligiendo) {
						eligiendo = true
						scope.launch {
							val sorpresa = intentar { catalogo.sorpresa() }.getOrNull()
							if (sorpresa == null) Toast.makeText(context, "No hay contenido disponible", Toast.LENGTH_SHORT).show()
							else {
								Toast.makeText(context, "Reproduciendo: ${sorpresa.first.nombre}", Toast.LENGTH_LONG).show()
								playback.retrieveAndPlay(sorpresa.second.id, false, context)
							}
							eligiendo = false
						}
					}
				},
			) {
				Icon(painterResource(R.drawable.ic_dado), contentDescription = "Reproducción aleatoria")
			}
			IconoMenu(
				onClick = {
					Toast.makeText(context, "Actualizando el catálogo…", Toast.LENGTH_SHORT).show()
					scope.launch {
						catalogo.olvidar()
						catalogo.recargar(todo = true)
						Toast.makeText(context, "Actualizando el catálogo…", Toast.LENGTH_SHORT).show()
					}
				},
			) {
				Icon(painterResource(R.drawable.ic_loop), contentDescription = "Actualizar el catálogo")
			}
			val usuario by koinInject<UserRepository>().currentUser.collectAsState()
			usuario?.let { actual ->
				val perfiles = koinInject<Perfiles>()
				val api = koinInject<ApiClient>()
				IconoMenu(onClick = perfiles::elegir) {
					val acompanantes by perfiles.compania.actuales.collectAsState()
					Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
						AvatarPerfil(actual.name.orEmpty(), actual.primaryImage?.getUrl(api), 20.dp, 5.dp)
						for (otro in acompanantes) AvatarPerfil(otro.nombre, otro.imagen, 20.dp, 5.dp)
					}
				}
			}
			IconoMenu(onClick = { ajustes.show() }) {
				Icon(painterResource(R.drawable.ic_settings), contentDescription = "Ajustes")
			}
			ToolbarClock()
		}
	}
}

/**
 * Actions for a title, shared by all screens.
 */
@Composable
fun rememberAbrirTitulo(): Pair<(Titulo) -> Unit, (Titulo) -> Unit> {
	val navigation = koinInject<NavigationRepository>()
	val playback = koinInject<PlaybackHelper>()
	val catalogo = koinInject<Catalogo>()
	val fichas = koinInject<Fichas>()
	val gustos = koinInject<Gustos>()
	val context = LocalContext.current
	val scope = rememberCoroutineScope()

	val abrir: (Titulo) -> Unit = { titulo ->
		val item = titulo.item
		when {
			item == null -> if (titulo.tipo != null && titulo.tmdb != null) navigation.navigate(Destinations.detalle(titulo.tipo, titulo.tmdb))
			item.type == BaseItemKind.BOX_SET || item.collectionType == CollectionType.TVSHOWS || item.collectionType == CollectionType.MOVIES ->
				navigation.navigate(Destinations.verTodo(Catalogo.BIBLIOTECA + item.id, titulo.nombre, Seccion.MI_CINE))
			item.type == BaseItemKind.COLLECTION_FOLDER || item.type == BaseItemKind.USER_VIEW -> navigation.navigate(Destinations.libraryBrowser(item))
			item.type == BaseItemKind.EPISODE || titulo.progreso != null && item.type.sePuedeReproducir() -> playback.retrieveAndPlay(item.id, false, context)
			titulo.tipo != null -> navigation.navigate(Destinations.detalle(titulo.tipo, titulo.tmdb, item.id))
			else -> navigation.navigate(Destinations.itemDetails(item.id))
		}
	}
	val mantener: (Titulo) -> Unit = { titulo ->
		val item = titulo.item
		when {
			titulo.estado == EstadoTitulo.DESCARGABLE || titulo.estado == EstadoTitulo.SIN_ESTRENAR -> elegirCalidad(context, titulo.nombre) { calidad -> scope.launch { pedirTitulo(context, catalogo, titulo, calidad) } }
			item != null && (item.type == BaseItemKind.EPISODE || titulo.progreso != null) -> mostrarMenuTitulo(context, titulo.nombre, listOf(
				"Ver la ficha" to {
					val serie = item.seriesId
					if (item.type == BaseItemKind.EPISODE && serie != null) navigation.navigate(Destinations.detalle(TipoTitulo.SERIE, null, serie))
					else navigation.navigate(Destinations.detalle(TipoTitulo.PELICULA, titulo.tmdb, item.id))
				},
				"Ver desde el inicio" to { fichas.reproducirDesdeElInicio(context, item) },
				"Quitar de Seguir viendo" to {
					gustos.ocultar(item)
					if (titulo.tmdb != null || item.seriesId != null) scope.launch {
						val clave = item.seriesId?.let(catalogo::serieTmdb)?.let { "${TipoTitulo.SERIE.ruta}:$it" } ?: titulo.clave
						if (':' in clave) catalogo.algoritmo.dejado(clave, titulo.nombre)
					}
					catalogo.recargar(todo = false)
				},
			))
			item?.type == BaseItemKind.EPISODE && item.seriesId != null -> navigation.navigate(Destinations.detalle(TipoTitulo.SERIE, null, item.seriesId))
			item != null && titulo.tipo != null -> navigation.navigate(Destinations.detalle(titulo.tipo, titulo.tmdb, item.id))
			item != null && titulo.tipo == null -> navigation.navigate(Destinations.itemDetails(item.id))
			else -> Unit
		}
	}
	return abrir to mantener
}

suspend fun pedirTitulo(context: Context, catalogo: Catalogo, titulo: Titulo, calidad: Calidad): Boolean {
	val tipo = titulo.tipo ?: return false
	val tmdb = titulo.tmdb ?: return false
	val resultado = intentar { catalogo.descargar(tipo, tmdb, if (tipo == TipoTitulo.SERIE) 1 else null, calidad) }
	val ok = resultado.getOrDefault(false)
	val mensaje = when {
		resultado.isFailure -> resultado.exceptionOrNull()?.mensajeCasa()
		!ok -> "No se pudo solicitar ${titulo.nombre}"
		titulo.estado == EstadoTitulo.SIN_ESTRENAR -> "${titulo.nombre}: descarga programada al estreno"
		else -> "Descargando ${titulo.nombre}"
	}
	Toast.makeText(context, mensaje, Toast.LENGTH_LONG).show()
	return ok
}

@Composable
fun CinePantalla(seccion: Seccion) {
	val catalogo = koinInject<Catalogo>()
	val userRepository = koinInject<UserRepository>()
	val navigation = koinInject<NavigationRepository>()
	val version by catalogo.version.collectAsState()
	var filas by remember(seccion) { mutableStateOf(catalogo.ultimas(seccion)) }
	var error by remember(seccion) { mutableStateOf<String?>(null) }

	LaunchedEffect(seccion, version) {
		// The server can only be used after the session is restored
		userRepository.currentUser.filterNotNull().first()

		val anteriores = filas
		while (true) {
			val resultado = intentar {
				catalogo.filas(seccion).collect { nuevas ->
					error = null
					// Keep the rows that are already visible until their replacement is loaded
					val claves = nuevas.map { it.clave }.toSet()
					filas = nuevas + anteriores.filter { it.clave !in claves }
				}
				filas = catalogo.ultimas(seccion)
			}
			if (resultado.isSuccess) break
			if (filas.isEmpty()) error = "Sin conexión con Jellyfin. Reintentando…"
			delay(RETRY_DELAY)
		}
	}

	if (seccion == Seccion.INICIO) PrimerosGustos(filas.any { it.clave == Catalogo.TOP })

	val gustos = koinInject<Gustos>()
	val context = LocalContext.current
	LaunchedEffect(filas.firstOrNull()) {
		val nuevos = filas.firstOrNull { it.clave == "seguir" }?.titulos.orEmpty().filter { it.etiqueta != null }.mapNotNull { it.item }
		for (nuevo in gustos.sinAvisar(nuevos).take(2)) {
			Toast.makeText(context, "Nuevo episodio disponible: ${nuevo.seriesName}: T${nuevo.parentIndexNumber}: E${nuevo.indexNumber}", Toast.LENGTH_LONG).show()
		}
	}

	PantallaFilas(
		pantalla = seccion,
		filas = filas,
		error = error,
		version = version,
		ultimoFoco = { catalogo.ultimoFoco[seccion] },
		onFoco = { fila, titulo -> catalogo.ultimoFoco[seccion] = fila to titulo },
		onVerMas = { fila -> navigation.navigate(Destinations.verTodo(fila.clave, fila.titulo, seccion)) },
	) { requester -> CineMenu(seccion, focusRequester = requester) }
}

/**
 * Runs an action when the up key is held, the repeated keys after that are ignored.
 */
@Composable
fun Modifier.mantenerArriba(accion: () -> Unit): Modifier {
	val actual by rememberUpdatedState(accion)
	var saltando by remember { mutableStateOf(false) }
	return onPreviewKeyEvent { event ->
		when {
			event.key != Key.DirectionUp -> false
			event.type != KeyEventType.KeyDown -> saltando.also { saltando = false }
			event.nativeKeyEvent.repeatCount == 0 -> {
				saltando = false
				false
			}
			else -> {
				if (!saltando) {
					saltando = true
					actual()
				}
				true
			}
		}
	}
}

/**
 * Rows of titles below a menu. Takes care of the focus when the screen is opened, loaded again or used again.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PantallaFilas(
	pantalla: Any,
	filas: List<Fila>,
	error: String?,
	version: Int,
	ultimoFoco: () -> Pair<String, String>?,
	onFoco: (fila: String, titulo: String) -> Unit,
	onVerMas: (Fila) -> Unit,
	menu: @Composable (FocusRequester) -> Unit,
) {
	val listState = rememberLazyListState()
	val focusRequester = remember { FocusRequester() }
	val menuRequester = remember { FocusRequester() }
	val scope = rememberCoroutineScope()
	val (abrir, mantener) = rememberAbrirTitulo()
	var enfocado by remember(pantalla) { mutableStateOf(false) }
	var conFoco by remember(pantalla) { mutableStateOf(false) }

	// The same view can be used again when going back from a video, nobody gives the focus back in that case
	var vuelta by remember(pantalla) { mutableIntStateOf(0) }
	val lifecycle = LocalLifecycleOwner.current.lifecycle
	LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
		conFoco = false
		vuelta++
	}

	// The position to focus, stays the same while the screen is visible
	val focoInicial = remember(pantalla, vuelta) { ultimoFoco() }
	val versionInicial = remember(pantalla) { version }

	val foco = focoInicial?.takeIf { (fila, titulo) -> filas.any { it.clave == fila && (titulo == VER_MAS && it.verMas || it.titulos.any { it.clave == titulo }) } }
		?: filas.firstOrNull()?.let { fila -> fila.titulos.firstOrNull()?.let { fila.clave to it.clave } }

	// The focused title can disappear when the rows are loaded again
	LaunchedEffect(version, foco?.first) {
		if (version == versionInicial) return@LaunchedEffect
		delay(FOCUS_RETRY_DELAY)
		runCatching { focusRequester.requestFocus(FocusDirection.Enter) }
	}

	LaunchedEffect(foco, vuelta) {
		if (conFoco || foco == null) return@LaunchedEffect
		listState.scrollToItem(filas.indexOfFirst { it.clave == foco.first }.coerceAtLeast(0))
		// The window can refuse focus while the app is starting, so keep trying until a card has focus or a button is used
		// The focus is given to the menu when the previous screen is removed, so make sure that it stays in the card
		var firme = 0
		while (!conFoco) {
			withFrameNanos { }
			if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) break
			if (!enfocado) {
				firme = 0
				runCatching { focusRequester.requestFocus(FocusDirection.Enter) }
			}
			delay(FOCUS_RETRY_DELAY)
			if (enfocado && ++firme >= FOCO_FIRME) conFoco = true
		}
	}

	Box(
		Modifier
			.fillMaxSize()
			.background(CasaColores.fondo)
			.onPreviewKeyEvent {
				// The key that closed the previous screen can be released in this one
				if (it.type == KeyEventType.KeyDown) conFoco = true
				false
			}
			.mantenerArriba {
				runCatching { menuRequester.requestFocus() }
				scope.launch { listState.scrollToItem(0) }
			}
	) {
		val vertical = rememberPosicionFija(ALTO_ENCABEZADO)
		val previa = rememberVistaPrevia()
		CompositionLocalProvider(LocalBringIntoViewSpec provides vertical, LocalVistaPrevia provides previa) {
			LazyColumn(
				state = listState,
				contentPadding = PaddingValues(bottom = 200.dp),
				modifier = Modifier
					.fillMaxSize()
					.padding(top = 70.dp)
					.onFocusChanged { enfocado = it.hasFocus }
					.focusRestorer()
					.focusGroup(),
			) {
				items(filas, key = { it.clave }, contentType = { "fila" }) { fila ->
					FilaTitulos(
						fila = fila,
						inicial = focoInicial?.takeIf { it.first == fila.clave }?.second,
						requester = { clave -> focusRequester.takeIf { foco?.first == fila.clave && foco.second == clave } },
						onFocus = { clave -> onFoco(fila.clave, clave) },
						onClick = abrir,
						onLongClick = mantener,
						onVerMas = { onVerMas(fila) },
					)
				}
			}
		}

		if (filas.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
			if (error != null) Text(error, color = CasaColores.textoSuave, fontSize = 16.sp)
			else CircularProgressIndicator(Modifier.size(36.dp), color = CasaColores.violeta)
		}

		menu(menuRequester)
	}
}

@Composable
fun Fondo(titulo: Titulo?) {
	Box(Modifier.fillMaxSize()) {
		Crossfade(
			targetState = titulo?.fondo,
			animationSpec = tween(500),
			modifier = Modifier
				.align(Alignment.TopEnd)
				.width(720.dp)
				.height(405.dp),
		) { url ->
			if (url != null) AsyncImage(
				model = url,
				contentDescription = null,
				contentScale = ContentScale.Crop,
				modifier = Modifier.fillMaxSize(),
			)
		}
		Box(
			Modifier
				.align(Alignment.TopEnd)
				.width(720.dp)
				.height(405.dp)
				.background(Brush.horizontalGradient(0f to CasaColores.fondo, 0.35f to CasaColores.fondo.copy(alpha = 0.72f), 0.75f to Color.Transparent))
				.background(Brush.verticalGradient(0f to CasaColores.fondo.copy(alpha = 0.75f), 0.3f to Color.Transparent, 0.55f to Color.Transparent, 1f to CasaColores.fondo))
		)
	}
}

/**
 * A row of posters. The frame for the selected title always stays at the start of the row, the posters slide behind it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FilaTitulos(
	fila: Fila,
	inicial: String?,
	requester: (clave: String) -> FocusRequester?,
	onFocus: (clave: String) -> Unit,
	onClick: (Titulo) -> Unit,
	onLongClick: (Titulo) -> Unit,
	onVerMas: () -> Unit,
) {
	val previa = LocalVistaPrevia.current
	val context = LocalContext.current
	val density = LocalDensity.current
	val total = fila.titulos.size + if (fila.verMas) 1 else 0
	fun claveDe(indice: Int) = fila.titulos.getOrNull(indice)?.clave ?: VER_MAS

	var elegida by rememberSaveable { mutableStateOf(inicial ?: claveDe(0)) }
	val indice = when (elegida) {
		VER_MAS -> total - 1
		else -> fila.titulos.indexOfFirst { it.clave == elegida }.coerceAtLeast(0)
	}
	var conTecla by remember { mutableStateOf(false) }
	val posicion = remember { Animatable(indice.toFloat()) }
	var enfocada by remember { mutableStateOf(false) }
	val foco = animateFloatAsState(if (enfocada) 1f else 0f, tween(DURACION, easing = FRENADO))
	val conMarco by remember { derivedStateOf { foco.value > 0f } }

	// The frame goes dark, changes its content and lights up again
	var mostrado by remember { mutableIntStateOf(indice) }
	val luz = remember { Animatable(1f) }

	LaunchedEffect(indice) {
		if (conTecla) posicion.animateTo(indice.toFloat(), tween(DURACION, easing = FRENADO))
		else posicion.snapTo(indice.toFloat())
	}
	LaunchedEffect(indice) {
		if (mostrado != indice) {
			luz.animateTo(0f, tween(APAGADO, easing = LinearEasing))
			mostrado = indice
		}
		luz.animateTo(1f, tween(ENCENDIDO, easing = LinearOutSlowInEasing))
	}
	LaunchedEffect(indice, enfocada) {
		if (!enfocada) return@LaunchedEffect
		delay(ESPERA_PRECARGA)
		for (cercano in listOf(indice + 1, indice + 2, indice - 1)) fila.titulos.getOrNull(cercano)?.let { titulo ->
			pedidoImagen(context, density, titulo.fondo ?: titulo.imagen, ANCHO_ABIERTA, ALTO_AFICHE)?.let(SingletonImageLoader.get(context)::enqueue)
		}
		delay(ESPERA_PREVIA)
		try {
			fila.titulos.getOrNull(indice)?.let { previa?.mostrar(it) }
			awaitCancellation()
		} finally {
			previa?.parar()
		}
	}

	val marco = fila.titulos.firstNotNullOfOrNull { requester(it.clave) } ?: requester(VER_MAS)
	val primera by remember { derivedStateOf { floor(posicion.value).toInt() - 1 } }

	Column(Modifier.height(ALTO_FILA)) {
		Box(
			modifier = Modifier
				.height(ALTO_ENCABEZADO)
				.padding(start = MARGEN),
			contentAlignment = Alignment.CenterStart,
		) {
			Logo(logoFila(fila.clave), fila.titulo, if (fila.clave == LOGO_CALADO) ALTO_ENCABEZADO - 5.dp else ALTO_LOGO, alfa = if (enfocada) 1f else 0.75f) {
				Text(
					fila.titulo,
					color = if (enfocada) Color.White else Color(0xFFBDBAC8),
					fontSize = 17.sp,
					fontWeight = FontWeight.Bold,
					maxLines = 1,
				)
			}
		}
		Box(
			Modifier
				.fillMaxWidth()
				.height(ALTO_AFICHE)
				.clipToBounds()
		) {
			// A few posters more than visible, so they are ready before they appear
			for (numero in primera.coerceAtLeast(0)..(primera + AFICHES_VISIBLES).coerceAtMost(total - 1)) key(claveDe(numero)) {
				Afiche(
					titulo = fila.titulos.getOrNull(numero),
					modifier = Modifier.offset {
						val distancia = numero - posicion.value
						val paso = (ANCHO_AFICHE + SEPARACION).toPx()
						val extra = (ANCHO_ABIERTA - ANCHO_AFICHE).toPx() * foco.value
						val x = MARGEN.toPx() + distancia * paso + if (distancia > 0f) extra else 0f
						IntOffset(x.roundToInt(), 0)
					},
				)
			}
			Box(
				modifier = Modifier
					.padding(start = MARGEN)
					.layout { measurable, _ ->
						val ancho = ANCHO_AFICHE + (ANCHO_ABIERTA - ANCHO_AFICHE) * foco.value
						val placeable = measurable.measure(Constraints.fixed(ancho.roundToPx(), ALTO_AFICHE.roundToPx()))
						layout(placeable.width, placeable.height) { placeable.place(0, 0) }
					}
					.graphicsLayer { alpha = foco.value }
					.clip(RoundedCornerShape(8.dp))
					.bordeFoco { 1f }
					.background(Color.Black)
					.then(if (marco != null) Modifier.focusRequester(marco) else Modifier)
					.onFocusChanged {
						enfocada = it.isFocused
						if (it.isFocused) onFocus(claveDe(indice))
					}
					.onPreviewKeyEvent { event ->
						val paso = when (event.key) {
							Key.DirectionLeft -> -1
							Key.DirectionRight -> 1
							else -> return@onPreviewKeyEvent false
						}
						val nuevo = (indice + paso).coerceIn(0, total - 1)
						if (event.type == KeyEventType.KeyDown && nuevo != indice) {
							conTecla = true
							elegida = claveDe(nuevo)
							onFocus(elegida)
						}
						// Stay in the row when there are no more titles
						true
					}
					.combinedClickable(
						interactionSource = remember { MutableInteractionSource() },
						indication = null,
						onLongClick = { fila.titulos.getOrNull(indice)?.let(onLongClick) },
						onClick = { fila.titulos.getOrNull(indice)?.let(onClick) ?: onVerMas() },
					)
			) {
				if (conMarco) Box(
					Modifier
						.wrapContentWidth(Alignment.Start, unbounded = true)
						.graphicsLayer { alpha = luz.value }
				) {
					val titulo = fila.titulos.getOrNull(mostrado)
					if (titulo != null) Panoramica(titulo) else VerMas(Modifier.size(ANCHO_ABIERTA, ALTO_AFICHE))
				}
			}
		}
		if (conMarco) fila.titulos.getOrNull(mostrado)?.let {
			Descripcion(it, Modifier.graphicsLayer { alpha = luz.value * foco.value })
		}
	}
}

@Composable
private fun VerMas(modifier: Modifier = Modifier) = Column(
	modifier = modifier.background(CasaColores.control),
	verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
	horizontalAlignment = Alignment.CenterHorizontally,
) {
	Icon(painterResource(R.drawable.ic_casa_mas), contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
	Text("Ver más", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Descripcion(original: Titulo, modifier: Modifier = Modifier) {
	val titulo = original.enCastellano()
	Column(
		modifier = modifier
			.padding(start = MARGEN + 4.dp, top = 9.dp)
			.width(540.dp),
		verticalArrangement = Arrangement.spacedBy(5.dp),
	) {
		Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
			val estado = when (titulo.estado) {
				EstadoTitulo.DISPONIBLE -> titulo.detalle.takeIf { titulo.progreso != null || titulo.item?.type == BaseItemKind.EPISODE }
				EstadoTitulo.DESCARGABLE -> "Disponible para descargar"
				else -> titulo.detalle
			}
			iconoEstado(titulo.estado)?.let {
				Icon(painterResource(it), contentDescription = null, tint = colorEstado(titulo), modifier = Modifier.size(15.dp))
			}
			val origen = rememberOrigen(original)
			val temporadas = temporadas(original)
			if (!estado.isNullOrBlank()) Text(estado, color = colorEstado(titulo), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
			if (origen != null) {
				if (!estado.isNullOrBlank()) Text("•", color = Color(0xFFDEDAF0), fontSize = 13.sp)
				LogoOrigen(origen, 13.dp) { Text(origen.nombre, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
			}
			Text(
				(if (estado.isNullOrBlank() && origen == null) "" else "•  ") + (titulo.datos.take(1) + listOfNotNull(temporadas) + titulo.datos.drop(1)).joinToString("  •  "),
				color = Color(0xFFDEDAF0),
				fontSize = 13.sp,
				fontWeight = FontWeight.Bold,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
		}
		Text(
			textoEnCastellano(titulo.resumen),
			color = Color(0xFFDEDAF0),
			fontSize = 14.sp,
			lineHeight = 18.sp,
			maxLines = 3,
			overflow = TextOverflow.Ellipsis,
		)
	}
}

/**
 * Draws a border on top of the content. The color is only read while drawing, so animating it is cheap.
 */
fun Modifier.bordeFoco(alpha: () -> Float) = drawWithContent {
	drawContent()
	val visible = alpha()
	if (visible > 0f) {
		val radio = CornerRadius(8.dp.toPx())
		drawRoundRect(CasaColores.fondo, alpha = visible, cornerRadius = radio, style = Stroke(9.dp.toPx()))
		drawRoundRect(Color.White, alpha = visible, cornerRadius = radio, style = Stroke(5.dp.toPx()))
	}
}

/**
 * Request an image with the exact size of its card, so it is decoded only once and as small as possible.
 */
@Composable
fun rememberImagen(url: String?, ancho: Dp, alto: Dp): ImageRequest? {
	val context = LocalContext.current
	val density = LocalDensity.current
	return remember(url) { pedidoImagen(context, density, url, ancho, alto) }
}

private fun pedidoImagen(context: Context, density: Density, url: String?, ancho: Dp, alto: Dp): ImageRequest? {
	if (url == null) return null
	return with(density) {
		ImageRequest.Builder(context)
			.data(url)
			.size(ancho.roundToPx(), alto.roundToPx())
			.precision(Precision.INEXACT)
			.build()
	}
}

/**
 * A poster in a row, or the button to see all titles when there is no title.
 */
@Composable
private fun Afiche(titulo: Titulo?, modifier: Modifier = Modifier) {
	val forma = modifier
		.size(ANCHO_AFICHE, ALTO_AFICHE)
		.clip(RoundedCornerShape(8.dp))
	if (titulo == null) return VerMas(forma)

	var cargada by remember(titulo.afiche) { mutableStateOf(false) }
	Box(forma.background(CasaColores.control)) {
		AsyncImage(
			model = rememberImagen(titulo.afiche ?: titulo.imagen, ANCHO_AFICHE, ALTO_AFICHE),
			onSuccess = { cargada = true },
			contentDescription = titulo.nombre,
			contentScale = ContentScale.Crop,
			modifier = Modifier.fillMaxSize(),
		)
		if (titulo.afiche == null || !cargada) Text(
			titulo.nombre,
			color = Color.White,
			fontSize = 14.sp,
			fontWeight = FontWeight.Bold,
			maxLines = 3,
			modifier = Modifier
				.align(Alignment.BottomStart)
				.padding(10.dp),
		)
		Insignia(titulo, Modifier.align(Alignment.TopEnd))
		Progreso(titulo, Modifier.align(Alignment.BottomCenter))
		if (titulo.puesto != null) Puesto(titulo.puesto, Modifier.align(Alignment.BottomStart))
		else if (titulo.etiqueta != null && titulo.progreso == null) Etiqueta(titulo.etiqueta, Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp))
	}
}

@Composable
private fun Etiqueta(texto: String, modifier: Modifier = Modifier) = Text(
	texto,
	color = Color.White,
	fontSize = 11.sp,
	fontWeight = FontWeight.Bold,
	maxLines = 1,
	modifier = modifier
		.background(ROJO, RoundedCornerShape(4.dp))
		.padding(horizontal = 7.dp, vertical = 2.dp),
)

/**
 * The position in the list, as a big number with an outline.
 */
@Composable
private fun Puesto(numero: Int, modifier: Modifier = Modifier) = Box(
	modifier
		.fillMaxWidth()
		.height(120.dp)
		.background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))),
	contentAlignment = Alignment.BottomStart,
) {
	val estilo = TextStyle(fontSize = 104.sp, lineHeight = 104.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.08).em)
	val lugar = Modifier
		.padding(start = 6.dp)
		.offset(y = 16.dp)
	BasicText(numero.toString(), style = estilo.copy(color = CasaColores.fondo), modifier = lugar)
	BasicText(numero.toString(), style = estilo.copy(color = Color.White, drawStyle = Stroke(7f, join = StrokeJoin.Round)), modifier = lugar)
}

@Composable
private fun Panoramica(original: Titulo, modifier: Modifier = Modifier) {
	val titulo = original.enCastellano(pedir = false)
	Box(
		modifier
			.requiredSize(ANCHO_ABIERTA, ALTO_AFICHE)
			.background(CasaColores.control)
	) {
		AsyncImage(
			model = rememberImagen(titulo.fondo ?: titulo.imagen, ANCHO_ABIERTA, ALTO_AFICHE),
			contentDescription = null,
			contentScale = ContentScale.Crop,
			modifier = Modifier.fillMaxSize(),
		)
		VideoPrevio(original, ANCHO_ABIERTA, ALTO_AFICHE)
		Box(
			Modifier
				.fillMaxSize()
				.background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f)))
		)
		val abajo = Modifier
			.align(Alignment.BottomStart)
			.padding(start = 14.dp, end = 14.dp, bottom = if (titulo.progreso != null) 22.dp else 12.dp)
		if (titulo.logo != null) AsyncImage(
			model = rememberImagen(titulo.logo, 150.dp, 58.dp),
			contentDescription = null,
			contentScale = ContentScale.Fit,
			alignment = Alignment.BottomStart,
			modifier = abajo.size(150.dp, 58.dp),
		) else Text(
			titulo.nombre,
			color = Color.White,
			fontSize = 22.sp,
			lineHeight = 24.sp,
			fontWeight = FontWeight.Bold,
			maxLines = 2,
			overflow = TextOverflow.Ellipsis,
			modifier = abajo.width(300.dp),
		)
		val etiqueta = titulo.puesto?.let { "N.º $it de hoy" } ?: titulo.etiqueta
		if (etiqueta != null) Etiqueta(etiqueta, Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 12.dp))
	}
}

/**
 * Poster for the grids.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AficheGrilla(
	titulo: Titulo,
	ancho: Dp,
	alto: Dp,
	onClick: () -> Unit,
	onLongClick: () -> Unit,
	modifier: Modifier = Modifier,
	onFocus: () -> Unit = {},
	mostrarVisto: Boolean = false,
) {
	var cargada by remember(titulo.afiche) { mutableStateOf(false) }
	var focused by remember { mutableStateOf(false) }
	val foco = animateFloatAsState(if (focused) 1f else 0f, tween(120))
	Box(
		modifier
			.size(ancho, alto)
			.clip(RoundedCornerShape(8.dp))
			.bordeFoco { foco.value }
			.background(CasaColores.control)
			.onFocusChanged {
				focused = it.isFocused
				if (it.isFocused) onFocus()
			}
			.combinedClickable(remember { MutableInteractionSource() }, indication = null, onLongClick = onLongClick, onClick = onClick)
	) {
		AsyncImage(
			model = rememberImagen(titulo.afiche ?: titulo.imagen, ancho, alto),
			onSuccess = { cargada = true },
			contentDescription = titulo.nombre,
			contentScale = ContentScale.Crop,
			modifier = Modifier.fillMaxSize(),
		)
		if (titulo.afiche == null || !cargada) Text(
			titulo.nombre,
			color = Color.White,
			fontSize = 14.sp,
			fontWeight = FontWeight.Bold,
			maxLines = 3,
			modifier = Modifier
				.align(Alignment.BottomStart)
				.padding(10.dp),
		)
		Insignia(titulo, Modifier.align(Alignment.TopEnd))
		if (mostrarVisto && titulo.item?.userData?.played == true) Box(
			modifier = Modifier
				.align(Alignment.TopEnd)
				.padding(6.dp)
				.size(22.dp)
				.background(CasaColores.fondo.copy(alpha = 0.85f), RoundedCornerShape(6.dp)),
			contentAlignment = Alignment.Center,
		) { Icon(painterResource(R.drawable.ic_check), contentDescription = "Vista", tint = CasaColores.violeta, modifier = Modifier.size(15.dp)) }
		Progreso(titulo, Modifier.align(Alignment.BottomCenter))
	}
}

@Composable
private fun Insignia(titulo: Titulo, modifier: Modifier = Modifier) {
	val icono = iconoEstado(titulo.estado) ?: return
	Box(
		modifier
			.padding(6.dp)
			.size(25.dp)
			.background(CasaColores.fondo.copy(alpha = 0.85f), RoundedCornerShape(8.dp)),
		contentAlignment = Alignment.Center,
	) {
		Icon(
			painterResource(icono),
			contentDescription = null,
			tint = if (titulo.estado == EstadoTitulo.PEDIDO || titulo.estado == EstadoTitulo.AGENDADO) CasaColores.amarillo else Color.White,
			modifier = Modifier.size(17.dp),
		)
	}
}

@Composable
private fun Progreso(titulo: Titulo, modifier: Modifier = Modifier) {
	val progreso = titulo.progreso ?: return
	Box(
		modifier
			.padding(8.dp)
			.fillMaxWidth()
			.height(4.dp)
			.clip(CircleShape)
			.background(Color.White.copy(alpha = 0.35f))
	) {
		Box(
			Modifier
				.fillMaxWidth(progreso.coerceIn(0f, 1f))
				.height(4.dp)
				.background(if (titulo.estado == EstadoTitulo.PEDIDO) CasaColores.amarillo else CasaColores.violeta)
		)
	}
}

fun iconoEstado(estado: EstadoTitulo) = when (estado) {
	EstadoTitulo.DESCARGABLE -> R.drawable.ic_casa_nube
	EstadoTitulo.SIN_ESTRENAR -> R.drawable.ic_casa_calendario
	EstadoTitulo.AGENDADO -> R.drawable.ic_casa_agendado
	EstadoTitulo.PEDIDO -> R.drawable.ic_casa_nube
	EstadoTitulo.DISPONIBLE -> null
}

fun colorEstado(titulo: Titulo) = when (titulo.estado) {
	EstadoTitulo.PEDIDO, EstadoTitulo.AGENDADO -> CasaColores.amarillo
	else -> Color(0xFFDEDAF0)
}
