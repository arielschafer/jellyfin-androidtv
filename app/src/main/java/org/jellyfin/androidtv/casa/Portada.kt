package org.jellyfin.androidtv.casa

import org.jellyfin.androidtv.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.DisposableEffect
import android.media.MediaPlayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.Text
import org.koin.compose.koinInject

private val FRENADO = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
private val ACELERA = CubicBezierEasing(0.6f, 0f, 0.9f, 0.4f)
private const val LLEGAR = 1_100
private const val QUIETA = 450L
private const val ATRAVESAR = 900
private const val ESTELAS = 34
private const val RAYOS = 90
private const val ACERCAR = 11f
private val LUCES = listOf(Color(0xFFAA5CC3), Color(0xFF7A6BFF), Color(0xFF00A4DC), Color(0xFF6FE0FF), CasaColores.amarillo)

// Only once each time the app is started
private var vista = false

private class Estela(val alto: Float, val retraso: Float, val largo: Float, val grosor: Float, val color: Color, val lado: Int)
private class Rayo(val angulo: Float, val retraso: Float, val largo: Float, val grosor: Float, val color: Color)

private fun tramo(valor: Float, desde: Float, hasta: Float) = ((valor - desde) / (hasta - desde)).coerceIn(0f, 1f)

/**
 * Trails of light come together to write the name, and then the camera goes through it.
 */
@Composable
fun Portada(alTerminar: () -> Unit) {
	var visible by remember { mutableStateOf(!vista) }
	if (!visible) {
		LaunchedEffect(Unit) { alTerminar() }
		return
	}
	val casa = koinInject<CasaApi>()
	val llegar = remember { Animatable(0f) }
	val pulso = remember { Animatable(0f) }
	val atravesar = remember { Animatable(0f) }
	val estelas = remember {
		val azar = Random(7)
		List(ESTELAS) {
			Estela(azar.nextFloat(), azar.nextFloat() * 0.45f, 0.12f + azar.nextFloat() * 0.3f, 1.5f + azar.nextFloat() * 5f, LUCES[it % LUCES.size], if (it % 2 == 0) -1 else 1)
		}
	}
	val rayos = remember {
		val azar = Random(11)
		List(RAYOS) {
			Rayo((2 * PI * (it + azar.nextFloat()) / RAYOS).toFloat(), azar.nextFloat() * 0.45f, 0.25f + azar.nextFloat() * 0.6f, 2f + azar.nextFloat() * 7f, LUCES[azar.nextInt(LUCES.size)])
		}
	}

	val context = LocalContext.current
	val sonido = remember { if (casa.sonidoInicio) runCatching { MediaPlayer.create(context, R.raw.inicio_casa) }.getOrNull() else null }
	DisposableEffect(Unit) {
		// The sound lasts a bit longer than the animation
		sonido?.setOnCompletionListener { it.release() }
		onDispose {}
	}

	LaunchedEffect(Unit) {
		vista = true
		delay(120)
		runCatching { sonido?.start() }
		launch {
			delay(LLEGAR * 3L / 5)
			pulso.animateTo(1f, tween(LLEGAR / 2 + QUIETA.toInt(), easing = LinearEasing))
		}
		llegar.animateTo(1f, tween(LLEGAR, easing = LinearEasing))
		delay(QUIETA)
		atravesar.animateTo(1f, tween(ATRAVESAR, easing = LinearEasing))
		visible = false
	}

	Box(
		modifier = Modifier
			.fillMaxSize()
			// The rows are already behind it when the camera gets to the other side
			.graphicsLayer { alpha = 1f - tramo(atravesar.value, 0.62f, 1f) }
			.background(CasaColores.fondo),
		contentAlignment = Alignment.Center,
	) {
		Canvas(Modifier.fillMaxSize()) {
			resplandor(tramo(llegar.value, 0.4f, 1f), atravesar.value)
			for (estela in estelas) dibujar(estela, llegar.value)
			if (atravesar.value > 0f) for (rayo in rayos) dibujar(rayo, atravesar.value)
		}
		val nombre = remember { casa.nombreApp }
		Row(
			Modifier.graphicsLayer {
				val avance = ACELERA.transform(atravesar.value)
				val escala = 1f + 0.04f * pulso.value + ACERCAR * avance
				scaleX = escala
				scaleY = escala
				alpha = 1f - tramo(atravesar.value, 0.45f, 0.8f)
			}
		) {
			nombre.forEachIndexed { indice, letra ->
				// From the center to the sides, where the trails come from
				val centro = (nombre.length - 1) / 2f
				val turno = if (centro > 0) kotlin.math.abs(indice - centro) / centro * 0.25f else 0f
				Text(
					letra.toString(),
					color = Color.White,
					fontSize = if (nombre.length > 12) 48.sp else 68.sp,
					fontWeight = FontWeight.Black,
					maxLines = 1,
					modifier = Modifier.graphicsLayer {
						val propio = FRENADO.transform(tramo(llegar.value, 0.4f + turno, 0.75f + turno))
						alpha = propio
						translationX = (indice - centro) * 26f * (1f - propio) * density
						val escala = 1.35f - 0.35f * propio
						scaleX = escala
						scaleY = escala
					},
				)
			}
		}
	}
}

private fun DrawScope.resplandor(fuerza: Float, salida: Float) {
	if (fuerza <= 0f) return
	val radio = size.width * (0.18f + 0.22f * fuerza + 0.5f * salida)
	drawRect(
		Brush.radialGradient(
			listOf(LUCES[1].copy(alpha = 0.34f * fuerza), LUCES[2].copy(alpha = 0.12f * fuerza), Color.Transparent),
			center = center,
			radius = radio,
		)
	)
}

private fun DrawScope.dibujar(estela: Estela, avance: Float) {
	val propio = tramo(avance, estela.retraso, estela.retraso + 0.5f)
	if (propio <= 0f || propio >= 1f) return
	val curva = FRENADO.transform(propio)
	val largo = size.width * estela.largo * (1f - curva * 0.8f)
	// Starts outside of the screen and ends in the name
	val punta = center.x + estela.lado * size.width * 0.75f * (1f - curva)
	val y = center.y + (estela.alto - 0.5f) * size.height * (0.9f - 0.8f * curva)
	val cola = punta + estela.lado * largo
	drawLine(
		Brush.horizontalGradient(
			if (estela.lado > 0) listOf(estela.color, Color.Transparent) else listOf(Color.Transparent, estela.color),
			startX = minOf(punta, cola),
			endX = maxOf(punta, cola),
		),
		start = Offset(punta, y),
		end = Offset(cola, y),
		strokeWidth = estela.grosor * density,
		cap = StrokeCap.Round,
		alpha = 1f - tramo(propio, 0.6f, 1f),
	)
}

private fun DrawScope.dibujar(rayo: Rayo, avance: Float) {
	val propio = tramo(avance, rayo.retraso, rayo.retraso + 0.55f)
	if (propio <= 0f || propio >= 1f) return
	val curva = propio * propio
	val desde = size.width * (0.04f + 0.75f * curva)
	val hasta = desde + size.width * rayo.largo * (0.1f + 0.9f * curva)
	val direccion = Offset(cos(rayo.angulo), sin(rayo.angulo))
	drawLine(
		rayo.color,
		start = center + direccion * desde,
		end = center + direccion * hasta,
		strokeWidth = rayo.grosor * density * (0.3f + 1.4f * curva),
		cap = StrokeCap.Round,
		alpha = 0.9f * tramo(propio, 0f, 0.15f) * (1f - tramo(propio, 0.75f, 1f)),
	)
}
