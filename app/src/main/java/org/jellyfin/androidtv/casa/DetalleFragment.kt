package org.jellyfin.androidtv.casa

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import coil3.compose.AsyncImage
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.compose.koinInject

private const val ANCHO_4K = 3000
private const val MAX_TEMPORADAS_4K = 8
private const val ESPERA_VIDEO = 2_000L
private val ASOMA = 58.dp
const val REFRESCO = 20_000L
private const val ANCHO_HD = 1200
private const val CANALES_7 = 8
private const val CANALES_5 = 6
val TEXTO_CLARO = Color(0xFFDEDAF0)

class DetalleFragment : Fragment() {
	companion object {
		const val TIPO = "tipo"
		const val TMDB = "tmdb"
		const val ITEM = "item"
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
		val tipo = TipoTitulo.entries.firstOrNull { it.name == arguments?.getString(TIPO) } ?: TipoTitulo.PELICULA
		JellyfinTheme {
			DetallePantalla(tipo, arguments?.getInt(TMDB)?.takeIf { it > 0 }, arguments?.getString(ITEM)?.toUUIDOrNull())
		}
	}
}

// The programs of the server are sometimes restarting
private const val INTENTOS = 3
private const val ESPERA_INTENTO = 2_000L

suspend fun pedirTemporada(context: Context, catalogo: Catalogo, ficha: Ficha, temporada: Int?, sinEstrenar: Boolean, opciones: OpcionesDescarga) {
	var resultado = Result.failure<Boolean>(CasaException("Título no disponible para descargar"))
	if (ficha.tmdb != null) for (vez in 1..INTENTOS) {
		if (vez > 1) delay(ESPERA_INTENTO * vez)
		resultado = intentar { catalogo.descargar(ficha.tipo, ficha.tmdb, temporada, opciones) }
		if (resultado.isSuccess) break
	}
	val mensaje = when {
		resultado.isFailure -> resultado.exceptionOrNull()?.mensajeCasa()
		resultado.getOrDefault(false) && sinEstrenar -> "Descarga programada al estreno"
		resultado.getOrDefault(false) -> "Descargando"
		else -> "No se pudo solicitar"
	}
	Toast.makeText(context, mensaje, Toast.LENGTH_LONG).show()
}

@Composable
private fun DetallePantalla(tipo: TipoTitulo, tmdb: Int?, item: java.util.UUID?) {
	val fichas = koinInject<Fichas>()
	var ficha by remember { mutableStateOf(fichas.ultima(tipo, tmdb, item)) }
	var error by remember { mutableStateOf<String?>(null) }
	var intento by remember { mutableIntStateOf(0) }

	LaunchedEffect(intento) {
		for (vez in 1..INTENTOS) {
			val resultado = intentar { fichas.cargar(tipo, tmdb, item).collect { ficha = it } }
			if (resultado.isSuccess || ficha != null) break
			if (vez == INTENTOS) error = resultado.exceptionOrNull()?.mensajeCasa()
			else delay(ESPERA_INTENTO * vez)
		}
	}

	SeguirDescargas(ficha) { intento++ }

	Box(
		Modifier
			.fillMaxSize()
			.background(CasaColores.fondo)
	) {
		val actual = ficha
		if (actual != null) FichaContenido(actual, actualizar = { intento++ })
		else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
			if (error != null) Text(error.orEmpty(), color = CasaColores.textoSuave, fontSize = 16.sp)
			else CircularProgressIndicator(Modifier.size(36.dp), color = CasaColores.violeta)
		}
	}
}

/**
 * Refreshes the information while something is being downloaded.
 */
@Composable
fun SeguirDescargas(ficha: Ficha?, actualizar: () -> Unit) {
	val activo = ficha?.enCamino == true
	LaunchedEffect(activo) {
		while (activo) {
			delay(REFRESCO)
			actualizar()
		}
	}
}

