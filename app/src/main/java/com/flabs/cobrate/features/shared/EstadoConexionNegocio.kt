// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.shared

import com.flabs.cobrate.core.data.EstadoLatidoNegocio

enum class EstadoConexionNegocio { ACTIVO, SIN_CONEXION }

object EstadoConexionNegocioLogica {
    const val UMBRAL_INACTIVO_MS = 12 * 60 * 1000L

    fun calcular(latidoEn: Long?, serverNow: Long): EstadoConexionNegocio =
        if (latidoEn != null && serverNow - latidoEn < UMBRAL_INACTIVO_MS) {
            EstadoConexionNegocio.ACTIVO
        } else {
            EstadoConexionNegocio.SIN_CONEXION
        }

    /** Un fallo de consulta describe la red del colaborador, no el estado del negocio. */
    fun alConsultar(resultado: Result<EstadoLatidoNegocio>, anterior: EstadoConexionNegocio?): EstadoConexionNegocio? =
        resultado.getOrNull()?.let { calcular(it.latidoEn, it.serverNow) } ?: anterior
}
