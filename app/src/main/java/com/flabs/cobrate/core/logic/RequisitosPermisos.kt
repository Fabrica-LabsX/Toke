// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import com.flabs.cobrate.core.model.EstadoRelacion
import com.flabs.cobrate.core.model.Negocio
import com.flabs.cobrate.core.model.RelacionCuentaNegocio
import com.flabs.cobrate.core.model.RolCuentaNegocio

enum class Requisito { AVISOS, BATERIA, ACCESO_A_NOTIFICACIONES }

object RequisitosPermisos {
    /** Dueño o administrador activo de al menos un negocio: los tres. Solo trabajador: AVISOS y BATERIA. */
    fun para(cuentaId: String, relaciones: List<RelacionCuentaNegocio>): Set<Requisito> {
        val esDuenoOAdminActivo = relaciones.any { rel ->
            rel.cuentaId == cuentaId &&
                    rel.rol == RolCuentaNegocio.ADMINISTRADOR &&
                    rel.estado == EstadoRelacion.ACTIVA
        }
        return if (esDuenoOAdminActivo) {
            setOf(Requisito.AVISOS, Requisito.BATERIA, Requisito.ACCESO_A_NOTIFICACIONES)
        } else {
            setOf(Requisito.AVISOS, Requisito.BATERIA)
        }
    }

    /**
     * Requisitos visibles para el negocio activo: si el usuario es integrante (no dueño ni admin activo)
     * del negocio activo, muestra únicamente AVISOS y BATERIA (oculta ACCESO_A_NOTIFICACIONES).
     */
    fun paraNegocioActivo(
        cuentaId: String,
        negocioActivoId: String?,
        negocios: List<Negocio>,
        relaciones: List<RelacionCuentaNegocio>,
    ): Set<Requisito> {
        if (negocioActivoId == null) return para(cuentaId, relaciones)
        val esDueno = negocios.any { it.id == negocioActivoId && it.dueñoCuentaId == cuentaId }
        val esAdminActivo = relaciones.any { rel ->
            rel.cuentaId == cuentaId &&
                rel.negocioId == negocioActivoId &&
                rel.rol == RolCuentaNegocio.ADMINISTRADOR &&
                rel.estado == EstadoRelacion.ACTIVA
        }
        return if (esDueno || esAdminActivo) {
            setOf(Requisito.AVISOS, Requisito.BATERIA, Requisito.ACCESO_A_NOTIFICACIONES)
        } else {
            setOf(Requisito.AVISOS, Requisito.BATERIA)
        }
    }
}
