package org.jellyfin.androidtv.casa

import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions

private val TIEMPO = Regex("(?:(\\d+):)?(\\d{1,2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*(?:(\\d+):)?(\\d{1,2}):(\\d{2})[,.](\\d{1,3})")
private val MARCAS = Regex("<[^>]+>|\\{\\\\[^}]*\\}")
private const val MAXIMO_RECORDADOS = 400

/**
 * A subtitle file that is shown by the app itself, so it can be moved in time.
 */
class SubtituloPropio private constructor(private val partes: List<Parte>) {
	private class Parte(val desde: Long, val hasta: Long, val texto: String)

	val vacio get() = partes.isEmpty()

	fun texto(posicion: Long): String? {
		val indice = partes.binarySearchBy(posicion) { it.desde }.let { if (it >= 0) it else -it - 2 }
		return partes.getOrNull(indice)?.takeIf { posicion < it.hasta }?.texto
	}

	companion object {
		fun leer(srt: String): SubtituloPropio {
			val partes = mutableListOf<Parte>()
			val renglones = srt.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').lines()
			var indice = 0
			while (indice < renglones.size) {
				val tiempo = TIEMPO.find(renglones[indice++]) ?: continue
				val texto = mutableListOf<String>()
				while (indice < renglones.size && renglones[indice].isNotBlank()) texto += renglones[indice++].replace(MARCAS, "").trim()
				val numeros = tiempo.groupValues.drop(1)
				val limpio = texto.filter { it.isNotEmpty() }.joinToString("\n")
				if (limpio.isNotEmpty()) partes += Parte(milisegundos(numeros.take(4)), milisegundos(numeros.drop(4)), limpio)
			}
			return SubtituloPropio(partes.sortedBy { it.desde })
		}

		private fun milisegundos(partes: List<String>): Long {
			val (horas, minutos, segundos) = partes.map { it.toLongOrNull() ?: 0L }
			return ((horas * 60 + minutos) * 60 + segundos) * 1_000 + partes[3].padEnd(3, '0').toLong()
		}
	}
}

/**
 * Translates each line at the moment it is shown.
 */
class TraductorEnVivo(idioma: String) {
	private val translator = Translation.getClient(
		TranslatorOptions.Builder()
			.setSourceLanguage(idioma)
			.setTargetLanguage(TranslateLanguage.SPANISH)
			.build()
	)
	private val conocidos = object : LinkedHashMap<String, String>() {
		override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > MAXIMO_RECORDADOS
	}

	suspend fun preparar() {
		translator.downloadModelIfNeeded().esperar()
		// The first translation is slow
		translator.translate("Hello").esperar()
	}

	suspend fun traducir(texto: String): String = conocidos[texto]
		?: Traductor.traducirTexto(texto.lines()) { translator.translate(it).esperar() }.replace(MARCAS, "").also { conocidos[texto] = it }

	fun cerrar() = translator.close()
}
