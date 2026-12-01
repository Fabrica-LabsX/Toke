// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data


import com.flabs.cobrate.core.logic.LogSeguro
import android.content.Context
import android.util.Log
import com.flabs.cobrate.core.logic.EstadoObservabilidadEnvio
import com.flabs.cobrate.core.logic.NetworkMonitor
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.OrigenOperacion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Fuente de operaciones compartida en memoria (singleton) con persistencia local.
 *
 * Es un puente entre el flujo del trabajador y el del dueño para que ambos lean
 * y actualicen la MISMA lista. Además, cada cambio se persiste en
 * [OperationLocalStore] (DataStore) para que las operaciones sobrevivan a
 * cerrar y reabrir la app.
 */
object InMemoryOperationStore {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _operaciones = MutableStateFlow<List<Operacion>>(emptyList())
    val operaciones: StateFlow<List<Operacion>> = _operaciones

    private var currentSessionUid: String? = null

    // Mecanismos de Concurrencia por Negocio y Epoch de Sesión
    private val generacionesPorNegocio = ConcurrentHashMap<String, AtomicLong>()
    private val mutexReconciliacionPorNegocio = ConcurrentHashMap<String, Mutex>()
    private val epochSesion = AtomicLong(0L)
    private val ultimaSincronizacionMsPorNegocio = ConcurrentHashMap<String, Long>()
    private val ultimaMarcaPorNegocio = ConcurrentHashMap<String, Long>()
    private val reconciliacionesMirrorEnVuelo = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val reconciliacionesDeltaEnVuelo = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    fun fueSincronizadoRecientemente(negocioId: String, ventanaMs: Long = 60_000L): Boolean {
        val ts = ultimaSincronizacionMsPorNegocio[negocioId] ?: return false
        return (System.currentTimeMillis() - ts) < ventanaMs
    }

    fun ultimaMarcaOperacion(negocioId: String): Long? = ultimaMarcaPorNegocio[negocioId]

    private fun registrarMarcaNegocio(negocioId: String, operaciones: List<Operacion>) {
        ultimaSincronizacionMsPorNegocio[negocioId] = System.currentTimeMillis()
        val maxFecha = operaciones.maxOfOrNull { it.fechaHora } ?: return
        ultimaMarcaPorNegocio.merge(negocioId, maxFecha) { actual, nuevo -> maxOf(actual, nuevo) }
    }

    private val idsEnVuelo = Collections.synchronizedSet(mutableSetOf<String>())

