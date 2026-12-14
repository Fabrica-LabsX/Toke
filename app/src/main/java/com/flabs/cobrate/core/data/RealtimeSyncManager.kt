// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data

import android.content.Context
import android.util.Log
import com.flabs.cobrate.core.logic.CategoriaResultadoNotificacion
import com.flabs.cobrate.core.logic.LogSeguro
import com.flabs.cobrate.core.logic.NetworkMonitor
import com.flabs.cobrate.core.logic.OperationNotifier
import com.flabs.cobrate.core.logic.ResultadoNotificacion
import com.flabs.cobrate.core.logic.categoria
import com.flabs.cobrate.core.model.CambioDeEstado
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.TipoMetodoCobro
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Resultado del cálculo del diferencial de canales para sincronizar escuchas Realtime.
 */
internal data class DiffResult(
    val aIniciar: Set<String>,
    val aDetener: Set<String>
)

/**
 * Función pura de producción para calcular qué canales iniciar y cuáles detener.
 */
internal object RealtimeChannelDiff {
    fun calcularDiferencial(canalesActivos: Set<String>, negocioIdsTarget: Set<String>): DiffResult {
        val target = negocioIdsTarget.toSet()
        val activos = canalesActivos.toSet()
        return DiffResult(
            aIniciar = target - activos,
            aDetener = activos - target
        )
    }
}

/**
 * Orquestador de la sincronización en tiempo real de operaciones.
 * CAPA-REALTIME paso 2.
 *
 * Escucha los eventos de [OperacionesRealtimeListener] y actualiza la caché
 * local ([InMemoryOperationStore]). Si el cambio proviene de otro dispositivo,
 * dispara las notificaciones y voz correspondientes.
 */
internal object RealtimeSyncManager {
    private const val TAG = "RealtimeSyncManager"
    private var job = SupervisorJob()
    private var scope = CoroutineScope(job + Dispatchers.IO)
    private var initialized = false

    // Canales de relaciones administrados por RealtimeSyncManager
    private val managedChannels = mutableMapOf<String, RealtimeChannel>()
    private val managedResubscribeJobs = mutableMapOf<String, Job>()
    private val negociosSinRealtime = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var negociosConfigurados: Set<String> = emptySet()

    // CAPA 6-FIX: Aislamiento de sesión para evitar contaminación A -> B.
    private var activeSessionUid: String? = null
    @Volatile
    private var ultimoTokenRealtime: String? = null
    @Volatile
    private var ultimaReconciliacionPrimerPlanoMs: Long = 0L
    private const val MIN_RECONCILIACION_PRIMER_PLANO_MS = 10_000L
    private const val MAX_REINTENTOS_CANAL_RELACION = 5
    private val verificationMutex = Mutex()

