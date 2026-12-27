package org.jellyfin.androidtv.casa

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.BaseItemDto

@Serializable
data class Gusto(val clave: String, val nombre: String, val gusta: Boolean)

/**
 * What was liked or not, and what should not be shown in the row to continue watching. Only stored on this device.
 */
class Gustos(context: Context) {
	private val preferences = context.getSharedPreferences("gustos", Context.MODE_PRIVATE)

	// Added to the names of what is stored, empty for the first profile
	private var sufijo = ""
	private var lista by mutableStateOf(leer())

	private fun leer() = runCatching { Json.decodeFromString<List<Gusto>>(preferences.getString("lista$sufijo", null) ?: "[]") }.getOrDefault(emptyList())

	fun usarPerfil(nuevo: String) {
		sufijo = nuevo
		lista = leer()
	}

	operator fun get(clave: String): Boolean? = lista.firstOrNull { it.clave == clave }?.gusta

	val gustados get() = lista.filter { it.gusta }
	val rechazados get() = lista.filter { !it.gusta }.map { it.clave }.toSet()

	fun marcar(clave: String, nombre: String, gusta: Boolean?) {
		lista = listOfNotNull(gusta?.let { Gusto(clave, nombre, it) }) + lista.filter { it.clave != clave }
		preferences.edit { putString("lista$sufijo", Json.encodeToString(lista)) }
	}

	private var ocultos: Set<String>
		get() = preferences.getStringSet("ocultos$sufijo", null).orEmpty().toSet()
		set(value) = preferences.edit { putStringSet("ocultos$sufijo", value) }

	// Includes the last time it was played, so it is shown again when someone continues watching it
	private fun marca(item: BaseItemDto) = "${item.id}|${item.userData?.lastPlayedDate}"

	fun ocultar(item: BaseItemDto) {
		ocultos = ocultos + marca(item)
	}

	/**
	 * Returns the new ones and remembers them, so every episode is only announced once.
	 */
	fun sinAvisar(items: List<BaseItemDto>): List<BaseItemDto> {
		val avisados = preferences.getStringSet("avisados$sufijo", null).orEmpty().toSet()
		val nuevos = items.filter { it.id.toString() !in avisados }
		if (nuevos.isNotEmpty()) preferences.edit { putStringSet("avisados$sufijo", avisados + nuevos.map { it.id.toString() }) }
		return nuevos
	}

	fun oculto(item: BaseItemDto) = marca(item) in ocultos
}
