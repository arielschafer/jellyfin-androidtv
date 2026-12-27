package org.jellyfin.androidtv.casa

import android.content.Context
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentDialog
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.CustomPlaybackOverlayFragment
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.overlay.VideoPlayerAdapter
import org.jellyfin.androidtv.ui.playback.overlay.action.CustomAction
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.android.ext.android.inject
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.UUID

private const val SIN_CONEXION = "Configure la conexión con la casa en Ajustes"

object CasaReproductor {
	private var ultimoItem: UUID? = null

	/**
	 * Called when a video starts, asks to turn off the lights once for each video.
	 */
	@JvmStatic
	fun alEmpezar(fragment: CustomPlaybackOverlayFragment?, item: BaseItemDto?, controller: PlaybackController) {
		if (fragment == null || item == null || !fragment.isAdded || ultimoItem == item.id) return
		ultimoItem = item.id

		val casa by fragment.inject<CasaApi>()
		fragment.context?.let { controller.buscarSubtitulosSolo(it, casa) }
		if (!casa.conectada.value || casa.modoLuces == ModoLuces.NUNCA) return

		fragment.lifecycleScope.launch {
			val panel = intentar { casa.panel() }.getOrNull() ?: return@launch
			val context = fragment.context ?: return@launch
			if (!panel.lucesPrendidas) return@launch

			fun apagar() = fragment.lifecycleScope.launch { intentar { casa.accion("apagar_luces") } }

			if (casa.modoLuces == ModoLuces.SIEMPRE) {
				apagar()
			} else {
				var dialog: ComponentDialog? = null
				dialog = mostrarPreguntaLuces(context, panel.lucesTexto) { apagar, siempre ->
					if (siempre) casa.modoLuces = ModoLuces.SIEMPRE
					if (apagar) apagar()
				}
				// Close the question together with the player
				fragment.viewLifecycleOwnerLiveData.observe(fragment) { owner -> if (owner == null) dialog?.dismiss() }
			}
		}
	}

	@JvmStatic
	fun alCerrar() {
		ultimoItem = null
	}
}

class CasaAction(
	context: Context,
	glue: CustomPlaybackTransportControlGlue,
) : CustomAction(context, glue), KoinComponent {
	private val casa by inject<CasaApi>()
	private var dialog: ComponentDialog? = null

	init {
		initializeWithIcon(R.drawable.ic_house)
	}

	override fun handleClickAction(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		if (!casa.conectada.value) {
			Toast.makeText(context, SIN_CONEXION, Toast.LENGTH_LONG).show()
			return
		}
		videoPlayerAdapter.leanbackOverlayFragment.hideOverlay()
		cerrar()
		dialog = mostrarPanelCasa(context, casa)
	}

	fun cerrar() {
		dialog?.dismiss()
		dialog = null
	}
}

/**
 * Turns off the lights of the room without opening the panel.
 */
class LucesAction(
	context: Context,
	glue: CustomPlaybackTransportControlGlue,
) : CustomAction(context, glue), KoinComponent {
	private val casa by inject<CasaApi>()

	init {
		initializeWithIcon(R.drawable.ic_lightbulb)
	}

	override fun handleClickAction(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		if (!casa.conectada.value) {
			Toast.makeText(context, SIN_CONEXION, Toast.LENGTH_LONG).show()
			return
		}
		ProcessLifecycleOwner.get().lifecycleScope.launch {
			val mensaje = intentar {
				if (casa.panel().lucesPrendidas) {
					casa.accion("apagar_luces")
					"Luces apagadas"
				} else {
					"Las luces ya están apagadas"
				}
			}.getOrElse { it.mensajeCasa() }
			Toast.makeText(context.applicationContext, mensaje, Toast.LENGTH_SHORT).show()
		}
	}
}

class BuscarSubtituloAction(
	context: Context,
	glue: CustomPlaybackTransportControlGlue,
) : CustomAction(context, glue), KoinComponent {
	private val casa by inject<CasaApi>()
	private var dialog: ComponentDialog? = null

	init {
		initializeWithIcon(R.drawable.ic_casa_buscar_subtitulo)
	}

	override fun handleClickAction(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		if (!casa.conectada.value) {
			Toast.makeText(context, SIN_CONEXION, Toast.LENGTH_LONG).show()
			return
		}
		videoPlayerAdapter.leanbackOverlayFragment.hideOverlay()
		cerrar()
		dialog = mostrarSubtitulos(context, casa, playbackController)
	}

	fun cerrar() {
		dialog?.dismiss()
		dialog = null
	}
}