    /**
     * Inicia la escucha de eventos de Realtime para los negocios indicados sincronizando exactamente los canales.
     */
    fun configurarEscucha(context: Context, negocioIds: List<String>) {
        val currentUid = CuentaStore.sesionActual.value?.id
        if (currentUid == null) {
            LogSeguro.w(TAG, "No se puede configurar Realtime: no hay sesión activa")
            return
        }

        // Si la sesión cambió sin pasar por detenerTodo (raro), reiniciamos.
        if (activeSessionUid != null && activeSessionUid != currentUid) {
            LogSeguro.d(TAG, "Cambio de sesión detectado en manager. Reiniciando listeners...")
            scope.launch { detenerTodo() }
        }

        activeSessionUid = currentUid
        negociosConfigurados = negocioIds.toSet()

        if (!initialized) {
            initialized = true

            // Renovar JWT en Realtime cada vez que se restaure sesión o refresque el access token
            scope.launch {
                SupabaseClientProvider.supabase.auth.sessionStatus.collect { status ->
                    if (status is SessionStatus.Authenticated && validarSesion()) {
                        val token = status.session.accessToken
                        if (token.isNotBlank() && token != ultimoTokenRealtime) {
                            aplicarAuthRealtime(token)
                        }
                    }
                }
            }

            // Registrar cambios de estado del socket Realtime y reconciliar al reconectar
            scope.launch {
                var vioDesconexionTrasConexion = false
                var estuvoConectado = false
                SupabaseClientProvider.supabase.realtime.status.collect { st ->
                    LogSeguro.d(TAG, "Realtime socket estado=$st")
                    when (st) {
                        Realtime.Status.CONNECTED -> {
                            if (vioDesconexionTrasConexion && validarSesion()) {
                                LogSeguro.d(TAG, "Socket Realtime reconectado; verificando canales y delta...")
                                verificarCanalesYRefetchDelta(context)
                            }
                            estuvoConectado = true
                            vioDesconexionTrasConexion = false
                        }
                        Realtime.Status.DISCONNECTED -> {
                            if (estuvoConectado) {
                                vioDesconexionTrasConexion = true
                            }
                        }
                        else -> Unit
                    }
                }
            }

            // Monitorear conectividad para pausar/reanudar Realtime websocket según disponibilidad de red
            scope.launch {
                var redPrevia: android.net.Network? = null
                NetworkMonitor.redActiva.collect { red ->
                    runCatching {
                        val supabase = SupabaseClientProvider.supabase
                        if (red == null) {
                            if (redPrevia != null) {
                                LogSeguro.d(TAG, "Realtime desconectado por pérdida de red")
                                supabase.realtime.disconnect()
                                redPrevia = null
                            }
                        } else if (red != redPrevia) {
                            LogSeguro.d(TAG, "Red disponible: autenticando, reconectando Realtime y refetch delta...")
                            aplicarAuthRealtimeActual(forzar = false)
                            if (redPrevia != null) {
                                supabase.realtime.disconnect()
                            }
                            if (supabase.realtime.status.value != Realtime.Status.CONNECTED) {
                                supabase.realtime.connect()
                            }
                            redPrevia = red
                            verificarCanalesYRefetchDelta(context)
                        }
                    }.onFailure { err ->
                        if (err is CancellationException) throw err
                        LogSeguro.w(TAG, "Error al gestionar estado de Realtime con NetworkMonitor", err)
                    }
                }
            }

            // 1. Recolectar eventos de OPERACIONES
            scope.launch {
                OperacionesRealtimeListener.eventos.collect { action ->
                    if (validarSesion()) {
                        procesarEventoOperacionRemota(context, action)
                    }
                }
            }

            // 2. Recolectar eventos de MÉTODOS DE COBRO (CAPA 6)
            scope.launch {
                MetodoDeCobroRealtimeListener.eventos.collect { action ->
                    if (validarSesion()) {
                        procesarEventoMetodoRemoto(action)
                    }
                }
            }
        }

        // Detener de inmediato canales de negocios ya retirados
        val activosAntes = OperacionesRealtimeListener.canalesActivos()
        RealtimeChannelDiff.calcularDiferencial(activosAntes, negociosConfigurados).aDetener.forEach { id ->
            OperacionesRealtimeListener.detenerNegocio(id)
            MetodoDeCobroRealtimeListener.detenerNegocio(id)
        }

        // Autenticar Realtime (setAuth) y conectar ANTES de suscribir canales para cumplir RLS desde el primer evento
        scope.launch {
            aplicarAuthRealtimeActual(forzar = false)
            if (NetworkMonitor.disponible.value &&
                SupabaseClientProvider.supabase.realtime.status.value != Realtime.Status.CONNECTED
            ) {
                runCatching { SupabaseClientProvider.supabase.realtime.connect() }
                    .onFailure { LogSeguro.w(TAG, "No se pudo conectar Realtime al configurar escucha", it) }
            }
            if (!validarSesion()) return@launch

            val target = negociosConfigurados
            val diff = RealtimeChannelDiff.calcularDiferencial(OperacionesRealtimeListener.canalesActivos(), target)

            diff.aIniciar.forEach { id ->
                OperacionesRealtimeListener.iniciarEscucha(id)
                MetodoDeCobroRealtimeListener.iniciarEscucha(id)
            }

            diff.aDetener.forEach { id ->
                OperacionesRealtimeListener.detenerNegocio(id)
                MetodoDeCobroRealtimeListener.detenerNegocio(id)
            }

            // Verificar canales ya existentes que hayan perdido su suscripción (p. ej. al volver de segundo plano)
            val yaExistentes = target - diff.aIniciar
            OperacionesRealtimeListener.canalesNoSuscritos(yaExistentes).forEach { id ->
                LogSeguro.d(TAG, "Canal operaciones_${id.take(8)} sin suscripción activa; resuscribiendo...")
                OperacionesRealtimeListener.resuscribir(id)
            }
            MetodoDeCobroRealtimeListener.canalesNoSuscritos(yaExistentes).forEach { id ->
                LogSeguro.d(TAG, "Canal metodos_${id.take(8)} sin suscripción activa; resuscribiendo...")
                MetodoDeCobroRealtimeListener.resuscribir(id)
            }

            // 3. Recolectar eventos de RELACIÓN CUENTA-NEGOCIO (CAPA 38)
            escucharRelacionesCuenta(context)

            // 4. Escuchar relaciones de los negocios donde la cuenta activa es el dueño real (CAPA 46)
            val negociosDueno = NegocioStore.negocios.value.filter { it.dueñoCuentaId == currentUid && it.id in target }
            negociosDueno.forEach { negocio ->
                escucharRelacionesDelNegocio(negocio.id)
            }

            // 5. Escuchar cambios en la tabla negocios (p. ej. voz_activa actualizada por el dueño)
            target.forEach { negocioId ->
                escucharNegocio(negocioId)
            }
        }
    }

