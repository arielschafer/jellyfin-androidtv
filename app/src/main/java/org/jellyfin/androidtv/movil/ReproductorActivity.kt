package org.jellyfin.androidtv.movil

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.android.ext.android.getKoin
import org.koin.core.context.GlobalContext
import java.util.UUID

/**
 * What to play: something of the library, something that is stored in the phone or something that is still being downloaded by
 * the server.
 */
class ReproductorActivity : ComponentActivity() {
	companion object {
		private const val VIDEO = "video"
		private const val INICIO = "inicio"
		private const val DIRECCION = "direccion"
		private const val NOMBRE = "nombre"
		private const val DETALLE = "detalle"

		/**
		 * On the television when it is connected.
		 */
		fun abrir(context: Context, item: UUID, desdeElInicio: Boolean = false) {
			val tele = GlobalContext.get().get<Transmision>()
			if (tele.activa) {
				tele.reproducir(item, desde = 0L.takeIf { desdeElInicio })
				TeleActivity.abrir(context)
			} else context.startActivity(Intent(context, ReproductorActivity::class.java).putExtra(VIDEO, item.toString()).putExtra(INICIO, desdeElInicio))
		}

		fun abrirVivo(context: Context, direccion: String, nombre: String, detalle: String) =
			context.startActivity(Intent(context, ReproductorActivity::class.java).putExtra(DIRECCION, direccion).putExtra(NOMBRE, nombre).putExtra(DETALLE, detalle))
	}

	private var reproductor by mutableStateOf<ReproductorMovil?>(null)
	private var enVentana by mutableStateOf(false)

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		enableEdgeToEdge()
		window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
		pantallaCompleta()
		empezar(intent)
		setContent {
			TemaMovil { reproductor?.let { PantallaReproductor(it, enVentana, onVentana = ::ventana, onTele = ::pasarALaTele, onCerrar = ::finish) } }
		}
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		setIntent(intent)
		reproductor?.cerrar()
		empezar(intent)
	}

	private fun empezar(intent: Intent) {
		val nuevo = ReproductorMovil(this, lifecycleScope, getKoin(), onTerminar = ::finish)
		reproductor = nuevo
		val direccion = intent.getStringExtra(DIRECCION)
		if (direccion != null) nuevo.abrirVivo(direccion, intent.getStringExtra(NOMBRE).orEmpty(), intent.getStringExtra(DETALLE).orEmpty())
		else intent.getStringExtra(VIDEO)?.toUUIDOrNull()?.let { nuevo.abrir(it, intent.getBooleanExtra(INICIO, false)) } ?: finish()
	}

	/**
	 * Continues on the television from the same place.
	 */
	private fun pasarALaTele() {
		val actual = reproductor ?: return
		val video = actual.identificador ?: return
		getKoin().get<Transmision>().reproducir(video, actual.posicion, actual.audioElegido, actual.subtituloElegido)
		TeleActivity.abrir(this)
		finish()
	}

	private fun pantallaCompleta() = WindowCompat.getInsetsController(window, window.decorView).apply {
		systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
		hide(WindowInsetsCompat.Type.systemBars())
	}

	override fun onWindowFocusChanged(hasFocus: Boolean) {
		super.onWindowFocusChanged(hasFocus)
		if (hasFocus) pantallaCompleta()
	}

	private fun ventana() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) runCatching {
			enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
		}
	}

	override fun onUserLeaveHint() {
		super.onUserLeaveHint()
		if (reproductor?.reproduciendo == true) ventana()
	}

	override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
		super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
		enVentana = isInPictureInPictureMode
	}

	override fun onStop() {
		super.onStop()
		// Also when the small window is closed
		reproductor?.pausar()
		if (enVentana) finish()
	}

	override fun onDestroy() {
		reproductor?.cerrar()
		reproductor = null
		super.onDestroy()
	}
}
