package org.jellyfin.androidtv.ui.playback.subtitle

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.util.Locale

class SubtitleDelayTests : FunSpec({
	test("SubtitleDelay.normalize() rounds and limits the delay") {
		SubtitleDelay.normalize(0) shouldBe 0
		SubtitleDelay.normalize(149) shouldBe 100
		SubtitleDelay.normalize(-160) shouldBe -200
		SubtitleDelay.normalize(90_000) shouldBe 60_000
		SubtitleDelay.normalize(-90_000) shouldBe -60_000
	}

	test("SubtitleDelay.fromMarks() shows late subtitles earlier") {
		SubtitleDelay.fromMarks(currentDelayMs = 0, heardAtMs = 10_000, readAtMs = 11_400) shouldBe -1_400
	}

	test("SubtitleDelay.fromMarks() shows early subtitles later") {
		SubtitleDelay.fromMarks(currentDelayMs = 0, heardAtMs = 11_400, readAtMs = 10_000) shouldBe 1_400
	}

	test("SubtitleDelay.fromMarks() builds upon the current delay") {
		SubtitleDelay.fromMarks(currentDelayMs = -1_000, heardAtMs = 10_000, readAtMs = 10_500) shouldBe -1_500
	}

	test("SubtitleDelay.format() includes the direction") {
		SubtitleDelay.format(0, Locale.US) shouldBe "0.0 s"
		SubtitleDelay.format(1_400, Locale.US) shouldBe "+1.4 s"
		SubtitleDelay.format(-300, Locale.US) shouldBe "-0.3 s"
	}
})
