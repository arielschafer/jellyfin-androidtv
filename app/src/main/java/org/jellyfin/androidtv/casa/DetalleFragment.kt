package org.jellyfin.androidtv.casa

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.koin.compose.koinInject
import java.time.LocalDate

private const val SEASON_AVAILABLE = 5
private const val SEASON_PENDING = 2
private const val SEASON_PARTIAL = 4

class DetalleFragment : Fragment() {
	companion object {
		const val TIPO = "tipo"
		const val TMDB = "tmdb"
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
		val tipo = TipoTitulo.entries.firstOrNull { it.name == arguments?.getString(TIPO) } ?: TipoTitulo.PELICULA
		JellyfinTheme { DetallePantalla(tipo, arguments?.getInt(TMDB) ?: 0) }
	}
}

private data class Temporada(val numero: Int, val capitulos: Int, val fecha: LocalDate?, val estado: Int) {
	val disponible get() = estado == SEASON_AVAILABLE || estado == SEASON_PARTIAL
	val pedida get() = estado in SEASON_PENDING until SEASON_PARTIAL
	val sinEstrenar get() = fecha == null || fecha.isAfter(LocalDate.now())
}

private fun temporadas(datos: JsonObject): List<Temporada> {
	val media = datos.objeto("mediaInfo")
	val estados = media?.lista("seasons").orEmpty().associate { it.numero("seasonNumber") to (it.numero("status") ?: 0) }
	val pedidas = media?.lista("requests").orEmpty().flatMap { it.lista("seasons") }.mapNotNull { it.numero("seasonNumber") }.toSet()
	return datos.lista("seasons").mapNotNull { temporada ->
		val numero = temporada.numero("seasonNumber")?.takeIf { it > 0 } ?: return@mapNotNull null
		val estado = estados[numero] ?: 0
		Temporada(
			numero = numero,
			capitulos = temporada.numero("episodeCount") ?: 0,
			fecha = temporada.texto("airDate")?.fecha(),
			estado = if (estado < SEASON_PENDING && numero in pedidas) SEASON_PENDING else estado,
		)
	}
}

