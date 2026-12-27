package org.jellyfin.androidtv.casa

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.util.PlaybackHelper
import org.koin.compose.koinInject

private const val ESPERA = 150L
private val ANCHO_OPCION = 250.dp

/**
 * Offers three titles that are ready to be played, for when nobody knows what to watch.
 */
@Composable
fun Sorpresa(alCerrar: () -> Unit) {
	val catalogo = koinInject<Catalogo>()
	val playback = koinInject<PlaybackHelper>()
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	val foco = remember { FocusRequester() }
	var tirada by remember { mutableIntStateOf(0) }
	var opciones by remember { mutableStateOf<List<Titulo>>(emptyList()) }
	var mostradas by remember { mutableStateOf<Set<String>>(emptySet()) }
	var abriendo by remember { mutableStateOf(false) }

	LaunchedEffect(tirada) {
		val nuevas = intentar { catalogo.sorpresas(mostradas) }.getOrDefault(emptyList())
		if (nuevas.isEmpty()) {
			Toast.makeText(context, "No hay contenido disponible", Toast.LENGTH_SHORT).show()
			alCerrar()
			return@LaunchedEffect
		}
		opciones = nuevas
		mostradas = mostradas + nuevas.map { it.clave }
		delay(ESPERA)
		runCatching { foco.requestFocus() }
	}

	DialogBase(visible = true, onDismissRequest = alCerrar, scrimColor = CasaColores.fondo) {
		Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(26.dp)) {
			Text("¿Qué quieres ver?", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
			Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
				opciones.forEachIndexed { indice, titulo ->
					Opcion(titulo, catalogo.algoritmo.puntaje(titulo), if (indice == 0) Modifier.focusRequester(foco) else Modifier) {
						if (abriendo) return@Opcion
						abriendo = true
						scope.launch {
							val video = intentar { catalogo.video(titulo) }.getOrNull()
							if (video == null) Toast.makeText(context, "No se pudo reproducir ${titulo.nombre}", Toast.LENGTH_LONG).show()
							else playback.retrieveAndPlay(video.id, false, context)
							abriendo = false
							alCerrar()
						}
					}
				}
			}
			CasaBoton("Mostrar otras opciones", { tirada++ }, icono = R.drawable.ic_dado)
		}
	}
}

@Composable
private fun Opcion(titulo: Titulo, puntaje: Int?, modifier: Modifier, onClick: () -> Unit) {
	val interaccion = remember { MutableInteractionSource() }
	val conFoco by interaccion.collectIsFocusedAsState()
	val escala by animateFloatAsState(if (conFoco) 1.05f else 1f, tween(180), label = "Opcion")
	val forma = RoundedCornerShape(10.dp)
	Column(
		modifier
			.width(ANCHO_OPCION)
			.graphicsLayer {
				scaleX = escala
				scaleY = escala
			}
			.clickable(interactionSource = interaccion, indication = null, onClick = onClick),
		verticalArrangement = Arrangement.spacedBy(8.dp),
	) {
		Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(forma).background(CasaColores.control)) {
			AsyncImage(model = titulo.fondo ?: titulo.imagen, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
			Box(Modifier.fillMaxSize().border(3.dp, if (conFoco) Color.White else Color.Transparent, forma))
		}
		Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
			Text(titulo.nombre, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Text(titulo.datos.take(4).joinToString("  •  "), color = CasaColores.textoSuave, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
			if (puntaje != null && puntaje >= 60) Text("$puntaje% de coincidencia", color = COINCIDENCIA, fontSize = 11.sp, fontWeight = FontWeight.Bold)
			Text(titulo.resumen, color = CasaColores.textoSuave, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
		}
	}
}
