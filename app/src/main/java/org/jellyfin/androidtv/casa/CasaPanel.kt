package org.jellyfin.androidtv.casa

import android.content.Context
import android.graphics.Bitmap
import android.view.Gravity
import android.view.WindowManager
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.key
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text

private const val PANEL_REFRESH = 3_000L
private const val ACTION_DELAY = 600L
private const val CAMERA_REFRESH = 1_000L
private const val CAMERA_FULL_REFRESH = 250L
private const val LIGHTS_TIMEOUT = 12_000
private const val DURACION_TARJETA = 200
private val ANCHO_PANEL_CASA = 320.dp
private val ALTO_TARJETA = 56.dp
private val FORMA_TARJETA = RoundedCornerShape(18.dp)
private val TARJETA = Color(0xFF23202E)
private val FECHA_PANEL = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.forLanguageTag("es-AR"))
private val HORA_CASA = DateTimeFormatter.ofPattern("HH:mm")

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
			.padding(18.dp)
			.width(ANCHO_PANEL_CASA)
			.fillMaxHeight()
			.panelCasa(RoundedCornerShape(26.dp))
			.padding(horizontal = 16.dp, vertical = 20.dp),
		verticalArrangement = Arrangement.spacedBy(8.dp),
	) {
		val ahora = LocalDateTime.now()
		Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 8.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
			Column {
				Text(ahora.format(FECHA_PANEL).replace(".", ""), color = CasaColores.textoSuave, fontSize = 12.sp)
				Text(ahora.format(HORA_CASA), color = Color.White, fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
			}
			Column(horizontalAlignment = Alignment.End) {
				Text(panel?.temperatura.orEmpty(), color = CasaColores.textoSuave, fontSize = 12.sp)
				Text(panel?.nombre ?: "Casa", color = Color.White, fontSize = 16.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1)
			}
		}

		if (panel == null) Text(error ?: "Cargando…", color = CasaColores.textoSuave, fontSize = 13.sp)
		else if (error != null) Text(error.orEmpty(), color = CasaColores.amarillo, fontSize = 12.sp)

		// The controls scroll when they don't fit, so the camera is always complete
		Column(
			modifier = Modifier
				.weight(1f, fill = false)
				.verticalScroll(rememberScrollState()),
			verticalArrangement = Arrangement.spacedBy(8.dp),
		) {
			val controles = panel?.controles.orEmpty()
			for (renglon in renglones(controles)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
				for (control in renglon) key(control.id) {
					Tarjeta(
						control = control,
						modifier = if (control == controles.first()) Modifier.focusRequester(focusRequester) else Modifier,
						onClick = { accion(control.id) },
					)
					if (control.ancho) {
						BotonAjuste("−") { accion(control.id + "_menos") }
						BotonAjuste("+") { accion(control.id + "_mas") }
					}
				}
				if (renglon.size == 1 && !renglon.single().ancho) Spacer(Modifier.weight(1f))
			}
		}

		imagen?.let { bitmap ->
			val interactionSource = remember { MutableInteractionSource() }
			val focused by interactionSource.collectIsFocusedAsState()
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.background(TARJETA, FORMA_TARJETA)
					.border(2.dp, if (focused) Color.White else Color.Transparent, FORMA_TARJETA)
					.clickable(interactionSource, indication = null) {
						camara?.let { mostrarCamara(context, casa, it, panel?.camaraNombre.orEmpty(), bitmap) }
					}
					.padding(10.dp),
				horizontalAlignment = Alignment.CenterHorizontally,
				verticalArrangement = Arrangement.spacedBy(8.dp),
			) {
				Text(panel?.camaraNombre.orEmpty(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth().padding(start = 6.dp))
				Image(
					bitmap = bitmap.asImageBitmap(),
					contentDescription = panel?.camaraNombre,
					contentScale = ContentScale.Fit,
					modifier = Modifier
						.heightIn(max = 170.dp)
						.aspectRatio(bitmap.width.toFloat() / bitmap.height)
						.clip(RoundedCornerShape(12.dp)),
				)
			}
		}
	}
}

// Turned on controls that can be adjusted need the whole row for their buttons
private val ControlCasa.ancho get() = ajuste && activo

/**
 * Two in each row, except for the wide ones.
 */
private fun renglones(controles: List<ControlCasa>): List<List<ControlCasa>> = buildList {
	var espera: ControlCasa? = null
	for (control in controles) when {
		control.ancho -> add(listOf(control))
		espera != null -> {
			add(listOf(espera, control))
			espera = null
		}
		else -> espera = control
	}
	espera?.let { add(listOf(it)) }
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
private fun RowScope.Tarjeta(control: ControlCasa, onClick: () -> Unit, modifier: Modifier = Modifier) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val encendido = if (control.icono == "luz") CasaColores.amarillo else CasaColores.violeta
	val fondo by animateColorAsState(if (control.activo) encendido else TARJETA, tween(DURACION_TARJETA), label = "Fondo")
	val color = if (control.activo) CasaColores.fondo else Color.White

	Row(
		modifier = modifier
			.weight(1f)
			.height(ALTO_TARJETA)
			.background(fondo, FORMA_TARJETA)
			// The border isn't visible on top of the color of a turned on control
			.border(4.dp, if (focused && control.activo) CasaColores.panel else Color.Transparent, FORMA_TARJETA)
			.border(2.dp, if (focused) Color.White else Color.Transparent, FORMA_TARJETA)
			.clickable(interactionSource, indication = null, onClick = onClick)
			.padding(horizontal = 14.dp),
		horizontalArrangement = Arrangement.spacedBy(10.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Icon(painterResource(iconoCasa(control.icono)), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
		Column(Modifier.weight(1f)) {
			Text(control.nombre, color = color, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Text(control.estado, color = if (control.activo) color else CasaColores.textoSuave, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

@Composable
private fun BotonAjuste(texto: String, onClick: () -> Unit) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	Box(
		Modifier
			.width(46.dp)
			.height(ALTO_TARJETA)
			.background(if (focused) Color.White else TARJETA, FORMA_TARJETA)
			.clickable(interactionSource, indication = null, onClick = onClick),
		contentAlignment = Alignment.Center,
	) { Text(texto, color = if (focused) CasaColores.fondo else Color.White, fontSize = 20.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold) }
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
