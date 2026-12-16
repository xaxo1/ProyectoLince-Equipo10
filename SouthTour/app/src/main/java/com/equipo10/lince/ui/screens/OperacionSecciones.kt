package com.equipo10.lince.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.equipo10.lince.R
import com.equipo10.lince.model.CategoriaBitacora
import com.equipo10.lince.model.CorreoPreparado
import com.equipo10.lince.model.EntradaBitacora
import com.equipo10.lince.model.EstadoBitacora
import com.equipo10.lince.model.EstadoVuelo
import com.equipo10.lince.model.EventoHistorial
import com.equipo10.lince.model.TipoEvento
import com.equipo10.lince.model.Vuelo
import com.equipo10.lince.ui.components.BannerMensaje
import com.equipo10.lince.ui.components.Etiqueta
import com.equipo10.lince.viewmodel.OperacionUiState
import com.equipo10.lince.viewmodel.OperacionViewModel

/**
 * Secciones de la OPERACIÓN EN TERRENO dentro del Detalle del servicio (EFT):
 * pasajeros e idiomas, vuelo (traslados de aeropuerto), bitácora, correo de aviso e historial.
 * [refrescar] cambia cuando el Detalle registra un hito, para recargar el historial.
 */
@Composable
fun SeccionesOperacion(
    servicioId: Int,
    refrescar: Any?,
    viewModel: OperacionViewModel = viewModel()
) {
    val estado by viewModel.uiState.collectAsStateWithLifecycle()
    val contexto = LocalContext.current

    LaunchedEffect(servicioId, refrescar) { viewModel.cargar(servicioId) }

    // El ViewModel preparó un correo: se abre la app de correo (o el menú compartir) y se deja constancia
    LaunchedEffect(estado.correoListo) {
        estado.correoListo?.let { correo -> viewModel.correoAbierto(abrirCorreo(contexto, correo)) }
    }

    if (estado.servicio == null) return

    estado.mensaje?.let { texto ->
        BannerMensaje(texto = texto, esAlerta = false)
        LaunchedEffect(texto) {
            kotlinx.coroutines.delay(4000)
            viewModel.mensajeMostrado()
        }
    }

    SeccionPasajeros(estado)
    if (estado.esAeropuerto) {
        estado.vuelo?.let { vuelo ->
            SeccionVuelo(
                estado = estado,
                vuelo = vuelo,
                onActualizar = viewModel::registrarCambioVuelo,
                onRetraso = viewModel::reportarRetraso,
                onCorreo = viewModel::prepararCorreoVuelo,
                onCerrar = viewModel::formularioCerrado
            )
        }
    }
    SeccionBitacora(
        estado = estado,
        onGuardar = viewModel::registrarBitacora,
        onCambiarEstado = viewModel::cambiarEstadoBitacora,
        onCorreo = viewModel::prepararCorreoBitacora,
        onCerrar = viewModel::formularioCerrado
    )
    SeccionHistorial(estado)
}

