package org.jellyfin.androidtv.casa

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

private const val MINUTO = 60_000L
private val INICIO_NOCHE = LocalTime.of(22, 30)
private val FIN_NOCHE = LocalTime.of(6, 0)

/**
 * Turns off the tv after a while or when the video ends. It is only used once.
 */
object Dormir {
	enum class Modo(val texto: String, val minutos: Int?) {
		NO("Desactivado", null),
		AL_TERMINAR("Al finalizar", null),
		MEDIA_HORA("En 30 minutos", 30),
		UNA_HORA("En 1 hora", 60),
		HORA_Y_MEDIA("En 1 hora y media", 90),
		DOS_HORAS("En 2 horas", 120),
	}

	var modo by mutableStateOf(Modo.NO)
		private set
	private var hasta = 0L
	private var avisado = false

	fun elegir(nuevo: Modo) {
		modo = nuevo
		avisado = false
		hasta = System.currentTimeMillis() + (nuevo.minutos ?: 0) * MINUTO
	}

	// The night of the last negative answer, a night ends in the morning
	private var rechazada: LocalDate? = null
	private val noche get() = LocalDateTime.now().minusHours(FIN_NOCHE.hour.toLong()).toLocalDate()

	/**
	 * True at night, until there is an answer.
	 */
	val convienePreguntar: Boolean
		get() {
			val hora = LocalTime.now()
			return modo == Modo.NO && (hora >= INICIO_NOCHE || hora < FIN_NOCHE) && rechazada != noche
		}

	fun rechazar() {
		rechazada = noche
	}

	val vencido get() = modo.minutos != null && System.currentTimeMillis() >= hasta

	/**
	 * True once, a minute before the tv is turned off.
	 */
	fun hayQueAvisar(): Boolean {
		if (avisado || modo.minutos == null || hasta - System.currentTimeMillis() > MINUTO) return false
		avisado = true
		return true
	}
}
