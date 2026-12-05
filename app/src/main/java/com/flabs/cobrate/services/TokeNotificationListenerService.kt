// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.services

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.flabs.cobrate.core.data.AlertaStore
import com.flabs.cobrate.core.data.ConfiguracionDeVozStore
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.EstadoOperativoStore
import com.flabs.cobrate.core.data.EstadoServiciosStore
import com.flabs.cobrate.core.data.EstadoSesion
import com.flabs.cobrate.core.data.EstadoSincronizacionRemota
import com.flabs.cobrate.core.data.InMemoryOperationStore
import com.flabs.cobrate.core.data.InvitacionStore
import com.flabs.cobrate.core.data.MetodoDeCobroStore
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.data.SupabaseAuthBridge
import com.flabs.cobrate.core.logic.AndroidNotifier
import com.flabs.cobrate.core.logic.AppsDePagoConfiables
import com.flabs.cobrate.core.logic.AssignmentEngine
import com.flabs.cobrate.core.logic.LogSeguro
import com.flabs.cobrate.core.logic.MapeoAppsMetodoDeCobro
import com.flabs.cobrate.core.logic.NivelConfianzaParseo
import com.flabs.cobrate.core.logic.NotificationParser
import com.flabs.cobrate.core.logic.OperationNotifier
import com.flabs.cobrate.core.logic.PermisosChecker
import com.flabs.cobrate.core.logic.ResultadoParseo
import com.flabs.cobrate.core.model.CambioDeEstado
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.EstadoRelacion
import com.flabs.cobrate.core.model.EventoDeNotificacion
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.RolCuentaNegocio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * NotificationListenerService de TOKE (CAPA 6b+).
 */
class TokeNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var sessionMonitorJob: Job? = null
    private var contextReadyMonitorJob: Job? = null
    private var sessionJob: Job? = null
    @Volatile private var currentSessionUid: String? = null
    @Volatile private var serviceDestroyed = false

    override fun onCreate() {
        super.onCreate()
        serviceDestroyed = false
        LogSeguro.d(TAG, "[DIAG] onCreate() pid=${Process.myPid()} t=${marcaTiempo()}")
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        serviceDestroyed = false

        val eraRebindPendiente = coordinadorReconexion.onConnected()
        LogSeguro.d(
            TAG,
            "LISTENER_CONNECTED pid=${Process.myPid()} t=${marcaTiempo()} pendientes=${bufferPendientes.cantidadPendiente()}"
        )
        if (eraRebindPendiente) {
            LogSeguro.d(TAG, "LISTENER_REBIND_CONFIRMED pid=${Process.myPid()} t=${marcaTiempo()}")
        }

        // Cancelar monitores anteriores si existían (idempotencia en reconexiones)
        sessionMonitorJob?.cancel()
        contextReadyMonitorJob?.cancel()
        sessionJob?.cancel()

        instance = this
        sessionJob = SupervisorJob()

        inicializarStores(this)
        currentSessionUid = CuentaStore.sesionActual.value?.id

        iniciarMonitoreoSesion()
        iniciarMonitoreoContextoListo()
        recuperarNotificacionesActivasRecientes()
    }

    private fun inicializarStores(context: Context) {
        EstadoOperativoStore.init(context)
        com.flabs.cobrate.core.logic.NetworkMonitor.init(context)
        com.flabs.cobrate.core.data.OperacionPendienteStore.init(context)
        CuentaStore.init(context)
        NegocioStore.init(context)
        RelacionCuentaNegocioStore.init(context)
        InvitacionStore.init(context)
        AlertaStore.init(context)
        InMemoryOperationStore.init(context)
        ConfiguracionDeVozStore.init(context)
        com.flabs.cobrate.core.logic.RegistroAvisos.init(context)
        MetodoDeCobroStore.init(context)
        EstadoServiciosStore.init(context)
    }

    /**
     * Observa los cambios de sesión en CuentaStore para invalidar el trabajo del servicio
     * si el usuario cambia (aislamiento A -> B) y descartar eventos pendientes de otra sesión.
     */
    private fun iniciarMonitoreoSesion() {
        sessionMonitorJob?.cancel()
        sessionMonitorJob = serviceScope.launch {
            CuentaStore.sesionActual.collect { cuenta ->
                val nuevoUid = cuenta?.id
                if (nuevoUid != currentSessionUid) {
                    LogSeguro.d(
                        TAG,
                        "[SESSION] Cambio de sesión: ${currentSessionUid?.take(6)} -> ${nuevoUid?.take(6)}"
                    )
                    sessionJob?.cancel()
                    sessionJob = SupervisorJob()
                    currentSessionUid = nuevoUid
                    val descartadas = bufferPendientes.descartarPorCambioSesion(nuevoUid)
                    descartadas.forEach { corrId ->
                        LogSeguro.d(TAG, "NOTIFICATION_CONTEXT_DISCARDED corr=$corrId motivo=cambio_de_sesion")
                    }
                    if (nuevoUid != null) {
                        intentarDrenarPendientes()
                    }
                }
            }
        }
    }

    /**
     * Observa cuando los Stores indispensables terminan de inicializarse para drenar
     * cualquier notificación retenida temporalmente en memoria.
     */
    private fun iniciarMonitoreoContextoListo() {
        contextReadyMonitorJob?.cancel()
        contextReadyMonitorJob = serviceScope.launch {
            combine(
                CuentaStore.sesionActual,
                NegocioStore.listo,
                NegocioStore.negocios,
                RelacionCuentaNegocioStore.listo,
                EstadoServiciosStore.listo,
            ) { cuenta, negListo, _, relListo, servListo ->
                Triple(cuenta?.id, negListo && relListo && servListo, Unit)
            }.collect { (uid, storesListos, _) ->
                if (uid != null && storesListos && bufferPendientes.cantidadPendiente() > 0) {
                    intentarDrenarPendientes()
                }
            }
        }
    }

    override fun onListenerDisconnected() {
        val debeRecuperar = coordinadorReconexion.onDisconnected()
        LogSeguro.w(
            TAG,
            "LISTENER_DISCONNECTED pid=${Process.myPid()} t=${marcaTiempo()} recuperar=$debeRecuperar destroyed=$serviceDestroyed"
        )
        instance = null
        sessionMonitorJob?.cancel()
        sessionMonitorJob = null
        contextReadyMonitorJob?.cancel()
        contextReadyMonitorJob = null
        sessionJob?.cancel()
        sessionJob = null

        if (debeRecuperar && !serviceDestroyed) {
            val appCtx = applicationContext
            serviceScope.launch {
                // Pequeña espera para no competir con una desconexión transitoria del sistema
                delay(1_500L)
                if (!serviceDestroyed && !estaConectado()) {
                    solicitarRebindControlado(appCtx, origen = "onListenerDisconnected")
                }
            }
        }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        LogSeguro.d(TAG, "[DIAG] onDestroy() pid=${Process.myPid()} t=${marcaTiempo()}")
        serviceDestroyed = true
        coordinadorReconexion.onDestroy()
        instance = null
        sessionMonitorJob?.cancel()
        sessionMonitorJob = null
        contextReadyMonitorJob?.cancel()
        contextReadyMonitorJob = null
        sessionJob?.cancel()
        sessionJob = null
        bufferPendientes.limpiarTodo()
        serviceScope.cancel()
        OperationNotifier.liberar()
        super.onDestroy()
    }

    private fun marcaTiempo(): String {
        val formato = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
        return formato.format(java.util.Date())
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val corrId = UUID.randomUUID().toString().take(8)
        val paquete = sbn.packageName
        LogSeguro.d(TAG, "NOTIFICATION_POST_ENTER corr=$corrId pkg=$paquete")

        // REGLA DE SEGURIDAD (CAPA 6c-2): validar origen antes que cualquier otra cosa.
        if (!AppsDePagoConfiables.esFuenteConfiables(paquete)) {
            LogSeguro.d(TAG, "NOTIFICATION_SOURCE_REJECTED corr=$corrId pkg=$paquete motivo=fuente_no_confiable")
            return
        }

        if (paquete == applicationContext.packageName) {
            LogSeguro.d(TAG, "NOTIFICATION_SOURCE_REJECTED corr=$corrId pkg=$paquete motivo=notificacion_propia")
            return
        }
        LogSeguro.d(TAG, "NOTIFICATION_SOURCE_VALID corr=$corrId pkg=$paquete")

        val extras = sbn.notification.extras
        val titulo = extras
            .getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()
            ?.trim()
            .orEmpty()
        val texto = extras
            .getCharSequence(Notification.EXTRA_TEXT)
            ?.toString()
            ?.trim()
            .orEmpty()
        val datosAdicionales = capturarExtras(sbn)

        if (titulo.isEmpty() && texto.isEmpty() && datosAdicionales.isNullOrEmpty()) {
            LogSeguro.d(TAG, "NOTIFICATION_CONTENT_EMPTY corr=$corrId pkg=$paquete motivo=sin_contenido_legible")
            return
        }
        LogSeguro.d(TAG, "NOTIFICATION_CONTENT_AVAILABLE corr=$corrId pkg=$paquete")

        EstadoOperativoStore.init(applicationContext)
        if (!EstadoOperativoStore.encendido.value) {
            LogSeguro.d(TAG, "NOTIFICATION_ABORTED corr=$corrId motivo=toke_apagado")
            return
        }

        val ahoraMs = System.currentTimeMillis()
        val dedupeKey = BufferNotificacionesPendientes.construirClaveDedupe(
            paquete = paquete,
            notifId = sbn.id,
            postTimeMs = sbn.postTime,
            titulo = titulo,
            texto = texto,
        )

        if (bufferPendientes.yaProcesada(dedupeKey, ahoraMs)) {
            LogSeguro.d(TAG, "NOTIFICATION_DUPLICATE_IGNORED corr=$corrId pkg=$paquete")
            return
        }

        val item = NotificacionPendienteContexto(
            corrId = corrId,
            dedupeKey = dedupeKey,
            paquete = paquete,
            titulo = titulo,
            texto = texto,
            datosAdicionales = datosAdicionales,
            postTimeMs = sbn.postTime,
            capturadaEnMs = ahoraMs,
            sesionAlCapturar = currentSessionUid ?: CuentaStore.sesionActual.value?.id,
        )

        when (val estadoCtx = evaluarDisponibilidadContexto()) {
            is EstadoContextoListener.Listo -> {
                LogSeguro.d(
                    TAG,
                    "NOTIFICATION_CONTEXT_READY corr=$corrId uid=${estadoCtx.uid.take(6)} neg=${estadoCtx.negocioContextoId.take(8)}"
                )
                procesarItemConContexto(item, estadoCtx.uid, estadoCtx.negocioContextoId)
            }
            is EstadoContextoListener.Esperando -> {
                val encolado = bufferPendientes.encolarSiNoDuplicada(item, ahoraMs)
                LogSeguro.d(
                    TAG,
                    "NOTIFICATION_CONTEXT_WAITING corr=$corrId motivo=${estadoCtx.motivo} encolado=$encolado pendientes=${bufferPendientes.cantidadPendiente()}"
                )
            }
            is EstadoContextoListener.Invalido -> {
                LogSeguro.d(TAG, "NOTIFICATION_ABORTED corr=$corrId motivo=${estadoCtx.motivo}")
            }
        }
    }

    /**
     * Al reconectar el listener, revisa notificaciones activas recientes en la barra
     * por si algún cobro llegó durante una desconexión transitoria.
     * Solo considera fuentes confiables recientes y aplica deduplicación estricta.
     */
    private fun recuperarNotificacionesActivasRecientes() {
        serviceScope.launch {
            val activas = runCatching { activeNotifications }.getOrNull() ?: return@launch
            if (activas.isEmpty()) return@launch
            val ahoraMs = System.currentTimeMillis()
            for (sbn in activas) {
                val paquete = sbn.packageName
                if (!AppsDePagoConfiables.esFuenteConfiables(paquete)) continue
                if (paquete == applicationContext.packageName) continue
                if ((ahoraMs - sbn.postTime) > VENTANA_RECUPERACION_ACTIVA_MS) continue

                val extras = sbn.notification.extras
                val titulo = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                val texto = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                val datosAdicionales = capturarExtras(sbn)
                if (titulo.isEmpty() && texto.isEmpty() && datosAdicionales.isNullOrEmpty()) continue

                val dedupeKey = BufferNotificacionesPendientes.construirClaveDedupe(
                    paquete = paquete,
                    notifId = sbn.id,
                    postTimeMs = sbn.postTime,
                    titulo = titulo,
                    texto = texto,
                )
                if (bufferPendientes.yaProcesada(dedupeKey, ahoraMs)) continue

                // Si ya existe en memoria una operación muy reciente del mismo método, evitar duplicar.
                val tipoMetodo = MapeoAppsMetodoDeCobro.metodoDeCobroPara(paquete)
                val yaExisteEnStore = tipoMetodo != null && InMemoryOperationStore.operaciones.value.any { op ->
                    op.metodoPago == tipoMetodo &&
                        kotlin.math.abs(op.fechaHora - sbn.postTime) <= VENTANA_DEDUPE_OPERACION_MS
                }
                if (yaExisteEnStore) {
                    bufferPendientes.marcarProcesada(dedupeKey, ahoraMs)
                    continue
                }

                val corrId = UUID.randomUUID().toString().take(8)
                LogSeguro.d(TAG, "NOTIFICATION_ACTIVE_RECOVERY corr=$corrId pkg=$paquete")
                onNotificationPosted(sbn)
            }
        }
    }

    private fun intentarDrenarPendientes() {
        if (bufferPendientes.cantidadPendiente() == 0) return
        val estadoCtx = evaluarDisponibilidadContexto()
        if (estadoCtx !is EstadoContextoListener.Listo) {
            if (estadoCtx is EstadoContextoListener.Invalido) {
                val descartadas = bufferPendientes.limpiarTodo()
                if (descartadas > 0) {
                    LogSeguro.d(TAG, "NOTIFICATION_CONTEXT_CLEARED cantidad=$descartadas motivo=${estadoCtx.motivo}")
                }
            }
            return
        }

        val ahoraMs = System.currentTimeMillis()
        val drenaje = bufferPendientes.drenarVigentes(estadoCtx.uid, ahoraMs)
        drenaje.descartadas.forEach { (corrId, motivo) ->
            LogSeguro.d(TAG, "NOTIFICATION_CONTEXT_DISCARDED corr=$corrId motivo=$motivo")
        }
        drenaje.vigentes.forEach { item ->
            LogSeguro.d(
                TAG,
                "NOTIFICATION_CONTEXT_READY corr=${item.corrId} origen=pendiente uid=${estadoCtx.uid.take(6)} neg=${estadoCtx.negocioContextoId.take(8)}"
            )
            procesarItemConContexto(item, estadoCtx.uid, estadoCtx.negocioContextoId)
        }
    }

    private sealed class EstadoContextoListener {
        data class Listo(val uid: String, val negocioContextoId: String) : EstadoContextoListener()
        data class Esperando(val motivo: String) : EstadoContextoListener()
        data class Invalido(val motivo: String) : EstadoContextoListener()
    }

    private fun evaluarDisponibilidadContexto(): EstadoContextoListener {
        if (!EstadoOperativoStore.encendido.value) {
            return EstadoContextoListener.Invalido("toke_apagado")
        }

        val uid = currentSessionUid ?: CuentaStore.sesionActual.value?.id
        if (uid == null) {
            return when (SupabaseAuthBridge.estadoSesion.value) {
                EstadoSesion.Inicializando -> EstadoContextoListener.Esperando("auth_inicializando")
                is EstadoSesion.Activa -> EstadoContextoListener.Esperando("cuenta_store_cargando")
                is EstadoSesion.FalloDeRefresco -> EstadoContextoListener.Esperando("auth_refrescando")
                EstadoSesion.CerradaPorUsuario, EstadoSesion.SinSesion -> EstadoContextoListener.Invalido("sin_sesion_activa")
            }
        }

        if (!NegocioStore.listo.value || !RelacionCuentaNegocioStore.listo.value || !EstadoServiciosStore.listo.value) {
            return EstadoContextoListener.Esperando("stores_locales_cargando")
        }

        val negocioResuelto = resolverNegocioActual(uid)
        if (negocioResuelto == null) {
            val sincronizando = CuentaStore.estadoSincronizacion.value == EstadoSincronizacionRemota.SINCRONIZANDO
            if (sincronizando || NegocioStore.negocios.value.isEmpty()) {
                return EstadoContextoListener.Esperando("negocios_sincronizando")
            }
            return EstadoContextoListener.Invalido("sin_negocio_elegible")
        }

        return EstadoContextoListener.Listo(uid, negocioResuelto)
    }

    private fun procesarItemConContexto(
        item: NotificacionPendienteContexto,
        uid: String,
        negocioContextoId: String,
    ) {
        if (!EstadoOperativoStore.encendido.value) {
            LogSeguro.d(TAG, "NOTIFICATION_ABORTED corr=${item.corrId} motivo=toke_apagado")
            return
        }

        val activadoServicios = EstadoServiciosStore.estadoDe(negocioContextoId).activado
        if (!activadoServicios) {
            LogSeguro.d(
                TAG,
                "NOTIFICATION_ABORTED corr=${item.corrId} motivo=servicios_desactivados neg=${negocioContextoId.take(8)}"
            )
            return
        }

        val ahoraMs = System.currentTimeMillis()
        if (!bufferPendientes.yaProcesada(item.dedupeKey, ahoraMs)) {
            bufferPendientes.marcarProcesada(item.dedupeKey, ahoraMs)
        } else {
            LogSeguro.d(TAG, "NOTIFICATION_DUPLICATE_IGNORED corr=${item.corrId} pkg=${item.paquete}")
            return
        }

        val evento = EventoDeNotificacion(
            id = UUID.randomUUID().toString(),
            negocioId = negocioContextoId,
            paqueteOrigen = item.paquete,
            titulo = item.titulo,
            texto = item.texto,
            datosAdicionales = item.datosAdicionales,
            fechaHora = item.postTimeMs,
            procesado = false
        )

        // PRI-6: el texto original no se guarda ni se imprime; vive solo en memoria mientras se procesa.
        when (val resultado = NotificationParser.parsear(item.titulo, item.texto, item.paquete, item.datosAdicionales)) {
            is ResultadoParseo.MontoDetectado -> {
                LogSeguro.d(
                    TAG,
                    "PARSER_RESULT corr=${item.corrId} resultado=monto_detectado confianza=${resultado.confianza}"
                )
                if (resultado.confianza == NivelConfianzaParseo.ALTA) {
                    procesarPagoConfianzaAlta(
                        corrId = item.corrId,
                        evento = evento,
                        monto = resultado.monto,
                        pagadorDetectado = resultado.pagador,
                        paquete = item.paquete,
                        sesionAlInicio = uid
                    )
                }
            }
            ResultadoParseo.NoEsPago -> {
                LogSeguro.d(TAG, "PARSER_RESULT corr=${item.corrId} resultado=no_es_pago pkg=${item.paquete}")
            }
        }
    }

    /**
     * CAPA 6c-3 + Objetivo B: maneja un pago detectado con confianza ALTA desde un paquete
     * confiable asegurando que el negocio destino pertenezca al dueño autenticado.
     */
    private fun procesarPagoConfianzaAlta(
        corrId: String,
        evento: EventoDeNotificacion,
        monto: Double,
        pagadorDetectado: String?,
        paquete: String,
        sesionAlInicio: String
    ) {
        val job = sessionJob ?: Job()
        serviceScope.launch(job) {
            val uid = currentSessionUid ?: CuentaStore.sesionActual.value?.id
            if (uid == null || uid != sesionAlInicio) {
                LogSeguro.w(
                    TAG,
                    "BUSINESS_REJECTED corr=$corrId motivo=cambio_o_ausencia_sesion uid=${uid?.take(6)}"
                )
                return@launch
            }

            val tipoMetodo = MapeoAppsMetodoDeCobro.metodoDeCobroPara(paquete)
            val todosNegocios = NegocioStore.negocios.value
            val misNegociosIds = todosNegocios.filter { it.dueñoCuentaId == uid }.map { it.id }

            // Asegurar métodos locales cargados para los negocios propios si el listener arrancó en frío
            for (negId in misNegociosIds) {
                MetodoDeCobroStore.asegurarCargadoLocal(negId)
            }

            val resolucion = ResolucionNegocioCobro.resolver(
                uid = uid,
                todosNegocios = todosNegocios,
                negocioActivoId = NegocioStore.negocioActivoId.value,
                metodosPorNegocio = MetodoDeCobroStore.metodosPorNegocio.value,
                tipoMetodo = tipoMetodo,
            )

            val resuelto = when (resolucion) {
                is ResultadoResolucionNegocio.Resuelto -> resolucion
                is ResultadoResolucionNegocio.Rechazado -> {
                    LogSeguro.w(
                        TAG,
                        "BUSINESS_REJECTED corr=$corrId motivo=${resolucion.motivo} uid=${uid.take(6)}"
                    )
                    return@launch
                }
            }

            val negocioIdResuelto = resuelto.negocioId
            val metodoCobroRealId = resuelto.metodoCobroId

            // Regla 7 (Objetivo B): validación final de propiedad antes de construir/guardar la operación
            val negocioVerificado = NegocioStore.buscarPorId(negocioIdResuelto)
            if (negocioVerificado == null || negocioVerificado.dueñoCuentaId != uid) {
                LogSeguro.w(
                    TAG,
                    "BUSINESS_REJECTED corr=$corrId motivo=validacion_final_propiedad neg=${negocioIdResuelto.take(8)} uid=${uid.take(6)}"
                )
                return@launch
            }

            LogSeguro.d(
                TAG,
                "BUSINESS_RESOLVED corr=$corrId neg=${negocioIdResuelto.take(8)} regla=${resuelto.regla} metodoConfigurado=${metodoCobroRealId != null}"
            )

            val ahoraOperacion = System.currentTimeMillis()
            val pagadorResuelto = pagadorDetectado
                ?: com.flabs.cobrate.core.logic.PagadorExtractor.extraer(evento.titulo, evento.texto)
            val snapshotTitulo = evento.titulo.takeIf { it.isNotBlank() } ?: pagadorResuelto
            val snapshotTexto = evento.texto.ifBlank { evento.datosAdicionales.orEmpty() }.takeIf { it.isNotBlank() }
            val snapshotApp = evento.paqueteOrigen.takeIf { it.isNotBlank() }
            val operacion = Operacion(
                id = UUID.randomUUID().toString(),
                negocioId = negocioIdResuelto,
                trabajadorAsignadoId = null,
                metodoPago = tipoMetodo,
                metodoCobroId = metodoCobroRealId,
                monto = monto,
                estado = EstadoOperacion.SIN_ASIGNAR,
                origen = OrigenOperacion.Detectada(evento.id),
                fechaHora = ahoraOperacion,
                historial = listOf(CambioDeEstado(ahoraOperacion, EstadoOperacion.SIN_ASIGNAR)),
                pagador = pagadorResuelto,
                fechaCreacion = ahoraOperacion,
                notifSnapshotTitulo = snapshotTitulo,
                notifSnapshotTexto = snapshotTexto,
                notifSnapshotApp = snapshotApp
            )

            val trabajadoresActivos = RelacionCuentaNegocioStore.relaciones
                .value
                .filter {
                    it.negocioId == negocioIdResuelto &&
                        it.rol == RolCuentaNegocio.TRABAJADOR &&
                        it.estado == EstadoRelacion.ACTIVA
                }
            val operacionFinal = AssignmentEngine.asignarSiCorresponde(operacion, trabajadoresActivos)

            // Re-verificar sesión y propiedad inmediatamente antes de crear la operación
            val sesionActual = currentSessionUid ?: CuentaStore.sesionActual.value?.id
            val propietarioActual = NegocioStore.buscarPorId(negocioIdResuelto)?.dueñoCuentaId
            if (sesionActual != sesionAlInicio || propietarioActual != sesionAlInicio) {
                LogSeguro.w(
                    TAG,
                    "OPERATION_CREATE_ABORTED corr=$corrId motivo=sesion_o_propiedad_invalida op=${operacionFinal.id.take(8)}"
                )
                return@launch
            }

            LogSeguro.d(
                TAG,
                "OPERATION_CREATE_START corr=$corrId op=${operacionFinal.id.take(8)} neg=${negocioIdResuelto.take(8)}"
            )

            InMemoryOperationStore.agregar(operacionFinal)
                .onSuccess {
                    LogSeguro.d(
                        TAG,
                        "SUPABASE_INSERT_SUCCESS corr=$corrId op=${operacionFinal.id.take(8)}"
                    )
                    runCatching {
                        ConfiguracionDeVozStore.asegurarCargado(this@TokeNotificationListenerService)
                        com.flabs.cobrate.core.logic.RegistroAvisos.asegurarCargado(this@TokeNotificationListenerService)
                        OperationNotifier.notificar(
                            context = this@TokeNotificationListenerService,
                            operacion = operacionFinal,
                            esEventoEnVivo = true,
                            detectadoEnEsteDispositivo = true,
                        )
                    }.onFailure { err ->
                        LogSeguro.w(
                            TAG,
                            "Error no fatal al anunciar operación ${operacionFinal.id.take(8)}; operación ya persistida",
                            err
                        )
                    }
                }
                .onFailure { err ->
                    LogSeguro.e(
                        TAG,
                        "SUPABASE_INSERT_FAILURE corr=$corrId op=${operacionFinal.id.take(8)}",
                        err
                    )
                }

            // Si el método no estaba configurado o activo en el negocio (Regla B)
            if (metodoCobroRealId == null && tipoMetodo != null) {
                LogSeguro.d(
                    TAG,
                    "Notificando al Dueño: método $tipoMetodo no configurado/activo en negocio ${negocioIdResuelto.take(8)}."
                )
                AndroidNotifier.mostrarMetodoNoConfigurado(
                    context = this@TokeNotificationListenerService,
                    tipo = tipoMetodo,
                    existePeroInactivo = false
                )
                val mensaje = "Se detectó un pago por $tipoMetodo, pero no está configurado de forma activa."
                AlertaStore.crear(mensaje, evento.id, negocioIdResuelto, uid, tipoMetodo)
            }
        }
    }

    private fun capturarExtras(sbn: StatusBarNotification): String? {
        val extras = sbn.notification.extras
        val partes = mutableListOf<String>()

        extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim()?.let {
            if (it.isNotEmpty()) partes.add(it)
        }
        extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()?.let {
            if (it.isNotEmpty()) partes.add(it)
        }

        @Suppress("DEPRECATION")
        val lineas = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (lineas != null) {
            val textoLineas = lineas
                .filterNotNull()
                .joinToString("\n") { it.toString().trim() }
                .trim()
            if (textoLineas.isNotEmpty()) partes.add(textoLineas)
        }

        return partes.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        LogSeguro.d(TAG, "NOTIFICATION_REMOVED pkg=${sbn.packageName} id=${sbn.id}")
    }

    /**
     * Resuelve el negocioId activo para verificar si la cuenta tiene algún negocio
     * propio o relación activa (el filtro final de propiedad se ejecuta en [ResolucionNegocioCobro]).
     */
    private fun resolverNegocioActual(cuentaId: String): String? {
        val negocioIdActivo = NegocioStore.negocioActivoId.value
        if (negocioIdActivo != null) {
            val negocio = NegocioStore.buscarPorId(negocioIdActivo)
            if (negocio?.dueñoCuentaId == cuentaId) {
                return negocioIdActivo
            }
            val relacion = RelacionCuentaNegocioStore.relaciones.value.find {
                it.cuentaId == cuentaId && it.negocioId == negocioIdActivo
            }
            if (relacion?.estado == EstadoRelacion.ACTIVA) {
                return negocioIdActivo
            }
        }

        // Si no hay negocioActivoId o apunta a otro, pero la cuenta sí es dueña de algún negocio propio,
        // devolvemos el primero propio como contexto operativo para que el parser pueda evaluar y
        // ResolucionNegocioCobro decida de forma segura.
        return NegocioStore.negocios.value.firstOrNull { it.dueñoCuentaId == cuentaId }?.id
    }

    companion object {
        private const val TAG = "TokeListener"
        private const val VENTANA_RECUPERACION_ACTIVA_MS = 120_000L
        private const val VENTANA_DEDUPE_OPERACION_MS = 15_000L

        @Volatile
        private var instance: TokeNotificationListenerService? = null

        private val coordinadorReconexion = CoordinadorReconexionListener()
        private val bufferPendientes = BufferNotificacionesPendientes()

        fun estaConectado(): Boolean =
            coordinadorReconexion.conectado && instance != null

        fun desvincular() {
            coordinadorReconexion.marcarDesvinculacionIntencional()
            bufferPendientes.limpiarTodo()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                instance?.requestUnbind()
            }
        }

        fun revincular(context: Context) {
            solicitarRebindControlado(context, origen = "llamada_externa")
        }

        private fun solicitarRebindControlado(context: Context, origen: String) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
            val appContext = context.applicationContext
            EstadoOperativoStore.init(appContext)
            val encendido = EstadoOperativoStore.encendido.value
            val permisoConcedido = PermisosChecker.accesoNotificacionesConcedido(appContext)

            when (
                val decision = coordinadorReconexion.evaluarSolicitudRebind(
                    tokeEncendido = encendido,
                    permisoConcedido = permisoConcedido,
                    ahoraMs = System.currentTimeMillis()
                )
            ) {
                is ResultadoSolicitudRebind.Solicitar -> {
                    LogSeguro.d(
                        TAG,
                        "LISTENER_REBIND_REQUESTED origen=$origen intento=${decision.intentoNumero}"
                    )
                    runCatching {
                        requestRebind(ComponentName(appContext, TokeNotificationListenerService::class.java))
                    }.onFailure { err ->
                        LogSeguro.w(TAG, "Error solicitando requestRebind origen=$origen", err)
                    }
                }
                is ResultadoSolicitudRebind.Omitido -> {
                    LogSeguro.d(
                        TAG,
                        "LISTENER_REBIND_SKIPPED origen=$origen motivo=${decision.motivo}"
                    )
                }
            }
        }
    }
}
