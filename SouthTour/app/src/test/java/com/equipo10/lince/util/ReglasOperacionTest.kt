package com.equipo10.lince.util

import com.equipo10.lince.Datos
import com.equipo10.lince.model.CambioVuelo
import com.equipo10.lince.model.CategoriaBitacora
import com.equipo10.lince.model.EntradaBitacora
import com.equipo10.lince.model.EstadoBitacora
import com.equipo10.lince.model.EstadoVuelo
import com.equipo10.lince.model.ReglasVuelo
import com.equipo10.lince.model.TipoServicio
import com.equipo10.lince.model.Vuelo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reglas críticas de la operación en terreno: campos obligatorios, vuelo/retraso, pasajeros y correo. */
class ReglasOperacionTest {

    // ----------------------------- Bitácora: campos obligatorios -----------------------------

    @Test
    fun `bitacora sin categoria ni descripcion es invalida`() {
        val v = ReglasOperacion.validarBitacora(null, "   ")
        assertFalse(v.valida)
        assertEquals("Elige una categoría", v.errores["categoria"])
        assertEquals("La descripción es obligatoria", v.errores["descripcion"])
    }

    @Test
    fun `bitacora con descripcion corta o demasiado larga es invalida`() {
        assertTrue(ReglasOperacion.validarBitacora(CategoriaBitacora.RUTA, "corta").errores["descripcion"]!!.contains("al menos 10"))
        assertTrue(ReglasOperacion.validarBitacora(CategoriaBitacora.RUTA, "x".repeat(501)).errores["descripcion"]!!.contains("Máximo"))
    }

    @Test
    fun `bitacora completa es valida`() {
        assertTrue(ReglasOperacion.validarBitacora(CategoriaBitacora.VEHICULO, "Pinchazo en ruta, se cambió el neumático").valida)
    }

    // ----------------------------- Vuelo: validación -----------------------------

    @Test
    fun `cambio de vuelo con numero y horas invalidas`() {
        val v = ReglasOperacion.validarCambioVuelo("vuelo1", "25:00", "9:5", "")
        assertEquals(setOf("numero", "programada", "estimada"), v.errores.keys)
    }

    @Test
    fun `un retraso exige motivo`() {
        val sinMotivo = ReglasOperacion.validarCambioVuelo("LA123", "10:00", "10:45", "no")
        assertTrue(sinMotivo.errores.containsKey("observacion"))
        assertTrue(ReglasOperacion.validarCambioVuelo("la123", "10:00", "10:45", "Clima en origen").valida)
        // Sin cambio de hora no se pide motivo
        assertTrue(ReglasOperacion.validarCambioVuelo("H21234", "10:00", "10:00", "").valida)
    }

    @Test
    fun `rechazar exige motivo`() {
        assertFalse(ReglasOperacion.validarMotivoRechazo(null).valida)
        assertFalse(ReglasOperacion.validarMotivoRechazo(" no ").valida)
        assertTrue(ReglasOperacion.validarMotivoRechazo("Sin vehículo disponible").valida)
    }

    // ----------------------------- Vuelo: reglas de retraso -----------------------------

    @Test
    fun `diferencia de minutos y estado del vuelo`() {
        assertEquals(45, ReglasVuelo.minutosDiferencia("10:00", "10:45"))
        assertEquals(-20, ReglasVuelo.minutosDiferencia("10:00", "09:40"))
        assertEquals(30, ReglasVuelo.minutosDiferencia("23:50", "00:20"))      // cruza la medianoche
        assertEquals(-30, ReglasVuelo.minutosDiferencia("00:10", "23:40"))
        assertEquals(0, ReglasVuelo.minutosDiferencia("xx", "10:00"))
        assertEquals(EstadoVuelo.RETRASADO, ReglasVuelo.estado(5))
        assertEquals(EstadoVuelo.ADELANTADO, ReglasVuelo.estado(-5))
        assertEquals(EstadoVuelo.A_TIEMPO, ReglasVuelo.estado(0))
    }

    @Test
    fun `sumar minutos da la vuelta a medianoche`() {
        assertEquals("01:15", ReglasVuelo.sumarMinutos("23:45", 90))
        assertEquals("23:30", ReglasVuelo.sumarMinutos("00:30", -60))
    }

    @Test
    fun `llegada retrasada corre el pickup y la salida no`() {
        val llegada = Vuelo("LA100", "10:00", "10:40", esLlegada = true)
        assertEquals("10:40", ReglasVuelo.nuevaHoraPickup(llegada, "10:00"))
        assertNull(ReglasVuelo.nuevaHoraPickup(llegada.copy(esLlegada = false), "10:00"))
        assertNull(ReglasVuelo.nuevaHoraPickup(llegada.copy(horaEstimada = "09:50"), "10:00"))
        assertEquals(EstadoVuelo.RETRASADO, llegada.estado)
    }

    // ----------------------------- Aeropuerto -----------------------------

    @Test
    fun `detecta traslados de aeropuerto`() {
        val salida = Datos.servicio()                               // Hotel → Aeropuerto
        assertTrue(ReglasOperacion.esTrasladoAeropuerto(salida))
        assertFalse(ReglasOperacion.esTrasladoAeropuerto(salida.copy(dropOff = "Viña del Mar")))
        assertFalse(ReglasOperacion.esTrasladoAeropuerto(salida.copy(tipo = TipoServicio.GUIDED_SERVICE)))
        assertTrue(ReglasOperacion.esTrasladoAeropuerto(salida.copy(puntoPickup = "SCL Airport", dropOff = "Hotel")))
    }

