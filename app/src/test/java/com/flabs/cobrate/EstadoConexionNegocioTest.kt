// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.data.EstadoLatidoNegocio
import com.flabs.cobrate.core.data.seleccionarNegociosPropios
import com.flabs.cobrate.core.model.Negocio
import com.flabs.cobrate.core.model.TipoNegocio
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

    @Test
    fun seleccionDeNegociosPropiosReflejaLaListaActualizadaEnElSiguienteCiclo() {
        val propio = Negocio("negocio-1", "Tienda", TipoNegocio.ABARROTES, "dueno-1")
        val ajeno = Negocio("negocio-2", "Otro", TipoNegocio.OTRO, "dueno-2")

        assertEquals(emptyList<Negocio>(), seleccionarNegociosPropios(emptyList(), "dueno-1"))
        assertEquals(listOf(propio), seleccionarNegociosPropios(listOf(propio, ajeno), "dueno-1"))
        assertEquals(emptyList<Negocio>(), seleccionarNegociosPropios(listOf(propio), null))
    }
}
