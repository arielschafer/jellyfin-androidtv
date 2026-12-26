package org.jellyfin.androidtv.casa

import com.google.android.gms.tasks.Task
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val LARGO_RENGLON = 42
private const val PRUEBA = true
private const val DESCARGA_TIMEOUT = 180_000L
private val ETIQUETAS = Regex("<[^>]+>|\\{\\\\[^}]*\\}")
private val POSICION = Regex("^\\{\\\\an\\d\\}")
private val BLOQUES = Regex("\\n\\s*\\n")

// Codes that are different in the bibliographic version of ISO 639-2
private val CODIGOS = mapOf("fre" to "fr", "ger" to "de", "dut" to "nl", "chi" to "zh", "cze" to "cs", "gre" to "el", "rum" to "ro", "per" to "fa")

/**
 * Returns the language to use for translating or null when it can't be translated or is already Spanish.
 */
fun idiomaTraducible(idioma: String?): String? {
	val codigo = idioma?.lowercase()?.substringBefore('-') ?: return null
	val corto = when {
		codigo.length == 2 -> codigo
		else -> CODIGOS[codigo] ?: Locale.getISOLanguages().firstOrNull { runCatching { Locale(it).isO3Language }.getOrNull() == codigo }
	} ?: return null
	return TranslateLanguage.fromLanguageTag(corto)?.takeIf { it != TranslateLanguage.SPANISH }
}

private suspend fun <T> Task<T>.esperar(): T = suspendCancellableCoroutine { continuation ->
	addOnSuccessListener { continuation.resume(it) }
	addOnFailureListener { continuation.resumeWithException(it) }
	addOnCanceledListener { continuation.cancel() }
}

/**
 * Translates subtitles to Spanish on the device, without using an online service.
 */
object Traductor {
	suspend fun traducir(srt: String, idioma: String, avisar: (String) -> Unit): String = withContext(Dispatchers.Default) {
		val bloques = srt.removePrefix("\uFEFF").replace("\r\n", "\n").trim().split(BLOQUES)
		val translator = Translation.getClient(
			TranslatorOptions.Builder()
				.setSourceLanguage(idioma)
				.setTargetLanguage(TranslateLanguage.SPANISH)
				.build()
		)
		try {
			withContext(Dispatchers.Main) { avisar("Preparando el traductor…") }
			try {
				withTimeout(DESCARGA_TIMEOUT) { translator.downloadModelIfNeeded().esperar() }
			} catch (_: TimeoutCancellationException) {
				throw CasaException("No se pudo bajar el idioma para traducir")
			}

			var mostrado = -1
			bloques.mapIndexedNotNull { index, bloque ->
				val porcentaje = index * 100 / bloques.size
				if (porcentaje != mostrado) {
					mostrado = porcentaje
					withContext(Dispatchers.Main) { avisar("Traduciendo… $porcentaje%") }
				}
				val renglones = bloque.lines()
				val tiempo = renglones.indexOfFirst { "-->" in it }
				if (tiempo < 0) return@mapIndexedNotNull null
				val texto = traducirTexto(renglones.drop(tiempo + 1)) { translator.translate(it).esperar() }
				if (texto.isBlank()) null else "${renglones[tiempo]}\n$texto"
			}
				.also { if (it.isEmpty()) throw CasaException("El subtítulo original está vacío") }
				.mapIndexed { index, bloque -> "${index + 1}\n$bloque\n" }
				.joinToString("\n")
		} finally {
			translator.close()
		}
	}

	internal suspend fun traducirTexto(renglones: List<String>, traducir: suspend (String) -> String): String {
		val completo = renglones.joinToString("\n").trim()
		val posicion = POSICION.find(completo)?.value.orEmpty()
		val cursiva = completo.removePrefix(posicion).startsWith("<i>")
		val limpios = completo.replace(ETIQUETAS, "").lines().map { it.trim() }.filter { it.isNotEmpty() }
		if (limpios.isEmpty()) return ""

		// Lines are one sentence unless each speaker has its own line
		val dialogo = limpios.size > 1 && limpios.count { it.startsWith("-") } > 1
		val frases = if (dialogo) limpios.fold(mutableListOf<String>()) { lista, renglon ->
			if (renglon.startsWith("-") || lista.isEmpty()) lista += renglon
			else lista[lista.lastIndex] = "${lista.last()} $renglon"
			lista
		} else listOf(limpios.joinToString(" "))

		val texto = frases.map { frase ->
			val guion = if (frase.startsWith("-")) "-" else ""
			val contenido = frase.removePrefix("-").trim()
			suspend fun igual(texto: String) = traducir(texto).let { if (texto.last().isLetterOrDigit()) it.removeSuffix(".") else it }
			when {
				contenido.none { it.isLetter() } -> frase
				// Text in capitals is translated badly
				contenido.length > 1 && contenido == contenido.uppercase() -> guion + igual(contenido.lowercase().replaceFirstChar { it.uppercase() }).uppercase()
				else -> guion + igual(contenido)
			}
		}.joinToString("\n") { if (dialogo) it else partir(it) }
		return posicion + if (cursiva) "<i>$texto</i>" else texto
	}

	/**
	 * Splits long text in two lines with a similar length.
	 */
	internal fun partir(texto: String): String {
		if (texto.length <= LARGO_RENGLON) return texto
		val corte = texto.indices.filter { texto[it] == ' ' }.minByOrNull { kotlin.math.abs(it - texto.length / 2) } ?: return texto
		return texto.take(corte) + "\n" + texto.drop(corte + 1)
	}
}
