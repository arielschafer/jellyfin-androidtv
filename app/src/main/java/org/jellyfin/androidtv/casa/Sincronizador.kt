package org.jellyfin.androidtv.casa

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val PASO_MS = 50
private const val MAX_DESFASE_MS = 120_000
private const val MINIMO_LINEAS = 20
private const val VENTAJA_MINIMA = 0.12
private const val DESFASE_NOTABLE_MS = 150
private const val BITS = 64

// The same movie at another speed: cinema, NTSC and PAL
private val VELOCIDADES = listOf(1.0, 25 / 23.976, 23.976 / 25, 25 / 24.0, 24 / 25.0, 24 / 23.976, 23.976 / 24)

class LineaSubtitulo(val inicio: Int, val fin: Int, val texto: String)

/**
 * What has to be changed in a subtitle to match the video.
 */
class Ajuste(val velocidad: Double, val desfase: Int) {
	val hace get() = velocidad != 1.0 || abs(desfase) >= DESFASE_NOTABLE_MS

	fun aplicar(lineas: List<LineaSubtitulo>) = lineas
		.map { LineaSubtitulo((it.inicio * velocidad).roundToInt() + desfase, (it.fin * velocidad).roundToInt() + desfase, it.texto) }
		.filter { it.inicio >= 0 }
}

/**
 * Synchronizes a subtitle with another one of the same video. The language doesn't matter, people talk at the same moments.
 */
object Sincronizador {
	private val TIEMPOS = Regex("""(\d+):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d+):(\d{2}):(\d{2})[,.](\d{1,3})""")

	fun leer(srt: String): List<LineaSubtitulo> = srt.replace("\r", "").split(Regex("\n\\s*\n")).mapNotNull { bloque ->
		val tiempos = TIEMPOS.find(bloque) ?: return@mapNotNull null
		val n = tiempos.groupValues.drop(1).map { it.toInt() }
		fun ms(desde: Int) = ((n[desde] * 60 + n[desde + 1]) * 60 + n[desde + 2]) * 1000 + tiempos.groupValues[desde + 4].padEnd(3, '0').toInt()
		LineaSubtitulo(ms(0), ms(4), bloque.substring(tiempos.range.last + 1).trim())
	}

	fun escribir(lineas: List<LineaSubtitulo>) = lineas.withIndex().joinToString("\n\n", postfix = "\n") { (indice, linea) ->
		"${indice + 1}\n${tiempo(linea.inicio)} --> ${tiempo(linea.fin)}\n${linea.texto.trim()}"
	}

	private fun tiempo(ms: Int) = String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)

	private fun marcas(lineas: List<LineaSubtitulo>, velocidad: Double, largo: Int): LongArray {
		val marcas = LongArray(largo / BITS + 1)
		for (linea in lineas) {
			val hasta = minOf((linea.fin * velocidad / PASO_MS).toInt(), largo - 1)
			for (lugar in (linea.inicio * velocidad / PASO_MS).toInt()..hasta) marcas[lugar / BITS] = marcas[lugar / BITS] or (1L shl (lugar % BITS))
		}
		return marcas
	}

	// How many marks are in both when the second one is moved
	private fun coincidencias(fijas: LongArray, movidas: LongArray, desfase: Int): Int {
		val palabras = Math.floorDiv(desfase, BITS)
		val bits = Math.floorMod(desfase, BITS)
		var total = 0
		for (indice in fijas.indices) {
			val origen = indice - palabras
			val actual = if (origen in movidas.indices) movidas[origen] shl bits else 0L
			val anterior = if (bits > 0 && origen - 1 in movidas.indices) movidas[origen - 1] ushr (BITS - bits) else 0L
			total += java.lang.Long.bitCount(fijas[indice] and (actual or anterior))
		}
		return total
	}

	/**
	 * Returns null when both don't seem to be the same video.
	 */
	fun calcular(referencia: List<LineaSubtitulo>, subtitulo: List<LineaSubtitulo>): Ajuste? {
		if (referencia.size < MINIMO_LINEAS || subtitulo.size < MINIMO_LINEAS) return null
		val largo = (maxOf(referencia.maxOf { it.fin }, (subtitulo.maxOf { it.fin } * VELOCIDADES.max()).toInt()) + MAX_DESFASE_MS) / PASO_MS
		val fijas = marcas(referencia, 1.0, largo)
		val totalFijas = fijas.sumOf { java.lang.Long.bitCount(it) }
		val limite = MAX_DESFASE_MS / PASO_MS

		var mejor: Ajuste? = null
		var mejorVentaja = 0.0
		for (velocidad in VELOCIDADES) {
			val movidas = marcas(subtitulo, velocidad, largo)
			val norma = sqrt(totalFijas.toDouble() * movidas.sumOf { java.lang.Long.bitCount(it) }).coerceAtLeast(1.0)
			var suma = 0.0
			var maximo = 0.0
			var lugar = 0
			for (desfase in -limite..limite) {
				val parecido = coincidencias(fijas, movidas, desfase) / norma
				suma += parecido
				if (parecido > maximo) {
					maximo = parecido
					lugar = desfase
				}
			}
			// Two unrelated subtitles match a bit everywhere, the right place is much better than the others
			val ventaja = maximo - suma / (limite * 2 + 1)
			if (ventaja > mejorVentaja) {
				mejorVentaja = ventaja
				mejor = Ajuste(velocidad, lugar * PASO_MS)
			}
		}
		return mejor.takeIf { mejorVentaja >= VENTAJA_MINIMA }
	}
}
