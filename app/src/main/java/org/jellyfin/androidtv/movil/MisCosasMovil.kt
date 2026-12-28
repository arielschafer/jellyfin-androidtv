package org.jellyfin.androidtv.movil

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.casa.AvatarPerfil
import org.jellyfin.androidtv.casa.Bajada
import org.jellyfin.androidtv.casa.CasaApi
import org.jellyfin.androidtv.casa.CasaColores
import org.jellyfin.androidtv.casa.CasaException
import org.jellyfin.androidtv.casa.Catalogo
import org.jellyfin.androidtv.casa.Fila
import org.jellyfin.androidtv.casa.Perfil
import org.jellyfin.androidtv.casa.Perfiles
import org.jellyfin.androidtv.casa.Seccion
import org.jellyfin.androidtv.casa.Titulo
import org.jellyfin.androidtv.casa.bajadas
import org.jellyfin.androidtv.casa.booleano
import org.jellyfin.androidtv.casa.conCapitulos
import org.jellyfin.androidtv.casa.enumerar
import org.jellyfin.androidtv.casa.intentar
import org.jellyfin.androidtv.casa.mensajeCasa
import org.jellyfin.androidtv.casa.texto
import org.koin.compose.koinInject

private const val REFRESCO_SERVIDOR = 5_000L

internal fun Context.avisar(texto: String?) = Toast.makeText(applicationContext, texto, Toast.LENGTH_LONG).show()

@Composable
fun MisCosasPantalla(navegador: Navegador) {
	val catalogo = koinInject<Catalogo>()
	val casa = koinInject<CasaApi>()
	val usuario by koinInject<UserRepository>().currentUser.collectAsState()
	val compania = koinInject<Perfiles>().compania
	val juntos by compania.actuales.collectAsState()
	val version by catalogo.version.collectAsState()
	val conectada by casa.conectada.collectAsState()
	var filas by remember { mutableStateOf(catalogo.ultimas(Seccion.MI_CINE)) }
	var elegido by remember { mutableStateOf<Titulo?>(null) }
	LaunchedEffect(version, conectada) {
		intentar {
			catalogo.filas(Seccion.MI_CINE).collect { if (it.size >= filas.size) filas = it }
			filas = catalogo.ultimas(Seccion.MI_CINE)
		}
	}
	LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
		item(key = "perfil") {
			Column(Modifier.statusBarsPadding()) {
				Row(Modifier.fillMaxWidth().padding(end = 6.dp, top = 8.dp), horizontalArrangement = Arrangement.End) { Icono(R.drawable.ic_settings, "Ajustes") { navegador.abrir(Pantalla.Ajustes) } }
				Column(Modifier.fillMaxWidth().clickable { navegador.perfiles = true }.padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
					Avatar(76.dp)
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
						Text(usuario?.name.orEmpty(), fontSize = 20.sp, fontWeight = FontWeight.Bold)
						Icon(painterResource(R.drawable.ic_movil_abajo), "Cambiar de perfil", Modifier.size(22.dp))
					}
					if (juntos.isNotEmpty()) Text("Viendo con ${compania.nombres}", color = CasaColores.violeta, fontSize = 13.sp)
				}
				if (conectada) Acceso(R.drawable.ic_casa_nube, "Descargas del servidor", "Lo que se está agregando a la biblioteca") { navegador.abrir(Pantalla.EnServidor) }
				else Acceso(R.drawable.ic_house, "Iniciar sesión con la casa", "Para ver plataformas y agregar títulos") { navegador.abrir(Pantalla.Casa) }
			}
		}
		items(filas.filter { it.clave != "seguir" }, key = { it.clave }) { fila: Fila ->
			FilaAfiches(fila, navegador::abrir, { elegido = it }, { navegador.abrir(Pantalla.Grilla(fila.clave, fila.titulo, Seccion.MI_CINE)) }.takeIf { fila.verMas })
		}
		if (filas.isEmpty()) item(key = "cargando") { Cargando(Modifier.fillMaxWidth().height(260.dp)) }
	}
	elegido?.let { MenuTituloMovil(it, navegador) { elegido = null } }
}