    /**
     * Al volver a primer plano: renueva JWT en Realtime, reconecta el socket si cayó,
     * re-suscribe canales caídos y ejecuta refetch delta sin duplicar notificaciones.
     */
    fun alVolverAPrimerPlano(context: Context) {
        if (!validarSesion()) return
        val appContext = context.applicationContext
        scope.launch {
            if (!validarSesion()) return@launch
            val ahora = System.currentTimeMillis()
            val conectado = SupabaseClientProvider.supabase.realtime.status.value == Realtime.Status.CONNECTED
            if (conectado && (ahora - ultimaReconciliacionPrimerPlanoMs) < MIN_RECONCILIACION_PRIMER_PLANO_MS) {
                com.flabs.cobrate.core.logic.SolicitudMetricas.registrarEvitadaPorCache("realtime/reconciliar_primer_plano")
                return@launch
            }
            ultimaReconciliacionPrimerPlanoMs = ahora
            LogSeguro.d(TAG, "Reanudando primer plano: verificando auth, canales Realtime y delta...")
            aplicarAuthRealtimeActual(forzar = false)
            if (NetworkMonitor.disponible.value &&
                SupabaseClientProvider.supabase.realtime.status.value != Realtime.Status.CONNECTED
            ) {
                runCatching { SupabaseClientProvider.supabase.realtime.connect() }
                    .onFailure { LogSeguro.w(TAG, "No se pudo reconectar Realtime en ON_RESUME", it) }
            }
            verificarCanalesYRefetchDelta(appContext)
        }
    }

    private suspend fun verificarCanalesYRefetchDelta(context: Context) {
        verificationMutex.withLock {
            val target = negociosConfigurados
            OperacionesRealtimeListener.canalesNoSuscritos(target).forEach { id ->
                OperacionesRealtimeListener.resuscribir(id)
            }
            MetodoDeCobroRealtimeListener.canalesNoSuscritos(target).forEach { id ->
                MetodoDeCobroRealtimeListener.resuscribir(id)
            }
            com.flabs.cobrate.core.data.SesionUnicaStore.resuscribirSiEsNecesario()
            com.flabs.cobrate.features.mantenimiento.MantenimientoStore.resuscribirSiEsNecesario()
            val uid = activeSessionUid
            if (uid != null) {
                val chRel = synchronized(managedChannels) { managedChannels["relaciones_$uid"] }
                if (chRel == null || chRel.status.value == RealtimeChannel.Status.UNSUBSCRIBED) {
                    resuscribirCanalRelacion("relaciones_$uid") { escucharRelacionesCuenta(context) }
                }
                val negociosDueno = NegocioStore.negocios.value.filter { it.dueñoCuentaId == uid && it.id in target }
                negociosDueno.forEach { neg ->
                    val key = "relaciones_negocio_${neg.id}"
                    val chNeg = synchronized(managedChannels) { managedChannels[key] }
                    if (chNeg == null || chNeg.status.value == RealtimeChannel.Status.UNSUBSCRIBED) {
                        resuscribirCanalRelacion(key) { escucharRelacionesDelNegocio(neg.id) }
                    }
                }
                target.forEach { negocioId ->
                    if (negocioId in negociosSinRealtime) return@forEach
                    val key = "negocio_$negocioId"
                    val chNeg = synchronized(managedChannels) { managedChannels[key] }
                    if (chNeg == null || chNeg.status.value == RealtimeChannel.Status.UNSUBSCRIBED) {
                        resuscribirCanalRelacion(key) { escucharNegocio(negocioId) }
                    }
                }
            }
            reconciliarDeltaNegocios(target)
        }
    }

    private suspend fun reconciliarDeltaNegocios(negocioIds: Set<String>) {
        negocioIds.forEach { id ->
            runCatching { InMemoryOperationStore.reconciliarDelta(id) }
                .onFailure { LogSeguro.w(TAG, "Error en refetch delta para ${id.take(8)}", it) }
            runCatching { InMemoryOperationStore.recuperarAbiertas(id) }
                .onFailure { LogSeguro.w(TAG, "Error recuperando abiertas para ${id.take(8)}", it) }
            runCatching { NegocioStore.refrescarNegocio(id) }
                .onFailure { LogSeguro.w(TAG, "Error refrescando negocio ${id.take(8)}", it) }
        }
    }

