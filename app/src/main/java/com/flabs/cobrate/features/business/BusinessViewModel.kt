// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.business

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.data.CuentaRepository
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.InMemoryOperationStore
import com.flabs.cobrate.core.data.InvitacionRepository
import com.flabs.cobrate.core.data.InvitacionStore
import com.flabs.cobrate.core.data.OperacionRepository
import com.flabs.cobrate.core.data.RelacionCuentaNegocioRepository
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.data.MetodoDeCobroStore
import com.flabs.cobrate.core.logic.DailySummary
import com.flabs.cobrate.core.logic.FeedbackManager
import com.flabs.cobrate.core.logic.LogSeguro
import com.flabs.cobrate.core.logic.SolicitudesIngreso
import com.flabs.cobrate.core.logic.conReintentoPorReloj
import com.flabs.cobrate.core.model.EstadoInvitacion
import com.flabs.cobrate.core.model.EstadoRelacion
import com.flabs.cobrate.core.model.InvitacionTrabajador
import com.flabs.cobrate.core.model.MetodoDeCobro
import com.flabs.cobrate.core.model.MiembroEquipo
import com.flabs.cobrate.core.model.Negocio
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.RelacionCuentaNegocio
import com.flabs.cobrate.core.model.RolCuentaNegocio
import com.flabs.cobrate.core.model.TipoMetodoCobro
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Caché por negocio para códigos de invitación activos con TTL y single-flight por [negocioId].
 * Evita mezclar códigos entre negocios, oculta vencidos y no borra caché válida ante errores de red.
 */
internal class CacheInvitacionesPorNegocio(
    private val ttlMs: Long = 3 * 60_000L
) {
    private val datosPorNegocio = ConcurrentHashMap<String, List<InvitacionTrabajador>>()
    private val timestampPorNegocio = ConcurrentHashMap<String, Long>()
    private val mutexPorNegocio = ConcurrentHashMap<String, Mutex>()

    fun leerVigentes(
        negocioId: String,
        ahoraMs: Long = System.currentTimeMillis()
    ): List<InvitacionTrabajador> {
        val lista = datosPorNegocio[negocioId] ?: return emptyList()
        return SolicitudesIngreso.codigosVigentes(lista, ahoraMs)
            .distinctBy { it.codigo }
            .sortedBy { it.expiracion }
    }

    fun invalidar(negocioId: String) {
        timestampPorNegocio.remove(negocioId)
    }

    fun limpiar() {
        datosPorNegocio.clear()
        timestampPorNegocio.clear()
        mutexPorNegocio.clear()
    }

    suspend fun obtener(
        negocioId: String,
        forzar: Boolean = false,
        ahoraFn: () -> Long = { System.currentTimeMillis() },
        fetcher: suspend (String) -> Result<List<InvitacionTrabajador>>
    ): Result<List<InvitacionTrabajador>> {
        val mutex = mutexPorNegocio.computeIfAbsent(negocioId) { Mutex() }
        return mutex.withLock {
            val ahora = ahoraFn()
            val ts = timestampPorNegocio[negocioId]
            val cacheada = datosPorNegocio[negocioId]
            if (!forzar && ts != null && cacheada != null && (ahora - ts) < ttlMs) {
                return@withLock Result.success(
                    SolicitudesIngreso.codigosVigentes(cacheada, ahora)
                        .distinctBy { it.codigo }
                        .sortedBy { it.expiracion }
                )
            }
            val res = fetcher(negocioId)
            res.map { lista ->
                val vigentes = SolicitudesIngreso.codigosVigentes(lista, ahoraFn())
                    .distinctBy { it.codigo }
                    .sortedBy { it.expiracion }
                datosPorNegocio[negocioId] = vigentes
                timestampPorNegocio[negocioId] = ahoraFn()
                vigentes
            }
        }
    }
}

/**
 * Estado de la aplicación para el lado del Dueño.
 */
class BusinessViewModel : ViewModel() {

    private val relacionRepo = RelacionCuentaNegocioRepository()
    private val cuentaRepo = CuentaRepository()
    private val invitacionRepo = InvitacionRepository()
    private val operacionRepo = OperacionRepository()

    // ---- Códigos de invitación activos y Solicitudes (CAPA 45) ----
    private val _codigosActivos = MutableStateFlow<List<InvitacionTrabajador>>(emptyList())
    val codigosActivos: StateFlow<List<InvitacionTrabajador>> = _codigosActivos.asStateFlow()

    private val mapaCodigosNombres = Collections.synchronizedMap(mutableMapOf<String, String>())

    // ---- Estados de Métodos de Cobro (C8) ----
    
    // Estado de progreso de subida de QR para la UI
    private val _uploadStage = MutableStateFlow<String?>(null)
    val uploadStage: StateFlow<String?> = _uploadStage.asStateFlow()