// ----------------------------- Pasajeros -----------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeccionPasajeros(estado: OperacionUiState) {
    val servicio = estado.servicio ?: return
    Seccion(stringResource(R.string.op_pasajeros, estado.pasajeros.size)) {
        FilaDetalle(stringResource(R.string.op_guia_asignado), servicio.guia ?: stringResource(R.string.op_sin_guia))
        servicio.transportista?.let { FilaDetalle(stringResource(R.string.transportista), it) }
        Text(stringResource(R.string.op_idiomas_grupo), color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            estado.idiomasGrupo.forEach { Etiqueta(it, MaterialTheme.colorScheme.secondary) }
        }
        HorizontalDivider()
        estado.pasajeros.forEachIndexed { i, p ->
            Column(Modifier.fillMaxWidth().testTag("pasajero-$i")) {
                Text("${i + 1}. ${p.nombre}", fontWeight = FontWeight.SemiBold)
                Text(
                    "${p.tipo} · ${p.nacionalidad} · ${p.idiomas.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text(stringResource(R.string.op_datos_ficticios), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ----------------------------- Vuelo -----------------------------

@Composable
private fun SeccionVuelo(
    estado: OperacionUiState,
    vuelo: Vuelo,
    onActualizar: (String, String, String, String) -> Unit,
    onRetraso: (Int, String) -> Unit,
    onCorreo: () -> Unit,
    onCerrar: () -> Unit
) {
    var dialogoHora by remember { mutableStateOf(false) }
    var dialogoRetraso by remember { mutableStateOf(false) }
    LaunchedEffect(estado.vueloGuardado) {
        if (estado.vueloGuardado) {
            dialogoHora = false
            dialogoRetraso = false
            onCerrar()
        }
    }

    Seccion(stringResource(R.string.op_vuelo)) {
        FilaDetalle(stringResource(R.string.op_numero_vuelo), vuelo.numero)
        Text(stringResource(if (vuelo.esLlegada) R.string.op_llegada else R.string.op_salida), color = MaterialTheme.colorScheme.onSurfaceVariant)
        FilaDetalle(stringResource(R.string.op_hora_programada), vuelo.horaProgramada)
        FilaDetalle(stringResource(R.string.op_hora_estimada), vuelo.horaEstimada)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.op_estado_vuelo), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            val color = when (vuelo.estado) {
                EstadoVuelo.RETRASADO -> MaterialTheme.colorScheme.error
                EstadoVuelo.ADELANTADO -> MaterialTheme.colorScheme.secondary
                EstadoVuelo.A_TIEMPO -> MaterialTheme.colorScheme.tertiary
            }
            Etiqueta(vuelo.estado.etiqueta + if (vuelo.minutosRetraso != 0) " (${vuelo.minutosRetraso} min)" else "", color)
        }
        estado.cambiosVuelo.lastOrNull()?.nuevaHoraPickup?.let { FilaDetalle(stringResource(R.string.op_nuevo_pickup), it) }
        Text(stringResource(R.string.op_cambios_vuelo, estado.cambiosVuelo.size), style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { dialogoHora = true }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.FlightTakeoff, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.op_actualizar_vuelo))
            }
            OutlinedButton(onClick = { dialogoRetraso = true }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.op_reportar_retraso))
            }
        }
        OutlinedButton(onClick = onCorreo, enabled = estado.cambiosVuelo.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.op_preparar_correo))
        }
    }

    if (dialogoHora) {
        var numero by remember { mutableStateOf(vuelo.numero) }
        var programada by remember { mutableStateOf(vuelo.horaProgramada) }
        var estimada by remember { mutableStateOf(vuelo.horaEstimada) }
        var observacion by remember { mutableStateOf("") }
        val errores = estado.erroresVuelo
        AlertDialog(
            onDismissRequest = { dialogoHora = false; onCerrar() },
            title = { Text(stringResource(R.string.op_actualizar_vuelo)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Campo(numero, { numero = it.uppercase() }, stringResource(R.string.op_numero_vuelo), errores["numero"])
                    Campo(programada, { programada = it }, stringResource(R.string.op_hora_programada) + " (HH:mm)", errores["programada"])
                    Campo(estimada, { estimada = it }, stringResource(R.string.op_hora_estimada) + " (HH:mm)", errores["estimada"])
                    Campo(observacion, { observacion = it }, stringResource(R.string.op_observacion), errores["observacion"])
                }
            },
            confirmButton = { TextButton(onClick = { onActualizar(numero, programada, estimada, observacion) }) { Text(stringResource(R.string.op_guardar)) } },
            dismissButton = { TextButton(onClick = { dialogoHora = false; onCerrar() }) { Text(stringResource(R.string.op_cancelar)) } }
        )
    }

    if (dialogoRetraso) {
        var minutos by remember { mutableIntStateOf(30) }
        var motivo by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { dialogoRetraso = false; onCerrar() },
            title = { Text(stringResource(R.string.op_reportar_retraso)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.op_minutos_retraso))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(15, 30, 60, 90).forEach { m ->
                            FilterChip(selected = minutos == m, onClick = { minutos = m }, label = { Text("+$m") })
                        }
                    }
                    Campo(motivo, { motivo = it }, stringResource(R.string.op_observacion), estado.erroresVuelo["observacion"])
                }
            },
            confirmButton = { TextButton(onClick = { onRetraso(minutos, motivo) }) { Text(stringResource(R.string.op_guardar)) } },
            dismissButton = { TextButton(onClick = { dialogoRetraso = false; onCerrar() }) { Text(stringResource(R.string.op_cancelar)) } }
        )
    }
}