    private suspend fun aplicarAuthRealtimeActual(forzar: Boolean) {
        val token = SupabaseProveedorSesionOperacion
            .asegurarTokenVigente(forzarRefresco = forzar)
            .getOrNull()
            ?: SupabaseClientProvider.supabase.auth.currentSessionOrNull()?.accessToken
                ?.takeIf { it.isNotBlank() }
            ?: return
        if (forzar || token != ultimoTokenRealtime) {
            aplicarAuthRealtime(token)
        }
    }

    private suspend fun aplicarAuthRealtime(token: String) {
        runCatching { SupabaseClientProvider.supabase.realtime.setAuth(token) }
            .onFailure { LogSeguro.w(TAG, "Error al aplicar setAuth en Realtime", it) }
        ultimoTokenRealtime = token
        OperacionesRealtimeListener.actualizarAuth(token)
        MetodoDeCobroRealtimeListener.actualizarAuth(token)
        val snapshotManaged = synchronized(managedChannels) {
            managedChannels.values.filter { it.status.value == RealtimeChannel.Status.SUBSCRIBED }
        }
        snapshotManaged.forEach { ch ->
            runCatching { ch.updateAuth(token) }
        }
        LogSeguro.d(TAG, "Realtime setAuth actualizado (len=${token.length})")
    }

    /**
     * Valida que el procesamiento del evento ocurra bajo la sesión que inició el manager.
     */
    private fun validarSesion(): Boolean {
        val currentUid = CuentaStore.sesionActual.value?.id
        val match = currentUid != null && currentUid == activeSessionUid
        if (!match) {
            LogSeguro.w(TAG, "[STALE] Ignorando evento Realtime: sesión no coincide ($activeSessionUid vs $currentUid)")
        }
        return match
    }

    /**
     * Detiene todas las suscripciones de Realtime y cancela los procesos de escucha de forma esperable.
     */
    suspend fun detenerTodo() = withContext(Dispatchers.IO) {
        initialized = false
        activeSessionUid = null
        ultimoTokenRealtime = null
        negociosConfigurados = emptySet()
        negociosSinRealtime.clear()
        synchronized(managedChannels) {
            managedResubscribeJobs.values.forEach { it.cancel() }
            managedResubscribeJobs.clear()
        }
        job.cancel()

        val canalesACancelar = synchronized(managedChannels) {
            val lista = managedChannels.values.toList()
            managedChannels.clear()
            lista
        }

        // Reset de job/scope para re-inicialización posterior
        job = SupervisorJob()
        scope = CoroutineScope(job + Dispatchers.IO)

        canalesACancelar.forEach { ch ->
            if (ch.status.value != RealtimeChannel.Status.UNSUBSCRIBED) {
                runCatching { ch.unsubscribe() }.onFailure { e ->
                    LogSeguro.w(TAG, "Error al desuscribir canal administrado", e)
                }
            }
            runCatching { SupabaseClientProvider.supabase.realtime.removeChannel(ch) }
        }

        runCatching { OperacionesRealtimeListener.detenerTodo() }
        runCatching { MetodoDeCobroRealtimeListener.detenerTodo() }
    }

    fun detenerNegocio(negocioId: String) {
        OperacionesRealtimeListener.detenerNegocio(negocioId)
        MetodoDeCobroRealtimeListener.detenerNegocio(negocioId)
    }

