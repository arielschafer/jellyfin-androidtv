package org.jellyfin.androidtv.movil

import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.casa.CasaApi
import org.jellyfin.androidtv.casa.CasaColores
import org.jellyfin.androidtv.casa.Catalogo
import org.jellyfin.androidtv.casa.Seccion
import org.jellyfin.androidtv.casa.TipoTitulo
import org.jellyfin.androidtv.casa.Titulo
import org.jellyfin.androidtv.casa.intentar
import org.jellyfin.androidtv.casa.mensajeCasa
import org.jellyfin.androidtv.ui.base.TypographyDefaults
import org.koin.compose.koinInject

private const val ESPERA_ESCRITURA = 450L

private fun columnas() = GridCells.Adaptive(104.dp)

@Composable
private fun Caja(texto: String, onTexto: (String) -> Unit, sugerencia: String, onListo: () -> Unit) {
	val foco = LocalFocusManager.current
	Row(
		Modifier.fillMaxWidth().padding(horizontal = MARGEN_MOVIL, vertical = 8.dp).height(46.dp).background(Negros.control, RoundedCornerShape(10.dp)).padding(start = 12.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Icon(painterResource(R.drawable.ic_search), null, Modifier.size(20.dp), tint = Negros.suave)
		Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
			if (texto.isEmpty()) Text(sugerencia, color = Negros.suave, fontSize = 16.sp)
			BasicTextField(
				value = texto,
				onValueChange = onTexto,
				singleLine = true,
				textStyle = TypographyDefaults.Default.copy(color = Color.White, fontSize = 16.sp),
				cursorBrush = SolidColor(CasaColores.violeta),
				keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
				keyboardActions = KeyboardActions(onSearch = {
					onListo()
					foco.clearFocus()
				}),
				modifier = Modifier.fillMaxWidth(),
			)
		}
		if (texto.isNotEmpty()) Icono(R.drawable.ic_movil_cerrar, "Borrar", tamano = 18.dp) { onTexto("") }
	}
}

@Composable
fun BuscarMovil(navegador: Navegador) {
	val catalogo = koinInject<Catalogo>()
	val casa = koinInject<CasaApi>()
	val busqueda = remember { catalogo.busqueda(null) }
	var texto by remember { mutableStateOf(busqueda.texto) }
	var resultados by remember { mutableStateOf(busqueda.resultados) }
	var buscando by remember { mutableStateOf(false) }
	var historial by remember { mutableStateOf(casa.busquedas) }
	var elegido by remember { mutableStateOf<Titulo?>(null) }

	LaunchedEffect(texto) {
		if (texto == busqueda.texto && resultados.isNotEmpty()) return@LaunchedEffect
		busqueda.texto = texto
		if (texto.isBlank()) {
			resultados = emptyList()
			busqueda.resultados = emptyList()
			return@LaunchedEffect
		}
		delay(ESPERA_ESCRITURA)
		buscando = true
		resultados = intentar { catalogo.buscar(texto.trim()) }.getOrDefault(emptyList())
		busqueda.resultados = resultados
		buscando = false
	}
	fun recordar() {
		casa.recordarBusqueda(texto)
		historial = casa.busquedas
	}

	Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
		Caja(texto, { texto = it }, "Series y películas", ::recordar)
		val version by catalogo.version.collectAsState()
		val sugeridos = remember(version) { catalogo.recomendaciones() }
		val visibles = if (texto.isBlank()) sugeridos else resultados
		LazyVerticalGrid(
			columns = columnas(),
			contentPadding = PaddingValues(start = MARGEN_MOVIL, end = MARGEN_MOVIL, bottom = 24.dp),
			horizontalArrangement = Arrangement.spacedBy(8.dp),
			verticalArrangement = Arrangement.spacedBy(8.dp),
			modifier = Modifier.fillMaxSize(),
		) {
			if (texto.isBlank() && historial.isNotEmpty()) item(key = "historial", span = { GridItemSpan(maxLineSpan) }) {
				Column {
					Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
						Text("Búsquedas recientes", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
						Text("Borrar", color = CasaColores.violeta, fontSize = 13.sp, modifier = Modifier.clickable {
							casa.olvidarBusquedas()
							historial = emptyList()
						}.padding(8.dp))
					}
					for (anterior in historial.take(6)) Row(Modifier.fillMaxWidth().clickable { texto = anterior }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
						Icon(painterResource(R.drawable.ic_time), null, Modifier.size(18.dp), tint = Negros.suave)
						Text(anterior, fontSize = 15.sp, modifier = Modifier.padding(start = 12.dp))
					}
				}
			}
			item(key = "titulo", span = { GridItemSpan(maxLineSpan) }) {
				if (buscando) Cargando(Modifier.fillMaxWidth().height(90.dp))
				else Text(
					when {
						texto.isBlank() -> if (visibles.isEmpty()) "" else "Recomendados"
						visibles.isEmpty() -> "Sin resultados para «$texto»"
						else -> "Resultados"
					},
					fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 6.dp),
				)
			}
			items(visibles, key = { it.clave }) { titulo ->
				AficheMovil(titulo, Modifier.fillMaxWidth(), vista = catalogo.estaVista(titulo), onLargo = { elegido = titulo }) {
					if (texto.isNotBlank()) recordar()
					navegador.abrir(titulo)
				}
			}
		}
	}
	elegido?.let { MenuTituloMovil(it, navegador) { elegido = null } }
}

