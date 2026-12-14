// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data

import android.content.Context
import com.flabs.cobrate.core.model.Negocio
import com.flabs.cobrate.core.model.TipoNegocio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Fuente de negocios compartida en memoria (singleton) con persistencia local.
 *
 * MISMO patrón que [CuentaStore]: puente entre flujos para que todos lean la
 * MISMA lista de negocios, y cada cambio se persiste en [NegocioLocalStore].
 */
object NegocioStore {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _negocios = MutableStateFlow<List<Negocio>>(emptyList())
    val negocios: StateFlow<List<Negocio>> = _negocios

    // ---- CONTEXTO ACTIVO (C9) ----
    private val _negocioActivoId = MutableStateFlow<String?>(null)
    val negocioActivoId: StateFlow<String?> = _negocioActivoId

    // ---- SEÑAL DATOS LISTOS (CAPA 55) ----
    private val _listo = MutableStateFlow<Boolean>(true)
    val listo: StateFlow<Boolean> = _listo.asStateFlow()

    /** Establece el negocio activo para toda la aplicación. */
    fun seleccionarNegocio(id: String?) {
        _negocioActivoId.value = id
        recordarUltimo(id)
        if (id != null) {
            scope.launch {
                InMemoryOperationStore.recuperarAbiertas(id)
                InMemoryOperationStore.reconciliarDelta(id)
            }
        }
    }

    private var prefs: android.content.SharedPreferences? = null

    private fun claveUltimo(uid: String) = "ultimo_negocio_$uid"

    /** Guarda el negocio elegido para reabrir la app donde el usuario se quedó. */
    private fun recordarUltimo(id: String?) {
        val uid = currentSessionUid ?: return
        val p = prefs ?: return
        if (id == null) return
        p.edit().putString(claveUltimo(uid), id).apply()
    }

    /** Devuelve el último negocio elegido si todavía existe en la lista de la cuenta. */
    private fun ultimoValido(uid: String, existentes: List<Negocio>): String? {
        val id = prefs?.getString(claveUltimo(uid), null) ?: return null
        return id.takeIf { guardado -> existentes.any { it.id == guardado } }
    }

    /** Último negocio elegido por [uid], sin comprobar si sigue existiendo. */
    fun ultimoGuardado(uid: String): String? = prefs?.getString(claveUltimo(uid), null)

    /** Si todavía no hay negocio activo, vuelve al último que usó la persona. */
    fun restaurarUltimoSiHaceFalta() {
        if (_negocioActivoId.value != null) return
        val uid = currentSessionUid ?: return
        ultimoValido(uid, _negocios.value)?.let { _negocioActivoId.value = it }
    }

    // CAPA 8-SANEAMIENTO: Identidad de la sesión actual para aislamiento.
    private var currentSessionUid: String? = null

    private var localStore: NegocioLocalStore? = null

    private val repository by lazy { NegocioRepository() }

    /**
     * Inicializa el store y comienza a observar la sesión para cargar la caché local (C8).
     */
    fun init(context: Context) {
        val appContext = context.applicationContext
        if (localStore == null) {
            localStore = NegocioLocalStore(appContext)
            prefs = appContext.getSharedPreferences("negocio_activo", Context.MODE_PRIVATE)

            // Observar cambios de sesión
            scope.launch {
                CuentaStore.sesionActual.collect { cuenta ->
                    val newUid = cuenta?.id
                    if (newUid != currentSessionUid) {
                        currentSessionUid = newUid
                        if (newUid != null) {
                            _listo.value = false
                            try {
                                cargarDeDisco(newUid)
                            } finally {
                                _listo.value = true
                            }
                        } else {
                            _negocios.value = emptyList()
                            _listo.value = true
                        }
                    }
                }
            }
        }
    }

    private suspend fun cargarDeDisco(uid: String) {
        val guardadas = localStore?.leerUnaVez(uid) ?: emptyList()
        _negocios.value = guardadas.map { it.aModelo() }
        restaurarUltimoSiHaceFalta()
    }

    /**
     * Crea un negocio nuevo y lo persiste en Supabase y localmente.
     * Si la escritura en Supabase falla, la operación falla completa.
     * DECISIÓN CAPA 7d-1: No hay cola de sincronización; el servidor es fuente de verdad.
     */
    suspend fun crear(nombre: String, tipo: TipoNegocio, dueñoCuentaId: String, colorMarca: String? = null): Result<Negocio> {
        val negocio = Negocio(
            id = UUID.randomUUID().toString(),
            nombre = nombre.trim(),
            tipo = tipo,
            dueñoCuentaId = dueñoCuentaId,
            colorMarca = colorMarca?.trim()?.ifBlank { null }
        )
        
        val result = repository.crear(negocio)
        if (result.isSuccess) {
            val creado = result.getOrThrow()
            _negocios.value = _negocios.value + creado
            persistir()
            return Result.success(creado)
        }
        return Result.failure(result.exceptionOrNull() ?: Exception("Error desconocido en Supabase"))
    }

    /** Tope de trabajadores del negocio (null = sin límite). */
    suspend fun maxTrabajadores(negocioId: String): Int? =
        repository.obtenerMaxTrabajadores(negocioId).getOrNull()