    /** Procesa cambios en la tabla 'operaciones' (INSERT, UPDATE, DELETE). */
    private suspend fun procesarEventoOperacionRemota(context: Context, action: PostgresAction) {
        com.flabs.cobrate.core.logic.SolicitudMetricas.registrarEventoRealtime()
        when (action) {
            is PostgresAction.Delete -> {
                val id = action.oldRecord["id"]?.jsonPrimitive?.contentOrNull ?: return
                val opLocal = InMemoryOperationStore.operaciones.value.find { it.id == id }
                val negocioId = opLocal?.negocioId ?: action.oldRecord["negocio_id"]?.jsonPrimitive?.contentOrNull
                LogSeguro.d(TAG, "Evento Realtime DELETE aplicado a caché (${id.take(8)})")
                InMemoryOperationStore.eliminarPorIdRemoto(id, negocioId)
                return
            }
            is PostgresAction.Insert, is PostgresAction.Update -> {
                val record = if (action is PostgresAction.Insert) action.record else (action as PostgresAction.Update).record
                val id = record["id"]?.jsonPrimitive?.contentOrNull ?: return
                val negocioIdRecord = record["negocio_id"]?.jsonPrimitive?.contentOrNull
                if (negocioIdRecord != null && negocioIdRecord !in negociosConfigurados) {
                    LogSeguro.d(TAG, "Evento Realtime ignorado: negocio ${negocioIdRecord.take(8)} fuera de alcance")
                    return
                }
                val nuevoEstadoStr = record["estado"]?.jsonPrimitive?.contentOrNull ?: return
                val nuevoTrabajadorId = record["trabajador_asignado_id"]?.jsonPrimitive?.contentOrNull

                val nuevoEstado = try {
                    EstadoOperacion.valueOf(nuevoEstadoStr.trim().uppercase())
                } catch (e: Exception) {
                    return
                }

                val operacionLocal = InMemoryOperationStore.operaciones.value.find { it.id == id }
                val esCambioRelevante = operacionLocal == null ||
                    operacionLocal.estado != nuevoEstado ||
                    operacionLocal.trabajadorAsignadoId != nuevoTrabajadorId

                // Aplicar el cambio directamente al almacén local para reflejo inmediato en Compose
                val opDirecta = parsearOperacionDesdeRecord(record, operacionLocal)
                if (opDirecta != null) {
                    InMemoryOperationStore.aplicarCambioRemotoRealtime(opDirecta)
                    LogSeguro.d(TAG, "Evento Realtime ${action::class.simpleName} aplicado a caché (${id.take(8)}, estado=$nuevoEstado)")
                }

                if (esCambioRelevante) {
                    val opParaNotificar = opDirecta ?: run {
                        InMemoryOperationStore.refrescarUna(id)
                        InMemoryOperationStore.operaciones.value.find { it.id == id }
                    }
                    // CAPA 65 (P2): solo INSERT en vivo por Realtime (o push FCM) dispara notificación y voz.
                    if (action is PostgresAction.Insert && opParaNotificar != null && !opParaNotificar.historica) {
                        com.flabs.cobrate.core.logic.RegistroAvisos.asegurarCargado(context)
                        val resNotif = OperationNotifier.notificar(context, opParaNotificar, esEventoEnVivo = true)
                        if (resNotif.categoria == com.flabs.cobrate.core.logic.CategoriaResultadoNotificacion.FALLO_REINTENTABLE) {
                            LogSeguro.w(TAG, "Notificación Realtime falló con resultado reintentable (${opParaNotificar.id.take(8)}). Reprogramando...")
                            reprogramarNotificacion(context, opParaNotificar)
                        }
                    }
                    // Reconciliación en segundo plano para completar historial sin bloquear ni sobrescribir si falla
                    if (opDirecta != null) {
                        scope.launch {
                            InMemoryOperationStore.refrescarUna(id)
                        }
                    }
                } else {
                    LogSeguro.d(TAG, "Eco o cambio no relevante para ${id.take(8)}. Ignorado.")
                }
            }
            else -> return
        }
    }

    private fun reprogramarNotificacion(context: Context, operacion: Operacion) {
        scope.launch {
            var reintento = 0
            val maxReintentos = 3
            while (reintento < maxReintentos) {
                delay((reintento + 1) * 3000L)
                if (!validarSesion()) break
                val res = OperationNotifier.notificar(context, operacion, esEventoEnVivo = true)
                if (res.categoria != com.flabs.cobrate.core.logic.CategoriaResultadoNotificacion.FALLO_REINTENTABLE) {
                    LogSeguro.d(TAG, "Reintento de notificación concluido para ${operacion.id.take(8)} con $res")
                    break
                }
                reintento++
            }
        }
    }

