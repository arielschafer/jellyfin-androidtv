package org.jellyfin.androidtv.casa

import android.graphics.Color
import android.util.TypedValue
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text

private val TAMANOS = listOf("Pequeño" to 18f, "Normal" to 24f, "Grande" to 30f, "Muy grande" to 36f, "Extra grande" to 44f)
private val COLORES = listOf("Blanco" to 0xFFFFFFFF, "Amarillo" to 0xFFFFE14D, "Celeste" to 0xFF9BE3FF, "Verde" to 0xFFA8F0A0, "Gris" to 0xFFC8C8C8)
private val FONDOS = listOf("Sin fondo" to 0x00FFFFFFL, "Negro translúcido" to 0x99000000, "Negro" to 0xFF000000)

/**
 * The options for how subtitles look, used by all players.
 */
fun columnasEstilo(preferences: UserPreferences, aplicar: () -> Unit): List<Columna> {
	val tamano = preferences[UserPreferences.subtitlesTextSize]
	val color = preferences[UserPreferences.subtitlesTextColor]
	val fondo = preferences[UserPreferences.subtitlesBackgroundColor]
	return listOf(
		Columna("Tamaño", TAMANOS.map { (nombre, valor) ->
			Renglon(nombre, valor == tamano) {
				preferences[UserPreferences.subtitlesTextSize] = valor
				aplicar()
			}
		}),
		Columna("Color", COLORES.map { (nombre, valor) ->
			Renglon(nombre, valor == color) {
				preferences[UserPreferences.subtitlesTextColor] = valor
				aplicar()
			}
		}),
		Columna("Fondo", FONDOS.map { (nombre, valor) ->
			Renglon(nombre, valor == fondo) {
				preferences[UserPreferences.subtitlesBackgroundColor] = valor
				aplicar()
			}
		}),
	)
}

@OptIn(UnstableApi::class)
fun SubtitleView.usarEstilo(preferences: UserPreferences) {
	setApplyEmbeddedStyles(false)
	setFixedTextSize(TypedValue.COMPLEX_UNIT_DIP, preferences[UserPreferences.subtitlesTextSize])
	setStyle(CaptionStyleCompat(
		preferences[UserPreferences.subtitlesTextColor].toInt(),
		preferences[UserPreferences.subtitlesBackgroundColor].toInt(),
		Color.TRANSPARENT,
		CaptionStyleCompat.EDGE_TYPE_OUTLINE,
		Color.BLACK,
		null,
	))
}

/**
 * The menu covers the video, so show how the subtitles will look.
 */
@Composable
fun MuestraSubtitulo(preferences: UserPreferences) = Box(
	Modifier
		.background(androidx.compose.ui.graphics.Color(preferences[UserPreferences.subtitlesBackgroundColor].toInt()))
		.padding(horizontal = 6.dp)
) {
	Text(
		"Vista previa de los subtítulos",
		color = androidx.compose.ui.graphics.Color(preferences[UserPreferences.subtitlesTextColor].toInt()),
		fontSize = preferences[UserPreferences.subtitlesTextSize].sp,
		style = TextStyle(shadow = Shadow(androidx.compose.ui.graphics.Color.Black, Offset(2f, 2f), 4f)),
		maxLines = 1,
	)
}
