package org.jellyfin.androidtv.casa

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.model.AuthenticatedState
import org.jellyfin.androidtv.auth.model.AutomaticAuthenticateMethod
import org.jellyfin.androidtv.auth.model.CredentialAuthenticateMethod
import org.jellyfin.androidtv.auth.model.ServerUnavailableState
import org.jellyfin.androidtv.auth.model.User
import org.jellyfin.androidtv.auth.repository.AuthenticationRepository
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.ServerUserRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.util.sdk.toPublicUser
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userApi
import org.koin.compose.koinInject
import java.util.UUID

private const val AUSENCIA_MS = 4 * 60 * 60_000L
private const val ESPERA_FOCO = 150L
private val ANCHO_PERFIL = 116.dp
private val COLORES_PERFIL = listOf(Color(0xFF8E5BFF), Color(0xFF00A4DC), Color(0xFFE0567A), Color(0xFF2FA36B), Color(0xFFD98A2B), Color(0xFF5566E0))

data class Perfil(val usuario: User, val imagen: String?)

/**
 * Every profile is a user of Jellyfin, so what was watched and "Mi lista" are stored by the server. The things that are only
 * stored on this device are separated here.
 */
class Perfiles(
	private val api: ApiClient,
	private val sesiones: SessionRepository,
	private val servidores: ServerRepository,
	private val usuarios: ServerUserRepository,
	private val acceso: AuthenticationRepository,
	private val casa: CasaApi,
	private val gustos: Gustos,
	private val catalogo: Catalogo,
	private val fichas: Fichas,
	private val musica: MediaManager,
	val compania: Compania,
) {
	private val _eligiendo = MutableStateFlow(casa.preguntarPerfil && casa.hayPerfiles)

	/**
	 * The question is visible.
	 */
	val eligiendo = _eligiendo.asStateFlow()
	private var aplicado: UUID? = null
	private var salida = 0L

	fun elegir() {
		_eligiendo.value = true
	}

	fun cerrar() {
		_eligiendo.value = false
	}

	fun alSalir() {
		salida = System.currentTimeMillis()
	}

	/**
	 * The device is almost never turned off, so ask again when nobody used the app for hours.
	 */
	fun alVolver() {
		if (salida > 0 && System.currentTimeMillis() - salida > AUSENCIA_MS && casa.preguntarPerfil && casa.hayPerfiles) elegir()
		salida = 0L
	}

	/**
	 * Use the data of a user. Called before the first screen is shown.
	 */
	suspend fun aplicar(usuario: UUID) {
		if (aplicado == usuario) return
		val cambio = aplicado != null
		aplicado = usuario
		casa.usarPerfil(usuario.toString())
		gustos.usarPerfil(casa.sufijoPerfil)
		if (cambio) {
			catalogo.cambiarPerfil()
			fichas.olvidar()
		}
	}

	suspend fun lista(): List<Perfil> {
		val servidor = servidores.currentServer.value ?: return emptyList()
		val guardados = usuarios.getStoredServerUsers(servidor)
		val publicos = intentar { withContext(Dispatchers.IO) { api.userApi.getPublicUsers().content } }.getOrNull().orEmpty()
		// The server hides the administrator, only use what is stored here when it doesn't show anyone
		val visibles: List<User> = publicos.mapNotNull { it.toPublicUser() }
			.map { publico -> guardados.firstOrNull { it.id == publico.id }?.accessToken?.let(publico::withToken) ?: publico }
			.ifEmpty { guardados }
		return visibles
			.sortedBy { it.name.lowercase() }
			.map { Perfil(it, acceso.getUserImageUrl(servidor, it)) }
			.also { casa.hayPerfiles = it.size > 1 }
	}

	/**
	 * Returns a message when it isn't possible to change.
	 */
	suspend fun cambiar(perfil: Perfil, activity: Activity): String? {
		compania.dejar()
		return entrar(perfil, activity)
	}

	/**
	 * Several people are watching. The current profile stays when it is one of them, what is watched is stored for all.
	 */
	suspend fun juntos(elegidos: List<Perfil>, activity: Activity): String? {
		val principal = elegidos.firstOrNull { it.usuario.id == aplicado } ?: elegidos.first()
		val faltan = compania.elegir(elegidos - principal)
		catalogo.algoritmo.vencer()
		val error = if (principal.usuario.id == aplicado) {
			cerrar()
			catalogo.recargar(todo = true)
			null
		} else entrar(principal, activity)
		return error ?: faltan.takeIf { it.isNotEmpty() }?.let { "Primero inicie sesión con ${it.enumerar()} en este televisor" }
	}

	/**
	 * Keep watching with the current profile only.
	 */
	suspend fun solo() {
		cerrar()
		if (compania.actuales.value.isEmpty()) return
		compania.dejar()
		catalogo.algoritmo.vencer()
		catalogo.recargar(todo = true)
	}

	private suspend fun entrar(perfil: Perfil, activity: Activity): String? {
		val servidor = servidores.currentServer.value ?: return "Servidor no disponible"
		// The server doesn't tell which users have no password, so the first time in this device try without it
		val metodo = if (perfil.usuario.accessToken != null) AutomaticAuthenticateMethod(perfil.usuario) else CredentialAuthenticateMethod(perfil.usuario.name)
		val estado = intentar { acceso.authenticate(servidor, metodo).last() }.getOrNull()

		if (estado == ServerUnavailableState) return "Servidor no disponible"
		// The normal screen asks for the password
		if (estado != AuthenticatedState) sesiones.destroyCurrentSession()
		abrir(activity)
		return null
	}

	fun agregar(activity: Activity) {
		sesiones.destroyCurrentSession()
		abrir(activity)
	}

	private fun abrir(activity: Activity) {
		musica.clearAudioQueue()
		cerrar()
		activity.startActivity(ActivityDestinations.startup(activity))
		activity.finishAfterTransition()
	}
}

