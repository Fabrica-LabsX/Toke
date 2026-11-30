// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Métricas locales de diagnóstico de tráfico de red y Realtime.
 *
 * Reglas de privacidad y precisión:
 * - No almacena tokens, montos, nombres de pagadores ni contenido de notificaciones.
 * - Distingue explícitamente solicitudes HTTP (PostgREST/RPC/Auth/Storage) de eventos Realtime
 *   y eventos internos de caché/deduplicación.
 */
object SolicitudMetricas {

    private const val VENTANA_DUPLICADO_MS = 5_000L

    data class EndpointStats(
        val endpoint: String,
        val total: Int,
        val duplicadas: Int,
        val reintentos: Int,
        val errores: Int,
        val latenciaTotalMs: Long,
        val ultimaLatenciaMs: Long,
        val evitadasPorCache: Int,
    ) {
        val latenciaPromedioMs: Long
            get() = if (total > 0) latenciaTotalMs / total else 0L
    }

    data class Snapshot(
        val sesionTag: String,
        val pantallaActual: String,
        val totalSolicitudesHttp: Int,
        val totalDuplicadas: Int,
        val totalReintentos: Int,
        val totalErrores: Int,
        val totalEvitadasPorCache: Int,
        val totalEventosRealtime: Int,
        val porPantalla: Map<String, Int>,
        val porEndpoint: Map<String, EndpointStats>,
    )

    private class MutableStats(val endpoint: String) {
        val total = AtomicInteger(0)
        val duplicadas = AtomicInteger(0)
        val reintentos = AtomicInteger(0)
        val errores = AtomicInteger(0)
        val latenciaTotalMs = AtomicLong(0L)
        @Volatile var ultimaLatenciaMs: Long = 0L
        val evitadasPorCache = AtomicInteger(0)

        fun toImmutable() = EndpointStats(
            endpoint = endpoint,
            total = total.get(),
            duplicadas = duplicadas.get(),
            reintentos = reintentos.get(),
            errores = errores.get(),
            latenciaTotalMs = latenciaTotalMs.get(),
            ultimaLatenciaMs = ultimaLatenciaMs,
            evitadasPorCache = evitadasPorCache.get(),
        )
    }

    @Volatile
    private var sesionTagActual: String = "anon"

    @Volatile
    private var pantallaActual: String = "arranque"

    private val totalHttp = AtomicInteger(0)
    private val totalDuplicadas = AtomicInteger(0)
    private val totalReintentos = AtomicInteger(0)
    private val totalErrores = AtomicInteger(0)
    private val totalEvitadas = AtomicInteger(0)
    private val totalRealtime = AtomicInteger(0)

    private val porPantalla = ConcurrentHashMap<String, AtomicInteger>()
    private val porEndpoint = ConcurrentHashMap<String, MutableStats>()
    private val ultimaLlamadaPorClave = ConcurrentHashMap<String, Long>()

    fun establecerSesion(uid: String?) {
        val nuevoTag = uid?.take(6) ?: "anon"
        if (nuevoTag != sesionTagActual) {
            sesionTagActual = nuevoTag
            reiniciar()
        }
    }

    fun establecerPantalla(ruta: String?) {
        pantallaActual = ruta?.takeIf { it.isNotBlank() } ?: "desconocida"
    }

    fun registrarHttp(
        endpoint: String,
        claveDedup: String = endpoint,
        latenciaMs: Long = 0L,
        esReintento: Boolean = false,
        esError: Boolean = false,
        ahoraMs: Long = System.currentTimeMillis(),
    ) {
        totalHttp.incrementAndGet()
        porPantalla.computeIfAbsent(pantallaActual) { AtomicInteger(0) }.incrementAndGet()
        val stats = porEndpoint.computeIfAbsent(endpoint) { MutableStats(endpoint) }
        stats.total.incrementAndGet()
        if (latenciaMs > 0L) {
            stats.latenciaTotalMs.addAndGet(latenciaMs)
            stats.ultimaLatenciaMs = latenciaMs
        }
        if (esReintento) {
            totalReintentos.incrementAndGet()
            stats.reintentos.incrementAndGet()
        }
        if (esError) {
            totalErrores.incrementAndGet()
            stats.errores.incrementAndGet()
        }
        val previa = ultimaLlamadaPorClave.put(claveDedup, ahoraMs)
        if (!esReintento && previa != null && (ahoraMs - previa) in 0..VENTANA_DUPLICADO_MS) {
            totalDuplicadas.incrementAndGet()
            stats.duplicadas.incrementAndGet()
        }
        LogSeguro.d(
            "SolicitudMetricas",
            "HTTP endpoint=$endpoint pantalla=$pantallaActual total=${totalHttp.get()} dup=${totalDuplicadas.get()} cache=${totalEvitadas.get()} rt=${totalRealtime.get()} lat=${latenciaMs}ms err=$esError retry=$esReintento"
        )
    }

    fun registrarEvitadaPorCache(endpoint: String) {
        totalEvitadas.incrementAndGet()
        porEndpoint.computeIfAbsent(endpoint) { MutableStats(endpoint) }
            .evitadasPorCache.incrementAndGet()
        LogSeguro.d(
            "SolicitudMetricas",
            "CACHE_HIT endpoint=$endpoint pantalla=$pantallaActual totalHttp=${totalHttp.get()} cache=${totalEvitadas.get()}"
        )
    }

    fun registrarEventoRealtime() {
        totalRealtime.incrementAndGet()
        LogSeguro.d(
            "SolicitudMetricas",
            "REALTIME_EVENT pantalla=$pantallaActual rt=${totalRealtime.get()} totalHttp=${totalHttp.get()}"
        )
    }

    suspend inline fun <T> medirHttp(
        endpoint: String,
        claveDedup: String = endpoint,
        esReintento: Boolean = false,
        block: suspend () -> T,
    ): T {
        val inicio = System.currentTimeMillis()
        return try {
            val res = block()
            registrarHttp(
                endpoint = endpoint,
                claveDedup = claveDedup,
                latenciaMs = System.currentTimeMillis() - inicio,
                esReintento = esReintento,
                esError = false,
            )
            res
        } catch (t: Throwable) {
            registrarHttp(
                endpoint = endpoint,
                claveDedup = claveDedup,
                latenciaMs = System.currentTimeMillis() - inicio,
                esReintento = esReintento,
                esError = true,
            )
            throw t
        }
    }

    fun snapshot(): Snapshot = Snapshot(
        sesionTag = sesionTagActual,
        pantallaActual = pantallaActual,
        totalSolicitudesHttp = totalHttp.get(),
        totalDuplicadas = totalDuplicadas.get(),
        totalReintentos = totalReintentos.get(),
        totalErrores = totalErrores.get(),
        totalEvitadasPorCache = totalEvitadas.get(),
        totalEventosRealtime = totalRealtime.get(),
        porPantalla = porPantalla.mapValues { it.value.get() },
        porEndpoint = porEndpoint.mapValues { it.value.toImmutable() },
    )

    fun reiniciar() {
        totalHttp.set(0)
        totalDuplicadas.set(0)
        totalReintentos.set(0)
        totalErrores.set(0)
        totalEvitadas.set(0)
        totalRealtime.set(0)
        porPantalla.clear()
        porEndpoint.clear()
        ultimaLlamadaPorClave.clear()
    }
}
