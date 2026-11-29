// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import android.content.Context
import com.flabs.cobrate.core.data.ConfiguracionDeVozStore
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.EstadoOperativoStore
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.EstadoRelacion
import com.flabs.cobrate.core.model.ModoVoz
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.features.planes.PlanLogica
import com.flabs.cobrate.features.planes.PlanStore

/** Resultado explícito de intentar publicar el aviso de una operación. */
enum class ResultadoNotificacion {
    MOSTRADA,
    DUPLICADO,
    APAGADO,
    SIN_SESION,
    RELACION_INACTIVA,
    NO_DESTINATARIO,
    ESTADO_NO_NOTIFICABLE,
    OPERACION_ANTIGUA,
    CARGA_NO_VIVA,
    SIN_PERMISO_NOTIFICACIONES,
    CANAL_SILENCIADO,
}

/**
 * Orquestador de avisos al usuario (Android, Voz, Vibración) tras una operación exitosa.
 * CAPA-REALTIME paso 2 + CAPA 65 (P2).
 */
object OperationNotifier {
    private const val TAG = "OperationNotifier"
    const val VENTANA_AVISO_MS: Long = 10 * 60 * 1000L

    private var ttsSpeaker: TtsSpeaker? = null

    /** Verifica si la operación está dentro de la ventana de [VENTANA_AVISO_MS] (10 min). */
    internal fun esOperacionRecienteParaAviso(
        operacion: Operacion,
        ahoraMs: Long = System.currentTimeMillis()
    ): Boolean {
        val marcaCreacion = operacion.fechaCreacion ?: operacion.fechaHora
        return (ahoraMs - marcaCreacion) <= VENTANA_AVISO_MS
    }