@Composable
private fun Acceso(icono: Int, titulo: String, detalle: String, onClick: () -> Unit) = Row(
	Modifier.fillMaxWidth().padding(horizontal = MARGEN_MOVIL, vertical = 5.dp).clip(RoundedCornerShape(10.dp)).background(Negros.superficie).clickable(onClick = onClick).padding(14.dp),
	verticalAlignment = Alignment.CenterVertically,
	horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
	Icon(painterResource(icono), null, Modifier.size(24.dp), tint = CasaColores.violeta)
	Column(Modifier.weight(1f)) {
		Text(titulo, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
		Text(detalle, color = Negros.suave, fontSize = 12.sp)
	}
}

/**
 * What the server is downloading.
 */
@Composable
fun EnServidorPantalla(navegador: Navegador) {
	val casa = koinInject<CasaApi>()
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	var lista by remember { mutableStateOf<List<Bajada>?>(null) }
	var error by remember { mutableStateOf<String?>(null) }
	var vuelta by remember { mutableStateOf(0) }
	var elegida by remember { mutableStateOf<Bajada?>(null) }

	suspend fun pedir(paso: String, bajada: Bajada?) = casa.script("cine_descargas", buildJsonObject {
		put("paso", paso)
		if (bajada != null) {
			put("origen", bajada.origen)
			put("hash", bajada.hash)
		}
	}, timeout = 60_000).also { if (!it.booleano("ok")) throw CasaException(it.texto("mensaje") ?: "No se pudo completar la operación") }

	LaunchedEffect(vuelta) {
		while (true) {
			intentar { bajadas(pedir("lista", null)).conCapitulos() }
				.onSuccess {
					lista = it
					error = null
				}
				.onFailure { if (lista == null) error = it.mensajeCasa() }
			delay(REFRESCO_SERVIDOR)
		}
	}
	fun hacer(paso: String, bajada: Bajada, mensaje: String) {
		elegida = null
		scope.launch {
			intentar { pedir(paso, bajada) }.onSuccess { context.avisar(mensaje) }.onFailure { context.avisar(it.mensajeCasa()) }
			vuelta++
		}
	}

	Column(Modifier.fillMaxSize()) {
		Encabezado("Descargas del servidor", navegador::volver)
		val visibles = lista
		when {
			visibles == null && error == null -> Cargando()
			visibles == null -> Vacio(R.drawable.ic_error, "No se pudo cargar", error.orEmpty())
			visibles.isEmpty() -> Vacio(R.drawable.ic_casa_nube, "Nada en curso", "Los títulos que agregue a la biblioteca van a aparecer acá mientras se descargan en el servidor.")
			else -> LazyColumn(contentPadding = PaddingValues(MARGEN_MOVIL), verticalArrangement = Arrangement.spacedBy(12.dp)) {
				items(visibles, key = { it.hash }) { bajada ->
					Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Negros.superficie).clickable { elegida = bajada }.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
						AsyncImage(model = bajada.afiche, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.width(54.dp).proporcionAfiche().clip(RoundedCornerShape(5.dp)).background(Negros.control))
						Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
							Text(bajada.nombre, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
							Text(bajada.detalle, color = Negros.suave, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
							Barra(if (bajada.terminada) 1f else bajada.progreso, Modifier.fillMaxWidth(), CasaColores.amarillo)
							Text(bajada.resumen(), color = Negros.suave, fontSize = 12.sp)
						}
					}
				}
			}
		}
	}
	elegida?.let { bajada ->
		Hoja("${bajada.nombre}  ${bajada.detalle}", { elegida = null }) {
			bajada.vivo?.takeIf { bajada.espera?.let { it < 60 } == true }?.let { vivo ->
				RenglonHoja("Ver ahora", icono = R.drawable.ic_play) {
					ReproductorActivity.abrirVivo(context, vivo.url, bajada.nombre, bajada.detalle)
					elegida = null
				}
			}
			if (bajada.fallida) RenglonHoja("Buscar otra versión", icono = R.drawable.ic_search) { hacer("otra", bajada, "Buscando otra versión") }
			else if (!bajada.terminada) {
				val pausada = bajada.estado == "paused"
				RenglonHoja(if (pausada) "Reanudar" else "Pausar", icono = if (pausada) R.drawable.ic_play else R.drawable.ic_pause) { hacer(if (pausada) "seguir" else "detener", bajada, if (pausada) "Descarga reanudada" else "Descarga en pausa") }
			}
			RenglonHoja("Cancelar y eliminar", icono = R.drawable.ic_trash, color = Color(0xFFFF8A80)) { hacer("eliminar", bajada, "Descarga eliminada") }
		}
	}
}

