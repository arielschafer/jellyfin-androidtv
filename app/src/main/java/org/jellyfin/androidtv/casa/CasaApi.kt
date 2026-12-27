package org.jellyfin.androidtv.casa

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class CasaException(message: String) : IOException(message)

enum class ModoLuces(val texto: String) {
	PREGUNTAR("Preguntar"),
	SIEMPRE("Apagarlas siempre"),
	NUNCA("Sin cambios"),
}

/**
 * Client for the Home Assistant scripts that are used by the app. All behavior (which lights, which platforms) is defined in those
 * scripts, the app only needs a Home Assistant user.
 */
class CasaApi(context: Context) {
	companion object {
		private const val CONNECT_TIMEOUT = 8_000
		private const val TOKEN_MARGIN = 60_000L
		const val HABITACION_DEFAULT = "dormitorio"
		val HABITACIONES = linkedMapOf(
			"dormitorio" to "Dormitorio",
			"living" to "Living",
			"cocina" to "Cocina",
			"abril" to "Abril",
			"seba" to "Seba",
		)
	}

	private data class Respuesta(val codigo: Int, val datos: ByteArray) {
		val texto get() = datos.decodeToString()
	}

	private val preferences = context.getSharedPreferences("casa", Context.MODE_PRIVATE)

	// The session is stored outside of the backup
	private val sessionFile = File(context.noBackupFilesDir, "casa.json")
	private val mutex = Mutex()

	private var url: String? = null
	private var refreshToken: String? = null
	private var accessToken: String? = null
	private var accessTokenExpires = 0L

	private val _conectada = MutableStateFlow(false)
	val conectada = _conectada.asStateFlow()

	val direccion get() = url ?: preferences.getString("url", null) ?: "http://homeassistant.local:8123"

	var habitacion: String
		get() = preferences.getString("habitacion", null) ?: HABITACION_DEFAULT
		set(value) = preferences.edit { putString("habitacion", value) }

	var modoLuces: ModoLuces
		get() = ModoLuces.entries.firstOrNull { it.name == preferences.getString("luces", null) } ?: ModoLuces.PREGUNTAR
		set(value) = preferences.edit { putString("luces", value.name) }

	var modoPrevia: ModoPrevia
		get() = ModoPrevia.entries.firstOrNull { it.name == preferences.getString("previa", null) } ?: ModoPrevia.CON_SONIDO
		set(value) = preferences.edit { putString("previa", value.name) }

	var nombreApp: String
		get() = preferences.getString("nombre_app", null)?.takeIf { it.isNotBlank() } ?: "Jellyfin"
		set(value) = preferences.edit { putString("nombre_app", value.trim()) }

	var sonidoInicio: Boolean
		get() = preferences.getBoolean("sonido_inicio", true)
		set(value) = preferences.edit { putBoolean("sonido_inicio", value) }

	/**
	 * Trailers of series when the app isn't used for a while.
	 */
	var adelantos: Boolean
		get() = preferences.getBoolean("adelantos", true)
		set(value) = preferences.edit { putBoolean("adelantos", value) }

	/**
	 * Always muted at night.
	 */
	var adelantosConSonido: Boolean
		get() = preferences.getBoolean("adelantos_sonido", true)
		set(value) = preferences.edit { putBoolean("adelantos_sonido", value) }

	var inicioNuevo: Boolean
		get() = preferences.getBoolean("inicio_nuevo", true)
		set(value) = preferences.edit { putBoolean("inicio_nuevo", value) }

	/**
	 * Ask who is watching when the app is opened.
	 */
	var preguntarPerfil: Boolean
		get() = preferences.getBoolean("preguntar_perfil", true)
		set(value) = preferences.edit { putBoolean("preguntar_perfil", value) }

	/**
	 * There was more than one profile the last time, to know if there is something to ask before loading them.
	 */
	var hayPerfiles: Boolean
		get() = preferences.getBoolean("hay_perfiles", false)
		set(value) = preferences.edit { putBoolean("hay_perfiles", value) }

	/**
	 * Added to the names of what is stored for each profile. What was stored before belongs to the first one.
	 */
	var sufijoPerfil = ""
		private set

	fun usarPerfil(usuario: String) {
		val primero = preferences.getString("primer_perfil", null) ?: usuario.also { preferences.edit { putString("primer_perfil", it) } }
		sufijoPerfil = if (usuario == primero) "" else "_$usuario"
	}

