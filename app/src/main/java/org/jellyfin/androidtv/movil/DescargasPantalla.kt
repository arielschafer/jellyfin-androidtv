package org.jellyfin.androidtv.movil

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import coil3.compose.AsyncImage
import java.util.UUID
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.casa.CasaColores
import org.jellyfin.androidtv.casa.TipoTitulo
import org.koin.compose.koinInject

private fun Descargado.estadoEnTexto(estado: EstadoDescarga?): String {
	val hecho = estado?.let { if (it.bytes > 0) it.bytes.enTamano() else null }
	return when (estado?.paso) {
		Paso.LISTO -> listOfNotNull("${duracion / 60_000} min", hecho, calidad.texto, "Visto".takeIf { visto }).joinToString("  •  ")
		Paso.DESCARGANDO -> listOfNotNull("Descargando, ${(estado.avance * 100).toInt()}%", hecho).joinToString("  •  ")
		Paso.ESPERANDO_WIFI -> "En espera de Wi-Fi"
		Paso.EN_PAUSA -> "En pausa, ${(estado.avance * 100).toInt()}%"
		Paso.CON_ERROR -> "No se pudo completar"
		else -> "En cola"
	}
}

@Composable
fun DescargasPantalla(navegador: Navegador, sinConexion: Boolean) {
	val descargas = koinInject<DescargasMovil>()
	val sesion = koinInject<SesionMovil>()
	val scope = rememberCoroutineScope()
	val lista by descargas.lista.collectAsState()
	val estados by descargas.estados.collectAsState()
	var elegida by remember { mutableStateOf<String?>(null) }
	var reintentando by remember { mutableStateOf(false) }
	LaunchedEffect(Unit) { descargas.seguir() }

	Column(Modifier.fillMaxSize().statusBarsPadding().then(if (sinConexion) Modifier.navigationBarsPadding() else Modifier)) {
		Row(Modifier.fillMaxWidth().padding(start = MARGEN_MOVIL, end = 6.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
			Text("Descargas", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
			Icono(R.drawable.ic_settings, "Ajustes") { navegador.abrir(Pantalla.Ajustes) }
		}
		if (sinConexion) Row(
			Modifier.fillMaxWidth().padding(horizontal = MARGEN_MOVIL, vertical = 6.dp).background(Negros.superficie, RoundedCornerShape(10.dp)).padding(start = 14.dp, end = 6.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
				Text("Sin conexión con la casa", fontSize = 14.sp, fontWeight = FontWeight.Bold)
				Text("Puede ver lo que está descargado", color = Negros.suave, fontSize = 13.sp)
			}
			Text(if (reintentando) "Conectando…" else "Reintentar", color = CasaColores.violeta, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(enabled = !reintentando) {
				reintentando = true
				scope.launch {
					sesion.reintentar()
					reintentando = false
				}
			}.padding(12.dp))
		}
		if (lista.isEmpty()) return@Column Vacio(
			R.drawable.ic_movil_descargar,
			"No hay descargas",
			"Descargue episodios y películas para verlos sin conexión, por ejemplo en un viaje.",
			Modifier.weight(1f).fillMaxWidth(),
		) { if (!sinConexion) BotonGrande("Buscar qué descargar", R.drawable.ic_search, Modifier.width(240.dp), principal = true) { navegador.ir(Solapa.INICIO) } }

		// The series that was downloaded last goes first
		val grupos = lista.groupBy { it.serieId ?: it.id }.values.sortedByDescending { grupo -> grupo.maxOf { it.fecha } }
		LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.weight(1f)) {
			for (grupo in grupos) {
				val primero = grupo.first()
				if (primero.serie != null) item(key = "serie-${primero.serieId}") {
					Row(
						Modifier.fillMaxWidth().clickable(enabled = !sinConexion) { navegador.abrir(Pantalla.Detalle(TipoTitulo.SERIE, null, primero.serieId?.let(UUID::fromString))) }.padding(horizontal = MARGEN_MOVIL).padding(top = 16.dp, bottom = 4.dp),
						verticalAlignment = Alignment.CenterVertically,
					) {
						Text(primero.serie, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
						Text(grupo.sumOf { estados[it.id]?.bytes ?: 0L }.enTamano(), color = Negros.suave, fontSize = 12.sp)
					}
				}
				items(if (primero.serie != null) grupo.sortedWith(compareBy({ it.temporada }, { it.episodio })) else grupo, key = { it.id }) { descargado -> FilaDescargado(descargado, estados[descargado.id]) { elegida = descargado.id } }
			}
			item(key = "espacio") {
				val ocupado = estados.values.sumOf { it.bytes }
				Text("${ocupado.enTamano()} en descargas  •  ${remember(estados.size) { descargas.libre() }.enTamano()} libres", color = Negros.suave, fontSize = 12.sp, modifier = Modifier.padding(horizontal = MARGEN_MOVIL, vertical = 18.dp))
			}
		}
	}
	elegida?.let { MenuDescarga(it) { elegida = null } }
}

@Composable
private fun FilaDescargado(descargado: Descargado, estado: EstadoDescarga?, onMenu: () -> Unit) {
	val context = LocalContext.current
	val descargas = koinInject<DescargasMovil>()
	val listo = estado?.paso == Paso.LISTO
	Row(
		Modifier.fillMaxWidth().clickable { if (listo) ReproductorActivity.abrir(context, UUID.fromString(descargado.id)) else onMenu() }.padding(horizontal = MARGEN_MOVIL, vertical = 8.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(12.dp),
	) {
		Box(Modifier.width(128.dp).proporcionVideo().clip(RoundedCornerShape(6.dp)).background(Negros.superficie), contentAlignment = Alignment.Center) {
			// The files appear a moment after the download starts
			AsyncImage(model = descargas.fondo(descargado.id).takeIf { it.exists() } ?: descargas.afiche(descargado.id), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
			if (listo) Box(Modifier.size(34.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_play), null, Modifier.size(19.dp)) }
			if (descargado.avance > 0f || descargado.visto) Barra(if (descargado.visto) 1f else descargado.avance, Modifier.align(Alignment.BottomCenter).fillMaxWidth())
		}
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
			Text(listOfNotNull(descargado.codigo, descargado.nombre).joinToString("  "), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
			Text(descargado.estadoEnTexto(estado), color = if (estado?.paso == Paso.CON_ERROR) CasaColores.amarillo else Negros.suave, fontSize = 12.sp)
			if (estado?.paso == Paso.DESCARGANDO || estado?.paso == Paso.EN_PAUSA) Barra(estado.avance, Modifier.fillMaxWidth())
		}
		IndicadorDescarga(estado, onMenu)
	}
}

@Composable
fun MenuDescarga(id: String, onCerrar: () -> Unit) {
	val context = LocalContext.current
	val descargas = koinInject<DescargasMovil>()
	val estados by descargas.estados.collectAsState()
	val lista by descargas.lista.collectAsState()
	val descargado = lista.firstOrNull { it.id == id }
	if (descargado == null) return LaunchedEffect(Unit) { onCerrar() }
	val paso = estados[id]?.paso
	Hoja(listOfNotNull(descargado.serie, descargado.codigo, descargado.nombre).joinToString("  "), onCerrar) {
		if (paso == Paso.LISTO) {
			RenglonHoja("Reproducir", icono = R.drawable.ic_play) {
				ReproductorActivity.abrir(context, UUID.fromString(id))
				onCerrar()
			}
			if (descargado.posicion > 0) RenglonHoja("Ver desde el inicio", icono = R.drawable.ic_loop) {
				ReproductorActivity.abrir(context, UUID.fromString(id), desdeElInicio = true)
				onCerrar()
			}
		} else if (paso == Paso.CON_ERROR) RenglonHoja("Reintentar", icono = R.drawable.ic_loop) {
			descargas.despues { descargas.reintentar(id) }
			onCerrar()
		} else RenglonHoja(if (paso == Paso.EN_PAUSA) "Reanudar" else "Pausar", icono = if (paso == Paso.EN_PAUSA) R.drawable.ic_play else R.drawable.ic_pause) {
			descargas.pausar(id, paso != Paso.EN_PAUSA)
			onCerrar()
		}
		RenglonHoja(if (paso == Paso.LISTO) "Eliminar del celular" else "Cancelar la descarga", "Sigue disponible en el servidor", R.drawable.ic_trash, color = Color(0xFFFF8A80)) {
			descargas.despues { descargas.eliminar(id) }
			onCerrar()
		}
	}
}
