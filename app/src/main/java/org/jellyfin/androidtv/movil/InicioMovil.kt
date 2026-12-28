package org.jellyfin.androidtv.movil

import org.jellyfin.androidtv.casa.TipoTitulo
import java.util.UUID
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.casa.AvatarPerfil
import org.jellyfin.androidtv.casa.CasaApi
import org.jellyfin.androidtv.casa.CasaColores
import org.jellyfin.androidtv.casa.Catalogo
import org.jellyfin.androidtv.casa.EstadoTitulo
import org.jellyfin.androidtv.casa.Fila
import org.jellyfin.androidtv.casa.Gustos
import org.jellyfin.androidtv.casa.Perfiles
import org.jellyfin.androidtv.casa.Seccion
import org.jellyfin.androidtv.casa.Titulo
import org.jellyfin.androidtv.casa.enCastellano
import org.jellyfin.androidtv.casa.esPlataforma
import org.jellyfin.androidtv.casa.intentar
import org.jellyfin.androidtv.casa.mensajeCasa
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.primaryImage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject

@Composable
fun Avatar(tamano: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
	val usuario by koinInject<UserRepository>().currentUser.collectAsState()
	val api = koinInject<ApiClient>()
	val actual = usuario ?: return
	AvatarPerfil(actual.name.orEmpty(), actual.primaryImage?.getUrl(api, fillWidth = 200), tamano, tamano / 6, modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InicioPantalla(navegador: Navegador) {
	val catalogo = koinInject<Catalogo>()
	val casa = koinInject<CasaApi>()
	val compania = koinInject<Perfiles>().compania
	val scope = rememberCoroutineScope()
	var seccion by rememberSaveable { mutableStateOf(Seccion.INICIO) }
	val version by catalogo.version.collectAsState()
	val conectada by casa.conectada.collectAsState()
	val juntos by compania.actuales.collectAsState()
	var filas by remember(seccion) { mutableStateOf(catalogo.ultimas(seccion)) }
	var error by remember { mutableStateOf<String?>(null) }
	var cargando by remember { mutableStateOf(false) }
	var regresos by remember { mutableStateOf(0) }
	var sorpresa by remember { mutableStateOf(false) }
	var refrescando by remember { mutableStateOf(false) }
	var elegido by remember { mutableStateOf<Titulo?>(null) }

	LifecycleResumeEffect(Unit) {
		regresos++
		onPauseOrDispose {}
	}
	LaunchedEffect(seccion, version, conectada, regresos) {
		cargando = true
		intentar {
			catalogo.filas(seccion).collect { nuevas ->
				// Don't make the list shorter while it is loaded again
				if (nuevas.size >= filas.size || filas.isEmpty()) filas = nuevas
			}
			filas = catalogo.ultimas(seccion)
			error = null
		}.onFailure { if (filas.isEmpty()) error = it.mensajeCasa() }
		cargando = false
		refrescando = false
	}
	LaunchedEffect(cargando) { if (!cargando && filas.isNotEmpty() && conectada && catalogo.algoritmo.faltaPreguntar) navegador.abrir(Pantalla.Gustos) }

	Box(Modifier.fillMaxSize()) {
		PullToRefreshBox(
			isRefreshing = refrescando,
			onRefresh = {
				refrescando = true
				scope.launch {
					catalogo.olvidar()
					catalogo.recargar(todo = true)
				}
			},
			modifier = Modifier.fillMaxSize(),
		) {
			val lista = rememberLazyListState()
			LazyColumn(state = lista, contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
				item(key = "arriba") {
					Column(Modifier.statusBarsPadding()) {
						Row(Modifier.fillMaxWidth().padding(start = MARGEN_MOVIL, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
							Text(casa.nombreApp, color = CasaColores.violeta, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
							BotonTransmitir()
							Icono(R.drawable.ic_dado, "Sorpréndeme") { sorpresa = true }
							Avatar(32.dp, Modifier.padding(horizontal = 6.dp).clickable { navegador.perfiles = true })
						}
						Row(Modifier.padding(horizontal = MARGEN_MOVIL, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
							for (opcion in listOf(Seccion.INICIO, Seccion.SERIES, Seccion.PELICULAS)) Pastilla(if (opcion == Seccion.INICIO) "Todo" else opcion.texto, opcion == seccion) { seccion = opcion }
						}
						if (juntos.isNotEmpty()) Text("Viendo con ${compania.nombres}", color = CasaColores.violeta, fontSize = 13.sp, modifier = Modifier.padding(horizontal = MARGEN_MOVIL))
					}
				}
				if (!conectada && filas.isNotEmpty()) item(key = "conectar") { Conectar(navegador) }
				val destacado = (filas.firstOrNull { it.clave == "parati" } ?: filas.firstOrNull { it.clave == Catalogo.TOP } ?: filas.firstOrNull { it.clave == "recientes" })?.titulos?.firstOrNull { it.afiche != null }
				if (destacado != null) item(key = "destacado") { Destacado(destacado, navegador) }
				items(filas, key = { it.clave }) { fila ->
					if (fila.clave == "seguir") SeguirViendo(fila) { elegido = it }
					else FilaAfiches(
						fila,
						onTitulo = navegador::abrir,
						onLargo = { elegido = it },
						onVerMas = {
							navegador.abrir(if (fila.clave.esPlataforma()) Pantalla.Plataforma(fila.clave, fila.titulo.removePrefix("En "), seccion) else Pantalla.Grilla(fila.clave, fila.titulo, seccion))
						}.takeIf { fila.verMas },
					)
				}
				if (cargando) item(key = "cargando") { Cargando(Modifier.fillMaxWidth().height(if (filas.isEmpty()) 420.dp else 110.dp)) }
			}
		}
		error?.let {
			Vacio(R.drawable.ic_error, "Sin conexión", it, Modifier.fillMaxSize().background(Negros.fondo)) {
				BotonGrande("Reintentar", R.drawable.ic_loop, Modifier.width(180.dp), principal = true) {
					error = null
					regresos++
				}
				BotonGrande("Ver mis descargas", R.drawable.ic_movil_descargar, Modifier.width(220.dp)) { navegador.ir(Solapa.DESCARGAS) }
			}
		}
	}

	if (sorpresa) SorpresaMovil(navegador) { sorpresa = false }
	elegido?.let { MenuTituloMovil(it, navegador) { elegido = null } }
}

@Composable
private fun Conectar(navegador: Navegador) = Column(
	Modifier.fillMaxWidth().padding(MARGEN_MOVIL).background(Negros.superficie, RoundedCornerShape(12.dp)).padding(16.dp),
	verticalArrangement = Arrangement.spacedBy(10.dp),
) {
	Text("Recomendaciones y plataformas", fontSize = 16.sp, fontWeight = FontWeight.Bold)
	Text("Inicie sesión con el usuario de la casa para ver Netflix, Disney+ y las demás, y para agregar títulos nuevos.", color = Negros.suave, fontSize = 14.sp, lineHeight = 19.sp)
	BotonGrande("Iniciar sesión", R.drawable.ic_house) { navegador.abrir(Pantalla.Casa) }
}

@Composable
private fun Destacado(original: Titulo, navegador: Navegador) {
	val titulo = original.enCastellano()
	val scope = rememberCoroutineScope()
	val context = LocalContext.current
	val catalogo = koinInject<Catalogo>()
	Column(
		Modifier
			.padding(horizontal = 32.dp, vertical = 8.dp)
			.fillMaxWidth()
			.clip(RoundedCornerShape(14.dp))
			.background(Negros.superficie)
			.clickable { navegador.abrir(titulo) }
	) {
		// The name is part of the poster
		AsyncImage(
			model = titulo.afiche?.replace("/w342/", "/w780/")?.replace("fillWidth=342", "fillWidth=780"),
			contentDescription = titulo.nombre,
			contentScale = ContentScale.Crop,
			modifier = Modifier.fillMaxWidth().proporcionAfiche(),
		)
		Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
			Text(titulo.datos.joinToString("  •  "), color = Negros.suave, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
				if (titulo.estado == EstadoTitulo.DISPONIBLE) BotonGrande("Reproducir", R.drawable.ic_play, Modifier.weight(1f), principal = true) {
					scope.launch { intentar { catalogo.video(titulo) }.getOrNull()?.let { ReproductorActivity.abrir(context, it.id) } }
				}
				BotonGrande("Información", R.drawable.ic_info, Modifier.weight(1f)) { navegador.abrir(titulo) }
			}
		}
	}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeguirViendo(fila: Fila, onLargo: (Titulo) -> Unit) {
	val context = LocalContext.current
	Column(Modifier.padding(top = 10.dp)) {
		TituloFila(fila, null)
		LazyRow(contentPadding = PaddingValues(horizontal = MARGEN_MOVIL), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
			items(fila.titulos, key = { it.clave }) { titulo ->
				Column(Modifier.width(196.dp)) {
					Box(
						Modifier
							.fillMaxWidth()
							.proporcionVideo()
							.clip(RoundedCornerShape(8.dp))
							.background(Negros.superficie)
							.combinedClickable(onLongClick = { onLargo(titulo) }) { titulo.item?.let { ReproductorActivity.abrir(context, it.id) } },
						contentAlignment = Alignment.Center,
					) {
						AsyncImage(model = titulo.imagen, contentDescription = titulo.nombre, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
						Box(Modifier.size(42.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_play), null, Modifier.size(24.dp)) }
						titulo.progreso?.let { Barra(it, Modifier.align(Alignment.BottomCenter).fillMaxWidth()) }
						titulo.etiqueta?.let { Text(it, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopStart).background(CasaColores.borde).padding(horizontal = 6.dp, vertical = 3.dp)) }
					}
					Text(titulo.nombre, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
					Text(titulo.detalle, color = Negros.suave, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			}
		}
	}
}

@Composable
fun MenuTituloMovil(titulo: Titulo, navegador: Navegador, onCerrar: () -> Unit) {
	val mutation = koinInject<ItemMutationRepository>()
	val catalogo = koinInject<Catalogo>()
	val gustos = koinInject<Gustos>()
	val scope = rememberCoroutineScope()
	val item = titulo.item
	val context = LocalContext.current
	fun hacer(accion: suspend () -> Any?) {
		scope.launch {
			intentar { accion() }
			catalogo.vencerMiCine()
			catalogo.recargar(todo = false)
			onCerrar()
		}
	}
	Hoja(listOfNotNull(titulo.nombre, titulo.sobrelinea.takeIf { item?.type == BaseItemKind.EPISODE }).joinToString("  ·  "), onCerrar) {
		RenglonHoja("Ver información", icono = R.drawable.ic_info) {
			onCerrar()
			navegador.abrir(titulo)
		}
		if (item != null && item.type != BaseItemKind.EPISODE) {
			val esta = item.userData?.isFavorite == true
			RenglonHoja(if (esta) "Quitar de Mi lista" else "Agregar a Mi lista", icono = if (esta) R.drawable.ic_check else R.drawable.ic_add) { hacer { mutation.setFavorite(item.id, !esta) } }
		}
		if (item?.type == BaseItemKind.EPISODE) {
			RenglonHoja("Marcar el episodio como visto", icono = R.drawable.ic_watch) { hacer { mutation.setPlayed(item.id, true) } }
			RenglonHoja("Marcar la serie como vista", icono = R.drawable.ic_check) { hacer { marcarVista(context, catalogo, catalogo.claveDe(item), titulo.nombre, true) } }
		} else if (titulo.tipo != null) {
			val vista = catalogo.estaVista(titulo)
			RenglonHoja(if (vista) "Marcar como no vista" else "Marcar como vista", icono = R.drawable.ic_watch) {
				hacer { marcarVista(context, catalogo, titulo.clave, titulo.nombre, !vista, item?.id?.takeIf { titulo.tipo == TipoTitulo.PELICULA }) }
			}
		}
		if (item?.type == BaseItemKind.EPISODE) RenglonHoja("Quitar de Seguir viendo", icono = R.drawable.ic_movil_cerrar) { hacer { gustos.ocultar(item) } }
		if (titulo.tipo != null) {
			RenglonHoja("Me gusta", icono = R.drawable.ic_casa_gusta) { hacer { marcarGusto(gustos, catalogo, titulo, true) } }
			RenglonHoja("No me interesa", icono = R.drawable.ic_casa_no_gusta) { hacer { marcarGusto(gustos, catalogo, titulo, false) } }
		}
	}
}

/**
 * Seen titles are only found by searching.
 */
suspend fun marcarVista(context: Context, catalogo: Catalogo, clave: String, nombre: String, vista: Boolean, pelicula: UUID? = null): Boolean {
	val guardado = intentar { catalogo.marcarVista(clave, nombre, vista, pelicula) }.getOrDefault(false)
	context.avisar(when {
		!guardado -> "No se pudo guardar. Intente nuevamente"
		vista -> "Oculta en los listados. Sigue disponible en el buscador"
		else -> "Volverá a aparecer en los listados"
	})
	return guardado
}

suspend fun marcarGusto(gustos: Gustos, catalogo: Catalogo, titulo: Titulo, gusta: Boolean) {
	val nuevo = gusta.takeIf { gustos[titulo.clave] != gusta }
	gustos.marcar(titulo.clave, titulo.nombre, nuevo)
	catalogo.algoritmo.gusto(titulo.clave, titulo.nombre, nuevo)
	catalogo.recargar(todo = true)
}

/**
 * Three titles to choose from.
 */
@Composable
fun SorpresaMovil(navegador: Navegador, onCerrar: () -> Unit) {
	val catalogo = koinInject<Catalogo>()
	val scope = rememberCoroutineScope()
	val context = LocalContext.current
	var anteriores by remember { mutableStateOf(emptySet<String>()) }
	var vuelta by remember { mutableStateOf(0) }
	val opciones by produceState<List<Titulo>?>(null, vuelta) {
		value = null
		value = intentar { withContext(Dispatchers.Default) { catalogo.sorpresas(anteriores) } }.getOrDefault(emptyList())
	}
	Hoja("¿Qué miramos hoy?", onCerrar) {
		val titulos = opciones
		when {
			titulos == null -> Cargando(Modifier.fillMaxWidth().height(200.dp))
			titulos.isEmpty() -> Text("No hay títulos sin ver en la biblioteca", color = Negros.suave, modifier = Modifier.padding(20.dp))
			else -> Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
				for (titulo in titulos) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
					AficheMovil(titulo, Modifier.fillMaxWidth()) {
						scope.launch {
							intentar { catalogo.video(titulo) }.getOrNull()?.let { ReproductorActivity.abrir(context, it.id) }
							onCerrar()
						}
					}
					Text(titulo.nombre, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
					Text("Información", color = CasaColores.violeta, fontSize = 12.sp, modifier = Modifier.clickable {
						onCerrar()
						navegador.abrir(titulo)
					})
				}
			}
		}
		Spacer(Modifier.height(14.dp))
		BotonGrande("Mostrar otras opciones", R.drawable.ic_dado, Modifier.padding(horizontal = 20.dp)) {
			anteriores = anteriores + opciones.orEmpty().map { it.clave }
			vuelta++
		}
	}
}
