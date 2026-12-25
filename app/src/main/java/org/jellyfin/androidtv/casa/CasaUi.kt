package org.jellyfin.androidtv.casa

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults

object CasaColores {
	val fondo = Color(0xFF15131F)
	val panel = Color(0xFF211E30)
	val boton = Color(0xFF3A3553)
	val control = Color(0xFF332F48)
	val violeta = Color(0xFFA594FF)
	val amarillo = Color(0xFFFFCE7A)
	val texto = Color.White
	val textoSuave = Color(0xFFCBC5E2)
	val pista = Color(0xFF5B5675)
}

/**
 * Dialog without background or dimming, used to show controls on top of the video.
 */
fun dialogoCasa(
	context: Context,
	gravity: Int,
	width: Int = WindowManager.LayoutParams.WRAP_CONTENT,
	height: Int = WindowManager.LayoutParams.WRAP_CONTENT,
	content: @Composable (cerrar: () -> Unit) -> Unit,
) = ComponentDialog(context).apply {
	setContentView(ComposeView(context).apply {
		setContent { JellyfinTheme { content(::dismiss) } }
	})
	window?.apply {
		setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
		clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
		setGravity(gravity)
		setLayout(width, height)
	}
}

@Composable
fun CasaBoton(
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	content: @Composable RowScope.() -> Unit,
) = Button(
	onClick = onClick,
	modifier = modifier,
	enabled = enabled,
	shape = RoundedCornerShape(10.dp),
	colors = ButtonDefaults.colors(
		containerColor = CasaColores.boton,
		contentColor = Color.White,
		focusedContainerColor = Color.White,
		focusedContentColor = CasaColores.fondo,
		disabledContainerColor = CasaColores.control,
		disabledContentColor = CasaColores.textoSuave,
	),
	content = content,
)

@Composable
fun CasaBoton(texto: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icono: Int? = null, enabled: Boolean = true) =
	CasaBoton(onClick, modifier, enabled) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			if (icono != null) {
				Icon(painterResource(icono), contentDescription = null, modifier = Modifier.size(18.dp))
				Text("  ")
			}
			Text(texto, maxLines = 1)
		}
	}

@DrawableRes
fun iconoCasa(nombre: String) = when (nombre) {
	"aire" -> R.drawable.ic_casa_aire
	"ventilador" -> R.drawable.ic_casa_ventilador
	else -> R.drawable.ic_lightbulb
}
