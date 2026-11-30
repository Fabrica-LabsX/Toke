// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import android.content.Context
import com.flabs.cobrate.core.data.ConfiguracionDeVozStore
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.EstadoOperativoStore
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.model.ConfiguracionDeVoz
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.EstadoRelacion
import com.flabs.cobrate.core.model.ModoVoz
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.features.planes.Plan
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

/** Plan de ejecución de voz y notificación derivado de rol, plan y configuración vigente. */
internal data class PlanVozCobro(
    val publicarNotificacion: Boolean,
    val vibrar: Boolean,
    val frase: String?,
    val velocidad: Float,
)

/**
 * Orquestador de avisos al usuario (Android, Voz, Vibración) tras una operación exitosa.
 * CAPA-REALTIME paso 2 + CAPA 65 (P2) + CAPA 75 (P12).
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

    /** Resuelve la frase, velocidad, vibración y si corresponde publicar notificación Android. */
    internal fun prepararPlanVoz(
        configGuardada: ConfiguracionDeVoz,
        plan: Plan?,
        operacion: Operacion,
        accion: AccionAvisoCobro,
    ): PlanVozCobro? {
        if (accion == AccionAvisoCobro.OMITIR) return null
        val configEfectiva = if (PlanLogica.puedeVozBasica(plan)) configGuardada
        else configGuardada.copy(modo = ModoVoz.CAUTELOSO)
        val publicarNotificacion = accion == AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR
        val hablar = when (accion) {
            AccionAvisoCobro.SOLO_VOZ_DUENO -> configGuardada.escucharMisCobros
            AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR -> configGuardada.activada
            AccionAvisoCobro.OMITIR -> false
        }
        val frase = if (hablar) {
            val billetera = operacion.metodoPago?.name?.lowercase()?.replaceFirstChar { it.uppercase() }
            val cliente = operacion.pagador
                ?: PagadorExtractor.resolverPagadorDesdeSnapshot(
                    operacion.notifSnapshotTitulo,
                    operacion.notifSnapshotTexto
                )
            VoicePhraseBuilder.construirFrase(
                config = configEfectiva,
                monto = operacion.monto,
                cliente = cliente,
                billetera = billetera,
            )
        } else null
        return PlanVozCobro(
            publicarNotificacion = publicarNotificacion,
            vibrar = configEfectiva.vibrarAlAnunciar && (publicarNotificacion || hablar),
            frase = frase,
            velocidad = configEfectiva.velocidad,
        )
    }

    /**
     * Dispara los avisos correspondientes para una operación y devuelve un [ResultadoNotificacion]
     * explícito para coordinar reintentos y deduplicación entre FCM y Realtime.
     * Solo notifica cuando [esEventoEnVivo] es true (INSERT Realtime, push FCM o detección local) y dentro de 10 min.
     */
    fun notificar(
        context: Context,
        operacion: Operacion,
        esEventoEnVivo: Boolean = true,
        ahoraMs: Long = System.currentTimeMillis(),
        detectadoEnEsteDispositivo: Boolean = false,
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

        val esDueno = NegocioStore.negocios.value
            .find { it.id == operacion.negocioId }?.dueñoCuentaId == cuentaId
        val relacion = RelacionCuentaNegocioStore.relaciones.value.find {
            it.cuentaId == cuentaId && it.negocioId == operacion.negocioId
        }
        if (!esDueno && relacion?.estado != EstadoRelacion.ACTIVA) {
            LogSeguro.d(TAG, "Notificación omitida ($opTag): relación=${relacion?.estado}")
            return ResultadoNotificacion.RELACION_INACTIVA
        }

        val configGuardada = ConfiguracionDeVozStore.configuracion.value
        val accion = DestinatarioAviso.decidirAviso(
            esDuenoDelNegocio = esDueno,
            escucharMisCobrosDueno = configGuardada.escucharMisCobros,
            detectadoEnEsteDispositivo = detectadoEnEsteDispositivo,
        )
        if (accion == AccionAvisoCobro.OMITIR) {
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

        val planNegocio = PlanStore.estadoPara(operacion.negocioId)?.plan ?: PlanStore.plan
        val modoCauteloso = configGuardada.modo == ModoVoz.CAUTELOSO ||
            !PlanLogica.puedeVozBasica(planNegocio)

        if (accion == AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR) {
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

            com.flabs.cobrate.features.operaciones.AsignacionPreferencia.init(context)
            val trabajadoresLocalesActivos = RelacionCuentaNegocioStore.relaciones.value.count {
                it.negocioId == operacion.negocioId &&
                    it.rol == com.flabs.cobrate.core.model.RolCuentaNegocio.TRABAJADOR &&
                    it.estado == EstadoRelacion.ACTIVA
            }
            val asignacionHabilitada = com.flabs.cobrate.features.operaciones.AsignacionLogica.habilitada(
                localesActivos = trabajadoresLocalesActivos,
                servidor = PlanStore.estadoPara(operacion.negocioId)?.trabajadoresActivos,
                activadaPorElDueno = com.flabs.cobrate.features.operaciones.AsignacionPreferencia.activada(operacion.negocioId),
            )

            val contenido = NotificacionesInternas.notificacionCobro(
                operacion = operacion,
                modoCauteloso = modoCauteloso,
                asignacionHabilitada = asignacionHabilitada
            )

            runCatching {
                AndroidNotifier.mostrarCobro(context, contenido.titulo, contenido.texto, operacion.id)
                LogSeguro.d(TAG, "Notificación publicada en Android ($opTag, estado=${operacion.estado})")
            }.onFailure { err ->
                LogSeguro.w(TAG, "Error publicando notificación Android ($opTag); la operación permanece guardada", err)
            }
        }

        RegistroAvisos.marcarCompletado(operacion.id)

        // Voz y Vibración (CAPA 14+ / CAPA 66 P3 / CAPA 75 P12)
        val planVoz = prepararPlanVoz(configGuardada, planNegocio, operacion, accion)
        if (planVoz != null) {
            if (planVoz.vibrar) {
                runCatching { vibrar(context) }
                    .onFailure { LogSeguro.w(TAG, "Error al vibrar ($opTag)", it) }
            }
            if (planVoz.frase != null) {
                runCatching {
                    obtenerSpeaker(context).hablar(planVoz.frase, planVoz.velocidad)
                    if (accion == AccionAvisoCobro.SOLO_VOZ_DUENO) {
                        LogSeguro.d(TAG, "Voz local de dueño reproducida sin notificación ($opTag)")
                    }
                }.onFailure { err ->
                    LogSeguro.w(TAG, "Error al reproducir voz ($opTag); la operación permanece guardada", err)
                }
            }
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
