package org.jellyfin.androidtv.casa

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType

class AudioInicialTests : FunSpec({
	fun fuente(vararg audios: Pair<String, String?>) = mockk<MediaSourceInfo> {
		every { mediaStreams } returns audios.mapIndexed { indice, (idioma, titulo) ->
			mockk<MediaStream> {
				every { type } returns MediaStreamType.AUDIO
				every { index } returns indice + 1
				every { language } returns idioma
				every { title } returns titulo
				every { channels } returns 6
			}
		}
	}

	test("latin spanish first, then english") {
		SubtituloInicial.elegirAudio(fuente("eng" to null, "spa" to "Castellano (Spain)", "spa" to "Latin American")) shouldBe 3
		SubtituloInicial.elegirAudio(fuente("eng" to null, "spa" to null)) shouldBe 2
		SubtituloInicial.elegirAudio(fuente("fra" to null, "eng" to null)) shouldBe 2
		SubtituloInicial.elegirAudio(fuente("eng" to null, "spa" to "Spanish (Spain)")) shouldBe 1
	}

	test("original spanish of spain is better than an english dub") {
		SubtituloInicial.elegirAudio(fuente("spa" to "Spanish (Spain)", "eng" to null)) shouldBe 1
		SubtituloInicial.elegirAudio(fuente("jpn" to null)) shouldBe null
	}
})
