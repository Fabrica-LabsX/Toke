// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.reportes

import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.TipoMetodoCobro
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Periodos que el dueño puede ver y exportar. */
enum class PeriodoReporte(val titulo: String, val detalle: String) {
    DIA("Hoy", "Desde las 12:00 a. m. de hoy"),
    AYER("Ayer", "Todo el día de ayer"),
    ANTEAYER("Anteayer", "Todo el día de anteayer"),
    SEMANA("Esta semana", "Desde el lunes"),
    MES("Este mes", "Desde el día 1"),
    ANIO("Este año", "Desde el 1 de enero"),
}

/** Resumen de un periodo. */
data class ResumenPeriodo(val total: Double, val cobros: Int, val promedio: Double)

/** Reglas de los reportes: qué cobros entran en un periodo y cómo se arma la tabla a exportar. */
object ReportesLogica {

    /** Inicio (inclusive) del periodo que contiene a [ahora]. La semana empieza el lunes. */
    fun inicio(periodo: PeriodoReporte, ahora: Long, zona: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(zona).apply {
            timeInMillis = ahora
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        when (periodo) {
            PeriodoReporte.DIA -> Unit
            PeriodoReporte.AYER -> c.add(Calendar.DAY_OF_YEAR, -1)
            PeriodoReporte.ANTEAYER -> c.add(Calendar.DAY_OF_YEAR, -2)
            PeriodoReporte.SEMANA -> c.add(Calendar.DAY_OF_YEAR, -((c.get(Calendar.DAY_OF_WEEK) + 5) % 7))
            PeriodoReporte.MES -> c.set(Calendar.DAY_OF_MONTH, 1)
            PeriodoReporte.ANIO -> c.set(Calendar.DAY_OF_YEAR, 1)
        }
        return c.timeInMillis
    }

    /** Inicio (exclusivo) del periodo siguiente: el final del que contiene a [ahora]. */
    fun fin(periodo: PeriodoReporte, ahora: Long, zona: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(zona).apply { timeInMillis = inicio(periodo, ahora, zona) }
        when (periodo) {
            PeriodoReporte.DIA,
            PeriodoReporte.AYER,
            PeriodoReporte.ANTEAYER -> c.add(Calendar.DAY_OF_YEAR, 1)
            PeriodoReporte.SEMANA -> c.add(Calendar.DAY_OF_YEAR, 7)
            PeriodoReporte.MES -> c.add(Calendar.MONTH, 1)
            PeriodoReporte.ANIO -> c.add(Calendar.YEAR, 1)
        }
        return c.timeInMillis
    }

    /** Cobros del periodo, del más reciente al más antiguo. */
    fun filtrar(
        operaciones: List<Operacion>,
        periodo: PeriodoReporte,
        ahora: Long,
        zona: TimeZone = TimeZone.getDefault(),
    ): List<Operacion> {
        val desde = inicio(periodo, ahora, zona)
        val hasta = fin(periodo, ahora, zona)
        // Hasta el FIN del periodo (no hasta "ahora"): un cobro con la hora del otro celular un poco adelantada también cuenta.
        return operaciones.filter { it.fechaHora >= desde && it.fechaHora < hasta }.sortedByDescending { it.fechaHora }
    }

    fun resumen(operaciones: List<Operacion>): ResumenPeriodo {
        val total = operaciones.sumOf { it.monto }
        val n = operaciones.size
        return ResumenPeriodo(total, n, if (n == 0) 0.0 else total / n)
    }

    /**
     * Filas de la hoja de Excel en formato matriz:
     * - Columna izquierda: Fecha (dd/MM/yyyy)
     * - Columnas centrales: una columna por cada billetera (arriba), con cada cobro en su propia celda ("Juan S/30")
     * - Columna derecha: Total del día (S/)
     * - Fila final: Total por billetera y Total general.
     */
    fun filasExportacion(
        operaciones: List<Operacion>,
        nombres: Map<String, String>,
        zona: TimeZone = TimeZone.getDefault(),
        asignacionHabilitada: Boolean = true,
    ): List<List<Celda>> {
        val fechaFmt = SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("es-PE")).apply { timeZone = zona }
        val ordenadas = operaciones.sortedBy { it.fechaHora }
        val billeteras = ordenadas
            .map { nombreBilletera(it.metodoPago) }
            .distinct()
            .ifEmpty { listOf("Otro") }

        val encabezado = (listOf("Fecha") + billeteras + listOf("Total (S/)")).map { Celda.Encabezado(it) }

        val porFecha = linkedMapOf<String, MutableList<Operacion>>()
        ordenadas.forEach { op ->
            val claveFecha = fechaFmt.format(Date(op.fechaHora))
            porFecha.getOrPut(claveFecha) { mutableListOf() }.add(op)
        }

        val filas = mutableListOf<List<Celda>>()
        porFecha.forEach { (claveFecha, opsDelDia) ->
            val porBilletera = billeteras.associateWith { b ->
                opsDelDia.filter { nombreBilletera(it.metodoPago) == b }
            }
            val maxFilasDia = (porBilletera.values.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
            val totalDia = opsDelDia.sumOf { it.monto }

            for (i in 0 until maxFilasDia) {
                val celdaFecha = Celda.Texto(if (i == 0) claveFecha else "")
                val celdasBilleteras = billeteras.map { b ->
                    val op = porBilletera[b]?.getOrNull(i)
                    if (op == null) {
                        Celda.Texto("")
                    } else {
                        val usuario = op.trabajadorAsignadoId?.let { nombres[it] ?: "Trabajador asignado" }
                            ?: if (asignacionHabilitada) "Sin asignar" else "Recibido"
                        Celda.Texto("$usuario ${formatearMontoCorto(op.monto)}")
                    }
                }
                val celdaTotalDia = if (i == 0) Celda.Numero(totalDia) else Celda.Texto("")
                filas.add(listOf(celdaFecha) + celdasBilleteras + listOf(celdaTotalDia))
            }
        }

        val totalesBilletera = billeteras.map { b ->
            Celda.Numero(ordenadas.filter { nombreBilletera(it.metodoPago) == b }.sumOf { it.monto })
        }
        val filaTotal = listOf(Celda.Encabezado("Total")) + totalesBilletera + listOf(Celda.Numero(ordenadas.sumOf { it.monto }))
        return listOf(encabezado) + filas + listOf(filaTotal)
    }

    private fun formatearMontoCorto(monto: Double): String {
        val redondeado = kotlin.math.round(monto * 100.0) / 100.0
        return if (redondeado % 1.0 == 0.0) {
            "S/${redondeado.toLong()}"
        } else {
            String.format(Locale.US, "S/%.2f", redondeado)
        }
    }

    fun nombreArchivo(periodo: PeriodoReporte, ahora: Long, zona: TimeZone = TimeZone.getDefault()): String {
        val f = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zona }
        return "toke-cobros-${periodo.name.lowercase()}-${f.format(Date(ahora))}.xlsx"
    }

    private fun nombreBilletera(m: TipoMetodoCobro?): String =
        m?.name?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "Otro"

    private fun nombreEstado(e: EstadoOperacion, asignacionHabilitada: Boolean = true): String = when (e) {
        EstadoOperacion.SIN_ASIGNAR -> if (asignacionHabilitada) "Pendiente" else "Recibido"
        EstadoOperacion.ASIGNADA -> "Asignado"
        EstadoOperacion.CONFIRMADA -> "Confirmado"
        EstadoOperacion.CERRADA -> "Cerrado"
    }
}
