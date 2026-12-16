package com.equipo10.lince.data

import com.equipo10.lince.data.local.BitacoraEntity
import com.equipo10.lince.data.local.CambioVueloEntity
import com.equipo10.lince.data.local.CorreoEntity
import com.equipo10.lince.data.local.OperacionDao
import com.equipo10.lince.data.local.PasajeroEntity
import com.equipo10.lince.model.CambioVuelo
import com.equipo10.lince.model.CategoriaBitacora
import com.equipo10.lince.model.CorreoPreparado
import com.equipo10.lince.model.EntradaBitacora
import com.equipo10.lince.model.EstadoBitacora
import com.equipo10.lince.model.EstadoVuelo
import com.equipo10.lince.model.EventoHistorial
import com.equipo10.lince.model.Incidencia
import com.equipo10.lince.model.Pasajero
import com.equipo10.lince.model.RegistroHito
import com.equipo10.lince.model.ReglasVuelo
import com.equipo10.lince.model.Servicio
import com.equipo10.lince.model.TipoEvento
import com.equipo10.lince.model.TipoHito
import com.equipo10.lince.model.Vuelo
import com.equipo10.lince.model.ValidacionException
import com.equipo10.lince.util.ReglasOperacion

/**
 * REPOSITORY de la operación en terreno (EFT): pasajeros, bitácora, cambios de vuelo, correos e historial.
 * Es LOCAL PRIMERO: todo queda en Room y funciona sin conexión. Los registros nuevos quedan
 * "pendientes" y WorkManager los marca como sincronizados cuando vuelve internet (sincronización académica).
 */
