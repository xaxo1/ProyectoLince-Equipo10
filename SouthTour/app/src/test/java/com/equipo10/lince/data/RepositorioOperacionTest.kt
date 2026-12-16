package com.equipo10.lince.data

import com.equipo10.lince.Datos
import com.equipo10.lince.data.local.BitacoraEntity
import com.equipo10.lince.data.local.CambioVueloEntity
import com.equipo10.lince.data.local.CorreoEntity
import com.equipo10.lince.data.local.OperacionDao
import com.equipo10.lince.data.local.PasajeroEntity
import com.equipo10.lince.model.CategoriaBitacora
import com.equipo10.lince.model.CorreoPreparado
import com.equipo10.lince.model.EstadoBitacora
import com.equipo10.lince.model.EstadoVuelo
import com.equipo10.lince.model.Incidencia
import com.equipo10.lince.model.RegistroHito
import com.equipo10.lince.model.TipoEvento
import com.equipo10.lince.model.TipoHito
import com.equipo10.lince.model.TipoIncidencia
import com.equipo10.lince.model.ValidacionException
import com.equipo10.lince.util.ReglasOperacion
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Repositorio de la operación (Room falso con MockK): guardado offline, validaciones e historial. */
class RepositorioOperacionTest {

    private val dao = mockk<OperacionDao>(relaxed = true)
    private var sincronizaciones = 0
    private val repo = RepositorioOperacion(dao, autor = { "Nicolás" }, ahora = { "2026-12-16 10:30" }, programarSincronizacion = { sincronizaciones++ })
    private val servicio = Datos.servicio(id = 3129, pasajeros = 3)

    @Test
    fun `pasajeros se generan la primera vez y luego se leen de Room`() = runTest {
        val guardados = slot<List<PasajeroEntity>>()
        coEvery { dao.pasajeros(3129) } returnsMany listOf(
            emptyList(),
            listOf(PasajeroEntity(1, 3129, "Ana Torres", "Adulto", "Chile", "Español, Inglés"))
        )
        coEvery { dao.guardarPasajeros(capture(guardados)) } returns Unit
        val pasajeros = repo.pasajeros(servicio)
        assertEquals(3, guardados.captured.size)
        assertEquals(listOf("Español", "Inglés"), pasajeros.single().idiomas)
    }

    @Test
    fun `pasajeros ya guardados no se regeneran`() = runTest {
        coEvery { dao.pasajeros(3129) } returns listOf(PasajeroEntity(1, 3129, "Luis Rojas", "Adulto", "Chile", "Español"))
        assertEquals("Luis Rojas", repo.pasajeros(servicio).single().nombre)
        coVerify(exactly = 0) { dao.guardarPasajeros(any()) }
    }

    @Test
    fun `bitacora invalida lanza ValidacionException y no guarda`() = runTest {
        try {
            repo.registrarBitacora(3129, null, "", EstadoBitacora.ABIERTA, false)
            fail("Debía validar")
        } catch (e: ValidacionException) {
            assertTrue(e.errores.containsKey("categoria"))
            assertEquals("Elige una categoría", e.message)
        }
        coVerify(exactly = 0) { dao.guardarBitacora(any()) }
        assertEquals(0, sincronizaciones)
    }

    @Test
    fun `bitacora valida queda guardada y pendiente de sincronizar`() = runTest {
        val guardada = slot<BitacoraEntity>()
        coEvery { dao.guardarBitacora(capture(guardada)) } returns 7
        val entrada = repo.registrarBitacora(3129, CategoriaBitacora.RUTA, "  Tráfico lento en Costanera  ", EstadoBitacora.EN_SEGUIMIENTO, true)
        assertEquals(7, entrada.id)
        assertEquals("Tráfico lento en Costanera", entrada.descripcion)
        assertEquals("evidencia_3129_202612161030.jpg", entrada.evidencia)
        assertEquals("Nicolás", entrada.autor)
        assertFalse(entrada.sincronizado)
        assertEquals("RUTA", guardada.captured.categoria)
        assertEquals(1, sincronizaciones)
        assertNull(repo.registrarBitacora(3129, CategoriaBitacora.OTRO, "Sin evidencia adjunta", EstadoBitacora.ABIERTA, false).evidencia)
    }

    @Test
    fun `leer bitacora, cambiar estado y ultimas entradas`() = runTest {
        val entidad = BitacoraEntity(1, 3129, "2026-12-16 09:00", "VEHICULO", "Revisión de frenos", "CERRADA", null, "Nicolás", true)
        coEvery { dao.bitacora(3129) } returns listOf(entidad)
        coEvery { dao.ultimaBitacora(20) } returns listOf(entidad)
        assertEquals(EstadoBitacora.CERRADA, repo.bitacora(3129).single().estado)
        assertEquals(CategoriaBitacora.VEHICULO, repo.ultimaBitacora().single().categoria)
        repo.cambiarEstadoBitacora(1, EstadoBitacora.EN_SEGUIMIENTO)
        coVerify { dao.cambiarEstadoBitacora(1, "EN_SEGUIMIENTO") }
    }

    @Test
    fun `cambio de vuelo invalido lanza ValidacionException`() = runTest {
        val vuelo = ReglasOperacion.vueloInicial(servicio)
        try {
            repo.registrarCambioVuelo(servicio, vuelo, "VUELO", "21:15", "22:00", "")
            fail("Debía validar")
        } catch (e: ValidacionException) {
            assertEquals(setOf("numero"), e.errores.keys)
        }
        coVerify(exactly = 0) { dao.guardarCambioVuelo(any()) }
    }

