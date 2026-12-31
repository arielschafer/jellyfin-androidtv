package org.jellyfin.androidtv.casa

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.compose.koinInject
import java.util.UUID

private const val TRAILERS = -1
private const val ESPERA_TEMPORADA = 180L
private const val ESPERA_BUSQUEDA = 6_000L
private val ANCHO_FOTO = 208.dp
private val ALTO_FOTO = 117.dp

class EpisodiosFragment : Fragment() {
	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
		JellyfinTheme {
			EpisodiosPantalla(
				tmdb = arguments?.getInt(DetalleFragment.TMDB)?.takeIf { it > 0 },
				item = arguments?.getString(DetalleFragment.ITEM)?.toUUIDOrNull(),
			)
		}
	}
}

@Composable
private fun SeguirPedidos(activo: Boolean, actualizar: () -> Unit) = LaunchedEffect(activo) {
	while (activo) {
		delay(REFRESCO)
		actualizar()
	}
}

/**
 * A row in the list at the right side.
 */
private data class Entrada(
	val clave: String,
	val nombre: String,
	val resumen: String,
	val pie: String,
	val etiqueta: String,
	val imagen: String?,
	val progreso: Float? = null,
	@param:DrawableRes val icono: Int? = null,
	val apagada: Boolean = false,
	val descargando: Boolean = false,
	val onClick: () -> Unit,
	val onLongClick: () -> Unit = {},
)

