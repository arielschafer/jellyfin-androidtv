package org.jellyfin.androidtv.casa

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

private const val LARGO_NOMBRE = 24

@Composable
fun CasaAjustes() {
	val casa = koinInject<CasaApi>()
	val catalogo = koinInject<Catalogo>()
	val scope = rememberCoroutineScope()
	val conectada by casa.conectada.collectAsState()

	var direccion by remember { mutableStateOf(casa.direccion) }
	var usuario by remember { mutableStateOf("") }
	var clave by remember { mutableStateOf("") }
	var habitacion by remember { mutableStateOf(casa.habitacion) }
	var modoLuces by remember { mutableStateOf(casa.modoLuces) }
	var nombreApp by remember { mutableStateOf(casa.nombreApp) }
	var actualizado by remember { mutableStateOf<String?>(null) }
	var modoPrevia by remember { mutableStateOf(casa.modoPrevia) }
	var inicioNuevo by remember { mutableStateOf(casa.inicioNuevo) }
	var estado by remember { mutableStateOf<String?>(null) }
	var conectando by remember { mutableStateOf(false) }

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text("JELLYFIN") },
				headingContent = { Text("Casa") },
				captionContent = {
					Text(estado ?: if (conectada) "Conectada a ${casa.direccion}" else "Conectar con un usuario de Home Assistant")
				},
			)
		}

		if (!conectada) {
			item { Campo("Dirección", direccion, { direccion = it }, KeyboardType.Uri) }
			item { Campo("Usuario", usuario, { usuario = it }, KeyboardType.Text) }
			item { Campo("Contraseña", clave, { clave = it }, KeyboardType.Password) }
			item {
				ListButton(
					headingContent = { Text(if (conectando) "Conectando…" else "Conectar") },
					enabled = !conectando && usuario.isNotBlank() && clave.isNotEmpty(),
					onClick = {
						conectando = true
						estado = null
						scope.launch {
							intentar { casa.conectar(direccion, usuario, clave) }
								.onSuccess { catalogo.olvidar() }
								.onFailure { estado = it.mensajeCasa() }
							clave = ""
							conectando = false
						}
					},
				)
			}
		} else {
			item {
				ListButton(
					headingContent = { Text("Probar conexión") },
					captionContent = { Text("Verifica la conexión con el panel de la habitación") },
					onClick = {
						scope.launch {
							estado = intentar { casa.panel() }.fold(
								{ if (it.controles.isEmpty()) "No hay un panel para esa habitación" else "Conexión correcta: ${it.nombre} ${it.temperatura}" },
								{ it.mensajeCasa() },
							)
						}
					},
				)
			}
			item { ListSection(headingContent = { Text("Habitación de este dispositivo") }) }
			items(CasaApi.HABITACIONES.entries.toList()) { (clave, nombre) ->
				ListButton(
					headingContent = { Text(nombre) },
					trailingContent = { RadioButton(checked = habitacion == clave) },
					onClick = {
						habitacion = clave
						casa.habitacion = clave
						estado = null
						scope.launch {
							estado = intentar { casa.panel() }.fold(
								{ if (it.controles.isEmpty()) "No hay un panel configurado para $nombre" else "Conexión correcta: ${it.nombre} ${it.temperatura}" },
								{ it.mensajeCasa() },
							)
						}
					},
				)
			}
		}

		item { ListSection(headingContent = { Text("Luces al iniciar la reproducción") }) }
		items(ModoLuces.entries) { modo ->
			ListButton(
				headingContent = { Text(modo.texto) },
				trailingContent = { RadioButton(checked = modoLuces == modo) },
				onClick = {
					modoLuces = modo
					casa.modoLuces = modo
				},
			)
		}

		item { ListSection(headingContent = { Text("Vista previa en video al seleccionar un título") }) }
		items(ModoPrevia.entries) { modo ->
			ListButton(
				headingContent = { Text(modo.texto) },
				trailingContent = { RadioButton(checked = modoPrevia == modo) },
				onClick = {
					modoPrevia = modo
					casa.modoPrevia = modo
				},
			)
		}

		item { ListSection(headingContent = { Text("Perfiles") }) }
		item {
			var preguntar by remember { mutableStateOf(casa.preguntarPerfil) }
			ListButton(
				headingContent = { Text("Preguntar quién está mirando") },
				captionContent = { Text("Al abrir la aplicación o después de 4 horas sin uso") },
				trailingContent = { Checkbox(checked = preguntar) },
				onClick = {
					preguntar = !preguntar
					casa.preguntarPerfil = preguntar
				},
			)
		}

		item { ListSection(headingContent = { Text("Salvapantallas") }) }
		item {
			var adelantos by remember { mutableStateOf(casa.adelantos) }
			ListButton(
				headingContent = { Text("Mostrar tráilers de series") },
				captionContent = { Text("Después de 5 minutos sin uso") },
				trailingContent = { Checkbox(checked = adelantos) },
				onClick = {
					adelantos = !adelantos
					casa.adelantos = adelantos
				},
			)
		}

		item {
			var sonido by remember { mutableStateOf(casa.adelantosConSonido) }
			ListButton(
				headingContent = { Text("Reproducir los tráilers con sonido") },
				captionContent = { Text("De 22:00 a 8:00 siempre se reproducen sin sonido") },
				trailingContent = { Checkbox(checked = sonido) },
				onClick = {
					sonido = !sonido
					casa.adelantosConSonido = sonido
				},
			)
		}

		item { ListSection(headingContent = { Text("Pantalla de inicio") }) }
		item { Campo("Nombre de la aplicación", nombreApp, { nombreApp = it.take(LARGO_NOMBRE); casa.nombreApp = nombreApp }, KeyboardType.Text) }
		item {
			var sonido by remember { mutableStateOf(casa.sonidoInicio) }
			ListButton(
				headingContent = { Text("Sonido de inicio") },
				trailingContent = { Checkbox(checked = sonido) },
				onClick = {
					sonido = !sonido
					casa.sonidoInicio = sonido
				},
			)
		}
		item {
			ListButton(
				headingContent = { Text("Actualizar catálogo") },
				captionContent = { Text(actualizado ?: "Actualiza las series y películas de todas las secciones") },
				onClick = {
					scope.launch {
						catalogo.olvidar()
						actualizado = "Catálogo actualizado"
					}
				},
			)
		}
		item {
			ListButton(
				headingContent = { Text("Usar la pantalla de inicio personalizada") },
				captionContent = { Text("Al desactivarla se muestra la pantalla original de Jellyfin") },
				trailingContent = { Checkbox(checked = inicioNuevo) },
				onClick = {
					inicioNuevo = !inicioNuevo
					casa.inicioNuevo = inicioNuevo
				},
			)
		}

		if (conectada) item {
			ListButton(
				headingContent = { Text("Desconectar") },
				onClick = { scope.launch { casa.desconectar() } },
			)
		}
	}
}

@Composable
private fun Campo(nombre: String, valor: String, onValor: (String) -> Unit, tipo: KeyboardType) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()

	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 12.dp, vertical = 4.dp),
		verticalArrangement = Arrangement.spacedBy(4.dp),
	) {
		Text(nombre, color = CasaColores.textoSuave, fontSize = 13.sp)
		BasicTextField(
			value = valor,
			onValueChange = onValor,
			singleLine = true,
			interactionSource = interactionSource,
			textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 15.sp),
			cursorBrush = SolidColor(Color.White),
			visualTransformation = if (tipo == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
			keyboardOptions = KeyboardOptions(
				autoCorrectEnabled = false,
				keyboardType = tipo,
				imeAction = ImeAction.Next,
				showKeyboardOnFocus = true,
			),
			modifier = Modifier.fillMaxWidth(),
			decorationBox = { campo ->
				Box(
					Modifier
						.border(2.dp, if (focused) Color.White else CasaColores.pista, RoundedCornerShape(10.dp))
						.padding(12.dp)
				) { campo() }
			},
		)
	}
}