    /**
     * Dispara los avisos correspondientes para una operación y devuelve un [ResultadoNotificacion]
     * explícito para coordinar reintentos y deduplicación entre FCM y Realtime.
     * Solo notifica cuando [esEventoEnVivo] es true (INSERT Realtime o push FCM) y dentro de 10 min.
     */
    fun notificar(
        context: Context,
        operacion: Operacion,
        esEventoEnVivo: Boolean = true,
        ahoraMs: Long = System.currentTimeMillis()
    ): ResultadoNotificacion {
        val opTag = operacion.id.take(8)
        RegistroAvisos.init(context)

        if (!esEventoEnVivo) {
            LogSeguro.d(TAG, "Notificación omitida ($opTag): carga inicial/sincronización, no evento en vivo")
            return ResultadoNotificacion.CARGA_NO_VIVA
        }

        if (!esOperacionRecienteParaAviso(operacion, ahoraMs)) {
            LogSeguro.d(TAG, "Notificación omitida ($opTag): operación supera ventana de 10 min")
            return ResultadoNotificacion.OPERACION_ANTIGUA
        }

        if (!EstadoOperativoStore.encendido.value) {
            LogSeguro.d(TAG, "Notificación omitida ($opTag): TOKE apagado")
            return ResultadoNotificacion.APAGADO
        }

        val cuentaId = CuentaStore.sesionActual.value?.id
        if (cuentaId == null) {
            LogSeguro.w(TAG, "Notificación omitida ($opTag): sin sesión activa", null)
            return ResultadoNotificacion.SIN_SESION
        }

        val relacion = RelacionCuentaNegocioStore.relaciones.value.find {
            it.cuentaId == cuentaId && it.negocioId == operacion.negocioId
        }
        if (relacion?.estado != EstadoRelacion.ACTIVA) {
            LogSeguro.d(TAG, "Notificación omitida ($opTag): relación=${relacion?.estado}")
            return ResultadoNotificacion.RELACION_INACTIVA
        }

        // El "pago confirmado" (notificación y voz) es para el trabajador o colaborador; el dueño solo
        // recibe los avisos de "esperando red" y "cobro no enviado".
        val esDueno = NegocioStore.negocios.value
            .find { it.id == operacion.negocioId }?.dueñoCuentaId == cuentaId
        if (!DestinatarioAviso.avisaPagoConfirmado(esDueno)) {
            LogSeguro.d(TAG, "Notificación omitida ($opTag): dueño del negocio")
            return ResultadoNotificacion.NO_DESTINATARIO
        }

        if (operacion.estado != EstadoOperacion.ASIGNADA && operacion.estado != EstadoOperacion.SIN_ASIGNAR) {
            LogSeguro.d(TAG, "Notificación omitida ($opTag): estado=${operacion.estado}")
            return ResultadoNotificacion.ESTADO_NO_NOTIFICABLE
        }

        if (RegistroAvisos.yaCompletado(operacion.id)) {
            LogSeguro.d(TAG, "Deduplicación aplicada ($opTag): ya notificada")
            return ResultadoNotificacion.DUPLICADO
        }

        if (!PermisoPublicarNotificaciones.estaConcedido(context)) {
            LogSeguro.w(TAG, "Permiso POST_NOTIFICATIONS denegado ($opTag)", null)
            return ResultadoNotificacion.SIN_PERMISO_NOTIFICACIONES
        }

        when (AndroidNotifier.diagnosticarCanalCobros(context)) {
            AndroidNotifier.EstadoCanalCobros.NOTIFICACIONES_DESACTIVADAS -> {
                LogSeguro.w(TAG, "Notificaciones deshabilitadas en sistema ($opTag)", null)
                return ResultadoNotificacion.SIN_PERMISO_NOTIFICACIONES
            }
            AndroidNotifier.EstadoCanalCobros.CANAL_SILENCIADO -> {
                LogSeguro.w(TAG, "Canal de cobros silenciado por el usuario en Android ($opTag)", null)
                return ResultadoNotificacion.CANAL_SILENCIADO
            }
            AndroidNotifier.EstadoCanalCobros.HABILITADO -> Unit
        }

        val monto = operacion.monto
        val modoCauteloso = ConfiguracionDeVozStore.configuracion.value.modo == ModoVoz.CAUTELOSO ||
            !PlanLogica.puedeVozBasica(PlanStore.plan)

        com.flabs.cobrate.features.operaciones.AsignacionPreferencia.init(context)
        val trabajadoresLocalesActivos = RelacionCuentaNegocioStore.relaciones.value.count {
            it.negocioId == operacion.negocioId &&
                it.rol == com.flabs.cobrate.core.model.RolCuentaNegocio.TRABAJADOR &&
                it.estado == EstadoRelacion.ACTIVA
        }
        val asignacionHabilitada = com.flabs.cobrate.features.operaciones.AsignacionLogica.habilitada(
            localesActivos = trabajadoresLocalesActivos,
            servidor = PlanStore.estado.value?.trabajadoresActivos,
            activadaPorElDueno = com.flabs.cobrate.features.operaciones.AsignacionPreferencia.activada(operacion.negocioId),
        )

        val contenido = NotificacionesInternas.notificacionCobro(
            operacion = operacion,
            modoCauteloso = modoCauteloso,
            asignacionHabilitada = asignacionHabilitada
        )

        AndroidNotifier.mostrarCobro(context, contenido.titulo, contenido.texto, operacion.id)
        RegistroAvisos.marcarCompletado(operacion.id)
        LogSeguro.d(TAG, "Notificación publicada en Android ($opTag, estado=${operacion.estado})")

        // Voz y Vibración (CAPA 14+ / CAPA 66 P3)
        val configGuardada = ConfiguracionDeVozStore.configuracion.value
        val config = if (PlanLogica.puedeVozBasica(PlanStore.plan)) configGuardada
        else configGuardada.copy(modo = ModoVoz.CAUTELOSO)
        if (config.vibrarAlAnunciar) {
            vibrar(context)
        }

        if (config.activada) {
            val billetera = operacion.metodoPago?.name?.lowercase()?.replaceFirstChar { it.uppercase() }
            val cliente = operacion.pagador
                ?: PagadorExtractor.resolverPagadorDesdeSnapshot(
                    operacion.notifSnapshotTitulo,
                    operacion.notifSnapshotTexto
                )
            val frase = VoicePhraseBuilder.construirFrase(
                config = config,
                monto = monto,
                cliente = cliente,
                billetera = billetera
            )
            obtenerSpeaker(context).hablar(frase, config.velocidad)
        }

        return ResultadoNotificacion.MOSTRADA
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
