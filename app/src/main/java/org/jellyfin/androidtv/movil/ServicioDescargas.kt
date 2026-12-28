package org.jellyfin.androidtv.movil

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Scheduler
import org.jellyfin.androidtv.R
import org.koin.android.ext.android.inject

private const val AVISO = 41
private const val TRABAJO = 42
private const val CANAL = "descargas"

/**
 * Keeps downloading when the app is closed.
 */
@OptIn(UnstableApi::class)
class ServicioDescargas : DownloadService(AVISO, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL, CANAL, R.string.movil_descargas, R.string.movil_descargas_descripcion) {
	private val descargas by inject<DescargasMovil>()
	private val avisos by lazy { DownloadNotificationHelper(this, CANAL) }

	override fun getDownloadManager(): DownloadManager = descargas.manager

	override fun getScheduler(): Scheduler = PlatformScheduler(this, TRABAJO)

	override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
		val abrir = PendingIntent.getActivity(
			this, 0,
			Intent(this, MovilActivity::class.java).putExtra(MovilActivity.DESCARGAS, true),
			PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
		)
		val nombres = downloads.mapNotNull { descargas[it.request.id] }.map { listOfNotNull(it.serie ?: it.nombre, it.codigo).joinToString(" ") }
		return avisos.buildProgressNotification(this, R.drawable.ic_movil_descargar, abrir, nombres.joinToString(", ").ifEmpty { null }, downloads, notMetRequirements)
	}
}
