package com.equipo10.lince.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * ENTITIES de la operación en terreno (EFT). Todo se guarda en el teléfono para funcionar SIN conexión;
 * [sincronizado] = false deja el registro en la cola de sincronización académica (la marca WorkManager).
 */
@Entity(tableName = "pasajeros")
data class PasajeroEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val servicioId: Int,
    val nombre: String,
    val tipo: String,
    val nacionalidad: String,
    val idiomas: String            // separados por coma
)

@Entity(tableName = "bitacora")
data class BitacoraEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val servicioId: Int,
    val fechaHora: String,
    val categoria: String,
    val descripcion: String,
    val estado: String,
    val evidencia: String?,
    val autor: String,
    val sincronizado: Boolean = false
)

@Entity(tableName = "cambios_vuelo")
data class CambioVueloEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val servicioId: Int,
    val fechaHora: String,
    val numeroVuelo: String,
    val horaProgramada: String,
    val horaEstimada: String,
    val estado: String,
    val minutosRetraso: Int,
    val nuevaHoraPickup: String?,
    val observacion: String,
    val autor: String,
    val sincronizado: Boolean = false
)

@Entity(tableName = "correos")
data class CorreoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val servicioId: Int,
    val fechaHora: String,
    val destinatario: String,
    val asunto: String,
    val cuerpo: String
)

/** DAO de la operación: pasajeros, bitácora, cambios de vuelo y correos preparados. */
@Dao
interface OperacionDao {
    // Pasajeros
    @Query("SELECT * FROM pasajeros WHERE servicioId = :servicioId ORDER BY id")
    suspend fun pasajeros(servicioId: Int): List<PasajeroEntity>

    @Insert
    suspend fun guardarPasajeros(pasajeros: List<PasajeroEntity>)

    // Bitácora
    @Query("SELECT * FROM bitacora WHERE servicioId = :servicioId ORDER BY fechaHora DESC, id DESC")
    suspend fun bitacora(servicioId: Int): List<BitacoraEntity>

    @Query("SELECT * FROM bitacora ORDER BY fechaHora DESC, id DESC LIMIT :limite")
    suspend fun ultimaBitacora(limite: Int): List<BitacoraEntity>

    @Insert
    suspend fun guardarBitacora(entrada: BitacoraEntity): Long

    @Query("UPDATE bitacora SET estado = :estado WHERE id = :id")
    suspend fun cambiarEstadoBitacora(id: Long, estado: String)

    // Vuelos
    @Query("SELECT * FROM cambios_vuelo WHERE servicioId = :servicioId ORDER BY id")
    suspend fun cambiosVuelo(servicioId: Int): List<CambioVueloEntity>

    @Query("SELECT * FROM cambios_vuelo ORDER BY id DESC LIMIT :limite")
    suspend fun ultimosCambiosVuelo(limite: Int): List<CambioVueloEntity>

    @Insert
    suspend fun guardarCambioVuelo(cambio: CambioVueloEntity): Long

    // Correos
    @Query("SELECT * FROM correos WHERE servicioId = :servicioId ORDER BY id")
    suspend fun correos(servicioId: Int): List<CorreoEntity>

    @Insert
    suspend fun guardarCorreo(correo: CorreoEntity): Long

    // Cola de sincronización académica
    @Query("SELECT (SELECT COUNT(*) FROM bitacora WHERE sincronizado = 0) + (SELECT COUNT(*) FROM cambios_vuelo WHERE sincronizado = 0)")
    suspend fun pendientes(): Int

    @Query("UPDATE bitacora SET sincronizado = 1 WHERE sincronizado = 0")
    suspend fun sincronizarBitacora(): Int

    @Query("UPDATE cambios_vuelo SET sincronizado = 1 WHERE sincronizado = 0")
    suspend fun sincronizarVuelos(): Int
}
