package org.jellyfin.androidtv.movil

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.casa.CasaColores
import org.jellyfin.androidtv.casa.EstadoTitulo
import org.jellyfin.androidtv.casa.Fila
import org.jellyfin.androidtv.casa.Logo
import org.jellyfin.androidtv.casa.Titulo
import org.jellyfin.androidtv.casa.logoFila
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.TypographyDefaults

object Negros {
	val fondo = Color(0xFF000000)
	val superficie = Color(0xFF17171B)
	val control = Color(0xFF26262C)
	val linea = Color(0xFF33333B)
	val suave = Color(0xFFB4B1C0)
	val verde = Color(0xFF6FD98F)
}

val MARGEN_MOVIL = 16.dp
val ANCHO_AFICHE = 112.dp

@Composable
fun TemaMovil(content: @Composable () -> Unit) {
	MaterialTheme(
		colorScheme = darkColorScheme(
			primary = CasaColores.borde,
			onPrimary = Color.White,
			secondary = CasaColores.violeta,
			background = Negros.fondo,
			surface = Negros.superficie,
			surfaceContainerLow = Negros.superficie,
			onBackground = Color.White,
			onSurface = Color.White,
		),
	) {
		// The parts that are shared with the television use their own theme
		JellyfinTheme {
			CompositionLocalProvider(LocalContentColor provides Color.White) {
				ProvideTextStyle(TypographyDefaults.Default) { Box(Modifier.fillMaxSize().background(Negros.fondo)) { content() } }
			}
		}
	}
}

@Composable
fun BotonGrande(texto: String, @DrawableRes icono: Int?, modifier: Modifier = Modifier, principal: Boolean = false, habilitado: Boolean = true, onClick: () -> Unit) {
	val color = if (principal) Color.Black else Color.White
	Row(
		modifier
			.fillMaxWidth()
			.height(46.dp)
			.clip(RoundedCornerShape(6.dp))
			.background(if (principal) Color.White else Negros.control)
			.clickable(enabled = habilitado, onClick = onClick)
			.padding(horizontal = 14.dp),
		horizontalArrangement = Arrangement.Center,
		verticalAlignment = Alignment.CenterVertically,
	) {
		if (icono != null) Icon(painterResource(icono), null, Modifier.size(22.dp), tint = color)
		Text(texto, color = color, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = if (icono != null) 8.dp else 0.dp))
	}
}

@Composable
fun BotonIconoMovil(@DrawableRes icono: Int, texto: String, modifier: Modifier = Modifier, activo: Boolean = false, onClick: () -> Unit) = Column(
	modifier
		.clip(RoundedCornerShape(8.dp))
		.clickable(onClick = onClick)
		.padding(horizontal = 10.dp, vertical = 8.dp),
	horizontalAlignment = Alignment.CenterHorizontally,
	verticalArrangement = Arrangement.spacedBy(6.dp),
) {
	Icon(painterResource(icono), null, Modifier.size(24.dp), tint = if (activo) CasaColores.violeta else Color.White)
	Text(texto, color = Negros.suave, fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.Center)
}

@Composable
fun Icono(@DrawableRes icono: Int, descripcion: String, modifier: Modifier = Modifier, tamano: Dp = 24.dp, tint: Color = Color.White, onClick: () -> Unit) = Box(
	modifier
		.size(44.dp)
		.clip(CircleShape)
		.clickable(onClick = onClick),
	contentAlignment = Alignment.Center,
) { Icon(painterResource(icono), descripcion, Modifier.size(tamano), tint = tint) }

