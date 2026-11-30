// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import com.flabs.cobrate.core.data.DispositivoRepository
import com.flabs.cobrate.core.model.ResultadoRpc
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SolicitudOptimizacionTest {

    @Before
    fun limpiarMetricas() {
        SolicitudMetricas.reiniciar()
    }

    @Test
    fun metricas_separanHttpDeRealtimeYDetectanDuplicados() {
        SolicitudMetricas.establecerSesion("uid-prueba-123456")
        SolicitudMetricas.establecerPantalla("inicio")

        SolicitudMetricas.registrarHttp("rpc/estado_plan", claveDedup = "rpc/estado_plan:neg1", latenciaMs = 42L, ahoraMs = 1_000L)
        SolicitudMetricas.registrarHttp("rpc/estado_plan", claveDedup = "rpc/estado_plan:neg1", latenciaMs = 38L, ahoraMs = 2_000L)
        SolicitudMetricas.registrarEvitadaPorCache("rpc/estado_plan")
        SolicitudMetricas.registrarEventoRealtime()
        SolicitudMetricas.registrarEventoRealtime()

        val snap = SolicitudMetricas.snapshot()
        assertEquals(2, snap.totalSolicitudesHttp)
        assertEquals(1, snap.totalDuplicadas)
        assertEquals(1, snap.totalEvitadasPorCache)
        assertEquals(2, snap.totalEventosRealtime)
        assertEquals(2, snap.porPantalla["inicio"])
        assertEquals(40L, snap.porEndpoint["rpc/estado_plan"]?.latenciaPromedioMs)
    }

    @Test
    fun registroDispositivos_evitaRpcRepetidaParaMismoTokenYUid() = runBlocking {
        var llamadasRpc = 0
        val proveedor = object : ProveedorDeToken {
            var tokenActual = "fcm-token-abc-123"
            override suspend fun obtenerToken(): String = tokenActual
            override suspend fun borrarToken() {}
        }
        val repo = object : DispositivoRepository() {
            override suspend fun registrar(token: String, modelo: String?): Result<ResultadoRpc> {
                llamadasRpc++
                return Result.success(ResultadoRpc(exito = true, mensaje = "ok"))
            }

            override suspend fun quitar(token: String): Result<ResultadoRpc> =
                Result.success(ResultadoRpc(exito = true, mensaje = "ok"))
        }

        // Limpia estado en memoria antes de probar
        RegistroDispositivos.quitar(proveedor, repo)
        SolicitudMetricas.reiniciar()

        assertTrue(RegistroDispositivos.registrar(proveedor, repo, uid = "uid-1", forzar = false).isSuccess)
        assertTrue(RegistroDispositivos.registrar(proveedor, repo, uid = "uid-1", forzar = false).isSuccess)
        assertTrue(RegistroDispositivos.registrar(proveedor, repo, uid = "uid-1", forzar = false).isSuccess)
        assertEquals("Solo debe registrarse 1 vez para el mismo uid/token", 1, llamadasRpc)
        assertEquals(2, SolicitudMetricas.snapshot().totalEvitadasPorCache)

        // Si cambia el token o se fuerza (onNewToken), vuelve a registrar
        proveedor.tokenActual = "fcm-token-nuevo-456"
        assertTrue(RegistroDispositivos.registrar(proveedor, repo, uid = "uid-1", forzar = true).isSuccess)
        assertEquals(2, llamadasRpc)
    }
}
