package org.jellyfin.androidtv.casa

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.Text
import org.koin.compose.koinInject

private val FRENADO = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
private const val ABRIR = 900
private const val QUIETA = 650L
private const val CERRAR = 450

// Only once each time the app is started
private var vista = false

/**
 * The name of the app opens like a curtain of light while the first rows are loading.
 */
@Composable
fun Portada() {
	var visible by remember { mutableStateOf(!vista) }
	if (!visible) return
	val casa = koinInject<CasaApi>()
	val abrir = remember { Animatable(0f) }
	val brillo = remember { Animatable(0f) }
	val cerrar = remember { Animatable(0f) }

	LaunchedEffect(Unit) {
		vista = true
		delay(120)
		launch { brillo.animateTo(1f, tween(ABRIR + QUIETA.toInt(), easing = LinearEasing)) }
		abrir.animateTo(1f, tween(ABRIR, easing = FRENADO))
		delay(QUIETA)
		cerrar.animateTo(1f, tween(CERRAR, easing = FastOutSlowInEasing))
		visible = false
	}

	Box(
		modifier = Modifier
			.fillMaxSize()
			.graphicsLayer { alpha = 1f - cerrar.value }
			.background(CasaColores.fondo),
		contentAlignment = Alignment.Center,
	) {
		Canvas(Modifier.fillMaxSize()) {
			val ancho = size.width * 0.62f * abrir.value
			val y = size.height / 2
			val izquierda = (size.width - ancho) / 2
			// Soft glow behind the name
			drawRect(
				Brush.radialGradient(
					listOf(CasaColores.violeta.copy(alpha = 0.28f * abrir.value), Color.Transparent),
					center = Offset(size.width / 2, y),
					radius = (ancho * 0.6f).coerceAtLeast(1f),
				)
			)
			// The two edges of the curtain
			for (lado in listOf(-1, 1)) drawRect(
				Brush.horizontalGradient(
					listOf(Color.Transparent, CasaColores.violeta, CasaColores.amarillo, CasaColores.violeta, Color.Transparent),
					startX = izquierda,
					endX = izquierda + ancho.coerceAtLeast(1f),
				),
				topLeft = Offset(izquierda, y + lado * size.height * 0.11f * abrir.value - 2f),
				size = Size(ancho, 4f),
				alpha = 1f - cerrar.value,
			)
		}
		val nombre = remember { casa.nombreApp }
		Text(
			nombre,
			color = Color.White,
			fontSize = if (nombre.length > 12) 46.sp else 62.sp,
			fontWeight = FontWeight.Black,
			letterSpacing = (0.02f + 0.1f * abrir.value).em,
			maxLines = 1,
			modifier = Modifier.graphicsLayer {
				alpha = ((abrir.value - 0.25f) / 0.75f).coerceIn(0f, 1f)
				val escala = 0.86f + 0.14f * abrir.value + 0.03f * brillo.value + 0.5f * cerrar.value
				scaleX = escala
				scaleY = escala
			},
		)
	}
}
