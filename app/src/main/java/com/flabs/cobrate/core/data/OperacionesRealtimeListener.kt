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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Cálculo puro del backoff exponencial para re-suscripción de canales Realtime. */
internal object RealtimeBackoff {
    private const val BASE_MS = 2_000L
    private const val MAX_MS = 30_000L

    fun calcularDelayMs(intento: Int): Long {
        if (intento <= 0) return BASE_MS
        var delayMs = BASE_MS
        repeat(intento.coerceAtMost(10)) {
            delayMs = (delayMs * 2L).coerceAtMost(MAX_MS)
        }
        return delayMs
    }
}

/**
 * Listener de cambios en tiempo real para la tabla 'operaciones'.
 * CAPA-REALTIME paso 2 + CAPA 64 (P1).
 *
 * Singleton que gestiona múltiples canales de Realtime (uno por negocio),
 * registra `postgresChangeFlow` con arranque inmediato ([CoroutineStart.UNDISPATCHED])
 * ANTES de llamar a `subscribe()`, y reintenta / re-suscribe con backoff exponencial
 * si el canal cae a `UNSUBSCRIBED`.
 */
internal object OperacionesRealtimeListener {

    private const val TAG = "OperacionesRealtime"
    private const val MAX_REINTENTOS_SUSCRIPCION = 5
    private var job = SupervisorJob()
    private var scope = CoroutineScope(job + Dispatchers.IO)
    private val channels = mutableMapOf<String, RealtimeChannel>()
    private val resubscribeJobs = mutableMapOf<String, Job>()

    private val _eventos = MutableSharedFlow<PostgresAction>(extraBufferCapacity = 64)
    /** Flujo de todos los eventos de Postgres recibidos (Insert/Update/Delete). */
    val eventos: SharedFlow<PostgresAction> = _eventos.asSharedFlow()

    /** Retorna de forma atómica y segura el conjunto de IDs de negocios actualmente escuchados. */
    fun canalesActivos(): Set<String> = synchronized(channels) {
        channels.keys.toSet()
    }

    /** Devuelve los IDs de [negocioIds] cuyo canal falta o está UNSUBSCRIBED (no interrumpe SUBSCRIBING). */
    fun canalesNoSuscritos(negocioIds: Set<String>): Set<String> = synchronized(channels) {
        negocioIds.filter { id ->
            val ch = channels[id]
            ch == null || ch.status.value == RealtimeChannel.Status.UNSUBSCRIBED
        }.toSet()
    }

    /** Actualiza el JWT de autenticación en los canales de operaciones ya suscritos. */
    suspend fun actualizarAuth(token: String) {
        val snapshot = synchronized(channels) {
            channels.values.filter { it.status.value == RealtimeChannel.Status.SUBSCRIBED }
        }
        snapshot.forEach { ch ->
            runCatching { ch.updateAuth(token) }
                .onFailure { LogSeguro.w(TAG, "No se pudo actualizar auth del canal ${ch.topic}", it) }
        }
    }

    /**
     * Inicia la suscripción al canal de Realtime para un negocio de forma atómica.
     * Registra el flujo `postgresChangeFlow` con [CoroutineStart.UNDISPATCHED] antes de `subscribe()`.
     */
    fun iniciarEscucha(negocioId: String) {
        val newChannel = synchronized(channels) {
            if (channels.containsKey(negocioId)) return
            val supabase = SupabaseClientProvider.supabase
            val channel = supabase.realtime.channel("operaciones_$negocioId") {}
            channels[negocioId] = channel
            resubscribeJobs.remove(negocioId)?.cancel()
            channel
        }

        val negTag = negocioId.take(8)

        // Registrar postgresChangeFlow antes de subscribe()
        val changeFlow = newChannel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "operaciones"
            filter("negocio_id", FilterOperator.EQ, negocioId)
        }