private fun Bajada.resumen(): String {
	val porcentaje = "${(progreso * 100).toInt()}%"
	return when {
		fallida -> "Esta versión no se puede reproducir"
		terminada -> "Preparando para reproducir…"
		estado == "paused" -> "En pausa, $porcentaje"
		else -> listOfNotNull(porcentaje, minutos?.let { if (it >= 1440) "más de un día" else if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" }).joinToString("  •  ")
	}
}

@Composable
private fun Interruptor(titulo: String, detalle: String, valor: Boolean, onCambio: (Boolean) -> Unit) = Row(
	Modifier.fillMaxWidth().clickable { onCambio(!valor) }.padding(horizontal = MARGEN_MOVIL, vertical = 12.dp),
	verticalAlignment = Alignment.CenterVertically,
) {
	Column(Modifier.weight(1f).padding(end = 12.dp)) {
		Text(titulo, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
		Text(detalle, color = Negros.suave, fontSize = 13.sp, lineHeight = 17.sp)
	}
	Switch(valor, onCambio, colors = SwitchDefaults.colors(checkedTrackColor = CasaColores.borde, checkedThumbColor = Color.White, uncheckedTrackColor = Negros.control))
}

@Composable
private fun Apartado(texto: String) = Text(texto, color = CasaColores.violeta, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = MARGEN_MOVIL, top = 20.dp, bottom = 4.dp))

@Composable
fun AjustesPantalla(navegador: Navegador) {
	val descargas = koinInject<DescargasMovil>()
	val casa = koinInject<CasaApi>()
	val sesion = koinInject<SesionMovil>()
	val estado by sesion.estado.collectAsState()
	val conectada by casa.conectada.collectAsState()
	val scope = rememberCoroutineScope()
	var soloWifi by remember { mutableStateOf(descargas.soloWifi) }
	var automaticas by remember { mutableStateOf(descargas.automaticas) }
	Column(Modifier.fillMaxSize().navigationBarsPadding()) {
		Encabezado("Ajustes", navegador::volver)
		Column(Modifier.verticalScroll(rememberScrollState())) {
			Apartado("Descargas en el celular")
			Interruptor("Solo con Wi-Fi", "No usa los datos del celular para descargar", soloWifi) {
				soloWifi = it
				descargas.soloWifi = it
			}
			Interruptor("Descargas inteligentes", "Al terminar un episodio lo elimina del celular y descarga el siguiente", automaticas) {
				automaticas = it
				descargas.automaticas = it
			}
			if (estado == EstadoSesion.LISTA) {
				Apartado("Casa")
				RenglonHoja(if (conectada) "Conectada" else "Iniciar sesión", if (conectada) "Plataformas, recomendaciones y títulos nuevos" else "Para ver plataformas y agregar títulos", R.drawable.ic_house) { navegador.abrir(Pantalla.Casa) }
				if (conectada) RenglonHoja("Cerrar sesión de la casa", icono = R.drawable.ic_logout) { scope.launch { casa.desconectar() } }
				Apartado("Servidor")
				RenglonHoja(sesion.servidor?.name ?: "Jellyfin", sesion.servidor?.address, R.drawable.ic_info) {}
			}
		}
	}
}

@Composable
fun CasaMovil(navegador: Navegador) {
	val casa = koinInject<CasaApi>()
	val catalogo = koinInject<Catalogo>()
	val scope = rememberCoroutineScope()
	var direccion by remember { mutableStateOf(casa.direccion) }
	var usuario by remember { mutableStateOf("") }
	var clave by remember { mutableStateOf("") }
	var error by remember { mutableStateOf<String?>(null) }
	var entrando by remember { mutableStateOf(false) }
	fun entrar() {
		if (entrando || usuario.isBlank()) return
		entrando = true
		error = null
		scope.launch {
			intentar { casa.conectar(direccion, usuario, clave) }.onSuccess {
				catalogo.olvidar()
				catalogo.recargar(todo = true)
				navegador.volver()
			}.onFailure { error = it.mensajeCasa() }
			entrando = false
		}
	}
	Column(Modifier.fillMaxSize().imePadding()) {
		Encabezado("Conectar con la casa", navegador::volver)
		Column(Modifier.verticalScroll(rememberScrollState()).padding(MARGEN_MOVIL), verticalArrangement = Arrangement.spacedBy(14.dp)) {
			Text("Use el mismo usuario que en la tele. Se necesita una sola vez, para ver las plataformas y agregar títulos a la biblioteca.", color = Negros.suave, fontSize = 14.sp, lineHeight = 20.sp)
			Campo(direccion, { direccion = it }, "Dirección de Home Assistant", opciones = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next))
			Campo(usuario, { usuario = it }, "Usuario", opciones = KeyboardOptions(imeAction = ImeAction.Next))
			Campo(clave, { clave = it }, "Contraseña", opciones = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), acciones = KeyboardActions(onDone = { entrar() }), transformacion = PasswordVisualTransformation())
			error?.let { Text(it, color = CasaColores.amarillo, fontSize = 14.sp) }
			BotonGrande(if (entrando) "Conectando…" else "Conectar", null, principal = true, habilitado = !entrando, onClick = ::entrar)
		}
	}
}

