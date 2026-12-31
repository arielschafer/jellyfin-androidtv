package org.jellyfin.androidtv.movil

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.casa.ACLARACION_IDIOMA
import org.jellyfin.androidtv.casa.BarraProgreso
import org.jellyfin.androidtv.casa.Calidad
import org.jellyfin.androidtv.casa.Capitulo
import org.jellyfin.androidtv.casa.CasaApi
import org.jellyfin.androidtv.casa.CasaColores
import org.jellyfin.androidtv.casa.Catalogo
import org.jellyfin.androidtv.casa.EstadoTitulo
import org.jellyfin.androidtv.casa.Ficha
import org.jellyfin.androidtv.casa.Fichas
import org.jellyfin.androidtv.casa.Fila
import org.jellyfin.androidtv.casa.Gustos
import org.jellyfin.androidtv.casa.IdiomaAudio
import org.jellyfin.androidtv.casa.LogoOrigen
import org.jellyfin.androidtv.casa.Temporada
import org.jellyfin.androidtv.casa.Terminados
import org.jellyfin.androidtv.casa.TipoTitulo
import org.jellyfin.androidtv.casa.Titulo
import org.jellyfin.androidtv.casa.UltimaDescarga
import org.jellyfin.androidtv.casa.avance
import org.jellyfin.androidtv.casa.enTexto
import org.jellyfin.androidtv.casa.intentar
import org.jellyfin.androidtv.casa.lista
import org.jellyfin.androidtv.casa.mensajeCasa
import org.jellyfin.androidtv.casa.origen
import org.jellyfin.androidtv.casa.pedirTemporada
import org.jellyfin.androidtv.casa.rememberEnVivo
import org.jellyfin.androidtv.casa.resumenDatos
import org.jellyfin.androidtv.casa.sin4K
import org.jellyfin.androidtv.casa.texto
import org.jellyfin.androidtv.casa.textoEnCastellano
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject

private const val ACTUALIZAR = 15_000L

// It takes a while, so it continues when the screen is closed
private val buscando4K = mutableStateMapOf<String, Boolean>()

// The search takes a while and the message is easy to miss, so the result also stays in the button
private val fallo4K = mutableStateMapOf<String, String>()

/**
 * What the user has to choose before something starts.
 */
private sealed interface Eleccion {
	class ParaAgregar(val temporada: Int?, val capitulo: Int?, val sinEstrenar: Boolean) : Eleccion
	class ParaCelular(val videos: List<BaseItemDto>, val nombre: String) : Eleccion
	class Descargada(val id: String) : Eleccion
	data object En4K : Eleccion
	data object Eliminar : Eleccion
	data object Temporadas : Eleccion
}

