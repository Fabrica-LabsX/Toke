// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.worker

import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.features.business.ResumenDelDia
import com.flabs.cobrate.features.operaciones.AsignacionLogica
import com.flabs.cobrate.features.reportes.PeriodoReporte
import com.flabs.cobrate.features.reportes.ReportesLogica
import java.util.TimeZone

/** Resúmenes de "hoy" para el Home. Función pura: solo cuenta lo de hoy. */
object ResumenHoy {

    /** Dueño o administrador: todos los cobros del negocio de hoy. */
    fun delNegocio(
        operaciones: List<Operacion>,
        ahora: Long,
        zona: TimeZone = TimeZone.getDefault(),
        asignacionHabilitada: Boolean = true,
    ): ResumenDelDia {
        val hoy = ReportesLogica.filtrar(operaciones, PeriodoReporte.DIA, ahora, zona)
        val total = hoy.sumOf { it.monto }
        return ResumenDelDia(
            totalDelDia = total,
            numeroDeOperaciones = hoy.size,
            operacionesPendientes = hoy.count { AsignacionLogica.esPendienteDeAsignar(it.estado, asignacionHabilitada) },
            promedioDelDia = if (hoy.isEmpty()) 0.0 else total / hoy.size,
            pagosRecibidos = hoy.count { AsignacionLogica.debeMostrarComoRecibido(it.estado, asignacionHabilitada) },
        )
    }

    /**
     * Trabajador: solo lo que le asignaron a él hoy. Los pendientes son los cobros de hoy que
     * todavía nadie reclamó y que puede tomar.
     */
    fun delTrabajador(
        operaciones: List<Operacion>,
        miCuentaId: String?,
        ahora: Long,
        zona: TimeZone = TimeZone.getDefault(),
        asignacionHabilitada: Boolean = true,
    ): ResumenDelDia {
        val hoy = ReportesLogica.filtrar(operaciones, PeriodoReporte.DIA, ahora, zona)
        val mios = if (miCuentaId == null) {
            emptyList()
        } else {
            hoy.filter {
                it.trabajadorAsignadoId == miCuentaId || (!asignacionHabilitada && it.trabajadorAsignadoId == null)
            }
        }
        val total = mios.sumOf { it.monto }
        return ResumenDelDia(
            totalDelDia = total,
            numeroDeOperaciones = mios.size,
            operacionesPendientes = hoy.count { AsignacionLogica.esPendienteDeAsignar(it.estado, asignacionHabilitada) },
            promedioDelDia = if (mios.isEmpty()) 0.0 else total / mios.size,
            pagosRecibidos = mios.size,
        )
    }
}