@Composable
fun ServidorPantalla() {
	val sesion = koinInject<SesionMovil>()
	val scope = rememberCoroutineScope()
	val encontrados by sesion.encontrados.collectAsState()
	var direccion by remember { mutableStateOf("") }
	var buscando by remember { mutableStateOf(true) }
	var conectando by remember { mutableStateOf(false) }
	var error by remember { mutableStateOf<String?>(null) }
	LaunchedEffect(Unit) {
		intentar { sesion.buscarServidores() }
		buscando = false
	}
	fun conectar(cual: String) {
		if (conectando || cual.isBlank()) return
		conectando = true
		error = null
		scope.launch {
			error = sesion.conectar(cual)
			conectando = false
		}
	}
	Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
		Text("Jellyfin", color = CasaColores.violeta, fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 36.dp))
		Text("Conecte el celular al Wi-Fi de la casa para encontrar el servidor.", color = Negros.suave, fontSize = 15.sp, lineHeight = 21.sp)
		if (buscando && encontrados.isEmpty()) Cargando(Modifier.fillMaxWidth().height(90.dp))
		for (servidor in encontrados) Acceso(R.drawable.ic_tv, servidor.name, servidor.address) { conectar(servidor.address) }
		Text(if (encontrados.isEmpty() && !buscando) "No se encontró automáticamente. Escriba la dirección:" else "O escriba la dirección:", color = Negros.suave, fontSize = 14.sp)
		Campo(direccion, { direccion = it }, "Ejemplo: 192.168.1.10:8096", opciones = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), acciones = KeyboardActions(onGo = { conectar(direccion) }))
		error?.let { Text(it, color = CasaColores.amarillo, fontSize = 14.sp, lineHeight = 19.sp) }
		BotonGrande(if (conectando) "Conectando…" else "Conectar", null, principal = true, habilitado = !conectando) { conectar(direccion) }
	}
}

/**
 * Who is watching. Without [onCerrar] it is the first screen and someone has to be chosen.
 */