@Composable
fun DetalleMovil(navegador: Navegador, pantalla: Pantalla.Detalle) {
	val fichas = koinInject<Fichas>()
	val catalogo = koinInject<Catalogo>()
	var ficha by remember { mutableStateOf(fichas.ultima(pantalla.tipo, pantalla.tmdb, pantalla.item)) }
	var error by remember { mutableStateOf<String?>(null) }
	var intento by remember { mutableIntStateOf(0) }
	var eleccion by remember { mutableStateOf<Eleccion?>(null) }
	var visible by remember { mutableStateOf(true) }
	DisposableEffect(Unit) { onDispose { visible = false } }
	var elegido by remember { mutableStateOf<Titulo?>(null) }

	LifecycleResumeEffect(Unit) {
		intento++
		onPauseOrDispose {}
	}
	LaunchedEffect(intento) {
		error = null
		intentar { fichas.cargar(pantalla.tipo, pantalla.tmdb, pantalla.item).collect { ficha = it } }.onFailure { if (ficha == null) error = it.mensajeCasa() }
	}
	LaunchedEffect(ficha?.enCamino) {
		while (ficha?.enCamino == true) {
			delay(ACTUALIZAR)
			intento++
		}
	}

	val actual = ficha
	if (actual == null) {
		Column(Modifier.fillMaxSize()) {
			Encabezado("", navegador::volver)
			error?.let { Vacio(R.drawable.ic_error, "No se pudo cargar", it) { BotonGrande("Reintentar", R.drawable.ic_loop, Modifier.width(180.dp), principal = true) { intento++ } } } ?: Cargando()
		}
		return
	}

	var temporada by rememberSaveable { mutableStateOf<Int?>(null) }
	val visibles = actual.temporadas.filter { it.numero > 0 || it.propios.isNotEmpty() }
	val elegida = visibles.firstOrNull { it.numero == temporada }
		?: visibles.firstOrNull { it.numero == actual.siguiente?.parentIndexNumber }
		?: visibles.firstOrNull()
	val capitulos by produceState(elegida?.let(fichas::capitulosPropios).orEmpty(), elegida, actual.tmdb) {
		if (elegida != null) value = fichas.capitulos(actual, elegida)
	}
	val similares by produceState(emptyList<Titulo>(), actual.tmdb) {
		val tmdb = actual.tmdb
		if (tmdb != null) value = intentar { catalogo.recomendados(pantalla.tipo, tmdb) }.getOrDefault(emptyList())
	}

	val version by catalogo.version.collectAsState()
	val parecidos = remember(version, similares) { catalogo.visibles("similares", similares) }

	Box(Modifier.fillMaxSize()) {
		LazyColumn(contentPadding = PaddingValues(bottom = 28.dp), modifier = Modifier.fillMaxSize()) {
			item(key = "portada") { Portada(actual) }
			item(key = "datos") { Datos(actual, navegador, { eleccion = it }) { intento++ } }
			if (pantalla.tipo == TipoTitulo.SERIE && elegida != null) {
				item(key = "temporada") { SelectorTemporada(actual, elegida, visibles.size > 1, onElegir = { eleccion = Eleccion.Temporadas }) { eleccion = it } }
				items(capitulos, key = { "e${elegida.numero}-${it.numero}" }) { capitulo -> FilaCapitulo(actual, elegida, capitulo) { eleccion = it } }
			}
			val elenco = actual.datos?.lista("elenco").orEmpty().mapNotNull { persona -> persona.texto("nombre")?.let { Triple(it, persona.texto("personaje").orEmpty(), persona.texto("foto")) } }
			if (elenco.isNotEmpty()) item(key = "elenco") { Elenco(elenco) }
			if (parecidos.isNotEmpty()) item(key = "similares") { FilaAfiches(Fila("similares", "Títulos similares", parecidos), navegador::abrir, { elegido = it }) }
		}
		Box(Modifier.statusBarsPadding().padding(6.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape)) { Icono(R.drawable.ic_movil_volver, "Volver", onClick = navegador::volver) }
	}

	elegido?.let { MenuTituloMovil(it, navegador) { elegido = null } }
	Elecciones(eleccion, actual, visibles, onTemporada = { temporada = it }, onCerrar = { eleccion = null }, onEliminado = { if (visible) navegador.volver() }) { intento++ }
}

@Composable
private fun Portada(ficha: Ficha) = Box(Modifier.fillMaxWidth().proporcionVideo()) {
	AsyncImage(model = ficha.fondo ?: ficha.titulo.fondo ?: ficha.titulo.imagen, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().background(Negros.superficie))
	Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(110.dp).background(sombraAbajo()))
}

private fun abrirTrailer(context: Context, clave: String) {
	runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$clave"))) }
		.onFailure { Toast.makeText(context, "No se pudo abrir el tráiler", Toast.LENGTH_LONG).show() }
}

