package com.equipo10.lince.util

import com.equipo10.lince.model.CambioVuelo
import com.equipo10.lince.model.CategoriaBitacora
import com.equipo10.lince.model.CorreoPreparado
import com.equipo10.lince.model.EntradaBitacora
import com.equipo10.lince.model.Pasajero
import com.equipo10.lince.model.ReglasVuelo
import com.equipo10.lince.model.Servicio
import com.equipo10.lince.model.TipoServicio
import com.equipo10.lince.model.Validacion
import com.equipo10.lince.model.Vuelo
import kotlin.random.Random

/**
 * Reglas de negocio de la operación en terreno, SEPARADAS de la UI (se prueban con JUnit):
 * validación de formularios, traslados de aeropuerto, pasajeros ficticios y armado del correo de aviso.
 */
object ReglasOperacion {

    const val DESCRIPCION_MINIMA = 10
    const val DESCRIPCION_MAXIMA = 500
    const val OBSERVACION_MINIMA = 5
    const val MOTIVO_MINIMO = 5

    /** Destinatario ficticio (no se hacen envíos productivos). */
    const val CORREO_COORDINACION = "coordinacion@lince-demo.cl"

    // ----------------------------- Validaciones -----------------------------

    fun validarBitacora(categoria: CategoriaBitacora?, descripcion: String): Validacion {
        val errores = mutableMapOf<String, String>()
        if (categoria == null) errores["categoria"] = "Elige una categoría"
        val texto = descripcion.trim()
        when {
            texto.isEmpty() -> errores["descripcion"] = "La descripción es obligatoria"
            texto.length < DESCRIPCION_MINIMA -> errores["descripcion"] = "Describe con al menos $DESCRIPCION_MINIMA caracteres"
            texto.length > DESCRIPCION_MAXIMA -> errores["descripcion"] = "Máximo $DESCRIPCION_MAXIMA caracteres"
        }
        return Validacion(errores)
    }

    fun validarCambioVuelo(numero: String, horaProgramada: String, horaEstimada: String, observacion: String): Validacion {
        val errores = mutableMapOf<String, String>()
        if (!ReglasVuelo.numeroValido(numero)) errores["numero"] = "N° de vuelo inválido (ej. LA123)"
        if (!ReglasVuelo.horaValida(horaProgramada)) errores["programada"] = "Hora inválida (HH:mm)"
        if (!ReglasVuelo.horaValida(horaEstimada)) errores["estimada"] = "Hora inválida (HH:mm)"
        // Un retraso o adelanto debe explicarse (queda en el historial y en el correo)
        val cambia = errores.isEmpty() && ReglasVuelo.minutosDiferencia(horaProgramada, horaEstimada) != 0
        if (cambia && observacion.trim().length < OBSERVACION_MINIMA) {
            errores["observacion"] = "Indica el motivo del cambio (mín. $OBSERVACION_MINIMA caracteres)"
        }
        return Validacion(errores)
    }

    /** Rechazar una asignación exige un motivo. */
    fun validarMotivoRechazo(motivo: String?): Validacion =
        if ((motivo?.trim()?.length ?: 0) < MOTIVO_MINIMO) Validacion(mapOf("motivo" to "Indica el motivo del rechazo (mín. $MOTIVO_MINIMO caracteres)"))
        else Validacion()

    // ----------------------------- Aeropuerto -----------------------------

    private fun esAeropuerto(lugar: String) =
        lugar.contains("aeropuerto", ignoreCase = true) || lugar.contains("airport", ignoreCase = true)

    fun esTrasladoAeropuerto(servicio: Servicio): Boolean =
        servicio.tipo == TipoServicio.TRANSFER && (esAeropuerto(servicio.puntoPickup) || esAeropuerto(servicio.dropOff))

    /**
     * Vuelo FICTICIO inicial del traslado (la Lince API no trae vuelos):
     * llegada → el vuelo aterriza a la hora del pickup; salida → despega 3 horas después del pickup.
     */
    fun vueloInicial(servicio: Servicio): Vuelo {
        val llegada = esAeropuerto(servicio.puntoPickup)
        val hora = if (ReglasVuelo.horaValida(servicio.horaPickup)) servicio.horaPickup else "12:00"
        val programada = if (llegada) hora else ReglasVuelo.sumarMinutos(hora, 180)
        return Vuelo(numero = "LA" + (100 + servicio.id % 900), horaProgramada = programada, horaEstimada = programada, esLlegada = llegada)
    }

    /** Vuelo vigente: el último cambio registrado o, si no hay, el inicial. */
    fun vueloActual(servicio: Servicio, cambios: List<CambioVuelo>): Vuelo {
        val inicial = vueloInicial(servicio)
        val ultimo = cambios.maxByOrNull { it.id } ?: return inicial
        return inicial.copy(numero = ultimo.numeroVuelo, horaProgramada = ultimo.horaProgramada, horaEstimada = ultimo.horaEstimada)
    }

    // ----------------------------- Pasajeros ficticios -----------------------------

    /** Personas FICTICIAS: nombre, nacionalidad e idioma nativo coherentes entre sí. */
    private data class PersonaFicticia(val nombre: String, val nacionalidad: String, val idioma: String)

