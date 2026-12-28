package org.jellyfin.androidtv.movil

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.model.AuthenticatedState
import org.jellyfin.androidtv.auth.model.AutomaticAuthenticateMethod
import org.jellyfin.androidtv.auth.model.ConnectedState
import org.jellyfin.androidtv.auth.model.CredentialAuthenticateMethod
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.model.ServerUnavailableState
import org.jellyfin.androidtv.auth.model.User
import org.jellyfin.androidtv.auth.repository.AuthenticationRepository
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.ServerUserRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import org.jellyfin.androidtv.auth.store.AuthenticationPreferences
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.androidtv.casa.Perfil
import org.jellyfin.androidtv.casa.Perfiles
import org.jellyfin.androidtv.casa.intentar
import org.jellyfin.sdk.model.serializer.toUUIDOrNull

enum class EstadoSesion { CARGANDO, SIN_SERVIDOR, SIN_PERFIL, LISTA, SIN_CONEXION }

private const val ESPERA_SERVIDOR = 4_000
private const val ESPERA_ARRANQUE = 400L

/**
 * Decides what to show when the app is opened. The phone is often away from the server, so what was downloaded has to be
 * available without waiting for it.
 */
class SesionMovil(
	context: Context,
	private val sesiones: SessionRepository,
	private val servidores: ServerRepository,
	private val usuarios: ServerUserRepository,
	private val acceso: AuthenticationRepository,
	private val preferencias: AuthenticationPreferences,
	private val guardados: AuthenticationStore,
	private val perfiles: Perfiles,
	private val descargas: DescargasMovil,
) {
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
	private val redes = context.getSystemService(ConnectivityManager::class.java)

	private val _estado = MutableStateFlow(EstadoSesion.CARGANDO)
	val estado = _estado.asStateFlow()

	/**
	 * Increased when another profile is used, everything has to be loaded again.
	 */
	private val _perfil = MutableStateFlow("")
	val perfil = _perfil.asStateFlow()

	val servidor get() = servidores.currentServer.value ?: servidores.storedServers.value.maxByOrNull { it.dateLastAccessed }

	init {
		scope.launch { if (ultimoServidor() != null && !alcanza(ultimoServidor())) sinConexion() }
		scope.launch {
			combine(sesiones.state, sesiones.currentSession) { estado, sesion -> estado to sesion }.collectLatest { (actual, sesion) ->
				when {
					actual != SessionRepositoryState.READY -> Unit
					sesion != null -> {
						perfiles.aplicar(sesion.userId)
						_perfil.value = sesion.userId.toString()
						_estado.value = EstadoSesion.LISTA
						descargas.sincronizar()
					}
					else -> decidir()
				}
			}
		}
		redes.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
			override fun onAvailable(network: Network) {
				scope.launch {
					if (_estado.value == EstadoSesion.SIN_CONEXION) reintentar()
					else if (_estado.value == EstadoSesion.LISTA) descargas.sincronizar()
				}
			}
		})
	}

	private fun ultimoServidor(): String? {
		val servidor = preferencias[AuthenticationPreferences.lastServerId].toUUIDOrNull() ?: return null
		val usuario = preferencias[AuthenticationPreferences.lastUserId].toUUIDOrNull() ?: return null
		if (guardados.getUser(servidor, usuario)?.accessToken == null) return null
		return guardados.getServer(servidor)?.address
	}

	private fun sinConexion() {
		if (sesiones.currentSession.value == null) _estado.value = EstadoSesion.SIN_CONEXION
	}

	private suspend fun decidir() {
		// The session starts to be restored a moment after the app
		delay(ESPERA_ARRANQUE)
		val ultimo = ultimoServidor()
		if (ultimo != null && !alcanza(ultimo)) return sinConexion()
		servidores.loadStoredServers()
		_estado.value = if (servidores.storedServers.value.isEmpty()) EstadoSesion.SIN_SERVIDOR else EstadoSesion.SIN_PERFIL
	}

	suspend fun alcanza(direccion: String?): Boolean = withContext(Dispatchers.IO) {
		if (direccion == null || redes.activeNetwork == null) return@withContext false
		runCatching {
			val conexion = URL("${direccion.trimEnd('/')}/System/Info/Public").openConnection() as HttpURLConnection
			conexion.connectTimeout = ESPERA_SERVIDOR
			conexion.readTimeout = ESPERA_SERVIDOR
			try {
				conexion.responseCode == HttpURLConnection.HTTP_OK
			} finally {
				conexion.disconnect()
			}
		}.getOrDefault(false)
	}

	suspend fun reintentar(): Boolean {
		if (sesiones.currentSession.value != null) {
			_estado.value = EstadoSesion.LISTA
			return true
		}
		if (!alcanza(ultimoServidor())) return false
		sesiones.restoreSession(destroyOnly = false)
		return sesiones.currentSession.value != null
	}

	val encontrados get() = servidores.discoveredServers

	suspend fun buscarServidores() = servidores.loadDiscoveryServers()

	/**
	 * Returns a message when it isn't possible to connect.
	 */
	suspend fun conectar(direccion: String): String? {
		val ultimo = intentar { servidores.addServer(direccion.trim()).last() }.getOrNull()
		if (ultimo !is ConnectedState) return "No se encontró el servidor. Revise la dirección y que el celular esté conectado al Wi-Fi de la casa"
		servidores.loadStoredServers()
		_estado.value = EstadoSesion.SIN_PERFIL
		return null
	}

	fun cambiarServidor() {
		_estado.value = EstadoSesion.SIN_SERVIDOR
	}

	suspend fun listaPerfiles(): List<Perfil> {
		if (sesiones.currentSession.value != null) return perfiles.lista()
		servidores.loadStoredServers()
		val servidor = servidor ?: return emptyList()
		val propios = usuarios.getStoredServerUsers(servidor)
		val publicos = usuarios.getPublicServerUsers(servidor)
		val visibles: List<User> = publicos.map { publico -> propios.firstOrNull { it.id == publico.id }?.accessToken?.let(publico::withToken) ?: publico }.ifEmpty { propios }
		return visibles.sortedBy { it.name.lowercase() }.map { Perfil(it, acceso.getUserImageUrl(servidor, it)) }
	}

	enum class Ingreso { LISTO, PIDE_CLAVE, SIN_SERVIDOR }

	/**
	 * The server doesn't tell which users have no password, so the first time try without it.
	 */
	suspend fun entrar(usuario: User?, nombre: String = usuario?.name.orEmpty(), clave: String? = null): Ingreso {
		val servidor: Server = servidor ?: return Ingreso.SIN_SERVIDOR
		perfiles.compania.dejar()
		val metodo = if (usuario?.accessToken != null && clave == null) AutomaticAuthenticateMethod(usuario) else CredentialAuthenticateMethod(nombre, clave.orEmpty())
		var estado = intentar { acceso.authenticate(servidor, metodo).last() }.getOrNull()
		// The stored session isn't valid anymore
		if (estado != AuthenticatedState && estado != ServerUnavailableState && metodo is AutomaticAuthenticateMethod) {
			estado = intentar { acceso.authenticate(servidor, CredentialAuthenticateMethod(nombre)).last() }.getOrNull()
		}
		return when (estado) {
			AuthenticatedState -> Ingreso.LISTO
			ServerUnavailableState -> Ingreso.SIN_SERVIDOR
			else -> Ingreso.PIDE_CLAVE
		}
	}
}