    internal fun parsearOperacionDesdeRecord(record: JsonObject, baseLocal: Operacion? = null): Operacion? {
        val id = record["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val negocioId = record["negocio_id"]?.jsonPrimitive?.contentOrNull ?: baseLocal?.negocioId ?: return null
        val estadoStr = record["estado"]?.jsonPrimitive?.contentOrNull ?: return null
        val estado = runCatching { EstadoOperacion.valueOf(estadoStr.trim().uppercase()) }.getOrNull() ?: return null
        val monto = record["monto"]?.jsonPrimitive?.doubleOrNull ?: baseLocal?.monto ?: return null
        val fechaHora = record["fecha_hora"]?.jsonPrimitive?.longOrNull ?: baseLocal?.fechaHora ?: System.currentTimeMillis()
        val trabajadorAsignadoId = record["trabajador_asignado_id"]?.jsonPrimitive?.contentOrNull
        val metodoPago = record["metodo_pago"]?.jsonPrimitive?.contentOrNull?.let {
            runCatching { TipoMetodoCobro.valueOf(it.trim().uppercase()) }.getOrNull()
        } ?: baseLocal?.metodoPago
        val metodoCobroId = record["metodo_cobro_id"]?.jsonPrimitive?.contentOrNull ?: baseLocal?.metodoCobroId
        val eventoId = record["origen_evento_id"]?.jsonPrimitive?.contentOrNull
            ?: (baseLocal?.origen as? OrigenOperacion.Detectada)?.eventoId
            ?: ""
        val snapshotTitulo = record["notif_snapshot_titulo"]?.jsonPrimitive?.contentOrNull
            ?: baseLocal?.notifSnapshotTitulo
        val snapshotTexto = record["notif_snapshot_texto"]?.jsonPrimitive?.contentOrNull
            ?: baseLocal?.notifSnapshotTexto
        val snapshotApp = record["notif_snapshot_app"]?.jsonPrimitive?.contentOrNull
            ?: baseLocal?.notifSnapshotApp
        val pagador = com.flabs.cobrate.core.logic.PagadorExtractor
            .resolverPagadorDesdeSnapshot(snapshotTitulo, snapshotTexto)
            ?: baseLocal?.pagador
        val fechaCreacion = record["fecha_creacion"]?.jsonPrimitive?.longOrNull ?: baseLocal?.fechaCreacion
        val cambioSecuencia = record["cambio_secuencia"]?.jsonPrimitive?.longOrNull ?: baseLocal?.cambioSecuencia
        val historica = record["historica"]?.jsonPrimitive?.booleanOrNull ?: baseLocal?.historica ?: false
        val historial = baseLocal?.historial ?: listOf(CambioDeEstado(fechaHora, estado))

        return Operacion(
            id = id,
            negocioId = negocioId,
            trabajadorAsignadoId = trabajadorAsignadoId,
            metodoPago = metodoPago,
            metodoCobroId = metodoCobroId,
            monto = monto,
            estado = estado,
            origen = OrigenOperacion.Detectada(eventoId),
            fechaHora = fechaHora,
            historial = historial,
            pagador = pagador,
            fechaCreacion = fechaCreacion,
            notifSnapshotTitulo = snapshotTitulo,
            notifSnapshotTexto = snapshotTexto,
            notifSnapshotApp = snapshotApp,
            cambioSecuencia = cambioSecuencia,
            historica = historica,
        )
    }

    /** Procesa cambios en la tabla 'metodos_de_cobro' (CAPA 6). */
    private fun procesarEventoMetodoRemoto(action: PostgresAction) {
        val json = Json { ignoreUnknownKeys = true }
        try {
            when (action) {
                is PostgresAction.Insert -> {
                    val dto = json.decodeFromJsonElement<MetodoDeCobroRepository.MetodoDeCobroDto>(action.record)
                    MetodoDeCobroStore.upsertRemoto(dto.toDomain())
                }
                is PostgresAction.Update -> {
                    val dto = json.decodeFromJsonElement<MetodoDeCobroRepository.MetodoDeCobroDto>(action.record)
                    MetodoDeCobroStore.upsertRemoto(dto.toDomain())
                }
                is PostgresAction.Delete -> {
                    val id = action.oldRecord["id"]?.jsonPrimitive?.contentOrNull ?: return
                    MetodoDeCobroStore.eliminarRemoto(id)
                }
                else -> return
            }
            LogSeguro.d(TAG, "Cambio procesado exitosamente para métodos de cobro (${action::class.simpleName})")
        } catch (e: Exception) {
            LogSeguro.e(TAG, "Error al procesar cambio remoto de método", e)
        }
    }

    /**
     * Inicia la escucha de cambios en tiempo real en relacion_cuenta_negocio para la cuenta activa (CAPA 38).
     */
    fun escucharRelacionesCuenta(context: Context) {
        val uid = CuentaStore.sesionActual.value?.id ?: return
        val key = "relaciones_$uid"

        val channel = synchronized(managedChannels) {
            if (managedChannels.containsKey(key)) return@escucharRelacionesCuenta
            val supabase = SupabaseClientProvider.supabase
            val ch = supabase.realtime.channel(key) {}
            managedChannels[key] = ch
            managedResubscribeJobs.remove(key)?.cancel()
            ch
        }

        val changeFlow = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "relacion_cuenta_negocio"
            filter("cuenta_id", FilterOperator.EQ, uid)
        }

        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            runCatching {
                changeFlow.collect { action ->
                    if (validarSesion()) {
                        procesarEventoRelacionRemota(context, action)
                    }
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                LogSeguro.w(TAG, "Error en flujo Realtime de relaciones para cuenta ${uid.take(6)}", e)
            }
        }

        monitorearYSuscribirCanalRelacion(key, channel) {
            escucharRelacionesCuenta(context)
        }
    }

