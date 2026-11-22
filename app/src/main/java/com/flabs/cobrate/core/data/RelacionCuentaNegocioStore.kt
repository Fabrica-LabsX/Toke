// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data

import android.content.Context
import com.flabs.cobrate.core.model.EstadoRelacion
import com.flabs.cobrate.core.model.RelacionCuentaNegocio
import com.flabs.cobrate.core.model.RolCuentaNegocio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fuente de relaciones Cuenta↔Negocio compartida en memoria (singleton) con
 * persistencia local.
 *
 * MISMO patrón que [CuentaStore]: todos leen/actualizan la MISMA lista de
 * relaciones, y cada cambio se persiste en [RelacionCuentaNegocioLocalStore].
 */
object RelacionCuentaNegocioStore {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _relaciones = MutableStateFlow<List<RelacionCuentaNegocio>>(emptyList())
    val relaciones: StateFlow<List<RelacionCuentaNegocio>> = _relaciones

    // ---- SEÑAL DATOS LISTOS (CAPA 55) ----
    private val _listo = MutableStateFlow<Boolean>(false)
    val listo: StateFlow<Boolean> = _listo.asStateFlow()

    private var localStore: RelacionCuentaNegocioLocalStore? = null

    private val repository by lazy { RelacionCuentaNegocioRepository() }

    /**
     * Inicializa el store con el contexto de la app y carga las relaciones
     * persistidas. Llamar varias veces es seguro (solo inicializa una vez).
     */
    fun init(context: Context) {
        val appContext = context.applicationContext
        if (localStore == null) {
            val store = RelacionCuentaNegocioLocalStore(appContext)
            localStore = store
            scope.launch {
                try {
                    _relaciones.value = store.leerUnaVez().map { it.aModelo() }
                } finally {
                    _listo.value = true
                }
            }
        }
    }

    /** 
     * Crea (agrega) una relación nueva en Supabase y localmente. 
     * Si falla en Supabase, la operación falla completa.
     * DECISIÓN CAPA 7d-1: El servidor es la fuente de verdad.
     */
    suspend fun crear(cuentaId: String, negocioId: String, rol: RolCuentaNegocio): Result<RelacionCuentaNegocio> {
        val relacion = RelacionCuentaNegocio(
            cuentaId = cuentaId,
            negocioId = negocioId,
            rol = rol,
            estado = EstadoRelacion.ACTIVA,
            fechaVinculacion = System.currentTimeMillis()
        )
        
        val result = repository.crear(relacion)
        if (result.isSuccess) {
            val creada = result.getOrThrow()
            _relaciones.value = _relaciones.value + creada
            persistir()
            return Result.success(creada)
        }
        return Result.failure(result.exceptionOrNull() ?: Exception("Error en Supabase"))
    }

    /** Relaciones de una cuenta (todas, independientemente del estado). */
    fun relacionesDe(cuentaId: String): List<RelacionCuentaNegocio> =
        _relaciones.value.filter { it.cuentaId == cuentaId }

    /**
     * Sincroniza (reemplaza) las relaciones locales con las del servidor,
     * pero solo para el alcance de la cuenta indicada, preservando las demás.
     * CAPA 7d-2.
     */
    fun sincronizar(cuentaIdSincronizada: String, nuevasRelaciones: List<RelacionCuentaNegocio>) {
        val relacionesDeOtrasCuentas = _relaciones.value.filter { it.cuentaId != cuentaIdSincronizada }
        _relaciones.value = relacionesDeOtrasCuentas + nuevasRelaciones
        persistir()
    }

    /**
     * Sincroniza (reemplaza) las relaciones locales con las del servidor
     * para un negocio específico, preservando las de otros negocios.
     * CAPA 23.
     */
    fun sincronizarNegocio(negocioIdSincronizado: String, nuevasRelaciones: List<RelacionCuentaNegocio>) {
        val relacionesDeOtrosNegocios = _relaciones.value.filter { it.negocioId != negocioIdSincronizado }
        _relaciones.value = relacionesDeOtrosNegocios + nuevasRelaciones
        persistir()
    }

    /** Quita una relación localmente (CAPA 40). */
    fun quitarRelacion(negocioId: String, cuentaId: String) {
        _relaciones.value = _relaciones.value.filterNot { it.negocioId == negocioId && it.cuentaId == cuentaId }
        persistir()
    }

    /** Quita todas las relaciones de un negocio localmente (CAPA 41). */
    fun quitarPorNegocio(negocioId: String) {
        _relaciones.value = _relaciones.value.filterNot { it.negocioId == negocioId }
        persistir()
    }

    /**
     * Limpia la memoria local y el disco (usado en Logout para evitar fuga de datos entre cuentas).
     */
    fun limpiar() {
        _relaciones.value = emptyList()
        _listo.value = true
        persistir()
    }

    private fun persistir() {
        localStore?.let { store ->
            val snapshot = _relaciones.value
            scope.launch { store.guardar(snapshot) }
        }
    }
}
