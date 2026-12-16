package com.equipo10.lince.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.equipo10.lince.data.RepositorioLince
import com.equipo10.lince.data.RepositorioOperacion
import com.equipo10.lince.data.ServiceLocator
import com.equipo10.lince.model.CambioVuelo
import com.equipo10.lince.model.CategoriaBitacora
import com.equipo10.lince.model.CorreoPreparado
import com.equipo10.lince.model.EntradaBitacora
import com.equipo10.lince.model.EstadoBitacora
import com.equipo10.lince.model.EventoHistorial
import com.equipo10.lince.model.Pasajero
import com.equipo10.lince.model.Servicio
import com.equipo10.lince.model.ValidacionException
import com.equipo10.lince.model.Vuelo
import com.equipo10.lince.util.ReglasOperacion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Estado de la operación en terreno del servicio (pasajeros, vuelo, bitácora, correo e historial). */
data class OperacionUiState(
    val cargando: Boolean = true,
    val servicio: Servicio? = null,
    val pasajeros: List<Pasajero> = emptyList(),
    val idiomasGrupo: List<String> = emptyList(),
    val esAeropuerto: Boolean = false,
    val vuelo: Vuelo? = null,
    val cambiosVuelo: List<CambioVuelo> = emptyList(),
    val bitacora: List<EntradaBitacora> = emptyList(),
    val historial: List<EventoHistorial> = emptyList(),
    val pendientesSync: Int = 0,
    val erroresBitacora: Map<String, String> = emptyMap(),
    val erroresVuelo: Map<String, String> = emptyMap(),
    val bitacoraGuardada: Boolean = false,      // la UI cierra el formulario
    val vueloGuardado: Boolean = false,
    val correoListo: CorreoPreparado? = null,   // la UI abre la app de correo y llama a correoAbierto()
    val mensaje: String? = null,
    val error: String? = null
)

/**
 * ViewModel de la operación en terreno. Las validaciones están en [ReglasOperacion] (fuera de la UI)
 * y todo se guarda en Room por medio de [RepositorioOperacion], por eso funciona sin conexión.
 */