	/**
	 * What was searched, the last one first.
	 */
	var busquedas: List<String>
		get() = preferences.getString("busquedas$sufijoPerfil", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
		private set(value) = preferences.edit { putString("busquedas$sufijoPerfil", value.joinToString("\n")) }

	fun recordarBusqueda(texto: String) {
		val nueva = texto.trim().replace('\n', ' ')
		if (nueva.length < 2) return
		busquedas = (listOf(nueva) + busquedas.filter { !it.equals(nueva, ignoreCase = true) }).take(12)
	}

	fun olvidarBusquedas() {
		busquedas = emptyList()
	}

	var pedidos: Set<String>
		get() = preferences.getStringSet("pedidos", null).orEmpty().toSet()
		set(value) = preferences.edit { putStringSet("pedidos", value) }

	init {
		runCatching {
			if (sessionFile.exists()) {
				val session = Json.parseToJsonElement(sessionFile.readText()).jsonObject
				url = session.texto("url")
				refreshToken = session.texto("refresh_token")
				_conectada.value = url != null && refreshToken != null
			}
		}.onFailure { Timber.w(it, "Unable to read session") }
	}

	private suspend fun pedir(
		base: String,
		path: String,
		body: ByteArray? = null,
		contentType: String = "application/json",
		token: String? = null,
		timeout: Int = 30_000,
	): Respuesta = withContext(Dispatchers.IO) {
		val connection = URL(base + path).openConnection() as HttpURLConnection
		try {
			connection.connectTimeout = CONNECT_TIMEOUT
			connection.readTimeout = timeout
			if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
			if (body != null) {
				connection.requestMethod = "POST"
				connection.doOutput = true
				connection.setRequestProperty("Content-Type", contentType)
				connection.outputStream.use { it.write(body) }
			}
			val code = connection.responseCode
			val stream = if (code < HttpURLConnection.HTTP_BAD_REQUEST) connection.inputStream else connection.errorStream
			Respuesta(code, stream?.use { it.readBytes() } ?: ByteArray(0))
		} finally {
			connection.disconnect()
		}
	}

	private fun form(vararg values: Pair<String, String>) = values
		.joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }
		.toByteArray()

	suspend fun conectar(direccion: String, usuario: String, clave: String) = mutex.withLock {
		val base = direccion.trim().trimEnd('/').let { if (it.contains("://")) it else "http://$it" }
		val client = "$base/"

		val flow = pedir(base, "/auth/login_flow", buildJsonObject {
			put("client_id", client)
			put("redirect_uri", client)
			putJsonArray("handler") {
				add("homeassistant")
				add(JsonNull)
			}
		}.toString().toByteArray())
		if (flow.codigo != HttpURLConnection.HTTP_OK) throw CasaException("Home Assistant no aceptó la conexión (${flow.codigo})")
		val flowId = Json.parseToJsonElement(flow.texto).jsonObject.texto("flow_id")

		val login = pedir(base, "/auth/login_flow/$flowId", buildJsonObject {
			put("client_id", client)
			put("username", usuario.trim())
			put("password", clave)
		}.toString().toByteArray())
		val result = runCatching { Json.parseToJsonElement(login.texto).jsonObject }.getOrNull()
		if (result?.texto("step_id") == "mfa") throw CasaException("El usuario requiere verificación en dos pasos. Utilice uno sin esa opción")
		if (result?.texto("type") != "create_entry") throw CasaException("Usuario o contraseña incorrectos")
		val code = result.texto("result") ?: throw CasaException("Respuesta inesperada de Home Assistant")

		val token = pedir(
			base, "/auth/token",
			form("grant_type" to "authorization_code", "code" to code, "client_id" to client),
			contentType = "application/x-www-form-urlencoded",
		)
		if (token.codigo != HttpURLConnection.HTTP_OK) throw CasaException("No se pudo iniciar la sesión (${token.codigo})")
		val session = Json.parseToJsonElement(token.texto).jsonObject
		url = base
		refreshToken = session.texto("refresh_token")
		saveAccessToken(session)

		withContext(Dispatchers.IO) {
			sessionFile.writeText(buildJsonObject {
				put("url", base)
				put("refresh_token", refreshToken)
			}.toString())
		}
		preferences.edit { putString("url", base) }
		_conectada.value = true
	}

	suspend fun desconectar() = mutex.withLock {
		withContext(Dispatchers.IO) { sessionFile.delete() }
		refreshToken = null
		accessToken = null
		_conectada.value = false
	}

	private fun saveAccessToken(session: JsonObject) {
		accessToken = session.texto("access_token")
		accessTokenExpires = System.currentTimeMillis() + (session.numero("expires_in") ?: 0) * 1000L
	}

