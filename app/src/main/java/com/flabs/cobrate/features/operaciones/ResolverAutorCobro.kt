// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.operaciones

import com.flabs.cobrate.core.model.Cuenta
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.MiembroEquipo
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.features.business.TrabajadorRealInfo

/**
 * Resuelve el nombre visible del autor/asignado de un cobro de forma uniforme
 * tanto para dueños como para colaboradores, sin importar cuándo se unió el dispositivo.
 */
object ResolverAutorCobro {

    fun nombreSiConocido(
        trabajadorAsignadoId: String?,
        sesionActual: Cuenta?,
        trabajadoresReales: List<TrabajadorRealInfo>,
        equipoVisible: List<MiembroEquipo> = emptyList(),
        cuentas: List<Cuenta> = emptyList(),
    ): String? {
        if (trabajadorAsignadoId.isNullOrBlank()) return null
        if (trabajadorAsignadoId == sesionActual?.id) {
            return sesionActual.username.takeIf { it.isNotBlank() }
        }
        return trabajadoresReales.find { it.cuentaId == trabajadorAsignadoId }
            ?.username
            ?.takeIf { it.isNotBlank() && it != "Cargando..." }
            ?: equipoVisible.find { it.cuentaId == trabajadorAsignadoId }
                ?.username
                ?.takeIf { it.isNotBlank() }
            ?: cuentas.find { it.id == trabajadorAsignadoId }
                ?.username
                ?.takeIf { it.isNotBlank() }
    }

    fun nombreParaOperacion(
        operacion: Operacion,
        sesionActual: Cuenta?,
        trabajadoresReales: List<TrabajadorRealInfo>,
        equipoVisible: List<MiembroEquipo> = emptyList(),
        cuentas: List<Cuenta> = emptyList(),
    ): String? {
        val asignadoId = operacion.trabajadorAsignadoId
        if (operacion.estado == EstadoOperacion.SIN_ASIGNAR || asignadoId == null) {
            return null
        }
        return nombreSiConocido(
            trabajadorAsignadoId = asignadoId,
            sesionActual = sesionActual,
            trabajadoresReales = trabajadoresReales,
            equipoVisible = equipoVisible,
            cuentas = cuentas,
        ) ?: "Trabajador asignado"
    }
}
