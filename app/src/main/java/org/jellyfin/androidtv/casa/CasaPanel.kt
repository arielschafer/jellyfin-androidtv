package org.jellyfin.androidtv.casa

import android.content.Context
import android.graphics.Bitmap
import android.view.Gravity
import android.view.WindowManager
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text

private const val PANEL_REFRESH = 3_000L
private const val ACTION_DELAY = 600L
private const val CAMERA_REFRESH = 1_000L
private const val CAMERA_FULL_REFRESH = 250L
private const val LIGHTS_TIMEOUT = 12_000

fun mostrarPanelCasa(context: Context, casa: CasaApi) = dialogoCasa(
	context = context,
	gravity = Gravity.END or Gravity.FILL_VERTICAL,
	height = WindowManager.LayoutParams.MATCH_PARENT,
) { PanelCasaContenido(casa) }.apply { show() }

@Composable
private fun PanelCasaContenido(casa: CasaApi) {
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	val focusRequester = remember { FocusRequester() }
	var panel by remember { mutableStateOf<PanelCasa?>(null) }
	var error by remember { mutableStateOf<String?>(null) }
	var imagen by remember { mutableStateOf<Bitmap?>(null) }

	suspend fun actualizar() {
		intentar { casa.panel() }
			.onSuccess {
				panel = it
				error = null
			}
			.onFailure { error = it.mensajeCasa() }
	}

	fun accion(id: String) = scope.launch {
		intentar { casa.accion(id) }.onFailure { error = it.mensajeCasa() }
		delay(ACTION_DELAY)
		actualizar()
	}

	LaunchedEffect(Unit) {
		while (true) {
			actualizar()
			delay(PANEL_REFRESH)
		}
	}

	val tieneControles = panel?.controles?.isNotEmpty() == true
	LaunchedEffect(tieneControles) { if (tieneControles) runCatching { focusRequester.requestFocus() } }

	val camara = panel?.camara
	LaunchedEffect(camara) {
		while (camara != null) {
			intentar { casa.camara(camara) }.onSuccess { if (it != null) imagen = it }
			delay(CAMERA_REFRESH)
		}
	}

	Column(
		modifier = Modifier
			.width(270.dp)
			.fillMaxHeight()
			.panelCasa(RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp))
			.padding(horizontal = 20.dp, vertical = 24.dp),
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
			Text(panel?.nombre ?: "Casa", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
			Text(panel?.temperatura.orEmpty(), color = CasaColores.textoSuave, fontSize = 15.sp)
		}

		if (panel == null) Text(error ?: "Cargando…", color = CasaColores.textoSuave, fontSize = 14.sp)
		else if (error != null) Text(error.orEmpty(), color = CasaColores.amarillo, fontSize = 13.sp)

		// The controls scroll when they don't fit, so the camera is always complete
		Column(
			modifier = Modifier
				.weight(1f, fill = false)
				.verticalScroll(rememberScrollState()),
			verticalArrangement = Arrangement.spacedBy(10.dp),
		) {
			panel?.controles?.forEachIndexed { index, control ->
				ControlFila(
					control = control,
					modifier = if (index == 0) Modifier.focusRequester(focusRequester) else Modifier,
					onClick = { accion(control.id) },
					onAjuste = { mas -> accion(control.id + if (mas) "_mas" else "_menos") },
				)
			}
		}

		imagen?.let { bitmap ->
			Text(panel?.camaraNombre.orEmpty(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
			val interactionSource = remember { MutableInteractionSource() }
			val focused by interactionSource.collectIsFocusedAsState()
			Image(
				bitmap = bitmap.asImageBitmap(),
				contentDescription = panel?.camaraNombre,
				contentScale = ContentScale.Fit,
				modifier = Modifier
					.align(Alignment.CenterHorizontally)
					.heightIn(max = 190.dp)
					.aspectRatio(bitmap.width.toFloat() / bitmap.height)
					.border(2.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(12.dp))
					.padding(4.dp)
					.clip(RoundedCornerShape(9.dp))
					.clickable(interactionSource, indication = null) {
						camara?.let { mostrarCamara(context, casa, it, panel?.camaraNombre.orEmpty(), bitmap) }
					},
			)
			Text("OK: ver en pantalla completa", color = if (focused) Color.White else CasaColores.textoSuave, fontSize = 12.sp)
		}
	}
}

/**
 * The camera in the whole screen, closes with OK or back.
 */
private fun mostrarCamara(context: Context, casa: CasaApi, camara: String, nombre: String, primera: Bitmap) = dialogoCasa(
	context = context,
	gravity = Gravity.CENTER,
	width = WindowManager.LayoutParams.MATCH_PARENT,
	height = WindowManager.LayoutParams.MATCH_PARENT,
) { cerrar ->
	var imagen by remember { mutableStateOf(primera) }
	val focusRequester = remember { FocusRequester() }
	LaunchedEffect(Unit) {
		runCatching { focusRequester.requestFocus() }
		while (true) {
			intentar { casa.camara(camara, completa = true) }.onSuccess { if (it != null) imagen = it }
			delay(CAMERA_FULL_REFRESH)
		}
	}
	Box(
		Modifier
			.fillMaxSize()
			.background(Color.Black)
			.focusRequester(focusRequester)
			.clickable(remember { MutableInteractionSource() }, indication = null, onClick = cerrar)
	) {
		Image(imagen.asImageBitmap(), contentDescription = nombre, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
		Text(
			nombre,
			color = Color.White,
			fontSize = 16.sp,
			fontWeight = FontWeight.Bold,
			modifier = Modifier
				.padding(28.dp)
				.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
				.padding(horizontal = 12.dp, vertical = 6.dp),
		)
	}
}.apply { show() }

@Composable
private fun ControlFila(control: ControlCasa, onClick: () -> Unit, onAjuste: (mas: Boolean) -> Unit, modifier: Modifier = Modifier) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val color = if (control.activo) CasaColores.fondo else Color.White

	Row(
		modifier = modifier
			.fillMaxWidth()
			.border(2.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(16.dp))
			.padding(4.dp)
			.height(46.dp)
			.background(if (control.activo) CasaColores.amarillo else CasaColores.control, RoundedCornerShape(12.dp))
			.onKeyEvent { event ->
				if (!control.ajuste || (event.key != Key.DirectionLeft && event.key != Key.DirectionRight)) return@onKeyEvent false
				if (event.type == KeyEventType.KeyDown) onAjuste(event.key == Key.DirectionRight)
				true
			}
			.clickable(interactionSource, indication = null, onClick = onClick)
			.padding(horizontal = 12.dp),
		horizontalArrangement = Arrangement.spacedBy(10.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Icon(painterResource(iconoCasa(control.icono)), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
		Text(control.nombre, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
		Text(
			text = if (focused && control.ajuste) "‹ ${control.estado} ›" else control.estado,
			color = color,
			fontSize = 13.sp,
			maxLines = 1,
		)
	}
}

fun mostrarPreguntaLuces(context: Context, luces: String, onRespuesta: (apagar: Boolean, siempre: Boolean) -> Unit) = mostrarPregunta(
	context = context,
	icono = iconoCasa("luz"),
	titulo = "¿Apagar las luces?",
	detalle = if (luces.isBlank()) "" else "Encendidas: $luces",
	opciones = listOf("Apagar" to { onRespuesta(true, false) }, "Ahora no" to { onRespuesta(false, false) }, "Siempre" to { onRespuesta(true, true) }),
	sinRespuesta = { onRespuesta(false, false) },
)

/**
 * Asks something on top of the video, closes by itself without an answer.
 */
fun mostrarPregunta(
	context: Context,
	@DrawableRes icono: Int,
	titulo: String,
	detalle: String,
	opciones: List<Pair<String, () -> Unit>>,
	sinRespuesta: () -> Unit = {},
) = dialogoCasa(
	context = context,
	gravity = Gravity.BOTTOM or Gravity.START,
) { cerrar ->
	val focusRequester = remember { FocusRequester() }
	val progreso = remember { Animatable(1f) }

	LaunchedEffect(Unit) {
		runCatching { focusRequester.requestFocus() }
		progreso.animateTo(0f, tween(LIGHTS_TIMEOUT, easing = LinearEasing))
		cerrar()
		sinRespuesta()
	}

	Column(
		modifier = Modifier
			.padding(start = 40.dp, bottom = 36.dp)
			.width(430.dp)
			.panelCasa(RoundedCornerShape(18.dp))
			.padding(20.dp),
		verticalArrangement = Arrangement.spacedBy(14.dp),
	) {
		Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
			Box(
				contentAlignment = Alignment.Center,
				modifier = Modifier
					.size(42.dp)
					.background(CasaColores.amarillo, RoundedCornerShape(12.dp)),
			) {
				Icon(painterResource(icono), contentDescription = null, tint = CasaColores.fondo, modifier = Modifier.size(22.dp))
			}
			Column {
				Text(titulo, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
				if (detalle.isNotBlank()) Text(detalle, color = CasaColores.textoSuave, fontSize = 13.sp)
			}
		}
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			opciones.forEachIndexed { indice, (texto, accion) ->
				CasaBoton(texto, {
					cerrar()
					accion()
				}, if (indice == 0) Modifier.focusRequester(focusRequester) else Modifier)
			}
		}
		Box(
			Modifier
				.fillMaxWidth()
				.height(3.dp)
				.background(CasaColores.boton, RoundedCornerShape(2.dp))
		) {
			Box(
				Modifier
					.fillMaxWidth(progreso.value)
					.height(3.dp)
					.background(CasaColores.violeta, RoundedCornerShape(2.dp))
			)
		}
	}
}.apply { show() }