@Composable
private fun Datos(ficha: Ficha, navegador: Navegador, onEleccion: (Eleccion) -> Unit, actualizar: () -> Unit) = Column(Modifier.padding(horizontal = MARGEN_MOVIL), verticalArrangement = Arrangement.spacedBy(10.dp)) {
	val context = LocalContext.current
	val algoritmo = koinInject<Catalogo>().algoritmo
	val casa = koinInject<CasaApi>()
	val conectada by casa.conectada.collectAsState()
	val descargas = koinInject<DescargasMovil>()
	val guardadas by descargas.lista.collectAsState()
	val estados by descargas.estados.collectAsState()
	val serie = ficha.tipo == TipoTitulo.SERIE

	ficha.datos?.origen()?.let { LogoOrigen(it, 17.dp) { Text(it.nombre, color = Negros.suave, fontSize = 13.sp, fontWeight = FontWeight.Bold) } }
	Text(ficha.titulo.nombre, fontSize = 25.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
	Text(resumenDatos(ficha), color = Negros.suave, fontSize = 13.sp)
	remember(ficha) { algoritmo.coincidencia(ficha) }?.let { Text(it, color = Negros.verde, fontSize = 13.sp, fontWeight = FontWeight.Bold) }

	val siguiente = ficha.siguiente
	val falta = ficha.temporadas.firstOrNull { !it.disponible && !it.pedida }
	val bajable = ficha.titulo.estado == EstadoTitulo.DESCARGABLE || ficha.titulo.estado == EstadoTitulo.AGENDADO && falta?.sinEstrenar == false
	val enVivo = rememberEnVivo(ficha, siguiente == null && ficha.enCamino)
	val paraVer = enVivo.filter { it.lista }.minWithOrNull(compareBy({ it.bajada.temporada }, { it.bajada.episodio }))
	when {
		siguiente != null -> {
			val avance = siguiente.avance()
			val codigo = if (serie) " T${siguiente.parentIndexNumber ?: 1}:E${siguiente.indexNumber ?: 1}" else ""
			BotonGrande((if (avance != null) "Reanudar" else "Reproducir") + codigo, R.drawable.ic_play, principal = true) { ReproductorActivity.abrir(context, siguiente.id) }
			if (avance != null) {
				BarraProgreso(avance, Modifier.fillMaxWidth())
				BotonGrande("Ver desde el inicio", R.drawable.ic_loop) { ReproductorActivity.abrir(context, siguiente.id, desdeElInicio = true) }
			}
			val guardado = guardadas.firstOrNull { it.id == siguiente.id.toString() }
			BotonGrande(
				when {
					guardado == null -> "Descargar$codigo"
					estados[guardado.id]?.paso == Paso.LISTO -> "Descargado$codigo"
					else -> "Descargando$codigo, ${((estados[guardado.id]?.avance ?: 0f) * 100).toInt()}%"
				},
				if (guardado != null && estados[guardado.id]?.paso == Paso.LISTO) R.drawable.ic_movil_descargado else R.drawable.ic_movil_descargar,
			) { onEleccion(if (guardado != null) Eleccion.Descargada(guardado.id) else Eleccion.ParaCelular(listOf(siguiente), ficha.titulo.nombre + codigo)) }
		}

		paraVer != null -> BotonGrande("Reproducir" + paraVer.codigo(), R.drawable.ic_play, principal = true) {
			paraVer.bajada.vivo?.let { ReproductorActivity.abrirVivo(context, it.url, ficha.titulo.nombre, paraVer.bajada.detalle) }
		}

		!conectada -> Text("Este título no está en la biblioteca", color = CasaColores.amarillo, fontSize = 14.sp)
		bajable -> BotonGrande(if (serie && ficha.temporadas.size > 1 && falta != null) "Agregar la temporada ${falta.numero}" else "Agregar a la biblioteca", R.drawable.ic_casa_nube, principal = true) {
			onEleccion(Eleccion.ParaAgregar(if (serie) falta?.numero ?: 1 else null, null, false))
		}
		ficha.titulo.estado == EstadoTitulo.SIN_ESTRENAR -> BotonGrande("Agregar cuando se estrene", R.drawable.ic_casa_calendario, principal = true) {
			onEleccion(Eleccion.ParaAgregar(if (serie) falta?.numero ?: 1 else null, null, true))
		}
	}
	val espera = enVivo.mapNotNull { it.minutos }.minOrNull()
	val bajada = ficha.descargas.maxByOrNull { it.progreso }
	when {
		bajada != null -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
			Text(if (ficha.descargas.size > 1) bajada.texto.replaceFirst("Descargando", "Agregando ${ficha.descargas.size} episodios") else bajada.texto.replaceFirst("Descargando", "Agregando a la biblioteca"), color = CasaColores.amarillo, fontSize = 13.sp, fontWeight = FontWeight.Bold)
			Barra(bajada.progreso, Modifier.fillMaxWidth(), CasaColores.amarillo)
			if (espera != null && paraVer == null && siguiente == null) Text("Se podrá ver en unos $espera min", color = Negros.suave, fontSize = 13.sp)
		}
		siguiente == null && !bajable && ficha.titulo.estado != EstadoTitulo.SIN_ESTRENAR && ficha.titulo.detalle.isNotBlank() -> Text(ficha.titulo.detalle, color = CasaColores.amarillo, fontSize = 13.sp, fontWeight = FontWeight.Bold)
	}

	val resumen = textoEnCastellano(ficha.titulo.resumen.ifBlank { ficha.datos?.texto("overview").orEmpty() })
	var completo by rememberSaveable { mutableStateOf(false) }
	if (resumen.isNotBlank()) Text(resumen, fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (completo) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { completo = !completo })

	Iconos(ficha, onEleccion, actualizar) { abrirTrailer(context, it) }
}