        // UNDISPATCHED asegura que addPostgresChange ejecute en el callbackFlow antes de subscribe()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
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
            var vioActividad = false
            newChannel.status.collect { st ->
                LogSeguro.d(TAG, "Canal operaciones_$negTag estado=$st")
                if (st == RealtimeChannel.Status.SUBSCRIBING || st == RealtimeChannel.Status.SUBSCRIBED) {
                    vioActividad = true
                } else if (vioActividad && st == RealtimeChannel.Status.UNSUBSCRIBED) {
                    val sigueSiendoActual = synchronized(channels) { channels[negocioId] === newChannel }
                    if (sigueSiendoActual) {
                        LogSeguro.w(TAG, "Canal operaciones_$negTag cayó a UNSUBSCRIBED; programando re-suscripción")
                        programarResuscripcion(negocioId, esperaMs = RealtimeBackoff.calcularDelayMs(0))
                    }
                }
            }
        }

        scope.launch {
            suscribirConReintentos(newChannel, negocioId, negTag)
        }
    }

    private fun programarResuscripcion(negocioId: String, esperaMs: Long) {
        synchronized(channels) {
            if (!channels.containsKey(negocioId)) return
            if (resubscribeJobs[negocioId]?.isActive == true) return
            resubscribeJobs[negocioId] = scope.launch {
                delay(esperaMs)
                resuscribir(negocioId)
            }
        }
    }

    /** Reestablece un canal cuyo estado dejó de estar SUBSCRIBED. */
    fun resuscribir(negocioId: String) {
        val anterior = synchronized(channels) {
            resubscribeJobs.remove(negocioId)?.cancel()
            val ch = channels[negocioId]
            if (ch != null && ch.status.value == RealtimeChannel.Status.SUBSCRIBED) {
                return
            }
            channels.remove(negocioId)
        }
        if (anterior != null) {
            scope.launch {
                if (anterior.status.value != RealtimeChannel.Status.UNSUBSCRIBED) {
                    runCatching { anterior.unsubscribe() }
                }
                runCatching { SupabaseClientProvider.supabase.realtime.removeChannel(anterior) }
                iniciarEscucha(negocioId)
            }
        } else {
            iniciarEscucha(negocioId)
        }
    }

    private suspend fun suscribirConReintentos(channel: RealtimeChannel, negocioId: String, negTag: String) {
        repeat(MAX_REINTENTOS_SUSCRIPCION) { intento ->
            val sigueSiendoActual = synchronized(channels) { channels[negocioId] === channel }
            if (!sigueSiendoActual) return

            val res = runCatching { channel.subscribe(blockUntilSubscribed = true) }
            if (res.isSuccess) {
                LogSeguro.d(TAG, "Canal operaciones_$negTag suscrito (intento=${intento + 1})")
                return
            }
            val err = res.exceptionOrNull()
            if (err is CancellationException) throw err
            LogSeguro.w(TAG, "Fallo al suscribir operaciones_$negTag (intento=${intento + 1})", err)
            if (intento + 1 < MAX_REINTENTOS_SUSCRIPCION) {
                delay(RealtimeBackoff.calcularDelayMs(intento))
            }
        }
        LogSeguro.e(TAG, "Canal operaciones_$negTag no pudo suscribirse tras $MAX_REINTENTOS_SUSCRIPCION intentos", null)
    }

    /**
     * Cancela todas las suscripciones y libera los canales de forma atómica y esperable.
     */
    suspend fun detenerTodo() = withContext(Dispatchers.IO) {
        synchronized(channels) {
            resubscribeJobs.values.forEach { it.cancel() }
            resubscribeJobs.clear()
        }
        job.cancel()

        job = SupervisorJob()
        scope = CoroutineScope(job + Dispatchers.IO)

        val canalesACancelar = synchronized(channels) {
            val lista = channels.values.toList()
            channels.clear()
            lista
        }

        canalesACancelar.forEach { ch ->
            if (ch.status.value != RealtimeChannel.Status.UNSUBSCRIBED) {
                runCatching { ch.unsubscribe() }.onFailure { e ->
                    LogSeguro.w(TAG, "Fallo al desuscribir canal de operaciones", e)
                }
            }
            runCatching { SupabaseClientProvider.supabase.realtime.removeChannel(ch) }
        }
    }

    /**
     * Detiene la escucha de un negocio específico de forma atómica.
     */
    fun detenerNegocio(negocioId: String) {
        val channel = synchronized(channels) {
            resubscribeJobs.remove(negocioId)?.cancel()
            channels.remove(negocioId)
        }
        channel?.let { ch ->
            scope.launch {
                if (ch.status.value != RealtimeChannel.Status.UNSUBSCRIBED) {
                    runCatching { ch.unsubscribe() }
                }
                runCatching { SupabaseClientProvider.supabase.realtime.removeChannel(ch) }
            }
        }
    }
}
