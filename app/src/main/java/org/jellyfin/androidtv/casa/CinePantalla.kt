package org.jellyfin.androidtv.casa

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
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
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.button.IconButton
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.ui.shared.toolbar.ToolbarClock
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinActivityViewModel

val MARGEN = 42.dp
private val ALTO_ENCABEZADO = 34.dp
private val ANCHO_PANTALLA = 960.dp
private val ALTO_AFICHE = 204.dp
private val ANCHO_AFICHE = 136.dp
private val ANCHO_ABIERTA = 362.dp
private val ALTO_FILA = 340.dp
private const val DURACION = 240
private const val ESPERA_APERTURA = 130L
private const val VER_MAS = "ver-mas"
private const val FOCUS_RETRY_DELAY = 120L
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
			if (seccion == Seccion.BUSCAR) BuscarPantalla()
			else CinePantalla(seccion)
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

@Composable
fun CineMenu(activa: Seccion, modifier: Modifier = Modifier) {
	val navigation = koinInject<NavigationRepository>()
	val casa = koinInject<CasaApi>()
	val ajustes = koinActivityViewModel<SettingsViewModel>()
	val context = LocalContext.current
	val focusRequester = remember { FocusRequester() }
	val colores = ButtonDefaults.colors(
		containerColor = Color.Transparent,
		contentColor = Color(0xFFDEDAF0),
		focusedContainerColor = Color.White,
		focusedContentColor = CasaColores.fondo,
	)
	val coloresActiva = colores.copy(containerColor = Color.White.copy(alpha = 0.22f), contentColor = Color.White)

	Box(
		modifier
			.fillMaxWidth()
			.padding(horizontal = MARGEN, vertical = 16.dp)
	) {
		Text(
			"Jellyfin",
			color = Color.White,
			fontSize = 16.sp,
			fontWeight = FontWeight.Bold,
			modifier = Modifier.align(Alignment.CenterStart),
		)
		Row(
			modifier = Modifier
				.align(Alignment.Center)
				.focusRestorer(focusRequester)
				.focusGroup(),
			horizontalArrangement = Arrangement.spacedBy(4.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Seccion.entries.forEach { seccion ->
				val color = if (seccion == activa) coloresActiva else colores
				val requester = if (seccion == activa) Modifier.focusRequester(focusRequester) else Modifier
				val abrir = {
					if (seccion != activa) navigation.navigate(Destinations.cine(seccion), replace = true)
				}
				if (seccion == Seccion.BUSCAR) {
					IconButton(onClick = abrir, colors = color, modifier = requester) {
						Icon(painterResource(R.drawable.ic_search), contentDescription = seccion.texto)
					}
				} else {
					Button(onClick = abrir, colors = color, shape = CircleShape, modifier = requester) {
						Text(seccion.texto, fontWeight = FontWeight.Bold, maxLines = 1)
					}
				}
			}
			Button(
				onClick = {
					if (casa.conectada.value) mostrarPanelCasa(context, casa)
					else ajustes.show()
				},
				colors = colores,
				shape = CircleShape,
			) { Text("Casa", fontWeight = FontWeight.Bold, maxLines = 1) }
		}
		Row(
			modifier = Modifier.align(Alignment.CenterEnd),
			horizontalArrangement = Arrangement.spacedBy(10.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			IconButton(onClick = { ajustes.show() }, colors = colores) {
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
	val context = LocalContext.current
	val scope = rememberCoroutineScope()

	val abrir: (Titulo) -> Unit = { titulo ->
		val item = titulo.item
		when {
			item == null -> if (titulo.tipo != null && titulo.tmdb != null) navigation.navigate(Destinations.detalle(titulo.tipo, titulo.tmdb))
			item.type == BaseItemKind.COLLECTION_FOLDER || item.type == BaseItemKind.USER_VIEW -> navigation.navigate(Destinations.libraryBrowser(item))
			item.type == BaseItemKind.EPISODE || titulo.progreso != null && item.type.sePuedeReproducir() -> playback.retrieveAndPlay(item.id, false, context)
			titulo.tipo != null -> navigation.navigate(Destinations.detalle(titulo.tipo, titulo.tmdb, item.id))
			else -> navigation.navigate(Destinations.itemDetails(item.id))
		}
	}
	val mantener: (Titulo) -> Unit = { titulo ->
		val item = titulo.item
		when {
			titulo.estado == EstadoTitulo.DESCARGABLE || titulo.estado == EstadoTitulo.SIN_ESTRENAR -> scope.launch { pedirTitulo(context, catalogo, titulo) }
			item?.type == BaseItemKind.EPISODE && item.seriesId != null -> navigation.navigate(Destinations.detalle(TipoTitulo.SERIE, null, item.seriesId))
			item != null && titulo.tipo != null -> navigation.navigate(Destinations.detalle(titulo.tipo, titulo.tmdb, item.id))
			item != null && titulo.tipo == null -> navigation.navigate(Destinations.itemDetails(item.id))
			else -> Unit
		}
	}
	return abrir to mantener
}

suspend fun pedirTitulo(context: Context, catalogo: Catalogo, titulo: Titulo): Boolean {
	val tipo = titulo.tipo ?: return false
	val tmdb = titulo.tmdb ?: return false
	val resultado = intentar { catalogo.descargar(tipo, tmdb, if (tipo == TipoTitulo.SERIE) 1 else null) }
	val ok = resultado.getOrDefault(false)
	val mensaje = when {
		resultado.isFailure -> resultado.exceptionOrNull()?.mensajeCasa()
		!ok -> "No se pudo pedir ${titulo.nombre}"
		titulo.estado == EstadoTitulo.SIN_ESTRENAR -> "${titulo.nombre} se va a bajar cuando salga"
		else -> "Descargando ${titulo.nombre}"
	}
	Toast.makeText(context, mensaje, Toast.LENGTH_LONG).show()
	return ok
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CinePantalla(seccion: Seccion) {
	val catalogo = koinInject<Catalogo>()
	val userRepository = koinInject<UserRepository>()
	val listState = rememberLazyListState()
	val focusRequester = remember { FocusRequester() }
	val (abrir, mantener) = rememberAbrirTitulo()

	LaunchedEffect(Unit) {
		if (!probado) kotlinx.coroutines.GlobalScope.launch {
			probado = true
			val frases = listOf("TEN YEARS LATER", "<i>My love.</i>", "-Get her!\n-Hey, where are you going?", "I have spent ten years in this prison\nwaiting for the day I could see you again.", "{\\an8}Can you believe that? She bit my ear.", "THE COUNTESS OF MONTE CRISTO", "He was arrested on his wedding day.", "Come on, keep moving.")
			fun srt(n: Int) = (0 until n).joinToString("\n\n") { "${it + 1}\n00:00:0${it % 10},000 --> 00:00:0${it % 10},900\n${frases[it % frases.size]}" }
			val r = intentar { Traductor.traducir(srt(8), "en") { android.util.Log.i("TRADUCTOR", it) } }
			r.getOrNull()?.lines()?.filter { it.isNotBlank() && "-->" !in it }?.forEach { android.util.Log.i("TRADUCTOR", it) }
			r.exceptionOrNull()?.let { android.util.Log.e("TRADUCTOR", "error", it) }
			val t = System.currentTimeMillis()
			intentar { Traductor.traducir(srt(500), "en") { m -> if (m.endsWith("0%")) android.util.Log.i("TRADUCTOR", "largo $m ${System.currentTimeMillis() - t} ms") } }
			android.util.Log.i("TRADUCTOR", "500 en ${System.currentTimeMillis() - t} ms")
		}
	}
	var filas by remember(seccion) { mutableStateOf(catalogo.ultimas(seccion)) }
	var error by remember(seccion) { mutableStateOf<String?>(null) }
	val navigation = koinInject<NavigationRepository>()
	var enfocado by remember(seccion) { mutableStateOf(false) }
	var conFoco by remember(seccion) { mutableStateOf(false) }

	// The position to focus, stays the same for the whole lifetime of the screen
	val focoInicial = remember(seccion) { catalogo.ultimoFoco[seccion] }

	LaunchedEffect(seccion) {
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
			if (filas.isEmpty()) error = "No hay conexión con Jellyfin. Probando de nuevo…"
			delay(RETRY_DELAY)
		}
	}

	val foco = focoInicial?.takeIf { (fila, titulo) -> filas.any { it.clave == fila && (titulo == VER_MAS && it.verMas || it.titulos.any { it.clave == titulo }) } }
		?: filas.firstOrNull()?.let { fila -> fila.titulos.firstOrNull()?.let { fila.clave to it.clave } }

	LaunchedEffect(foco) {
		if (conFoco || foco == null) return@LaunchedEffect
		listState.scrollToItem(filas.indexOfFirst { it.clave == foco.first }.coerceAtLeast(0))
		// The window can refuse focus while the app is starting, so keep trying until a card has focus or a button is used
		while (!conFoco) {
			withFrameNanos { }
			runCatching { focusRequester.requestFocus(FocusDirection.Enter) }
			delay(FOCUS_RETRY_DELAY)
			if (enfocado) conFoco = true
		}
	}

	Box(
		Modifier
			.fillMaxSize()
			.background(CasaColores.fondo)
			.onPreviewKeyEvent {
				conFoco = true
				false
			}
	) {
		val vertical = rememberPosicionFija(ALTO_ENCABEZADO)
		CompositionLocalProvider(LocalBringIntoViewSpec provides vertical) {
			LazyColumn(
				state = listState,
				contentPadding = PaddingValues(bottom = 200.dp),
				modifier = Modifier
					.fillMaxSize()
					.padding(top = 70.dp)
					.focusRestorer()
					.focusGroup(),
			) {
				items(filas, key = { it.clave }, contentType = { "fila" }) { fila ->
					FilaTitulos(
						fila = fila,
						inicial = focoInicial?.takeIf { it.first == fila.clave }?.second,
						requester = { clave -> focusRequester.takeIf { foco?.first == fila.clave && foco.second == clave } },
						onFocus = { clave ->
							enfocado = true
							catalogo.ultimoFoco[seccion] = fila.clave to clave
						},
						onClick = abrir,
						onLongClick = mantener,
						onVerMas = { navigation.navigate(Destinations.verTodo(fila.clave, fila.titulo, seccion)) },
					)
				}
			}
		}

		if (filas.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
			if (error != null) Text(error.orEmpty(), color = CasaColores.textoSuave, fontSize = 16.sp)
			else CircularProgressIndicator(Modifier.size(36.dp), color = CasaColores.violeta)
		}

		CineMenu(seccion)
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
 * A row of posters. The focused poster opens to a wide image and shows its description below, always at the start of the row.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FilaTitulos(
	fila: Fila,
	inicial: String?,
	requester: (clave: String) -> FocusRequester?,
	onFocus: (clave: String) -> Unit,
	onClick: (Titulo) -> Unit,
	onLongClick: (Titulo) -> Unit,
	onVerMas: () -> Unit,
) {
	val posicionInicial = remember {
		if (inicial == VER_MAS) fila.titulos.size else fila.titulos.indexOfFirst { it.clave == inicial }.coerceAtLeast(0)
	}
	val listState = rememberLazyListState(posicionInicial)
	var enfocada by remember { mutableStateOf<String?>(null) }
	var abierta by remember { mutableStateOf<String?>(null) }
	var descripta by remember { mutableStateOf<Titulo?>(null) }

	// The width of the cards changes while moving, so scroll to the card itself instead of to a distance
	LaunchedEffect(enfocada) {
		val indice = if (enfocada == VER_MAS) fila.titulos.size else fila.titulos.indexOfFirst { it.clave == enfocada }
		if (indice < 0) {
			abierta = null
			return@LaunchedEffect
		}
		launch {
			// Don't open titles while moving through the row
			abierta = null
			delay(ESPERA_APERTURA)
			abierta = enfocada
			descripta = fila.titulos.getOrNull(indice)
		}
		listState.animateScrollToItem(indice)
	}

	// Scrolling is handled above
	val sinDesplazar = remember {
		object : BringIntoViewSpec {
			override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
		}
	}

	fun foco(clave: String, focused: Boolean) {
		if (focused) {
			enfocada = clave
			onFocus(clave)
		} else if (enfocada == clave) {
			enfocada = null
		}
	}

	Column(Modifier.height(ALTO_FILA)) {
		Text(
			fila.titulo,
			color = if (enfocada != null) Color.White else Color(0xFFBDBAC8),
			fontSize = 17.sp,
			fontWeight = FontWeight.Bold,
			maxLines = 1,
			modifier = Modifier
				.height(ALTO_ENCABEZADO)
				.padding(start = MARGEN, top = 4.dp),
		)
		CompositionLocalProvider(LocalBringIntoViewSpec provides sinDesplazar) {
			LazyRow(
				state = listState,
				// Enough space to align the last title before it is opened
				contentPadding = PaddingValues(start = MARGEN, end = ANCHO_PANTALLA - MARGEN - ANCHO_AFICHE),
				horizontalArrangement = Arrangement.spacedBy(10.dp),
				modifier = Modifier
					.height(ALTO_AFICHE)
					.focusRestorer()
					.onPreviewKeyEvent { event ->
						// Stay in the row when there are no more titles
						when (event.key) {
							Key.DirectionLeft -> enfocada == fila.titulos.first().clave
							Key.DirectionRight -> enfocada == if (fila.verMas) VER_MAS else fila.titulos.last().clave
							else -> false
						}
					}
					.focusGroup(),
			) {
				items(fila.titulos, key = { it.clave }, contentType = { "titulo" }) { titulo ->
					Afiche(
						titulo = titulo,
						abierto = abierta == titulo.clave,
						onFocus = { foco(titulo.clave, it) },
						onClick = { onClick(titulo) },
						onLongClick = { onLongClick(titulo) },
						modifier = requester(titulo.clave)?.let { Modifier.focusRequester(it) } ?: Modifier,
					)
				}
				if (fila.verMas) item(key = VER_MAS, contentType = VER_MAS) {
					VerMas(
						onFocus = { foco(VER_MAS, it) },
						onClick = onVerMas,
						modifier = requester(VER_MAS)?.let { Modifier.focusRequester(it) } ?: Modifier,
					)
				}
			}
		}
		AnimatedVisibility(abierta != null, enter = fadeIn(tween(DURACION)), exit = fadeOut(tween(90))) {
			descripta?.let { Descripcion(it) }
		}
	}
}

@Composable
private fun VerMas(onFocus: (Boolean) -> Unit, onClick: () -> Unit, modifier: Modifier = Modifier) {
	var focused by remember { mutableStateOf(false) }
	Column(
		modifier = modifier
			.size(ANCHO_AFICHE, ALTO_AFICHE)
			.background(if (focused) Color.White else CasaColores.control, RoundedCornerShape(8.dp))
			.onFocusChanged {
				focused = it.isFocused
				onFocus(it.isFocused)
			}
			.clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick),
		verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
		horizontalAlignment = Alignment.CenterHorizontally,
	) {
		val color = if (focused) CasaColores.fondo else Color.White
		Icon(painterResource(R.drawable.ic_casa_mas), contentDescription = null, tint = color, modifier = Modifier.size(30.dp))
		Text("Ver más", color = color, fontSize = 15.sp, fontWeight = FontWeight.Bold)
	}
}

@Composable
private fun Descripcion(titulo: Titulo) {
	Column(
		modifier = Modifier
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
			if (!estado.isNullOrBlank()) Text(estado, color = colorEstado(titulo), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
			Text(
				(if (estado.isNullOrBlank()) "" else "•  ") + titulo.datos.joinToString("  •  "),
				color = Color(0xFFDEDAF0),
				fontSize = 13.sp,
				fontWeight = FontWeight.Bold,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
		}
		Text(
			titulo.resumen,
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
	return remember(url) {
		if (url == null) null
		else with(density) {
			ImageRequest.Builder(context)
				.data(url)
				.size(ancho.roundToPx(), alto.roundToPx())
				.precision(Precision.INEXACT)
				.build()
		}
	}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Afiche(
	titulo: Titulo,
	abierto: Boolean,
	onFocus: (focused: Boolean) -> Unit,
	onClick: () -> Unit,
	onLongClick: () -> Unit,
	modifier: Modifier = Modifier,
) {
	var focused by remember { mutableStateOf(false) }
	val foco = animateFloatAsState(if (focused) 1f else 0f, tween(120))
	val ancho = animateDpAsState(if (abierto) ANCHO_ABIERTA else ANCHO_AFICHE, tween(DURACION, easing = FastOutSlowInEasing))
	val apertura = animateFloatAsState(if (abierto) 1f else 0f, tween(DURACION))
	val conPanoramica by remember { derivedStateOf { apertura.value > 0f } }

	Box(
		modifier
			// Read the width in the layout phase, only this card is measured again while it opens
			.layout { measurable, _ ->
				val placeable = measurable.measure(Constraints.fixed(ancho.value.roundToPx(), ALTO_AFICHE.roundToPx()))
				layout(placeable.width, placeable.height) { placeable.place(0, 0) }
			}
			.clip(RoundedCornerShape(8.dp))
			.bordeFoco { foco.value }
			.background(CasaColores.control)
			.onFocusChanged {
				focused = it.isFocused
				onFocus(it.isFocused)
			}
			.combinedClickable(remember { MutableInteractionSource() }, indication = null, onLongClick = onLongClick, onClick = onClick)
	) {
		AsyncImage(
			model = rememberImagen(titulo.afiche ?: titulo.imagen, ANCHO_AFICHE, ALTO_AFICHE),
			contentDescription = titulo.nombre,
			contentScale = ContentScale.Crop,
			modifier = Modifier.size(ANCHO_AFICHE, ALTO_AFICHE),
		)
		if (titulo.afiche == null) Text(
			titulo.nombre,
			color = Color.White,
			fontSize = 14.sp,
			fontWeight = FontWeight.Bold,
			maxLines = 3,
			modifier = Modifier
				.align(Alignment.BottomStart)
				.width(ANCHO_AFICHE)
				.padding(10.dp),
		)
		if (conPanoramica) Panoramica(
			titulo,
			Modifier
				.wrapContentWidth(Alignment.Start, unbounded = true)
				.graphicsLayer { alpha = apertura.value },
		)

		Insignia(titulo, Modifier.align(Alignment.TopEnd))
		Progreso(titulo, Modifier.align(Alignment.BottomCenter))
	}
}

@Composable
private fun Panoramica(titulo: Titulo, modifier: Modifier = Modifier) {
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
) {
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
			contentDescription = titulo.nombre,
			contentScale = ContentScale.Crop,
			modifier = Modifier.fillMaxSize(),
		)
		if (titulo.afiche == null) Text(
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

private var probado = false
