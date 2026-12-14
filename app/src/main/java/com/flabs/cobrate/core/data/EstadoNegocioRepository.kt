// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data

import com.flabs.cobrate.core.model.Negocio
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc

/** RPCs de latido del negocio; el servidor determina el instante del latido. */
class EstadoNegocioRepository {
    suspend fun marcarListenerDesconectado(negocioId: String): Result<Boolean> = runCatching {
        SupabaseProveedorSesionOperacion.ejecutarConSesion("negocio_latido/desconectar") {
            SupabaseClientProvider.supabase.postgrest.rpc(
                function = "marcar_listener_desconectado",
                parameters = buildJsonObject { put("p_negocio_id", negocioId) },
            ).decodeAs<Boolean>()
        }
    }

    suspend fun registrarLatido(negocioId: String): Result<Long> = runCatching {
        SupabaseProveedorSesionOperacion.ejecutarConSesion("negocio_latido/registrar") {
            SupabaseClientProvider.supabase.postgrest.rpc(
                function = "registrar_latido_negocio",
                parameters = buildJsonObject { put("p_negocio_id", negocioId) },
            ).decodeAs<Long>()
        }
    }

    suspend fun consultarEstado(negocioId: String): Result<EstadoLatidoNegocio> = runCatching {
        SupabaseProveedorSesionOperacion.ejecutarConSesion("negocio_latido/consultar") {
            val fila = SupabaseClientProvider.supabase.postgrest.rpc(
                function = "estado_negocio",
                parameters = buildJsonObject { put("p_negocio_id", negocioId) },
            ).decodeList<EstadoNegocioDto>().single()
            EstadoLatidoNegocio(fila.latidoEn, fila.serverNow)
        }
    }
}

internal fun seleccionarNegociosPropios(negocios: List<Negocio>, uid: String?): List<Negocio> =
    uid?.let { cuentaId -> negocios.filter { it.dueñoCuentaId == cuentaId } }.orEmpty()

data class EstadoLatidoNegocio(val latidoEn: Long?, val serverNow: Long)

@Serializable
private data class EstadoNegocioDto(
    @SerialName("latido_en") val latidoEn: Long? = null,
    @SerialName("server_now") val serverNow: Long,
)
