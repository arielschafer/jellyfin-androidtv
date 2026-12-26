package org.jellyfin.androidtv.casa

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import coil3.compose.AsyncImage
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
import org.jellyfin.androidtv.ui.search.composable.SearchTextInput
import org.jellyfin.androidtv.ui.search.composable.SearchVoiceInput
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.ui.shared.toolbar.ToolbarClock
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinActivityViewModel

private val MARGEN = 42.dp
private val ANCHO_TARJETA = 160.dp
private val ALTO_TARJETA = 90.dp
private val ALTO_ENCABEZADO = 34.dp
private const val FOCUS_RETRY_DELAY = 120L
private const val HERO_DELAY = 220L
private const val RETRY_DELAY = 5_000L
private const val SEARCH_DELAY = 600L
private const val COLUMNAS = 5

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
private fun rememberPosicionFija(posicion: Dp): BringIntoViewSpec {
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
		focusedContainerColor = CasaColores.violeta,
		focusedContentColor = CasaColores.fondo,
	)
	val coloresActiva = colores.copy(containerColor = Color.White, contentColor = CasaColores.fondo)

	Box(
		modifier
			.fillMaxWidth()
			.padding(horizontal = MARGEN, vertical = 16.dp)
	) {
		Text(
			"Cine en casa",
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
private fun rememberAbrirTitulo(): Pair<(Titulo) -> Unit, (Titulo) -> Unit> {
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
			titulo.progreso != null && item.type.sePuedeReproducir() -> playback.retrieveAndPlay(
				itemIds = listOf(item.id),
				shuffle = false,
				position = item.userData?.playbackPositionTicks,
				index = 0,
				context = context,
			)
			else -> navigation.navigate(Destinations.itemDetails(item.id))
		}
	}
	val mantener: (Titulo) -> Unit = { titulo ->
		val item = titulo.item
		when {
			titulo.estado == EstadoTitulo.DESCARGABLE || titulo.estado == EstadoTitulo.SIN_ESTRENAR -> scope.launch { pedirTitulo(context, catalogo, titulo) }
			titulo.tipo == TipoTitulo.SERIE && titulo.tmdb != null -> navigation.navigate(Destinations.detalle(titulo.tipo, titulo.tmdb))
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

	var filas by remember(seccion) { mutableStateOf(catalogo.ultimas(seccion)) }
	var error by remember(seccion) { mutableStateOf<String?>(null) }
	var enfocado by remember(seccion) { mutableStateOf<Titulo?>(null) }
	var hero by remember(seccion) { mutableStateOf<Titulo?>(null) }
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

	val foco = focoInicial?.takeIf { (fila, titulo) -> filas.any { it.clave == fila && it.titulos.any { it.clave == titulo } } }
		?: filas.firstOrNull()?.let { fila -> fila.titulos.firstOrNull()?.let { fila.clave to it.clave } }

	LaunchedEffect(foco) {
		if (conFoco || foco == null) return@LaunchedEffect
		listState.scrollToItem(filas.indexOfFirst { it.clave == foco.first }.coerceAtLeast(0))
		// The window can refuse focus while the app is starting, so keep trying until a card has focus or a button is used
		while (!conFoco) {
			withFrameNanos { }
			runCatching { focusRequester.requestFocus(FocusDirection.Enter) }
			delay(FOCUS_RETRY_DELAY)
			if (enfocado != null) conFoco = true
		}
	}

	LaunchedEffect(enfocado) {
		if (hero != null) delay(HERO_DELAY)
		hero = enfocado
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
		// Show something before the first card is focused
		val visible = hero ?: filas.firstOrNull()?.titulos?.firstOrNull()
		Fondo(visible)
		visible?.let { Encabezado(it, Modifier.padding(start = MARGEN, top = 76.dp)) }

		val vertical = rememberPosicionFija(ALTO_ENCABEZADO)
		val horizontal = rememberPosicionFija(MARGEN)
		CompositionLocalProvider(LocalBringIntoViewSpec provides vertical) {
			LazyColumn(
				state = listState,
				contentPadding = PaddingValues(bottom = 150.dp),
				modifier = Modifier
					.fillMaxSize()
					.padding(top = 292.dp)
					.focusRestorer()
					.focusGroup(),
			) {
				itemsIndexed(filas, key = { _, fila -> fila.clave }) { _, fila ->
					CompositionLocalProvider(LocalBringIntoViewSpec provides horizontal) {
						Column(Modifier.padding(bottom = 10.dp)) {
							Text(
								fila.titulo,
								color = Color.White,
								fontSize = 16.sp,
								fontWeight = FontWeight.Bold,
								maxLines = 1,
								modifier = Modifier
									.height(ALTO_ENCABEZADO)
									.padding(start = MARGEN, top = 4.dp),
							)
							val inicial = remember {
								fila.titulos.indexOfFirst { it.clave == focoInicial?.second && fila.clave == focoInicial.first }.coerceAtLeast(0)
							}
							LazyRow(
								state = rememberLazyListState(inicial),
								contentPadding = PaddingValues(horizontal = MARGEN),
								horizontalArrangement = Arrangement.spacedBy(12.dp),
								modifier = Modifier
									.focusRestorer()
									.focusGroup(),
							) {
								itemsIndexed(fila.titulos, key = { _, titulo -> titulo.clave }) { _, titulo ->
									Tarjeta(
										titulo = titulo,
										modifier = if (foco == fila.clave to titulo.clave) Modifier.focusRequester(focusRequester) else Modifier,
										onFocus = {
											enfocado = titulo
											catalogo.ultimoFoco[seccion] = fila.clave to titulo.clave
										},
										onClick = { abrir(titulo) },
										onLongClick = { mantener(titulo) },
									)
								}
							}
						}
					}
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

@Composable
private fun Encabezado(titulo: Titulo, modifier: Modifier = Modifier) {
	Crossfade(titulo, animationSpec = tween(300), modifier = modifier) { actual ->
		Column(Modifier.width(430.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
			actual.sobrelinea?.let { Text(it, color = Color(0xFFCFC7FF), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
			Text(
				actual.nombre,
				color = Color.White,
				fontSize = if (actual.nombre.length > 28) 28.sp else 38.sp,
				lineHeight = if (actual.nombre.length > 28) 31.sp else 40.sp,
				fontWeight = FontWeight.Bold,
				maxLines = 2,
				overflow = TextOverflow.Ellipsis,
			)
			Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
				iconoEstado(actual.estado)?.let { icono ->
					Icon(painterResource(icono), contentDescription = null, tint = colorEstado(actual), modifier = Modifier.size(17.dp))
				}
				val estado = if (actual.estado == EstadoTitulo.DESCARGABLE) listOf(actual.detalle, "Disponible para descargar").filter { it.isNotBlank() }.joinToString(", ") else actual.detalle
				Text(estado, color = colorEstado(actual), fontSize = 14.sp, maxLines = 1)
			}
			if (actual.resumen.isNotBlank()) Text(
				actual.resumen,
				color = Color(0xFFDEDAF0),
				fontSize = 14.sp,
				lineHeight = 19.sp,
				maxLines = 3,
				overflow = TextOverflow.Ellipsis,
			)
		}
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tarjeta(
	titulo: Titulo,
	onFocus: () -> Unit,
	onClick: () -> Unit,
	onLongClick: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val escala by animateFloatAsState(if (focused) 1.06f else 1f, tween(180))
	val forma = RoundedCornerShape(9.dp)

	Column(modifier.width(ANCHO_TARJETA)) {
		Box(
			Modifier
				.size(ANCHO_TARJETA, ALTO_TARJETA)
				.scale(escala)
				.border(3.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(12.dp))
				.padding(if (focused) 4.dp else 0.dp)
				.clip(forma)
				.background(CasaColores.control)
				.onFocusChanged { if (it.isFocused) onFocus() }
				.combinedClickable(interactionSource, indication = null, onLongClick = onLongClick, onClick = onClick)
		) {
			if (titulo.imagen != null) AsyncImage(
				model = titulo.imagen,
				contentDescription = titulo.nombre,
				contentScale = ContentScale.Crop,
				modifier = Modifier.fillMaxSize(),
			)
			iconoEstado(titulo.estado)?.let { icono ->
				Box(
					Modifier
						.align(Alignment.TopEnd)
						.padding(6.dp)
						.size(25.dp)
						.background(CasaColores.fondo, RoundedCornerShape(8.dp)),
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
			titulo.progreso?.let { progreso ->
				Box(
					Modifier
						.align(Alignment.BottomCenter)
						.padding(7.dp)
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
		}
		Text(
			titulo.nombre,
			color = Color.White,
			fontSize = 13.sp,
			fontWeight = FontWeight.Bold,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.padding(top = 7.dp),
		)
		Text(titulo.detalle, color = if (titulo.estado == EstadoTitulo.DISPONIBLE) Color(0xFFB9B3D1) else colorEstado(titulo), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
fun BuscarPantalla() {
	val catalogo = koinInject<Catalogo>()
	val focusRequester = remember { FocusRequester() }
	val (abrir, mantener) = rememberAbrirTitulo()
	var texto by remember { mutableStateOf(catalogo.ultimaBusqueda) }
	var buscando by remember { mutableStateOf(false) }
	var resultados by remember { mutableStateOf<List<Titulo>?>(null) }
	val resultadosRequester = remember { FocusRequester() }

	LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
	LaunchedEffect(texto) {
		catalogo.ultimaBusqueda = texto
		if (texto.trim().length < 2) {
			resultados = null
			return@LaunchedEffect
		}
		delay(SEARCH_DELAY)
		buscando = true
		resultados = intentar { catalogo.buscar(texto.trim()) }.getOrDefault(emptyList())
		buscando = false
	}

	Column(
		Modifier
			.fillMaxSize()
			.background(CasaColores.fondo)
	) {
		CineMenu(Seccion.BUSCAR)
		Row(
			modifier = Modifier
				.padding(horizontal = MARGEN)
				.onPreviewKeyEvent { event ->
					// The text field uses this button to move the cursor, always go to the results instead
					if (event.key != Key.DirectionDown || resultados.isNullOrEmpty()) return@onPreviewKeyEvent false
					if (event.type == KeyEventType.KeyDown) runCatching { resultadosRequester.requestFocus() }
					true
				},
			horizontalArrangement = Arrangement.spacedBy(12.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			SearchVoiceInput(onQueryChange = { texto = it }, onQuerySubmit = {})
			SearchTextInput(
				query = texto,
				onQueryChange = { texto = it },
				onQuerySubmit = {},
				modifier = Modifier
					.weight(1f)
					.focusRequester(focusRequester),
			)
			if (buscando) CircularProgressIndicator(Modifier.size(22.dp), color = CasaColores.violeta)
		}
		val lista = resultados
		if (lista != null && lista.isEmpty() && !buscando) Text(
			"No hay resultados para “$texto”",
			color = CasaColores.textoSuave,
			fontSize = 15.sp,
			modifier = Modifier.padding(MARGEN),
		)
		LazyColumn(
			contentPadding = PaddingValues(horizontal = MARGEN, vertical = 20.dp),
			verticalArrangement = Arrangement.spacedBy(16.dp),
		) {
			itemsIndexed(lista.orEmpty().chunked(COLUMNAS)) { numeroFila, fila ->
				Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
					fila.forEachIndexed { columna, titulo ->
						Tarjeta(
							titulo = titulo,
							modifier = if (numeroFila == 0 && columna == 0) Modifier.focusRequester(resultadosRequester) else Modifier,
							onFocus = {},
							onClick = { abrir(titulo) },
							onLongClick = { mantener(titulo) },
						)
					}
				}
			}
		}
	}
}
