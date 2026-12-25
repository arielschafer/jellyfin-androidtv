package org.jellyfin.androidtv.ui.playback.subtitle

import java.util.Locale
import kotlin.math.roundToLong

/**
 * Helpers for the user configurable subtitle delay. A positive delay shows subtitles later, a negative delay shows them earlier.
 */
object SubtitleDelay {
	const val STEP_MS = 100L
	const val FAST_STEP_MS = 500L
	const val MAX_MS = 60_000L

	/**
	 * Limit the delay to the supported range and round it to a multiple of [STEP_MS].
	 */
	fun normalize(delayMs: Long): Long =
		((delayMs.toDouble() / STEP_MS).roundToLong() * STEP_MS).coerceIn(-MAX_MS, MAX_MS)

	/**
	 * Calculate the delay required to show a line at the moment it is heard.
	 *
	 * @param currentDelayMs The delay that was active while marking
	 * @param heardAtMs The playback position at which the line was heard
	 * @param readAtMs The playback position at which the line was displayed
	 */
	fun fromMarks(currentDelayMs: Long, heardAtMs: Long, readAtMs: Long): Long =
		normalize(currentDelayMs + heardAtMs - readAtMs)

	fun format(delayMs: Long, locale: Locale = Locale.getDefault()): String =
		if (delayMs == 0L) String.format(locale, "%.1f s", 0f)
		else String.format(locale, "%+.1f s", delayMs / 1000f)
}
