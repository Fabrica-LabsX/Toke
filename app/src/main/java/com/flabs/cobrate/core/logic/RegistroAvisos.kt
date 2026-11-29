// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Collections

private val Context.registroAvisosDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "registro_avisos"
)

/**
 * Registro persistente + en memoria para evitar notificaciones duplicadas entre Realtime y FCM
 * incluso tras cerrar/reabrir la app o cerrar/abrir sesión (CAPA 53 + CAPA 65 P2).
 * Mantiene un conjunto de operaciones en curso y hasta [MAX_CAPACIDAD] IDs completados.
 */
object RegistroAvisos {
    private const val MAX_CAPACIDAD = 200
    private val keyAvisados = stringPreferencesKey("avisados_ids")
    private val json = Json { ignoreUnknownKeys = true }

    private val avisados = Collections.synchronizedList(mutableListOf<String>())
    private val enCurso = Collections.synchronizedSet(mutableSetOf<String>())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cargaMutex = Mutex()
    private val persistenciaMutex = Mutex()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cargadoDesdeDisco: Boolean = false

    /** Inicializa el almacenamiento persistente en segundo plano. */
    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (!cargadoDesdeDisco) {
            scope.launch {
                asegurarCargado(ctx)
            }
        }
    }

    /** Garantiza que los IDs persistidos en DataStore ya estén cargados en memoria. */
    suspend fun asegurarCargado(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (cargadoDesdeDisco) return
        cargaMutex.withLock {
            if (cargadoDesdeDisco) return
            runCatching {
                val prefs = ctx.registroAvisosDataStore.data.first()
                val raw = prefs[keyAvisados]
                if (!raw.isNullOrBlank()) {
                    val guardados = json.decodeFromString<List<String>>(raw)
                    synchronized(avisados) {
                        val combinados = (guardados + avisados).distinct()
                        val recortados = if (combinados.size > MAX_CAPACIDAD) {
                            combinados.takeLast(MAX_CAPACIDAD)
                        } else {
                            combinados
                        }
                        avisados.clear()
                        avisados.addAll(recortados)
                    }
                }
            }.onFailure {
                LogSeguro.w("RegistroAvisos", "No se pudo leer caché persistente de avisos", it)
            }
            cargadoDesdeDisco = true
        }
    }

    /** Variante bloqueante breve para callbacks de sistema en hilo de fondo (ej. FCM). */
    fun asegurarCargadoSync(context: Context) {
        if (cargadoDesdeDisco) return
        runBlocking {
            withTimeoutOrNull(1_500L) {
                asegurarCargado(context)
            }
        }
    }

    /**
     * Intenta reservar [id] para procesarlo sin duplicar trabajo concurrente.
     * Devuelve false si ya está completado o en curso; true si se reservó.
     */
    fun intentarIniciar(id: String): Boolean {
        synchronized(avisados) {
            if (avisados.contains(id) || enCurso.contains(id)) {
                return false
            }
            enCurso.add(id)
            return true
        }
    }

    /** Marca [id] como completado definitivamente tras publicar el aviso con éxito y persiste en disco. */
    fun marcarCompletado(id: String) {
        val snapshotParaPersistir: List<String>? = synchronized(avisados) {
            enCurso.remove(id)
            if (!avisados.contains(id)) {
                if (avisados.size >= MAX_CAPACIDAD) {
                    avisados.removeAt(0)
                }
                avisados.add(id)
                avisados.toList()
            } else {
                null
            }
        }
        if (snapshotParaPersistir != null) {
            programarPersistencia(snapshotParaPersistir)
        }
    }

    /** Libera [id] de enCurso tras un fallo recuperable para permitir un reintento posterior. */
    fun liberarEnCurso(id: String) {
        synchronized(avisados) {
            enCurso.remove(id)
        }
    }

    fun yaCompletado(id: String): Boolean = synchronized(avisados) { avisados.contains(id) }

    fun estaEnCurso(id: String): Boolean = synchronized(avisados) { enCurso.contains(id) }

    /** Devuelve true si la operación ya fue avisada anteriormente. Si no, la registra, persiste y devuelve false. */
    fun yaNotificadoOAgregar(id: String): Boolean {
        var snapshotParaPersistir: List<String>? = null
        val yaEstaba = synchronized(avisados) {
            if (avisados.contains(id)) {
                true
            } else {
                if (avisados.size >= MAX_CAPACIDAD) {
                    avisados.removeAt(0)
                }
                avisados.add(id)
                snapshotParaPersistir = avisados.toList()
                false
            }
        }
        snapshotParaPersistir?.let { programarPersistencia(it) }
        return yaEstaba
    }

    private fun programarPersistencia(snapshot: List<String>) {
        val ctx = appContext ?: return
        scope.launch {
            persistenciaMutex.withLock {
                runCatching {
                    val serializado = json.encodeToString(snapshot)
                    ctx.registroAvisosDataStore.edit { prefs ->
                        prefs[keyAvisados] = serializado
                    }
                }.onFailure {
                    LogSeguro.w("RegistroAvisos", "No se pudo persistir registro de avisos", it)
                }
            }
        }
    }

    /** Limpia el registro en memoria (y en DataStore si se inicializó Context, útil en pruebas). */
    fun limpiar() {
        synchronized(avisados) {
            avisados.clear()
            enCurso.clear()
        }
        cargadoDesdeDisco = false
    }
}