@Composable
private fun DetallePantalla(tipo: TipoTitulo, tmdb: Int) {
	val catalogo = koinInject<Catalogo>()
	val navigation = koinInject<NavigationRepository>()
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	val focusRequester = remember { FocusRequester() }

	var datos by remember { mutableStateOf<JsonObject?>(null) }
	var error by remember { mutableStateOf<String?>(null) }
	var intento by remember { mutableIntStateOf(0) }
	var pidiendo by remember { mutableStateOf(false) }

	LaunchedEffect(intento) {
		intentar { catalogo.seerr("${tipo.ruta}/$tmdb") }
			.onSuccess { datos = it }
			.onFailure { error = it.mensajeCasa() }
	}

	val actual = datos
	val titulo = remember(actual) { actual?.let { catalogo.deSeerr(it, tipo) } }
	val trailer = remember(actual) { actual?.lista("videos")?.firstNotNullOfOrNull { it.texto("clave") } }
	LaunchedEffect(titulo != null) { if (titulo != null) runCatching { focusRequester.requestFocus() } }

	Box(
		Modifier
			.fillMaxSize()
			.background(CasaColores.fondo)
	) {
		if (actual == null || titulo == null) {
			Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
				if (error != null) Text(error.orEmpty(), color = CasaColores.textoSuave, fontSize = 16.sp)
				else CircularProgressIndicator(Modifier.size(36.dp), color = CasaColores.violeta)
			}
			return@Box
		}

		Fondo(titulo.copy(fondo = titulo.fondo ?: actual.texto("backdropPath")?.let { "https://image.tmdb.org/t/p/w1280$it" }))

		fun pedir(temporada: Int?, sinEstrenar: Boolean) {
			if (pidiendo) return
			pidiendo = true
			scope.launch {
				val resultado = intentar { catalogo.descargar(tipo, tmdb, temporada) }
				val mensaje = when {
					resultado.isFailure -> resultado.exceptionOrNull()?.mensajeCasa()
					resultado.getOrDefault(false) && sinEstrenar -> "Se va a bajar cuando salga"
					resultado.getOrDefault(false) -> "Descargando"
					else -> "No se pudo pedir"
				}
				Toast.makeText(context, mensaje, Toast.LENGTH_LONG).show()
				intento++
				pidiendo = false
			}
		}

		val listaTemporadas = if (tipo == TipoTitulo.SERIE) temporadas(actual) else emptyList()
		val siguiente = listaTemporadas.firstOrNull { !it.disponible && !it.pedida }
		val generos = actual.lista("genres").mapNotNull { it.texto("name") }.take(3).joinToString(", ")
		val duracion = actual.numero("runtime")?.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" }
		val fecha = (actual.texto("firstAirDate") ?: actual.texto("releaseDate"))?.fecha()

		Column(
			modifier = Modifier.padding(start = 42.dp, top = 84.dp, bottom = 24.dp),
			verticalArrangement = Arrangement.spacedBy(12.dp),
		) {
			Column(Modifier.width(480.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
				Text(titulo.nombre, color = Color.White, fontSize = 36.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
				Text(
					listOfNotNull(
						fecha?.year?.toString(),
						listaTemporadas.size.takeIf { it > 0 }?.let { if (it == 1) "1 temporada" else "$it temporadas" },
						duracion,
						generos.takeIf { it.isNotBlank() },
					).joinToString("   "),
					color = Color(0xFFDEDAF0),
					fontSize = 14.sp,
				)
				if (titulo.estado != EstadoTitulo.DISPONIBLE && titulo.estado != EstadoTitulo.DESCARGABLE) {
					Text(titulo.detalle, color = colorEstado(titulo), fontSize = 14.sp, fontWeight = FontWeight.Bold)
				}
				Text(
					actual.texto("overview").orEmpty(),
					color = Color(0xFFDEDAF0),
					fontSize = 15.sp,
					lineHeight = 21.sp,
					maxLines = 5,
					overflow = TextOverflow.Ellipsis,
				)
			}

			Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
				val item = titulo.item
				when {
					item != null -> CasaBoton("Ver", { navigation.navigate(Destinations.itemDetails(item.id)) }, Modifier.focusRequester(focusRequester), R.drawable.ic_play)
					titulo.estado == EstadoTitulo.DESCARGABLE -> CasaBoton(
						texto = if (pidiendo) "Pidiendo…" else "Descargar",
						onClick = { pedir(siguiente?.numero, false) },
						modifier = Modifier.focusRequester(focusRequester),
						icono = R.drawable.ic_casa_nube,
					)
					titulo.estado == EstadoTitulo.SIN_ESTRENAR -> CasaBoton(
						texto = if (pidiendo) "Pidiendo…" else "Bajar cuando salga",
						onClick = { pedir(siguiente?.numero ?: 1.takeIf { tipo == TipoTitulo.SERIE }, true) },
						modifier = Modifier.focusRequester(focusRequester),
						icono = R.drawable.ic_casa_calendario,
					)
					else -> CasaBoton("Actualizar", { intento++ }, Modifier.focusRequester(focusRequester))
				}
				if (trailer != null) CasaBoton("Tráiler", { navigation.navigate(Destinations.trailer(trailer)) }, icono = R.drawable.ic_trailer)
				CasaBoton("Volver", { navigation.goBack() })
			}

			if (listaTemporadas.size > 1 || titulo.item != null && listaTemporadas.isNotEmpty()) {
				Text("Temporadas", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
				LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
					items(listaTemporadas, key = { it.numero }) { temporada ->
						CasaBoton(onClick = {
							when {
								temporada.disponible && titulo.item != null -> navigation.navigate(Destinations.itemDetails(titulo.item.id))
								!temporada.disponible && !temporada.pedida -> pedir(temporada.numero, temporada.sinEstrenar)
							}
						}) {
							val icono = when {
								temporada.disponible -> R.drawable.ic_check
								temporada.pedida && temporada.sinEstrenar -> R.drawable.ic_casa_agendado
								temporada.sinEstrenar -> R.drawable.ic_casa_calendario
								else -> R.drawable.ic_casa_nube
							}
							Icon(painterResource(icono), contentDescription = null, modifier = Modifier.size(20.dp))
							Column(Modifier.padding(start = 10.dp)) {
								Text("Temporada ${temporada.numero}", fontWeight = FontWeight.Bold)
								Text(
									when {
										temporada.disponible -> "Disponible"
										temporada.pedida -> if (temporada.sinEstrenar) "Se baja sola" else "En camino"
										temporada.fecha == null -> "Sin fecha"
										temporada.sinEstrenar -> temporada.fecha.enTexto()
										else -> "${temporada.capitulos} episodios"
									},
									fontSize = 12.sp,
								)
							}
						}
					}
				}
			}
		}
	}
}