    // Caché de QRs descargados (puente al Store)
    val qrCache = MetodoDeCobroStore.qrCache

    // IDs de cuentas que están siendo descargadas actualmente para evitar peticiones duplicadas.
    private val idsEnVuelo = Collections.synchronizedSet(mutableSetOf<String>())

    // ID del negocio que este ViewModel debe mostrar.
    // Única fuente de verdad desde el contexto central (C9).
    val negocioActualId: StateFlow<String?> = NegocioStore.negocioActivoId

    private val _equipoVisiblePorNegocio = MutableStateFlow<Map<String, List<MiembroEquipo>>>(emptyMap())
    val equipoVisible: StateFlow<List<MiembroEquipo>> = combine(
        negocioActualId,
        _equipoVisiblePorNegocio,
    ) { negId, mapa ->
        if (negId == null) emptyList() else mapa[negId].orEmpty()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val ultimaCargaEquipoPorNegocio = ConcurrentHashMap<String, Long>()
    private val equipoEnVuelo = Collections.synchronizedSet(mutableSetOf<String>())
    private val cuentasConsultadas = Collections.synchronizedSet(mutableSetOf<String>())
    private val cacheInvitaciones = CacheInvitacionesPorNegocio()

    init {
        viewModelScope.launch {
            combine(negocioActualId, CuentaStore.sesionActual) { negId, sesion ->
                negId to sesion?.id
            }.distinctUntilChanged().collect { (negId, cuentaId) ->
                com.flabs.cobrate.features.planes.PlanStore.refrescar(negId, forzar = false)
                if (negId != null) {
                    if (cuentaId != null) {
                        cargarEquipoDelNegocio(forzar = false)
                    }
                    _codigosActivos.value = cacheInvitaciones.leerVigentes(negId)
                } else {
                    _equipoVisiblePorNegocio.value = emptyMap()
                    _codigosActivos.value = emptyList()
                }
            }
        }
        viewModelScope.launch {
            combine(
                negocioActualId,
                InMemoryOperationStore.operaciones,
                CuentaStore.cuentas,
                _equipoVisiblePorNegocio,
            ) { negId, ops, cuentasCacheadas, equipoPorNegocio ->
                if (negId == null) emptyList()
                else {
                    val equipo = equipoPorNegocio[negId].orEmpty()
                    ops.asSequence()
                        .filter { it.negocioId == negId }
                        .mapNotNull { it.trabajadorAsignadoId }
                        .distinct()
                        .filter { id ->
                            id !in cuentasConsultadas &&
                                cuentasCacheadas.none { it.id == id } &&
                                equipo.none { it.cuentaId == id }
                        }
                        .toList()
                }
            }.distinctUntilChanged().collect { idsFaltantes ->
                if (idsFaltantes.isNotEmpty()) {
                    cuentasConsultadas.addAll(idsFaltantes)
                    cargarCuentasAgrupadas(idsFaltantes)
                }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(3000L)
                val actuales = _codigosActivos.value
                if (actuales.isNotEmpty()) {
                    val ahora = System.currentTimeMillis()
                    val vigentes = SolicitudesIngreso.codigosVigentes(actuales, ahora)
                    if (vigentes.size != actuales.size) {
                        _codigosActivos.value = vigentes
                    }
                }
            }
        }
    }

    /** Solicitudes de ingreso pendientes (CAPA 45) */
    val solicitudes: StateFlow<List<SolicitudUi>> = combine(
        negocioActualId,
        RelacionCuentaNegocioStore.relaciones,
        CuentaStore.cuentas
    ) { negocioId, todasLasRelaciones, cuentasCheadas ->
        if (negocioId == null) return@combine emptyList()

        val pendientes = SolicitudesIngreso.pendientes(todasLasRelaciones, negocioId)

        val idsFaltantes = pendientes.map { it.cuentaId }.filter { id -> cuentasCheadas.none { it.id == id } }
        if (idsFaltantes.isNotEmpty()) {
            cargarCuentasAgrupadas(idsFaltantes)
        }

        pendientes.map { rel ->
            val codigo = rel.codigoUsado
            if (codigo != null && !mapaCodigosNombres.containsKey(codigo)) {
                cargarNombrePropuestoAsync(codigo)
            }

            val nombrePropuesto = codigo?.let { mapaCodigosNombres[it] }
            val cuenta = cuentasCheadas.find { it.id == rel.cuentaId }
            val nombreFinal = when {
                !nombrePropuesto.isNullOrBlank() -> nombrePropuesto
                !cuenta?.username.isNullOrBlank() -> cuenta.username
                else -> "Trabajador nuevo"
            }

            SolicitudUi(
                cuentaId = rel.cuentaId,
                nombre = nombreFinal,
                codigoUsado = rel.codigoUsado,
                fechaMs = rel.fechaVinculacion
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val cantidadSolicitudes: StateFlow<Int> = solicitudes
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private fun cargarNombrePropuestoAsync(codigo: String) {
        viewModelScope.launch {
            invitacionRepo.buscarPorCodigo(codigo).onSuccess { inv ->
                val nombre = inv?.nombrePropuesto
                if (!nombre.isNullOrBlank()) {
                    mapaCodigosNombres[codigo] = nombre
                }
            }
        }
    }

    // Operaciones del negocio activo (C9 - Aislamiento).
    // Free ve los últimos 30 días; Pro, todo el historial.
    val operaciones: StateFlow<List<Operacion>> = combine(
        InMemoryOperationStore.operaciones,
        negocioActualId,
        com.flabs.cobrate.features.planes.PlanStore.estado
    ) { allOps, negId, _ ->
        val planDelNegocio = negId?.let { com.flabs.cobrate.features.planes.PlanStore.estadoPara(it) }
        val desde = com.flabs.cobrate.features.planes.PlanLogica.desdeHistorial(planDelNegocio?.plan, System.currentTimeMillis())
        if (negId == null) emptyList() else allOps.filter { it.negocioId == negId && it.fechaHora >= desde }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Resumen del día calculado a partir de las operaciones del negocio activo (C9 + CAPA 67 P4).
    val resumenDelDia: StateFlow<ResumenDelDia> = combine(
        operaciones,
        negocioActualId,
        RelacionCuentaNegocioStore.relaciones,
        com.flabs.cobrate.features.planes.PlanStore.estado,
        com.flabs.cobrate.features.operaciones.AsignacionPreferencia.negociosApagados,
    ) { ops, negId, relacionesTodas, _, apagados ->
        val localesActivos = if (negId == null) 0 else relacionesTodas.count {
            it.negocioId == negId && it.rol == RolCuentaNegocio.TRABAJADOR && it.estado == EstadoRelacion.ACTIVA
        }
        val planDelNegocio = negId?.let { com.flabs.cobrate.features.planes.PlanStore.estadoPara(it) }
        val asignacionHabilitada = negId != null && com.flabs.cobrate.features.operaciones.AsignacionLogica.habilitada(
            localesActivos = localesActivos,
            servidor = planDelNegocio?.trabajadoresActivos,
            activadaPorElDueno = negId !in apagados,
        )
        ResumenDelDia(
            totalDelDia = DailySummary.totalDelDia(ops),
            numeroDeOperaciones = DailySummary.numeroDeOperaciones(ops),
            operacionesPendientes = DailySummary.operacionesPendientes(ops, asignacionHabilitada),
            promedioDelDia = DailySummary.promedioDelDia(ops),
            pagosRecibidos = DailySummary.pagosRecibidos(ops, asignacionHabilitada),
        )
    }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ResumenDelDia(
                totalDelDia = 0.0,
                numeroDeOperaciones = 0,
                operacionesPendientes = 0,
                promedioDelDia = 0.0,
                pagosRecibidos = 0
            )
        )

    /**
     * Lista de trabajadores reales del negocio actual (vinculados por invitación).
     * CAPA 9: migración a RelacionCuentaNegocio real con soporte para vista de trabajador (RPC).
     */
    val trabajadoresReales: StateFlow<List<TrabajadorRealInfo>> = combine(
        negocioActualId,
        RelacionCuentaNegocioStore.relaciones,
        CuentaStore.cuentas,
        _equipoVisiblePorNegocio
    ) { negocioId, todasLasRelaciones, cuentasCheadas, equipoPorNegocio ->
        if (negocioId == null) return@combine emptyList()
        val equipoVisible = equipoPorNegocio[negocioId].orEmpty()

        val relacionesTrabajador = todasLasRelaciones.filter {
            it.negocioId == negocioId &&
            it.rol == RolCuentaNegocio.TRABAJADOR &&
            com.flabs.cobrate.features.equipo.FiltroEquipo.apareceEnEquipo(it.estado)
        }

        val porCuenta = LinkedHashMap<String, TrabajadorRealInfo>()
        relacionesTrabajador.forEach { rel ->
            val cuenta = cuentasCheadas.find { it.id == rel.cuentaId }
            val nombreEquipo = equipoVisible.find { it.cuentaId == rel.cuentaId }?.username
            porCuenta[rel.cuentaId] = TrabajadorRealInfo(
                cuentaId = rel.cuentaId,
                username = cuenta?.username ?: nombreEquipo ?: "Cargando...",
                estado = rel.estado
            )
        }
        equipoVisible
            .filter {
                it.rol == RolCuentaNegocio.TRABAJADOR &&
                    com.flabs.cobrate.features.equipo.FiltroEquipo.apareceEnEquipo(it.estado) &&
                    it.cuentaId !in porCuenta
            }
            .forEach { m ->
                val cuenta = cuentasCheadas.find { it.id == m.cuentaId }
                porCuenta[m.cuentaId] = TrabajadorRealInfo(
                    cuentaId = m.cuentaId,
                    username = cuenta?.username ?: m.username,
                    estado = m.estado
                )
            }
        val listaTrabajadores = porCuenta.values.toList()

        // Identificar cuentas faltantes para cargar nombres
        val idsFaltantes = listaTrabajadores
            .map { it.cuentaId }
            .filter { id ->
                cuentasCheadas.none { it.id == id } &&
                    equipoVisible.none { it.cuentaId == id }
            }

        if (idsFaltantes.isNotEmpty()) {
            cargarCuentasAgrupadas(idsFaltantes)
        }

        listaTrabajadores
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Carga las relaciones completas de todo el negocio (Dueño/Admin) o el equipo visible (Trabajador)
     * y refresca los nombres de las cuentas en tiempo real desde Supabase.
     */
    fun cargarEquipoDelNegocio(forzar: Boolean = false) {
        val negocioId = negocioActualId.value ?: return
        val cuentaId = CuentaStore.sesionActual.value?.id ?: return
        val ahora = System.currentTimeMillis()
        val ultima = ultimaCargaEquipoPorNegocio[negocioId] ?: 0L
        if (!forzar && (ahora - ultima) < 120_000L) {
            com.flabs.cobrate.core.logic.SolicitudMetricas.registrarEvitadaPorCache("rest/equipo_negocio")
            return
        }
        if (!equipoEnVuelo.add(negocioId)) return

        val negocio = NegocioStore.negocios.value.find { it.id == negocioId }
        val relaciones = RelacionCuentaNegocioStore.relaciones.value
        val esDueno = negocio?.dueñoCuentaId == cuentaId
        val esAdminActivo = relaciones.any {
            it.cuentaId == cuentaId && it.negocioId == negocioId &&
                    it.rol == RolCuentaNegocio.ADMINISTRADOR && it.estado == EstadoRelacion.ACTIVA
        }

        viewModelScope.launch {
            try {
                if (esDueno || esAdminActivo) {
                    conReintentoPorReloj {
                        relacionRepo.relacionesDelNegocio(negocioId)
                    }.onSuccess { resultado ->
                        ultimaCargaEquipoPorNegocio[negocioId] = System.currentTimeMillis()
                        RelacionCuentaNegocioStore.sincronizarNegocio(negocioId, resultado)
                        val cacheadas = CuentaStore.cuentas.value.map { it.id }.toSet()
                        val uids = (resultado.map { it.cuentaId } + listOfNotNull(negocio?.dueñoCuentaId))
                            .distinct()
                            .filter { it !in cacheadas }
                        if (uids.isNotEmpty()) {
                            val cuentas = cuentaRepo.obtenerVariosPorId(uids).getOrNull().orEmpty()
                            cuentas.forEach { CuentaStore.upsert(it) }
                            val resueltos = cuentas.map { it.id }.toSet()
                            if (uids.any { it !in resueltos }) {
                                relacionRepo.equipoDeNegocio(negocioId).onSuccess { miembros ->
                                    _equipoVisiblePorNegocio.value = _equipoVisiblePorNegocio.value + (negocioId to miembros)
                                }
                            }
                        }
                    }.onFailure { err ->
                        LogSeguro.w("TokeEquipo", "Error al cargar relaciones del negocio", err)
                    }
                } else {
                    cargarEquipoVisible(forzar = forzar)
                }
            } finally {
                equipoEnVuelo.remove(negocioId)
            }
        }
    }

    /**
     * Carga el equipo del negocio llamando a la RPC equipo_de_negocio (para Trabajador)
     * y refresca los nombres de cuentas en CuentaStore.
     */
    fun cargarEquipoVisible(forzar: Boolean = false) {
        val negocioId = negocioActualId.value ?: return
        val ahora = System.currentTimeMillis()
        val ultima = ultimaCargaEquipoPorNegocio[negocioId] ?: 0L
        val yaCargado = _equipoVisiblePorNegocio.value[negocioId]
        if (!forzar && !yaCargado.isNullOrEmpty() && (ahora - ultima) < 120_000L) {
            com.flabs.cobrate.core.logic.SolicitudMetricas.registrarEvitadaPorCache("rpc/equipo_de_negocio")
            return
        }
        val negocio = NegocioStore.negocios.value.find { it.id == negocioId }
        viewModelScope.launch {
            conReintentoPorReloj {
                relacionRepo.equipoDeNegocio(negocioId)
            }.onSuccess { miembros ->
                ultimaCargaEquipoPorNegocio[negocioId] = System.currentTimeMillis()
                _equipoVisiblePorNegocio.value = _equipoVisiblePorNegocio.value + (negocioId to miembros)
                val cacheadas = CuentaStore.cuentas.value.map { it.id }.toSet()
                val uids = (miembros.map { it.cuentaId } + listOfNotNull(negocio?.dueñoCuentaId))
                    .distinct()
                    .filter { it !in cacheadas }
                if (uids.isNotEmpty()) {
                    cuentaRepo.obtenerVariosPorId(uids).onSuccess { listaCuentas ->
                        listaCuentas.forEach { CuentaStore.upsert(it) }
                    }
                }
            }.onFailure { err ->
                LogSeguro.w("TokeEquipo", "Error al cargar equipo visible", err)
            }
        }
    }

    private fun cargarCuentasAgrupadas(ids: List<String>) {
        val realmenteFaltantes = ids.filter { it !in idsEnVuelo }
        if (realmenteFaltantes.isEmpty()) return

        val negocioId = negocioActualId.value
        idsEnVuelo.addAll(realmenteFaltantes)
        viewModelScope.launch {
            try {
                val cuentas = cuentaRepo.obtenerVariosPorId(realmenteFaltantes).getOrNull().orEmpty()
                cuentas.forEach { CuentaStore.upsert(it) }
                val resueltos = cuentas.map { it.id }.toSet()
                if (negocioId != null && realmenteFaltantes.any { it !in resueltos }) {
                    relacionRepo.equipoDeNegocio(negocioId).onSuccess { miembros ->
                        _equipoVisiblePorNegocio.value = _equipoVisiblePorNegocio.value + (negocioId to miembros)
                    }
                }
            } finally {
                idsEnVuelo.removeAll(realmenteFaltantes.toSet())
            }
        }
    }

    /** Cambia el estado de un trabajador (vínculo con el negocio). */
    fun cambiarEstadoTrabajador(cuentaId: String, nuevoEstado: EstadoRelacion) {
        val negocioId = negocioActualId.value ?: return
        viewModelScope.launch {
            FeedbackManager.setLoading(true, "Actualizando trabajador...")
            relacionRepo.actualizarEstado(cuentaId, negocioId, nuevoEstado).onSuccess {
                // Actualizamos el Store local (todo o nada).
                val relacionesActuales = RelacionCuentaNegocioStore.relaciones.value
                val nuevasRelaciones = relacionesActuales.map {
                    if (it.cuentaId == cuentaId && it.negocioId == negocioId) {
                        it.copy(estado = nuevoEstado)
                    } else it
                }
                RelacionCuentaNegocioStore.sincronizarNegocio(negocioId, nuevasRelaciones.filter { it.negocioId == negocioId })
                cargarEquipoDelNegocio()
                FeedbackManager.setLoading(false)
                FeedbackManager.showSuccess("Trabajador actualizado correctamente.")
            }.onFailure {
                FeedbackManager.setLoading(false)
                FeedbackManager.showError(it)
            }
        }
    }

    // ---- Operaciones de Métodos de Cobro (C8) ----

    fun cargarMetodos() {
        val id = negocioActualId.value ?: return
        viewModelScope.launch {
            MetodoDeCobroStore.cargarPorNegocio(id)
        }
    }

    private fun estaMetodoActivoEnOtroNegocio(tipo: TipoMetodoCobro, negocioIdActual: String): Boolean {
        val uid = CuentaStore.sesionActual.value?.id ?: return false
        val misNegocios = NegocioStore.negocios.value.filter { it.dueñoCuentaId == uid && it.id != negocioIdActual }
        val metodosMap = MetodoDeCobroStore.metodosPorNegocio.value
        return misNegocios.any { negocio ->
            val listaMetodos = metodosMap[negocio.id] ?: emptyList()
            listaMetodos.any { it.tipo == tipo && it.activo }
        }
    }

    fun crearMetodo(tipo: TipoMetodoCobro, dato: String, nombre: String) {
        if (!com.flabs.cobrate.features.cobros.NuevoMetodoLogica.esTipoPermitidoParaCrear(tipo)) {
            FeedbackManager.showErrorMessage("Por el momento solo se permite vincular Yape")
            return
        }
        val id = negocioActualId.value ?: return
        if (estaMetodoActivoEnOtroNegocio(tipo, id)) {
            FeedbackManager.showErrorMessage("Esta billetera ya está activa en otro negocio tuyo")
            return
        }
        val plan = com.flabs.cobrate.features.planes.PlanStore.plan
        val esPro = plan == com.flabs.cobrate.features.planes.Plan.PRO
        val metodosActuales = MetodoDeCobroStore.obtenerPorNegocio(id).size
        if (!esPro && metodosActuales >= com.flabs.cobrate.features.planes.PlanLogica.MAX_METODOS_FREE) {
            FeedbackManager.showErrorMessage("El plan Free solo permite 1 método de cobro. Pásate a Pro para vincular más.")
            return
        }
        viewModelScope.launch {
            FeedbackManager.setLoading(true, "Creando método...")
            MetodoDeCobroStore.crear(id, tipo, dato, nombre).onSuccess {
                FeedbackManager.setLoading(false)
                FeedbackManager.showSuccess("Método creado.")
            }.onFailure {
                FeedbackManager.setLoading(false)
                FeedbackManager.showError(it)
            }
        }
    }

    fun actualizarMetodo(id: String, dato: String? = null, nombre: String? = null, activo: Boolean? = null, oculto: Boolean? = null) {
        val negId = negocioActualId.value ?: return
        val listaMetodos = MetodoDeCobroStore.obtenerPorNegocio(negId)
        val metodoExistente = listaMetodos.find { it.id == id }
        if (metodoExistente != null && metodoExistente.tipo != TipoMetodoCobro.YAPE) {
            FeedbackManager.showErrorMessage("Solo se permite modificar métodos de Yape en esta versión")
            return
        }
        if (activo == true && metodoExistente != null) {
            if (estaMetodoActivoEnOtroNegocio(metodoExistente.tipo, negId)) {
                FeedbackManager.showErrorMessage("Esta billetera ya está activa en otro negocio tuyo")
                return
            }
        }
        viewModelScope.launch {
            MetodoDeCobroStore.actualizar(id, negId, dato, nombre, null, activo, oculto)
        }
    }

    fun eliminarMetodo(id: String) {
        val negId = negocioActualId.value ?: return
        viewModelScope.launch {
            FeedbackManager.setLoading(true, "Eliminando...")
            MetodoDeCobroStore.eliminar(id, negId).onSuccess {
                FeedbackManager.setLoading(false)
            }.onFailure {
                FeedbackManager.setLoading(false)
                FeedbackManager.showError(it)
            }
        }
    }

    fun subirQr(metodoId: String, imageData: ByteArray) {
        val negId = negocioActualId.value ?: return
        viewModelScope.launch {
            _uploadStage.value = "PREPARANDO"
            val result = MetodoDeCobroStore.actualizarConQr(metodoId, negId, imageData) { stage ->
                _uploadStage.value = stage
            }
            
            result.onSuccess {
                FeedbackManager.showSuccess("QR actualizado correctamente")
            }.onFailure {
                FeedbackManager.showError(it)
            }
            
            _uploadStage.value = null
        }
    }

    fun obtenerImagenQr(path: String) {
        viewModelScope.launch {
            MetodoDeCobroStore.obtenerImagenQr(path)
        }
    }

    // ---- Métodos para Códigos y Solicitudes (CAPA 45) ----

    fun cargarCodigosActivos(forzar: Boolean = false) {
        val negocioId = negocioActualId.value ?: return
        viewModelScope.launch {
            cacheInvitaciones.obtener(negocioId, forzar = forzar) { id ->
                conReintentoPorReloj {
                    invitacionRepo.codigosActivos(id)
                }
            }.onSuccess { vigentes ->
                if (negocioActualId.value == negocioId) {
                    _codigosActivos.value = vigentes
                }
            }.onFailure { err ->
                LogSeguro.w("TokeEquipo", "Error al cargar códigos activos", err)
            }
        }
    }

    fun reclamarOperacion(operacionId: String) {
        val negId = negocioActualId.value ?: return
        val opValida = operaciones.value.find {
            it.id == operacionId &&
                it.negocioId == negId &&
                it.estado == com.flabs.cobrate.core.model.EstadoOperacion.SIN_ASIGNAR
        }
        if (opValida == null) {
            FeedbackManager.showErrorMessage("Operación no válida para asignación")
            return
        }

        viewModelScope.launch {
            InMemoryOperationStore.invalidarReconciliacion(negId)
            FeedbackManager.setLoading(true, "Asignando cobro...")
            val result = operacionRepo.reclamar(operacionId)
            FeedbackManager.setLoading(false)
            result.onSuccess { resultado ->
                if (resultado.exito) {
                    InMemoryOperationStore.refrescarUna(operacionId)
                    FeedbackManager.showSuccess("Cobro asignado a tu nombre.")
                } else {
                    FeedbackManager.showErrorMessage(resultado.mensaje)
                }
            }.onFailure {
                FeedbackManager.showError(it)
            }
        }
    }

    fun responderSolicitud(cuentaId: String, aceptar: Boolean) {
        val negocioId = negocioActualId.value ?: return
        viewModelScope.launch {
            FeedbackManager.setLoading(true, if (aceptar) "Aceptando..." else "Rechazando...")
            relacionRepo.responderSolicitud(negocioId, cuentaId, aceptar).onSuccess { res ->
                cacheInvitaciones.invalidar(negocioId)
                cargarEquipoDelNegocio()
                cargarCodigosActivos(forzar = true)
                FeedbackManager.setLoading(false)
                FeedbackManager.showSuccess(res.mensaje)
            }.onFailure { err ->
                FeedbackManager.setLoading(false)
                FeedbackManager.showErrorMessage(com.flabs.cobrate.core.logic.ErrorMapper.amable(err, "Error al procesar la solicitud"))
            }
        }
    }

    fun revocarCodigo(codigo: String) {
        val negocioId = negocioActualId.value
        viewModelScope.launch {
            FeedbackManager.setLoading(true, "Revocando...")
            _codigosActivos.value = _codigosActivos.value.filter { it.codigo != codigo }
            invitacionRepo.revocar(codigo).onSuccess { res ->
                if (negocioId != null) cacheInvitaciones.invalidar(negocioId)
                cargarEquipoDelNegocio()
                cargarCodigosActivos(forzar = true)
                FeedbackManager.setLoading(false)
                FeedbackManager.showSuccess(res.mensaje)
            }.onFailure { err ->
                if (negocioId != null) cacheInvitaciones.invalidar(negocioId)
                cargarCodigosActivos(forzar = true)
                FeedbackManager.setLoading(false)
                FeedbackManager.showErrorMessage(com.flabs.cobrate.core.logic.ErrorMapper.amable(err, "Error al revocar el código"))
            }
        }
    }

    /**
     * Crea un código de invitación para el negocio indicado, actualizando inmediatamente
     * la lista de códigos activos y conciliando en segundo plano.
     */
    suspend fun crearInvitacion(negocioId: String, requiereAprobacion: Boolean = true): Result<InvitacionTrabajador> {
        val plan = com.flabs.cobrate.features.planes.PlanStore.plan
        val esPro = plan == com.flabs.cobrate.features.planes.Plan.PRO
        val codigosActivos = _codigosActivos.value.size
        val actuales = trabajadoresReales.value.size

        if (codigosActivos >= com.flabs.cobrate.features.planes.PlanLogica.MAX_CODIGOS_ACTIVOS_GLOBAL) {
            return Result.failure(Exception("Llegaste al límite máximo de 5 códigos activos a la vez. Espera a que uno expire, se use o sea revocado."))
        }

        if (!esPro) {
            if (actuales >= com.flabs.cobrate.features.planes.PlanLogica.MAX_TRABAJADORES_FREE) {
                return Result.failure(Exception("PLAN_REQUERIDO: Tu plan Free solo permite hospedar 1 trabajador. Pásate a Pro para invitar a más colaboradores."))
            }
            if (codigosActivos >= com.flabs.cobrate.features.planes.PlanLogica.MAX_CODIGOS_ACTIVOS_FREE) {
                return Result.failure(Exception("PLAN_REQUERIDO: Tu plan Free solo permite 1 código de invitación activo. Pásate a Pro para generar más."))
            }
        }

        val max = NegocioStore.maxTrabajadores(negocioId)
        if (!com.flabs.cobrate.features.negocios.NegocioEdicionLogica.puedeInvitar(max, actuales)) {
            return Result.failure(Exception("Llegaste al máximo de $max trabajadores de tu negocio."))
        }
        val result = InvitacionStore.crear(negocioId, requiereAprobacion)
        if (result.isSuccess) {
            val creada = result.getOrThrow()
            cacheInvitaciones.invalidar(negocioId)
            val actual = _codigosActivos.value.toMutableList()
            if (actual.none { it.codigo == creada.codigo }) {
                actual.add(creada)
            }
            _codigosActivos.value = SolicitudesIngreso.codigosVigentes(actual, System.currentTimeMillis())
                .sortedBy { it.expiracion }
            cargarCodigosActivos(forzar = true)
            return Result.success(creada)
        }
        return result
    }

    /** Refresco coordinado de la pestaña Equipo (Miembros, Relaciones, Códigos, Solicitudes). */
    suspend fun refrescarEquipo(): Result<Unit> {
        val negocioId = negocioActualId.value ?: return Result.success(Unit)

        val resRelaciones = runCatching { relacionRepo.relacionesDelNegocio(negocioId) }.getOrNull()
        resRelaciones?.onSuccess { RelacionCuentaNegocioStore.sincronizarNegocio(negocioId, it) }

        val resCodigos = runCatching {
            cacheInvitaciones.obtener(negocioId, forzar = true) { id ->
                invitacionRepo.codigosActivos(id)
            }
        }.getOrNull()
        resCodigos?.onSuccess { vigentes ->
            if (negocioActualId.value == negocioId) {
                _codigosActivos.value = vigentes
            }
        }

        val resMiembros = runCatching { relacionRepo.equipoDeNegocio(negocioId) }.getOrNull()
        resMiembros?.onSuccess { miembros ->
            _equipoVisiblePorNegocio.value = _equipoVisiblePorNegocio.value + (negocioId to miembros)
        }

        return Result.success(Unit)
    }

    /** Refresco coordinado de la pestaña Mis Cobros (incremental si ya hay caché reciente). */
    suspend fun refrescarMisCobros(forzar: Boolean = false): Result<Unit> {
        val negocioId = negocioActualId.value ?: return Result.success(Unit)
        if (!forzar && InMemoryOperationStore.fueSincronizadoRecientemente(negocioId, 60_000L)) {
            com.flabs.cobrate.core.logic.SolicitudMetricas.registrarEvitadaPorCache("operaciones/historial")
            return Result.success(Unit)
        }
        val marca = if (!forzar) InMemoryOperationStore.ultimaMarcaOperacion(negocioId) else null
        val operacionRepo = OperacionRepository()
        if (marca != null) {
            val delta = operacionRepo.obtenerDesde(negocioId, (marca - 60_000L).coerceAtLeast(0L))
            if (delta.isSuccess) {
                delta.getOrThrow().forEach { InMemoryOperationStore.aplicarCambioRemotoRealtime(it) }
                return Result.success(Unit)
            }
        }
        val resOps = operacionRepo.obtenerDeVariosNegocios(listOf(negocioId))
        if (resOps.isSuccess) {
            val ops = resOps.getOrThrow()
            InMemoryOperationStore.sincronizar(negocioId, ops)
            return Result.success(Unit)
        }
        return Result.failure(resOps.exceptionOrNull() ?: Exception("Error al refrescar cobros"))
    }

    // ---- Cooldown de refresco manual (10s, solo Inicio y Operaciones) ----

    private val ultimoRefrescoPorRuta = ConcurrentHashMap<String, Long>()
    private val cooldownJobs = ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val _cooldownRefrescoSegundos = MutableStateFlow<Map<String, Int>>(emptyMap())
    val cooldownRefrescoSegundos: StateFlow<Map<String, Int>> = _cooldownRefrescoSegundos.asStateFlow()

    fun segundosCooldownRestantes(
        route: String,
        ahoraMs: Long = System.currentTimeMillis(),
    ): Int {
        if (route !in RUTAS_CON_COOLDOWN_REFRESCO) return 0
        val ultimo = ultimoRefrescoPorRuta[route] ?: return 0
        val restanteMs = COOLDOWN_REFRESCO_MS - (ahoraMs - ultimo)
        if (restanteMs <= 0L) return 0
        return ((restanteMs + 999L) / 1000L).toInt()
    }

    /**
     * Registra un refresco manual si [route] no está en cooldown.
     * Devuelve false durante los 10s de cooldown para ignorar el tap sin mostrar error.
     */
    fun intentarIniciarRefresco(
        route: String,
        ahoraMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (route !in RUTAS_CON_COOLDOWN_REFRESCO) return true
        if (segundosCooldownRestantes(route, ahoraMs) > 0) return false

        ultimoRefrescoPorRuta[route] = ahoraMs
        iniciarCuentaRegresivaCooldown(route)
        return true
    }

    private fun iniciarCuentaRegresivaCooldown(route: String) {
        cooldownJobs[route]?.cancel()
        _cooldownRefrescoSegundos.value = _cooldownRefrescoSegundos.value + (route to 10)
        cooldownJobs[route] = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                val restante = segundosCooldownRestantes(route)
                if (restante <= 0) {
                    _cooldownRefrescoSegundos.value = _cooldownRefrescoSegundos.value - route
                    break
                } else {
                    _cooldownRefrescoSegundos.value = _cooldownRefrescoSegundos.value + (route to restante)
                }
            }
        }
    }

    companion object {
        const val COOLDOWN_REFRESCO_MS = 10_000L
        val RUTAS_CON_COOLDOWN_REFRESCO = setOf(
            "inicio",
            "historial_dueno",
            "operaciones_trabajador",
        )
    }
}

/** Información de una solicitud de ingreso (CAPA 45). */
data class SolicitudUi(
    val cuentaId: String,
    val nombre: String,
    val codigoUsado: String?,
    val fechaMs: Long
)

/** Información de un trabajador real vinculada a una cuenta. */
data class TrabajadorRealInfo(
    val cuentaId: String,
    val username: String,
    val estado: EstadoRelacion
)

/** Resumen del día expuesto a la UI. */
data class ResumenDelDia(
    val totalDelDia: Double,
    val numeroDeOperaciones: Int,
    val operacionesPendientes: Int,
    val promedioDelDia: Double,
    val pagosRecibidos: Int = 0
)
