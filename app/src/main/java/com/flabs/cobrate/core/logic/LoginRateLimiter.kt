// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import android.content.Context
import com.flabs.cobrate.core.data.SupabaseClientProvider
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Resultado del protocolo de rate limit devuelto por Supabase.
 */
@Serializable
data class ResultadoRateLimit(
    @SerialName("bloqueado") val bloqueado: Boolean = false,
    @SerialName("intentos_fallidos") val intentosFallidos: Int = 0,
    @SerialName("segundos_restantes") val segundosRestantes: Int = 0,
    @SerialName("mensaje") val mensaje: String? = null,
)

/**
 * Cliente de Rate Limiting para Autenticación.
 * El protocolo de tiempo de espera y el control de intentos fallidos son gestionados
 * íntegramente por Supabase para evitar evasiones locales (borrado de datos, reinstalación, etc.).
 * La aplicación únicamente consulta el estado y despliega el visual al usuario.
 */
object LoginRateLimiter {

    private const val TAG = "LoginRateLimiter"

    /**
     * Conservado por compatibilidad; ya no utiliza SharedPreferences locales.
     */
    @Suppress("UNUSED_PARAMETER")
    fun init(context: Context) {
        // No-op: El protocolo de rate limit se ejecuta exclusivamente en Supabase.
    }

    /**
     * Consulta a Supabase si el correo especificado se encuentra bloqueado por demasiados intentos.
     */
    suspend fun verificarRateLimit(email: String): ResultadoRateLimit = withContext(Dispatchers.IO) {
        val clave = normalizarEmail(email)
        if (clave.isEmpty()) return@withContext ResultadoRateLimit()

        try {
            SupabaseClientProvider.supabase.postgrest.rpc(
                function = "verificar_rate_limit_login",
                parameters = buildJsonObject { put("p_email", clave) }
            ).decodeAs<ResultadoRateLimit>()
        } catch (e: Exception) {
            LogSeguro.w(TAG, "No se pudo consultar el rate limit en Supabase", e)
            ResultadoRateLimit()
        }
    }

    /**
     * Registra un intento fallido en Supabase tras credenciales erróneas.
     * Supabase incrementa el contador y aplica el tiempo de espera configurado.
     */
    suspend fun registrarFallo(email: String): ResultadoRateLimit = withContext(Dispatchers.IO) {
        val clave = normalizarEmail(email)
        if (clave.isEmpty()) return@withContext ResultadoRateLimit()

        try {
            SupabaseClientProvider.supabase.postgrest.rpc(
                function = "registrar_fallo_login",
                parameters = buildJsonObject { put("p_email", clave) }
            ).decodeAs<ResultadoRateLimit>()
        } catch (e: Exception) {
            LogSeguro.w(TAG, "No se pudo registrar fallo de login en Supabase", e)
            ResultadoRateLimit()
        }
    }

    /**
     * Notifica a Supabase de un inicio de sesión exitoso para reiniciar los contadores del usuario.
     */
    suspend fun registrarExito(email: String) = withContext(Dispatchers.IO) {
        val clave = normalizarEmail(email)
        if (clave.isEmpty()) return@withContext

        try {
            SupabaseClientProvider.supabase.postgrest.rpc(
                function = "registrar_exito_login",
                parameters = buildJsonObject { put("p_email", clave) }
            )
        } catch (e: Exception) {
            LogSeguro.w(TAG, "No se pudo registrar éxito de login en Supabase", e)
        }
    }

    private fun normalizarEmail(email: String): String {
        return email.trim().lowercase()
    }
}
