package org.jellyfin.androidtv.casa

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto

private val NUMEROS = Regex("""(?<![A-Za-z0-9])S(\d{1,3})\s?E(\d{1,4})""", RegexOption.IGNORE_CASE)

fun numerosDelNombre(nombre: String?): Pair<Int, Int>? = nombre?.replace('\\', '/')?.substringAfterLast('/')
	?.let(NUMEROS::find)
	?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }

/**
 * Some series are numbered in more than one way. The programs that download the episodes use the season and the number
 * in the name of the file, that can be different from the ones that are shown.
 */
suspend fun numerosDelArchivo(api: ApiClient, item: BaseItemDto): Pair<Int, Int>? {
	val completo = if (item.path != null || !item.mediaSources.isNullOrEmpty()) item
	else withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = item.id).content }
	return numerosDelNombre(completo.path)
		?: numerosDelNombre(completo.mediaSources?.firstOrNull()?.name)
		?: item.indexNumber?.let { (item.parentIndexNumber ?: 1) to it }
}