class RepositorioOperacion(
    private val dao: OperacionDao,
    private val autor: () -> String,
    private val ahora: () -> String,                // "yyyy-MM-dd HH:mm"
    private val programarSincronizacion: () -> Unit
) {

    // ----------------------------- Pasajeros -----------------------------

    /** Pasajeros del servicio. La primera vez se generan (ficticios) y se guardan en Room. */
    suspend fun pasajeros(servicio: Servicio): List<Pasajero> {
        val guardados = dao.pasajeros(servicio.id)
        if (guardados.isNotEmpty()) return guardados.map { it.aModelo() }
        dao.guardarPasajeros(ReglasOperacion.generarPasajeros(servicio).map { it.aEntidad() })
        return dao.pasajeros(servicio.id).map { it.aModelo() }
    }

    // ----------------------------- Bitácora -----------------------------

    suspend fun bitacora(servicioId: Int): List<EntradaBitacora> = dao.bitacora(servicioId).map { it.aModelo() }

    suspend fun ultimaBitacora(limite: Int = 20): List<EntradaBitacora> = dao.ultimaBitacora(limite).map { it.aModelo() }

    /** Valida y guarda una entrada de bitácora. Lanza [ValidacionException] si faltan datos obligatorios. */
    suspend fun registrarBitacora(
        servicioId: Int,
        categoria: CategoriaBitacora?,
        descripcion: String,
        estado: EstadoBitacora,
        conEvidencia: Boolean
    ): EntradaBitacora {
        val validacion = ReglasOperacion.validarBitacora(categoria, descripcion)
        if (!validacion.valida || categoria == null) throw ValidacionException(validacion.errores)
        val fecha = ahora()
        val entidad = BitacoraEntity(
            servicioId = servicioId,
            fechaHora = fecha,
            categoria = categoria.name,
            descripcion = descripcion.trim(),
            estado = estado.name,
            evidencia = if (conEvidencia) "evidencia_${servicioId}_${fecha.filter(Char::isDigit)}.jpg" else null,
            autor = autor()
        )
        val id = dao.guardarBitacora(entidad)
        programarSincronizacion()
        return entidad.copy(id = id).aModelo()
    }

    suspend fun cambiarEstadoBitacora(id: Long, estado: EstadoBitacora) = dao.cambiarEstadoBitacora(id, estado.name)

    // ----------------------------- Vuelos -----------------------------

    suspend fun cambiosVuelo(servicioId: Int): List<CambioVuelo> = dao.cambiosVuelo(servicioId).map { it.aModelo() }

    suspend fun ultimosCambiosVuelo(limite: Int = 20): List<CambioVuelo> = dao.ultimosCambiosVuelo(limite).map { it.aModelo() }

    /** Valida y registra la nueva hora del vuelo (o su retraso). Queda en el historial del servicio. */
    suspend fun registrarCambioVuelo(
        servicio: Servicio,
        vueloAnterior: Vuelo,
        numero: String,
        horaProgramada: String,
        horaEstimada: String,
        observacion: String
    ): CambioVuelo {
        val validacion = ReglasOperacion.validarCambioVuelo(numero, horaProgramada, horaEstimada, observacion)
        if (!validacion.valida) throw ValidacionException(validacion.errores)
        val vuelo = vueloAnterior.copy(numero = numero.trim().uppercase(), horaProgramada = horaProgramada.trim(), horaEstimada = horaEstimada.trim())
        val entidad = CambioVueloEntity(
            servicioId = servicio.id,
            fechaHora = ahora(),
            numeroVuelo = vuelo.numero,
            horaProgramada = vuelo.horaProgramada,
            horaEstimada = vuelo.horaEstimada,
            estado = vuelo.estado.name,
            minutosRetraso = vuelo.minutosRetraso,
            nuevaHoraPickup = ReglasVuelo.nuevaHoraPickup(vuelo, servicio.horaPickup),
            observacion = observacion.trim(),
            autor = autor()
        )
        val id = dao.guardarCambioVuelo(entidad)
        programarSincronizacion()
        return entidad.copy(id = id).aModelo()
    }

    // ----------------------------- Correos -----------------------------

    suspend fun correos(servicioId: Int): List<CorreoPreparado> = dao.correos(servicioId).map { it.aModelo() }

    /** Deja constancia del correo preparado (aparece en el historial). */
    suspend fun registrarCorreo(correo: CorreoPreparado): CorreoPreparado {
        val id = dao.guardarCorreo(CorreoEntity(0, correo.servicioId, correo.fechaHora, correo.destinatario, correo.asunto, correo.cuerpo))
        return correo.copy(id = id)
    }

    // ----------------------------- Sincronización académica -----------------------------

    suspend fun pendientes(): Int = dao.pendientes()

    /** Lo llama WorkManager al volver internet: marca la cola local como sincronizada. */
    suspend fun marcarSincronizados(): Int = dao.sincronizarBitacora() + dao.sincronizarVuelos()

    // ----------------------------- Historial -----------------------------

    /**
     * Historial legible del servicio: estados (check-in/out), ubicación, bitácora, vuelo, incidencias
     * y correos preparados, ordenado del más reciente al más antiguo.
     */
    fun historial(
        servicio: Servicio,
        registros: List<RegistroHito>,
        incidencias: List<Incidencia>,
        bitacora: List<EntradaBitacora>,
        vuelos: List<CambioVuelo>,
        correos: List<CorreoPreparado>
    ): List<EventoHistorial> {
        val eventos = mutableListOf<EventoHistorial>()
        servicio.confirmacion?.let {
            eventos += EventoHistorial("${servicio.fecha} 00:00", TipoEvento.ESTADO, "Asignación $it", "Respuesta del recurso asignado")
        }
        registros.forEach { r ->
            val tipo = if (r.tipo == TipoHito.POSICION) TipoEvento.UBICACION else TipoEvento.ESTADO
            val titulo = when (r.tipo) {
                TipoHito.CHECK_IN -> "Check-in · ${r.resultado}"
                TipoHito.CHECK_OUT -> "Check-out · ${r.resultado}"
                TipoHito.POSICION -> "Posición reportada"
            }
            val detalle = listOfNotNull(
                r.distanciaMetros?.let { "${it.toInt()} m del punto" },
                r.radioMetros?.let { "radio $it m" },
                "GPS ±${r.precisionMetros.toInt()} m"
            ).joinToString(" · ")
            eventos += EventoHistorial("${servicio.fecha} ${r.hora}", tipo, titulo, detalle, r.pendiente)
        }
        incidencias.forEach {
            eventos += EventoHistorial(it.registradaEn, TipoEvento.INCIDENCIA, "Incidencia · ${it.tipo.etiqueta}", it.descripcion)
        }
        bitacora.forEach {
            eventos += EventoHistorial(it.fechaHora, TipoEvento.BITACORA, "Bitácora · ${it.categoria.etiqueta} (${it.estado.etiqueta})",
                it.descripcion + (it.evidencia?.let { e -> " · evidencia: $e" } ?: ""), !it.sincronizado)
        }
        vuelos.forEach {
            val detalle = "Programado ${it.horaProgramada} → estimado ${it.horaEstimada}" +
                (if (it.minutosRetraso != 0) " (${it.minutosRetraso} min)" else "") +
                (it.nuevaHoraPickup?.let { p -> " · nuevo pickup $p" } ?: "") +
                (if (it.observacion.isNotBlank()) " · ${it.observacion}" else "")
            eventos += EventoHistorial(it.fechaHora, TipoEvento.VUELO, "Vuelo ${it.numeroVuelo} · ${it.estado.etiqueta}", detalle, !it.sincronizado)
        }
        correos.forEach {
            eventos += EventoHistorial(it.fechaHora, TipoEvento.CORREO, "Correo preparado", "${it.asunto} → ${it.destinatario}")
        }
        return eventos.sortedByDescending { it.fechaHora }
    }

    // ----------------------------- Conversión entidad <-> modelo -----------------------------

    private fun PasajeroEntity.aModelo() =
        Pasajero(id, servicioId, nombre, tipo, nacionalidad, idiomas.split(",").map { it.trim() }.filter { it.isNotEmpty() })

    private fun Pasajero.aEntidad() =
        PasajeroEntity(servicioId = servicioId, nombre = nombre, tipo = tipo, nacionalidad = nacionalidad, idiomas = idiomas.joinToString(","))

    private fun BitacoraEntity.aModelo() = EntradaBitacora(
        id, servicioId, fechaHora, CategoriaBitacora.desde(categoria), descripcion, EstadoBitacora.desde(estado), evidencia, autor, sincronizado
    )

    private fun CambioVueloEntity.aModelo() = CambioVuelo(
        id, servicioId, fechaHora, numeroVuelo, horaProgramada, horaEstimada, EstadoVuelo.desde(estado),
        minutosRetraso, nuevaHoraPickup, observacion, autor, sincronizado
    )

    private fun CorreoEntity.aModelo() = CorreoPreparado(id, servicioId, fechaHora, destinatario, asunto, cuerpo)
}
