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

/** Estado de deduplicación de un aviso de operación en [RegistroAvisos]. */
enum class EstadoRegistroAviso {
    NO_PROCESADO,
    EN_CURSO,
    PUBLICADA,
    OMITIDA,
}

/**
 * Registro persistente + en memoria para evitar notificaciones duplicadas entre Realtime y FCM
 * incluso tras cerrar/reabrir la app o cerrar/abrir sesión (CAPA 53 + CAPA 65 P2).
 * Mantiene un mapa de operaciones en curso (con propietario) y hasta [MAX_CAPACIDAD] IDs
 * terminales diferenciados entre publicados ([avisados]) y omitidos intencionalmente ([omitidos]).
 */
object RegistroAvisos {
    const val PROPIETARIO_FCM = "fcm"
    const val PROPIETARIO_DEFECTO = "default"

    private const val MAX_CAPACIDAD = 200
    private val keyAvisados = stringPreferencesKey("avisados_ids")
    private val keyOmitidos = stringPreferencesKey("omitidos_ids")
    private val json = Json { ignoreUnknownKeys = true }

    private val avisados = Collections.synchronizedList(mutableListOf<String>())
    private val omitidos = Collections.synchronizedList(mutableListOf<String>())
    private val enCurso = mutableMapOf<String, String>()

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
                val rawOmitidos = prefs[keyOmitidos]
                if (!rawOmitidos.isNullOrBlank()) {
                    val guardadosOmitidos = json.decodeFromString<List<String>>(rawOmitidos)
                    synchronized(avisados) {
                        val combinados = (guardadosOmitidos + omitidos).distinct()
                            .filterNot { avisados.contains(it) }
                        val recortados = if (combinados.size > MAX_CAPACIDAD) {
                            combinados.takeLast(MAX_CAPACIDAD)
                        } else {
                            combinados
                        }
                        omitidos.clear()
                        omitidos.addAll(recortados)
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
     * Intenta reservar [id] de forma atómica para [propietario] sin duplicar trabajo concurrente.
     * Devuelve false si ya está publicado, omitido terminalmente o en curso; true si se reservó.
     */
    fun intentarIniciar(id: String, propietario: String = PROPIETARIO_DEFECTO): Boolean {
        synchronized(avisados) {
            if (avisados.contains(id) || omitidos.contains(id) || enCurso.containsKey(id)) {
                return false
            }
            enCurso[id] = propietario
            return true
        }
    }

    /**
     * Permite a un flujo que ya reservó [id] con [propietario] (ej. FCM -> [CobroPushWorker])
     * reclamar la ejecución o adquirirla si aún no estaba en curso (ej. tras un reintento o reinicio).
     * Devuelve false si [id] ya alcanzó un estado terminal o si otra ruta distinta lo tiene en curso.
     */
    fun reclamarOIniciar(id: String, propietario: String): Boolean {
        synchronized(avisados) {
            if (avisados.contains(id) || omitidos.contains(id)) {
                return false
            }
            val actual = enCurso[id]
            return when {
                actual == null -> {
                    enCurso[id] = propietario
                    true
                }
                actual == propietario -> true
                else -> false
            }
        }
    }

    /** Marca [id] como publicado exitosamente y persiste en disco. */
    fun marcarPublicada(id: String) {
        var snapshotAvisados: List<String>? = null
        var snapshotOmitidos: List<String>? = null
        synchronized(avisados) {
            enCurso.remove(id)
            if (omitidos.remove(id)) {
                snapshotOmitidos = omitidos.toList()
            }
            if (!avisados.contains(id)) {
                if (avisados.size >= MAX_CAPACIDAD) {
                    avisados.removeAt(0)
                }
                avisados.add(id)
                snapshotAvisados = avisados.toList()
            }
        }
        if (snapshotAvisados != null || snapshotOmitidos != null) {
            programarPersistencia(snapshotAvisados, snapshotOmitidos)
        }
    }

    /** Alias compatible hacia atrás de [marcarPublicada]. */
    fun marcarCompletado(id: String) = marcarPublicada(id)

    /**
     * Marca [id] como omitido intencionalmente (estado terminal distinto de publicado)
     * para evitar que FCM y Realtime vuelvan a procesarlo indefinidamente.
     */
    fun marcarOmitida(id: String) {
        var snapshotOmitidos: List<String>? = null
        synchronized(avisados) {
            enCurso.remove(id)
            if (avisados.contains(id)) {
                return
            }
            if (!omitidos.contains(id)) {
                if (omitidos.size >= MAX_CAPACIDAD) {
                    omitidos.removeAt(0)
                }
                omitidos.add(id)
                snapshotOmitidos = omitidos.toList()
            }
        }
        if (snapshotOmitidos != null) {
            programarPersistencia(null, snapshotOmitidos)
        }
    }

    /** Libera [id] de enCurso tras un fallo recuperable para permitir un reintento posterior. */
    fun liberarEnCurso(id: String) {
        synchronized(avisados) {
            enCurso.remove(id)
        }
    }

    /** Libera [id] de enCurso solo si sigue reservado por [propietario]. */
    fun liberarEnCurso(id: String, propietario: String) {
        synchronized(avisados) {
            if (enCurso[id] == propietario) {
                enCurso.remove(id)
            }
        }
    }

    fun yaCompletado(id: String): Boolean = synchronized(avisados) {
        avisados.contains(id) || omitidos.contains(id)
    }

    fun fuePublicada(id: String): Boolean = synchronized(avisados) { avisados.contains(id) }

    fun fueOmitida(id: String): Boolean = synchronized(avisados) { omitidos.contains(id) }

    fun estaEnCurso(id: String): Boolean = synchronized(avisados) { enCurso.containsKey(id) }

    fun estadoDe(id: String): EstadoRegistroAviso = synchronized(avisados) {
        when {
            avisados.contains(id) -> EstadoRegistroAviso.PUBLICADA
            omitidos.contains(id) -> EstadoRegistroAviso.OMITIDA
            enCurso.containsKey(id) -> EstadoRegistroAviso.EN_CURSO
            else -> EstadoRegistroAviso.NO_PROCESADO
        }
    }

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
        snapshotParaPersistir?.let { programarPersistencia(it, null) }
        return yaEstaba
    }

    private fun programarPersistencia(snapshotAvisados: List<String>?, snapshotOmitidos: List<String>?) {
        val ctx = appContext ?: return
        scope.launch {
            persistenciaMutex.withLock {
                runCatching {
                    val avisadosJson = snapshotAvisados?.let { json.encodeToString(it) }
                    val omitidosJson = snapshotOmitidos?.let { json.encodeToString(it) }
                    ctx.registroAvisosDataStore.edit { prefs ->
                        if (avisadosJson != null) prefs[keyAvisados] = avisadosJson
                        if (omitidosJson != null) prefs[keyOmitidos] = omitidosJson
                    }
                }.onFailure {
                    LogSeguro.w("RegistroAvisos", "No se pudo persistir registro de avisos", it)
                }
            }
        }
    }

    /** Limpia el registro en memoria (útil en pruebas). */
    fun limpiar() {
        synchronized(avisados) {
            avisados.clear()
            omitidos.clear()
            enCurso.clear()
        }
        cargadoDesdeDisco = false
    }
}
