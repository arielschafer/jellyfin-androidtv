package org.jellyfin.androidtv.casa

import android.content.Context
import android.widget.Toast
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

private const val ESPERA_CIERRE = 1_500L
private const val ESPERA_RESPUESTA = 25_000L

/**
 * What was watched is deleted by the server after a few days, except for favorites. Asks what to keep, without an answer nothing changes.
 */
class Terminados(private val api: ApiClient, private val mutation: ItemMutationRepository) {
	private suspend fun esFavorito(item: BaseItemDto) = withContext(Dispatchers.IO) {
		api.userLibraryApi.getItem(itemId = item.id).content.userData?.isFavorite == true ||
			item.seriesId?.let { api.userLibraryApi.getItem(itemId = it).content.userData?.isFavorite } == true
	}

	fun preguntar(context: Context, vistos: List<BaseItemDto>) {
		if (vistos.isEmpty()) return
		ProcessLifecycleOwner.get().lifecycleScope.launch {
			delay(ESPERA_CIERRE)
			val borrables = vistos.filter { visto -> !intentar { esFavorito(visto) }.getOrDefault(true) }
			if (borrables.isEmpty()) return@launch
			val pregunta = when {
				borrables.size > 1 -> "¿Quieres conservar estos ${borrables.size} episodios?"
				borrables.single().type == BaseItemKind.EPISODE -> "¿Quieres conservar este episodio?"
				else -> "¿Quieres conservar esta película?"
			}
			val dialogo = runCatching {
				mostrarMenuTitulo(context, pregunta, listOf(
					"Sí, conservar" to { conservar(context.applicationContext, borrables) },
					"No, se borra en unos días" to {},
				))
			}.getOrNull() ?: return@launch
			delay(ESPERA_RESPUESTA)
			runCatching { dialogo.dismiss() }
		}
	}

	private fun conservar(context: Context, items: List<BaseItemDto>) = ProcessLifecycleOwner.get().lifecycleScope.launch {
		val guardados = items.count { item -> intentar { mutation.setFavorite(item.id, true) }.isSuccess }
		val mensaje = when {
			guardados < items.size -> "No se pudo guardar. Probá de nuevo desde la ficha"
			items.size == 1 -> "Guardado, no se va a borrar"
			else -> "Guardados, no se van a borrar"
		}
		Toast.makeText(context, mensaje, Toast.LENGTH_LONG).show()
	}
}