@Composable
fun Encabezado(titulo: String, onVolver: () -> Unit, modifier: Modifier = Modifier, acciones: @Composable RowScope.() -> Unit = {}) = Row(
	modifier
		.fillMaxWidth()
		.statusBarsPadding()
		.height(52.dp)
		.padding(horizontal = 4.dp),
	verticalAlignment = Alignment.CenterVertically,
) {
	Icono(R.drawable.ic_movil_volver, "Volver", onClick = onVolver)
	Text(titulo, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
	acciones()
}

@Composable
fun Pastilla(texto: String, elegida: Boolean, onClick: () -> Unit) = Text(
	texto,
	color = if (elegida) Color.Black else Color.White,
	fontSize = 13.sp,
	fontWeight = FontWeight.SemiBold,
	maxLines = 1,
	modifier = Modifier
		.clip(CircleShape)
		.background(if (elegida) Color.White else Color.Transparent)
		.border(1.dp, if (elegida) Color.White else Color.White.copy(alpha = 0.45f), CircleShape)
		.clickable(onClick = onClick)
		.padding(horizontal = 14.dp, vertical = 7.dp),
)

@Composable
fun Cargando(modifier: Modifier = Modifier.fillMaxSize()) = Box(modifier, contentAlignment = Alignment.Center) {
	CircularProgressIndicator(color = CasaColores.borde)
}

@Composable
fun Vacio(@DrawableRes icono: Int, titulo: String, texto: String, modifier: Modifier = Modifier.fillMaxSize(), accion: @Composable () -> Unit = {}) = Column(
	modifier.padding(horizontal = 36.dp),
	horizontalAlignment = Alignment.CenterHorizontally,
	verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
) {
	Box(Modifier.size(92.dp).background(Negros.superficie, CircleShape), contentAlignment = Alignment.Center) {
		Icon(painterResource(icono), null, Modifier.size(42.dp), tint = Negros.suave)
	}
	Text(titulo, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
	Text(texto, color = Negros.suave, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
	accion()
}

@Composable
fun Campo(
	valor: String,
	onCambio: (String) -> Unit,
	etiqueta: String,
	modifier: Modifier = Modifier,
	opciones: KeyboardOptions = KeyboardOptions.Default,
	acciones: KeyboardActions = KeyboardActions.Default,
	transformacion: VisualTransformation = VisualTransformation.None,
) = OutlinedTextField(
	value = valor,
	onValueChange = onCambio,
	label = { Text(etiqueta) },
	singleLine = true,
	keyboardOptions = opciones,
	keyboardActions = acciones,
	visualTransformation = transformacion,
	modifier = modifier.fillMaxWidth(),
	colors = OutlinedTextFieldDefaults.colors(
		focusedBorderColor = CasaColores.borde,
		focusedLabelColor = CasaColores.violeta,
		unfocusedBorderColor = Negros.linea,
		unfocusedLabelColor = Negros.suave,
		focusedTextColor = Color.White,
		unfocusedTextColor = Color.White,
		cursorColor = CasaColores.violeta,
	),
)

/**
 * A menu that opens from below.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Hoja(titulo: String?, onCerrar: () -> Unit, contenido: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
	onDismissRequest = onCerrar,
	sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
	containerColor = Negros.superficie,
	contentColor = Color.White,
) {
	ProvideTextStyle(TypographyDefaults.Default) {
		Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
			if (titulo != null) Text(titulo, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp))
			contenido()
		}
	}
}

@Composable
fun RenglonHoja(texto: String, detalle: String? = null, @DrawableRes icono: Int? = null, marcado: Boolean = false, color: Color = Color.White, onClick: () -> Unit) = Row(
	Modifier
		.fillMaxWidth()
		.clickable(onClick = onClick)
		.padding(horizontal = 20.dp, vertical = 13.dp),
	verticalAlignment = Alignment.CenterVertically,
	horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
	if (icono != null) Icon(painterResource(icono), null, Modifier.size(22.dp), tint = color)
	Column(Modifier.weight(1f)) {
		Text(texto, color = color, fontSize = 15.sp, fontWeight = if (marcado) FontWeight.Bold else FontWeight.Medium)
		if (detalle != null) Text(detalle, color = Negros.suave, fontSize = 12.sp, lineHeight = 16.sp)
	}
	if (marcado) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = CasaColores.violeta)
}

@Composable
fun Barra(progreso: Float, modifier: Modifier = Modifier, color: Color = CasaColores.borde) = Box(
	modifier.height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))
) { Box(Modifier.fillMaxWidth(progreso.coerceIn(0f, 1f)).height(3.dp).background(color)) }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AficheMovil(titulo: Titulo, modifier: Modifier = Modifier.width(ANCHO_AFICHE), vista: Boolean = false, onLargo: () -> Unit = {}, onClick: () -> Unit) = Box(
	modifier
		.clip(RoundedCornerShape(6.dp))
		.background(Negros.superficie)
		.combinedClickable(onLongClick = onLargo, onClick = onClick)
) {
	Text(titulo.nombre, color = Negros.suave, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.Center).padding(8.dp))
	AsyncImage(
		model = titulo.afiche ?: titulo.imagen,
		contentDescription = titulo.nombre,
		contentScale = ContentScale.Crop,
		modifier = Modifier.fillMaxWidth().proporcionAfiche(),
	)
	if (vista || titulo.estado != EstadoTitulo.DISPONIBLE) Box(
		Modifier.align(Alignment.TopEnd).padding(5.dp).size(24.dp).background(Color.Black.copy(alpha = 0.65f), CircleShape),
		contentAlignment = Alignment.Center,
	) {
		Icon(
			painterResource(when {
				vista -> R.drawable.ic_check
				titulo.estado == EstadoTitulo.SIN_ESTRENAR || titulo.estado == EstadoTitulo.AGENDADO -> R.drawable.ic_casa_calendario
				titulo.estado == EstadoTitulo.PEDIDO -> R.drawable.ic_time
				else -> R.drawable.ic_casa_nube
			}), null, Modifier.size(15.dp), tint = Color.White,
		)
	}
	Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
		if (titulo.puesto != null) Text(titulo.puesto.toString(), fontSize = 54.sp, lineHeight = 54.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp))
		titulo.etiqueta?.let {
			Text(it, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.fillMaxWidth().background(CasaColores.borde).padding(vertical = 3.dp))
		}
		titulo.progreso?.let { Barra(it, Modifier.fillMaxWidth(), CasaColores.amarillo) }
	}
}

@Composable
fun TituloFila(fila: Fila, onVerMas: (() -> Unit)?) = Row(
	Modifier
		.fillMaxWidth()
		.then(if (onVerMas != null) Modifier.clickable(onClick = onVerMas) else Modifier)
		.padding(horizontal = MARGEN_MOVIL, vertical = 8.dp),
	verticalAlignment = Alignment.CenterVertically,
) {
	Box(Modifier.weight(1f)) {
		Logo(logoFila(fila.clave), fila.titulo, 20.dp) { Text(fila.titulo, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
	}
	if (onVerMas != null) Text("Ver todo", color = Negros.suave, fontSize = 13.sp)
}

@Composable
fun FilaAfiches(fila: Fila, onTitulo: (Titulo) -> Unit, onLargo: (Titulo) -> Unit = {}, onVerMas: (() -> Unit)? = null) = Column(Modifier.padding(top = 10.dp)) {
	TituloFila(fila, onVerMas)
	LazyRow(contentPadding = PaddingValues(horizontal = MARGEN_MOVIL), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		items(fila.titulos, key = { it.clave }) { titulo -> AficheMovil(titulo, onLargo = { onLargo(titulo) }) { onTitulo(titulo) } }
	}
}

fun sombraAbajo(color: Color = Negros.fondo) = Brush.verticalGradient(0f to Color.Transparent, 0.55f to color.copy(alpha = 0.35f), 1f to color)
