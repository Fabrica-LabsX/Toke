// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.mantenimiento

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Reglas puras del modo mantenimiento y avisos de servicio.
 * Todas las cuentas regresivas se calculan contra la hora del servidor, nunca contra el reloj local sin ajustar.
 */
object MantenimientoLogica {

    const val CACHE_MAX_EDAD_MS = 15L * 60L * 1000L
    const val UMBRAL_RECORDATORIO_5_MIN_SEG = 5L * 60L
    private const val SIN_ACTUALIZADO_EN = "__sin_fecha__"
    private val ZONA_LIMA: ZoneId = ZoneId.of("America/Lima")

    fun parsearModo(raw: String?): ModoServicio = when (raw?.trim()?.lowercase(Locale.ROOT)) {
        "aviso" -> ModoServicio.AVISO
        "mantenimiento" -> ModoServicio.MANTENIMIENTO
        else -> ModoServicio.NORMAL
    }

    /**
     * Decide el modo efectivo. Un estado de MANTENIMIENTO en caché con más de 15 minutos
     * sin confirmarse con el servidor NO bloquea hasta revalidar.
     */
    fun decidir(estado: EstadoServicio, cacheEdadMs: Long = 0L): ModoServicio {
        val modo = parsearModo(estado.modo)
        if (modo == ModoServicio.MANTENIMIENTO && cacheEdadMs > CACHE_MAX_EDAD_MS) {
            return ModoServicio.NORMAL
        }
        return modo
    }

    fun parsearInstanteMs(iso: String?): Long? {
        val limpio = iso?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { Instant.parse(limpio).toEpochMilli() }
            .recoverCatching { OffsetDateTime.parse(limpio).toInstant().toEpochMilli() }
            .getOrNull()
    }

    /** Diferencia (servidor - local) en ms al momento de recibir la respuesta. */
    fun calcularDesfaseRelojMs(ahoraServidorIso: String?, recibidoLocalMs: Long): Long {
        val servidorMs = parsearInstanteMs(ahoraServidorIso) ?: return 0L
        return servidorMs - recibidoLocalMs
    }

    fun segundosRestantes(
        objetivoIso: String?,
        ahoraLocalMs: Long,
        desfaseRelojMs: Long,
    ): Long? {
        val objetivoMs = parsearInstanteMs(objetivoIso) ?: return null
        val ahoraServidorEstimadoMs = ahoraLocalMs + desfaseRelojMs
        val diffMs = objetivoMs - ahoraServidorEstimadoMs
        if (diffMs <= 0L) return 0L
        return diffMs / 1000L
    }

    fun formatoCuentaRegresiva(segundos: Long): String {
        val s = segundos.coerceAtLeast(0L)
        val horas = s / 3600L
        val minutos = (s % 3600L) / 60L
        val segs = s % 60L
        return when {
            horas > 0L -> "${horas}h ${minutos}m"
            minutos > 0L -> "${minutos}m ${segs}s"
            else -> "${segs}s"
        }
    }

    fun formatoHoraLima12h(iso: String?): String? {
        val ms = parsearInstanteMs(iso) ?: return null
        val zoned = Instant.ofEpochMilli(ms).atZone(ZONA_LIMA)
        val hora24 = zoned.hour
        val minuto = zoned.minute
        val hora12 = when {
            hora24 == 0 -> 12
            hora24 > 12 -> hora24 - 12
            else -> hora24
        }
        val sufijo = if (hora24 < 12) "a. m." else "p. m."
        return String.format(Locale.US, "%d:%02d %s", hora12, minuto, sufijo)
    }

    fun claveDescarte(actualizadoEn: String?): String =
        actualizadoEn?.trim()?.takeIf { it.isNotEmpty() } ?: SIN_ACTUALIZADO_EN

    fun debeMostrarAviso(
        modo: ModoServicio,
        actualizadoEn: String?,
        descartadoClave: String?,
    ): Boolean {
        if (modo != ModoServicio.AVISO) return false
        return descartadoClave != claveDescarte(actualizadoEn)
    }

    enum class TipoDialogoAviso {
        NINGUNO,
        INICIAL,
        RECORDATORIO_5_MIN,
    }

    fun decidirDialogoAviso(
        modo: ModoServicio,
        actualizadoEn: String?,
        claveMostrada: String?,
        recordatorio5MinMostrado: Boolean,
        segundosParaInicio: Long?,
    ): TipoDialogoAviso {
        if (modo != ModoServicio.AVISO) return TipoDialogoAviso.NINGUNO
        val clave = claveDescarte(actualizadoEn)
        if (claveMostrada != clave) {
            return TipoDialogoAviso.INICIAL
        }
        if (!recordatorio5MinMostrado &&
            segundosParaInicio != null &&
            segundosParaInicio in 0L..UMBRAL_RECORDATORIO_5_MIN_SEG
        ) {
            return TipoDialogoAviso.RECORDATORIO_5_MIN
        }
        return TipoDialogoAviso.NINGUNO
    }
}