    private val personas = listOf(
        PersonaFicticia("Emma Smith", "Estados Unidos", "Inglés"),
        PersonaFicticia("John Miller", "Reino Unido", "Inglés"),
        PersonaFicticia("Ana Torres", "Chile", "Español"),
        PersonaFicticia("Pedro Alves", "Brasil", "Portugués"),
        PersonaFicticia("Marie Dubois", "Francia", "Francés"),
        PersonaFicticia("Hans Becker", "Alemania", "Alemán"),
        PersonaFicticia("Giulia Rossi", "Italia", "Italiano"),
        PersonaFicticia("Yuki Tanaka", "Japón", "Japonés"),
        PersonaFicticia("Olivia Brown", "Canadá", "Inglés"),
        PersonaFicticia("Lucas Martin", "Francia", "Francés"),
        PersonaFicticia("Sofía Díaz", "Argentina", "Español"),
        PersonaFicticia("Clara Weber", "Alemania", "Alemán"),
        PersonaFicticia("Noah Wilson", "Australia", "Inglés"),
        PersonaFicticia("Inés Navarro", "España", "Español"),
        PersonaFicticia("Mateo Fuentes", "Chile", "Español"),
        PersonaFicticia("Beatriz Lima", "Portugal", "Portugués")
    )

    /**
     * Genera los pasajeros FICTICIOS del servicio de forma determinista (mismo servicio = mismos pasajeros).
     * El titular habla el idioma requerido por la reserva; algunos hablan además inglés o español.
     */
    fun generarPasajeros(servicio: Servicio): List<Pasajero> {
        val total = servicio.pasajeros.coerceIn(1, 12)
        val azar = Random(servicio.id)
        val requerido = servicio.idiomaRequerido?.trim()?.takeIf { it.isNotEmpty() }
        // El titular: alguien cuyo idioma nativo es el requerido (si existe en la lista)
        val candidatos = requerido?.let { r -> personas.filter { it.idioma.equals(r, ignoreCase = true) } }.orEmpty()
        val titular = if (candidatos.isNotEmpty()) candidatos[azar.nextInt(candidatos.size)] else personas[azar.nextInt(personas.size)]
        val resto = personas.filter { it != titular }.shuffled(azar)
        val grupo = (listOf(titular) + resto).take(total)
        return grupo.mapIndexed { i, persona ->
            val habla = buildList {
                add(persona.idioma)
                if (i == 0 && requerido != null && !requerido.equals(persona.idioma, ignoreCase = true)) add(requerido)
                val segundo = if (azar.nextBoolean()) "Inglés" else "Español"
                if (azar.nextInt(3) == 0 && none { it.equals(segundo, ignoreCase = true) }) add(segundo)
            }
            Pasajero(
                id = 0,
                servicioId = servicio.id,
                nombre = persona.nombre,
                tipo = if (i > 0 && i == total - 1 && total > 2) "Niño" else "Adulto",
                nacionalidad = persona.nacionalidad,
                idiomas = habla
            )
        }
    }

    /** Idiomas distintos del grupo (para mostrarlos de un vistazo). */
    fun idiomasDelGrupo(pasajeros: List<Pasajero>): List<String> = pasajeros.flatMap { it.idiomas }.distinct()

    // ----------------------------- Correo de aviso -----------------------------

    fun correoCambioVuelo(servicio: Servicio, cambio: CambioVuelo, fechaHora: String): CorreoPreparado {
        val cuerpo = buildString {
            appendLine("Aviso académico — Proyecto Lince (datos ficticios)")
            appendLine()
            appendLine("Servicio: ${servicio.codigo} · ${servicio.tipo.etiqueta} · ${servicio.fecha}")
            appendLine("Pickup: ${servicio.puntoPickup} a las ${servicio.horaPickup} → ${servicio.dropOff}")
            appendLine("Vuelo: ${cambio.numeroVuelo}")
            appendLine("Hora programada: ${cambio.horaProgramada} · Hora estimada: ${cambio.horaEstimada}")
            appendLine("Estado: ${cambio.estado.etiqueta}" + if (cambio.minutosRetraso != 0) " (${cambio.minutosRetraso} min)" else "")
            cambio.nuevaHoraPickup?.let { appendLine("Nuevo pickup sugerido: $it") }
            appendLine("Motivo: ${cambio.observacion.ifBlank { "—" }}")
            appendLine("Registrado por: ${cambio.autor} el ${cambio.fechaHora}")
        }
        return CorreoPreparado(
            servicioId = servicio.id,
            fechaHora = fechaHora,
            destinatario = CORREO_COORDINACION,
            asunto = "[Lince] Vuelo ${cambio.numeroVuelo} ${cambio.estado.etiqueta.lowercase()} · ${servicio.codigo}",
            cuerpo = cuerpo.trimEnd()
        )
    }

    fun correoBitacora(servicio: Servicio, entrada: EntradaBitacora, fechaHora: String): CorreoPreparado {
        val cuerpo = buildString {
            appendLine("Reporte operativo — Proyecto Lince (datos ficticios)")
            appendLine()
            appendLine("Servicio: ${servicio.codigo} · ${servicio.tipo.etiqueta} · ${servicio.fecha} ${servicio.horaPickup}")
            appendLine("Categoría: ${entrada.categoria.etiqueta} · Estado: ${entrada.estado.etiqueta}")
            appendLine("Descripción: ${entrada.descripcion}")
            entrada.evidencia?.let { appendLine("Evidencia (simulada): $it") }
            appendLine("Registrado por: ${entrada.autor} el ${entrada.fechaHora}")
        }
        return CorreoPreparado(
            servicioId = servicio.id,
            fechaHora = fechaHora,
            destinatario = CORREO_COORDINACION,
            asunto = "[Lince] Bitácora ${entrada.categoria.etiqueta} · ${servicio.codigo}",
            cuerpo = cuerpo.trimEnd()
        )
    }
}
