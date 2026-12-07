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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Listener de Realtime para cambios en metodos_de_cobro por negocio.
 * CAPA 64 (P1): registro síncrono antes de subscribe(), log de estado y re-suscripción con backoff.
 */
object MetodoDeCobroRealtimeListener {

    private const val TAG = "MetodoCobroRealtime"
    private const val MAX_REINTENTOS_SUSCRIPCION = 5
    private var job = SupervisorJob()
    private var scope = CoroutineScope(job + Dispatchers.IO)

    private val channels = mutableMapOf<String, RealtimeChannel>()
    private val resubscribeJobs = mutableMapOf<String, Job>()

    private val _eventos = MutableSharedFlow<PostgresAction>(extraBufferCapacity = 64)
    val eventos: Flow<PostgresAction> = _eventos

    fun canalesNoSuscritos(negocioIds: Set<String>): Set<String> = synchronized(channels) {
        negocioIds.filter { id ->
            val ch = channels[id]
            ch == null || ch.status.value == RealtimeChannel.Status.UNSUBSCRIBED
        }.toSet()
    }

    suspend fun actualizarAuth(token: String) {
        val snapshot = synchronized(channels) {
            channels.values.filter { it.status.value == RealtimeChannel.Status.SUBSCRIBED }
        }
        snapshot.forEach { ch ->
            runCatching { ch.updateAuth(token) }
                .onFailure { LogSeguro.w(TAG, "No se pudo actualizar auth de canal métodos", it) }
        }
    }

    /**
     * Inicia la suscripción al canal para un negocio.
     */
    fun iniciarEscucha(negocioId: String) {
        val newChannel = synchronized(channels) {
            if (channels.containsKey(negocioId)) return
            val supabase = SupabaseClientProvider.supabase
            val channel = supabase.realtime.channel("metodos_$negocioId") {}
            channels[negocioId] = channel
            resubscribeJobs.remove(negocioId)?.cancel()
            channel
        }

        val negTag = negocioId.take(8)
        val changeFlow = newChannel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "metodos_de_cobro"
            filter("negocio_id", FilterOperator.EQ, negocioId)
        }

        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            runCatching {
                changeFlow.collect { action ->
                    _eventos.emit(action)
                }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                LogSeguro.w(TAG, "Error en flujo Realtime para metodos_de_cobro ($negTag)", e)
            }
        }

        scope.launch {
            var vioActividad = false
            newChannel.status.collect { st ->
                LogSeguro.d(TAG, "Canal metodos_$negTag estado=$st")
                if (st == RealtimeChannel.Status.SUBSCRIBING || st == RealtimeChannel.Status.SUBSCRIBED) {
                    vioActividad = true
                } else if (vioActividad && st == RealtimeChannel.Status.UNSUBSCRIBED) {
                    val sigueSiendoActual = synchronized(channels) { channels[negocioId] === newChannel }
                    if (sigueSiendoActual) {
                        LogSeguro.w(TAG, "Canal metodos_$negTag cayó a UNSUBSCRIBED; programando re-suscripción")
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
                LogSeguro.d(TAG, "Canal metodos_$negTag suscrito (intento=${intento + 1})")
                return
            }
            val err = res.exceptionOrNull()
            if (err is CancellationException) throw err
            LogSeguro.w(TAG, "Fallo al suscribir metodos_$negTag (intento=${intento + 1})", err)
            if (intento + 1 < MAX_REINTENTOS_SUSCRIPCION) {
                delay(RealtimeBackoff.calcularDelayMs(intento))
            }
        }
        LogSeguro.e(TAG, "Canal metodos_$negTag no pudo suscribirse tras $MAX_REINTENTOS_SUSCRIPCION intentos", null)
    }

    /**
     * Detiene todas las suscripciones de forma atómica y esperable.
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
                    LogSeguro.w(TAG, "Fallo al desuscribir canal de métodos de cobro", e)
                }
            }
            runCatching { SupabaseClientProvider.supabase.realtime.removeChannel(ch) }
        }
    }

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