private fun org.jellyfin.androidtv.casa.EnVivo.codigo() = if (bajada.temporada != null) " T${bajada.temporada}:E${bajada.episodio}" else ""

@Composable
private fun Iconos(ficha: Ficha, onEleccion: (Eleccion) -> Unit, actualizar: () -> Unit, onTrailer: (String) -> Unit) {
	val mutation = koinInject<ItemMutationRepository>()
	val catalogo = koinInject<Catalogo>()
	val gustos = koinInject<Gustos>()
	val scope = rememberCoroutineScope()
	val conectada by koinInject<CasaApi>().conectada.collectAsState()
	val item = ficha.item
	var enLista by remember(item) { mutableStateOf(item?.userData?.isFavorite == true) }
	var visto by remember(ficha.titulo.clave, item) { mutableStateOf(catalogo.estaVista(ficha.titulo)) }
	val context = LocalContext.current
	val gusto = gustos[ficha.titulo.clave]
	fun marcar(gusta: Boolean) {
		scope.launch { intentar { marcarGusto(gustos, catalogo, ficha.titulo, gusta) } }
	}
	LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
		if (item != null) item { BotonIconoMovil(if (enLista) R.drawable.ic_check else R.drawable.ic_add, "Mi lista", activo = enLista) {
			scope.launch {
				intentar { mutation.setFavorite(item.id, !enLista) }.onSuccess {
					enLista = it.isFavorite
					catalogo.vencerMiCine()
				}
			}
		} }
		item { BotonIconoMovil(R.drawable.ic_casa_gusta, "Me gusta", activo = gusto == true) { marcar(true) } }
		item { BotonIconoMovil(R.drawable.ic_casa_no_gusta, "No me gusta", activo = gusto == false) { marcar(false) } }
		if (item != null && conectada && ficha.tmdb != null) item { BotonIconoMovil(R.drawable.ic_casa_tacho, "Eliminar") { onEleccion(Eleccion.Eliminar) } }
		ficha.trailers.firstOrNull()?.let { trailer -> item { BotonIconoMovil(R.drawable.ic_trailer, "Tráiler") { onTrailer(trailer.clave) } } }
		item { BotonIconoMovil(R.drawable.ic_watch, if (visto) "Vista" else "Marcar vista", activo = visto) {
			visto = !visto
			scope.launch {
				if (!marcarVista(context, catalogo, ficha.titulo.clave, ficha.titulo.nombre, visto, item?.id?.takeIf { ficha.tipo == TipoTitulo.PELICULA })) visto = catalogo.estaVista(ficha.titulo)
				else if (item != null) actualizar()
			}
		} }
		val mejorable = if (ficha.tipo == TipoTitulo.SERIE) ficha.temporadas.any { it.numero > 0 && it.propios.any(BaseItemDto::sin4K) } else item?.sin4K() == true
		if (mejorable && conectada) item { BotonIconoMovil(R.drawable.ic_select_quality, if (ficha.titulo.clave in buscando4K) "Buscando…" else if (ficha.titulo.clave in fallo4K) "Sin versión 4K" else "Buscar en 4K") { if (ficha.titulo.clave !in buscando4K) onEleccion(Eleccion.En4K) } }
	}
}

