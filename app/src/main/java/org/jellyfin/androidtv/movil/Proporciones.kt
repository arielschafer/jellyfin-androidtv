package org.jellyfin.androidtv.movil

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.Modifier

fun Modifier.proporcionAfiche() = aspectRatio(2f / 3f)
fun Modifier.proporcionVideo() = aspectRatio(16f / 9f)
