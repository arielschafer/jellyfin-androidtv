package org.jellyfin.androidtv.casa

import android.content.Context
import android.view.Gravity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import org.jellyfin.androidtv.R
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

/**
 * The language and the quality are remembered for the next download. The following episodes are always chosen each time.
 */
object UltimaDescarga {
	private fun preferencias(context: Context) = context.getSharedPreferences("descargas_casa", Context.MODE_PRIVATE)

	fun leer(context: Context) = preferencias(context).let { guardadas ->
		OpcionesDescarga(
			calidad = Calidad.entries.firstOrNull { it.codigo == guardadas.getString("calidad", null) } ?: Calidad.AUTOMATICA,
			idioma = IdiomaAudio.entries.firstOrNull { it.codigo == guardadas.getString("idioma", null) } ?: IdiomaAudio.LATINO,
		)
	}

	fun guardar(context: Context, opciones: OpcionesDescarga) = preferencias(context).edit {
		putString("calidad", opciones.calidad.codigo)
		putString("idioma", opciones.idioma.codigo)
	}
}

const val ACLARACION_IDIOMA = "Si no está disponible en ese idioma, se descarga la mejor opción."

/**
 * A setting that changes to the next value with OK, or with left and right.
 */
@Composable
private fun <T> Selector(nombre: String, valores: List<T>, elegido: T, texto: (T) -> String, onCambio: (T) -> Unit) {
	fun mover(pasos: Int) = onCambio(valores[(valores.indexOf(elegido) + pasos).mod(valores.size)])
	CasaBoton(
		onClick = { mover(1) },
		modifier = Modifier
			.fillMaxWidth()
			.onPreviewKeyEvent { evento ->
				val pasos = when (evento.key) {
					Key.DirectionLeft -> -1
					Key.DirectionRight -> 1
					else -> return@onPreviewKeyEvent false
				}
				if (evento.type == KeyEventType.KeyDown) mover(pasos)
				true
			},
	) {
		Text(nombre, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
		Text("‹  ${texto(elegido)}  ›", fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
	}
}

/**
 * Asks for the language and the quality before something is downloaded, starts with what was chosen the last time.
 */
fun elegirDescarga(context: Context, nombre: String, conSiguientes: Boolean = false, onElegida: (OpcionesDescarga) -> Unit) {
	dialogoCasa(context, Gravity.CENTER) { cerrar ->
		var opciones by remember { mutableStateOf(UltimaDescarga.leer(context)) }
		val descargar = remember { FocusRequester() }
		LaunchedEffect(Unit) { runCatching { descargar.requestFocus() } }
		Column(
			modifier = Modifier
				.width(400.dp)
				.panelCasa()
				.padding(20.dp),
			verticalArrangement = Arrangement.spacedBy(10.dp),
		) {
			Text("Descargar $nombre", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
			Text(ACLARACION_IDIOMA, color = CasaColores.textoSuave, fontSize = 13.sp)
			Selector("Audio", IdiomaAudio.entries, opciones.idioma, { it.texto }) { opciones = opciones.copy(idioma = it) }
			Selector("Calidad", Calidad.entries, opciones.calidad, { it.texto }) { opciones = opciones.copy(calidad = it) }
			if (conSiguientes) Selector("Episodios", listOf(false, true), opciones.siguientes, { if (it) "Este y los siguientes" else "Solo este" }) { opciones = opciones.copy(siguientes = it) }
			CasaBoton(
				texto = "Descargar",
				icono = R.drawable.ic_casa_nube,
				onClick = {
					cerrar()
					UltimaDescarga.guardar(context, opciones)
					onElegida(opciones)
				},
				modifier = Modifier.fillMaxWidth().focusRequester(descargar),
			)
		}
	}.show()
}
