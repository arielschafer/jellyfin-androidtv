package org.jellyfin.androidtv.casa

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType

class SubtituloInicialTests : FunSpec({
	fun subtitulo(indice: Int, idioma: String?, titulo: String?, externo: Boolean) = mockk<MediaStream>(relaxed = true) {
		every { type } returns MediaStreamType.SUBTITLE
		every { index } returns indice
		every { language } returns idioma
		every { title } returns titulo
		every { isExternal } returns externo
		every { isTextSubtitleStream } returns true
		every { isForced } returns false
		every { isHearingImpaired } returns false
	}

	fun fuente(tamano: Long, vararg streams: MediaStream) = mockk<MediaSourceInfo> {
		every { mediaStreams } returns streams.toList()
		every { size } returns tamano
	}

	test("a file is better than extracting from a big video") {
		val archivo = subtitulo(0, "spa", "Latinoamérica", true)
		val propio = subtitulo(9, "spa", "Latin American", false)
		SubtituloInicial.mejor(fuente(54_000_000_000, archivo, propio)) shouldBe 0
		SubtituloInicial.masRapido(fuente(54_000_000_000, archivo, propio), 9) shouldBe 0
		SubtituloInicial.masRapido(fuente(54_000_000_000, archivo, propio), 0) shouldBe null
		SubtituloInicial.masRapido(fuente(2_000_000_000, archivo, propio), 9) shouldBe null
	}
})
