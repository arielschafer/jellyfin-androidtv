package org.jellyfin.androidtv.casa

import android.content.Context
import android.view.Gravity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.ui.base.Text

/**
 * Options for a title, shown after holding OK.
 */
fun mostrarMenuTitulo(context: Context, nombre: String, opciones: List<Pair<String, () -> Unit>>, aclaracion: String? = null) = dialogoCasa(context, Gravity.CENTER) { cerrar ->
	val primero = remember { FocusRequester() }
	LaunchedEffect(Unit) { runCatching { primero.requestFocus() } }
	Column(
		modifier = Modifier
			.width(340.dp)
			.panelCasa()
			.padding(20.dp),
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		Text(nombre, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
		if (aclaracion != null) Text(aclaracion, color = CasaColores.textoSuave, fontSize = 13.sp)
		opciones.forEachIndexed { indice, (texto, accion) ->
			CasaBoton(
				texto = texto,
				onClick = {
					cerrar()
					accion()
				},
				modifier = Modifier
					.fillMaxWidth()
					.then(if (indice == 0) Modifier.focusRequester(primero) else Modifier),
			)
		}
	}
}.apply { show() }

private var ultimaCalidad: Calidad? = null

/**
 * Asks for the quality before something is downloaded, the last choice is the first option.
 */
fun elegirCalidad(context: Context, nombre: String, onElegida: (Calidad) -> Unit) {
	val opciones = listOf(Calidad.CUATRO_K, Calidad.FULL_HD, Calidad.AUTOMATICA).sortedByDescending { it == ultimaCalidad }
	mostrarMenuTitulo(context, "¿En qué calidad bajo $nombre?", opciones.map { calidad ->
		calidad.texto to {
			ultimaCalidad = calidad
			onElegida(calidad)
		}
	}, aclaracion = "Siempre busca primero en latino y, si no hay, en inglés.")
}