	private suspend fun token(renew: Boolean = false): Pair<String, String> = mutex.withLock {
		val base = url ?: throw CasaException("No disponible en este momento. Intente nuevamente en unos minutos")
		val refresh = refreshToken ?: throw CasaException("No disponible en este momento. Intente nuevamente en unos minutos")

		if (renew || accessToken == null || System.currentTimeMillis() > accessTokenExpires - TOKEN_MARGIN) {
			val response = pedir(
				base, "/auth/token",
				form("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to "$base/"),
				contentType = "application/x-www-form-urlencoded",
			)
			if (response.codigo != HttpURLConnection.HTTP_OK) throw CasaException("La sesión expiró. Vuelva a conectar la casa en Ajustes")
			saveAccessToken(Json.parseToJsonElement(response.texto).jsonObject)
		}

		base to requireNotNull(accessToken)
	}

	private suspend fun autorizado(path: String, body: ByteArray? = null, timeout: Int = 30_000): Respuesta {
		val (base, actual) = token()
		val response = pedir(base, path, body, token = actual, timeout = timeout)
		if (response.codigo != HttpURLConnection.HTTP_UNAUTHORIZED) return response

		val (_, renovado) = token(renew = true)
		return pedir(base, path, body, token = renovado, timeout = timeout)
	}

	/**
	 * Run a script and return its response.
	 */
	suspend fun script(nombre: String, datos: JsonObject = JsonObject(emptyMap()), timeout: Int = 30_000): JsonObject {
		val response = autorizado("/api/services/script/$nombre?return_response", datos.toString().toByteArray(), timeout)
		if (response.codigo != HttpURLConnection.HTTP_OK) throw CasaException("No disponible en este momento. Intente nuevamente en unos minutos")
		return withContext(Dispatchers.Default) {
			Json.parseToJsonElement(response.texto).jsonObject.objeto("service_response") ?: JsonObject(emptyMap())
		}
	}

	private suspend fun ejecutar(nombre: String, datos: JsonObject) {
		val response = autorizado("/api/services/script/$nombre", datos.toString().toByteArray())
		if (response.codigo != HttpURLConnection.HTTP_OK) throw CasaException("No disponible en este momento. Intente nuevamente en unos minutos")
	}

	suspend fun panel(): PanelCasa {
		val datos = script("cine_panel", buildJsonObject { put("habitacion", habitacion) })
		return PanelCasa(
			nombre = datos.texto("nombre") ?: "Casa",
			temperatura = datos.texto("temperatura").orEmpty(),
			camara = datos.texto("camara"),
			camaraNombre = datos.texto("camara_nombre").orEmpty(),
			lucesPrendidas = datos.booleano("luces_prendidas"),
			lucesTexto = datos.texto("luces_texto").orEmpty(),
			controles = datos.lista("items").map { item ->
				ControlCasa(
					id = item.texto("id").orEmpty(),
					nombre = item.texto("nombre").orEmpty(),
					estado = item.texto("estado").orEmpty(),
					icono = item.texto("icono").orEmpty(),
					activo = item.booleano("activo"),
					ajuste = item.booleano("ajuste"),
				)
			},
		)
	}

	suspend fun accion(id: String) = ejecutar("cine_accion", buildJsonObject {
		put("habitacion", habitacion)
		put("accion", id)
	})

	/**
	 * Turns off the tv and the lights of the room.
	 */
	suspend fun dormir() = ejecutar("cine_dormir", buildJsonObject { put("habitacion", habitacion) })

	suspend fun camara(entidad: String, completa: Boolean = false): Bitmap? {
		val response = autorizado("/api/camera_proxy/$entidad")
		if (response.codigo != HttpURLConnection.HTTP_OK) return null
		return withContext(Dispatchers.Default) {
			BitmapFactory.decodeByteArray(response.datos, 0, response.datos.size, BitmapFactory.Options().apply { inSampleSize = if (completa) 1 else 2 })
		}
	}
}

data class PanelCasa(
	val nombre: String,
	val temperatura: String,
	val camara: String?,
	val camaraNombre: String,
	val lucesPrendidas: Boolean,
	val lucesTexto: String,
	val controles: List<ControlCasa>,
)

data class ControlCasa(
	val id: String,
	val nombre: String,
	val estado: String,
	val icono: String,
	val activo: Boolean,
	val ajuste: Boolean,
)

/**
 * Run a block and convert all failures, except cancellation, to a result.
 */
@Suppress("TooGenericExceptionCaught")
suspend fun <T> intentar(block: suspend () -> T): Result<T> = try {
	Result.success(block())
} catch (err: CancellationException) {
	throw err
} catch (err: Exception) {
	Timber.w(err, "Request failed")
	Result.failure(err)
}

fun Throwable.mensajeCasa() = (this as? CasaException)?.message ?: "No disponible en este momento. Intente nuevamente en unos minutos"

private fun JsonElement?.primitivo() = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }
fun JsonObject.texto(key: String): String? = get(key).primitivo()?.contentOrNull?.takeIf { it.isNotBlank() }
fun JsonObject.numero(key: String): Int? = get(key).primitivo()?.contentOrNull?.toDoubleOrNull()?.toInt()
fun JsonObject.booleano(key: String): Boolean = get(key).primitivo()?.contentOrNull.equals("true", ignoreCase = true)
fun JsonObject.objeto(key: String): JsonObject? = get(key) as? JsonObject
fun JsonObject.lista(key: String): List<JsonObject> = (get(key) as? kotlinx.serialization.json.JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
