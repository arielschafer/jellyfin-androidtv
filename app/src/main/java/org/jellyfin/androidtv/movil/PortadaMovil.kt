package org.jellyfin.androidtv.movil

import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.casa.CasaApi
import org.koin.compose.koinInject
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private const val FIN = 3.45f
private const val SALIDA = 2.75f
private const val PASO = 50L
private const val MAXIMO = 6_000L
private const val ANCHO_BASE = 360f
private val NOCHE = Color(0xFF050409)
private val AZULES = listOf(Color(0xFF1E8FFF), Color(0xFF35C8FF), Color(0xFF58E6FF))
private val ROSAS = listOf(Color(0xFFFF3FD0), Color(0xFFC04BFF), Color(0xFFFF7AE6))
private val TODOS = AZULES + ROSAS + Color(0xFF7A5BFF)
private val PUNTA = Color(0xFFEBF6FF)

private class Haz(val esquina: Int, val abre: Float, val largo: Float, val retraso: Float, val grosor: Float, val color: Color)
private class Rayo(val angulo: Float, val fase: Float, val velocidad: Float, val largo: Float, val grosor: Float, val color: Color)
private class Barra(val x: Float, val retraso: Float, val ancho: Float, val color: Color)
private class Chispa(val angulo: Float, val fase: Float, val velocidad: Float, val grosor: Float)

private class Luces {
	private val azar = Random(7)
	private fun n(desde: Float = 0f, rango: Float = 1f) = desde + azar.nextFloat() * rango
	private fun color() = TODOS[azar.nextInt(TODOS.size)]

	val haces = List(96) { Haz(it / 24, n(-0.25f, 0.5f), n(0.35f, 0.5f), n(0f, 0.28f), n(0.8f, 3.2f), (if (it / 24 % 2 == 1) ROSAS else AZULES)[it % 3]) }
	val rayos = List(150) { Rayo((2 * PI * (it + azar.nextFloat()) / 150).toFloat(), n(), n(0.75f, 0.6f), n(0.35f, 0.75f), n(1.2f, 5f), color()) }
	val barras = List(26) { Barra(n(-1f, 2f), n(0f, 0.55f), n(1.5f, 7f), color()) }
	val chispas = List(120) { Chispa(n(0f, (2 * PI).toFloat()), n(), n(0.25f, 0.9f), n(0.7f, 1.3f)) }
}

private fun tramo(valor: Float, desde: Float, hasta: Float) = ((valor - desde) / (hasta - desde)).coerceIn(0f, 1f)
private fun frena(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)
private fun acelera(x: Float) = x * x * x

private fun DrawScope.punto(angulo: Float, distancia: Float) = Offset(center.x + cos(angulo) * distancia, center.y + sin(angulo) * distancia)

private fun DrawScope.luz(cola: Offset, punta: Offset, color: Color, grosor: Float, fuerza: Float) {
	if (fuerza <= 0.01f) return
	val ancho = grosor * size.minDimension / ANCHO_BASE
	drawLine(
		Brush.linearGradient(0f to color.copy(alpha = 0f), 0.7f to color.copy(alpha = fuerza * 0.2f), 1f to color.copy(alpha = 0f), start = cola, end = punta),
		cola, punta, ancho * 3.4f, blendMode = BlendMode.Plus,
	)
	drawLine(
		Brush.linearGradient(0f to color.copy(alpha = 0f), 0.8f to color.copy(alpha = fuerza * 0.9f), 1f to PUNTA.copy(alpha = fuerza * 0.75f), start = cola, end = punta),
		cola, punta, ancho, StrokeCap.Round, blendMode = BlendMode.Plus,
	)
}

private fun DrawScope.brillo(radio: Float, fuerza: Float, vararg paradas: Pair<Float, Color>) {
	if (fuerza <= 0.005f || radio <= 1f) return
	val colores = paradas.map { (donde, color) -> donde to color.copy(alpha = color.alpha * fuerza) }.toTypedArray()
	drawCircle(Brush.radialGradient(*colores, center = center, radius = radio), radio, center, blendMode = BlendMode.Plus)
}