@Composable
fun PerfilesPantalla(onCerrar: (() -> Unit)?) {
	val sesion = koinInject<SesionMovil>()
	val perfiles = koinInject<Perfiles>()
	val usuario by koinInject<UserRepository>().currentUser.collectAsState()
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	var opciones by remember { mutableStateOf<List<Perfil>?>(null) }
	var ocupado by remember { mutableStateOf(false) }
	var juntos by remember { mutableStateOf(false) }
	var elegidos by remember { mutableStateOf<List<Perfil>>(emptyList()) }
	var pideClave by remember { mutableStateOf<Perfil?>(null) }
	var otro by remember { mutableStateOf(false) }
	LaunchedEffect(Unit) { opciones = intentar { sesion.listaPerfiles() }.getOrDefault(emptyList()) }

	fun entrar(perfil: Perfil?, nombre: String = perfil?.usuario?.name.orEmpty(), clave: String? = null) {
		if (ocupado) return
		ocupado = true
		scope.launch {
			when (sesion.entrar(perfil?.usuario, nombre, clave)) {
				SesionMovil.Ingreso.LISTO -> onCerrar?.invoke()
				SesionMovil.Ingreso.SIN_SERVIDOR -> context.avisar("Sin conexión con el servidor")
				SesionMovil.Ingreso.PIDE_CLAVE -> if (clave == null && perfil != null) pideClave = perfil else context.avisar("Usuario o contraseña incorrectos")
			}
			ocupado = false
		}
	}

	val activity = androidx.activity.compose.LocalActivity.current
	Column(
		Modifier.fillMaxSize().background(Negros.fondo).clickable(enabled = false) {}.statusBarsPadding().navigationBarsPadding(),
		horizontalAlignment = Alignment.CenterHorizontally,
	) {
		Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.End) { if (onCerrar != null) Icono(R.drawable.ic_movil_cerrar, "Cerrar", onClick = onCerrar) }
		Text(if (juntos) "¿Quiénes están mirando?" else "¿Quién está mirando?", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 30.dp))
		val lista = opciones
		if (lista == null) Cargando(Modifier.fillMaxWidth().height(200.dp)) else for (renglon in lista.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(36.dp), modifier = Modifier.padding(bottom = 24.dp)) {
			for (perfil in renglon) {
				val actual = perfil.usuario.id == usuario?.id
				val marcado = juntos && perfil in elegidos
				Column(Modifier.width(110.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = !ocupado) {
					when {
						// The current profile always takes part, what is watched is stored for it
						juntos && actual -> Unit
						juntos -> elegidos = if (marcado) elegidos - perfil else elegidos + perfil
						actual -> scope.launch {
							perfiles.solo()
							onCerrar?.invoke()
						}
						else -> entrar(perfil)
					}
				}, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
					Box {
						AvatarPerfil(perfil.usuario.name, perfil.imagen, 110.dp, 12.dp)
						if (marcado) Box(Modifier.size(110.dp).background(CasaColores.borde.copy(alpha = 0.5f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_check), null, Modifier.size(44.dp)) }
					}
					Text(perfil.usuario.name, fontSize = 15.sp, fontWeight = if (actual) FontWeight.Bold else FontWeight.Medium, color = if (actual) Color.White else Negros.suave, textAlign = TextAlign.Center)
				}
			}
		}
		if (ocupado) Cargando(Modifier.size(40.dp))
		Column(Modifier.padding(horizontal = 32.dp).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
			if (onCerrar != null && lista.orEmpty().size > 1) {
				if (juntos) BotonGrande(if (elegidos.size < 2) "Seleccione con quién mira" else "Continuar con ${elegidos.map { it.usuario.name }.enumerar()}", R.drawable.ic_users, principal = elegidos.size > 1, habilitado = elegidos.size > 1 && !ocupado) {
					if (activity != null) scope.launch {
						ocupado = true
						perfiles.juntos(elegidos, activity)?.let(context::avisar)
						ocupado = false
						onCerrar()
					}
				}
				BotonGrande(if (juntos) "Cancelar" else "Ver juntos", if (juntos) null else R.drawable.ic_users) {
					juntos = !juntos
					elegidos = if (juntos) lista.orEmpty().filter { it.usuario.id == usuario?.id } else emptyList()
				}
			}
			if (!juntos) BotonGrande("Usar otro usuario", R.drawable.ic_user_add) { otro = true }
			if (onCerrar == null) BotonGrande("Cambiar de servidor", R.drawable.ic_settings) { sesion.cambiarServidor() }
		}
	}

	val perfil = pideClave
	if (perfil != null || otro) {
		var nombre by remember { mutableStateOf(perfil?.usuario?.name.orEmpty()) }
		var clave by remember { mutableStateOf("") }
		fun cerrar() {
			pideClave = null
			otro = false
		}
		fun listo() {
			entrar(perfil, nombre, clave)
			cerrar()
		}
		Hoja(if (perfil != null) "Contraseña de ${perfil.usuario.name}" else "Iniciar sesión", ::cerrar) {
			Column(Modifier.imePadding().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
				if (perfil == null) Campo(nombre, { nombre = it }, "Usuario", opciones = KeyboardOptions(imeAction = ImeAction.Next))
				Campo(clave, { clave = it }, "Contraseña", opciones = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), acciones = KeyboardActions(onDone = { listo() }), transformacion = PasswordVisualTransformation())
				BotonGrande("Continuar", null, principal = true, onClick = ::listo)
			}
		}
	}
}