@Composable
private fun SelectorTemporada(ficha: Ficha, temporada: Temporada, varias: Boolean, onElegir: () -> Unit, onEleccion: (Eleccion) -> Unit) {
	val guardadas by koinInject<DescargasMovil>().lista.collectAsState()
	Row(Modifier.fillMaxWidth().padding(start = MARGEN_MOVIL, end = 8.dp, top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
		Row(
			Modifier.clip(RoundedCornerShape(6.dp)).background(if (varias) Negros.control else Color.Transparent).clickable(enabled = varias, onClick = onElegir).padding(horizontal = if (varias) 14.dp else 0.dp, vertical = 9.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(6.dp),
		) {
			Text(if (varias) temporada.nombre else "Episodios", fontSize = 16.sp, fontWeight = FontWeight.Bold)
			if (varias) Icon(painterResource(R.drawable.ic_movil_abajo), null, Modifier.size(20.dp))
		}
		Spacer(Modifier.weight(1f))
		val faltan = temporada.propios.filter { propio -> guardadas.none { it.id == propio.id.toString() } }
		if (faltan.size > 1) Row(
			Modifier.clip(RoundedCornerShape(6.dp)).clickable { onEleccion(Eleccion.ParaCelular(faltan, "${ficha.titulo.nombre}, ${temporada.nombre.lowercase()}")) }.padding(10.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(6.dp),
		) {
			Icon(painterResource(R.drawable.ic_movil_descargar), null, Modifier.size(18.dp), tint = CasaColores.violeta)
			Text("Descargar todos", color = CasaColores.violeta, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
		}
	}
}

@Composable
private fun FilaCapitulo(ficha: Ficha, temporada: Temporada, capitulo: Capitulo, onEleccion: (Eleccion) -> Unit) {
	val context = LocalContext.current
	val conectada by koinInject<CasaApi>().conectada.collectAsState()
	val item = capitulo.item
	val codigo = temporada.numero to capitulo.numero
	val bajada = ficha.descargas.firstOrNull { it.temporada == codigo.first && it.episodio == codigo.second }
	fun agregar() = onEleccion(Eleccion.ParaAgregar(temporada.numero, capitulo.numero, capitulo.sinEstrenar))
	val sePuedeAgregar = item == null && bajada == null && codigo !in ficha.buscando && conectada && !capitulo.sinEstrenar

	Column(Modifier.fillMaxWidth().clickable(enabled = item != null || sePuedeAgregar) { if (item != null) ReproductorActivity.abrir(context, item.id) else agregar() }.padding(horizontal = MARGEN_MOVIL, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
			Box(Modifier.width(128.dp).proporcionVideo().clip(RoundedCornerShape(6.dp)).background(Negros.superficie), contentAlignment = Alignment.Center) {
				AsyncImage(model = capitulo.imagen, contentDescription = null, contentScale = ContentScale.Crop, alpha = if (item != null) 1f else 0.45f, modifier = Modifier.fillMaxSize())
				if (item != null) Box(Modifier.size(32.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_play), null, Modifier.size(18.dp)) }
				val avance = item?.avance() ?: if (capitulo.visto) 1f else null
				avance?.let { Barra(it, Modifier.align(Alignment.BottomCenter).fillMaxWidth()) }
			}
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
				Text("${capitulo.numero}. ${textoEnCastellano(capitulo.nombre, capitulo.resumen)}", fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
				Text(
					when {
						item != null -> listOfNotNull(capitulo.minutos?.let { "$it min" }, "Visto".takeIf { capitulo.visto }).joinToString("  •  ")
						bajada != null -> bajada.texto.replaceFirst("Descargando", "Agregando")
						codigo in ficha.buscando -> "Buscando la mejor versión…"
						capitulo.fecha != null && capitulo.sinEstrenar -> "Estreno: ${capitulo.fecha.enTexto()}"
						capitulo.sinEstrenar -> "Sin fecha de estreno"
						else -> "No está en la biblioteca"
					},
					color = if (bajada != null) CasaColores.amarillo else Negros.suave, fontSize = 12.sp,
				)
			}
			if (item != null) BotonDescarga(item, "${ficha.titulo.nombre} T${temporada.numero}:E${capitulo.numero}", onEleccion)
			else if (sePuedeAgregar) Icono(R.drawable.ic_casa_nube, "Agregar a la biblioteca", tamano = 22.dp) { agregar() }
		}
		if (capitulo.resumen.isNotBlank()) Text(textoEnCastellano(capitulo.resumen), color = Negros.suave, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
	}
}

/**
 * The arrow to store a video in the phone, it becomes the progress of the download.
 */
@Composable
private fun BotonDescarga(item: BaseItemDto, nombre: String, onEleccion: (Eleccion) -> Unit) {
	val descargas = koinInject<DescargasMovil>()
	val guardadas by descargas.lista.collectAsState()
	val estados by descargas.estados.collectAsState()
	val id = item.id.toString()
	if (guardadas.none { it.id == id }) return Icono(R.drawable.ic_movil_descargar, "Descargar", tamano = 22.dp) { onEleccion(Eleccion.ParaCelular(listOf(item), nombre)) }
	IndicadorDescarga(estados[id]) { onEleccion(Eleccion.Descargada(id)) }
}

@Composable
fun IndicadorDescarga(estado: EstadoDescarga?, onClick: () -> Unit) = Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
	when (estado?.paso) {
		Paso.LISTO -> Icon(painterResource(R.drawable.ic_movil_descargado), "Descargado", Modifier.size(22.dp), tint = CasaColores.violeta)
		Paso.CON_ERROR -> Icon(painterResource(R.drawable.ic_error), "Con error", Modifier.size(22.dp), tint = CasaColores.amarillo)
		Paso.DESCARGANDO -> {
			CircularProgressIndicator(progress = { estado.avance.coerceAtLeast(0.03f) }, color = CasaColores.borde, trackColor = Color.White.copy(alpha = 0.2f), strokeWidth = 3.dp, modifier = Modifier.size(27.dp))
			Box(Modifier.size(8.dp).background(CasaColores.borde, RoundedCornerShape(2.dp)))
		}
		Paso.EN_PAUSA -> Icon(painterResource(R.drawable.ic_pause), "En pausa", Modifier.size(20.dp), tint = Negros.suave)
		else -> Icon(painterResource(R.drawable.ic_time), "En espera", Modifier.size(20.dp), tint = Negros.suave)
	}
}

@Composable
private fun Elenco(elenco: List<Triple<String, String, String?>>) = Column(Modifier.padding(top = 16.dp)) {
	Text("Elenco", fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = MARGEN_MOVIL, vertical = 8.dp))
	LazyRow(contentPadding = PaddingValues(horizontal = MARGEN_MOVIL), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
		items(elenco) { (nombre, personaje, foto) ->
			Column(Modifier.width(78.dp), horizontalAlignment = Alignment.CenterHorizontally) {
				Box(Modifier.size(70.dp).clip(CircleShape).background(Negros.control).border(1.dp, Negros.linea, CircleShape), contentAlignment = Alignment.Center) {
					Text(nombre.take(1), color = Negros.suave, fontSize = 22.sp, fontWeight = FontWeight.Bold)
					AsyncImage(model = foto?.let { "https://image.tmdb.org/t/p/w185$it" }, contentDescription = nombre, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
				}
				Text(nombre, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
				Text(personaje, color = Negros.suave, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
	}
}

@Composable
private fun Elecciones(eleccion: Eleccion?, ficha: Ficha, temporadas: List<Temporada>, onTemporada: (Int) -> Unit, onCerrar: () -> Unit, onEliminado: () -> Unit, actualizar: () -> Unit) {
	val context = LocalContext.current.applicationContext
	val terminados = koinInject<Terminados>()
	val catalogo = koinInject<Catalogo>()
	val descargas = koinInject<DescargasMovil>()
	fun avisar(mensaje: String?) = Toast.makeText(context, mensaje, Toast.LENGTH_LONG).show()
	fun despues(trabajo: suspend () -> Unit) {
		ProcessLifecycleOwner.get().lifecycleScope.launch { trabajo() }
		onCerrar()
	}
	when (eleccion) {
		null -> Unit
		Eleccion.Temporadas -> Hoja(ficha.titulo.nombre, onCerrar) {
			LazyColumn(Modifier.fillMaxWidth()) {
				items(temporadas) { temporada ->
					RenglonHoja(temporada.nombre, when {
						temporada.propios.isNotEmpty() -> "${temporada.propios.size} de ${temporada.capitulos} episodios en la biblioteca"
						temporada.sinEstrenar -> temporada.fecha?.let { "Estreno: ${it.enTexto()}" } ?: "Sin fecha de estreno"
						temporada.pedida -> "Solicitada"
						else -> "${temporada.capitulos} episodios"
					}) {
						onTemporada(temporada.numero)
						onCerrar()
					}
				}
			}
		}

		is Eleccion.ParaAgregar -> Hoja(if (eleccion.capitulo != null) "Descargar T${eleccion.temporada}: E${eleccion.capitulo}" else "Agregar a la biblioteca", onCerrar) {
			var opciones by remember { mutableStateOf(UltimaDescarga.leer(context)) }
			Text("Se descarga en el servidor de la casa. $ACLARACION_IDIOMA", color = Negros.suave, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp))
			Alternativas("Audio", IdiomaAudio.entries, opciones.idioma, { it.texto }) { opciones = opciones.copy(idioma = it) }
			Alternativas("Calidad", Calidad.entries, opciones.calidad, { it.texto }) { opciones = opciones.copy(calidad = it) }
			if (eleccion.capitulo != null) {
				Alternativas("Episodios", listOf(false, true), opciones.siguientes, { if (it) "Este y los siguientes" else "Solo este" }) { opciones = opciones.copy(siguientes = it) }
				if (opciones.siguientes) Text("Incluye el resto de la temporada y los episodios que se estrenen.", color = Negros.suave, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp))
			}
			BotonGrande("Descargar", R.drawable.ic_casa_nube, Modifier.padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 8.dp), principal = true) {
				val elegidas = opciones
				UltimaDescarga.guardar(context, elegidas)
				despues {
					val tmdb = ficha.tmdb
					if (eleccion.capitulo != null && eleccion.temporada != null && tmdb != null) {
						val resultado = intentar { catalogo.descargarCapitulo(tmdb, eleccion.temporada, eleccion.capitulo, elegidas) }
						avisar(if (resultado.isFailure) resultado.exceptionOrNull()?.mensajeCasa() else if (elegidas.siguientes) "Episodios solicitados" else "Episodio solicitado")
					} else pedirTemporada(context, catalogo, ficha, eleccion.temporada, eleccion.sinEstrenar, elegidas)
					actualizar()
				}
			}
		}

		is Eleccion.ParaCelular -> ElegirCalidadCelular(eleccion.videos, eleccion.nombre, onCerrar)
		is Eleccion.Descargada -> MenuDescarga(eleccion.id, onCerrar)
		Eleccion.Eliminar -> Hoja("¿Eliminar ${ficha.titulo.nombre}?", onCerrar) {
			Text(terminados.aclaracionEliminar(ficha), color = Negros.suave, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp))
			RenglonHoja(if (ficha.tipo == TipoTitulo.SERIE) "Eliminar toda la serie" else "Eliminar la película", icono = R.drawable.ic_casa_tacho) {
				onCerrar()
				terminados.eliminar(context, ficha, onEliminado)
			}
			RenglonHoja("Cancelar", onClick = onCerrar)
		}
		Eleccion.En4K -> {
			val conMenos = temporadas.filter { it.numero > 0 && it.propios.any(BaseItemDto::sin4K) }
			fun buscar(cuales: List<Int?>) = despues {
				val tmdb = ficha.tmdb ?: ficha.titulo.tmdb ?: return@despues
				val clave = ficha.titulo.clave
				buscando4K[clave] = true
				fallo4K.remove(clave)
				val resultados = cuales.map { intentar { catalogo.buscarEn4K(ficha.tipo, tmdb, it) } }
				buscando4K.remove(clave)
				val mensaje = resultados.firstNotNullOfOrNull { it.getOrNull() } ?: resultados.first().exceptionOrNull()?.mensajeCasa().orEmpty()
				if (resultados.none { it.isSuccess }) fallo4K[clave] = mensaje
				avisar("${ficha.titulo.nombre}: $mensaje")
				actualizar()
			}
			Hoja("Buscar en 4K", onCerrar) {
				fallo4K[ficha.titulo.clave]?.let { Text("Última búsqueda: $it", fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp)) }
				Text("La versión actual se conserva hasta que termine la nueva.", color = Negros.suave, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp))
				if (conMenos.size > 1) {
					for (temporada in conMenos.takeLast(8)) RenglonHoja(temporada.nombre, icono = R.drawable.ic_select_quality) { buscar(listOf(temporada.numero)) }
					RenglonHoja("Todas las temporadas", icono = R.drawable.ic_select_quality) { buscar(conMenos.map { it.numero }) }
				} else RenglonHoja("Buscar ahora", icono = R.drawable.ic_select_quality) { buscar(listOf(conMenos.firstOrNull()?.numero)) }
			}
		}
	}
}

/**
 * A row with the values of a setting, all of them in sight.
 */
@Composable
private fun <T> Alternativas(nombre: String, valores: List<T>, elegido: T, texto: (T) -> String, onCambio: (T) -> Unit) = Column(Modifier.padding(top = 12.dp)) {
	Text(nombre, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp))
	LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		items(valores) { valor -> Pastilla(texto(valor), valor == elegido) { onCambio(valor) } }
	}
}

