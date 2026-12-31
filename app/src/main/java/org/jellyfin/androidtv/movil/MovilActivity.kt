package org.jellyfin.androidtv.movil

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import org.jellyfin.androidtv.casa.Portada
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Image
import android.media.AudioManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import java.util.UUID
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.casa.CasaColores
import org.jellyfin.androidtv.casa.Seccion
import org.jellyfin.androidtv.casa.TipoTitulo
import org.jellyfin.androidtv.casa.Titulo
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.android.ext.android.inject
import org.koin.compose.koinInject

enum class Solapa(val texto: String, val icono: Int) {
	INICIO("Inicio", R.drawable.ic_movil_inicio),
	BUSCAR("Buscar", R.drawable.ic_search),
	DESCARGAS("Descargas", R.drawable.ic_movil_descargar),
	MIS_COSAS("Mi Jellyfin", R.drawable.ic_user),
}

sealed interface Pantalla {
	val clave: String

	data class Detalle(val tipo: TipoTitulo, val tmdb: Int?, val item: UUID?) : Pantalla {
		override val clave get() = "detalle-$tipo-$tmdb-$item"
	}

	data class Grilla(val fila: String, val nombre: String, val seccion: Seccion) : Pantalla {
		override val clave get() = "grilla-$fila-$seccion"
	}

	data class Plataforma(val fila: String, val nombre: String, val seccion: Seccion) : Pantalla {
		override val clave get() = "plataforma-$fila-$seccion"
	}

	data class Coleccion(val item: UUID, val nombre: String) : Pantalla {
		override val clave get() = "coleccion-$item"
	}

	data object EnServidor : Pantalla {
		override val clave = "servidor"
	}

	data object Ajustes : Pantalla {
		override val clave = "ajustes"
	}

	data object Casa : Pantalla {
		override val clave = "casa"
	}

	data object Gustos : Pantalla {
		override val clave = "gustos"
	}
}

class Navegador {
	val pila = mutableStateListOf<Pantalla>()
	var solapa by mutableStateOf(Solapa.INICIO)
	var perfiles by mutableStateOf(false)

	fun abrir(pantalla: Pantalla) {
		if (pila.lastOrNull() != pantalla) pila += pantalla
	}

	fun volver() {
		pila.removeLastOrNull()
	}

	fun ir(nueva: Solapa) {
		pila.clear()
		solapa = nueva
	}

	fun abrir(titulo: Titulo) {
		val item = titulo.item
		when {
			item?.type == BaseItemKind.EPISODE -> abrir(Pantalla.Detalle(TipoTitulo.SERIE, null, item.seriesId))
			titulo.tipo != null -> abrir(Pantalla.Detalle(titulo.tipo, titulo.tmdb, item?.id))
			item != null -> abrir(Pantalla.Coleccion(item.id, titulo.nombre))
		}
	}
}

class MovilActivity : ComponentActivity() {
	companion object {
		const val DESCARGAS = "descargas"
	}

	private val imagenes by inject<ImageLoader>()
	private val descargas by inject<DescargasMovil>()
	private val tele by inject<Transmision>()
	private val navegador = Navegador()
	private val permiso = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
		SingletonImageLoader.setSafe { imagenes }
		abrirDescargas(intent)
		tele.iniciar()
		val conIntro = savedInstanceState == null && !intent.getBooleanExtra(DESCARGAS, false)
		setContent {
			TemaMovil {
				var intro by remember { mutableStateOf(conIntro) }
				Box(Modifier.fillMaxSize()) {
					Raiz(navegador)
					// A tap skips it
					if (intro) Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) { intro = false }) {
						Portada(conSonido = getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL) { intro = false }
					}
				}
			}
		}
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		abrirDescargas(intent)
	}

	private fun abrirDescargas(intent: Intent) {
		if (intent.getBooleanExtra(DESCARGAS, false)) navegador.ir(Solapa.DESCARGAS)
	}

	override fun onStart() {
		super.onStart()
		descargas.continuar()
	}

	/**
	 * Only needed to show the progress of the downloads, so it is asked with the first one.
	 */
	fun pedirPermiso() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) permiso.launch(Manifest.permission.POST_NOTIFICATIONS)
	}
}

