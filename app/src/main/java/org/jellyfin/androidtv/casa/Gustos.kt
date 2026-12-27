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

	private var lista by mutableStateOf(
		runCatching { Json.decodeFromString<List<Gusto>>(preferences.getString("lista", null) ?: "[]") }.getOrDefault(emptyList())
	)

	operator fun get(clave: String): Boolean? = lista.firstOrNull { it.clave == clave }?.gusta

	val gustados get() = lista.filter { it.gusta }
	val rechazados get() = lista.filter { !it.gusta }.map { it.clave }.toSet()

	fun marcar(clave: String, nombre: String, gusta: Boolean?) {
		lista = listOfNotNull(gusta?.let { Gusto(clave, nombre, it) }) + lista.filter { it.clave != clave }
		preferences.edit { putString("lista", Json.encodeToString(lista)) }
	}

	private var ocultos: Set<String>
		get() = preferences.getStringSet("ocultos", null).orEmpty().toSet()
		set(value) = preferences.edit { putStringSet("ocultos", value) }

	// Includes the last time it was played, so it is shown again when someone continues watching it
	private fun marca(item: BaseItemDto) = "${item.id}|${item.userData?.lastPlayedDate}"

	fun ocultar(item: BaseItemDto) {
		ocultos = ocultos + marca(item)
	}

	/**
	 * Returns the new ones and remembers them, so every episode is only announced once.
	 */
	fun sinAvisar(items: List<BaseItemDto>): List<BaseItemDto> {
		val avisados = preferences.getStringSet("avisados", null).orEmpty().toSet()
		val nuevos = items.filter { it.id.toString() !in avisados }
		if (nuevos.isNotEmpty()) preferences.edit { putStringSet("avisados", avisados + nuevos.map { it.id.toString() }) }
		return nuevos
	}

	fun oculto(item: BaseItemDto) = marca(item) in ocultos
}
