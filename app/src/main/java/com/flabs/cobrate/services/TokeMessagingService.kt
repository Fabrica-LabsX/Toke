// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.services

import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.flabs.cobrate.R
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.DispositivoRepository
import com.flabs.cobrate.core.data.EstadoOperativoStore
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.logic.AndroidNotifier
import com.flabs.cobrate.core.logic.LogSeguro
import com.flabs.cobrate.core.logic.PermisoPublicarNotificaciones
import com.flabs.cobrate.core.logic.RegistroAvisos
import com.flabs.cobrate.core.logic.RegistroDispositivos
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Servicio de mensajes push de Firebase para TOKE (CAPA 51, 52 y 53).
 *
 * Muestra un aviso inmediato cuando llega un cobro y delega la consulta remota
 * y actualización de datos a [CobroPushWorker] vía WorkManager.
 */
class TokeMessagingService : FirebaseMessagingService() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.IO)
    private val dispositivoRepo = DispositivoRepository()

    override fun onCreate() {
        super.onCreate()
        EstadoOperativoStore.init(this)
        CuentaStore.init(this)
        NegocioStore.init(this)
        RelacionCuentaNegocioStore.init(this)
        RegistroAvisos.init(this)
        com.flabs.cobrate.core.data.ConfiguracionDeVozStore.init(this)
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        LogSeguro.d(TAG, "Nuevo token FCM recibido: ${token.take(6)}...")
        val sesion = CuentaStore.sesionActual.value
        if (sesion != null) {
            serviceScope.launch {
                RegistroDispositivos.registrar(FirebaseProveedorDeToken(), dispositivoRepo)
            }
        }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)

        EstadoOperativoStore.init(this)
        val tokeOperativo = EstadoOperativoStore.encendido.value

        if (TokeOperandoService.esElegibleParaOperar(applicationContext)) {
            runCatching {
                val intent = Intent(applicationContext, TokeOperandoService::class.java)
                ContextCompat.startForegroundService(applicationContext, intent)
            }
        } else {
            LogSeguro.d(TAG, "Push recibido sin elegibilidad operativa; se procesará aviso funcional.")
        }

        val data = remoteMessage.data
        if (data.isEmpty()) return

        val tipo = data["tipo"] ?: return
        LogSeguro.d(TAG, "Mensaje FCM recibido por Android (tipo=$tipo, operativo=$tokeOperativo)")

        when (tipo) {
            "cobro", "asignado" -> {
                if (!tokeOperativo) {
                    LogSeguro.d(TAG, "Push de cobro omitido: TOKE apagado")
                    return
                }
                val operacionId = data["operacion_id"] ?: return
                val opTag = operacionId.take(8)

                val ahoraMs = System.currentTimeMillis()
                val enviadoMs = data["fecha_creacion"]?.toLongOrNull()
                    ?: remoteMessage.sentTime.takeIf { it > 0L }
                if (enviadoMs != null && ahoraMs - enviadoMs > com.flabs.cobrate.core.logic.OperationNotifier.VENTANA_AVISO_MS) {
                    LogSeguro.d(TAG, "Push de cobro omitido ($opTag): supera ventana de 10 min")
                    return
                }

                RegistroAvisos.asegurarCargadoSync(this)

                if (!RegistroAvisos.intentarIniciar(operacionId)) {
                    LogSeguro.d(TAG, "Deduplicación aplicada en FCM: $opTag ya completado o en curso")
                    return
                }

                // Publicar aviso genérico inmediato sin esperar red (se actualiza con el mismo ID en CobroPushWorker).
                val uid = CuentaStore.sesionActual.value?.id
                val negocioId = data["negocio_id"]
                val esDuenoConocido = uid != null && negocioId != null &&
                    NegocioStore.negocios.value.find { it.id == negocioId }?.dueñoCuentaId == uid

                if (!esDuenoConocido &&
                    PermisoPublicarNotificaciones.estaConcedido(applicationContext) &&
                    AndroidNotifier.diagnosticarCanalCobros(applicationContext) == AndroidNotifier.EstadoCanalCobros.HABILITADO
                ) {
                    AndroidNotifier.mostrarCobroGenerico(applicationContext, operacionId)
                }

                encolarWorker(
                    nombreUnico = "cobro_$operacionId",
                    datos = Data.Builder()
                        .putString(CobroPushWorker.KEY_TIPO, tipo)
                        .putString(CobroPushWorker.KEY_OPERACION_ID, operacionId)
                        .putString(CobroPushWorker.KEY_NEGOCIO_ID, negocioId ?: "")
                        .build(),
                )
                LogSeguro.d(TAG, "Trabajo WorkManager encolado para cobro $opTag")
            }

            "solicitud" -> {
                val cuentaId = data["cuenta_id"] ?: ""
                val negocioId = data["negocio_id"] ?: ""

                AndroidNotifier.mostrarAvisoSimple(
                    context = applicationContext,
                    tag = "solicitud-$cuentaId",
                    titulo = getString(R.string.push_solicitud_titulo),
                    texto = getString(R.string.push_solicitud_texto),
                )

                if (negocioId.isNotEmpty()) {
                    encolarWorker(
                        nombreUnico = "solicitud_$negocioId",
                        datos = Data.Builder()
                            .putString(CobroPushWorker.KEY_TIPO, tipo)
                            .putString(CobroPushWorker.KEY_NEGOCIO_ID, negocioId)
                            .build(),
                    )
                }
            }

            "respuesta_solicitud" -> {
                val estado = data["estado"]
                val negocioId = data["negocio_id"] ?: ""

                if (estado == "ACTIVA") {
                    AndroidNotifier.mostrarAvisoSimple(
                        context = applicationContext,
                        tag = "respuesta_solicitud-$negocioId",
                        titulo = getString(R.string.push_aceptada_titulo),
                        texto = getString(R.string.push_aceptada_texto),
                    )
                } else if (estado == "RECHAZADA") {
                    AndroidNotifier.mostrarAvisoSimple(
                        context = applicationContext,
                        tag = "respuesta_solicitud-$negocioId",
                        titulo = getString(R.string.push_rechazada_titulo),
                        texto = getString(R.string.push_rechazada_texto),
                    )
                }

                encolarWorker(
                    nombreUnico = "respuesta_$negocioId",
                    datos = Data.Builder()
                        .putString(CobroPushWorker.KEY_TIPO, tipo)
                        .putString(CobroPushWorker.KEY_NEGOCIO_ID, negocioId)
                        .build(),
                )
            }

            else -> LogSeguro.d(TAG, "Tipo de mensaje push no reconocido: $tipo")
        }
    }

    private fun encolarWorker(nombreUnico: String, datos: Data) {
        val request = OneTimeWorkRequestBuilder<CobroPushWorker>()
            .setInputData(datos)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(applicationContext)
            .enqueueUniqueWork(nombreUnico, ExistingWorkPolicy.KEEP, request)
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceJob.cancel()
    }

    private companion object {
        const val TAG = "TokeMessagingService"
    }
}
