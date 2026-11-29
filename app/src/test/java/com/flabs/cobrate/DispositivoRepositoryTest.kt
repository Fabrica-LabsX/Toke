// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.data.DispositivoRepository
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DispositivoRepositoryTest {

    @Test
    fun construirParametrosRegistroIncluyeModeloSiExisteYOmitirSiEsNuloOVacio() {
        val conModelo = DispositivoRepository.construirParametrosRegistro("tok-abc", "  SM-G973U1 ")
        assertEquals("tok-abc", conModelo["p_token"]?.jsonPrimitive?.contentOrNull)
        assertEquals("SM-G973U1", conModelo["p_modelo"]?.jsonPrimitive?.contentOrNull)

        val sinModelo = DispositivoRepository.construirParametrosRegistro("tok-abc", null)
        assertEquals("tok-abc", sinModelo["p_token"]?.jsonPrimitive?.contentOrNull)
        assertFalse(sinModelo.containsKey("p_modelo"))

        val modeloEnBlanco = DispositivoRepository.construirParametrosRegistro("tok-abc", "   ")
        assertFalse(modeloEnBlanco.containsKey("p_modelo"))
    }
}
