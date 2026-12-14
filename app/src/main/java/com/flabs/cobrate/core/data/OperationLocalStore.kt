// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data


import com.flabs.cobrate.core.logic.LogSeguro
import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.flabs.cobrate.core.data.dto.CambioDeEstadoLocalDto
import com.flabs.cobrate.core.data.dto.OperacionLocalDto
import com.flabs.cobrate.core.model.CambioDeEstado
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.operacionesCacheDataStore by preferencesDataStore(name = "operaciones_cache")

/**
 * Persistencia local de operaciones por usuario (UID) usando DataStore + JSON.
 * CAPA 8-SANEAMIENTO.
 */
internal class OperationLocalStore(private val context: Context) {

    private fun keyParaUsuario(uid: String) = stringPreferencesKey("ops_$uid")
    private fun keyPendientesAsignacion(uid: String) = stringPreferencesKey("ops_pend_asig_$uid")
    private fun keyPendientesCuota(uid: String) = stringPreferencesKey("ops_pend_cuota_$uid")

    private val json = Json {
        ignoreUnknownKeys = true
    }

    /** Expone la lista guardada como Flow para un usuario específico. */
    fun operaciones(uid: String): Flow<List<Operacion>> =
        context.operacionesCacheDataStore.data.map { prefs ->
            prefs[keyParaUsuario(uid)]?.let { raw ->
                runCatching {
                    json.decodeFromString<List<OperacionLocalDto>>(raw).mapNotNull { it.aModelo() }
                }.getOrElse { emptyList() }
            } ?: emptyList()
        }

    /** Guarda la lista completa de operaciones para un usuario (espera finalización). */
    suspend fun guardar(uid: String, operaciones: List<Operacion>) {
        val raw = json.encodeToString(operaciones.map { it.aDto() })
        context.operacionesCacheDataStore.edit { prefs ->
            prefs[keyParaUsuario(uid)] = raw
        }
    }

    /** Lee la lista guardada una sola vez (espera finalización). */
    suspend fun leerUnaVez(uid: String): List<Operacion> = operaciones(uid).first()

    suspend fun guardarPendientes(
        uid: String,
        pendientesAsignacion: List<Operacion>,
        pendientesCuota: List<Operacion>,
    ) {
        val rawAsig = json.encodeToString(pendientesAsignacion.map { it.aDto() })
        val rawCuota = json.encodeToString(pendientesCuota.map { it.aDto() })
        context.operacionesCacheDataStore.edit { prefs ->
            prefs[keyPendientesAsignacion(uid)] = rawAsig
            prefs[keyPendientesCuota(uid)] = rawCuota
        }
    }

    suspend fun leerPendientesAsignacion(uid: String): List<Operacion> =
        leerListaPorClave(keyPendientesAsignacion(uid))

    suspend fun leerPendientesCuota(uid: String): List<Operacion> =
        leerListaPorClave(keyPendientesCuota(uid))

    private suspend fun leerListaPorClave(clave: androidx.datastore.preferences.core.Preferences.Key<String>): List<Operacion> {
        val prefs = context.operacionesCacheDataStore.data.first()
        val raw = prefs[clave] ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<OperacionLocalDto>>(raw).mapNotNull { it.aModelo() }
        }.getOrElse { emptyList() }
    }
    
    /** Borra los datos de un usuario específico. */
    suspend fun borrarParaUsuario(uid: String) {
        context.operacionesCacheDataStore.edit { it.remove(keyParaUsuario(uid)) }
    }
}

// ---- Funciones de mapeo ----

private fun Operacion.aDto(): OperacionLocalDto =
    OperacionLocalDto(
        id = id,
        negocioId = negocioId,
        trabajadorAsignadoId = trabajadorAsignadoId,
        metodoPago = metodoPago,
        monto = monto,
        estado = estado,
        origen = origen.aTag(),
        fechaHora = fechaHora,
        historial = historial.map { it.aDto() },
        pagador = pagador,
        fechaCreacion = fechaCreacion,
        notifSnapshotTitulo = notifSnapshotTitulo,
        notifSnapshotTexto = notifSnapshotTexto,
        notifSnapshotApp = notifSnapshotApp,
        historica = historica,
    )

/** Representa el [OrigenOperacion] como un tag para persistencia. */
private fun OrigenOperacion.aTag(): String = when (this) {
    is OrigenOperacion.Detectada -> "Detectada:$eventoId"
}

private fun CambioDeEstado.aDto(): CambioDeEstadoLocalDto =
    CambioDeEstadoLocalDto(timestamp = timestamp, estado = estado)

private fun OperacionLocalDto.aModelo(): Operacion? {
    val origenParsed = origen.aOrigen()
    if (origenParsed == null) {
        LogSeguro.w("OperationLocalStore", "Descartando de la lista local la operación incompatible con origen '$origen' (ID: $id)")
        return null
    }
    return Operacion(
        id = id,
        negocioId = negocioId,
        trabajadorAsignadoId = trabajadorAsignadoId,
        metodoPago = metodoPago,
        monto = monto,
        estado = estado,
        origen = origenParsed,
        fechaHora = fechaHora,
        historial = historial.map { it.aModelo() },
        pagador = pagador,
        fechaCreacion = fechaCreacion,
        notifSnapshotTitulo = notifSnapshotTitulo,
        notifSnapshotTexto = notifSnapshotTexto,
        notifSnapshotApp = notifSnapshotApp,
        historica = historica,
    )
}

/** Reconstruye un [OrigenOperacion] desde su tag persistido, exigiendo eventoId no vacío. */
private fun String.aOrigen(): OrigenOperacion? {
    if (startsWith("Detectada:")) {
        val eventoId = substringAfter("Detectada:")
        if (eventoId.isNotEmpty()) {
            return OrigenOperacion.Detectada(eventoId = eventoId)
        }
    }
    return null
}

private fun CambioDeEstadoLocalDto.aModelo(): CambioDeEstado =
    CambioDeEstado(timestamp = timestamp, estado = estado)