@Composable
private fun ElegirCalidadCelular(videos: List<BaseItemDto>, nombre: String, onCerrar: () -> Unit) {
	val context = LocalContext.current
	val activity = LocalActivity.current as? MovilActivity
	val descargas = koinInject<DescargasMovil>()
	val opciones by produceState<Result<List<OpcionDescarga>>?>(null, videos) { value = intentar { descargas.opciones(videos.first().id) } }
	Hoja("Descargar $nombre", onCerrar) {
		val lista = opciones?.getOrNull()
		when {
			opciones == null -> Cargando(Modifier.fillMaxWidth().height(150.dp))
			lista.isNullOrEmpty() -> Text("Sin conexión con el servidor. Intente nuevamente", color = Negros.suave, modifier = Modifier.padding(20.dp))
			else -> {
				for (opcion in lista.sortedByDescending { it.calidad == descargas.ultimaCalidad }) {
					val tamano = "aprox. ${opcion.bytes.enTamano()}" + if (videos.size > 1) " cada uno" else ""
					RenglonHoja(opcion.calidad.texto, "${opcion.calidad.detalle}  •  $tamano", R.drawable.ic_movil_descargar) {
						descargas.ultimaCalidad = opcion.calidad
						activity?.pedirPermiso()
						val aplicacion = context.applicationContext
						descargas.despues {
							for (video in videos) {
								val error = descargas.agregar(video.id, opcion.calidad) ?: continue
								Toast.makeText(aplicacion, error, Toast.LENGTH_LONG).show()
								break
							}
						}
						onCerrar()
					}
				}
				Text("Espacio libre en el celular: ${descargas.libre().enTamano()}", color = Negros.suave, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
			}
		}
	}
}