private enum class Tipos(val texto: String, val tipos: List<TipoTitulo>) {
	TODO("Todo", TipoTitulo.entries),
	SERIES("Series", listOf(TipoTitulo.SERIE)),
	PELICULAS("Películas", listOf(TipoTitulo.PELICULA)),
}

private fun Seccion.inicial() = when (this) {
	Seccion.SERIES -> Tipos.SERIES
	Seccion.PELICULAS -> Tipos.PELICULAS
	else -> Tipos.TODO
}

@Composable
private fun Filtros(elegido: Tipos, onElegido: (Tipos) -> Unit) = Row(Modifier.padding(horizontal = MARGEN_MOVIL, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
	for (tipo in Tipos.entries) Pastilla(tipo.texto, tipo == elegido) { onElegido(tipo) }
}

/**
 * Every title of a row, more pages are loaded while scrolling.
 */
@Composable
fun GrillaMovil(navegador: Navegador, pantalla: Pantalla.Grilla) {
	val catalogo = koinInject<Catalogo>()
	var tipos by rememberSaveable { mutableStateOf(pantalla.seccion.inicial()) }
	Column(Modifier.fillMaxSize()) {
		Encabezado(pantalla.nombre, navegador::volver)
		if (pantalla.fila != Catalogo.MIS_SERIES && pantalla.fila != Catalogo.MIS_PELICULAS) Filtros(tipos) { tipos = it }
		Titulos(navegador, "${pantalla.fila}-$tipos", buscarEn = pantalla.fila) { pagina -> catalogo.pagina(pantalla.fila, tipos.tipos, pagina) }
	}
}

@Composable
fun ColeccionMovil(navegador: Navegador, pantalla: Pantalla.Coleccion) {
	val catalogo = koinInject<Catalogo>()
	Column(Modifier.fillMaxSize()) {
		Encabezado(pantalla.nombre, navegador::volver)
		Titulos(navegador, pantalla.clave, buscarEn = null) { pagina -> catalogo.biblioteca(pantalla.item.toString(), recientes = false, sinVer = false, pagina = pagina) }
	}
}

@Composable
private fun Titulos(navegador: Navegador, clave: String, buscarEn: String?, cargar: suspend (Int) -> List<Titulo>?) {
	val catalogo = koinInject<Catalogo>()
	var titulos by remember(clave) { mutableStateOf<List<Titulo>>(emptyList()) }
	var pagina by remember(clave) { mutableIntStateOf(1) }
	var fin by remember(clave) { mutableStateOf(false) }
	var cargando by remember(clave) { mutableStateOf(false) }
	var error by remember(clave) { mutableStateOf<String?>(null) }
	var texto by rememberSaveable(clave) { mutableStateOf("") }
	var encontrados by remember(clave) { mutableStateOf<List<Titulo>?>(null) }
	var elegido by remember { mutableStateOf<Titulo?>(null) }
	val estado = rememberLazyGridState()
	val cerca by remember { derivedStateOf { (estado.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= estado.layoutInfo.totalItemsCount - 9 } }

	LaunchedEffect(clave, cerca, pagina) {
		if (fin || cargando || !(cerca || titulos.isEmpty())) return@LaunchedEffect
		cargando = true
		intentar { cargar(pagina) }.onSuccess { nuevos ->
			if (nuevos == null) fin = true else {
				titulos = (titulos + nuevos).distinctBy { it.clave }
				pagina++
			}
		}.onFailure {
			error = it.mensajeCasa()
			fin = true
		}
		cargando = false
	}
	LaunchedEffect(clave, texto) {
		if (texto.isBlank() || buscarEn == null) {
			encontrados = null
			return@LaunchedEffect
		}
		delay(ESPERA_ESCRITURA)
		encontrados = intentar { catalogo.buscarEn(buscarEn, texto.trim()) }.getOrDefault(emptyList())
	}

	if (buscarEn != null) Caja(texto, { texto = it }, "Buscar en esta sección", {})
	val version by catalogo.version.collectAsState()
	val visibles = encontrados ?: remember(version, titulos) { if (buscarEn == null) titulos else catalogo.visibles(buscarEn, titulos) }
	LazyVerticalGrid(
		columns = columnas(),
		state = estado,
		contentPadding = PaddingValues(start = MARGEN_MOVIL, end = MARGEN_MOVIL, top = 6.dp, bottom = 24.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		verticalArrangement = Arrangement.spacedBy(8.dp),
		modifier = Modifier.fillMaxSize(),
	) {
		items(visibles, key = { it.clave }) { titulo -> AficheMovil(titulo, Modifier.fillMaxWidth(), vista = catalogo.estaVista(titulo), onLargo = { elegido = titulo }) { navegador.abrir(titulo) } }
		item(key = "pie", span = { GridItemSpan(maxLineSpan) }) {
			when {
				cargando && encontrados == null || texto.isNotBlank() && encontrados == null -> Cargando(Modifier.fillMaxWidth().height(110.dp))
				visibles.isEmpty() -> Text(error ?: "No hay títulos para mostrar", color = Negros.suave, fontSize = 14.sp, modifier = Modifier.padding(20.dp))
			}
		}
	}
	elegido?.let { MenuTituloMovil(it, navegador) { elegido = null } }
}

/**
 * The rows of a single platform.
 */
@Composable
fun PlataformaMovil(navegador: Navegador, pantalla: Pantalla.Plataforma) {
	val catalogo = koinInject<Catalogo>()
	var tipos by rememberSaveable { mutableStateOf(pantalla.seccion.inicial()) }
	var filas by remember(tipos) { mutableStateOf(catalogo.ultimasPlataforma(pantalla.fila, tipos.tipos)) }
	var error by remember { mutableStateOf<String?>(null) }
	var cargando by remember { mutableStateOf(true) }
	var elegido by remember { mutableStateOf<Titulo?>(null) }
	val version by catalogo.version.collectAsState()
	LaunchedEffect(version) { catalogo.ultimasPlataforma(pantalla.fila, tipos.tipos).let { if (it.isNotEmpty()) filas = it } }
	LaunchedEffect(tipos) {
		cargando = true
		error = null
		intentar { catalogo.filasPlataforma(pantalla.fila, tipos.tipos).collect { if (it.size >= filas.size) filas = it } }.onFailure { if (filas.isEmpty()) error = it.mensajeCasa() }
		cargando = false
	}
	Column(Modifier.fillMaxSize()) {
		Encabezado(pantalla.nombre, navegador::volver) {
			Text("Ver todo", color = CasaColores.violeta, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { navegador.abrir(Pantalla.Grilla(pantalla.fila, pantalla.nombre, pantalla.seccion)) }.padding(12.dp))
		}
		Filtros(tipos) { tipos = it }
		LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
			items(filas, key = { it.clave }) { fila ->
				FilaAfiches(fila, navegador::abrir, { elegido = it }) { navegador.abrir(Pantalla.Grilla(fila.clave, "${pantalla.nombre}: ${fila.titulo}", pantalla.seccion)) }
			}
			if (cargando) item(key = "cargando") { Cargando(Modifier.fillMaxWidth().height(if (filas.isEmpty()) 380.dp else 100.dp)) }
			error?.let { item(key = "error") { Text(it, color = Negros.suave, modifier = Modifier.padding(24.dp)) } }
		}
	}
	elegido?.let { MenuTituloMovil(it, navegador) { elegido = null } }
}

/**
 * A new profile has nothing to learn from, so ask for some titles the first time.
 */
@Composable
fun GustosMovil(navegador: Navegador) {
	val catalogo = koinInject<Catalogo>()
	var opciones by remember { mutableStateOf<List<Titulo>?>(null) }
	var elegidos by remember { mutableStateOf<List<Titulo>>(emptyList()) }
	var guardando by remember { mutableStateOf(false) }
	LaunchedEffect(Unit) { opciones = intentar { catalogo.conocidos() }.getOrDefault(emptyList()) }
	LaunchedEffect(guardando) {
		if (!guardando) return@LaunchedEffect
		intentar { catalogo.algoritmo.elegidos(elegidos) }
		catalogo.recargar(todo = true)
		navegador.volver()
	}
	Column(Modifier.fillMaxSize().statusBarsPadding()) {
		Text("Elija algunos títulos que le gusten", fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = MARGEN_MOVIL, end = MARGEN_MOVIL, top = 14.dp))
		Text("Con tres alcanza para empezar a recomendarle contenido", color = Negros.suave, fontSize = 14.sp, modifier = Modifier.padding(horizontal = MARGEN_MOVIL, vertical = 6.dp))
		val lista = opciones
		if (lista == null) Cargando(Modifier.weight(1f).fillMaxWidth()) else LazyVerticalGrid(
			columns = columnas(),
			contentPadding = PaddingValues(MARGEN_MOVIL),
			horizontalArrangement = Arrangement.spacedBy(8.dp),
			verticalArrangement = Arrangement.spacedBy(8.dp),
			modifier = Modifier.weight(1f),
		) {
			items(lista, key = { it.clave }) { titulo ->
				val elegido = titulo in elegidos
				Box {
					AficheMovil(titulo, Modifier.fillMaxWidth()) { elegidos = if (elegido) elegidos - titulo else elegidos + titulo }
					if (elegido) Box(Modifier.matchParentSize().background(CasaColores.borde.copy(alpha = 0.55f), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(40.dp)) }
				}
			}
		}
		BotonGrande(if (guardando) "Guardando…" else if (elegidos.isEmpty()) "Omitir" else "Continuar (${elegidos.size})", null, Modifier.padding(MARGEN_MOVIL), principal = elegidos.isNotEmpty(), habilitado = !guardando) { guardando = true }
	}
}