    /**
     * Inicia la escucha de cambios en tiempo real en relacion_cuenta_negocio para un negocio (CAPA 46).
     */
    fun escucharRelacionesDelNegocio(negocioId: String) {
        if (!validarSesion()) return
        val key = "relaciones_negocio_$negocioId"

        val channel = synchronized(managedChannels) {
            if (managedChannels.containsKey(key)) return@escucharRelacionesDelNegocio
            val supabase = SupabaseClientProvider.supabase
            val ch = supabase.realtime.channel(key) {}
            managedChannels[key] = ch
            managedResubscribeJobs.remove(key)?.cancel()
            ch
        }

        val changeFlow = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "relacion_cuenta_negocio"
            filter("negocio_id", FilterOperator.EQ, negocioId)
        }

        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            runCatching {
                changeFlow.collect { action ->
                    if (validarSesion()) {
                        procesarEventoRelacionNegocioRemota(negocioId, action)
                    }
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                LogSeguro.w(TAG, "Error en flujo Realtime de relaciones para negocio ${negocioId.take(8)}", e)
            }
        }

        monitorearYSuscribirCanalRelacion(key, channel) {
            escucharRelacionesDelNegocio(negocioId)
        }
    }

    /**
     * Escucha cambios en tiempo real sobre un negocio (p. ej. voz_activa modificada por el dueño).
     */
    private fun escucharNegocio(negocioId: String) {
        if (!validarSesion()) return
        val key = "negocio_$negocioId"

        val channel = synchronized(managedChannels) {
            if (managedChannels.containsKey(key)) return@escucharNegocio
            val supabase = SupabaseClientProvider.supabase
            val ch = supabase.realtime.channel(key) {}
            managedChannels[key] = ch
            managedResubscribeJobs.remove(key)?.cancel()
            ch
        }

        val changeFlow = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "negocios"
            filter("id", FilterOperator.EQ, negocioId)
        }

        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            runCatching {
                changeFlow.collect { action ->
                    if (validarSesion() && action is PostgresAction.Update) {
                        runCatching {
                            val json = Json { ignoreUnknownKeys = true }
                            val dto = json.decodeFromJsonElement<NegocioRepository.NegocioDto>(action.record)
                            NegocioStore.actualizarDesdeRemoto(dto.toDomain())
                        }.onFailure { e ->
                            LogSeguro.w(TAG, "Error procesando actualización remota de negocio ${negocioId.take(8)}", e)
                        }
                    }
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                LogSeguro.w(TAG, "Error en flujo Realtime de negocio ${negocioId.take(8)}", e)
            }
        }

        monitorearYSuscribirCanalRelacion(key, channel) {
            escucharNegocio(negocioId)
        }
    }

    private fun monitorearYSuscribirCanalRelacion(
        key: String,
        channel: RealtimeChannel,
        onReiniciar: () -> Unit
    ) {
        scope.launch {
            var vioActividad = false
            channel.status.collect { st ->
                LogSeguro.d(TAG, "Canal ${key.take(24)} estado=$st")
                if (st == RealtimeChannel.Status.SUBSCRIBING || st == RealtimeChannel.Status.SUBSCRIBED) {
                    vioActividad = true
                } else if (vioActividad && st == RealtimeChannel.Status.UNSUBSCRIBED) {
                    val sigueActivo = synchronized(managedChannels) { managedChannels[key] === channel }
                    if (sigueActivo && validarSesion()) {
                        programarResuscripcionRelacion(key, onReiniciar)
                    }
                }
            }
        }

        scope.launch {
            repeat(MAX_REINTENTOS_CANAL_RELACION) { intento ->
                val sigueActivo = synchronized(managedChannels) { managedChannels[key] === channel }
                if (!sigueActivo || !validarSesion()) return@launch

                val res = runCatching { channel.subscribe(blockUntilSubscribed = true) }
                if (res.isSuccess) {
                    LogSeguro.d(TAG, "Canal ${key.take(24)} suscrito (intento=${intento + 1})")
                    return@launch
                }
                val err = res.exceptionOrNull()
                if (err is CancellationException) throw err
                LogSeguro.w(TAG, "Error al suscribirse al canal ${key.take(24)} (intento=${intento + 1})", err)
                if (key.startsWith("negocio_") && intento + 1 >= MAX_REINTENTOS_CANAL_RELACION) {
                    negociosSinRealtime.add(key.removePrefix("negocio_"))
                }
                if (intento + 1 < MAX_REINTENTOS_CANAL_RELACION) {
                    delay(RealtimeBackoff.calcularDelayMs(intento))
                }
            }
        }
    }

    private fun programarResuscripcionRelacion(key: String, onReiniciar: () -> Unit) {
        synchronized(managedChannels) {
            if (!managedChannels.containsKey(key)) return
            if (managedResubscribeJobs[key]?.isActive == true) return
            managedResubscribeJobs[key] = scope.launch {
                delay(RealtimeBackoff.calcularDelayMs(0))
                resuscribirCanalRelacion(key, onReiniciar)
            }
        }
    }

    private fun resuscribirCanalRelacion(key: String, onReiniciar: () -> Unit) {
        val anterior = synchronized(managedChannels) {
            managedResubscribeJobs.remove(key)?.cancel()
            val ch = managedChannels[key]
            if (ch != null && ch.status.value == RealtimeChannel.Status.SUBSCRIBED) {
                return
            }
            managedChannels.remove(key)
        }
        scope.launch {
            if (anterior != null) {
                if (anterior.status.value != RealtimeChannel.Status.UNSUBSCRIBED) {
                    runCatching { anterior.unsubscribe() }
                }
                runCatching { SupabaseClientProvider.supabase.realtime.removeChannel(anterior) }
            }
            if (validarSesion()) {
                onReiniciar()
            }
        }
    }

    private fun procesarEventoRelacionNegocioRemota(negocioId: String, action: PostgresAction) {
        val json = Json { ignoreUnknownKeys = true }
        try {
            when (action) {
                is PostgresAction.Insert, is PostgresAction.Update -> {
                    val record = if (action is PostgresAction.Insert) action.record else (action as PostgresAction.Update).record
                    val dto = json.decodeFromJsonElement<RelacionCuentaNegocioRepository.RelacionDto>(record)
                    val relacionDomain = dto.toDomain()
                    val relacionesActuales = RelacionCuentaNegocioStore.relaciones.value.filter { it.negocioId == negocioId }.toMutableList()
                    val idx = relacionesActuales.indexOfFirst { it.cuentaId == relacionDomain.cuentaId }
                    if (idx >= 0) {
                        relacionesActuales[idx] = relacionDomain
                    } else {
                        relacionesActuales.add(relacionDomain)
                    }
                    RelacionCuentaNegocioStore.sincronizarNegocio(negocioId, relacionesActuales)
                }
                is PostgresAction.Delete -> {
                    var cuentaId = action.oldRecord["cuenta_id"]?.jsonPrimitive?.contentOrNull
                    if (cuentaId == null) {
                        val relLocal = RelacionCuentaNegocioStore.relaciones.value.find { it.negocioId == negocioId }
                        cuentaId = relLocal?.cuentaId
                    }
                    if (cuentaId != null) {
                        RelacionCuentaNegocioStore.quitarRelacion(negocioId, cuentaId)
                    }
                }
                else -> return
            }
        } catch (e: Exception) {
            LogSeguro.e(TAG, "Error al procesar cambio remoto de relación de negocio", e)
        }
    }

    private fun procesarEventoRelacionRemota(context: Context, action: PostgresAction) {
        val json = Json { ignoreUnknownKeys = true }
        try {
            when (action) {
                is PostgresAction.Insert, is PostgresAction.Update -> {
                    val record = if (action is PostgresAction.Insert) action.record else (action as PostgresAction.Update).record
                    val dto = json.decodeFromJsonElement<RelacionCuentaNegocioRepository.RelacionDto>(record)
                    val relacionDomain = dto.toDomain()
                    val relacionesActuales = RelacionCuentaNegocioStore.relaciones.value.toMutableList()
                    val idx = relacionesActuales.indexOfFirst { it.cuentaId == relacionDomain.cuentaId && it.negocioId == relacionDomain.negocioId }
                    if (idx >= 0) {
                        relacionesActuales[idx] = relacionDomain
                    } else {
                        relacionesActuales.add(relacionDomain)
                    }
                    RelacionCuentaNegocioStore.sincronizar(relacionDomain.cuentaId, relacionesActuales.filter { it.cuentaId == relacionDomain.cuentaId })
                    if (relacionDomain.estado == com.flabs.cobrate.core.model.EstadoRelacion.ACTIVA &&
                        relacionDomain.negocioId !in negociosConfigurados
                    ) {
                        configurarEscucha(context, (negociosConfigurados + relacionDomain.negocioId).toList())
                    }
                }
                is PostgresAction.Delete -> {
                    var cuentaId = action.oldRecord["cuenta_id"]?.jsonPrimitive?.contentOrNull
                    var negocioId = action.oldRecord["negocio_id"]?.jsonPrimitive?.contentOrNull
                    if (cuentaId == null || negocioId == null) {
                        val relLocal = RelacionCuentaNegocioStore.relaciones.value.firstOrNull()
                        cuentaId = cuentaId ?: relLocal?.cuentaId
                        negocioId = negocioId ?: relLocal?.negocioId
                    }
                    if (cuentaId != null && negocioId != null) {
                        val relacionesFiltradas = RelacionCuentaNegocioStore.relaciones.value.filterNot {
                            it.cuentaId == cuentaId && it.negocioId == negocioId
                        }
                        RelacionCuentaNegocioStore.sincronizar(cuentaId, relacionesFiltradas)
                    }
                }
                else -> return
            }
        } catch (e: Exception) {
            LogSeguro.e(TAG, "Error al procesar cambio remoto de relación", e)
        }
    }
}
