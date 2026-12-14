// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data


import com.flabs.cobrate.core.logic.LogSeguro
import android.content.Context
import android.util.Log
import com.flabs.cobrate.core.logic.NetworkMonitor
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.CambioDeEstado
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

    private const val MAX_EDAD_PENDIENTE_CUOTA_MS = 4L * 24 * 60 * 60 * 1000
    private const val NOTIF_ID_LIMITE_PENDIENTES_CUOTA = 7001

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var limpiezaPendientesCuotaIniciada = false

    private val _operaciones = MutableStateFlow<List<Operacion>>(emptyList())
    val operaciones: StateFlow<List<Operacion>> = _operaciones

    private val _sinRegistrarPorCuota = MutableStateFlow<List<Operacion>>(emptyList())
    val sinRegistrarPorCuota: StateFlow<List<Operacion>> = _sinRegistrarPorCuota

    private val _estadoLocalPorOperacion = MutableStateFlow<Map<String, EstadoSincronizacion>>(emptyMap())
    val estadoLocalPorOperacion: StateFlow<Map<String, EstadoSincronizacion>> = _estadoLocalPorOperacion

    private val _pendientesAsignacion = MutableStateFlow<List<Operacion>>(emptyList())
    val pendientesAsignacion: StateFlow<List<Operacion>> = _pendientesAsignacion
    private val mutexPendientesCuota = Mutex()
    private val mutexProcesamientoPendientesCuota = Mutex()

    private var currentSessionUid: String? = null

    // Mecanismos de Concurrencia por Negocio y Epoch de Sesión
    private val generacionesPorNegocio = ConcurrentHashMap<String, AtomicLong>()
    private val mutexReconciliacionPorNegocio = ConcurrentHashMap<String, Mutex>()
    private val epochSesion = AtomicLong(0L)
    private val ultimaSincronizacionMsPorNegocio = ConcurrentHashMap<String, Long>()
    private val ultimaMarcaPorNegocio = ConcurrentHashMap<String, Long>()
    private val maxCambioSecuenciaPorNegocio = ConcurrentHashMap<String, Long>()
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

    private fun registrarMaxSecuencia(negocioId: String, operaciones: List<Operacion>) {
        val maxSec = operaciones.mapNotNull { it.cambioSecuencia }.maxOrNull() ?: return
        maxCambioSecuenciaPorNegocio.merge(negocioId, maxSec) { actual, nuevo -> maxOf(actual, nuevo) }
    }

    private val idsEnVuelo = Collections.synchronizedSet(mutableSetOf<String>())

    private var localStore: OperationLocalStore? = null
    private val repository = OperacionRepository()
    private var appContext: Context? = null
    internal var guardarPendientesOverride: (suspend (String, List<Operacion>, List<Operacion>) -> Unit)? = null
    internal var leerPendientesOverride: (suspend (String) -> Pair<List<Operacion>, List<Operacion>>)? = null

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
                        _operaciones.value = emptyList()
                        _sinRegistrarPorCuota.value = emptyList()
                        _pendientesAsignacion.value = emptyList()
                        _estadoLocalPorOperacion.value = emptyMap()
                        ultimaMarcaPorNegocio.clear()
                        if (newUid != null) {
                            cargarDeDisco(newUid)
                        }
                    }
                }
            }
        }
        if (!limpiezaPendientesCuotaIniciada) {
            limpiezaPendientesCuotaIniciada = true
            scope.launch {
                while (true) {
                    kotlinx.coroutines.delay(60 * 60 * 1000L)
                    val uid = currentSessionUid ?: continue
                    mutexPendientesCuota.withLock {
                        if (currentSessionUid != uid) return@withLock
                        val vigentes = pendientesCuotaVigentes(_sinRegistrarPorCuota.value)
                        if (vigentes != _sinRegistrarPorCuota.value) {
                            _sinRegistrarPorCuota.value = vigentes
                            persistir()
                        }
                    }
                }
            }
        }
    }

    private fun verificarYNotificarLimitePendientesCuota(context: Context, uid: String) {
        val prefs = context.getSharedPreferences("cuota_aviso_store", Context.MODE_PRIVATE)
        val hoyLima = java.time.LocalDate.now(java.time.ZoneId.of("America/Lima")).toString()
        val clave = "aviso_limite_pendientes_cuota_$uid"
        if (!debeNotificarLimitePendientesCuota(prefs.getString(clave, null), hoyLima)) return

        prefs.edit().putString(clave, hoyLima).apply()
        com.flabs.cobrate.core.logic.AndroidNotifier.mostrar(
            context,
            "Límite de cobros superado",
            "Haz alcanzado el total de cobros, no se pueden guardar más cobros",
            NOTIF_ID_LIMITE_PENDIENTES_CUOTA
        )
    }

    internal fun debeNotificarLimitePendientesCuota(ultimoAvisoLima: String?, hoyLima: String): Boolean =
        ultimoAvisoLima != hoyLima

    private fun pendientesCuotaVigentes(
        pendientes: List<Operacion>,
        ahoraMs: Long = System.currentTimeMillis(),
    ): List<Operacion> = pendientes
        .distinctBy { it.id }
        .filter { ahoraMs - it.fechaHora <= MAX_EDAD_PENDIENTE_CUOTA_MS }
        .take(com.flabs.cobrate.features.planes.PlanLogica.MAX_PENDIENTES_CUOTA_FREE)

    internal suspend fun cargarDeDisco(uid: String) {
        currentSessionUid = uid
        val guardadasRaw = localStore?.leerUnaVez(uid) ?: emptyList()
        val (pendAsig, pendCuotaRaw) = leerPendientesOverride?.invoke(uid) ?: Pair(
            localStore?.leerPendientesAsignacion(uid) ?: emptyList(),
            localStore?.leerPendientesCuota(uid) ?: emptyList(),
        )
        if (currentSessionUid != uid) return

        val idsPendCuota = pendCuotaRaw.map { it.id }.toSet()
        val guardadas = guardadasRaw.filterNot { it.id in idsPendCuota }
        val pendCuotaVigentes = pendientesCuotaVigentes(pendCuotaRaw)

        val actuales = _operaciones.value
        _operaciones.value = if (actuales.isEmpty()) {
            guardadas
        } else {
            val idsEnMemoria = actuales.map { it.id }.toSet()
            actuales + guardadas.filter { it.id !in idsEnMemoria }
        }

        val sinRegActuales = _sinRegistrarPorCuota.value
        val idsSinReg = sinRegActuales.map { it.id }.toSet()
        _sinRegistrarPorCuota.value = pendientesCuotaVigentes(
            sinRegActuales + pendCuotaVigentes.filter { it.id !in idsSinReg }
        )

        if (pendAsig.isNotEmpty()) {
            val idsAsig = _pendientesAsignacion.value.map { it.id }.toSet()
            _pendientesAsignacion.value = _pendientesAsignacion.value + pendAsig.filter { it.id !in idsAsig }
        }

        if (pendCuotaRaw != pendCuotaVigentes) persistir()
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
    suspend fun eliminarPorIdRemoto(operacionId: String, negocioId: String? = null) {
        val negId = negocioId ?: _operaciones.value.find { it.id == operacionId }?.negocioId
        if (negId != null) {
            val mutex = mutexReconciliacionPorNegocio.computeIfAbsent(negId) { Mutex() }
            mutex.withLock {
                generacionesPorNegocio.computeIfAbsent(negId) { AtomicLong(0L) }.incrementAndGet()
                val actuales = _operaciones.value
                if (actuales.any { it.id == operacionId }) {
                    _operaciones.value = actuales.filterNot { it.id == operacionId }
                    persistir()
                }
            }
        } else {
            val actuales = _operaciones.value
            if (actuales.any { it.id == operacionId }) {
                _operaciones.value = actuales.filterNot { it.id == operacionId }
                persistir()
            }
        }
    }

    fun registrarPendienteAsignacion(operacion: Operacion) {
        if (_pendientesAsignacion.value.any { it.id == operacion.id }) return
        _pendientesAsignacion.value = _pendientesAsignacion.value + operacion
        scope.launch { persistir() }
    }

    internal suspend fun asignarNegocioPendiente(
        operacionId: String,
        negocioIdDestino: String,
        repositoryOverride: OperacionRepositoryContract? = null,
    ): Result<Unit> {
        val pendiente = _pendientesAsignacion.value.find { it.id == operacionId }
            ?: return Result.failure(IllegalArgumentException("Operación pendiente no encontrada"))
        val asignada = pendiente.copy(negocioId = negocioIdDestino)
        val resultado = agregar(asignada, repositoryOverride = repositoryOverride)
        if (resultado.isSuccess) {
            _pendientesAsignacion.value = _pendientesAsignacion.value.filterNot { it.id == operacionId }
            persistir()
        }
        return resultado
    }

    /** Inserta la cola cuando Free recupera cuota o el negocio pasa a Pro. */
    internal suspend fun procesarPendientesPorCuota(
        negocioId: String,
        estadoPlan: com.flabs.cobrate.features.planes.EstadoPlan,
        repositoryOverride: OperacionRepositoryContract? = null,
    ) {
        if (!mutexProcesamientoPendientesCuota.tryLock()) return
        try {
            procesarPendientesPorCuotaInterno(negocioId, estadoPlan, repositoryOverride)
        } finally {
            mutexProcesamientoPendientesCuota.unlock()
        }
    }

    private suspend fun procesarPendientesPorCuotaInterno(
        negocioId: String,
        estadoPlan: com.flabs.cobrate.features.planes.EstadoPlan,
        repositoryOverride: OperacionRepositoryContract?,
    ) {
        val uid = currentSessionUid ?: CuentaStore.sesionActual.value?.id ?: return
        if (NegocioStore.buscarPorId(negocioId)?.dueñoCuentaId != uid) return

        val cantidad = when (estadoPlan.plan) {
            com.flabs.cobrate.features.planes.Plan.PRO ->
                com.flabs.cobrate.features.planes.PlanLogica.MAX_PENDIENTES_CUOTA_FREE
            com.flabs.cobrate.features.planes.Plan.FREE -> {
                val limite = estadoPlan.limite ?: return
                val restantes = (limite - estadoPlan.usadas).coerceAtLeast(0)
                if (restantes == 0) return
                minOf(com.flabs.cobrate.features.planes.PlanLogica.MAX_PENDIENTES_CUOTA_FREE, restantes)
            }
        }
        val pendientes = mutexPendientesCuota.withLock {
            val vigentes = pendientesCuotaVigentes(_sinRegistrarPorCuota.value)
            if (vigentes != _sinRegistrarPorCuota.value) {
                _sinRegistrarPorCuota.value = vigentes
                persistir()
            }
            vigentes.asSequence()
                .filter { it.negocioId == negocioId }
                .sortedWith(compareBy<Operacion> { it.fechaHora }.thenBy { it.id })
                .take(cantidad)
                .toList()
        }
        if (pendientes.isEmpty()) return

        val repo = repositoryOverride ?: repository
        var insertadas = 0
        for (pendiente in pendientes) {
            if (currentSessionUid != uid || CuentaStore.sesionActual.value?.id != uid) break
            val fechaRegistro = System.currentTimeMillis()
            val historica = pendiente.copy(
                trabajadorAsignadoId = null,
                estado = EstadoOperacion.CONFIRMADA,
                historial = listOf(CambioDeEstado(pendiente.fechaHora, EstadoOperacion.CONFIRMADA)),
                fechaCreacion = fechaRegistro,
                historica = true,
            )
            val resultado = repo.crear(historica)
            if (resultado.isFailure) {
                val error = resultado.exceptionOrNull()
                if (com.flabs.cobrate.features.planes.PlanLogica.esCuotaAgotada(error?.message)) {
                    com.flabs.cobrate.features.planes.PlanStore.marcarCuotaAgotada(negocioId)
                }
                LogSeguro.w(
                    "InMemoryOperationStore",
                    "Inserción histórica detenida; se conservan ${pendientes.size - insertadas} pendientes",
                    error,
                )
                break
            }

            val creada = resultado.getOrThrow()
            aplicarCambioRemotoRealtime(creada)
            mutexPendientesCuota.withLock {
                if (currentSessionUid == uid) {
                    _sinRegistrarPorCuota.value = _sinRegistrarPorCuota.value.filterNot { it.id == pendiente.id }
                    persistir()
                }
            }
            insertadas++
        }

        if (insertadas > 0) {
            com.flabs.cobrate.features.planes.PlanStore.registrarCobrosHistoricosInsertados(negocioId, insertadas)
        }
    }

    internal suspend fun agregar(
        operacion: Operacion,
        repositoryOverride: OperacionRepositoryContract? = null
    ): Result<Unit> {
        val repo = repositoryOverride ?: repository
        idsEnVuelo.add(operacion.id)
        invalidarReconciliacion(operacion.negocioId)
        try {
            val result = repo.crear(operacion)
            if (result.isSuccess) {
                val creada = result.getOrThrow()
                _estadoLocalPorOperacion.value = _estadoLocalPorOperacion.value - creada.id
                aplicarCambioRemotoRealtime(creada)
                // El servidor ya contó este cobro en la cuota de la cuenta: se vuelve a leer el plan.
                if (repositoryOverride == null) {
                    com.flabs.cobrate.features.planes.PlanStore.refrescar(creada.negocioId, forzar = true)
                }
                return Result.success(Unit)
            }
            
            val error = result.exceptionOrNull()

            if (error is OperacionYaRegistradaException) {
                return Result.failure(error)
            }

            if (com.flabs.cobrate.features.planes.PlanLogica.esCuotaAgotada(error?.message)) {
                val plan = com.flabs.cobrate.features.planes.PlanStore.estadoPara(operacion.negocioId)?.plan
                if (plan != com.flabs.cobrate.features.planes.Plan.PRO) {
                    com.flabs.cobrate.features.planes.PlanStore.marcarCuotaAgotada(operacion.negocioId)
                    var excedioLimite = false
                    mutexPendientesCuota.withLock {
                        val pendientesVigentes = pendientesCuotaVigentes(_sinRegistrarPorCuota.value)
                        val yaEnCola = pendientesVigentes.any { it.id == operacion.id }
                        when {
                            yaEnCola -> Unit
                            pendientesVigentes.size < com.flabs.cobrate.features.planes.PlanLogica.MAX_PENDIENTES_CUOTA_FREE -> {
                                LogSeguro.w("InMemoryOperationStore", "Cobro rechazado por cuota agregado a la cola local")
                                _sinRegistrarPorCuota.value = pendientesCuotaVigentes(pendientesVigentes + operacion)
                                persistir()
                            }
                            else -> {
                                LogSeguro.w("InMemoryOperationStore", "Cola de cuota llena; se descartó el cobro excedente")
                                _sinRegistrarPorCuota.value = pendientesVigentes
                                persistir()
                                excedioLimite = true
                            }
                        }
                    }
                    if (excedioLimite) appContext?.let { ctx ->
                        val uid = CuentaStore.sesionActual.value?.id
                        val esPropietario = uid != null && NegocioStore.buscarPorId(operacion.negocioId)?.dueñoCuentaId == uid
                        if (uid != null && esPropietario) verificarYNotificarLimitePendientesCuota(ctx, uid)
                    }
                }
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

            if (sinRed && appContext != null) {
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
     * Sincronización incremental por cursor `cambio_secuencia` (> ultimoVisto),
     * de 500 en 500 ascendente, repitiendo mientras la página venga llena.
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

            val epochInicio = epochSesion.get()
            val generacionInicio = generacionesPorNegocio.computeIfAbsent(negocioId) { AtomicLong(0L) }.incrementAndGet()

            val ultimoVisto = maxCambioSecuenciaPorNegocio[negocioId]
                ?: _operaciones.value.filter { it.negocioId == negocioId }.mapNotNull { it.cambioSecuencia }.maxOrNull()
                ?: 0L

            var maxVisto = ultimoVisto
            val acumuladas = mutableListOf<Operacion>()
            var hayMas = true

            while (hayMas) {
                val res = repo.obtenerDesde(negocioId, maxVisto)
                if (res.isFailure) {
                    LogSeguro.w("InMemoryOperationStore", "Fallo en refetch delta por cursor de ${negocioId.take(8)}", res.exceptionOrNull())
                    break
                }
                val pagina = res.getOrNull().orEmpty()
                if (pagina.isEmpty()) {
                    break
                }
                acumuladas.addAll(pagina)
                val maxPagina = pagina.mapNotNull { it.cambioSecuencia }.maxOrNull()
                if (maxPagina != null && maxPagina > maxVisto) {
                    maxVisto = maxPagina
                }
                if (pagina.size < 500) {
                    hayMas = false
                }
            }

            if (maxVisto > ultimoVisto) {
                maxCambioSecuenciaPorNegocio[negocioId] = maxVisto
            }

            val esDueno = esDuenoOAdminEnNegocio(negocioId, sessionUidInicio)
            val asignacionHabilitada = asignacionHabilitadaEnNegocio(negocioId)
            val remotasVisibles = acumuladas.filter {
                esVisibleEnMirror(it, negocioId, sessionUidInicio, esDueno, asignacionHabilitada)
            }
            LogSeguro.d("InMemoryOperationStore", "Refetch delta cursor ${negocioId.take(8)}: ${remotasVisibles.size} operaciones acumuladas")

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
                registrarMarcaNegocio(negocioId, acumuladas)
                registrarMaxSecuencia(negocioId, acumuladas)
            }
        } finally {
            reconciliacionesDeltaEnVuelo.remove(negocioId, mio)
            mio.complete(Unit)
        }
    }

    /**
     * Recuperación de abiertas (SIN_ASIGNAR o ASIGNADA) para [negocioId],
     * paginado, sin filtro de tiempo.
     */
    internal suspend fun recuperarAbiertas(
        negocioId: String,
        repositoryOverride: OperacionRepositoryContract? = null
    ) {
        val repo = repositoryOverride ?: repository
        val sessionUidInicio = CuentaStore.sesionActual.value?.id ?: return
        val res = repo.obtenerAbiertas(negocioId)
        if (res.isFailure) {
            LogSeguro.w("InMemoryOperationStore", "Fallo al recuperar abiertas de ${negocioId.take(8)}", res.exceptionOrNull())
            return
        }
        val abiertas = res.getOrNull().orEmpty()
        if (abiertas.isEmpty()) return

        val esDueno = esDuenoOAdminEnNegocio(negocioId, sessionUidInicio)
        val asignacionHabilitada = asignacionHabilitadaEnNegocio(negocioId)
        val remotasVisibles = abiertas.filter {
            esVisibleEnMirror(it, negocioId, sessionUidInicio, esDueno, asignacionHabilitada)
        }

        val idsOffline = OperacionPendienteStore.operacionesPendientes.value.map { it.id }.toSet()
        val mutex = mutexReconciliacionPorNegocio.computeIfAbsent(negocioId) { Mutex() }
        mutex.withLock {
            val currentUid = CuentaStore.sesionActual.value?.id
            if (sessionUidInicio != currentUid || currentUid == null) return@withLock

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
            registrarMaxSecuencia(negocioId, abiertas)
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
        maxCambioSecuenciaPorNegocio.clear()
        _operaciones.value = emptyList()
        _sinRegistrarPorCuota.value = emptyList()
        _estadoLocalPorOperacion.value = emptyMap()
        _pendientesAsignacion.value = emptyList()
        currentSessionUid = null
    }

    internal suspend fun persistir() {
        val uid = currentSessionUid ?: return
        val snapshot = _operaciones.value
        val sinRegistrarCuotaFiltradas = pendientesCuotaVigentes(_sinRegistrarPorCuota.value)
        _sinRegistrarPorCuota.value = sinRegistrarCuotaFiltradas
        val pendientesAsig = _pendientesAsignacion.value
        guardarPendientesOverride?.invoke(uid, pendientesAsig, sinRegistrarCuotaFiltradas)
        val store = localStore ?: return
        store.guardar(uid, snapshot)
        store.guardarPendientes(uid, pendientesAsig, sinRegistrarCuotaFiltradas)
    }
}
