package org.jellyfin.androidtv.casa

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class NumeroArchivoTests : FunSpec({
	test("reads the season and the episode of the file") {
		numerosDelNombre("/media/series/The Office (US)/Season 4/The Office (US) - S04E13 - Dinner Party WEBDL-1080p.mkv") shouldBe (4 to 13)
		numerosDelNombre("The Office (US) - S04E01-E02 - Fun Run") shouldBe (4 to 1)
		numerosDelNombre("Serie s01e03") shouldBe (1 to 3)
		numerosDelNombre("Una película 2026") shouldBe null
		numerosDelNombre(null) shouldBe null
	}
})