class OperacionViewModel(
    private val repositorio: RepositorioLince = ServiceLocator.repositorio,
    private val operacion: RepositorioOperacion = ServiceLocator.operacion
) : ViewModel() {

    private val _uiState = MutableStateFlow(OperacionUiState())
    val uiState: StateFlow<OperacionUiState> = _uiState.asStateFlow()

    fun cargar(servicioId: Int) {
        viewModelScope.launch {
            repositorio.servicio(servicioId)
                .onSuccess { servicio -> recargar(servicio) }
                .onFailure { e -> _uiState.update { it.copy(cargando = false, error = e.message ?: "No se pudo cargar el servicio") } }
        }
    }

    private suspend fun recargar(servicio: Servicio) {
        try {
            val pasajeros = operacion.pasajeros(servicio)
            val cambios = operacion.cambiosVuelo(servicio.id)
            val bitacora = operacion.bitacora(servicio.id)
            val correos = operacion.correos(servicio.id)
            // Lo del backend es opcional: sin conexión el historial muestra lo local
            val registros = repositorio.registrosDelServicio(servicio.id).getOrDefault(emptyList())
            val incidencias = repositorio.incidencias(servicio.id).getOrDefault(emptyList())
            val aeropuerto = ReglasOperacion.esTrasladoAeropuerto(servicio)
            _uiState.update {
                it.copy(
                    cargando = false,
                    servicio = servicio,
                    pasajeros = pasajeros,
                    idiomasGrupo = ReglasOperacion.idiomasDelGrupo(pasajeros),
                    esAeropuerto = aeropuerto,
                    vuelo = if (aeropuerto) ReglasOperacion.vueloActual(servicio, cambios) else null,
                    cambiosVuelo = cambios,
                    bitacora = bitacora,
                    historial = operacion.historial(servicio, registros, incidencias, bitacora, cambios, correos),
                    // Bitácora/vuelos/correos sin enviar + check-in/check-out que esperan en la cola offline
                    pendientesSync = operacion.pendientes() + registros.count { r -> r.pendiente },
                    error = null
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _uiState.update { it.copy(cargando = false, error = e.message ?: "Error al leer los datos locales") }
        }
    }

    // ----------------------------- Bitácora -----------------------------

    fun registrarBitacora(categoria: CategoriaBitacora?, descripcion: String, estado: EstadoBitacora, conEvidencia: Boolean) {
        val servicio = _uiState.value.servicio ?: return
        viewModelScope.launch {
            try {
                operacion.registrarBitacora(servicio.id, categoria, descripcion, estado, conEvidencia)
                _uiState.update { it.copy(erroresBitacora = emptyMap(), bitacoraGuardada = true, mensaje = "Bitácora guardada en el teléfono") }
                recargar(servicio)
            } catch (e: ValidacionException) {
                _uiState.update { it.copy(erroresBitacora = e.errores) }
            }
        }
    }

    fun cambiarEstadoBitacora(entrada: EntradaBitacora, estado: EstadoBitacora) {
        val servicio = _uiState.value.servicio ?: return
        viewModelScope.launch {
            operacion.cambiarEstadoBitacora(entrada.id, estado)
            recargar(servicio)
        }
    }

    // ----------------------------- Vuelo -----------------------------

    fun registrarCambioVuelo(numero: String, horaProgramada: String, horaEstimada: String, observacion: String) {
        val estado = _uiState.value
        val servicio = estado.servicio ?: return
        val vuelo = estado.vuelo ?: return
        viewModelScope.launch {
            try {
                val cambio = operacion.registrarCambioVuelo(servicio, vuelo, numero, horaProgramada, horaEstimada, observacion)
                val texto = cambio.nuevaHoraPickup?.let { "Vuelo ${cambio.estado.etiqueta.lowercase()}: nuevo pickup sugerido $it" }
                    ?: "Vuelo actualizado: ${cambio.estado.etiqueta.lowercase()}"
                _uiState.update { it.copy(erroresVuelo = emptyMap(), vueloGuardado = true, mensaje = texto) }
                recargar(servicio)
            } catch (e: ValidacionException) {
                _uiState.update { it.copy(erroresVuelo = e.errores) }
            }
        }
    }

    /** Atajo "el vuelo viene con retraso": suma minutos a la hora estimada actual. */
    fun reportarRetraso(minutos: Int, motivo: String) {
        val vuelo = _uiState.value.vuelo ?: return
        val estimada = com.equipo10.lince.model.ReglasVuelo.sumarMinutos(vuelo.horaEstimada, minutos)
        registrarCambioVuelo(vuelo.numero, vuelo.horaProgramada, estimada, motivo)
    }

    fun formularioCerrado() = _uiState.update {
        it.copy(bitacoraGuardada = false, vueloGuardado = false, erroresBitacora = emptyMap(), erroresVuelo = emptyMap())
    }

    // ----------------------------- Correo -----------------------------

    /** Prepara el correo del último cambio de vuelo. */
    fun prepararCorreoVuelo() {
        val estado = _uiState.value
        val servicio = estado.servicio ?: return
        val cambio = estado.cambiosVuelo.lastOrNull()
        if (cambio == null) {
            _uiState.update { it.copy(mensaje = "Primero registra un cambio o retraso del vuelo") }
            return
        }
        _uiState.update { it.copy(correoListo = ReglasOperacion.correoCambioVuelo(servicio, cambio, com.equipo10.lince.util.Formatos.fechaHoraActual())) }
    }

    /** Prepara el correo de una entrada de bitácora (reporte operativo). */
    fun prepararCorreoBitacora(entrada: EntradaBitacora) {
        val servicio = _uiState.value.servicio ?: return
        _uiState.update { it.copy(correoListo = ReglasOperacion.correoBitacora(servicio, entrada, com.equipo10.lince.util.Formatos.fechaHoraActual())) }
    }

    /** La UI abrió la app de correo: queda registrado en el historial. */
    fun correoAbierto(abierto: Boolean) {
        val correo = _uiState.value.correoListo ?: return
        val servicio = _uiState.value.servicio ?: return
        _uiState.update { it.copy(correoListo = null) }
        if (!abierto) {
            _uiState.update { it.copy(mensaje = "No hay una app de correo instalada") }
            return
        }
        viewModelScope.launch {
            operacion.registrarCorreo(correo)
            _uiState.update { it.copy(mensaje = "Correo preparado para ${correo.destinatario}") }
            recargar(servicio)
        }
    }

    fun mensajeMostrado() = _uiState.update { it.copy(mensaje = null) }
}
