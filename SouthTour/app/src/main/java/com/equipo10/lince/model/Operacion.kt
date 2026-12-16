package com.equipo10.lince.model

/**
 * Modelos de la OPERACIÓN EN TERRENO de un servicio (EFT): pasajeros, bitácora, vuelos,
 * correos preparados e historial. Se guardan en Room, así funcionan SIN conexión.
 * Todos los datos de pasajeros son FICTICIOS (la Lince API solo entrega la cantidad de pax).
 */

/** Pasajero ficticio del servicio, con los idiomas que habla. */
data class Pasajero(
    val id: Long,
    val servicioId: Int,
    val nombre: String,
    val tipo: String,                 // "Adulto" o "Niño"
    val nacionalidad: String,
    val idiomas: List<String>
)

/** Categorías de la bitácora del servicio. */
enum class CategoriaBitacora(val etiqueta: String) {
    NOVEDAD("Novedad"),
    PASAJEROS("Pasajeros"),
    VEHICULO("Vehículo"),
    RUTA("Ruta / tráfico"),
    VUELO("Vuelo"),
    SEGURIDAD("Seguridad"),
    OTRO("Otro");

    companion object {
        fun desde(codigo: String?): CategoriaBitacora = entries.find { it.name == codigo } ?: OTRO
    }
}

/** Estado de una entrada de bitácora. */
enum class EstadoBitacora(val etiqueta: String) {
    ABIERTA("Abierta"),
    EN_SEGUIMIENTO("En seguimiento"),
    CERRADA("Cerrada");

    companion object {
        fun desde(codigo: String?): EstadoBitacora = entries.find { it.name == codigo } ?: ABIERTA
    }
}

/** Entrada de la bitácora / reporte operativo (transportista o guía). */
data class EntradaBitacora(
    val id: Long,
    val servicioId: Int,
    val fechaHora: String,            // "yyyy-MM-dd HH:mm"
    val categoria: CategoriaBitacora,
    val descripcion: String,
    val estado: EstadoBitacora,
    val evidencia: String?,           // nombre del archivo de evidencia SIMULADA
    val autor: String,
    val sincronizado: Boolean
)

/** Estado de un vuelo según la diferencia entre hora programada y estimada. */
enum class EstadoVuelo(val etiqueta: String) {
    A_TIEMPO("A tiempo"),
    RETRASADO("Retrasado"),
    ADELANTADO("Adelantado");

    companion object {
        fun desde(codigo: String?): EstadoVuelo = entries.find { it.name == codigo } ?: A_TIEMPO
    }
}

/** Datos actuales del vuelo de un traslado de aeropuerto. */
data class Vuelo(
    val numero: String,
    val horaProgramada: String,       // "HH:mm"
    val horaEstimada: String,         // "HH:mm"
    val esLlegada: Boolean            // true: el pickup es en el aeropuerto (llegada del pasajero)
) {
    val minutosRetraso: Int get() = ReglasVuelo.minutosDiferencia(horaProgramada, horaEstimada)
    val estado: EstadoVuelo get() = ReglasVuelo.estado(minutosRetraso)
}

/** Cambio de vuelo registrado (queda en el historial del servicio). */
data class CambioVuelo(
    val id: Long,
    val servicioId: Int,
    val fechaHora: String,            // cuándo se registró
    val numeroVuelo: String,
    val horaProgramada: String,
    val horaEstimada: String,
    val estado: EstadoVuelo,
    val minutosRetraso: Int,
    val nuevaHoraPickup: String?,     // pickup ajustado (solo llegadas con retraso)
    val observacion: String,
    val autor: String,
    val sincronizado: Boolean
)

/** Correo de aviso preparado (no se envía en producción: se abre la app de correo con datos ficticios). */
data class CorreoPreparado(
    val id: Long = 0,
    val servicioId: Int,
    val fechaHora: String,
    val destinatario: String,
    val asunto: String,
    val cuerpo: String
)

/** Tipo de evento del historial del servicio. */
enum class TipoEvento { ESTADO, UBICACION, BITACORA, VUELO, INCIDENCIA, CORREO }

/** Una línea del historial legible del servicio. */
data class EventoHistorial(
    val fechaHora: String,            // "yyyy-MM-dd HH:mm" (permite ordenar)
    val tipo: TipoEvento,
    val titulo: String,
    val detalle: String,
    val pendiente: Boolean = false
)

/** Resultado de validar un formulario: errores por campo (vacío = válido). */
data class Validacion(val errores: Map<String, String> = emptyMap()) {
    val valida: Boolean get() = errores.isEmpty()
}

/** Reglas del vuelo (puras, sin Android: se prueban con JUnit). */
object ReglasVuelo {

    private val formatoNumero = Regex("^[A-Z0-9]{2}\\d{1,4}$")
    private val formatoHora = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

    fun numeroValido(numero: String): Boolean = formatoNumero.matches(numero.trim().uppercase())
    fun horaValida(hora: String): Boolean = formatoHora.matches(hora.trim())

    private fun minutos(hora: String): Int = hora.substring(0, 2).toInt() * 60 + hora.substring(3, 5).toInt()

    /** Minutos entre la hora programada y la estimada (positivo = retraso). Considera el cambio de día. */
    fun minutosDiferencia(programada: String, estimada: String): Int {
        if (!horaValida(programada) || !horaValida(estimada)) return 0
        var diferencia = minutos(estimada) - minutos(programada)
        if (diferencia > 720) diferencia -= 1440
        if (diferencia < -720) diferencia += 1440
        return diferencia
    }

    fun estado(minutosRetraso: Int): EstadoVuelo = when {
        minutosRetraso > 0 -> EstadoVuelo.RETRASADO
        minutosRetraso < 0 -> EstadoVuelo.ADELANTADO
        else -> EstadoVuelo.A_TIEMPO
    }

    /** Suma minutos a una hora "HH:mm" (dando la vuelta a medianoche). */
    fun sumarMinutos(hora: String, minutosASumar: Int): String {
        val total = ((minutos(hora) + minutosASumar) % 1440 + 1440) % 1440
        return String.format(java.util.Locale.US, "%02d:%02d", total / 60, total % 60)
    }

    /**
     * Si el pasajero LLEGA en el vuelo (pickup en el aeropuerto) y el vuelo viene retrasado,
     * el pickup se corre la misma cantidad de minutos. En salidas el pickup no cambia.
     */
    fun nuevaHoraPickup(vuelo: Vuelo, horaPickup: String): String? =
        if (vuelo.esLlegada && vuelo.minutosRetraso > 0 && horaValida(horaPickup)) sumarMinutos(horaPickup, vuelo.minutosRetraso)
        else null
}