private fun resumenDescargas(descargas: List<Descarga>): Descarga? {
	if (descargas.isEmpty()) return null
	return Descarga(null, null, descargas.map { it.progreso }.average().toFloat(), descargas.mapNotNull { it.faltan }.maxOrNull())
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FichaContenido(ficha: Ficha, actualizar: () -> Unit) {
	val focusRequester = remember { FocusRequester() }

	// The window can refuse focus while the screen opens
	LaunchedEffect(Unit) {
		repeat(5) {
			if (runCatching { focusRequester.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
			delay(60)
		}
	}

	val catalogo = koinInject<Catalogo>()
	val previa = rememberVistaPrevia()
	val listState = rememberLazyListState()
	val scope = rememberCoroutineScope()
	val (abrir, mantener) = rememberAbrirTitulo()
	val abajo by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }
	val oscuro by animateFloatAsState(if (abajo) 0.88f else 0f, tween(300))

	var similares by remember(ficha.tipo, ficha.tmdb) { mutableStateOf(emptyList<Titulo>()) }
	LaunchedEffect(ficha.tipo, ficha.tmdb) {
		if (ficha.tmdb != null) similares = intentar { catalogo.recomendados(ficha.tipo, ficha.tmdb) }.getOrDefault(emptyList())
	}
	val elenco = remember(ficha.datos) { ficha.datos?.lista("elenco").orEmpty().mapNotNull { it.actor() } }

	LaunchedEffect(ficha.item?.id, abajo) {
		if (ficha.item == null || abajo) return@LaunchedEffect
		delay(ESPERA_VIDEO)
		try {
			previa.mostrar(ficha.titulo)
			awaitCancellation()
		} finally {
			previa.parar()
		}
	}

	AsyncImage(
		model = ficha.fondo,
		contentDescription = null,
		contentScale = ContentScale.Crop,
		modifier = Modifier.fillMaxSize(),
	)
	CompositionLocalProvider(LocalVistaPrevia provides previa) {
		BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) { VideoPrevio(ficha.titulo, maxWidth, maxHeight) }
	}
	Box(
		Modifier
			.fillMaxSize()
			.background(Brush.horizontalGradient(0f to CasaColores.fondo.copy(alpha = 0.97f), 0.42f to CasaColores.fondo.copy(alpha = 0.86f), 0.75f to Color.Transparent))
			.background(Brush.verticalGradient(0.7f to Color.Transparent, 1f to CasaColores.fondo.copy(alpha = 0.7f)))
			.drawBehind { drawRect(CasaColores.fondo, alpha = oscuro) }
	)

	BoxWithConstraints(Modifier.fillMaxSize()) {
		val alto = maxHeight
		CompositionLocalProvider(LocalBringIntoViewSpec provides rememberPosicionFilas()) {
			LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 60.dp)) {
				item(key = "ficha") {
					Box(
						Modifier
							.fillMaxWidth()
							.heightIn(min = if (similares.isEmpty() && elenco.isEmpty()) alto else alto - ASOMA)
							.onFocusChanged { if (it.hasFocus && abajo) scope.launch { listState.animateScrollToItem(0) } }
					) { FichaPrincipal(ficha, focusRequester, actualizar) }
				}
				if (similares.isNotEmpty()) item(key = "similares") {
					FilaTitulos(
						fila = remember(similares) { Fila("similares", "Títulos similares", similares) },
						inicial = null,
						requester = { null },
						onFocus = {},
						onClick = abrir,
						onLongClick = mantener,
						onVerMas = {},
					)
				}
				if (elenco.isNotEmpty()) item(key = "elenco") { FilaElenco(elenco) }
			}
		}
	}
}

internal val COINCIDENCIA = Color(0xFF6FD08C)

