// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.services

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.flabs.cobrate.core.data.ConfiguracionDeVozStore
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.EstadoOperativoStore
import com.flabs.cobrate.core.data.InMemoryOperationStore
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.data.OperacionRepository
import com.flabs.cobrate.core.data.RelacionCuentaNegocioRepository
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.data.SupabaseAuthBridge
import com.flabs.cobrate.core.logic.AndroidNotifier
import com.flabs.cobrate.core.logic.LogSeguro
import com.flabs.cobrate.core.logic.OperationNotifier
import com.flabs.cobrate.core.logic.RegistroAvisos
import com.flabs.cobrate.core.logic.ResultadoNotificacion
import com.flabs.cobrate.features.planes.PlanStore
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Worker de WorkManager encargado de completar la restauración de sesión en frío,
 * consultar la operación en Supabase y actualizar la notificación genérica previa.
 */
class CobroPushWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val tipo = inputData.getString(KEY_TIPO) ?: return Result.failure()
        val operacionId = inputData.getString(KEY_OPERACION_ID)
        val negocioId = inputData.getString(KEY_NEGOCIO_ID) ?: ""

        EstadoOperativoStore.init(applicationContext)
        CuentaStore.init(applicationContext)
        NegocioStore.init(applicationContext)
        RelacionCuentaNegocioStore.init(applicationContext)
        InMemoryOperationStore.init(applicationContext)
        ConfiguracionDeVozStore.init(applicationContext)
        ConfiguracionDeVozStore.asegurarCargado(applicationContext)
        com.flabs.cobrate.features.operaciones.AsignacionPreferencia.init(applicationContext)
        PlanStore.init(applicationContext)
        RegistroAvisos.init(applicationContext)
        RegistroAvisos.asegurarCargado(applicationContext)

        val sesion = withTimeoutOrNull(ESPERA_SESION_MS) {
            RelacionCuentaNegocioStore.listo.first { it }
            SupabaseAuthBridge.estaInicializando.first { !it }
            CuentaStore.sesionActual.filterNotNull().first()
        }

        if (sesion == null) {
            LogSeguro.w(TAG, "Sesión no recuperada tras espera (tipo=$tipo, intento=$runAttemptCount)", null)
            if (operacionId != null) {
                RegistroAvisos.liberarEnCurso(operacionId)
                if (runAttemptCount >= MAX_REINTENTOS_SESION) {
                    AndroidNotifier.cancelar(applicationContext, AndroidNotifier.notifIdParaOperacion(operacionId))
                    return Result.failure()
                }
            }
            return Result.retry()
        }

        LogSeguro.d(TAG, "Sesión recuperada en worker (uid=${sesion.id.take(6)}, tipo=$tipo)")

        return when (tipo) {
            "cobro", "asignado" -> procesarCobro(operacionId)
            "solicitud" -> {
                if (negocioId.isNotEmpty()) {
                    RelacionCuentaNegocioRepository().relacionesDelNegocio(negocioId)
                        .onSuccess { RelacionCuentaNegocioStore.sincronizarNegocio(negocioId, it) }
                        .onFailure {
                            LogSeguro.w(TAG, "Error sincronizando relaciones del negocio en solicitud (intento=$runAttemptCount)", it)
                            return if (runAttemptCount < MAX_REINTENTOS_RED) Result.retry() else Result.failure()
                        }
                }
                Result.success()
            }
            "respuesta_solicitud" -> {
                CuentaStore.sincronizarDatos(sesion.id)
                    .onFailure {
                        LogSeguro.w(TAG, "Error sincronizando cuenta tras respuesta_solicitud (intento=$runAttemptCount)", it)
                        return if (runAttemptCount < MAX_REINTENTOS_RED) Result.retry() else Result.failure()
                    }
                Result.success()
            }
            else -> Result.success()
        }
    }

    private suspend fun procesarCobro(operacionId: String?): Result {
        if (operacionId.isNullOrBlank()) return Result.failure()
        val opTag = operacionId.take(8)

        if (RegistroAvisos.yaCompletado(operacionId)) {
            LogSeguro.d(TAG, "Deduplicación en worker: $opTag ya completado")
            return Result.success()
        }

        val cacheada = InMemoryOperationStore.operaciones.value.find { it.id == operacionId }
        val operacion = if (cacheada != null) {
            com.flabs.cobrate.core.logic.SolicitudMetricas.registrarEvitadaPorCache("operaciones/obtenerPorId_push")
            cacheada
        } else {
            val repo = OperacionRepository()
            val resultado = repo.obtenerPorId(operacionId)

            if (resultado.isFailure) {
                val err = resultado.exceptionOrNull()
                LogSeguro.w(TAG, "Error recuperable consultando operación $opTag (intento=$runAttemptCount)", err)
                RegistroAvisos.liberarEnCurso(operacionId)
                return if (runAttemptCount < MAX_REINTENTOS_RED) {
                    Result.retry()
                } else {
                    AndroidNotifier.cancelar(applicationContext, AndroidNotifier.notifIdParaOperacion(operacionId))
                    Result.failure()
                }
            }

            val remota = resultado.getOrNull()
            if (remota == null) {
                LogSeguro.w(TAG, "Operación $opTag devolvió null desde Supabase (intento=$runAttemptCount)", null)
                RegistroAvisos.liberarEnCurso(operacionId)
                return if (runAttemptCount < 2) {
                    Result.retry()
                } else {
                    AndroidNotifier.cancelar(applicationContext, AndroidNotifier.notifIdParaOperacion(operacionId))
                    Result.failure()
                }
            }
            InMemoryOperationStore.aplicarCambioRemotoRealtime(remota)
            remota
        }

        LogSeguro.d(TAG, "Operación $opTag recuperada (estado=${operacion.estado})")
        PlanStore.refrescar(operacion.negocioId, forzar = false)

        val resNotif = runCatching {
            OperationNotifier.notificar(applicationContext, operacion, esEventoEnVivo = true)
        }.onFailure { err ->
            LogSeguro.w(TAG, "Error no fatal al notificar operación $opTag; operación conservada en store", err)
        }.getOrNull()
        if (resNotif != null && resNotif != ResultadoNotificacion.MOSTRADA && resNotif != ResultadoNotificacion.DUPLICADO) {
            // Si no corresponde avisar (antigua, dueño, relación inactiva, permiso/canal), retiramos cualquier aviso previo.
            AndroidNotifier.cancelar(applicationContext, AndroidNotifier.notifIdParaOperacion(operacionId))
            RegistroAvisos.liberarEnCurso(operacionId)
        }
        return Result.success()
    }

    companion object {
        private const val TAG = "CobroPushWorker"
        private const val ESPERA_SESION_MS = 8_000L
        private const val MAX_REINTENTOS_SESION = 3
        private const val MAX_REINTENTOS_RED = 4

        const val KEY_TIPO = "tipo"
        const val KEY_OPERACION_ID = "operacion_id"
        const val KEY_NEGOCIO_ID = "negocio_id"
    }
}