@Composable
private fun EpisodiosPantalla(tmdb: Int?, item: UUID?) {
	val fichas = koinInject<Fichas>()
	var ficha by remember { mutableStateOf(fichas.ultima(TipoTitulo.SERIE, tmdb, item)) }
	var error by remember { mutableStateOf<String?>(null) }
	var intento by remember { mutableIntStateOf(0) }

	LaunchedEffect(intento) {
		intentar { fichas.cargar(TipoTitulo.SERIE, tmdb, item).collect { ficha = it } }
			.onFailure { if (ficha == null) error = it.mensajeCasa() }
	}

	SeguirDescargas(ficha) { intento++ }

	Box(
		Modifier
			.fillMaxSize()
			.background(CasaColores.fondo)
	) {
		val actual = ficha
		if (actual != null) EpisodiosContenido(actual, actualizar = { intento++ })
		else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
			if (error != null) Text(error.orEmpty(), color = CasaColores.textoSuave, fontSize = 16.sp)
			else CircularProgressIndicator(Modifier.size(36.dp), color = CasaColores.violeta)
		}
	}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodiosContenido(ficha: Ficha, actualizar: () -> Unit) {
	val fichas = koinInject<Fichas>()
	val catalogo = koinInject<Catalogo>()
	val navigation = koinInject<NavigationRepository>()
	val mutation = koinInject<ItemMutationRepository>()
	val context = LocalContext.current
	val scope = rememberCoroutineScope()

	var seleccion by remember { mutableIntStateOf(ficha.siguiente?.parentIndexNumber
		?: ficha.descargas.mapNotNull { it.temporada }.minOrNull()?.takeIf { bajando -> ficha.temporadas.any { it.numero == bajando } }
		?: ficha.temporadas.firstOrNull()?.numero ?: TRAILERS) }
	var enfocada by remember { mutableIntStateOf(seleccion) }
	val capitulos = remember { mutableStateMapOf<Int, List<Capitulo>>() }
	val temporada = ficha.temporadas.firstOrNull { it.numero == seleccion }
	var pedidos by remember { mutableStateOf(emptySet<Pair<Int, Int>>()) }

	val enVivo = rememberEnVivo(ficha, ficha.enCamino || pedidos.isNotEmpty())

	// Keep looking for a while after asking for an episode, it takes some time to find it
	SeguirPedidos(pedidos.isNotEmpty(), actualizar)

	// Wait a moment so moving over the seasons doesn't load all of them
	LaunchedEffect(enfocada) {
		if (enfocada == seleccion) return@LaunchedEffect
		delay(ESPERA_TEMPORADA)
		seleccion = enfocada
	}

	LaunchedEffect(temporada, ficha.tmdb) {
		if (temporada == null) return@LaunchedEffect
		val propios = fichas.capitulosPropios(temporada)
		val anteriores = capitulos[temporada.numero].orEmpty().filter { it.item == null && propios.none { propio -> propio.numero == it.numero } }
		if (propios.isNotEmpty()) capitulos[temporada.numero] = (propios + anteriores).sortedBy { it.numero }
		capitulos[temporada.numero] = fichas.capitulos(ficha, temporada)
	}

	fun pedir(temporada: Temporada) {
		if (temporada.pedida) {
			Toast.makeText(context, if (temporada.sinEstrenar) "Descarga automática al estreno" else "Temporada solicitada · En espera de descarga", Toast.LENGTH_SHORT).show()
			return
		}
		elegirDescarga(context, temporada.nombre.lowercase()) { opciones ->
			scope.launch {
				pedirTemporada(context, catalogo, ficha, temporada.numero, temporada.sinEstrenar, opciones)
				actualizar()
			}
		}
	}

	fun pedirCapitulo(temporada: Temporada, capitulo: Capitulo) {
		val tmdb = ficha.tmdb ?: return
		val clave = temporada.numero to capitulo.numero
		if (clave in pedidos) return
		elegirDescarga(context, "episodio ${capitulo.numero}", conSiguientes = true) { opciones ->
			pedidos += clave
			Toast.makeText(context, "Buscando T${temporada.numero}: E${capitulo.numero}${if (opciones.siguientes) " y los siguientes" else ""}…", Toast.LENGTH_SHORT).show()
			scope.launch {
				intentar { catalogo.descargarCapitulo(tmdb, temporada.numero, capitulo.numero, opciones) }.onFailure {
					pedidos -= clave
					Toast.makeText(context, it.mensajeCasa(), Toast.LENGTH_LONG).show()
				}
				delay(ESPERA_BUSQUEDA)
				actualizar()
			}
		}
	}

	fun entrada(temporada: Temporada, capitulo: Capitulo): Entrada {
		val propio = capitulo.item
		val descarga = ficha.descargas.takeIf { propio == null }?.firstOrNull { it.temporada == temporada.numero && it.episodio == capitulo.numero }
		val vivo = enVivo.takeIf { propio == null }?.firstOrNull { it.bajada.temporada == temporada.numero && it.bajada.episodio == capitulo.numero }
		val progreso = vivo?.bajada?.progreso ?: descarga?.progreso
		val clave = temporada.numero to capitulo.numero
		val buscando = propio == null && progreso == null && (clave in pedidos || clave in ficha.buscando)
		return Entrada(
			clave = propio?.id?.toString() ?: "e${capitulo.numero}",
			nombre = capitulo.nombre,
			resumen = capitulo.resumen,
			pie = when {
				propio != null -> listOfNotNull(capitulo.minutos?.let { "$it min" }, "Visto".takeIf { capitulo.visto }).joinToString("  •  ")
				vivo?.lista == true -> "Disponible para reproducir  •  Descargando, ${((progreso ?: 0f) * 100).toInt()}%"
				vivo?.minutos != null -> "Descargando, ${((progreso ?: 0f) * 100).toInt()}%, disponible para reproducir en ${vivo.minutos} min"
				descarga != null -> descarga.texto
				vivo != null -> "Descargando, ${((progreso ?: 0f) * 100).toInt()}%"
				capitulo.sinEstrenar -> capitulo.fecha?.let { "Estreno: ${it.enTexto()}" } ?: "Sin fecha de estreno"
				buscando -> "Buscando fuentes de descarga"
				temporada.pedida -> "Solicitado · En espera de descarga"
				else -> "Descargar"
			},
			etiqueta = "T${temporada.numero}: E${capitulo.numero}",
			imagen = capitulo.imagen,
			progreso = progreso ?: capitulo.progreso ?: 1f.takeIf { capitulo.visto },
			descargando = progreso != null,
			icono = when {
				propio != null -> null
				vivo?.lista == true -> R.drawable.ic_play
				capitulo.sinEstrenar -> R.drawable.ic_casa_calendario
				else -> R.drawable.ic_casa_nube
			},
			apagada = propio == null && vivo?.lista != true,
			onClick = {
				when {
					propio != null -> fichas.reproducir(context, propio)
					vivo?.lista == true -> vivo.bajada.vivo?.let {
						navigation.navigate(Destinations.vivo(it.url, ficha.titulo.nombre, "T${temporada.numero}:E${capitulo.numero}  ${capitulo.nombre}", vivo.bajada.origen))
					}
					vivo?.minutos != null -> Toast.makeText(context, "Disponible para reproducir en ${vivo.minutos} min", Toast.LENGTH_SHORT).show()
					progreso != null -> Toast.makeText(context, descarga?.texto ?: "Descarga en curso", Toast.LENGTH_SHORT).show()
					// Not released yet, it can only be downloaded together with its season
					capitulo.sinEstrenar -> pedir(temporada)
					else -> pedirCapitulo(temporada, capitulo)
				}
			},
			onLongClick = {
				if (propio == null) pedir(temporada)
				else scope.launch {
					intentar { mutation.setPlayed(propio.id, !capitulo.visto) }.onSuccess {
						Toast.makeText(context, if (capitulo.visto) "Marcado como no visto" else "Marcado como visto", Toast.LENGTH_SHORT).show()
						actualizar()
					}
				}
			},
		)
	}

	val entradas: List<Entrada>? = if (seleccion == TRAILERS) ficha.trailers.map { trailer ->
		Entrada(
			clave = trailer.clave,
			nombre = trailer.nombre,
			resumen = "",
			pie = "",
			etiqueta = "",
			imagen = "https://i.ytimg.com/vi/${trailer.clave}/mqdefault.jpg",
			onClick = { navigation.navigate(Destinations.trailer(trailer.clave)) },
		)
	} else temporada?.let { capitulos[seleccion]?.map { capitulo -> entrada(temporada, capitulo) } }

	val focoTemporada = remember { FocusRequester() }
	val focoLista = remember { FocusRequester() }
	val inicial = entradas?.indexOfFirst { it.clave == ficha.siguiente?.id?.toString() }?.coerceAtLeast(0) ?: 0
	val listo = entradas != null
	var ultimo by remember(seleccion) { mutableIntStateOf(-1) }
	val listState = remember(seleccion, listo) { LazyListState(inicial) }
	val destino = if (ultimo >= 0) ultimo.coerceAtMost((entradas?.size ?: 1) - 1) else inicial
	var conFoco by remember { mutableStateOf(false) }

	fun irALista() {
		if (entradas.isNullOrEmpty()) return
		scope.launch {
			if (listState.layoutInfo.visibleItemsInfo.none { it.index == destino }) listState.scrollToItem(destino)
			delay(20)
			runCatching { focoLista.requestFocus() }
		}
	}

	// Start at the episode to continue with, or at the season when there is nothing to play
	LaunchedEffect(listo, ficha.siguiente == null) {
		if (!listo && ficha.siguiente != null) delay(1_500)
		repeat(12) {
			if (conFoco) return@LaunchedEffect
			delay(50)
			if (ficha.siguiente != null) {
				if (listo) runCatching { focoLista.requestFocus() }
			} else {
				runCatching { focoTemporada.requestFocus() }
			}
		}
		if (!conFoco) runCatching { focoTemporada.requestFocus() }
	}

	Row(Modifier.fillMaxSize()) {
		Column(
			modifier = Modifier
				.padding(start = 42.dp, top = 40.dp)
				.width(290.dp)
				.onFocusChanged { if (it.hasFocus) conFoco = true },
		) {
			TituloFicha(ficha, 26)
			Text(resumenDatos(ficha, corto = true), color = TEXTO_CLARO, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
			if (ficha.item != null) Iconos(ficha, ficha.item, Modifier.padding(top = 10.dp), abajo = true)

			val opciones = ficha.temporadas.map { it.numero } + listOfNotNull(TRAILERS.takeIf { ficha.trailers.isNotEmpty() })
			LazyColumn(
				modifier = Modifier
					.padding(top = 6.dp)
					.onPreviewKeyEvent {
						if (it.key != Key.DirectionRight) return@onPreviewKeyEvent false
						if (it.type == KeyEventType.KeyDown) irALista()
						true
					},
				state = remember { LazyListState((opciones.indexOf(seleccion) - 2).coerceAtLeast(0)) },
				contentPadding = PaddingValues(bottom = 40.dp),
				verticalArrangement = Arrangement.spacedBy(2.dp),
			) {
				itemsIndexed(opciones, key = { _, numero -> numero }) { _, numero ->
					val opcion = ficha.temporadas.firstOrNull { it.numero == numero }
					OpcionTemporada(
						texto = opcion?.nombre ?: "Tráileres",
						detalle = when {
							opcion == null -> if (ficha.trailers.size == 1) "1 video" else "${ficha.trailers.size} videos"
							opcion.sinEstrenar -> opcion.fecha?.enTexto() ?: "Sin fecha"
							opcion.capitulos == 1 -> "1 episodio"
							else -> "${opcion.capitulos} episodios"
						},
						icono = when {
							opcion == null || opcion.disponible -> null
							opcion.sinEstrenar -> if (opcion.pedida) R.drawable.ic_casa_agendado else R.drawable.ic_casa_calendario
							else -> R.drawable.ic_casa_nube
						},
						activa = numero == seleccion,
						onFocus = { enfocada = numero },
						onClick = { if (opcion != null && !opcion.disponible) pedir(opcion) else irALista() },
						modifier = if (numero == seleccion) Modifier.focusRequester(focoTemporada) else Modifier,
					)
				}
			}
		}

		Box(
			Modifier
				.padding(start = 34.dp)
				.fillMaxSize()
		) {
			when {
				entradas == null -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp), color = CasaColores.violeta)
				entradas.isEmpty() -> Text(
					if (temporada?.sinEstrenar == true) "No hay episodios disponibles" else "No hay información de los episodios",
					color = CasaColores.textoSuave,
					fontSize = 15.sp,
					modifier = Modifier.align(Alignment.Center),
				)
				else -> CompositionLocalProvider(LocalBringIntoViewSpec provides rememberPosicionFija(40.dp)) {
					LazyColumn(
						state = listState,
						contentPadding = PaddingValues(top = 40.dp, bottom = 380.dp, end = 42.dp),
						verticalArrangement = Arrangement.spacedBy(16.dp),
						modifier = Modifier
							.fillMaxSize()
							.onFocusChanged { if (it.hasFocus) conFoco = true }
							.onPreviewKeyEvent {
								if (it.key == Key.DirectionRight) return@onPreviewKeyEvent true
								if (it.key != Key.DirectionLeft) return@onPreviewKeyEvent false
								if (it.type == KeyEventType.KeyDown) runCatching { focoTemporada.requestFocus() }
								true
							},
					) {
						itemsIndexed(entradas, key = { _, entrada -> entrada.clave }, contentType = { _, _ -> "entrada" }) { index, entrada ->
							EntradaFila(
								entrada = entrada,
								onFocus = { ultimo = index },
								modifier = if (index == destino) Modifier.focusRequester(focoLista) else Modifier,
							)
						}
					}
				}
			}
		}
	}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OpcionTemporada(
	texto: String,
	detalle: String,
	@DrawableRes icono: Int?,
	activa: Boolean,
	onFocus: () -> Unit,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
) {
	var focused by remember { mutableStateOf(false) }
	val color = if (focused) CasaColores.fondo else Color.White
	val fondo = when {
		focused -> Color.White
		activa -> Color.White.copy(alpha = 0.28f)
		else -> Color.Transparent
	}
	Row(
		modifier = modifier
			.fillMaxWidth()
			.height(38.dp)
			.background(fondo, CircleShape)
			.onFocusChanged {
				focused = it.isFocused
				if (it.isFocused) onFocus()
			}
			.combinedClickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
			.padding(horizontal = 16.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Text(texto, color = color, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
		Text(detalle, color = color, fontSize = 12.sp, maxLines = 1)
		if (icono != null) Icon(painterResource(icono), contentDescription = null, tint = color, modifier = Modifier.padding(start = 8.dp).size(17.dp))
	}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntradaFila(entrada: Entrada, onFocus: () -> Unit, modifier: Modifier = Modifier) {
	var focused by remember { mutableStateOf(false) }
	Row(
		modifier = Modifier.fillMaxWidth(),
		horizontalArrangement = Arrangement.spacedBy(16.dp),
	) {
		Box(
			modifier
				.size(ANCHO_FOTO, ALTO_FOTO)
				.clip(RoundedCornerShape(8.dp))
				.bordeFoco { if (focused) 1f else 0f }
				.background(CasaColores.control)
				.onFocusChanged {
					focused = it.isFocused
					if (it.isFocused) onFocus()
				}
				.combinedClickable(remember { MutableInteractionSource() }, indication = null, onLongClick = entrada.onLongClick, onClick = entrada.onClick)
		) {
			AsyncImage(
				model = rememberImagen(entrada.imagen, ANCHO_FOTO, ALTO_FOTO),
				contentDescription = entrada.nombre,
				contentScale = ContentScale.Crop,
				alpha = if (entrada.apagada) 0.55f else 1f,
				modifier = Modifier.fillMaxSize(),
			)
			Box(
				Modifier
					.fillMaxSize()
					.background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f)))
			)
			if (entrada.icono != null) Box(
				modifier = Modifier
					.align(Alignment.Center)
					.size(40.dp)
					.background(Color.Black.copy(alpha = 0.6f), CircleShape),
				contentAlignment = Alignment.Center,
			) {
				Icon(painterResource(entrada.icono), contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
			}
			Column(
				Modifier
					.align(Alignment.BottomStart)
					.padding(horizontal = 10.dp, vertical = 9.dp)
			) {
				Text(entrada.etiqueta, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
				if (entrada.progreso != null) BarraProgreso(
					entrada.progreso,
					Modifier.padding(top = 4.dp).fillMaxWidth(),
					color = if (entrada.descargando) CasaColores.amarillo else CasaColores.violeta,
				)
			}
		}
		Column(Modifier.weight(1f)) {
			Text(textoEnCastellano(entrada.nombre, contexto = entrada.resumen), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
			if (entrada.resumen.isNotBlank()) Text(
				textoEnCastellano(entrada.resumen),
				color = TEXTO_CLARO,
				fontSize = 13.sp,
				lineHeight = 17.sp,
				maxLines = 4,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.padding(top = 3.dp),
			)
			if (entrada.pie.isNotBlank()) Text(entrada.pie, color = if (entrada.descargando) CasaColores.amarillo else CasaColores.textoSuave, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
		}
	}
}
