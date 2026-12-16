package com.equipo10.lince.viewmodel

import com.equipo10.lince.Datos
import com.equipo10.lince.ReglaDispatcher
import com.equipo10.lince.data.RepositorioLince
import com.equipo10.lince.data.RepositorioOperacion
import com.equipo10.lince.model.CambioVuelo
import com.equipo10.lince.model.CategoriaBitacora
import com.equipo10.lince.model.CorreoPreparado
import com.equipo10.lince.model.EntradaBitacora
import com.equipo10.lince.model.EstadoBitacora
import com.equipo10.lince.model.EstadoVuelo
import com.equipo10.lince.model.Pasajero
import com.equipo10.lince.model.RegistroHito
import com.equipo10.lince.model.TipoHito
import com.equipo10.lince.model.TipoServicio
import com.equipo10.lince.model.ValidacionException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Operación en terreno: pasajeros, bitácora, vuelo/retraso, correo e historial (repositorios falsos). */
class OperacionViewModelTest {

    @get:Rule val regla = ReglaDispatcher()

    private val repo = mockk<RepositorioLince>()
    private val operacion = mockk<RepositorioOperacion>(relaxed = true)
    private val servicio = Datos.servicio(id = 5, hora = "18:15")          // Hotel → Aeropuerto (salida)
    private val pasajero = Pasajero(1, 5, "Emma Smith", "Adulto", "Estados Unidos", listOf("Inglés", "Español"))
    private val entrada = EntradaBitacora(1, 5, "2026-12-16 18:00", CategoriaBitacora.RUTA, "Tráfico en Costanera",
        EstadoBitacora.ABIERTA, null, "Nicolás", false)
    private val cambio = CambioVuelo(1, 5, "2026-12-16 18:05", "LA105", "21:15", "21:45", EstadoVuelo.RETRASADO, 30, null, "Clima", "Nicolás", false)

    private fun vm() = OperacionViewModel(repo, operacion)

    @Before
    fun preparar() {
        coEvery { repo.servicio(5) } returns Result.success(servicio)
        coEvery { repo.registrosDelServicio(5) } returns Result.success(emptyList())
        coEvery { repo.incidencias(5) } returns Result.success(emptyList())
        coEvery { operacion.pasajeros(any()) } returns listOf(pasajero)
        coEvery { operacion.cambiosVuelo(5) } returns emptyList()
        coEvery { operacion.bitacora(5) } returns listOf(entrada)
        coEvery { operacion.correos(5) } returns emptyList()
        coEvery { operacion.pendientes() } returns 1
        every { operacion.historial(any(), any(), any(), any(), any(), any()) } returns emptyList()
    }

    @Test
    fun `cargar muestra pasajeros, idiomas, vuelo y bitacora`() {
        val e = vm().also { it.cargar(5) }.uiState.value
        assertFalse(e.cargando)
        assertEquals(listOf(pasajero), e.pasajeros)
        assertEquals(listOf("Inglés", "Español"), e.idiomasGrupo)
        assertTrue(e.esAeropuerto)
        assertEquals("21:15", e.vuelo?.horaProgramada)
        assertEquals(1, e.bitacora.size)
        assertEquals(1, e.pendientesSync)
    }

    @Test
    fun `un check-in en la cola offline cuenta como pendiente de sincronizar`() {
        coEvery { repo.registrosDelServicio(5) } returns Result.success(listOf(
            RegistroHito(TipoHito.CHECK_IN, "PENDIENTE", "Sin conexión", null, 150, 5.0, "10:45", pendiente = true),
            RegistroHito(TipoHito.CHECK_OUT, "REGISTRADA", "Check-out", 10.0, 150, 5.0, "12:00")))
        val e = vm().also { it.cargar(5) }.uiState.value
        assertEquals(2, e.pendientesSync)                 // 1 de la bitácora + 1 check-in en cola
    }

    @Test
    fun `servicio sin aeropuerto no muestra vuelo`() {
        coEvery { repo.servicio(5) } returns Result.success(servicio.copy(tipo = TipoServicio.EXCURSION))
        val e = vm().also { it.cargar(5) }.uiState.value
        assertFalse(e.esAeropuerto)
        assertNull(e.vuelo)
    }

    @Test
    fun `sin backend el historial igual se arma con lo local`() {
        coEvery { repo.registrosDelServicio(5) } returns Result.failure(RuntimeException("sin red"))
        coEvery { repo.incidencias(5) } returns Result.failure(RuntimeException("sin red"))
        val e = vm().also { it.cargar(5) }.uiState.value
        assertNull(e.error)
        assertEquals(listOf(pasajero), e.pasajeros)
    }

    @Test
    fun `error al cargar el servicio o los datos locales`() {
        coEvery { repo.servicio(5) } returns Result.failure(RuntimeException("no existe"))
        assertEquals("no existe", vm().also { it.cargar(5) }.uiState.value.error)
        coEvery { repo.servicio(5) } returns Result.failure(RuntimeException())
        assertEquals("No se pudo cargar el servicio", vm().also { it.cargar(5) }.uiState.value.error)
        coEvery { repo.servicio(5) } returns Result.success(servicio)
        coEvery { operacion.pasajeros(any()) } throws IllegalStateException("db rota")
        assertEquals("db rota", vm().also { it.cargar(5) }.uiState.value.error)
        coEvery { operacion.pasajeros(any()) } throws IllegalStateException()
        assertEquals("Error al leer los datos locales", vm().also { it.cargar(5) }.uiState.value.error)
    }

