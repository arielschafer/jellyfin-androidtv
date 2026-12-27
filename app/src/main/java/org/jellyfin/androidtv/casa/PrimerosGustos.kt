package org.jellyfin.androidtv.casa

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.koin.compose.koinInject

private const val COLUMNAS = 7
private const val SUGERIDOS = 5
private const val ESPERA = 150L

/**
 * A new profile has nothing to learn from, so ask for some titles the first time.
 */
@Composable
fun PrimerosGustos(listo: Boolean) {
	val catalogo = koinInject<Catalogo>()
	val perfiles = koinInject<Perfiles>()
	val eligiendoPerfil by perfiles.eligiendo.collectAsState()
	val scope = rememberCoroutineScope()
	var opciones by remember { mutableStateOf<List<Titulo>>(emptyList()) }
	var visible by remember { mutableStateOf(false) }
	var elegidos by remember { mutableStateOf<List<Titulo>>(emptyList()) }

	LaunchedEffect(listo, eligiendoPerfil) {
		if (!listo || eligiendoPerfil || visible || !catalogo.algoritmo.faltaPreguntar) return@LaunchedEffect
		opciones = intentar { catalogo.conocidos() }.getOrDefault(emptyList())
		visible = opciones.size > SUGERIDOS
	}

	fun terminar() {
		visible = false
		scope.launch {
			catalogo.algoritmo.elegidos(elegidos)
			if (elegidos.isNotEmpty()) catalogo.recargar(todo = true)
		}
	}

	DialogBase(visible = visible, onDismissRequest = ::terminar, scrimColor = CasaColores.fondo) {
		val foco = remember { FocusRequester() }
		Column(Modifier.fillMaxSize().padding(horizontal = 48.dp).padding(top = 28.dp)) {
			Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
				Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
					Text("Elige algunos títulos que te gusten", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
					Text("Con $SUGERIDOS alcanza para empezar a recomendarte contenido", color = CasaColores.textoSuave, fontSize = 14.sp)
				}
				CasaBoton(if (elegidos.isEmpty()) "Omitir" else "Continuar (${elegidos.size})", ::terminar)
			}
			LazyVerticalGrid(
				columns = GridCells.Fixed(COLUMNAS),
				contentPadding = PaddingValues(top = 20.dp, bottom = 40.dp, start = 4.dp, end = 4.dp),
				horizontalArrangement = Arrangement.spacedBy(12.dp),
				verticalArrangement = Arrangement.spacedBy(12.dp),
				modifier = Modifier.fillMaxSize(),
			) {
				itemsIndexed(opciones, key = { _, titulo -> titulo.clave }) { indice, titulo ->
					if (indice == 0) LaunchedEffect(Unit) {
						delay(ESPERA)
						runCatching { foco.requestFocus() }
					}
					Afiche(titulo, titulo in elegidos, if (indice == 0) Modifier.focusRequester(foco) else Modifier) {
						elegidos = if (titulo in elegidos) elegidos - titulo else elegidos + titulo
					}
				}
			}
		}
	}
}

@Composable
private fun Afiche(titulo: Titulo, elegido: Boolean, modifier: Modifier, onClick: () -> Unit) {
	val interaccion = remember { MutableInteractionSource() }
	val conFoco by interaccion.collectIsFocusedAsState()
	val forma = RoundedCornerShape(8.dp)
	Box(
		modifier
			.aspectRatio(2f / 3f)
			.clip(forma)
			.background(CasaColores.control)
			.clickable(interactionSource = interaccion, indication = null, onClick = onClick),
	) {
		AsyncImage(model = titulo.afiche, contentDescription = titulo.nombre, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
		if (elegido) Box(Modifier.fillMaxSize().background(CasaColores.borde.copy(alpha = 0.35f)))
		Box(Modifier.fillMaxSize().border(3.dp, if (conFoco) Color.White else if (elegido) CasaColores.borde else Color.Transparent, forma))
		if (elegido) Box(
			Modifier.align(Alignment.TopEnd).padding(7.dp).size(24.dp).background(CasaColores.borde, CircleShape),
			contentAlignment = Alignment.Center,
		) { Text("✓", color = Color.White, fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold) }
	}
}
