// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data

import android.os.Build
import com.flabs.cobrate.core.logic.LogSeguro
import com.flabs.cobrate.core.model.ResultadoRpc
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Repositorio para registrar y quitar tokens de dispositivos en Supabase (CAPA 52 + CAPA 73 P10).
 */
open class DispositivoRepository {

    private val postgrest by lazy { SupabaseClientProvider.supabase.postgrest }

    open suspend fun registrar(
        token: String,
        modelo: String? = Build.MODEL
    ): Result<ResultadoRpc> = runCatching {
        LogSeguro.d(TAG, "Registrando token de dispositivo: ${token.take(6)}...")
        val parametros = construirParametrosRegistro(token, modelo)
        val respuesta = try {
            postgrest.rpc(
                function = "registrar_dispositivo",
                parameters = parametros
            ).decodeAs<ResultadoRpc>()
        } catch (err: Throwable) {
            val msg = err.message.orEmpty()
            val faltaColumnaRpc = parametros.containsKey("p_modelo") &&
                (msg.contains("PGRST202", ignoreCase = true) || msg.contains("p_modelo", ignoreCase = true))
            if (!faltaColumnaRpc) throw err
            LogSeguro.w(TAG, "RPC registrar_dispositivo sin p_modelo en servidor; reintentando solo con p_token")
            postgrest.rpc(
                function = "registrar_dispositivo",
                parameters = construirParametrosRegistro(token, modelo = null)
            ).decodeAs<ResultadoRpc>()
        }

        if (!respuesta.exito) {
            throw Exception(respuesta.mensaje)
        }
        respuesta
    }

    open suspend fun quitar(token: String): Result<ResultadoRpc> = runCatching {
        LogSeguro.d(TAG, "Quitando token de dispositivo: ${token.take(6)}...")
        val respuesta = postgrest.rpc(
            function = "quitar_dispositivo",
            parameters = buildJsonObject {
                put("p_token", token)
            }
        ).decodeAs<ResultadoRpc>()

        if (!respuesta.exito) {
            throw Exception(respuesta.mensaje)
        }
        respuesta
    }

    internal companion object {
        private const val TAG = "DispositivoRepo"

        fun construirParametrosRegistro(token: String, modelo: String?): JsonObject = buildJsonObject {
            put("p_token", token)
            modelo?.trim()?.takeIf { it.isNotBlank() }?.let { put("p_modelo", it) }
        }
    }
}
