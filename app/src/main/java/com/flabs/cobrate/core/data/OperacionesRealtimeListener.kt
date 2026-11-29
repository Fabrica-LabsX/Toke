// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data

import com.flabs.cobrate.core.logic.LogSeguro
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Listener de cambios en tiempo real para la tabla 'operaciones'.
 * CAPA-REALTIME paso 2.
 *
 * Singleton que gestiona múltiples canales de Realtime (uno por negocio),
 * registra `postgresChangeFlow` ANTES de llamar a `subscribe()` y reintenta
 * con backoff controlado ante fallos de suscripción.
 */
internal object OperacionesRealtimeListener {

    private const val TAG = "OperacionesRealtime"
    private const val MAX_REINTENTOS_SUSCRIPCION = 3
    private var job = SupervisorJob()
    private var scope = CoroutineScope(job + Dispatchers.IO)
    private val channels = mutableMapOf<String, RealtimeChannel>()

    private val _eventos = MutableSharedFlow<PostgresAction>(extraBufferCapacity = 64)
    /** Flujo de todos los eventos de Postgres recibidos (Insert/Update/Delete). */
    val eventos: SharedFlow<PostgresAction> = _eventos.asSharedFlow()

    /** Retorna de forma atómica y segura el conjunto de IDs de negocios actualmente escuchados. */
    fun canalesActivos(): Set<String> = synchronized(channels) {
        channels.keys.toSet()
    }

    /** Devuelve los IDs de [negocioIds] cuyo canal falta o no está en estado SUBSCRIBED. */
    fun canalesNoSuscritos(negocioIds: Set<String>): Set<String> = synchronized(channels) {
        negocioIds.filter { id ->
            val ch = channels[id]
            ch == null || ch.status.value != RealtimeChannel.Status.SUBSCRIBED
        }.toSet()
    }

    /**
     * Inicia la suscripción al canal de Realtime para un negocio de forma atómica.
     * Registra el flujo `postgresChangeFlow` antes de invocar `subscribe()`.
     */
    fun iniciarEscucha(negocioId: String) {
        val newChannel = synchronized(channels) {
            if (channels.containsKey(negocioId)) return
            val supabase = SupabaseClientProvider.supabase
            val channel = supabase.realtime.channel("operaciones_$negocioId") {}
            channels[negocioId] = channel
            channel
        }

        val negTag = negocioId.take(8)

        // Registrar postgresChangeFlow antes de subscribe()
        val changeFlow = newChannel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "operaciones"
            filter("negocio_id", FilterOperator.EQ, negocioId)
        }

        scope.launch {
            runCatching {
                changeFlow.collect { action ->
                    _eventos.emit(action)
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                LogSeguro.w(TAG, "Error en flujo Realtime para operaciones ($negTag)", e)
            }
        }

        scope.launch {
            newChannel.status.collect { st ->
                LogSeguro.d(TAG, "Canal operaciones_$negTag estado=$st")
            }
        }

        scope.launch {
            suscribirConReintentos(newChannel, negTag)
        }
    }

    /** Reestablece un canal cuyo estado dejó de estar SUBSCRIBED. */
    fun resuscribir(negocioId: String) {
        val anterior = synchronized(channels) {
            val ch = channels[negocioId]
            if (ch != null && ch.status.value == RealtimeChannel.Status.SUBSCRIBED) {
                return
            }
            channels.remove(negocioId)
        }
        if (anterior != null) {
            scope.launch {
                runCatching { anterior.unsubscribe() }
                iniciarEscucha(negocioId)
            }
        } else {
            iniciarEscucha(negocioId)
        }
    }

    private suspend fun suscribirConReintentos(channel: RealtimeChannel, negTag: String) {
        var esperaMs = 2_000L
        repeat(MAX_REINTENTOS_SUSCRIPCION) { intento ->
            val res = runCatching { channel.subscribe(blockUntilSubscribed = true) }
            if (res.isSuccess) {
                LogSeguro.d(TAG, "Canal operaciones_$negTag suscrito (intento=${intento + 1})")
                return
            }
            val err = res.exceptionOrNull()
            if (err is CancellationException) throw err
            LogSeguro.w(TAG, "Fallo al suscribir operaciones_$negTag (intento=${intento + 1})", err)
            if (intento + 1 < MAX_REINTENTOS_SUSCRIPCION) {
                delay(esperaMs)
                esperaMs *= 2
            }
        }
        LogSeguro.e(TAG, "Canal operaciones_$negTag no pudo suscribirse tras $MAX_REINTENTOS_SUSCRIPCION intentos", null)
    }

    /**
     * Cancela todas las suscripciones y libera los canales de forma atómica y esperable.
     */
    suspend fun detenerTodo() = withContext(Dispatchers.IO) {
        job.cancel()

        job = SupervisorJob()
        scope = CoroutineScope(job + Dispatchers.IO)

        val canalesACancelar = synchronized(channels) {
            val lista = channels.values.toList()
            channels.clear()
            lista
        }

        canalesACancelar.forEach { ch ->
            runCatching { ch.unsubscribe() }.onFailure { e ->
                LogSeguro.w(TAG, "Fallo al desuscribir canal de operaciones", e)
            }
        }
    }

    /**
     * Detiene la escucha de un negocio específico de forma atómica.
     */
    fun detenerNegocio(negocioId: String) {
        val channel = synchronized(channels) {
            channels.remove(negocioId)
        }
        channel?.let { ch ->
            scope.launch {
                runCatching { ch.unsubscribe() }
            }
        }
    }
}
