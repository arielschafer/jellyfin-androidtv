package org.jellyfin.androidtv.ui.playback.subtitle

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.casa.CasaColores
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults

private val PanelColor = Color(0xF208080A)
private val ButtonColor = Color(0xFF3A3553)
private val TrackColor = Color(0xFF5B5675)
private val AccentColor = Color(0xFFA594FF)
private val SecondaryTextColor = Color(0xFFCBC5E2)
private val DarkTextColor = Color(0xFF15131F)

private const val FAST_REPEAT_COUNT = 10
private const val VISIBLE_RANGE_MS = 10_000f
private val MARK_TIMEOUT = 20.seconds

private data class Marks(val heardAt: Long? = null, val readAt: Long? = null)

/**
 * Panel shown on top of the video to change the subtitle delay while the video keeps playing.
 */
class SubtitleDelayDialog(
	context: Context,
	private val initialDelayMs: Long,
	private val getPosition: () -> Long,
	private val onDelayChange: (delayMs: Long) -> Unit,
) : ComponentDialog(context) {
	init {
		setContentView(ComposeView(context).apply {
			setContent {
				JellyfinTheme {
					SubtitleDelayPanel(
						initialDelayMs = initialDelayMs,
						getPosition = getPosition,
						onDelayChange = onDelayChange,
						onClose = ::dismiss,
					)
				}
			}
		})

		window?.apply {
			setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
			clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
			setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
			setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
		}
	}
}

@Composable
private fun SubtitleDelayPanel(
	initialDelayMs: Long,
	getPosition: () -> Long,
	onDelayChange: (delayMs: Long) -> Unit,
	onClose: () -> Unit,
) {
	var delayMs by remember { mutableStateOf(initialDelayMs) }
	var marks by remember { mutableStateOf(Marks()) }
	val focusRequester = remember { FocusRequester() }

	fun updateDelay(value: Long) {
		delayMs = SubtitleDelay.normalize(value)
		onDelayChange(delayMs)
	}

	fun updateMarks(value: Marks) {
		if (value.heardAt != null && value.readAt != null) {
			updateDelay(SubtitleDelay.fromMarks(delayMs, value.heardAt, value.readAt))
			marks = Marks()
		} else {
			marks = value
		}
	}

	LaunchedEffect(Unit) { focusRequester.requestFocus() }

	// Forget an unfinished mark, the next line would give a wrong result
	LaunchedEffect(marks) {
		if (marks != Marks()) {
			delay(MARK_TIMEOUT)
			marks = Marks()
		}
	}

	Column(
		modifier = Modifier
			.padding(top = 24.dp)
			.width(560.dp)
			.background(PanelColor, RoundedCornerShape(18.dp))
			.border(2.dp, CasaColores.borde, RoundedCornerShape(18.dp))
			.padding(horizontal = 22.dp, vertical = 18.dp),
		verticalArrangement = Arrangement.spacedBy(12.dp),
	) {
		Row(
			modifier = Modifier.fillMaxWidth(),
			horizontalArrangement = Arrangement.SpaceBetween,
			verticalAlignment = Alignment.CenterVertically,
		) {
			Text(stringResource(R.string.subtitle_delay_title), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
			Text(stringResource(R.string.subtitle_delay_saved), color = SecondaryTextColor, fontSize = 13.sp)
		}

		DelayBar(
			delayMs = delayMs,
			onAdjust = { amount ->
				marks = Marks()
				updateDelay(delayMs + amount)
			},
			modifier = Modifier.focusRequester(focusRequester),
		)

		Text(
			text = stringResource(
				when {
					marks.heardAt != null -> R.string.subtitle_delay_hint_read
					marks.readAt != null -> R.string.subtitle_delay_hint_heard
					else -> R.string.subtitle_delay_hint
				}
			),
			color = SecondaryTextColor,
			fontSize = 13.sp,
		)

		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			PanelButton(R.string.subtitle_delay_mark_heard, marks.heardAt != null) { updateMarks(marks.copy(heardAt = getPosition())) }
			PanelButton(R.string.subtitle_delay_mark_read, marks.readAt != null) { updateMarks(marks.copy(readAt = getPosition())) }
			PanelButton(R.string.subtitle_delay_reset) {
				marks = Marks()
				updateDelay(0L)
			}
			PanelButton(R.string.subtitle_delay_done, onClick = onClose)
		}
	}
}

@Composable
private fun PanelButton(
	textRes: Int,
	active: Boolean = false,
	onClick: () -> Unit,
) = Button(
	onClick = onClick,
	shape = RoundedCornerShape(10.dp),
	colors = ButtonDefaults.colors(
		containerColor = if (active) AccentColor else ButtonColor,
		contentColor = if (active) DarkTextColor else Color.White,
		focusedContainerColor = Color.White,
		focusedContentColor = DarkTextColor,
	),
) {
	Text(stringResource(textRes))
}

@Composable
private fun DelayBar(
	delayMs: Long,
	onAdjust: (amountMs: Long) -> Unit,
	modifier: Modifier = Modifier,
) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()

	Row(
		modifier = modifier
			.fillMaxWidth()
			.border(2.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(12.dp))
			.onKeyEvent { event ->
				val direction = when (event.key) {
					Key.DirectionLeft -> -1
					Key.DirectionRight -> 1
					else -> return@onKeyEvent false
				}
				if (event.type == KeyEventType.KeyDown) {
					val fast = event.nativeKeyEvent.repeatCount >= FAST_REPEAT_COUNT
					onAdjust(direction * if (fast) SubtitleDelay.FAST_STEP_MS else SubtitleDelay.STEP_MS)
				}
				true
			}
			.focusable(interactionSource = interactionSource)
			.padding(horizontal = 14.dp, vertical = 10.dp),
		horizontalArrangement = Arrangement.spacedBy(14.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Text(stringResource(R.string.subtitle_delay_earlier), color = SecondaryTextColor, fontSize = 13.sp)

		BoxWithConstraints(
			modifier = Modifier
				.weight(1f)
				.height(16.dp),
			contentAlignment = Alignment.CenterStart,
		) {
			val thumbSize = 14.dp
			val fraction = ((delayMs / VISIBLE_RANGE_MS).coerceIn(-1f, 1f) + 1f) / 2f

			Box(
				modifier = Modifier
					.fillMaxWidth()
					.height(4.dp)
					.background(TrackColor, CircleShape)
			)
			Box(
				modifier = Modifier
					.align(Alignment.Center)
					.size(width = 2.dp, height = 12.dp)
					.background(SecondaryTextColor)
			)
			Box(
				modifier = Modifier
					.offset(x = (maxWidth - thumbSize) * fraction)
					.size(thumbSize)
					.background(if (focused) Color.White else AccentColor, CircleShape)
			)
		}

		Text(stringResource(R.string.subtitle_delay_later), color = SecondaryTextColor, fontSize = 13.sp)
		Text(
			text = SubtitleDelay.format(delayMs),
			modifier = Modifier.width(86.dp),
			color = Color.White,
			fontSize = 22.sp,
			fontWeight = FontWeight.Bold,
			textAlign = TextAlign.End,
			maxLines = 1,
		)
	}
}
