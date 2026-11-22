// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import android.content.Context
import android.util.Log
import com.flabs.cobrate.core.data.ConfiguracionDeVozStore
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.EstadoOperativoStore
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.EstadoRelacion
import com.flabs.cobrate.core.model.ModoVoz
import com.flabs.cobrate.core.model.Operacion

/**
 * Orquestador de avisos al usuario (Android, Voz, Vibración) tras una operación exitosa.
 * CAPA-REALTIME paso 2.
 *
 * Centraliza la lógica que antes vivía solo en TokeNotificationListenerService
 * para que pueda ser invocada también por RealtimeSyncManager ante eventos remotos.
 */
object OperationNotifier {
    private const val TAG = "OperationNotifier"

    // Ids de notificaciones internas (CAPA 13).
    private const val NOTIF_PAGO_ASIGNADO = 1001
    private const val NOTIF_PAGO_SIN_ASIGNAR = 1002

    private var ttsSpeaker: TtsSpeaker? = null

    /**
     * Dispara los avisos correspondientes para una operación.
     * Evita duplicar lógica entre el detector local y el listener remoto.
     */
    fun notificar(context: Context, operacion: Operacion) {
        if (!EstadoOperativoStore.encendido.value) {
            LogSeguro.d(TAG, "Notificación omitida porque TOKE está apagado a nivel global")
            return
        }

        // C10: Solo notificamos si la relación del usuario con este negocio es ACTIVA.
        // Si está PAUSADA o EXPULSADA, el evento se procesa en el Store pero no se alerta al usuario.
        val cuentaId = CuentaStore.sesionActual.value?.id ?: return
        val relacion = RelacionCuentaNegocioStore.relaciones.value.find { 
            it.cuentaId == cuentaId && it.negocioId == operacion.negocioId 
        }
        
        if (relacion?.estado != EstadoRelacion.ACTIVA) {
            LogSeguro.d(TAG, "Notificación omitida por estado de relación: ${relacion?.estado}")
            return
        }

        // El "pago confirmado" (notificación y voz) es para el trabajador o colaborador; el dueño solo
        // recibe los avisos de "esperando red" y "cobro no enviado", que salen de otro lado.
        val esDueno = com.flabs.cobrate.core.data.NegocioStore.negocios.value
            .find { it.id == operacion.negocioId }?.dueñoCuentaId == cuentaId
        if (!DestinatarioAviso.avisaPagoConfirmado(esDueno)) {
            LogSeguro.d(TAG, "Pago confirmado no se avisa al dueño del negocio")
            return
        }

        val monto = operacion.monto
        val modoCauteloso = ConfiguracionDeVozStore.configuracion.value.modo == ModoVoz.CAUTELOSO ||
            !com.flabs.cobrate.features.planes.PlanLogica.puedeVozBasica(com.flabs.cobrate.features.planes.PlanStore.plan)

        // 1. Notificación de Android (CAPA 13)
        when (operacion.estado) {
            EstadoOperacion.ASIGNADA -> {
                val contenido = NotificacionesInternas.notificacionPagoAsignado(monto, modoCauteloso)
                AndroidNotifier.mostrar(context, contenido.titulo, contenido.texto, NOTIF_PAGO_ASIGNADO)
            }
            EstadoOperacion.SIN_ASIGNAR -> {
                val contenido = NotificacionesInternas.notificacionPagoSinAsignar(monto, modoCauteloso)
                AndroidNotifier.mostrar(context, contenido.titulo, contenido.texto, NOTIF_PAGO_SIN_ASIGNAR)
            }
            else -> return
        }

        // 2. Voz y Vibración (CAPA 14+)
        val configGuardada = ConfiguracionDeVozStore.configuracion.value
        // En el plan Free la voz es Cauteloso aunque quedara guardado otro modo.
        val config = if (com.flabs.cobrate.features.planes.PlanLogica.puedeVozBasica(com.flabs.cobrate.features.planes.PlanStore.plan)) configGuardada
        else configGuardada.copy(modo = com.flabs.cobrate.core.model.ModoVoz.CAUTELOSO)
        if (config.vibrarAlAnunciar) {
            vibrar(context)
        }
        
        if (config.activada) {
            val billetera = operacion.metodoPago?.name?.lowercase()?.replaceFirstChar { it.uppercase() }
            val frase = VoicePhraseBuilder.construirFrase(config, monto, billetera = billetera)
            obtenerSpeaker(context).hablar(frase, config.velocidad)
        }
    }

    private fun obtenerSpeaker(context: Context): TtsSpeaker {
        if (ttsSpeaker == null) {
            ttsSpeaker = TtsSpeaker(context.applicationContext)
        }
        return ttsSpeaker!!
    }

    /** Libera recursos si es necesario (ej. al cerrar la app). */
    fun liberar() {
        ttsSpeaker?.liberar()
        ttsSpeaker = null
    }
}
