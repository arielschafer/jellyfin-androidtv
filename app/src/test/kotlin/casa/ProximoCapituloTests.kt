package org.jellyfin.androidtv.casa

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.time.LocalDateTime
import java.util.UUID

class ProximoCapituloTests : FunSpec({
	fun capitulo(numero: Int, visto: Boolean = false, minuto: Int = 0, segundo: Int? = null): BaseItemDto {
		val id = UUID.randomUUID()
		return BaseItemDto(
			id = id,
			type = BaseItemKind.EPISODE,
			parentIndexNumber = 1,
			indexNumber = numero,
			runTimeTicks = 50 * 600_000_000L,
			userData = UserItemDataDto(
				playbackPositionTicks = minuto * 600_000_000L,
				playCount = 0,
				isFavorite = false,
				lastPlayedDate = segundo?.let { LocalDateTime.of(2026, 1, 1, 20, 0, it) },
				played = visto,
				key = id.toString(),
				itemId = id,
			),
		)
	}

	test("starts with the first episode") {
		proximoCapitulo(listOf(capitulo(1), capitulo(2)))?.indexNumber shouldBe 1
	}

	test("episodes that were only opened for a moment are not skipped") {
		proximoCapitulo(listOf(capitulo(1, visto = true, segundo = 1), capitulo(2, segundo = 2), capitulo(3, segundo = 3), capitulo(4)))?.indexNumber shouldBe 2
		proximoCapitulo(listOf(capitulo(1, segundo = 1), capitulo(2)))?.indexNumber shouldBe 1
	}

	test("continues the episode that was left halfway") {
		proximoCapitulo(listOf(capitulo(1, visto = true, segundo = 1), capitulo(2, minuto = 20, segundo = 2), capitulo(3)))?.indexNumber shouldBe 2
	}

	test("continues after the last watched episode") {
		proximoCapitulo(listOf(capitulo(1), capitulo(2, visto = true, segundo = 1), capitulo(3)))?.indexNumber shouldBe 3
	}
})