// ----------------------------- Bitácora -----------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeccionBitacora(
    estado: OperacionUiState,
    onGuardar: (CategoriaBitacora?, String, EstadoBitacora, Boolean) -> Unit,
    onCambiarEstado: (EntradaBitacora, EstadoBitacora) -> Unit,
    onCorreo: (EntradaBitacora) -> Unit,
    onCerrar: () -> Unit
) {
    var dialogo by remember { mutableStateOf(false) }
    LaunchedEffect(estado.bitacoraGuardada) {
        if (estado.bitacoraGuardada) {
            dialogo = false
            onCerrar()
        }
    }

    Seccion(stringResource(R.string.op_bitacora, estado.bitacora.size)) {
        if (estado.bitacora.isEmpty()) Text(stringResource(R.string.op_sin_bitacora), color = MaterialTheme.colorScheme.onSurfaceVariant)
        estado.bitacora.forEachIndexed { i, entrada ->
            if (i > 0) HorizontalDivider()
            Column(Modifier.fillMaxWidth()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Etiqueta(entrada.categoria.etiqueta, MaterialTheme.colorScheme.primary)
                    Etiqueta(entrada.estado.etiqueta,
                        if (entrada.estado == EstadoBitacora.CERRADA) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary)
                    if (!entrada.sincronizado) Etiqueta(stringResource(R.string.op_pendiente), MaterialTheme.colorScheme.error)
                }
                Text(entrada.descripcion, modifier = Modifier.padding(top = 4.dp))
                Text(
                    "${entrada.fechaHora} · ${entrada.autor}" + (entrada.evidencia?.let { " · 📎 $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row {
                    if (entrada.estado != EstadoBitacora.CERRADA) {
                        TextButton(onClick = {
                            val siguiente = if (entrada.estado == EstadoBitacora.ABIERTA) EstadoBitacora.EN_SEGUIMIENTO else EstadoBitacora.CERRADA
                            onCambiarEstado(entrada, siguiente)
                        }) { Text(stringResource(R.string.op_siguiente_estado)) }
                    }
                    TextButton(onClick = { onCorreo(entrada) }) {
                        Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.op_correo))
                    }
                }
            }
        }
        OutlinedButton(onClick = { dialogo = true }, modifier = Modifier.fillMaxWidth().testTag("botonNuevaBitacora")) {
            Icon(Icons.Filled.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.op_nueva_entrada))
        }
    }

    if (dialogo) {
        var categoria by remember { mutableStateOf<CategoriaBitacora?>(null) }
        var descripcion by remember { mutableStateOf("") }
        var estadoEntrada by remember { mutableStateOf(EstadoBitacora.ABIERTA) }
        var evidencia by remember { mutableStateOf(false) }
        val errores = estado.erroresBitacora
        AlertDialog(
            onDismissRequest = { dialogo = false; onCerrar() },
            title = { Text(stringResource(R.string.op_nueva_entrada)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.op_categoria), fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CategoriaBitacora.entries.forEach { c ->
                            FilterChip(selected = categoria == c, onClick = { categoria = c }, label = { Text(c.etiqueta) })
                        }
                    }
                    errores["categoria"]?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Campo(descripcion, { descripcion = it }, stringResource(R.string.op_descripcion), errores["descripcion"], lineas = 3)
                    Text(stringResource(R.string.op_estado), fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EstadoBitacora.entries.forEach { e ->
                            FilterChip(selected = estadoEntrada == e, onClick = { estadoEntrada = e }, label = { Text(e.etiqueta) })
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().toggleable(value = evidencia, role = Role.Checkbox, onValueChange = { evidencia = it })
                    ) {
                        Checkbox(checked = evidencia, onCheckedChange = null)
                        Text(stringResource(R.string.op_evidencia))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { onGuardar(categoria, descripcion, estadoEntrada, evidencia) }) { Text(stringResource(R.string.op_guardar)) } },
            dismissButton = { TextButton(onClick = { dialogo = false; onCerrar() }) { Text(stringResource(R.string.op_cancelar)) } }
        )
    }
}

// ----------------------------- Historial -----------------------------

@Composable
private fun SeccionHistorial(estado: OperacionUiState) {
    Seccion(stringResource(R.string.op_historial)) {
        Text(
            if (estado.pendientesSync > 0) stringResource(R.string.op_pendientes_sync, estado.pendientesSync) else stringResource(R.string.op_todo_sync),
            color = if (estado.pendientesSync > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
            style = MaterialTheme.typography.bodySmall
        )
        if (estado.historial.isEmpty()) Text(stringResource(R.string.op_sin_historial), color = MaterialTheme.colorScheme.onSurfaceVariant)
        estado.historial.forEach { FilaEvento(it) }
    }
}

@Composable
private fun FilaEvento(evento: EventoHistorial) {
    val icono = when (evento.tipo) {
        TipoEvento.ESTADO -> "●"
        TipoEvento.UBICACION -> "📍"
        TipoEvento.BITACORA -> "📝"
        TipoEvento.VUELO -> "✈"
        TipoEvento.INCIDENCIA -> "⚠"
        TipoEvento.CORREO -> "✉"
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(icono)
        Column(Modifier.weight(1f)) {
            Text(evento.titulo + if (evento.pendiente) " · ⏳" else "", fontWeight = FontWeight.SemiBold)
            if (evento.detalle.isNotBlank()) Text(evento.detalle, style = MaterialTheme.typography.bodySmall)
            Text(evento.fechaHora, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ----------------------------- Utilidades -----------------------------

@Composable
private fun Campo(valor: String, onCambio: (String) -> Unit, etiqueta: String, error: String?, lineas: Int = 1) {
    OutlinedTextField(
        value = valor,
        onValueChange = onCambio,
        label = { Text(etiqueta) },
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        singleLine = lineas == 1,
        minLines = lineas,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        modifier = Modifier.fillMaxWidth()
    )
}

/** Abre la app de correo con el aviso; si no hay, ofrece el menú "compartir". Devuelve si se pudo abrir. */
private fun abrirCorreo(contexto: Context, correo: CorreoPreparado): Boolean {
    val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(correo.destinatario))
        putExtra(Intent.EXTRA_SUBJECT, correo.asunto)
        putExtra(Intent.EXTRA_TEXT, correo.cuerpo)
    }
    return try {
        contexto.startActivity(mail)
        true
    } catch (e: ActivityNotFoundException) {
        try {
            val compartir = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_EMAIL, arrayOf(correo.destinatario))
                putExtra(Intent.EXTRA_SUBJECT, correo.asunto)
                putExtra(Intent.EXTRA_TEXT, correo.cuerpo)
            }
            contexto.startActivity(Intent.createChooser(compartir, contexto.getString(R.string.op_elegir_app)))
            true
        } catch (e2: ActivityNotFoundException) {
            false
        }
    }
}