    @Test
    fun `acciones sin servicio cargado no hacen nada`() {
        val vm = vm()
        vm.registrarBitacora(CategoriaBitacora.RUTA, "x", EstadoBitacora.ABIERTA, false)
        vm.cambiarEstadoBitacora(entrada, EstadoBitacora.CERRADA)
        vm.registrarCambioVuelo("LA1", "10:00", "10:00", "")
        vm.reportarRetraso(30, "Clima")
        vm.prepararCorreoVuelo()
        vm.prepararCorreoBitacora(entrada)
        vm.correoAbierto(true)
        coVerify(exactly = 0) { operacion.registrarBitacora(any(), any(), any(), any(), any()) }
        assertNull(vm.uiState.value.correoListo)
    }

    @Test
    fun `registrar bitacora valida`() {
        val vm = vm().also { it.cargar(5) }
        vm.registrarBitacora(CategoriaBitacora.RUTA, "Tráfico en Costanera", EstadoBitacora.ABIERTA, true)
        val e = vm.uiState.value
        assertTrue(e.bitacoraGuardada)
        assertEquals("Bitácora guardada en el teléfono", e.mensaje)
        coVerify { operacion.registrarBitacora(5, CategoriaBitacora.RUTA, "Tráfico en Costanera", EstadoBitacora.ABIERTA, true) }
        vm.formularioCerrado()
        assertFalse(vm.uiState.value.bitacoraGuardada)
        vm.mensajeMostrado()
        assertNull(vm.uiState.value.mensaje)
    }

    @Test
    fun `bitacora con datos faltantes muestra los errores`() {
        coEvery { operacion.registrarBitacora(any(), null, any(), any(), any()) } throws ValidacionException(mapOf("categoria" to "Elige una categoría"))
        val vm = vm().also { it.cargar(5) }
        vm.registrarBitacora(null, "", EstadoBitacora.ABIERTA, false)
        assertEquals("Elige una categoría", vm.uiState.value.erroresBitacora["categoria"])
        assertFalse(vm.uiState.value.bitacoraGuardada)
    }

    @Test
    fun `cambiar estado de la bitacora`() {
        val vm = vm().also { it.cargar(5) }
        vm.cambiarEstadoBitacora(entrada, EstadoBitacora.CERRADA)
        coVerify { operacion.cambiarEstadoBitacora(1, EstadoBitacora.CERRADA) }
    }

    @Test
    fun `actualizar el vuelo y reportar retraso`() {
        coEvery { operacion.registrarCambioVuelo(any(), any(), any(), any(), any(), any()) } returns cambio
        val vm = vm().also { it.cargar(5) }
        vm.registrarCambioVuelo("LA105", "21:15", "21:45", "Clima")
        assertTrue(vm.uiState.value.vueloGuardado)
        assertEquals("Vuelo actualizado: retrasado", vm.uiState.value.mensaje)

        coEvery { operacion.registrarCambioVuelo(any(), any(), any(), any(), any(), any()) } returns cambio.copy(nuevaHoraPickup = "18:45")
        vm.reportarRetraso(30, "Clima")
        assertEquals("Vuelo retrasado: nuevo pickup sugerido 18:45", vm.uiState.value.mensaje)
        coVerify { operacion.registrarCambioVuelo(servicio, any(), "LA" + (100 + 5), "21:15", "21:45", "Clima") }
    }

    @Test
    fun `vuelo con datos invalidos muestra errores`() {
        coEvery { operacion.registrarCambioVuelo(any(), any(), any(), any(), any(), any()) } throws ValidacionException(mapOf("numero" to "N° inválido"))
        val vm = vm().also { it.cargar(5) }
        vm.registrarCambioVuelo("x", "21:15", "21:15", "")
        assertEquals("N° inválido", vm.uiState.value.erroresVuelo["numero"])
        assertFalse(vm.uiState.value.vueloGuardado)
    }

    @Test
    fun `retraso en un servicio sin vuelo no hace nada`() {
        coEvery { repo.servicio(5) } returns Result.success(servicio.copy(dropOff = "Valparaíso"))
        val vm = vm().also { it.cargar(5) }
        vm.reportarRetraso(30, "Clima")
        vm.registrarCambioVuelo("LA1", "10:00", "10:30", "Clima")
        coVerify(exactly = 0) { operacion.registrarCambioVuelo(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `correo del vuelo exige un cambio registrado`() {
        val vm = vm().also { it.cargar(5) }
        vm.prepararCorreoVuelo()
        assertNull(vm.uiState.value.correoListo)
        assertEquals("Primero registra un cambio o retraso del vuelo", vm.uiState.value.mensaje)
    }

    @Test
    fun `preparar y abrir el correo del vuelo lo deja en el historial`() {
        coEvery { operacion.cambiosVuelo(5) } returns listOf(cambio)
        val vm = vm().also { it.cargar(5) }
        vm.prepararCorreoVuelo()
        val correo = vm.uiState.value.correoListo
        assertNotNull(correo)
        assertTrue(correo!!.asunto.contains("LA105"))
        vm.correoAbierto(true)
        assertNull(vm.uiState.value.correoListo)
        assertEquals("Correo preparado para ${correo.destinatario}", vm.uiState.value.mensaje)
        coVerify { operacion.registrarCorreo(correo) }
    }

    @Test
    fun `correo de bitacora sin app de correo`() {
        val vm = vm().also { it.cargar(5) }
        vm.prepararCorreoBitacora(entrada)
        assertTrue(vm.uiState.value.correoListo!!.asunto.contains("Bitácora"))
        vm.correoAbierto(false)
        assertEquals("No hay una app de correo instalada", vm.uiState.value.mensaje)
        coVerify(exactly = 0) { operacion.registrarCorreo(any<CorreoPreparado>()) }
    }
}
