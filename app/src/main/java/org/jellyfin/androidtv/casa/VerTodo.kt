package org.jellyfin.androidtv.casa

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.koin.compose.koinInject

private const val COLUMNAS = 6
private const val VIGENCIA = 10 * 60 * 1000L
private const val FILAS_ANTICIPADAS = 4
private val ANCHO_POSTER = 137.dp
private val ALTO_POSTER = 205.dp

/**
 * Keeps what was loaded while another screen is open.
 */
private class EstadoVerTodo(val clave: String) {
	var titulos: List<Titulo> = emptyList()
	var pagina = 0
	var completo = false
	var foco: String? = null
	private val momento = System.currentTimeMillis()
	val vigente get() = System.currentTimeMillis() - momento < VIGENCIA
}

private var guardado: EstadoVerTodo? = null

class VerTodoFragment : Fragment() {
	companion object {
		const val FILA = "fila"
		const val TITULO = "titulo"
		const val SECCION = "seccion"
		const val BUSCAR = "buscar"
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
		val seccion = Seccion.entries.firstOrNull { it.name == arguments?.getString(SECCION) } ?: Seccion.INICIO
		JellyfinTheme {
			val fila = arguments?.getString(FILA).orEmpty()
			val titulo = arguments?.getString(TITULO).orEmpty()
			if (arguments?.getBoolean(BUSCAR) == true) BuscarPantalla(fila, titulo.removePrefix("En "))
			else if (fila.esPlataforma()) PlataformaPantalla(fila, titulo.removePrefix("En "), seccion) else VerTodoPantalla(fila, titulo, seccion)
		}
	}
}

private enum class Filtro(val texto: String, val tipos: List<TipoTitulo>) {
	TODO("Todo", TipoTitulo.entries),
	SERIES("Series", listOf(TipoTitulo.SERIE)),
	PELICULAS("Películas", listOf(TipoTitulo.PELICULA)),

	// Only for libraries
	NOMBRE("A a Z", TipoTitulo.entries),
	RECIENTES("Recientes", TipoTitulo.entries),
	SIN_VER("No vistos", TipoTitulo.entries),
}

private val FILTROS_TIPO = listOf(Filtro.TODO, Filtro.SERIES, Filtro.PELICULAS)
private val FILTROS_BIBLIOTECA = listOf(Filtro.NOMBRE, Filtro.RECIENTES, Filtro.SIN_VER)

private var ultimoFiltro: Pair<String, Filtro>? = null

internal fun String.esPlataforma() = (startsWith("plataforma-") || startsWith("red-")) && Catalogo.SEPARADOR !in this

private val focosPlataforma = mutableMapOf<String, Pair<String, String>>()

private fun filtroInicial(clave: String, seccion: Seccion) = ultimoFiltro?.takeIf { it.first == clave }?.second ?: when (seccion) {
	Seccion.PELICULAS -> Filtro.PELICULAS
	Seccion.SERIES -> Filtro.SERIES
	else -> Filtro.TODO
}

/**
 * A platform with a row for each genre.
 */
@Composable
private fun PlataformaPantalla(plataforma: String, nombre: String, seccion: Seccion) {
	val catalogo = koinInject<Catalogo>()
	val navigation = koinInject<NavigationRepository>()
	var filtro by remember { mutableStateOf(filtroInicial(plataforma + seccion, seccion)) }
	val clave = "$plataforma/${filtro.name}"
	var filas by remember(filtro) { mutableStateOf(catalogo.ultimasPlataforma(plataforma, filtro.tipos)) }
	var error by remember(filtro) { mutableStateOf<String?>(null) }

	LaunchedEffect(filtro) {
		while (true) {
			val resultado = intentar {
				catalogo.filasPlataforma(plataforma, filtro.tipos).collect { nuevas ->
					error = null
					if (nuevas.size >= filas.size) filas = nuevas
				}
			}
			if (resultado.isSuccess) break
			if (filas.isEmpty()) error = resultado.exceptionOrNull()?.mensajeCasa()
			delay(5_000)
		}
	}

	PantallaFilas(
		pantalla = clave,
		filas = filas,
		error = error,
		version = 0,
		ultimoFoco = { focosPlataforma[clave] },
		onFoco = { fila, titulo -> focosPlataforma[clave] = fila to titulo },
		onVerMas = { fila -> navigation.navigate(Destinations.verTodo(fila.clave, "$nombre: ${fila.titulo.replaceFirstChar { it.lowercase() }}", seccion)) },
	) { requester ->
		// Networks only have series
		Encabezado(plataforma, nombre, if (plataforma.startsWith("red-")) emptyList() else FILTROS_TIPO, filtro, requester) {
			filtro = it
			ultimoFiltro = plataforma + seccion to it
		}
	}
}

