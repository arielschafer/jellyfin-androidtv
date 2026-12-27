package org.jellyfin.androidtv.casa

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.androidtv.util.sdk.forUser
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.authenticateUserByName
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo

private const val CADA_MS = 60_000L

class Acompanante(val id: UUID, val nombre: String, val imagen: String?, val api: ApiClient)

/**
 * The other people that are watching with the current profile. What is played is stored for them too.
 */
class Compania(
	private val jellyfin: Jellyfin,
	private val dispositivo: DeviceInfo,
	private val usuarios: AuthenticationStore,
	private val servidores: ServerRepository,
) {
	private val _actuales = MutableStateFlow<List<Acompanante>>(emptyList())
	val actuales = _actuales.asStateFlow()
	private val avisados = ConcurrentHashMap<UUID, Long>()

	val nombres get() = _actuales.value.map { it.nombre }.enumerar()

	fun dejar() {
		_actuales.value = emptyList()
	}

	/**
	 * Returns the names of the profiles that can't be used because they have a password that was never entered in this device.
	 */
	suspend fun elegir(perfiles: List<Perfil>): List<String> {
		val entraron = perfiles.map { perfil -> perfil to intentar { withContext(Dispatchers.IO) { entrar(perfil) } }.getOrNull() }
		_actuales.value = entraron.mapNotNull { it.second }
		avisados.clear()
		return entraron.filter { it.second == null }.map { it.first.usuario.name }
	}

	private suspend fun entrar(perfil: Perfil): Acompanante? {
		val servidor = servidores.currentServer.value ?: return null
		val usuario = perfil.usuario
		fun conectar(token: String) = jellyfin.createApi(servidor.address, accessToken = token, deviceInfo = dispositivo.forUser(usuario.id))

		val guardado = usuarios.getUser(servidor.id, usuario.id)
		val conocido = guardado?.accessToken?.let(::conectar)?.takeIf { api -> intentar { api.userApi.getCurrentUser().content }.isSuccess }
		val api = conocido ?: run {
			// Only works for the profiles without a password
			val token = jellyfin.createApi(servidor.address, deviceInfo = dispositivo.forUser(usuario.name))
				.userApi.authenticateUserByName(usuario.name, "").content.accessToken ?: return null
			usuarios.putUser(servidor.id, usuario.id, guardado?.copy(accessToken = token) ?: AuthenticationStoreUser(name = usuario.name, imageTag = usuario.imageTag, accessToken = token))
			conectar(token)
		}
		return Acompanante(usuario.id, usuario.name, perfil.imagen, api)
	}

	/**
	 * Store the position from time to time, the television could be turned off without closing the player.
	 */
	suspend fun avance(item: UUID, posicion: Long?, fuente: String?) {
		if (_actuales.value.isEmpty()) return
		val ahora = System.currentTimeMillis()
		if (ahora - (avisados[item] ?: ahora.also { avisados[item] = it }) < CADA_MS) return
		avisados[item] = ahora
		detenido(item, posicion, fuente)
	}

	/**
	 * The server decides if it was watched completely, the same as for the main profile.
	 */
	suspend fun detenido(item: UUID, posicion: Long?, fuente: String?) {
		for (acompanante in _actuales.value) intentar {
			acompanante.api.playStateApi.reportPlaybackStopped(PlaybackStopInfo(itemId = item, positionTicks = posicion, mediaSourceId = fuente, failed = false))
		}
	}
}

fun List<String>.enumerar() = if (size < 2) firstOrNull().orEmpty() else dropLast(1).joinToString(", ") + " y " + last()