private fun DrawScope.cuadro(t: Float, luces: Luces, logo: ImageBitmap) {
	val lado = size.minDimension
	val radio = hypot(size.width, size.height) / 2f

	// The beams come from the corners
	val llegada = tramo(t, 0f, 0.95f)
	for (haz in luces.haces) {
		val p = tramo(llegada, haz.retraso, haz.retraso + 0.62f)
		if (p <= 0f || p >= 1f) continue
		val x = if (haz.esquina % 2 == 1) 1f else -1f
		val y = if (haz.esquina < 2) -1f else 1f
		val angulo = atan2(y * size.height * 0.42f, x * size.width * 0.62f) + haz.abre * 0.55f
		val punta = radio * 1.15f * (1f - frena(p))
		luz(punto(angulo, punta + radio * haz.largo * (1f - p * 0.75f)), punto(angulo, punta), haz.color, haz.grosor, 1f - tramo(p, 0.75f, 1f))
	}

	// The logo is made of that light, and then the camera goes through it
	val nace = frena(tramo(t, 0.42f, 0.95f))
	val cruza = tramo(t, 1.12f, 1.5f)
	val pulso = sin(tramo(t, 0.85f, 1.15f) * PI.toFloat())
	brillo(
		lado * (0.25f + 0.5f * nace + 1.4f * acelera(cruza)), nace * (1f - tramo(t, 1.35f, 1.9f)),
		0f to Color(0x8C8FD8FF), 0.35f to Color(0x474A6BFF), 0.7f to Color(0x1AA03CFF), 1f to Color(0x00A03CFF),
	)
	if (nace > 0f && cruza < 1f) {
		val tamano = lado * 0.62f * (0.35f + 0.65f * nace) * (1f + 0.05f * pulso) * (1f + 13f * acelera(cruza))
		drawImage(
			logo,
			dstOffset = IntOffset((center.x - tamano * 0.507f).roundToInt(), (center.y - tamano / 2f).roundToInt()),
			dstSize = IntSize(tamano.roundToInt(), tamano.roundToInt()),
			alpha = nace * (1f - tramo(cruza, 0.55f, 1f)),
		)
	}
	brillo(
		lado * (0.3f * (1f - tramo(t, 0.5f, 0.95f)) + 0.12f), sin(tramo(t, 0.3f, 0.8f) * PI.toFloat()),
		0f to Color.White, 0.25f to Color(0x999FE4FF), 1f to Color(0x003050FF),
	)
	brillo(
		lado * (0.1f + 1.1f * tramo(t, 1.1f, 1.42f)), tramo(t, 1.05f, 1.25f) * (1f - tramo(t, 1.3f, 1.6f)),
		0f to Color(0xF2FFFFFF), 0.3f to Color(0x80BFEBFF), 1f to Color(0x006040FF),
	)

	// The tunnel at the other side
	val tunel = tramo(t, 1.18f, 3.35f)
	if (tunel <= 0f) return
	val fuerza = 1f - tramo(t, 2.5f, 3.4f) * 0.75f
	for (barra in luces.barras) {
		val p = tramo(tunel, barra.retraso * 0.55f, barra.retraso * 0.55f + 0.42f)
		val alfa = sin(p * PI.toFloat()) * 0.5f * (1f - tramo(t, 2.1f, 2.7f))
		if (alfa <= 0.01f) continue
		val ancho = barra.ancho * lado / ANCHO_BASE * (0.4f + 1.8f * p)
		drawRect(
			Brush.verticalGradient(0f to barra.color.copy(alpha = 0f), 0.3f to barra.color.copy(alpha = alfa), 0.7f to barra.color.copy(alpha = alfa), 1f to barra.color.copy(alpha = 0f)),
			Offset(center.x + barra.x * size.width * (0.06f + 1.1f * p * p) - ancho / 2f, 0f),
			Size(ancho, size.height),
			blendMode = BlendMode.Plus,
		)
	}
	for (rayo in luces.rayos) {
		val p = (tunel * 2.1f * rayo.velocidad + rayo.fase) % 1f
		val k = p * p
		val cerca = radio * (0.07f + 1.05f * k)
		val alfa = fuerza * tramo(tunel, 0f, 0.08f) * tramo(p, 0f, 0.12f) * (1f - tramo(p, 0.82f, 1f)) * (if (rayo.velocidad > 1.05f) 1f - tramo(t, 2.2f, 2.8f) else 1f)
		luz(punto(rayo.angulo, cerca + radio * rayo.largo * (0.1f + 0.9f * k)), punto(rayo.angulo, cerca), rayo.color, rayo.grosor * (0.25f + 1.3f * k), alfa)
	}
	for (chispa in luces.chispas) {
		val p = (tunel * 1.5f * chispa.velocidad + chispa.fase) % 1f
		val cerca = radio * (0.08f + 0.95f * p * p)
		drawLine(
			PUNTA, punto(chispa.angulo, cerca), punto(chispa.angulo, cerca + radio * 0.018f * (1f + 2f * p)),
			chispa.grosor * lado / ANCHO_BASE, StrokeCap.Round,
			alpha = tramo(tunel, 0f, 0.1f) * tramo(p, 0f, 0.15f) * (1f - tramo(p, 0.85f, 1f)), blendMode = BlendMode.Plus,
		)
	}
}

/**
 * The same animation as the video of the television. It is drawn instead of played: the video is horizontal, so on a phone
 * only a small part of it would be visible and it would look blurry. A tap skips it.
 */
@Composable
fun PortadaMovil(alTerminar: () -> Unit) {
	val casa = koinInject<CasaApi>()
	val context = LocalContext.current
	val logo = ImageBitmap.imageResource(R.drawable.logo_grande)
	val luces = remember { Luces() }
	var tiempo by remember { mutableFloatStateOf(0f) }
	val sonido = remember {
		val conSonido = casa.sonidoInicio && context.getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL
		if (conSonido) runCatching { MediaPlayer.create(context, R.raw.intro_casa) }.getOrNull() else null
	}
	DisposableEffect(Unit) {
		onDispose { sonido?.release() }
	}
	LaunchedEffect(Unit) {
		// The first frame takes longer, the app is still starting
		withFrameMillis { }
		runCatching { sonido?.start() }
		val inicio = withFrameMillis { it }
		var anterior = inicio
		while (tiempo < FIN && anterior - inicio < MAXIMO) {
			val ahora = withFrameMillis { it }
			// The home is loading behind it, after a slow frame it goes on from where it was
			tiempo += (ahora - anterior).coerceAtMost(PASO) / 1000f
			anterior = ahora
		}
		alTerminar()
	}
	Canvas(
		Modifier
			.fillMaxSize()
			.graphicsLayer { alpha = 1f - tramo(tiempo, SALIDA, FIN) }
			.background(NOCHE)
			.clickable(remember { MutableInteractionSource() }, indication = null, onClick = alTerminar)
	) {
		cuadro(tiempo, luces, logo)
	}
}