@Composable
fun AvatarPerfil(nombre: String, imagen: String?, tamano: Dp, forma: Dp, modifier: Modifier = Modifier) {
	val color = COLORES_PERFIL[Math.floorMod(nombre.hashCode(), COLORES_PERFIL.size)]
	Box(modifier.size(tamano).clip(RoundedCornerShape(forma)).background(color), contentAlignment = Alignment.Center) {
		var sinImagen by remember(imagen) { mutableStateOf(imagen == null) }
		if (sinImagen) Text(
			nombre.take(1).uppercase(),
			color = Color.White,
			fontSize = (tamano.value * 0.5f).sp,
			lineHeight = (tamano.value * 0.6f).sp,
			fontWeight = FontWeight.Bold,
		) else AsyncImage(
			model = imagen,
			contentDescription = nombre,
			contentScale = ContentScale.Crop,
			onError = { sinImagen = true },
			modifier = Modifier.fillMaxSize(),
		)
	}
}

/**
 * Asks who is watching.
 */
@Composable
fun PreguntaPerfil(lista: Boolean) {
	val perfiles = koinInject<Perfiles>()
	val eligiendo by perfiles.eligiendo.collectAsState()
	// Know if there is something to ask the next time
	LaunchedEffect(lista) { if (lista && !eligiendo) perfiles.lista() }

	val usuario by koinInject<UserRepository>().currentUser.collectAsState()
	var opciones by remember { mutableStateOf<List<Perfil>?>(null) }

	DialogBase(
		visible = lista && eligiendo,
		// A hidden user can't keep watching, someone has to be chosen
		onDismissRequest = { if (opciones.orEmpty().let { todos -> todos.isEmpty() || todos.any { it.usuario.id == usuario?.id } }) perfiles.cerrar() },
		scrimColor = CasaColores.fondo,
	) {
		val activity = LocalActivity.current
		val scope = rememberCoroutineScope()
		val foco = remember { FocusRequester() }
		var cambiando by remember { mutableStateOf(false) }
		var juntos by remember { mutableStateOf(false) }
		var elegidos by remember { mutableStateOf<List<Perfil>>(emptyList()) }
		fun hacer(accion: suspend (Activity) -> String?) {
			if (cambiando || activity == null) return
			cambiando = true
			scope.launch {
				accion(activity)?.let { Toast.makeText(activity, it, Toast.LENGTH_LONG).show() }
				cambiando = false
			}
		}

		LaunchedEffect(Unit) { opciones = perfiles.lista() }
		val visibles = opciones ?: return@DialogBase
		val inicial = visibles.firstOrNull { it.usuario.id == usuario?.id } ?: visibles.firstOrNull()

		Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(34.dp)) {
			Text(if (juntos) "¿Quiénes están mirando?" else "¿Quién está mirando?", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
			LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp)) {
				items(visibles, key = { it.usuario.id }) { perfil ->
					// The dialog takes the focus when it opens, so wait for it
					if (perfil == inicial) LaunchedEffect(Unit) {
						delay(ESPERA_FOCO)
						runCatching { foco.requestFocus() }
					}
					Opcion(
						nombre = perfil.usuario.name,
						modifier = if (perfil == inicial) Modifier.focusRequester(foco) else Modifier,
						onClick = {
							if (juntos) elegidos = if (perfil in elegidos) elegidos - perfil else elegidos + perfil
							else if (perfil.usuario.id == usuario?.id) hacer { perfiles.solo(); null }
							else hacer { perfiles.cambiar(perfil, it) }
						},
					) {
						AvatarPerfil(perfil.usuario.name, perfil.imagen, ANCHO_PERFIL, 10.dp)
						if (perfil in elegidos) Marca()
					}
				}
				if (visibles.size > 1) item(key = "juntos") {
					Opcion(if (juntos) "Cancelar" else "Ver juntos", onClick = {
						juntos = !juntos
						elegidos = if (juntos) listOfNotNull(inicial) else emptyList()
					}) { Cuadro(if (juntos) R.drawable.ic_user else R.drawable.ic_users) }
				}
				if (!juntos) item(key = "agregar") {
					Opcion("Agregar perfil", onClick = { if (!cambiando && activity != null) perfiles.agregar(activity) }) { Cuadro(R.drawable.ic_add) }
				}
			}
			Box(Modifier.height(44.dp), contentAlignment = Alignment.Center) {
				if (cambiando) Text("Cambiando de perfil…", color = CasaColores.textoSuave, fontSize = 14.sp)
				else if (juntos) CasaBoton(
					if (elegidos.size < 2) "Seleccione dos o más perfiles" else "Continuar con ${elegidos.map { it.usuario.name }.enumerar()}",
					onClick = { if (elegidos.size > 1) hacer { perfiles.juntos(elegidos, it) } },
				)
			}
		}
	}
}

