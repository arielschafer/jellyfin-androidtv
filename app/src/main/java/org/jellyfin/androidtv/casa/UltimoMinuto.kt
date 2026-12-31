package org.jellyfin.androidtv.casa

import android.content.Context
import androidx.core.content.edit
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.ZoneId
import java.util.UUID

private const val MARGEN_MS = 60_000L
private const val VALIDO_MS = 24 * 60 * 60_000L
private const val MAX_GUARDADOS = 60
private const val PARTE_COMPLETA = 0.9

/**
 * Remembers where each video was left. The server answers with an old position when the library was scanned while the
 * video was playing, its date is then older than the one stored here.
 */
class UltimoMinuto(context: Context, private val api: ApiClient) {
	private val guardados = context.getSharedPreferences("ultimo_minuto", Context.MODE_PRIVATE)

	// Each profile has its own token
	private fun clave(item: UUID) = "${api.accessToken.hashCode()}:$item"

	fun guardar(item: UUID, ticks: Long) = guardados.edit {
		if (guardados.all.size > MAX_GUARDADOS) clear()
		putString(clave(item), "$ticks:${System.currentTimeMillis()}")
	}

	/**
	 * The position to continue from, in ticks.
	 */
	fun posicion(item: BaseItemDto): Long {
		val datos = item.userData
		val servidor = datos?.playbackPositionTicks ?: 0L
		val partes = guardados.getString(clave(item.id), null)?.split(':')?.mapNotNull { it.toLongOrNull() }?.takeIf { it.size == 2 } ?: return servidor
		val (ticks, momento) = partes
		val duracion = item.runTimeTicks ?: return servidor
		if (datos?.played == true || ticks > duracion * PARTE_COMPLETA || System.currentTimeMillis() - momento > VALIDO_MS) return servidor
		val fecha = datos?.lastPlayedDate?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0L
		return if (fecha < momento - MARGEN_MS) ticks else servidor
	}
}
