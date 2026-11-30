// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import android.content.Context
import android.content.SharedPreferences
import com.flabs.cobrate.core.data.DispositivoRepository
import java.security.MessageDigest

/**
 * Interfaz abstracta para obtener y borrar el token push del dispositivo.
 */
interface ProveedorDeToken {
    suspend fun obtenerToken(): String?
    suspend fun borrarToken()
}

/**
 * Lógica pura de registro/des-registro del dispositivo para notificaciones push (CAPA 52).
 * Evita RPCs repetidas si el mismo (uid, token) ya fue registrado recientemente.
 */
object RegistroDispositivos {

    private const val PREFS = "registro_dispositivos_cache"
    private const val CLAVE_FIRMA = "ultima_firma"
    private const val CLAVE_TS = "ultimo_registro_ms"
    private const val TTL_REGISTRO_MS = 7L * 24L * 60L * 60_000L

    private var prefs: SharedPreferences? = null
    @Volatile private var ultimaFirmaMemoria: String? = null
    @Volatile private var ultimoRegistroMemoriaMs: Long = 0L

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
    }

    private fun hashFirma(uid: String, token: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$uid|$token".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    suspend fun registrar(
        proveedor: ProveedorDeToken,
        repo: DispositivoRepository,
        uid: String? = null,
        forzar: Boolean = false,
    ): Result<Unit> = runCatching {
        val token = proveedor.obtenerToken()
        if (token.isNullOrBlank()) {
            throw Exception("Token de dispositivo nulo o vacío")
        }

        val firmaActual = if (!uid.isNullOrBlank()) hashFirma(uid, token) else null
        val ahora = System.currentTimeMillis()
        if (!forzar && firmaActual != null) {
            val firmaGuardada = prefs?.getString(CLAVE_FIRMA, null) ?: ultimaFirmaMemoria
            val tsGuardado = prefs?.getLong(CLAVE_TS, 0L)?.takeIf { it > 0L } ?: ultimoRegistroMemoriaMs
            if (firmaGuardada == firmaActual && (ahora - tsGuardado) < TTL_REGISTRO_MS) {
                SolicitudMetricas.registrarEvitadaPorCache("rpc/registrar_dispositivo")
                return@runCatching
            }
        }

        val resultado = SolicitudMetricas.medirHttp("rpc/registrar_dispositivo") {
            repo.registrar(token).getOrThrow()
        }
        if (!resultado.exito) {
            throw Exception(resultado.mensaje)
        }

        if (firmaActual != null) {
            ultimaFirmaMemoria = firmaActual
            ultimoRegistroMemoriaMs = ahora
            prefs?.edit()
                ?.putString(CLAVE_FIRMA, firmaActual)
                ?.putLong(CLAVE_TS, ahora)
                ?.apply()
        }
    }

    suspend fun quitar(proveedor: ProveedorDeToken, repo: DispositivoRepository): Result<Unit> = runCatching {
        ultimaFirmaMemoria = null
        ultimoRegistroMemoriaMs = 0L
        prefs?.edit()?.clear()?.apply()
        val token = proveedor.obtenerToken()
        if (!token.isNullOrBlank()) {
            SolicitudMetricas.medirHttp("rpc/quitar_dispositivo") {
                repo.quitar(token)
            }
        }
        proveedor.borrarToken()
    }
}
