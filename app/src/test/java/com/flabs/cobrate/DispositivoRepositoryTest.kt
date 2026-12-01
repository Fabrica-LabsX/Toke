// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.data.DispositivoRepository
import com.flabs.cobrate.core.model.ResultadoRpc
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DispositivoRepositoryTest {

    @Test
    fun construirParametrosRegistroEnviaUnicamentePToken() {
        val params = DispositivoRepository.construirParametrosRegistro("tok-abc")
        assertEquals(setOf("p_token"), params.keys)
        assertEquals("tok-abc", params["p_token"]?.jsonPrimitive?.contentOrNull)
        assertFalse(params.containsKey("p_modelo"))
    }

    @Test
    fun registrarRealizaUnaSolaLlamadaRpcSoloConPToken() = runTest {
        val repo = DispositivoRepository()
        val llamadas = mutableListOf<Pair<String, JsonObject>>()

        val resultado = repo.registrarConRpc("tok-unico-123") { fn, params ->
            llamadas.add(fn to params)
            ResultadoRpc(exito = true, mensaje = "ok")
        }

        assertTrue(resultado.isSuccess)
        assertEquals(1, llamadas.size)
        assertEquals("registrar_dispositivo", llamadas.single().first)
        assertEquals(setOf("p_token"), llamadas.single().second.keys)
        assertEquals("tok-unico-123", llamadas.single().second["p_token"]?.jsonPrimitive?.contentOrNull)
    }
}