    private var localStore: OperationLocalStore? = null
    private val repository = OperacionRepository()
    private var appContext: Context? = null

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (localStore == null) {
            localStore = OperationLocalStore(ctx)
            
            scope.launch {
                CuentaStore.sesionActual.collect { cuenta ->
                    val newUid = cuenta?.id
                    if (newUid != currentSessionUid) {
                        currentSessionUid = newUid
                        if (newUid != null) {
                            cargarDeDisco(newUid)
                        } else {
                            _operaciones.value = emptyList()
                        }
                    }
                }
            }
        }
    }

    private suspend fun cargarDeDisco(uid: String) {
        val guardadas = localStore?.leerUnaVez(uid) ?: emptyList()
        if (currentSessionUid != uid) return
        val actuales = _operaciones.value
        _operaciones.value = if (actuales.isEmpty()) {
            guardadas
        } else {
            val idsEnMemoria = actuales.map { it.id }.toSet()
            actuales + guardadas.filter { it.id !in idsEnMemoria }
        }
    }

    /** Invalida explícitamente la generación de un negocio bajo su mutex. */
    suspend fun invalidarReconciliacion(negocioId: String) {
        val mutex = mutexReconciliacionPorNegocio.computeIfAbsent(negocioId) { Mutex() }
        mutex.withLock {
            generacionesPorNegocio.computeIfAbsent(negocioId) { AtomicLong(0L) }.incrementAndGet()
        }
    }

    /** Aplica un cambio remoto de Realtime de forma atómica incrementando la generación del negocio. */
    suspend fun aplicarCambioRemotoRealtime(operacion: Operacion) {
        val mutex = mutexReconciliacionPorNegocio.computeIfAbsent(operacion.negocioId) { Mutex() }
        mutex.withLock {
            generacionesPorNegocio.computeIfAbsent(operacion.negocioId) { AtomicLong(0L) }.incrementAndGet()
            val actuales = _operaciones.value
            val index = actuales.indexOfFirst { it.id == operacion.id }
            val nuevas = if (index >= 0) {
                actuales.map { if (it.id == operacion.id) operacion else it }
            } else {
                actuales + operacion
            }
            _operaciones.value = nuevas
            persistir()
        }
    }

    /** Elimina de la memoria local un registro al recibir un DELETE de Realtime. */
    suspend fun eliminarPorIdRemoto(operacionId: String, negocioId: String) {
        val mutex = mutexReconciliacionPorNegocio.computeIfAbsent(negocioId) { Mutex() }
        mutex.withLock {
            generacionesPorNegocio.computeIfAbsent(negocioId) { AtomicLong(0L) }.incrementAndGet()
            val actuales = _operaciones.value
            if (actuales.any { it.id == operacionId }) {
                _operaciones.value = actuales.filterNot { it.id == operacionId }
                persistir()
            }
        }
    }

    suspend fun agregar(operacion: Operacion): Result<Unit> {
        idsEnVuelo.add(operacion.id)
        invalidarReconciliacion(operacion.negocioId)
        try {
            val result = repository.crear(operacion)
            if (result.isSuccess) {
                val creada = result.getOrThrow()
                aplicarCambioRemotoRealtime(creada)
                // El servidor ya contó este cobro en la cuota de la cuenta: se vuelve a leer el plan.
                com.flabs.cobrate.features.planes.PlanStore.refrescar(creada.negocioId, forzar = true)
                return Result.success(Unit)
            }
            
            val error = result.exceptionOrNull()

            if (com.flabs.cobrate.features.planes.PlanLogica.esCuotaAgotada(error?.message)) {
                // Cuota diaria del plan Free agotada: no se guarda para reintentar, el servidor no la va a aceptar hoy.
                LogSeguro.w("InMemoryOperationStore", "Cobro rechazado: cuota diaria agotada")
                com.flabs.cobrate.features.planes.PlanStore.marcarCuotaAgotada()
                return Result.failure(error!!)
            }

            if (error is SecurityException) {
                LogSeguro.w("InMemoryOperationStore", "Operación rechazada por permisos", error)
                return Result.failure(error)
            }

            if (error is SesionSupabaseNoDisponibleException) {
                LogSeguro.w(
                    "InMemoryOperationStore",
                    "Operación ${operacion.id.take(8)} conservada como pendiente por sesión Supabase ausente/401 (http=${error.codigoHttp ?: "N/A"})"
                )
                appContext?.let { ctx ->
                    val ownerId = CuentaStore.sesionActual.value?.id
                    OperacionPendienteStore.agregar(ctx, operacion, ownerId, EstadoSincronizacion.ERROR)
                    if (_operaciones.value.none { it.id == operacion.id }) {
                        _operaciones.value = _operaciones.value + operacion
                        persistir()
                    }
                }
                return Result.failure(error)
            }

            val sinRed = !NetworkMonitor.disponible.value
            val estadoSinc = if (sinRed) EstadoSincronizacion.ESPERANDO_RED else EstadoSincronizacion.ERROR

            appContext?.let { ctx ->
                val ownerId = CuentaStore.sesionActual.value?.id
                OperacionPendienteStore.agregar(ctx, operacion, ownerId, estadoSinc)
                if (_operaciones.value.none { it.id == operacion.id }) {
                    _operaciones.value = _operaciones.value + operacion
                    persistir()
                }
            }

            if (sinRed) {
                return Result.success(Unit)
            }
            
            return Result.failure(error ?: Exception("Error al crear operación en Supabase"))
        } finally {
            idsEnVuelo.remove(operacion.id)
        }
    }



    fun sincronizar(negocioIdSincronizado: String, nuevasOperaciones: List<Operacion>) {
        generacionesPorNegocio.computeIfAbsent(negocioIdSincronizado) { AtomicLong(0L) }.incrementAndGet()
        registrarMarcaNegocio(negocioIdSincronizado, nuevasOperaciones)
        val operacionLocales = _operaciones.value
        val idsOffline = OperacionPendienteStore.operacionesPendientes.value.map { it.id }.toSet()

        val deOtrosNegocios = operacionLocales.filter { it.negocioId != negocioIdSincronizado }

        val resultadoMerge = nuevasOperaciones.map { remota ->
            val local = operacionLocales.find { it.id == remota.id }
            
            when {
                remota.id in idsOffline -> local ?: remota
                remota.id in idsEnVuelo -> local ?: remota
                local != null && local.estado.ordinal > remota.estado.ordinal -> local
                else -> remota
            }
        }

        val idsRemotos = nuevasOperaciones.map { it.id }.toSet()
        val soloLocalesDelNegocio = operacionLocales.filter { 
            // Solo sobreviven los cobros que aún no llegaron al servidor; los demás ya no existen allá.
            it.negocioId == negocioIdSincronizado && it.id !in idsRemotos &&
                (it.id in idsOffline || it.id in idsEnVuelo)
        }

        _operaciones.value = deOtrosNegocios + resultadoMerge + soloLocalesDelNegocio
        scope.launch { persistir() }
    }

    /**
     * Refresca una operación desde el servidor delegando en aplicarCambioRemotoRealtime si la encuentra.
     */
    suspend fun refrescarUna(operacionId: String) {
        repository.obtenerPorId(operacionId).onSuccess { actualizada ->
            if (actualizada != null) {
                aplicarCambioRemotoRealtime(actualizada)
            }
            // En caso de success(null) o failure, CONSERVA la copia local.
        }
    }

    /**
     * Reconcilia el subconjunto Mirror del negocio activo de forma atómica, idempotente
     * y coordinada mediante single-flight por [negocioId].
     */
    internal suspend fun reconciliarMirror(
        negocioId: String,
        repositoryOverride: OperacionRepositoryContract? = null
    ) {
        val mio = CompletableDeferred<Unit>()
        val enVuelo = reconciliacionesMirrorEnVuelo.putIfAbsent(negocioId, mio)
        if (enVuelo != null) {
            enVuelo.await()
            return
        }
        try {
            val repo = repositoryOverride ?: repository
            val sessionUidInicio = CuentaStore.sesionActual.value?.id ?: return
            val epochInicio = epochSesion.get()

            val generacionInicio = generacionesPorNegocio.computeIfAbsent(negocioId) { AtomicLong(0L) }.incrementAndGet()

            val result = repo.obtenerDelNegocio(negocioId)
            if (result.isFailure) {
                LogSeguro.w("InMemoryOperationStore", "Fallo al reconciliar negocio $negocioId. Conservando caché previa.")
                return
            }

            val remotas = result.getOrNull() ?: return

            // Filtrar remotas pertenecientes al contexto Mirror.
            // Con 0 o 1 trabajador activo (asignación deshabilitada), todo cobro del negocio es visible.
            val esDueno = esDuenoOAdminEnNegocio(negocioId, sessionUidInicio)
            val asignacionHabilitada = asignacionHabilitadaEnNegocio(negocioId)
            val remotasMirror = remotas.filter {
                esVisibleEnMirror(it, negocioId, sessionUidInicio, esDueno, asignacionHabilitada)
            }

            val candidateIdsParaVerificar = _operaciones.value.filter { op ->
                op.negocioId == negocioId &&
                    op.id !in idsEnVuelo &&
                    op.id !in OperacionPendienteStore.operacionesPendientes.value.map { it.id } &&
                    op.origen is OrigenOperacion.Detectada &&
                    esVisibleEnMirror(op, negocioId, sessionUidInicio, esDueno, asignacionHabilitada) &&
                    remotasMirror.none { it.id == op.id }
            }.map { it.id }

            val idsParaEliminar = mutableSetOf<String>()
            val operacionesParaActualizar = mutableListOf<Operacion>()

            for (candId in candidateIdsParaVerificar) {
                val singleResult = repo.obtenerPorId(candId)
                singleResult.onSuccess { remoteOp ->
                    if (remoteOp == null) {
                        idsParaEliminar.add(candId)
                    } else if (esVisibleEnMirror(remoteOp, negocioId, sessionUidInicio, esDueno, asignacionHabilitada)) {
                        operacionesParaActualizar.add(remoteOp)
                    } else {
                        idsParaEliminar.add(candId)
                    }
                }
            }

            val mutex = mutexReconciliacionPorNegocio.computeIfAbsent(negocioId) { Mutex() }
            mutex.withLock {
                val generacionActual = generacionesPorNegocio[negocioId]?.get()
                val currentUid = CuentaStore.sesionActual.value?.id
                val currentEpoch = epochSesion.get()

                if (generacionInicio != generacionActual || epochInicio != currentEpoch || sessionUidInicio != currentUid || currentUid == null) {
                    LogSeguro.d("InMemoryOperationStore", "Reconciliación descartada por mutación concurrente o cambio de sesión ($negocioId)")
                    return@withLock
                }

                var listaFinal = _operaciones.value

                remotasMirror.forEach { op ->
                    val idx = listaFinal.indexOfFirst { it.id == op.id }
                    listaFinal = if (idx >= 0) {
                        listaFinal.map { if (it.id == op.id) op else it }
                    } else {
                        listaFinal + op
                    }
                }

                operacionesParaActualizar.forEach { op ->
                    val idx = listaFinal.indexOfFirst { it.id == op.id }
                    listaFinal = if (idx >= 0) {
                        listaFinal.map { if (it.id == op.id) op else it }
                    } else {
                        listaFinal + op
                    }
                }

                if (idsParaEliminar.isNotEmpty()) {
                    listaFinal = listaFinal.filterNot { it.id in idsParaEliminar }
                }

                _operaciones.value = listaFinal
                persistir()
                registrarMarcaNegocio(negocioId, remotas)
            }
        } finally {
            reconciliacionesMirrorEnVuelo.remove(negocioId, mio)
            mio.complete(Unit)
        }
    }

    /**
     * Refetch delta incremental desde la última marca conocida en caché para [negocioId],
     * coordinado con single-flight por negocio y cooldown de 20 s.
     * Si no hay operaciones locales previas para el negocio, delega en [reconciliarMirror].
     * Nunca dispara avisos ni elimina operaciones históricas previas.
     */
    internal suspend fun reconciliarDelta(
        negocioId: String,
        ventanaSuperposicionMs: Long = 60_000L,
        repositoryOverride: OperacionRepositoryContract? = null
    ) {
        if (repositoryOverride == null && fueSincronizadoRecientemente(negocioId, 20_000L)) {
            com.flabs.cobrate.core.logic.SolicitudMetricas.registrarEvitadaPorCache("operaciones/delta")
            return
        }
        val mio = CompletableDeferred<Unit>()
        val enVuelo = reconciliacionesDeltaEnVuelo.putIfAbsent(negocioId, mio)
        if (enVuelo != null) {
            enVuelo.await()
            return
        }
        try {
            if (repositoryOverride == null && fueSincronizadoRecientemente(negocioId, 20_000L)) {
                com.flabs.cobrate.core.logic.SolicitudMetricas.registrarEvitadaPorCache("operaciones/delta")
                return
            }
            val repo = repositoryOverride ?: repository
            val sessionUidInicio = CuentaStore.sesionActual.value?.id ?: return
            val ultimaMarca = _operaciones.value
                .filter { it.negocioId == negocioId }
                .maxOfOrNull { it.fechaHora }

            if (ultimaMarca == null) {
                reconciliarMirror(negocioId, repo)
                return
            }

            val epochInicio = epochSesion.get()
            val generacionInicio = generacionesPorNegocio.computeIfAbsent(negocioId) { AtomicLong(0L) }.incrementAndGet()
            val desde = (ultimaMarca - ventanaSuperposicionMs).coerceAtLeast(0L)

            val result = repo.obtenerDesde(negocioId, desde)
            if (result.isFailure) {
                LogSeguro.w("InMemoryOperationStore", "Fallo en refetch delta de ${negocioId.take(8)}", result.exceptionOrNull())
                return
            }

            val remotas = result.getOrNull() ?: return
            val esDueno = esDuenoOAdminEnNegocio(negocioId, sessionUidInicio)
            val asignacionHabilitada = asignacionHabilitadaEnNegocio(negocioId)
            val remotasVisibles = remotas.filter {
                esVisibleEnMirror(it, negocioId, sessionUidInicio, esDueno, asignacionHabilitada)
            }
            LogSeguro.d("InMemoryOperationStore", "Refetch delta ${negocioId.take(8)}: ${remotasVisibles.size} operaciones")

            val idsOffline = OperacionPendienteStore.operacionesPendientes.value.map { it.id }.toSet()
            val mutex = mutexReconciliacionPorNegocio.computeIfAbsent(negocioId) { Mutex() }
            mutex.withLock {
                val generacionActual = generacionesPorNegocio[negocioId]?.get()
                val currentUid = CuentaStore.sesionActual.value?.id
                val currentEpoch = epochSesion.get()
                if (generacionInicio != generacionActual || epochInicio != currentEpoch || sessionUidInicio != currentUid || currentUid == null) {
                    return@withLock
                }

                if (remotasVisibles.isNotEmpty()) {
                    var listaFinal = _operaciones.value
                    remotasVisibles.forEach { remota ->
                        if (remota.id in idsOffline || remota.id in idsEnVuelo) return@forEach
                        val idx = listaFinal.indexOfFirst { it.id == remota.id }
                        listaFinal = if (idx >= 0) {
                            val local = listaFinal[idx]
                            val mergeada = if (local.estado.ordinal > remota.estado.ordinal) local else remota
                            listaFinal.map { if (it.id == remota.id) mergeada else it }
                        } else {
                            listaFinal + remota
                        }
                    }
                    _operaciones.value = listaFinal
                    persistir()
                }
                registrarMarcaNegocio(negocioId, remotas)
            }
        } finally {
            reconciliacionesDeltaEnVuelo.remove(negocioId, mio)
            mio.complete(Unit)
        }
    }

    internal fun asignacionHabilitadaEnNegocio(negocioId: String): Boolean {
        val localesActivos = RelacionCuentaNegocioStore.relaciones.value.count { rel ->
            rel.negocioId == negocioId &&
                rel.rol == com.flabs.cobrate.core.model.RolCuentaNegocio.TRABAJADOR &&
                rel.estado == com.flabs.cobrate.core.model.EstadoRelacion.ACTIVA
        }
        val servidor = com.flabs.cobrate.features.planes.PlanStore.estadoPara(negocioId)?.trabajadoresActivos
        val activadaPorElDueno = com.flabs.cobrate.features.operaciones.AsignacionPreferencia.activada(negocioId)
        return com.flabs.cobrate.features.operaciones.AsignacionLogica.habilitada(
            localesActivos = localesActivos,
            servidor = servidor,
            activadaPorElDueno = activadaPorElDueno,
        )
    }

    internal fun esVisibleEnMirror(
        op: Operacion,
        negocioId: String,
        sessionUid: String,
        esDuenoOAdmin: Boolean,
        asignacionHabilitada: Boolean = true,
    ): Boolean =
        op.negocioId == negocioId && (
            esDuenoOAdmin ||
                !asignacionHabilitada ||
                op.estado == EstadoOperacion.SIN_ASIGNAR ||
                op.trabajadorAsignadoId == sessionUid ||
                op.trabajadorAsignadoId == null
        )

    private fun esDuenoOAdminEnNegocio(negocioId: String, uid: String): Boolean {
        if (NegocioStore.buscarPorId(negocioId)?.dueñoCuentaId == uid) return true
        return RelacionCuentaNegocioStore.relaciones.value.any { rel ->
            rel.cuentaId == uid &&
                rel.negocioId == negocioId &&
                rel.estado == com.flabs.cobrate.core.model.EstadoRelacion.ACTIVA &&
                rel.rol == com.flabs.cobrate.core.model.RolCuentaNegocio.ADMINISTRADOR
        }
    }

    fun limpiar() {
        epochSesion.incrementAndGet()
        generacionesPorNegocio.clear()
        ultimaSincronizacionMsPorNegocio.clear()
        ultimaMarcaPorNegocio.clear()
        _operaciones.value = emptyList()
        currentSessionUid = null
    }

    private suspend fun persistir() {
        val uid = currentSessionUid ?: return
        val store = localStore ?: return
        val snapshot = _operaciones.value
        store.guardar(uid, snapshot)
    }
}
