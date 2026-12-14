// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.planes


import com.flabs.cobrate.core.logic.LogSeguro
import com.flabs.cobrate.core.logic.SolicitudMetricas
import android.content.Context
import android.util.Log
import com.flabs.cobrate.core.data.SupabaseClientProvider
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

/**
 * Plan del negocio activo, tal como lo dice el servidor. Si no se puede consultar (sin internet o
 * el servidor aún no tiene los planes) queda en null y no se bloquea nada: la barrera real vive
 * en Supabase, la app solo la muestra.
 */
object PlanStore {
    private const val PREFS = "plan_store"
    private const val CLAVE_PLAN_VISTO = "plan_visto"
    private const val TTL_PLAN_MS = 5 * 60_000L

    private val _estado = MutableStateFlow<EstadoPlan?>(null)
    val estado: StateFlow<EstadoPlan?> = _estado

    /** Se enciende cuando se detecta que el plan pasó de Free a Pro; la pantalla de éxito lo apaga. */
    private val _activacionPendiente = MutableStateFlow(false)
    val activacionPendiente: StateFlow<Boolean> = _activacionPendiente

    private var contexto: Context? = null
    @Volatile
    private var negocioActualPlanId: String? = null
    private val estadosPorNegocio = ConcurrentHashMap<String, EstadoPlan>()
    private val ultimaConsultaPorNegocio = ConcurrentHashMap<String, Long>()
    private val mutexPorNegocio = ConcurrentHashMap<String, Mutex>()

    fun init(context: Context) {
        contexto = context.applicationContext
    }

    /** Plan conocido, o null si todavía no se sabe. */
    val plan: Plan? get() = _estado.value?.plan

    /** Devuelve el estado solo si corresponde al [negocioId] consultado. */
    fun estadoPara(negocioId: String): EstadoPlan? =
        estadosPorNegocio[negocioId] ?: if (negocioActualPlanId == negocioId) _estado.value else null

    suspend fun refrescar(negocioId: String?, forzar: Boolean = false) {
        refrescarInterno(
            negocioId = negocioId,
            forzar = forzar,
            ahoraFn = { System.currentTimeMillis() },
            consultarRpc = { id ->
                SolicitudMetricas.medirHttp("rpc/estado_plan", "rpc/estado_plan:$id") {
                    SupabaseClientProvider.supabase.postgrest.rpc(
                        function = "estado_plan",
                        parameters = buildJsonObject { put("p_negocio_id", id) },
                    ).decodeAs<EstadoPlanDto>()
                }
            },
        )
    }

    internal suspend fun refrescarInterno(
        negocioId: String?,
        forzar: Boolean = false,
        ahoraFn: () -> Long = { System.currentTimeMillis() },
        consultarRpc: suspend (String) -> EstadoPlanDto,
    ) {
        if (negocioId == null) {
            negocioActualPlanId = null
            _estado.value = null
            return
        }
        if (negocioActualPlanId != negocioId) {
            negocioActualPlanId = negocioId
            _estado.value = estadosPorNegocio[negocioId]
        }
        val mutex = mutexPorNegocio.computeIfAbsent(negocioId) { Mutex() }
        var planActualizadoDesdeServidor = false
        mutex.withLock {
            val ahora = ahoraFn()
            val cacheado = estadosPorNegocio[negocioId]
            val ultima = ultimaConsultaPorNegocio[negocioId] ?: 0L
            if (!forzar && cacheado != null && (ahora - ultima) < TTL_PLAN_MS) {
                if (negocioActualPlanId == negocioId) {
                    _estado.value = cacheado
                }
                SolicitudMetricas.registrarEvitadaPorCache("rpc/estado_plan")
                planActualizadoDesdeServidor = true
                return@withLock
            }
            runCatching {
                consultarRpc(negocioId)
            }.onSuccess { dto ->
                val nuevo = PlanLogica.aEstado(dto)
                estadosPorNegocio[negocioId] = nuevo
                ultimaConsultaPorNegocio[negocioId] = ahoraFn()
                if (negocioActualPlanId == negocioId) {
                    _estado.value = nuevo
                }
                // La pantalla de "Pro activado" es solo para el plan de tu propia cuenta: un trabajador que abre un
                // negocio cuyo dueño es Pro no activó nada.
                val uid = com.flabs.cobrate.core.data.CuentaStore.sesionActual.value?.id
                val esMiNegocio = uid != null && com.flabs.cobrate.core.data.NegocioStore.negocios.value
                    .find { n -> n.id == negocioId }?.dueñoCuentaId == uid
                if (esMiNegocio) registrarPlanVisto(uid, nuevo.plan, nuevo.esProPromocional)
                planActualizadoDesdeServidor = true
            }.onFailure {
                LogSeguro.w("PlanStore", "No se pudo consultar el plan; conservando caché previa si existe", it)
            }
        }
        if (planActualizadoDesdeServidor) {
            com.flabs.cobrate.core.data.InMemoryOperationStore.procesarPendientesPorCuota(
                negocioId,
                estadoPara(negocioId) ?: return,
            )
        }
    }

    /** El último plan visto se guarda por cuenta, para que cambiar de cuenta no parezca una activación. */
    private fun registrarPlanVisto(cuentaId: String, nuevo: Plan, esProPromocional: Boolean) {
        val prefs = contexto?.getSharedPreferences(PREFS, Context.MODE_PRIVATE) ?: return
        val clave = "${CLAVE_PLAN_VISTO}_$cuentaId"
        val anterior = prefs.getString(clave, null)?.let { runCatching { Plan.valueOf(it) }.getOrNull() }
        val activadoAhora = PlanLogica.esActivacionNueva(anterior, nuevo) ||
            (anterior == null && nuevo == Plan.PRO && esProPromocional)
        if (activadoAhora) _activacionPendiente.value = true
        prefs.edit().putString(clave, nuevo.name).apply()
    }

    fun cerrarActivacion() {
        _activacionPendiente.value = false
    }

    /** Invalida el TTL de un negocio para forzar su actualización en la siguiente consulta. */
    fun invalidar(negocioId: String) {
        ultimaConsultaPorNegocio.remove(negocioId)
    }

    /** Anota que el servidor rechazó un cobro por cuota agotada, para reflejarlo sin esperar la consulta. */
    fun marcarCuotaAgotada(negocioId: String? = negocioActualPlanId) {
        val targetId = negocioId ?: return
        val actual = estadoPara(targetId) ?: return
        val limite = actual.limite ?: return
        val actualizado = actual.copy(usadas = maxOf(actual.usadas, limite))
        estadosPorNegocio[targetId] = actualizado
        ultimaConsultaPorNegocio.remove(targetId)
        if (negocioActualPlanId == targetId) {
            _estado.value = actualizado
        }
    }

    /** Ajusta localmente el uso después de insertar una tanda de cobros históricos. */
    fun registrarCobrosHistoricosInsertados(negocioId: String, cantidad: Int) {
        if (cantidad <= 0) return
        val actual = estadoPara(negocioId) ?: return
        val actualizado = actual.copy(usadas = (actual.usadas + cantidad).coerceAtMost(actual.limite ?: Int.MAX_VALUE))
        estadosPorNegocio[negocioId] = actualizado
        ultimaConsultaPorNegocio.remove(negocioId)
        if (negocioActualPlanId == negocioId) _estado.value = actualizado
    }

    fun limpiar() {
        negocioActualPlanId = null
        estadosPorNegocio.clear()
        ultimaConsultaPorNegocio.clear()
        mutexPorNegocio.clear()
        _estado.value = null
        _activacionPendiente.value = false
    }
}
