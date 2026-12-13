// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.data.EstadoLatidoNegocio
import com.flabs.cobrate.features.shared.EstadoConexionNegocio
import com.flabs.cobrate.features.shared.EstadoConexionNegocioLogica
import org.junit.Assert.assertEquals
import org.junit.Test

class EstadoConexionNegocioTest {
    private val ahora = 1_000_000L

    @Test
    fun latidoNuloIndicaSinConexion() {
        assertEquals(EstadoConexionNegocio.SIN_CONEXION, EstadoConexionNegocioLogica.calcular(null, ahora))
    }

    @Test
    fun latidoDeOnceMinutosIndicaActivo() {
        assertEquals(
            EstadoConexionNegocio.ACTIVO,
            EstadoConexionNegocioLogica.calcular(ahora - 11 * 60_000L, ahora),
        )
    }

    @Test
    fun latidoDeDoceMinutosIndicaSinConexion() {
        assertEquals(
            EstadoConexionNegocio.SIN_CONEXION,
            EstadoConexionNegocioLogica.calcular(ahora - 12 * 60_000L, ahora),
        )
    }

    @Test
    fun errorDeRedConservaElUltimoEstadoConocido() {
        val error = Result.failure<EstadoLatidoNegocio>(IllegalStateException("sin red"))
        assertEquals(
            EstadoConexionNegocio.ACTIVO,
            EstadoConexionNegocioLogica.alConsultar(error, EstadoConexionNegocio.ACTIVO),
        )
        assertEquals(null, EstadoConexionNegocioLogica.alConsultar(error, null))
    }
}