@Composable
private fun FichaPrincipal(ficha: Ficha, focusRequester: FocusRequester, actualizar: () -> Unit) {
	val siguiente = ficha.siguiente
	Column(
		modifier = Modifier
			.padding(start = 42.dp, top = 30.dp, bottom = 10.dp)
			.width(420.dp),
	) {
		ficha.datos?.origen()?.let { origen ->
			LogoOrigen(origen, 18.dp, Modifier.padding(bottom = 10.dp)) {
				Text(origen.nombre, color = TEXTO_CLARO, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
			}
		}
		TituloFicha(ficha, 34)
		Row(
			modifier = Modifier.padding(top = 10.dp),
			horizontalArrangement = Arrangement.spacedBy(8.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Text(resumenDatos(ficha), color = TEXTO_CLARO, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
			if (siguiente != null) Calidad(siguiente)
		}

		val algoritmo = koinInject<Catalogo>().algoritmo
		val coincidencia = remember(ficha) { algoritmo.coincidencia(ficha) }
		if (coincidencia != null) Text(
			coincidencia,
			color = COINCIDENCIA,
			fontSize = 14.sp,
			fontWeight = FontWeight.Bold,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.padding(top = 8.dp),
		)

		val episodio = siguiente?.takeIf { ficha.tipo == TipoTitulo.SERIE && (it.avance() != null || (it.indexNumber ?: 1) > 1 || (it.parentIndexNumber ?: 1) > 1) }
		if (episodio != null) Text(
			textoEnCastellano(episodio.name.orEmpty(), contexto = episodio.overview.orEmpty()),
			color = Color.White,
			fontSize = 16.sp,
			fontWeight = FontWeight.Bold,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.padding(top = 10.dp),
		)
		Text(
			textoEnCastellano((episodio?.overview ?: ficha.titulo.resumen).ifBlank { ficha.datos?.texto("overview").orEmpty() }),
			color = TEXTO_CLARO,
			fontSize = 15.sp,
			lineHeight = 20.sp,
			maxLines = 4,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.padding(top = if (episodio != null) 2.dp else 10.dp),
		)
		val descarga = resumenDescargas(ficha.descargas)
		if (descarga != null) Column(Modifier.padding(top = 10.dp).width(360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
			val cuantos = ficha.descargas.size
			Text(
				if (cuantos > 1) descarga.texto.replaceFirst("Descargando", "Descargando $cuantos episodios") else descarga.texto,
				color = CasaColores.amarillo,
				fontSize = 14.sp,
				fontWeight = FontWeight.Bold,
			)
			BarraProgreso(descarga.progreso, Modifier.fillMaxWidth(), color = CasaColores.amarillo)
		}
		novedad(ficha)?.takeIf { descarga == null }?.let {
			Text(it, color = if (ficha.item == null) colorEstado(ficha.titulo) else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
		}

		Iconos(ficha, ficha.item, Modifier.padding(top = 12.dp))
		Spacer(Modifier.height(14.dp))
		Acciones(ficha, focusRequester, actualizar)
	}
}

@Composable
fun TituloFicha(ficha: Ficha, tamano: Int) {
	val alto = (tamano * 2.4f).dp
	val ancho = (tamano * 9f).dp
	if (ficha.titulo.logo != null) AsyncImage(
		model = rememberImagen(ficha.titulo.logo, ancho, alto),
		contentDescription = ficha.titulo.nombre,
		contentScale = ContentScale.Fit,
		alignment = Alignment.BottomStart,
		modifier = Modifier.size(ancho, alto),
	) else Text(
		ficha.titulo.nombre,
		color = Color.White,
		fontSize = tamano.sp,
		lineHeight = (tamano * 1.1f).sp,
		fontWeight = FontWeight.Bold,
		maxLines = 2,
		overflow = TextOverflow.Ellipsis,
	)
}

private fun minutos(total: Int) = if (total >= 60) "${total / 60} h ${total % 60} min" else "$total min"

fun resumenDatos(ficha: Ficha, corto: Boolean = false): String {
	val datos = ficha.datos
	val temporadas = ficha.temporadas.filter { it.numero > 0 && it.capitulos > 0 && !it.sinEstrenar }.ifEmpty { ficha.temporadas }
	val ticks = ficha.item?.runTimeTicks?.takeIf { ficha.tipo == TipoTitulo.PELICULA }
	val genero = ficha.item?.genres?.firstOrNull()?.let(::generoEnCastellano) ?: datos?.lista("genres")?.firstOrNull()?.texto("name")
	return listOfNotNull(
		(ficha.item?.productionYear ?: (datos?.texto("firstAirDate") ?: datos?.texto("releaseDate"))?.fecha()?.year)?.toString(),
		genero.takeIf { !corto },
		when {
			temporadas.isEmpty() -> null
			temporadas.size == 1 -> temporadas.first().capitulos.takeIf { it > 0 }?.let { if (it == 1) "1 episodio" else "$it episodios" }
			else -> "${temporadas.size} temporadas"
		},
		ticks?.let { minutos((it / 600_000_000L).toInt()) } ?: datos?.numero("runtime")?.takeIf { it > 0 && ficha.tipo == TipoTitulo.PELICULA }?.let(::minutos),
		ficha.item?.officialRating?.sinPais(),
	).joinToString("  •  ")
}

private fun novedad(ficha: Ficha): String? {
	if (ficha.item == null) return ficha.titulo.detalle.takeIf { ficha.titulo.estado != EstadoTitulo.DESCARGABLE }
	val ultima = ficha.temporadas.filter { it.propios.isNotEmpty() }.maxOfOrNull { it.numero } ?: return null
	val nueva = ficha.temporadas.firstOrNull { it.numero > ultima } ?: return null
	return when {
		nueva.pedida && !nueva.sinEstrenar && ficha.descargas.any { it.temporada == nueva.numero } -> "Temporada ${nueva.numero}: descargando"
		nueva.pedida && !nueva.sinEstrenar -> "Temporada ${nueva.numero}: solicitada · En espera de descarga"
		!nueva.sinEstrenar -> "Temporada ${nueva.numero}: disponible para descargar"
		nueva.pedida && nueva.fecha != null -> "Temporada ${nueva.numero}: descarga programada para el ${nueva.fecha.enTexto()}"
		nueva.pedida -> "Temporada ${nueva.numero}: descarga automática al estreno"
		nueva.fecha != null -> "Temporada ${nueva.numero}: estreno el ${nueva.fecha.enTexto()}"
		else -> "Nueva temporada confirmada"
	}
}

@Composable
private fun Calidad(item: BaseItemDto) {
	val streams = item.mediaSources?.firstOrNull()?.mediaStreams ?: item.mediaStreams.orEmpty()
	val ancho = streams.firstOrNull { it.type == MediaStreamType.VIDEO }?.width ?: 0
	val canales = streams.filter { it.type == MediaStreamType.AUDIO }.maxOfOrNull { it.channels ?: 0 } ?: 0
	val etiquetas = listOfNotNull(
		if (ancho >= ANCHO_4K) "4K" else if (ancho >= ANCHO_HD) "HD" else null,
		if (canales >= CANALES_7) "7.1" else if (canales >= CANALES_5) "5.1" else null,
	)
	for (etiqueta in etiquetas) Text(
		etiqueta,
		color = Color.White,
		fontSize = 11.sp,
		fontWeight = FontWeight.Bold,
		modifier = Modifier
			.border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
			.padding(horizontal = 5.dp, vertical = 1.dp),
	)
	if (streams.any { it.type == MediaStreamType.SUBTITLE }) {
		Icon(painterResource(R.drawable.ic_subtitles), contentDescription = "Subtítulos disponibles", tint = Color.White, modifier = Modifier.size(18.dp))
	}
}

/**
 * Small actions, the name is only shown for the focused one. In a narrow column it is shown [abajo] of them.
 */
@Composable
fun Iconos(ficha: Ficha, item: BaseItemDto?, modifier: Modifier = Modifier, abajo: Boolean = false) {
	val mutation = koinInject<ItemMutationRepository>()
	val navigation = koinInject<NavigationRepository>()
	val catalogo = koinInject<Catalogo>()
	val gustos = koinInject<Gustos>()
	val scope = rememberCoroutineScope()
	var enLista by remember(item) { mutableStateOf(item?.userData?.isFavorite == true) }
	var visto by remember(ficha.titulo.clave, item) { mutableStateOf(catalogo.estaVista(ficha.titulo)) }
	val context = LocalContext.current
	var nombre by remember { mutableStateOf("") }
	val terminados = koinInject<Terminados>()
	val conectada by koinInject<CasaApi>().conectada.collectAsState()
	var visible by remember { mutableStateOf(true) }
	DisposableEffect(Unit) { onDispose { visible = false } }

	val primero = remember { FocusRequester() }
	val textoLista = if (enLista) "Quitar de Mi lista" else "Agregar a Mi lista"
	val textoVisto = if (visto) "Marcar como no vista" else "Marcar como vista"
	val clave = ficha.titulo.clave
	val gusto = gustos[clave]
	val nombreEnfocado = when (nombre) {
		"lista" -> textoLista
		"visto" -> textoVisto
		"mas" -> "Más opciones"
		"borrar" -> "Eliminar lo descargado"
		"gusta" -> if (gusto == true) "Agregado a tus preferencias" else "Me gusta"
		"nogusta" -> if (gusto == false) "Título ocultado de las recomendaciones" else "No es para mí"
		else -> ""
	}
	Column(modifier) {
		Row(
			modifier = Modifier
				.focusRestorer(primero)
				.focusGroup(),
			horizontalArrangement = Arrangement.spacedBy(6.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			if (item != null) BotonIcono(if (enLista) R.drawable.ic_check else R.drawable.ic_add, textoLista, { nombre = if (it) "lista" else "" }, Modifier.focusRequester(primero)) {
				scope.launch {
					intentar { mutation.setFavorite(item.id, !enLista) }.onSuccess {
						enLista = it.isFavorite
						catalogo.vencerMiCine()
					}
				}
			}
			BotonIcono(if (visto) R.drawable.ic_unwatch else R.drawable.ic_watch, textoVisto, { nombre = if (it) "visto" else "" }, if (item == null) Modifier.focusRequester(primero) else Modifier, activo = visto) {
				visto = !visto
				scope.launch {
					val guardado = intentar { catalogo.marcarVista(ficha.titulo.clave, ficha.titulo.nombre, visto, item?.id?.takeIf { ficha.tipo == TipoTitulo.PELICULA }) }.getOrDefault(false)
					if (guardado) Toast.makeText(context, if (visto) "Oculta en los listados. Sigue disponible en el buscador" else "Volverá a aparecer en los listados", Toast.LENGTH_SHORT).show()
					else {
						visto = catalogo.estaVista(ficha.titulo)
						Toast.makeText(context, "No se pudo guardar. Intente nuevamente", Toast.LENGTH_LONG).show()
					}
				}
			}
			fun marcar(gusta: Boolean) {
				val nuevo = gusta.takeIf { it != gusto }
				gustos.marcar(clave, ficha.titulo.nombre, nuevo)
				scope.launch {
					catalogo.algoritmo.gusto(clave, ficha.titulo.nombre, nuevo)
					catalogo.recargar(todo = true)
				}
			}
			BotonIcono(R.drawable.ic_casa_gusta, "Me gusta", { nombre = if (it) "gusta" else "" }, activo = gusto == true) { marcar(true) }
			BotonIcono(R.drawable.ic_casa_no_gusta, "No es para mí", { nombre = if (it) "nogusta" else "" }, activo = gusto == false) { marcar(false) }
			if (item != null && conectada && ficha.tmdb != null) BotonIcono(R.drawable.ic_casa_tacho, "Eliminar lo descargado", { nombre = if (it) "borrar" else "" }) {
				terminados.preguntarEliminar(context, ficha) { if (visible) navigation.goBack() }
			}
			if (item != null) BotonIcono(R.drawable.ic_more, "Más opciones", { nombre = if (it) "mas" else "" }) { navigation.navigate(Destinations.itemDetails(item.id)) }
			if (!abajo) Text(nombreEnfocado, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
		}
		if (abajo) Text(nombreEnfocado, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = 6.dp, top = 2.dp).height(18.dp))
	}
}

@Composable
private fun BotonIcono(@DrawableRes icono: Int, texto: String, onFocus: (Boolean) -> Unit, modifier: Modifier = Modifier, activo: Boolean = false, onClick: () -> Unit) {
	var focused by remember { mutableStateOf(false) }
	Box(
		modifier = modifier
			.size(36.dp)
			.background(if (focused) Color.White else Color.Transparent, CircleShape)
			.onFocusChanged {
				if (focused != it.isFocused) {
					focused = it.isFocused
					onFocus(it.isFocused)
				}
			}
			.clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick),
		contentAlignment = Alignment.Center,
	) {
		Icon(painterResource(icono), contentDescription = texto, tint = if (focused) CasaColores.fondo else if (activo) CasaColores.violeta else Color.White, modifier = Modifier.size(22.dp))
	}
}

@Composable
private fun Acciones(ficha: Ficha, focusRequester: FocusRequester, actualizar: () -> Unit) {
	val navigation = koinInject<NavigationRepository>()
	val catalogo = koinInject<Catalogo>()
	val fichas = koinInject<Fichas>()
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	var pidiendo by remember { mutableStateOf(false) }

	fun pedir(temporada: Int?, sinEstrenar: Boolean) {
		if (pidiendo) return
		elegirDescarga(context, ficha.titulo.nombre) { opciones ->
			pidiendo = true
			scope.launch {
				pedirTemporada(context, catalogo, ficha, temporada, sinEstrenar, opciones)
				actualizar()
				pidiendo = false
			}
		}
	}

	val primero = Modifier.focusRequester(focusRequester)
	val siguiente = ficha.siguiente
	val serie = ficha.tipo == TipoTitulo.SERIE
	val falta = ficha.temporadas.firstOrNull { !it.disponible && !it.pedida }

	val enVivo = rememberEnVivo(ficha, siguiente == null && ficha.enCamino)
	val paraVer = enVivo.filter { it.lista }.minWithOrNull(compareBy({ it.bajada.temporada }, { it.bajada.episodio }))
	val espera = enVivo.mapNotNull { it.minutos }.minOrNull()
	// Another season can be downloaded while the requested one is not released
	val bajable = ficha.titulo.estado == EstadoTitulo.DESCARGABLE || (ficha.titulo.estado == EstadoTitulo.AGENDADO && falta?.sinEstrenar == false)
	val pedido = siguiente == null && !bajable && ficha.titulo.estado != EstadoTitulo.SIN_ESTRENAR
	fun ver(vivo: EnVivo) = vivo.bajada.vivo?.let { navigation.navigate(Destinations.vivo(it.url, ficha.titulo.nombre, vivo.bajada.detalle, vivo.bajada.origen)) }
	fun codigo(vivo: EnVivo) = if (vivo.bajada.temporada != null) " T${vivo.bajada.temporada}: E${vivo.bajada.episodio}" else ""

	if (paraVer != null && siguiente == null && !pedido) Accion("Reproducir" + codigo(paraVer), R.drawable.ic_play) { ver(paraVer) }
	when {
		siguiente != null -> {
			val progreso = siguiente.avance()
			val codigo = if (serie) " T${siguiente.parentIndexNumber ?: 1}: E${siguiente.indexNumber ?: 1}" else ""
			Accion((if (progreso != null) "Reanudar" else "Reproducir") + codigo, R.drawable.ic_play, primero, progreso) { fichas.reproducir(context, siguiente) }
			if (progreso != null) Accion("Ver desde el inicio", R.drawable.ic_loop) { fichas.reproducirDesdeElInicio(context, siguiente) }
		}

		bajable -> Accion(
			when {
				pidiendo -> "Solicitando…"
				serie && ficha.temporadas.size > 1 && falta != null -> "Descargar temporada ${falta.numero}"
				else -> "Descargar"
			},
			R.drawable.ic_casa_nube,
			primero,
		) { pedir(if (serie) falta?.numero ?: 1 else null, false) }

		ficha.titulo.estado == EstadoTitulo.SIN_ESTRENAR -> Accion(if (pidiendo) "Solicitando…" else "Programar descarga", R.drawable.ic_casa_calendario, primero) {
			pedir(if (serie) falta?.numero ?: 1 else null, true)
		}

		// A single button, so it keeps the focus when it becomes possible to watch it
		else -> Accion(
			when {
				paraVer != null -> "Reproducir" + codigo(paraVer)
				espera != null -> "Disponible en $espera min"
				else -> "Actualizar"
			},
			if (paraVer != null) R.drawable.ic_play else R.drawable.ic_loop,
			primero,
		) { if (paraVer != null) ver(paraVer) else actualizar() }
	}
	if (serie && ficha.temporadas.isNotEmpty()) Accion("Episodios e información", R.drawable.ic_tv_guide) {
		navigation.navigate(Destinations.episodios(ficha.tipo, ficha.tmdb, ficha.item?.id))
	}
	ficha.trailers.takeIf { it.isNotEmpty() }?.let { trailers ->
		Accion("Tráiler", R.drawable.ic_trailer) { navigation.navigate(Destinations.trailer(trailers.joinToString(",") { it.clave })) }
	}
	Boton4K(ficha, actualizar)
}

// It takes a while, so it continues when the screen is closed
private val buscando4K = mutableStateMapOf<String, Boolean>()

// The search takes a while and the message is easy to miss, so the result also stays in the button
private val fallo4K = mutableStateMapOf<String, String>()

/**
 * Only shown when something of the library has less quality than 4K.
 */
@Composable
private fun Boton4K(ficha: Ficha, actualizar: () -> Unit) {
	val catalogo = koinInject<Catalogo>()
	val casa = koinInject<CasaApi>()
	val context = LocalContext.current
	val tmdb = ficha.tmdb ?: ficha.item?.providerIds?.get("Tmdb")?.toIntOrNull() ?: return
	val conectada by casa.conectada.collectAsState()
	val temporadas = remember(ficha) { ficha.temporadas.filter { temporada -> temporada.numero > 0 && temporada.propios.any { it.sin4K() } } }
	val mejorable = if (ficha.tipo == TipoTitulo.SERIE) temporadas.isNotEmpty() else ficha.item?.sin4K() == true
	if (!conectada || !mejorable) return

	val clave = "${ficha.tipo.ruta}:$tmdb"
	fun buscar(cuales: List<Int?>) {
		buscando4K[clave] = true
		fallo4K.remove(clave)
		ProcessLifecycleOwner.get().lifecycleScope.launch {
			// One season at a time, each search takes a while
			val resultados = cuales.map { temporada -> temporada to intentar { catalogo.buscarEn4K(ficha.tipo, tmdb, temporada) } }
			val encontradas = resultados.filter { it.second.isSuccess }
			val mensaje = when {
				resultados.size == 1 || encontradas.isEmpty() -> resultados.first().second.getOrElse { it.mensajeCasa() }
				encontradas.size == resultados.size -> "Descargando en 4K"
				else -> "Descargando en 4K: temporadas ${encontradas.map { it.first }.joinToString(", ")}. El resto no está disponible"
			}
			buscando4K.remove(clave)
			if (encontradas.isEmpty()) fallo4K[clave] = mensaje
			Toast.makeText(context.applicationContext, "${ficha.titulo.nombre}: $mensaje", Toast.LENGTH_LONG).show()
			actualizar()
		}
	}

	Accion(if (clave in buscando4K) "Buscando en 4K…" else fallo4K[clave] ?: "Buscar en 4K", R.drawable.ic_select_quality) {
		when {
			clave in buscando4K -> Unit
			temporadas.size > 1 -> mostrarMenuTitulo(
				context,
				"Buscar en 4K",
				temporadas.takeLast(MAX_TEMPORADAS_4K).map { it.nombre to { buscar(listOf(it.numero)) } } + ("Todas las temporadas" to { buscar(temporadas.map { it.numero }) }),
			)
			else -> buscar(listOf(temporadas.firstOrNull()?.numero))
		}
	}
}

@Composable
private fun Accion(texto: String, @DrawableRes icono: Int, modifier: Modifier = Modifier, progreso: Float? = null, onClick: () -> Unit) {
	var focused by remember { mutableStateOf(false) }
	val color = if (focused) CasaColores.fondo else Color.White
	Row(
		modifier = modifier
			.width(360.dp)
			.height(38.dp)
			.background(if (focused) Color.White else Color.Transparent, CircleShape)
			.onFocusChanged { focused = it.isFocused }
			.clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
			.padding(horizontal = 14.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Icon(painterResource(icono), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
		Text(texto, color = color, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).weight(1f))
		if (progreso != null) BarraProgreso(progreso, Modifier.width(60.dp), if (focused) Color(0xFFD0CDD8) else Color.White.copy(alpha = 0.35f))
	}
}

@Composable
fun BarraProgreso(progreso: Float, modifier: Modifier = Modifier, pista: Color = Color.White.copy(alpha = 0.35f), color: Color = CasaColores.violeta) = Box(
	modifier
		.height(3.dp)
		.clip(CircleShape)
		.background(pista)
) {
	Box(
		Modifier
			.fillMaxWidth(progreso.coerceIn(0f, 1f))
			.height(3.dp)
			.background(color)
	)
}

private data class Actor(val nombre: String, val personaje: String, val foto: String?)

private fun JsonObject.actor(): Actor? = Actor(
	nombre = texto("nombre") ?: return null,
	personaje = texto("personaje").orEmpty(),
	foto = texto("foto")?.let { "https://image.tmdb.org/t/p/w185$it" },
)

/**
 * Keeps rows at a fixed position, but doesn't move for small elements that are visible already.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberPosicionFilas(): BringIntoViewSpec {
	val density = LocalDensity.current
	return remember(density) {
		object : BringIntoViewSpec {
			private val fila = with(density) { 100.dp.toPx() }
			private val lugar = with(density) { 80.dp.toPx() }
			override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = when {
				size > fila -> offset - lugar
				offset < 0f -> offset
				offset + size > containerSize -> offset + size - containerSize
				else -> 0f
			}
		}
	}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FilaElenco(elenco: List<Actor>) = Column(Modifier.padding(top = 4.dp)) {
	Text("Elenco", color = Color(0xFFBDBAC8), fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 42.dp, bottom = 12.dp))
	CompositionLocalProvider(LocalBringIntoViewSpec provides rememberPosicionFija(42.dp)) {
		LazyRow(contentPadding = PaddingValues(start = 42.dp, end = 700.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
			items(elenco) { actor ->
				var focused by remember { mutableStateOf(false) }
				Column(
					modifier = Modifier
						.width(104.dp)
						.onFocusChanged { focused = it.isFocused }
						.focusable(),
					horizontalAlignment = Alignment.CenterHorizontally,
				) {
					Box(
						modifier = Modifier
							.size(92.dp)
							.border(if (focused) 3.dp else 0.dp, if (focused) Color.White else Color.Transparent, CircleShape)
							.padding(5.dp)
							.clip(CircleShape)
							.background(CasaColores.control),
						contentAlignment = Alignment.Center,
					) {
						Text(actor.nombre.take(1), color = CasaColores.textoSuave, fontSize = 30.sp, fontWeight = FontWeight.Bold)
						AsyncImage(model = actor.foto, contentDescription = actor.nombre, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
					}
					Text(actor.nombre, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
					Text(actor.personaje, color = CasaColores.textoSuave, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			}
		}
	}
}
