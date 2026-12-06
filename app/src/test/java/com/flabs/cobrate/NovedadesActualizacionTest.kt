// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.features.actualizacion.limpiarLineasNovedades
import org.junit.Assert.assertEquals
import org.junit.Test

class NovedadesActualizacionTest {

    @Test
    fun parteNotasConGuionYLineasVacias() {
        val resultado = limpiarLineasNovedades("- a\n\n  - b  \n   \n")
        assertEquals(listOf("a", "b"), resultado)
    }

    @Test
    fun soportaNotasConYSinPrefijo() {
        val resultado = limpiarLineasNovedades("- Primera novedad\n• Segunda novedad\n* Tercera novedad\nCuarta sin prefijo")
        assertEquals(
            listOf("Primera novedad", "Segunda novedad", "Tercera novedad", "Cuarta sin prefijo"),
            resultado,
        )
    }

    @Test
    fun textoNuloOEnBlancoDevuelveListaVacia() {
        assertEquals(emptyList<String>(), limpiarLineasNovedades(null))
        assertEquals(emptyList<String>(), limpiarLineasNovedades(""))
        assertEquals(emptyList<String>(), limpiarLineasNovedades("   \n - \n  •  "))
    }
}