    @Test
    fun `retraso de una llegada guarda el cambio y el nuevo pickup`() = runTest {
        val llegada = servicio.copy(puntoPickup = "Aeropuerto SCL", dropOff = "Hotel Las Condes", horaPickup = "08:00")
        val vuelo = ReglasOperacion.vueloInicial(llegada)
        coEvery { dao.guardarCambioVuelo(any()) } returns 3
        val cambio = repo.registrarCambioVuelo(llegada, vuelo, " la800 ", "08:00", "08:50", "Retraso por clima")
        assertEquals(3, cambio.id)
        assertEquals("LA800", cambio.numeroVuelo)
        assertEquals(EstadoVuelo.RETRASADO, cambio.estado)
        assertEquals(50, cambio.minutosRetraso)
        assertEquals("08:50", cambio.nuevaHoraPickup)
        assertEquals(1, sincronizaciones)
    }

    @Test
    fun `leer cambios de vuelo, correos y cola pendiente`() = runTest {
        val cambio = CambioVueloEntity(1, 3129, "2026-12-16 10:00", "LA129", "21:15", "21:45", "RETRASADO", 30, null, "Clima", "Nicolás", false)
        coEvery { dao.cambiosVuelo(3129) } returns listOf(cambio)
        coEvery { dao.ultimosCambiosVuelo(20) } returns listOf(cambio)
        coEvery { dao.correos(3129) } returns listOf(CorreoEntity(1, 3129, "2026-12-16 10:05", "a@b.cl", "Asunto", "Cuerpo"))
        coEvery { dao.pendientes() } returns 2
        coEvery { dao.sincronizarBitacora() } returns 1
        coEvery { dao.sincronizarVuelos() } returns 1
        assertEquals(EstadoVuelo.RETRASADO, repo.cambiosVuelo(3129).single().estado)
        assertEquals(30, repo.ultimosCambiosVuelo().single().minutosRetraso)
        assertEquals("Asunto", repo.correos(3129).single().asunto)
        assertEquals(2, repo.pendientes())
        assertEquals(2, repo.marcarSincronizados())
    }

    @Test
    fun `registrar correo deja constancia`() = runTest {
        coEvery { dao.guardarCorreo(any()) } returns 9
        val correo = repo.registrarCorreo(CorreoPreparado(servicioId = 3129, fechaHora = "x", destinatario = "a@b.cl", asunto = "A", cuerpo = "C"))
        assertEquals(9, correo.id)
    }

    @Test
    fun `historial junta todas las fuentes ordenado del mas reciente`() {
        val s = servicio.copy(fecha = "2026-12-16", confirmacion = "CONFIRMADA")
        val registros = listOf(
            RegistroHito(TipoHito.CHECK_IN, "VERIFICADA", "ok", 40.0, 150, 6.0, "17:58"),
            RegistroHito(TipoHito.POSICION, "REGISTRADA", "ok", null, null, 10.0, "18:30", pendiente = true),
            RegistroHito(TipoHito.CHECK_OUT, "REGISTRADA", "ok", null, null, 8.0, "19:10")
        )
        val incidencias = listOf(Incidencia(1, 3129, TipoIncidencia.OTRO, "Pasajero tarde", null, false, "ABIERTA", "2026-12-16 18:05", "Nicolás"))
        val bitacora = listOf(com.equipo10.lince.model.EntradaBitacora(1, 3129, "2026-12-16 18:10", CategoriaBitacora.RUTA, "Tráfico",
            EstadoBitacora.ABIERTA, "e.jpg", "Nicolás", false))
        val vuelos = listOf(
            com.equipo10.lince.model.CambioVuelo(1, 3129, "2026-12-16 18:20", "LA129", "21:15", "21:45", EstadoVuelo.RETRASADO, 30, "18:45", "Clima", "Nicolás", true),
            com.equipo10.lince.model.CambioVuelo(2, 3129, "2026-12-16 18:21", "LA129", "21:45", "21:45", EstadoVuelo.A_TIEMPO, 0, null, "", "Nicolás", false)
        )
        val correos = listOf(CorreoPreparado(1, 3129, "2026-12-16 18:25", "a@b.cl", "Aviso", "c"))

        val h = repo.historial(s, registros, incidencias, bitacora, vuelos, correos)

        assertEquals(9, h.size)
        assertEquals("Check-out · REGISTRADA", h.first().titulo)
        assertEquals("Asignación CONFIRMADA", h.last().titulo)
        assertEquals(h.map { it.fechaHora }.sortedDescending(), h.map { it.fechaHora })
        val posicion = h.first { it.tipo == TipoEvento.UBICACION }
        assertTrue(posicion.pendiente)
        assertTrue(h.first { it.titulo.startsWith("Check-in") }.detalle.contains("40 m del punto"))
        assertTrue(h.first { it.tipo == TipoEvento.BITACORA }.detalle.contains("evidencia: e.jpg"))
        val retraso = h.first { it.tipo == TipoEvento.VUELO && it.titulo.contains("Retrasado") }
        assertTrue(retraso.detalle.contains("(30 min)") && retraso.detalle.contains("nuevo pickup 18:45") && retraso.detalle.contains("Clima"))
        assertFalse(retraso.pendiente)
        assertNotNull(h.firstOrNull { it.tipo == TipoEvento.CORREO })
        assertNotNull(h.firstOrNull { it.tipo == TipoEvento.INCIDENCIA })
    }

    @Test
    fun `historial vacio sin confirmacion`() {
        assertTrue(repo.historial(servicio, emptyList(), emptyList(), emptyList(), emptyList(), emptyList()).isEmpty())
    }
}
