package org.jellyfin.androidtv.ui.screensaver

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import org.jellyfin.androidtv.casa.Adelantos
import org.jellyfin.androidtv.casa.Titulo
import org.jellyfin.androidtv.integration.dream.composable.DreamHost
import org.jellyfin.androidtv.ui.InteractionTrackerViewModel
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.util.isMediaSessionKeyEvent
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun InAppScreensaver() {
	val interactionTrackerViewModel = koinViewModel<InteractionTrackerViewModel>()
	val visible by interactionTrackerViewModel.visible.collectAsState()
	val activity = LocalActivity.current
	val navigationRepository = koinInject<NavigationRepository>()
	var titulo by remember { mutableStateOf<Titulo?>(null) }

	DialogBase(
		visible = visible,
		onDismissRequest = {
			interactionTrackerViewModel.notifyInteraction(canCancel = true, userInitiated = false)
		},
		scrimColor = Color.Black,
		enterTransition = fadeIn(tween(1_000)),
		exitTransition = fadeOut(tween(1_000)),
		modifier = Modifier
			.fillMaxSize()
			.clickable(
				interactionSource = remember { MutableInteractionSource() },
				indication = null,
			) {
				val tipo = titulo?.tipo
				if (tipo != null) navigationRepository.navigate(Destinations.detalle(tipo, titulo?.tmdb))
				titulo = null
				interactionTrackerViewModel.notifyInteraction(canCancel = true, userInitiated = false)
			}
			.onKeyEvent { event ->
				if (event.nativeKeyEvent.isMediaSessionKeyEvent()) {
					// Forward media keys to the activity behind the screensaver window so the player can handle them
					activity?.dispatchKeyEvent(event.nativeKeyEvent) ?: false
				} else {
					interactionTrackerViewModel.notifyInteraction(
						canCancel = event.type == KeyEventType.KeyUp,
						userInitiated = true,
					)
					false
				}
			}
	) {
		DisposableEffect(Unit) { onDispose { titulo = null } }
		Adelantos(onCambio = { titulo = it }) { DreamHost() }
	}
}