@Composable
private fun Marca() = Box(
	Modifier.size(ANCHO_PERFIL).clip(RoundedCornerShape(10.dp)).background(CasaColores.borde.copy(alpha = 0.3f)).border(3.dp, CasaColores.borde, RoundedCornerShape(10.dp)),
	contentAlignment = Alignment.BottomEnd,
) {
	Box(Modifier.padding(8.dp).size(28.dp).background(CasaColores.borde, CircleShape), contentAlignment = Alignment.Center) {
		Text("✓", color = Color.White, fontSize = 16.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
	}
}

@Composable
private fun Cuadro(@DrawableRes icono: Int) = Box(
	Modifier.size(ANCHO_PERFIL).clip(RoundedCornerShape(10.dp)).background(CasaColores.control),
	contentAlignment = Alignment.Center,
) {
	Icon(painterResource(icono), contentDescription = null, tint = CasaColores.textoSuave, modifier = Modifier.size(44.dp))
}

@Composable
private fun Opcion(nombre: String, modifier: Modifier = Modifier, onClick: () -> Unit, imagen: @Composable () -> Unit) {
	val interaccion = remember { MutableInteractionSource() }
	val conFoco by interaccion.collectIsFocusedAsState()
	val escala by animateFloatAsState(if (conFoco) 1.08f else 1f, tween(180), label = "Perfil")
	Column(
		modifier
			.width(ANCHO_PERFIL + 12.dp)
			.graphicsLayer {
				scaleX = escala
				scaleY = escala
			}
			.clickable(interactionSource = interaccion, indication = null, onClick = onClick),
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		Box(Modifier.border(3.dp, if (conFoco) Color.White else Color.Transparent, RoundedCornerShape(15.dp))) {
			Box(Modifier.size(ANCHO_PERFIL + 12.dp), contentAlignment = Alignment.Center) { imagen() }
		}
		Text(
			nombre,
			color = if (conFoco) Color.White else CasaColores.textoSuave,
			fontSize = 15.sp,
			fontWeight = if (conFoco) FontWeight.Bold else FontWeight.Normal,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
	}
}