    @Test
    fun `vuelo inicial de llegada y de salida`() {
        val salida = ReglasOperacion.vueloInicial(Datos.servicio(id = 3129, hora = "18:15"))
        assertFalse(salida.esLlegada)
        assertEquals("21:15", salida.horaProgramada)                 // despega 3 h después del pickup
        assertEquals("LA" + (100 + 3129 % 900), salida.numero)
        val llegada = ReglasOperacion.vueloInicial(Datos.servicio(hora = "08:00").copy(puntoPickup = "Aeropuerto SCL", dropOff = "Hotel"))
        assertTrue(llegada.esLlegada)
        assertEquals("08:00", llegada.horaProgramada)
        // Hora de pickup inválida: se asume 12:00 y la salida queda 3 h después
        assertEquals("15:00", ReglasOperacion.vueloInicial(Datos.servicio(hora = "--")).horaProgramada)
    }

    @Test
    fun `vuelo actual usa el ultimo cambio`() {
        val servicio = Datos.servicio()
        assertEquals(ReglasOperacion.vueloInicial(servicio), ReglasOperacion.vueloActual(servicio, emptyList()))
        val cambios = listOf(cambio(1, "21:15"), cambio(2, "22:00"))
        val actual = ReglasOperacion.vueloActual(servicio, cambios)
        assertEquals("22:00", actual.horaEstimada)
        assertEquals(45, actual.minutosRetraso)
    }

    // ----------------------------- Pasajeros ficticios -----------------------------

    @Test
    fun `pasajeros son deterministas y hablan el idioma requerido`() {
        val servicio = Datos.servicio(pasajeros = 4).copy(idiomaRequerido = "inglés")
        val a = ReglasOperacion.generarPasajeros(servicio)
        val b = ReglasOperacion.generarPasajeros(servicio)
        assertEquals(a, b)
        assertEquals(4, a.size)
        assertEquals("Inglés", a.first().idiomas.first())
        assertTrue(a.first().nacionalidad in setOf("Estados Unidos", "Reino Unido", "Canadá", "Australia"))
        assertEquals(4, a.map { it.nombre }.distinct().size)          // sin nombres repetidos
        assertEquals("Niño", a.last().tipo)
        assertTrue(a.all { it.idiomas.isNotEmpty() && it.servicioId == servicio.id })
        assertTrue(ReglasOperacion.idiomasDelGrupo(a).contains("Inglés"))
    }

    @Test
    fun `cantidad de pasajeros se limita entre 1 y 12`() {
        assertEquals(1, ReglasOperacion.generarPasajeros(Datos.servicio(pasajeros = 0)).size)
        assertEquals(12, ReglasOperacion.generarPasajeros(Datos.servicio(pasajeros = 40)).size)
        val otroIdioma = ReglasOperacion.generarPasajeros(Datos.servicio(pasajeros = 1).copy(idiomaRequerido = "Klingon"))
        // Idioma sin hablante nativo en la lista: el titular lo habla como segundo idioma
        assertEquals("Klingon", otroIdioma.first().idiomas[1])
        assertEquals("Adulto", otroIdioma.first().tipo)
        assertTrue(ReglasOperacion.generarPasajeros(Datos.servicio(pasajeros = 3)).all { it.idiomas.isNotEmpty() })
    }

    // ----------------------------- Correo de aviso -----------------------------

    @Test
    fun `correo del cambio de vuelo con destinatario ficticio`() {
        val c = cambio(1, "22:00").copy(estado = EstadoVuelo.RETRASADO, minutosRetraso = 45, nuevaHoraPickup = "19:00", observacion = "Clima")
        val correo = ReglasOperacion.correoCambioVuelo(Datos.servicio(), c, "2026-12-16 10:00")
        assertEquals(ReglasOperacion.CORREO_COORDINACION, correo.destinatario)
        assertTrue(correo.asunto.contains("retrasado"))
        assertTrue(correo.cuerpo.contains("Hora estimada: 22:00"))
        assertTrue(correo.cuerpo.contains("(45 min)"))
        assertTrue(correo.cuerpo.contains("Nuevo pickup sugerido: 19:00"))
        val sinCambio = ReglasOperacion.correoCambioVuelo(Datos.servicio(), c.copy(minutosRetraso = 0, nuevaHoraPickup = null, observacion = ""), "x")
        assertFalse(sinCambio.cuerpo.contains("min)"))
        assertTrue(sinCambio.cuerpo.contains("Motivo: —"))
    }

    @Test
    fun `correo del reporte de bitacora`() {
        val entrada = EntradaBitacora(1, 3129, "2026-12-16 09:00", CategoriaBitacora.SEGURIDAD, "Pasajero olvidó su mochila",
            EstadoBitacora.ABIERTA, "evidencia.jpg", "Nicolás", false)
        val correo = ReglasOperacion.correoBitacora(Datos.servicio(), entrada, "2026-12-16 09:05")
        assertTrue(correo.asunto.contains("Seguridad"))
        assertTrue(correo.cuerpo.contains("Evidencia (simulada): evidencia.jpg"))
        assertFalse(ReglasOperacion.correoBitacora(Datos.servicio(), entrada.copy(evidencia = null), "x").cuerpo.contains("Evidencia"))
    }

    private fun cambio(id: Long, estimada: String) = CambioVuelo(
        id, 3129, "2026-12-16 10:0$id", "LA129", "21:15", estimada, EstadoVuelo.A_TIEMPO, 0, null, "", "Nicolás", false
    )
}