@Composable
private fun Encabezado(fila: String, nombre: String, filtros: List<Filtro>, filtro: Filtro, focusRequester: FocusRequester, onFiltro: (Filtro) -> Unit) = Row(
	modifier = Modifier
		.fillMaxWidth()
		.padding(start = MARGEN, end = MARGEN, top = 18.dp, bottom = 10.dp)
		.height(40.dp),
	horizontalArrangement = Arrangement.SpaceBetween,
	verticalAlignment = Alignment.CenterVertically,
) {
	Logo(logoFila(fila), nombre, 28.dp) {
		Text(nombre, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
	Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
		val navigation = koinInject<NavigationRepository>()
		Button(
			onClick = { navigation.navigate(Destinations.buscarEn(fila, nombre)) },
			shape = CircleShape,
			colors = ButtonDefaults.colors(
				containerColor = Color.Transparent,
				contentColor = Color.White,
				focusedContainerColor = Color.White,
				focusedContentColor = CasaColores.fondo,
			),
			modifier = if (filtros.isEmpty()) Modifier.focusRequester(focusRequester) else Modifier,
		) {
			Icon(painterResource(R.drawable.ic_search), contentDescription = null, modifier = Modifier.size(18.dp))
			Text(" Buscar", fontWeight = FontWeight.Bold, maxLines = 1)
		}
		for (opcion in filtros) Button(
			onClick = { onFiltro(opcion) },
			shape = CircleShape,
			colors = ButtonDefaults.colors(
				containerColor = if (opcion == filtro) Color.White.copy(alpha = 0.22f) else Color.Transparent,
				contentColor = Color.White,
				focusedContainerColor = Color.White,
				focusedContentColor = CasaColores.fondo,
			),
			modifier = if (opcion == filtro) Modifier.focusRequester(focusRequester) else Modifier,
		) { Text(opcion.texto, fontWeight = FontWeight.Bold, maxLines = 1) }
	}
}

@Composable
private fun VerTodoPantalla(fila: String, nombre: String, seccion: Seccion) {
	val esBiblioteca = fila.startsWith(Catalogo.BIBLIOTECA)
	var filtro by remember {
		mutableStateOf(if (esBiblioteca) ultimoFiltro?.takeIf { it.first == fila + seccion }?.second ?: Filtro.NOMBRE else filtroInicial(fila + seccion, seccion))
	}
	val focusRequester = remember { FocusRequester() }

	Column(
		Modifier
			.fillMaxSize()
			.background(CasaColores.fondo)
			.mantenerArriba { runCatching { focusRequester.requestFocus() } }
	) {
		val filtros = when {
			esBiblioteca -> FILTROS_BIBLIOTECA
			fila == Catalogo.MIS_SERIES || fila == Catalogo.MIS_PELICULAS || fila.startsWith("red-") -> emptyList()
			else -> FILTROS_TIPO
		}
		Encabezado(fila, nombre, filtros, filtro, focusRequester) {
			filtro = it
			ultimoFiltro = fila + seccion to it
		}
		// Every filter has its own list and position
		androidx.compose.runtime.key(filtro) { Grilla(fila, filtro) }
	}
}

@Composable
private fun Grilla(fila: String, filtro: Filtro) {
	val catalogo = koinInject<Catalogo>()
	val (abrir, mantener) = rememberAbrirTitulo()
	val focusRequester = remember { FocusRequester() }
	val clave = "$fila/${filtro.name}"
	val estado = remember { guardado?.takeIf { it.clave == clave && it.vigente } ?: EstadoVerTodo(clave).also { guardado = it } }

	// Something could have been marked as seen in the previous screen
	var titulos by remember { mutableStateOf(catalogo.visibles(fila, estado.titulos).also { estado.titulos = it }) }
	val focoInicial = remember { estado.foco?.takeIf { foco -> titulos.any { it.clave == foco } }.also { estado.foco = it } }
	var cargando by remember { mutableStateOf(false) }
	var error by remember { mutableStateOf<String?>(null) }
	val filas = remember(titulos) { titulos.chunked(COLUMNAS) }
	val listState = rememberLazyListState(remember { filas.indexOfFirst { fila -> fila.any { it.clave == focoInicial } }.coerceAtLeast(0) })

	// Load the next page before the end is reached
	LaunchedEffect(Unit) {
		while (!estado.completo) {
			snapshotFlow { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= titulos.size / COLUMNAS - FILAS_ANTICIPADAS }.first { it }
			cargando = true
			val resultado = intentar {
				if (fila.startsWith(Catalogo.BIBLIOTECA)) catalogo.biblioteca(
					id = fila.removePrefix(Catalogo.BIBLIOTECA),
					recientes = filtro == Filtro.RECIENTES,
					sinVer = filtro == Filtro.SIN_VER,
					pagina = estado.pagina + 1,
				) else catalogo.pagina(fila, filtro.tipos, estado.pagina + 1)
			}
			cargando = false
			if (resultado.isFailure) {
				error = resultado.exceptionOrNull()?.mensajeCasa()
				delay(5_000)
				continue
			}
			error = null
			val nuevos = resultado.getOrNull()
			if (nuevos == null) {
				estado.completo = true
			} else {
				estado.pagina++
				estado.titulos = (estado.titulos + nuevos).distinctBy { it.clave }
				titulos = estado.titulos
			}
		}
	}

	val primero = focoInicial ?: titulos.firstOrNull()?.clave
	LaunchedEffect(primero) {
		if (primero != null && estado.foco == focoInicial) repeat(10) {
			delay(40)
			if (estado.foco != null && it > 0) return@LaunchedEffect
			runCatching { focusRequester.requestFocus() }
		}
	}

	Box(Modifier.fillMaxSize()) {
		LazyColumn(
			state = listState,
			contentPadding = PaddingValues(start = MARGEN, top = 4.dp, bottom = 60.dp),
			verticalArrangement = Arrangement.spacedBy(10.dp),
			modifier = Modifier.focusGroup(),
		) {
			itemsIndexed(filas, key = { _, fila -> fila.first().clave }, contentType = { _, _ -> "fila" }) { _, fila ->
				Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
					fila.forEach { titulo ->
						AficheGrilla(
							titulo = titulo,
							ancho = ANCHO_POSTER,
							alto = ALTO_POSTER,
							onClick = { abrir(titulo) },
							onLongClick = { mantener(titulo) },
							onFocus = { estado.foco = titulo.clave },
							mostrarVisto = titulo.item?.userData?.played == true || catalogo.estaVista(titulo),
							modifier = if (titulo.clave == primero) Modifier.focusRequester(focusRequester) else Modifier,
						)
					}
				}
			}
		}
		if (error != null && titulos.isEmpty()) Text(error.orEmpty(), color = CasaColores.textoSuave, fontSize = 16.sp, modifier = Modifier.align(Alignment.Center))
		else if (cargando) CircularProgressIndicator(
			modifier = Modifier
				.align(if (titulos.isEmpty()) Alignment.Center else Alignment.BottomCenter)
				.padding(14.dp)
				.size(if (titulos.isEmpty()) 36.dp else 22.dp),
			color = CasaColores.violeta,
		)
	}
}
