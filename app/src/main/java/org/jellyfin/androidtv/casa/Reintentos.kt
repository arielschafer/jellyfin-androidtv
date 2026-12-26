package org.jellyfin.androidtv.casa

import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.SuccessResult
import kotlinx.coroutines.delay

private val ESPERAS = listOf(400L, 1_500L, 4_000L)

/**
 * Tries again when an image can't be loaded, the server of the posters drops some requests when there are many at once.
 */
class ReintentarImagenes : Interceptor {
	override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
		var resultado = chain.proceed()
		for (espera in ESPERAS) {
			if (resultado is SuccessResult) return resultado
			if ((resultado as? ErrorResult)?.request?.data !is String) return resultado
			delay(espera)
			resultado = chain.proceed()
		}
		return resultado
	}
}
