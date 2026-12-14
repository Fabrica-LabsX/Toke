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
import com.flabs.cobrate.core.data.EstadoNegocioRepository
import com.flabs.cobrate.core.data.EstadoSesion
import com.flabs.cobrate.core.data.EstadoSincronizacionRemota
import com.flabs.cobrate.core.data.InMemoryOperationStore
import com.flabs.cobrate.core.data.InvitacionStore
import com.flabs.cobrate.core.data.MetodoDeCobroStore
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.data.seleccionarNegociosPropios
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * NotificationListenerService de TOKE (CAPA 6b+).
 */
class TokeNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Scope independiente de onListenerDisconnected() para no abortar inserciones en curso (T4).
    private val insercionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

        val eraRebindPendiente = coordinadorReconexion.onConnected(System.currentTimeMillis())
        _estadoConexion.value = true
        LogSeguro.d(
            TAG_LOG,
            "LISTENER_CONNECTED pid=${Process.myPid()} t=${marcaTiempo()} pendientes=${bufferPendientes.cantidadPendiente()}"
        )
        if (eraRebindPendiente) {
            LogSeguro.d(TAG_LOG, "LISTENER_REBIND_CONFIRMED pid=${Process.myPid()} t=${marcaTiempo()}")
        }
        val versionConectada = obtenerVersionCode(this)
        getSharedPreferences("toke_listener_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("toggle_componente_pendiente_$versionConectada", false)
            .apply()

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
        publicarLatidosAlReconectar()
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
        _estadoConexion.value = false
        val debeRecuperar = coordinadorReconexion.onDisconnected(System.currentTimeMillis())
        LogSeguro.w(
            TAG_LOG,
            "LISTENER_DISCONNECTED pid=${Process.myPid()} t=${marcaTiempo()} recuperar=$debeRecuperar destroyed=$serviceDestroyed"
        )
        instance = null
        limpiarLatidosAlDesconectar()
        sessionMonitorJob?.cancel()
        sessionMonitorJob = null
        contextReadyMonitorJob?.cancel()
        contextReadyMonitorJob = null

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

    private fun publicarLatidosAlReconectar() {
        serviceScope.launch {
            // Espera a que se restauren la sesión y los negocios antes de publicar presencia.
            delay(1_500L)
            val uid = currentSessionUid ?: CuentaStore.sesionActual.value?.id ?: return@launch
            val propios = seleccionarNegociosPropios(NegocioStore.negocios.value, uid)
            val repo = EstadoNegocioRepository()
            propios.forEach { negocio ->
                if (currentSessionUid != uid || !estaConectado()) return@launch
                repo.registrarLatido(negocio.id).onFailure {
                    LogSeguro.w(TAG_LOG, "No se pudo restaurar el latido tras reconectar el listener", it)
                }
            }
        }
    }

    private fun limpiarLatidosAlDesconectar() {
        val uid = currentSessionUid ?: CuentaStore.sesionActual.value?.id ?: return
        val propios = seleccionarNegociosPropios(NegocioStore.negocios.value, uid)
        if (propios.isEmpty()) return
        // El sistema puede llamar onListenerDisconnected después de onDestroy; usa el scope
        // del proceso, que sobrevive a la destrucción de esta instancia del listener.
        companionScope.launch {
            val repo = EstadoNegocioRepository()
            propios.forEach { negocio ->
                repo.marcarListenerDesconectado(negocio.id).onFailure {
                    LogSeguro.w(TAG_LOG, "No se pudo limpiar el latido al desconectar el listener", it)
                }
            }
        }
    }

    override fun onDestroy() {
        _estadoConexion.value = false
        LogSeguro.d(TAG_LOG, "[DIAG] onDestroy() pid=${Process.myPid()} t=${marcaTiempo()}")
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
        insercionScope.cancel()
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
            LogSeguro.d(TAG_LOG, "Revisando ${activas.size} notificaciones activas en la gaveta del sistema...")
            for (sbn in activas) {
                val paquete = sbn.packageName
                if (!AppsDePagoConfiables.esFuenteConfiables(paquete)) continue
                if (paquete == applicationContext.packageName) continue

                val esReciente = (ahoraMs - sbn.postTime) <= VENTANA_RECUPERACION_ACTIVA_MS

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

                // Si ya existe en memoria una operación muy reciente del mismo método, evitar duplicar.
                val tipoMetodo = MapeoAppsMetodoDeCobro.metodoDeCobroPara(paquete)
                val yaExisteEnStore = tipoMetodo != null && (
                    InMemoryOperationStore.operaciones.value.any { op ->
                        op.metodoPago == tipoMetodo &&
                            kotlin.math.abs(op.fechaHora - sbn.postTime) <= VENTANA_DEDUPE_OPERACION_MS
                    } || InMemoryOperationStore.sinRegistrarPorCuota.value.any { op ->
                        op.metodoPago == tipoMetodo &&
                            kotlin.math.abs(op.fechaHora - sbn.postTime) <= VENTANA_DEDUPE_OPERACION_MS
                    }
                )
                if (yaExisteEnStore) {
                    bufferPendientes.intentarReservarParaProcesar(dedupeKey, ahoraMs)
                    continue
                }

                val corrId = UUID.randomUUID().toString().take(8)
                LogSeguro.d(TAG_LOG, "NOTIFICATION_ACTIVE_RECOVERY corr=$corrId pkg=$paquete esReciente=$esReciente")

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
                    esEventoEnVivo = esReciente,
                )

                when (val estadoCtx = evaluarDisponibilidadContexto()) {
                    is EstadoContextoListener.Listo -> {
                        procesarItemConContexto(item, estadoCtx.uid, estadoCtx.negocioContextoId)
                    }
                    is EstadoContextoListener.Esperando -> {
                        bufferPendientes.encolarSiNoDuplicada(item, ahoraMs)
                    }
                    is EstadoContextoListener.Invalido -> Unit
                }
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
        drenaje.vigentes.forEach { drenada ->
            val item = drenada.item
            val etiquetaOrigen = if (drenada.tardio) "pendiente_tardio" else "pendiente"
            LogSeguro.d(
                TAG,
                "NOTIFICATION_CONTEXT_READY corr=${item.corrId} origen=$etiquetaOrigen uid=${estadoCtx.uid.take(6)} neg=${estadoCtx.negocioContextoId.take(8)}"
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

        val ahoraMs = System.currentTimeMillis()
        if (!bufferPendientes.intentarReservarParaProcesar(item.dedupeKey, ahoraMs)) {
            LogSeguro.d(TAG, "NOTIFICATION_DUPLICATE_IGNORED corr=${item.corrId} pkg=${item.paquete}")
            return
        }

        val eventoIdDeterminista = BufferNotificacionesPendientes.idDeterministaEvento(item.dedupeKey)
        val operacionIdDeterminista = BufferNotificacionesPendientes.idDeterministaOperacion(item.dedupeKey)

        val evento = EventoDeNotificacion(
            id = eventoIdDeterminista,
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
                        operacionId = operacionIdDeterminista,
                        monto = resultado.monto,
                        pagadorDetectado = resultado.pagador,
                        paquete = item.paquete,
                        sesionAlInicio = uid,
                        esEventoEnVivo = item.esEventoEnVivo,
                    )
                }
            }
            ResultadoParseo.NoEsPago -> {
                LogSeguro.d(TAG, "PARSER_RESULT corr=${item.corrId} resultado=no_es_pago pkg=${item.paquete}")
            }
        }
    }

    private fun procesarPagoConfianzaAlta(
        corrId: String,
        evento: EventoDeNotificacion,
        operacionId: String,
        monto: Double,
        pagadorDetectado: String?,
        paquete: String,
        sesionAlInicio: String,
        esEventoEnVivo: Boolean = true,
    ) {
        val job = sessionJob ?: Job()
        // Lanzar sobre insercionScope + job de sesión (no cancelado por onListenerDisconnected) (T4).
        insercionScope.launch(job) {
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

            for (negId in misNegociosIds) {
                MetodoDeCobroStore.asegurarCargadoLocal(negId)
            }
            if (misNegociosIds.size > 1) {
                for (negId in misNegociosIds) {
                    if (!MetodoDeCobroStore.metodosPorNegocio.value.containsKey(negId)) {
                        MetodoDeCobroStore.cargarPorNegocio(negId)
                    }
                }
            }

            val resolucion = ResolucionNegocioCobro.resolver(
                uid = uid,
                todosNegocios = todosNegocios,
                metodosPorNegocio = MetodoDeCobroStore.metodosPorNegocio.value,
                tipoMetodo = tipoMetodo,
            )

            val ahoraOperacion = System.currentTimeMillis()
            val pagadorResuelto = pagadorDetectado
                ?: com.flabs.cobrate.core.logic.PagadorExtractor.extraer(evento.titulo, evento.texto)
            val snapshotTitulo = evento.titulo.takeIf { it.isNotBlank() } ?: pagadorResuelto
            val snapshotTexto = evento.texto.ifBlank { evento.datosAdicionales.orEmpty() }.takeIf { it.isNotBlank() }
            val snapshotApp = evento.paqueteOrigen.takeIf { it.isNotBlank() }

            val resuelto = when (resolucion) {
                is ResultadoResolucionNegocio.Resuelto -> resolucion
                is ResultadoResolucionNegocio.PendienteAsignacion -> {
                    LogSeguro.w(
                        TAG,
                        "BUSINESS_PENDING_ASSIGNMENT corr=$corrId motivo=${resolucion.motivo} candidatos=${resolucion.negociosCandidatosIds.size}"
                    )
                    val opPendiente = Operacion(
                        id = operacionId,
                        negocioId = "",
                        trabajadorAsignadoId = null,
                        metodoPago = tipoMetodo,
                        metodoCobroId = null,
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
                    InMemoryOperationStore.registrarPendienteAsignacion(opPendiente)
                    return@launch
                }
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

            // T5: verificar servicios activos sobre el negocio asignado al cobro (no sobre el seleccionado).
            if (!EstadoServiciosStore.estadoDe(negocioIdResuelto).activado) {
                LogSeguro.d(
                    TAG,
                    "NOTIFICATION_ABORTED corr=$corrId motivo=servicios_desactivados neg=${negocioIdResuelto.take(8)}"
                )
                return@launch
            }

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
                "BUSINESS_RESOLVED corr=$corrId neg=${negocioIdResuelto.take(8)} regla=${resuelto.regla}"
            )

            val operacion = Operacion(
                id = operacionId,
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

            val sesionActual = currentSessionUid ?: CuentaStore.sesionActual.value?.id
            val propietarioActual = NegocioStore.buscarPorId(negocioIdResuelto)?.dueñoCuentaId
            if (sesionActual != sesionAlInicio || propietarioActual != sesionAlInicio) {
                LogSeguro.w(
                    TAG,
                    "OPERATION_CREATE_ABORTED corr=$corrId motivo=sesion_o_propiedad_invalida op=${operacionFinal.id.take(8)}"
                )
                return@launch
            }

            val inicioCreacionMs = System.currentTimeMillis()
            LogSeguro.d(
                TAG,
                "OPERATION_CREATE_START corr=$corrId op=${operacionFinal.id.take(8)} neg=${negocioIdResuelto.take(8)}"
            )

            InMemoryOperationStore.agregar(operacionFinal)
                .onSuccess {
                    val duracionMs = System.currentTimeMillis() - inicioCreacionMs
                    LogSeguro.d(
                        TAG,
                        "SUPABASE_INSERT_SUCCESS corr=$corrId op=${operacionFinal.id.take(8)} duracionMs=$duracionMs"
                    )
                    if (esEventoEnVivo) {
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
                                TAG_LOG,
                                "Error no fatal al anunciar operación ${operacionFinal.id.take(8)}; operación ya persistida",
                                err
                            )
                        }
                    } else {
                        LogSeguro.d(
                            TAG_LOG,
                            "Cobro ${operacionFinal.id.take(8)} de la gaveta (>2 min) registrado silenciosamente sin voz ni aviso visible."
                        )
                    }
                }
                .onFailure { err ->
                    val duracionMs = System.currentTimeMillis() - inicioCreacionMs
                    if (err is com.flabs.cobrate.core.data.OperacionYaRegistradaException) {
                        LogSeguro.d(
                            TAG,
                            "SUPABASE_INSERT_DUPLICATE_SKIPPED corr=$corrId op=${operacionFinal.id.take(8)} duracionMs=$duracionMs"
                        )
                    } else {
                        LogSeguro.e(
                            TAG,
                            "SUPABASE_INSERT_FAILURE corr=$corrId op=${operacionFinal.id.take(8)} duracionMs=$duracionMs",
                            err
                        )
                    }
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
        private const val TAG_LOG = "TokeNotificationListener"
        private const val VENTANA_RECUPERACION_ACTIVA_MS = 120_000L
        private const val VENTANA_DEDUPE_OPERACION_MS = 15_000L

        @Volatile
        private var instance: TokeNotificationListenerService? = null

        private val _estadoConexion = MutableStateFlow(false)
        val estadoConexion: StateFlow<Boolean> = _estadoConexion.asStateFlow()

        private val companionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val coordinadorReconexion = CoordinadorReconexionListener()
        private val bufferPendientes = BufferNotificacionesPendientes()
        @Volatile
        private var ultimoReintentoManualMs: Long = 0L

        fun estaConectado(): Boolean =
            coordinadorReconexion.conectado && instance != null

        fun checkUpdateAndRecoverListener(context: Context) {
            val appContext = context.applicationContext
            EstadoOperativoStore.init(appContext)
            val prefs = appContext.getSharedPreferences("toke_listener_prefs", Context.MODE_PRIVATE)
            val actualCode = obtenerVersionCode(appContext)
            val guardadoCode = prefs.getLong("ultimo_version_code", -1L)

            if (actualCode != guardadoCode) {
                LogSeguro.d(TAG_LOG, "Actualización detectada (versionCode: $guardadoCode -> $actualCode). Solicitando rebind forzado...")
                val puedeEscuchar = EstadoOperativoStore.encendido.value &&
                    PermisosChecker.accesoNotificacionesConcedido(appContext)
                prefs.edit()
                    .putLong("ultimo_version_code", actualCode)
                    .putBoolean("toggle_componente_pendiente_$actualCode", puedeEscuchar)
                    .apply()
                if (!puedeEscuchar) {
                    LogSeguro.d(TAG_LOG, "Recuperación por actualización omitida: TOKE apagado o acceso a notificaciones no concedido.")
                    return
                }
                solicitarRebindControlado(appContext, origen = "actualizacion_app", forzar = true)

                companionScope.launch {
                    delay(3000L)
                    val conectado = estaConectado()
                    val pendienteToggle = prefs.getBoolean("toggle_componente_pendiente_$actualCode", false)
                    if (!conectado && pendienteToggle) {
                        LogSeguro.d(TAG_LOG, "Último recurso: Rebind forzado no logró conectar tras actualización. Alternando estado del componente en PackageManager...")
                        prefs.edit().putBoolean("toggle_componente_pendiente_$actualCode", false).apply()
                        ejecutarToggleComponentePackageManager(appContext)
                    }
                }
            } else {
                if (!estaConectado()) {
                    LogSeguro.d(TAG_LOG, "Listener desconectado en rutina de chequeo. Solicitando revinculación...")
                    revincular(appContext)
                }
            }
        }

        private fun ejecutarToggleComponentePackageManager(context: Context) {
            val comp = ComponentName(context, TokeNotificationListenerService::class.java)
            val pm = context.packageManager
            runCatching {
                LogSeguro.d(TAG_LOG, "Desactivando componente $comp en PackageManager...")
                pm.setComponentEnabledSetting(
                    comp,
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP
                )
                LogSeguro.d(TAG_LOG, "Reactivando componente $comp en PackageManager...")
                pm.setComponentEnabledSetting(
                    comp,
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP
                )
                LogSeguro.d(TAG_LOG, "Toggle en PackageManager completado. Solicitando rebind final...")
                solicitarRebindControlado(context, origen = "toggle_packagemanager", forzar = true)
            }.onFailure { err ->
                LogSeguro.w(TAG_LOG, "Error al alternar estado del componente en PackageManager", err)
            }
        }

        private fun obtenerVersionCode(context: Context): Long {
            return runCatching {
                val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pInfo.versionCode.toLong()
                }
            }.getOrDefault(1L)
        }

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

        fun revincularManual(context: Context) {
            val ahora = System.currentTimeMillis()
            synchronized(this) {
                if (ahora - ultimoReintentoManualMs < 10_000L) {
                    LogSeguro.d(TAG_LOG, "LISTENER_REBIND_SKIPPED origen=boton_reconectar motivo=cooldown_manual")
                    return
                }
                ultimoReintentoManualMs = ahora
            }
            solicitarRebindControlado(
                context,
                origen = "boton_reconectar",
                forzar = true,
                contarIntento = false,
            )
            val appContext = context.applicationContext
            companionScope.launch {
                delay(3000L)
                if (!estaConectado() &&
                    EstadoOperativoStore.encendido.value &&
                    PermisosChecker.accesoNotificacionesConcedido(appContext)
                ) {
                    LogSeguro.d(TAG_LOG, "LISTENER_REBIND_FALLBACK origen=boton_reconectar acción=toggle_componente")
                    ejecutarToggleComponentePackageManager(appContext)
                }
            }
        }

        private fun solicitarRebindControlado(
            context: Context,
            origen: String,
            forzar: Boolean = false,
            contarIntento: Boolean = true,
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
            val appContext = context.applicationContext
            EstadoOperativoStore.init(appContext)
            val encendido = EstadoOperativoStore.encendido.value
            val permisoConcedido = PermisosChecker.accesoNotificacionesConcedido(appContext)

            when (
                val decision = coordinadorReconexion.evaluarSolicitudRebind(
                    tokeEncendido = encendido,
                    permisoConcedido = permisoConcedido,
                    ahoraMs = System.currentTimeMillis(),
                    forzar = forzar,
                    contarIntento = contarIntento,
                )
            ) {
                is ResultadoSolicitudRebind.Solicitar -> {
                    LogSeguro.d(
                        TAG_LOG,
                        "LISTENER_REBIND_REQUESTED origen=$origen intento=${decision.intentoNumero} forzar=$forzar"
                    )
                    runCatching {
                        requestRebind(ComponentName(appContext, TokeNotificationListenerService::class.java))
                    }.onFailure { err ->
                        LogSeguro.w(TAG_LOG, "Error solicitando requestRebind origen=$origen", err)
                    }
                }
                is ResultadoSolicitudRebind.Omitido -> {
                    LogSeguro.d(
                        TAG_LOG,
                        "LISTENER_REBIND_SKIPPED origen=$origen motivo=${decision.motivo}"
                    )
                }
            }
        }
    }
}
