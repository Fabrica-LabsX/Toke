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

/** Categoría de alto nivel del resultado de notificación para coordinar reintentos y deduplicación. */
enum class CategoriaResultadoNotificacion {
    PUBLICADA,
    OMITIDA_INTENCIONALMENTE,
    FALLO_REINTENTABLE,
}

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
    OPERACION_HISTORICA,
    CARGA_NO_VIVA,
    SIN_PERMISO_NOTIFICACIONES,
    CANAL_SILENCIADO,
    FALLO_REINTENTABLE,
}

val ResultadoNotificacion.categoria: CategoriaResultadoNotificacion
    get() = when (this) {
        ResultadoNotificacion.MOSTRADA -> CategoriaResultadoNotificacion.PUBLICADA
        ResultadoNotificacion.FALLO_REINTENTABLE,
        ResultadoNotificacion.SIN_SESION -> CategoriaResultadoNotificacion.FALLO_REINTENTABLE
        ResultadoNotificacion.DUPLICADO,
        ResultadoNotificacion.APAGADO,
        ResultadoNotificacion.RELACION_INACTIVA,
        ResultadoNotificacion.NO_DESTINATARIO,
        ResultadoNotificacion.ESTADO_NO_NOTIFICABLE,
        ResultadoNotificacion.OPERACION_ANTIGUA,
        ResultadoNotificacion.OPERACION_HISTORICA,
        ResultadoNotificacion.CARGA_NO_VIVA,
        ResultadoNotificacion.SIN_PERMISO_NOTIFICACIONES,
        ResultadoNotificacion.CANAL_SILENCIADO -> CategoriaResultadoNotificacion.OMITIDA_INTENCIONALMENTE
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
        negocioVozActiva: Boolean = true,
        nombreNegocio: String? = null,
        modoVozNegocio: ModoVoz? = null,
        velocidadVozNegocio: Float? = null,
    ): PlanVozCobro? {
        if (accion == AccionAvisoCobro.OMITIR) return null
        val configEfectivaBase = if (PlanLogica.puedeVozBasica(plan)) configGuardada
        else configGuardada.copy(modo = ModoVoz.CAUTELOSO)
        val configEfectiva = if (accion == AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR) {
            configEfectivaBase.copy(
                modo = modoVozNegocio ?: configEfectivaBase.modo,
                velocidad = velocidadVozNegocio ?: configEfectivaBase.velocidad,
            )
        } else configEfectivaBase
        val publicarNotificacion = accion == AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR
        val hablar = when (accion) {
            AccionAvisoCobro.SOLO_VOZ_DUENO -> configGuardada.escucharMisCobros
            AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR ->
                negocioVozActiva && configGuardada.estaActivadaParaNegocio(operacion.negocioId)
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
                negocio = nombreNegocio,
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
        propietarioReserva: String? = null,
    ): ResultadoNotificacion {
        if (operacion.historica) return ResultadoNotificacion.OPERACION_HISTORICA
        RegistroAvisos.init(context)
        return notificarInterno(
            operacion = operacion,
            esEventoEnVivo = esEventoEnVivo,
            ahoraMs = ahoraMs,
            detectadoEnEsteDispositivo = detectadoEnEsteDispositivo,
            propietarioReserva = propietarioReserva,
            permisoConcedido = { PermisoPublicarNotificaciones.estaConcedido(context) },
            estadoCanal = { AndroidNotifier.diagnosticarCanalCobros(context) },
            asignacionHabilitadaFn = { negocioId, trabajadoresLocalesActivos ->
                com.flabs.cobrate.features.operaciones.AsignacionPreferencia.init(context)
                com.flabs.cobrate.features.operaciones.AsignacionLogica.habilitada(
                    localesActivos = trabajadoresLocalesActivos,
                    servidor = PlanStore.estadoPara(negocioId)?.trabajadoresActivos,
                    activadaPorElDueno = com.flabs.cobrate.features.operaciones.AsignacionPreferencia.activada(negocioId),
                )
            },
            publicarNotificacion = { titulo, texto, opId ->
                AndroidNotifier.mostrarCobro(context, titulo, texto, opId)
            },
            vibrarFn = { vibrar(context) },
            hablarFn = { frase, velocidad -> obtenerSpeaker(context).hablar(frase, velocidad) },
        )
    }

    /**
     * Núcleo testeable de [notificar] con adquisición atómica de deduplicación compartida,
     * clasificación terminal de publicaciones/omisiones y liberación garantizada de `enCurso`
     * ante cualquier fallo reintentable o excepción.
     */
    internal fun notificarInterno(
        operacion: Operacion,
        esEventoEnVivo: Boolean = true,
        ahoraMs: Long = System.currentTimeMillis(),
        detectadoEnEsteDispositivo: Boolean = false,
        propietarioReserva: String? = null,
        nombreNegocio: String? = NegocioStore.buscarPorId(operacion.negocioId)?.nombre,
        permisoConcedido: () -> Boolean,
        estadoCanal: () -> AndroidNotifier.EstadoCanalCobros,
        asignacionHabilitadaFn: (negocioId: String, trabajadoresLocalesActivos: Int) -> Boolean = { _, locales ->
            com.flabs.cobrate.features.operaciones.AsignacionLogica.habilitada(
                localesActivos = locales,
                servidor = PlanStore.estadoPara(operacion.negocioId)?.trabajadoresActivos,
                activadaPorElDueno = true,
            )
        },
        publicarNotificacion: (titulo: String, texto: String, operacionId: String) -> Unit,
        vibrarFn: () -> Unit = {},
        hablarFn: (frase: String, velocidad: Float) -> Unit = { _, _ -> },
    ): ResultadoNotificacion {
        val opTag = operacion.id.take(8)

        if (operacion.historica) return ResultadoNotificacion.OPERACION_HISTORICA

        if (!esEventoEnVivo) {
            LogSeguro.d(TAG, "Notificación omitida ($opTag): carga inicial/sincronización, no evento en vivo")
            return ResultadoNotificacion.CARGA_NO_VIVA
        }

        val owner = propietarioReserva ?: RegistroAvisos.PROPIETARIO_DEFECTO
        val adquirido = if (propietarioReserva != null) {
            RegistroAvisos.reclamarOIniciar(operacion.id, owner)
        } else {
            RegistroAvisos.intentarIniciar(operacion.id, owner)
        }
        if (!adquirido) {
            LogSeguro.d(TAG, "Deduplicación aplicada ($opTag): ya procesada o en curso")
            return ResultadoNotificacion.DUPLICADO
        }

        var resultadoTerminal = false
        try {
            if (!esOperacionRecienteParaAviso(operacion, ahoraMs)) {
                LogSeguro.d(TAG, "Notificación omitida ($opTag): operación supera ventana de 10 min")
                RegistroAvisos.marcarOmitida(operacion.id)
                resultadoTerminal = true
                return ResultadoNotificacion.OPERACION_ANTIGUA
            }

            if (!EstadoOperativoStore.encendido.value) {
                LogSeguro.d(TAG, "Notificación omitida ($opTag): TOKE apagado")
                RegistroAvisos.marcarOmitida(operacion.id)
                resultadoTerminal = true
                return ResultadoNotificacion.APAGADO
            }

            val cuentaId = CuentaStore.sesionActual.value?.id
            if (cuentaId == null) {
                LogSeguro.w(TAG, "Notificación omitida temporalmente ($opTag): sin sesión activa", null)
                return ResultadoNotificacion.SIN_SESION
            }

            val negocioOperacion = NegocioStore.negocios.value.find { it.id == operacion.negocioId }
            val esDueno = negocioOperacion?.dueñoCuentaId == cuentaId
            val negocioVozActiva = negocioOperacion?.vozActiva ?: true
            val relacion = RelacionCuentaNegocioStore.relaciones.value.find {
                it.cuentaId == cuentaId && it.negocioId == operacion.negocioId
            }
            if (!esDueno && relacion?.estado != EstadoRelacion.ACTIVA) {
                LogSeguro.d(TAG, "Notificación omitida ($opTag): relación=${relacion?.estado}")
                RegistroAvisos.marcarOmitida(operacion.id)
                resultadoTerminal = true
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
                RegistroAvisos.marcarOmitida(operacion.id)
                resultadoTerminal = true
                return ResultadoNotificacion.NO_DESTINATARIO
            }

            if (operacion.estado != EstadoOperacion.ASIGNADA && operacion.estado != EstadoOperacion.SIN_ASIGNAR) {
                LogSeguro.d(TAG, "Notificación omitida ($opTag): estado=${operacion.estado}")
                RegistroAvisos.marcarOmitida(operacion.id)
                resultadoTerminal = true
                return ResultadoNotificacion.ESTADO_NO_NOTIFICABLE
            }

            val planNegocio = PlanStore.estadoPara(operacion.negocioId)?.plan ?: PlanStore.plan
            val modoCauteloso = configGuardada.modo == ModoVoz.CAUTELOSO ||
                !PlanLogica.puedeVozBasica(planNegocio)

            if (accion == AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR) {
                if (!permisoConcedido()) {
                    LogSeguro.w(TAG, "Permiso POST_NOTIFICATIONS denegado ($opTag)", null)
                    RegistroAvisos.marcarOmitida(operacion.id)
                    resultadoTerminal = true
                    return ResultadoNotificacion.SIN_PERMISO_NOTIFICACIONES
                }

                when (estadoCanal()) {
                    AndroidNotifier.EstadoCanalCobros.NOTIFICACIONES_DESACTIVADAS -> {
                        LogSeguro.w(TAG, "Notificaciones deshabilitadas en sistema ($opTag)", null)
                        RegistroAvisos.marcarOmitida(operacion.id)
                        resultadoTerminal = true
                        return ResultadoNotificacion.SIN_PERMISO_NOTIFICACIONES
                    }
                    AndroidNotifier.EstadoCanalCobros.CANAL_SILENCIADO -> {
                        LogSeguro.w(TAG, "Canal de cobros silenciado por el usuario en Android ($opTag)", null)
                        RegistroAvisos.marcarOmitida(operacion.id)
                        resultadoTerminal = true
                        return ResultadoNotificacion.CANAL_SILENCIADO
                    }
                    AndroidNotifier.EstadoCanalCobros.HABILITADO -> Unit
                }

                val trabajadoresLocalesActivos = RelacionCuentaNegocioStore.relaciones.value.count {
                    it.negocioId == operacion.negocioId &&
                        it.rol == com.flabs.cobrate.core.model.RolCuentaNegocio.TRABAJADOR &&
                        it.estado == EstadoRelacion.ACTIVA
                }
                val asignacionHabilitada = asignacionHabilitadaFn(operacion.negocioId, trabajadoresLocalesActivos)

                val contenido = NotificacionesInternas.notificacionCobro(
                    operacion = operacion,
                    modoCauteloso = modoCauteloso,
                    asignacionHabilitada = asignacionHabilitada,
                    nombreNegocio = nombreNegocio,
                )

                try {
                    publicarNotificacion(contenido.titulo, contenido.texto, operacion.id)
                    LogSeguro.d(TAG, "Notificación publicada en Android ($opTag, estado=${operacion.estado})")
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (e: SecurityException) {
                    LogSeguro.w(TAG, "Sin permiso POST_NOTIFICATIONS al publicar ($opTag)", e)
                    RegistroAvisos.marcarOmitida(operacion.id)
                    resultadoTerminal = true
                    return ResultadoNotificacion.SIN_PERMISO_NOTIFICACIONES
                } catch (err: Throwable) {
                    LogSeguro.w(TAG, "Error publicando notificación Android ($opTag); se habilita reintento", err)
                    return ResultadoNotificacion.FALLO_REINTENTABLE
                }
            }

            RegistroAvisos.marcarPublicada(operacion.id)
            resultadoTerminal = true

            // Voz y Vibración (CAPA 14+ / CAPA 66 P3 / CAPA 75 P12)
            val planVoz = prepararPlanVoz(
                configGuardada,
                planNegocio,
                operacion,
                accion,
                negocioVozActiva,
                nombreNegocio,
                negocioOperacion?.modoVoz,
                negocioOperacion?.velocidadVoz,
            )
            if (planVoz != null) {
                if (planVoz.vibrar) {
                    runCatching { vibrarFn() }
                        .onFailure { LogSeguro.w(TAG, "Error al vibrar ($opTag)", it) }
                }
                if (planVoz.frase != null) {
                    runCatching {
                        hablarFn(planVoz.frase, planVoz.velocidad)
                        if (accion == AccionAvisoCobro.SOLO_VOZ_DUENO) {
                            LogSeguro.d(TAG, "Voz local de dueño reproducida sin notificación ($opTag)")
                        }
                    }.onFailure { err ->
                        LogSeguro.w(TAG, "Error al reproducir voz ($opTag); la operación permanece guardada", err)
                    }
                }
            }

            return ResultadoNotificacion.MOSTRADA
        } finally {
            if (!resultadoTerminal) {
                RegistroAvisos.liberarEnCurso(operacion.id, owner)
            }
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
