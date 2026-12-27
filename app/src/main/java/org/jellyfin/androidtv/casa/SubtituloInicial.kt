package org.jellyfin.androidtv.casa

import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType

private val LATINO = listOf("latin", "argentin", "méxic", "mexic", "419")
private val ESPANA = listOf("spain", "españa", "castil", "castellano de", "europe")

internal fun String?.esEspanol() = this != null && (this in listOf("spa", "es", "ea") || lowercase().startsWith("es-"))

/**
 * Chooses the subtitle to start with.
 */
object SubtituloInicial {
	/**
	 * Returns the best full subtitle in Spanish, or null when the audio is already in Spanish or there is none.
	 */
	@JvmStatic
	fun elegir(source: MediaSourceInfo, audioIndex: Int): Int? {
		val streams = source.mediaStreams.orEmpty()
		val audios = streams.filter { it.type == MediaStreamType.AUDIO }
		val audio = audios.firstOrNull { it.index == audioIndex }
			?: audios.firstOrNull { it.index == source.defaultAudioStreamIndex }
			?: audios.firstOrNull()
		if (audio == null || audio.language.esEspanol()) return null
		return mejor(source)
	}

	/**
	 * Returns the best full subtitle in Spanish, no matter the language of the audio.
	 */
	fun mejor(source: MediaSourceInfo): Int? = source.mediaStreams.orEmpty()
		.filter { it.type == MediaStreamType.SUBTITLE && it.language.esEspanol() && !it.esForzado() }
		.maxByOrNull(::puntaje)
		?.index

	/**
	 * Returns the audio in Spanish, Latin American first, or null when there is none.
	 */
	@JvmStatic
	fun elegirAudio(source: MediaSourceInfo): Int? = source.mediaStreams.orEmpty()
		.filter { it.type == MediaStreamType.AUDIO && it.language.esEspanol() && "comenta" !in it.nombre() && "commentary" !in it.nombre() && "descrip" !in it.nombre() }
		.maxByOrNull { audio ->
			val nombre = audio.nombre()
			val latino = LATINO.any { it in nombre } || audio.language == "es-419" || audio.language == "es-MX"
			(if (latino) 20 else 0) - (if (ESPANA.any { it in nombre }) 10 else 0) + (audio.channels ?: 0)
		}
		?.index

	/**
	 * Forced subtitles only translate signs, so they are not useful for someone who doesn't understand the audio.
	 */
	@JvmStatic
	fun esForzado(source: MediaSourceInfo, index: Int?) =
		source.mediaStreams.orEmpty().any { it.type == MediaStreamType.SUBTITLE && it.index == index && it.esForzado() }

	/**
	 * Subtitles made of images have to be drawn on the video by the server, which is too slow for 4K. Returns the
	 * text subtitle to use instead, -1 to play without subtitles, or null when the subtitle at [index] is fine.
	 */
	@JvmStatic
	fun reemplazoDeImagen(source: MediaSourceInfo, index: Int?): Int? {
		val streams = source.mediaStreams.orEmpty()
		if (streams.none { it.type == MediaStreamType.VIDEO && (it.width ?: 0) > 1920 }) return null
		val actual = streams.firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == index } ?: return null
		if (actual.isTextSubtitleStream) return null
		return streams
			.filter { it.type == MediaStreamType.SUBTITLE && it.isTextSubtitleStream && it.esForzado() == actual.esForzado() }
			.filter { it.language == actual.language || (it.language.esEspanol() && actual.language.esEspanol()) }
			.maxByOrNull(::puntaje)
			?.index ?: -1
	}

	private fun MediaStream.nombre() = title.orEmpty().lowercase()

	private fun MediaStream.esForzado() = isForced || "forced" in nombre() || "forzad" in nombre()

	private fun puntaje(stream: MediaStream): Int {
		val nombre = stream.nombre()
		var puntos = 0
		if (stream.isTextSubtitleStream) puntos += 100
		if (LATINO.any { it in nombre }) puntos += 20
		if (ESPANA.any { it in nombre }) puntos -= 10
		// Downloaded by Bazarr, which looks for Latin American Spanish first
		if (stream.isExternal) puntos += 5
		if (stream.isHearingImpaired || "sdh" in nombre || "(cc)" in nombre) puntos -= 15
		return puntos
	}
}
