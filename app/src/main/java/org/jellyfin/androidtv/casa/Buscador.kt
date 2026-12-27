package org.jellyfin.androidtv.casa

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.search.composable.SearchTextInput
import org.jellyfin.androidtv.ui.search.composable.SearchVoiceInput
import org.koin.compose.koinInject

private const val ESPERA_BUSQUEDA = 450L
private const val MAX_SUGERIDOS = 24
private const val ESPERA_HISTORIAL = 3_000L
private const val COLUMNAS = 4
private const val TECLAS_POR_FILA = 6
private val TECLAS = "abcdefghijklmnopqrstuvwxyz1234567890".toList().chunked(TECLAS_POR_FILA)
private val ANCHO_PANEL = 226.dp
private val ANCHO_POSTER = 149.dp
private val ALTO_POSTER = 212.dp

/**
 * Search with an on-screen keyboard and genres at the left and the results at the right.
 */
@Composable
fun BuscarPantalla(dentroDe: String? = null, nombre: String = "") {
	val catalogo = koinInject<Catalogo>()
	val casa = koinInject<CasaApi>()
	var historial by remember { mutableStateOf(casa.busquedas) }
	val (abrir, mantener) = rememberAbrirTitulo()
	val teclado = remember { FocusRequester() }
	val volver = remember { FocusRequester() }
	val campo = remember { FocusRequester() }
	val busqueda = remember { catalogo.busqueda(dentroDe) }
	val claveInicial = remember { if (dentroDe == null) catalogo.ultimoFoco[Seccion.BUSCAR]?.second else busqueda.foco }
	// Only platforms can be divided by genre
	val conGeneros = dentroDe == null || dentroDe.esPlataforma()
	var sugeridos by remember { mutableStateOf(if (dentroDe == null) catalogo.recomendaciones() else emptyList()) }

	var texto by remember { mutableStateOf(busqueda.texto) }
	var genero by remember { mutableStateOf(busqueda.genero) }
	var conCampo by remember { mutableStateOf(false) }
	var buscando by remember { mutableStateOf(false) }
	var resultados by remember { mutableStateOf(busqueda.resultados.ifEmpty { sugeridos }) }

	fun escribir(nuevo: String) {
		genero = null
		texto = nuevo.trimStart()
	}

	LaunchedEffect(Unit) {
		// Return to the title that was opened
		val enResultados = claveInicial != null && resultados.any { it.clave == claveInicial }
		repeat(20) {
			delay(50)
			if (runCatching { (if (enResultados) volver else teclado).requestFocus() }.isSuccess) return@LaunchedEffect
		}
	}

	LaunchedEffect(texto, genero) {
		val consulta = texto.trim()
		if (consulta == busqueda.texto.trim() && genero == busqueda.genero && busqueda.resultados.isNotEmpty()) return@LaunchedEffect

		val actual = genero
		val lista = when {
			actual != null -> {
				buscando = true
				intentar { catalogo.pagina((if (dentroDe == null) "" else dentroDe + Catalogo.SEPARADOR) + "genero-$actual", TipoTitulo.entries, 1) }.getOrNull().orEmpty()
			}
			consulta.length >= 2 -> {
				delay(ESPERA_BUSQUEDA)
				buscando = true
				intentar { if (dentroDe == null) catalogo.buscar(consulta) else catalogo.buscarEn(dentroDe, consulta) }.getOrDefault(emptyList())
			}
			dentroDe == null -> catalogo.recomendaciones()
			else -> {
				if (sugeridos.isEmpty()) {
					buscando = true
					sugeridos = intentar {
						if (dentroDe.startsWith(Catalogo.BIBLIOTECA)) catalogo.biblioteca(dentroDe.removePrefix(Catalogo.BIBLIOTECA), recientes = true, sinVer = false, pagina = 1)
						else catalogo.pagina(dentroDe, TipoTitulo.entries, 1)
					}.getOrNull().orEmpty().distinctBy { it.clave }.take(MAX_SUGERIDOS)
				}
				sugeridos
			}
		}
		buscando = false
		resultados = lista
		busqueda.texto = texto
		busqueda.genero = actual
		busqueda.resultados = if (actual != null || consulta.length >= 2) lista else emptyList()
		// Remember it when the user stops writing
		if (actual == null && consulta.length >= 3 && lista.isNotEmpty()) {
			delay(ESPERA_HISTORIAL)
			casa.recordarBusqueda(consulta)
			historial = casa.busquedas
		}
	}

	val menuRequester = remember { FocusRequester() }
	Column(
		Modifier
			.fillMaxSize()
			.background(CasaColores.fondo)
			.mantenerArriba { runCatching { menuRequester.requestFocus() } }
			.onPreviewKeyEvent { event ->
				// Support remotes and phones with a keyboard
				if (conCampo || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
				val letra = event.nativeKeyEvent.unicodeChar.toChar()
				when {
					event.key == Key.Backspace -> escribir(texto.dropLast(1))
					letra.isLetterOrDigit() || event.key == Key.Spacebar -> escribir(texto + letra)
					else -> return@onPreviewKeyEvent false
				}
				true
			}
	) {
		if (dentroDe == null) CineMenu(Seccion.BUSCAR, focusRequester = menuRequester)
		else Row(
			modifier = Modifier
				.fillMaxWidth()
				.padding(start = MARGEN, end = MARGEN, top = 18.dp, bottom = 14.dp)
				.height(36.dp),
			horizontalArrangement = Arrangement.spacedBy(12.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
			Text("Buscar en", color = CasaColores.textoSuave, fontSize = 18.sp)
			Logo(logoFila(dentroDe), nombre, 24.dp) {
				Text(nombre, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
		Row(Modifier.padding(start = MARGEN), horizontalArrangement = Arrangement.spacedBy(38.dp)) {
			Column(
				modifier = Modifier
					.width(ANCHO_PANEL)
					.fillMaxHeight()
					.focusRestorer()
					.focusGroup(),
				verticalArrangement = Arrangement.spacedBy(2.dp),
			) {
				Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
					Tecla(onClick = { escribir("$texto ") }, modifier = Modifier.weight(1f)) { color ->
						Icon(painterResource(R.drawable.ic_casa_espacio), contentDescription = "Espacio", tint = color, modifier = Modifier.size(20.dp))
					}
					Tecla(onClick = { escribir(texto.dropLast(1)) }, modifier = Modifier.weight(1f)) { color ->
						Icon(painterResource(R.drawable.ic_casa_borrar), contentDescription = "Borrar", tint = color, modifier = Modifier.size(20.dp))
					}
					Tecla(onClick = { conCampo = !conCampo }, modifier = Modifier.weight(1f)) { color ->
						Icon(painterResource(R.drawable.ic_casa_teclado), contentDescription = "Teclado", tint = color, modifier = Modifier.size(20.dp))
					}
					SearchVoiceInput(onQueryChange = ::escribir, onQuerySubmit = {})
				}
				TECLAS.forEachIndexed { fila, teclas ->
					Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
						teclas.forEachIndexed { columna, tecla ->
							Tecla(
								onClick = { escribir(texto + tecla) },
								modifier = Modifier
									.weight(1f)
									.then(if (fila == 0 && columna == 0) Modifier.focusRequester(teclado) else Modifier),
							) { color -> Text(tecla.toString(), color = color, fontSize = 16.sp) }
						}
					}
				}
				if (conGeneros || historial.isNotEmpty()) LazyColumn(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
					if (historial.isNotEmpty()) {
						item(key = "historial") { TituloLista("Búsquedas recientes") }
						items(historial, key = { "historial-$it" }) { anterior ->
							Opcion(anterior, activa = genero == null && texto.trim().equals(anterior, ignoreCase = true)) { escribir(anterior) }
						}
						item(key = "borrar-historial") {
							Opcion("Borrar historial", activa = false) {
								runCatching { teclado.requestFocus() }
								casa.olvidarBusquedas()
								historial = emptyList()
							}
						}
						if (conGeneros) item(key = "generos") { TituloLista("Géneros") }
					}
					if (conGeneros) items(catalogo.generos) { nombre ->
						Opcion(nombre.replaceFirstChar { it.uppercase() }, activa = genero == nombre) {
							texto = ""
							genero = nombre
						}
					}
				}
			}

			Column(Modifier.fillMaxSize()) {
				if (conCampo) {
					LaunchedEffect(Unit) { runCatching { campo.requestFocus() } }
					SearchTextInput(
						query = texto,
						onQueryChange = ::escribir,
						onQuerySubmit = { conCampo = false },
						modifier = Modifier
							.padding(end = MARGEN, bottom = 8.dp)
							.fillMaxWidth()
							.focusRequester(campo),
					)
				} else Row(
					modifier = Modifier.height(38.dp),
					horizontalArrangement = Arrangement.spacedBy(12.dp),
					verticalAlignment = Alignment.CenterVertically,
				) {
					Text(
						text = when {
							genero != null -> genero.orEmpty().replaceFirstChar { it.uppercase() }
							texto.isNotEmpty() -> texto
							dentroDe != null -> "Sugerencias"
							else -> "Recomendaciones"
						},
						color = Color.White,
						fontSize = 21.sp,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
					)
					if (buscando) CircularProgressIndicator(Modifier.size(18.dp), color = CasaColores.violeta)
				}

				if (resultados.isEmpty() && !buscando && texto.trim().length >= 2) Text(
					"No hay resultados para “${texto.trim()}”",
					color = CasaColores.textoSuave,
					fontSize = 15.sp,
				)
				val filas = remember(resultados) { resultados.chunked(COLUMNAS) }
				val indiceInicial = remember { filas.indexOfFirst { fila -> fila.any { it.clave == claveInicial } }.coerceAtLeast(0) }
				LazyColumn(
					state = rememberLazyListState(indiceInicial),
					contentPadding = PaddingValues(top = 4.dp, bottom = 60.dp),
					verticalArrangement = Arrangement.spacedBy(8.dp),
					modifier = Modifier.focusGroup(),
				) {
					itemsIndexed(filas, key = { _, fila -> fila.first().clave }) { _, fila ->
						Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
							fila.forEach { titulo ->
								AficheGrilla(
									titulo = titulo,
									ancho = ANCHO_POSTER,
									alto = ALTO_POSTER,
									onClick = {
										if (genero == null && texto.trim().length >= 2) {
											casa.recordarBusqueda(texto)
											historial = casa.busquedas
										}
										abrir(titulo)
									},
									onLongClick = { mantener(titulo) },
									onFocus = {
										if (dentroDe == null) catalogo.ultimoFoco[Seccion.BUSCAR] = "resultados" to titulo.clave else busqueda.foco = titulo.clave
									},
									modifier = if (titulo.clave == claveInicial) Modifier.focusRequester(volver) else Modifier,
								)
							}
						}
					}
				}
			}
		}
	}
}

@Composable
private fun Tecla(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable (color: Color) -> Unit) {
	var focused by remember { mutableStateOf(false) }
	Box(
		modifier = modifier
			.height(33.dp)
			.background(if (focused) Color.White else Color(0xFF1D1B25), RoundedCornerShape(4.dp))
			.onFocusChanged { focused = it.isFocused }
			.clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick),
		contentAlignment = Alignment.Center,
	) { content(if (focused) CasaColores.fondo else Color(0xFFDEDAF0)) }
}

@Composable
private fun TituloLista(texto: String) =
	Text(texto, color = CasaColores.textoSuave, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 4.dp))

@Composable
private fun Opcion(texto: String, activa: Boolean, onClick: () -> Unit) {
	var focused by remember { mutableStateOf(false) }
	Box(
		modifier = Modifier
			.fillMaxWidth()
			.height(34.dp)
			.background(if (focused) Color.White else Color.Transparent, RoundedCornerShape(6.dp))
			.onFocusChanged { focused = it.isFocused }
			.clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
			.padding(horizontal = 10.dp),
		contentAlignment = Alignment.CenterStart,
	) {
		Text(
			texto,
			color = if (focused) CasaColores.fondo else if (activa) CasaColores.violeta else Color(0xFFDEDAF0),
			fontSize = 15.sp,
			fontWeight = FontWeight.Bold,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
	}
}