    /** Edita nombre y tope de trabajadores en el servidor y, si sale bien, el nombre local. */
    suspend fun editar(negocioId: String, nombre: String?, tipo: TipoNegocio?, colorMarca: String?, max: Int?, limpiarMax: Boolean): Result<Unit> {
        val limpio = nombre?.trim()?.ifBlank { null }
        val resultado = repository.actualizarNegocio(negocioId, limpio, tipo, colorMarca, max, limpiarMax)
        if (resultado.isSuccess) {
            _negocios.value = _negocios.value.map {
                if (it.id == negocioId) it.copy(nombre = limpio ?: it.nombre, tipo = tipo ?: it.tipo, colorMarca = colorMarca ?: it.colorMarca) else it
            }
            persistir()
        }
        return resultado
    }

    /** Activa o desactiva "Avisar en voz alta" del negocio y lo persiste localmente si el servidor lo acepta. */
    suspend fun actualizarConfiguracionVoz(negocioId: String, vozActiva: Boolean, modo: com.flabs.cobrate.core.model.ModoVoz, velocidad: Float): Result<Unit> {
        val resultado = repository.actualizarVozNegocio(negocioId, vozActiva, modo, velocidad)
        if (resultado.isSuccess) {
            _negocios.value = _negocios.value.map {
                if (it.id == negocioId) it.copy(vozActiva = vozActiva, modoVoz = modo, velocidadVoz = velocidad) else it
            }
            persistir()
        }
        return resultado
    }

    suspend fun actualizarVozActiva(negocioId: String, vozActiva: Boolean): Result<Unit> {
        val negocio = buscarPorId(negocioId) ?: return Result.failure(IllegalArgumentException("Negocio no encontrado"))
        return actualizarConfiguracionVoz(negocioId, vozActiva, negocio.modoVoz, negocio.velocidadVoz)
    }

    /** Actualiza en memoria y disco un negocio recibido por Realtime o recarga puntual. */
    fun actualizarDesdeRemoto(negocioActualizado: Negocio) {
        val actual = _negocios.value
        val idx = actual.indexOfFirst { it.id == negocioActualizado.id }
        if (idx >= 0) {
            if (actual[idx] == negocioActualizado) return
            val nuevaLista = actual.toMutableList().also { it[idx] = negocioActualizado }
            _negocios.value = nuevaLista
            scope.launch { persistir() }
        }
    }

    /** Recarga un negocio puntual desde Supabase para reflejar cambios recientes del dueño (p. ej. vozActiva). */
    suspend fun refrescarNegocio(negocioId: String) {
        val resultado = repository.obtenerPorId(negocioId)
        val remoto = resultado.getOrNull() ?: return
        actualizarDesdeRemoto(remoto)
    }

    /** Busca un negocio por su id. Null si no existe. */
    fun buscarPorId(negocioId: String): Negocio? =
        _negocios.value.find { it.id == negocioId }

    /**
     * Sincroniza (reemplaza) los negocios locales con los del servidor.
     * CAPA 7d-2.
     */
    fun sincronizar(nuevosNegocios: List<Negocio>) {
        _negocios.value = nuevosNegocios
        restaurarUltimoSiHaceFalta()
        scope.launch { persistir() }
    }

    /** Selecciona determinísticamente un negocio elegible si aún no hay negocio activo (CAPA 70 P7). */
    fun asegurarSeleccionSiFalta(
        uid: String,
        relaciones: List<com.flabs.cobrate.core.model.RelacionCuentaNegocio>
    ) {
        val elegibles = _negocios.value.filter { neg ->
            val esDueno = neg.dueñoCuentaId == uid
            val rel = relaciones.find { it.cuentaId == uid && it.negocioId == neg.id }
            esDueno || rel?.estado == com.flabs.cobrate.core.model.EstadoRelacion.ACTIVA
        }
        val actual = _negocioActivoId.value
        if (actual != null && elegibles.any { it.id == actual }) return
        val preferido = if (elegibles.isNotEmpty()) {
            val ultimo = ultimoGuardado(uid)
            elegibles.find { it.id == ultimo }
                ?: elegibles.find { it.dueñoCuentaId == uid }
                ?: elegibles.first()
        } else {
            null
        }
        if (preferido?.id != actual) {
            seleccionarNegocio(preferido?.id)
        }
    }

    /** Quita un negocio de la memoria y el disco (CAPA 41). */
    fun quitarNegocio(negocioId: String) {
        _negocios.value = _negocios.value.filterNot { it.id == negocioId }
        if (_negocioActivoId.value == negocioId) {
            _negocioActivoId.value = null
        }
        scope.launch { persistir() }
    }

    /**
     * Limpia la memoria local (usado en Logout para evitar fuga de datos).
     */
    fun limpiar() {
        _negocios.value = emptyList()
        _negocioActivoId.value = null
        currentSessionUid = null
        _listo.value = true
    }

    /**
     * CAPA 8-SANEAMIENTO: Persistencia suspendida y aislada.
     */
    private suspend fun persistir() {
        val uid = currentSessionUid ?: return
        val store = localStore ?: return
        val snapshot = _negocios.value
        store.guardar(uid, snapshot)
    }
}