@Composable
private fun Raiz(navegador: Navegador) {
	val sesion = koinInject<SesionMovil>()
	val estado by sesion.estado.collectAsState()
	val perfil by sesion.perfil.collectAsState()

	Crossfade(estado, label = "Estado") { actual ->
		when (actual) {
			EstadoSesion.CARGANDO -> Bienvenida()
			EstadoSesion.SIN_SERVIDOR -> ServidorPantalla()
			EstadoSesion.SIN_PERFIL -> PerfilesPantalla(onCerrar = null)
			EstadoSesion.SIN_CONEXION -> SinConexion(navegador)
			EstadoSesion.LISTA -> key(perfil) { Principal(navegador) }
		}
	}
}

@Composable
private fun Bienvenida() = Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically)) {
	Image(painterResource(R.drawable.app_logo_casa), null, Modifier.size(150.dp))
	Cargando(Modifier.size(40.dp))
}

/**
 * Away from the server only what is stored in the phone can be watched.
 */
@Composable
private fun SinConexion(navegador: Navegador) {
	LaunchedEffect(Unit) { navegador.pila.clear() }
	if (navegador.pila.lastOrNull() == Pantalla.Ajustes) {
		BackHandler { navegador.volver() }
		AjustesPantalla(navegador)
	} else DescargasPantalla(navegador, sinConexion = true)
}

@Composable
private fun Principal(navegador: Navegador) {
	val estados = rememberSaveableStateHolder()
	val actual = navegador.pila.lastOrNull()
	BackHandler(enabled = navegador.perfiles || actual != null || navegador.solapa != Solapa.INICIO) {
		when {
			navegador.perfiles -> navegador.perfiles = false
			actual != null -> navegador.volver()
			else -> navegador.solapa = Solapa.INICIO
		}
	}
	Box(Modifier.fillMaxSize()) {
		Column(Modifier.fillMaxSize()) {
			Box(Modifier.weight(1f).fillMaxWidth()) {
				estados.SaveableStateProvider(actual?.clave ?: navegador.solapa.name) {
					when (actual) {
						null -> when (navegador.solapa) {
							Solapa.INICIO -> InicioPantalla(navegador)
							Solapa.BUSCAR -> BuscarMovil(navegador)
							Solapa.DESCARGAS -> DescargasPantalla(navegador, sinConexion = false)
							Solapa.MIS_COSAS -> MisCosasPantalla(navegador)
						}
						is Pantalla.Detalle -> DetalleMovil(navegador, actual)
						is Pantalla.Grilla -> GrillaMovil(navegador, actual)
						is Pantalla.Plataforma -> PlataformaMovil(navegador, actual)
						is Pantalla.Coleccion -> ColeccionMovil(navegador, actual)
						Pantalla.EnServidor -> EnServidorPantalla(navegador)
						Pantalla.Ajustes -> AjustesPantalla(navegador)
						Pantalla.Casa -> CasaMovil(navegador)
						Pantalla.Gustos -> GustosMovil(navegador)
					}
				}
			}
			BarraTele()
			Solapas(navegador)
		}
		// The content goes below the clock
		Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent))).windowInsetsTopHeight(WindowInsets.statusBars))
		if (navegador.perfiles) PerfilesPantalla(onCerrar = { navegador.perfiles = false })
	}
}

@Composable
private fun Solapas(navegador: Navegador) {
	val estados by koinInject<DescargasMovil>().estados.collectAsState()
	val bajando = estados.values.any { it.paso == Paso.DESCARGANDO }
	Row(Modifier.fillMaxWidth().background(Color(0xFF0C0C0F)).navigationBarsPadding().height(58.dp)) {
		for (solapa in Solapa.entries) {
			val elegida = solapa == navegador.solapa
			Column(
				Modifier.weight(1f).fillMaxSize().clickable { navegador.ir(solapa) },
				horizontalAlignment = Alignment.CenterHorizontally,
				verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
			) {
				val color = if (elegida) Color.White else Color(0xFF8D8A99)
				Box {
					Icon(painterResource(solapa.icono), null, Modifier.size(23.dp), tint = color)
					if (solapa == Solapa.DESCARGAS && bajando) Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(CasaColores.borde, CircleShape))
				}
				Text(solapa.texto, color = color, fontSize = 11.sp, fontWeight = if (elegida) FontWeight.Bold else FontWeight.Medium)
			}
		}
	}
}
