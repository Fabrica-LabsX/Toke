// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data

import com.flabs.cobrate.core.model.CambioDeEstado
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.TipoMetodoCobro
import io.ktor.client.statement.HttpResponse
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OperacionRepositoryAuthTest {

    private class Http401TestException(message: String) : Exception(message)

    private fun crearOperacionPrueba(id: String = "op-auth-1") = Operacion(
        id = id,
        negocioId = "neg-1",
        trabajadorAsignadoId = null,
        metodoPago = TipoMetodoCobro.YAPE,
        metodoCobroId = "mc-1",
        monto = 25.0,
        estado = EstadoOperacion.SIN_ASIGNAR,
        origen = OrigenOperacion.Detectada("ev-1"),
        fechaHora = 1_700_000_000_000L,
        historial = listOf(CambioDeEstado(1_700_000_000_000L, EstadoOperacion.SIN_ASIGNAR)),
        pagador = "Cliente"
    )

    @Test
    fun sesionValida_enviaConJwtVigenteYConfirma() = runBlocking {
        val tokensEnviados = mutableListOf<String>()
        val proveedor = object : ProveedorSesionOperacion {
            override suspend fun asegurarTokenVigente(forzarRefresco: Boolean): Result<String> =
                Result.success("jwt-vigente-123")
        }
        val repo = OperacionRepository(
            proveedorSesion = proveedor,
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { "uid-dueno" },
            insertorRemoto = { _, _, token -> tokensEnviados.add(token) }
        )

        val res = repo.crear(crearOperacionPrueba())

        assertTrue(res.isSuccess)
        assertEquals(listOf("jwt-vigente-123"), tokensEnviados)
    }

    @Test
    fun sesionAusente_noEnviaPostAnonimoYRetornaErrorRecuperable() = runBlocking {
        var postEjecutados = 0
        val proveedor = object : ProveedorSesionOperacion {
            override suspend fun asegurarTokenVigente(forzarRefresco: Boolean): Result<String> =
                Result.failure(SesionSupabaseNoDisponibleException(message = "Sin sesión"))
        }
        val repo = OperacionRepository(
            proveedorSesion = proveedor,
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { "uid-dueno" },
            insertorRemoto = { _, _, _ -> postEjecutados++ }
        )

        val res = repo.crear(crearOperacionPrueba())

        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull() is SesionSupabaseNoDisponibleException)
        assertEquals("Nunca debe enviarse POST sin sesión", 0, postEjecutados)
    }

    @Test
    fun tokenVencido_renuevaYEnviaConNuevoJwt() = runBlocking {
        val tokensEnviados = mutableListOf<String>()
        val llamadasRefresco = mutableListOf<Boolean>()
        val proveedor = object : ProveedorSesionOperacion {
            override suspend fun asegurarTokenVigente(forzarRefresco: Boolean): Result<String> {
                llamadasRefresco.add(forzarRefresco)
                return Result.success("jwt-renovado-456")
            }
        }
        val repo = OperacionRepository(
            proveedorSesion = proveedor,
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { "uid-dueno" },
            insertorRemoto = { _, _, token -> tokensEnviados.add(token) }
        )

        val res = repo.crear(crearOperacionPrueba())

        assertTrue(res.isSuccess)
        assertEquals(listOf(false), llamadasRefresco)
        assertEquals(listOf("jwt-renovado-456"), tokensEnviados)
    }

    @Test
    fun http401_reintentaUnaVezTrasRefrescoExitoso() = runBlocking {
        val tokensEnviados = mutableListOf<String>()
        var intento = 0
        val proveedor = object : ProveedorSesionOperacion {
            override suspend fun asegurarTokenVigente(forzarRefresco: Boolean): Result<String> =
                if (forzarRefresco) Result.success("jwt-nuevo-789") else Result.success("jwt-expirado")
        }
        val repo = object : OperacionRepository(
            proveedorSesion = proveedor,
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { "uid-dueno" },
            insertorRemoto = { _, _, token ->
                tokensEnviados.add(token)
                intento++
                if (intento == 1) {
                    throw Http401TestException("JWT expired")
                }
            }
        ) {
            override fun extraerCodigoHttp(error: Throwable): Int? =
                if (error is Http401TestException) 401 else super.extraerCodigoHttp(error)
        }

        val res = repo.crear(crearOperacionPrueba())

        assertTrue(res.isSuccess)
        assertEquals(listOf("jwt-expirado", "jwt-nuevo-789"), tokensEnviados)
    }

    @Test
    fun http401_conFalloDeRefresco_noLoopYRetornaErrorRecuperable401() = runBlocking {
        var intentosPost = 0
        var intentosRefresco = 0
        val proveedor = object : ProveedorSesionOperacion {
            override suspend fun asegurarTokenVigente(forzarRefresco: Boolean): Result<String> {
                if (forzarRefresco) {
                    intentosRefresco++
                    return Result.failure(SesionSupabaseNoDisponibleException(message = "Refresh falló"))
                }
                return Result.success("jwt-invalido")
            }
        }
        val repo = object : OperacionRepository(
            proveedorSesion = proveedor,
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { "uid-dueno" },
            insertorRemoto = { _, _, _ ->
                intentosPost++
                throw Http401TestException("Unauthorized")
            }
        ) {
            override fun extraerCodigoHttp(error: Throwable): Int? =
                if (error is Http401TestException) 401 else super.extraerCodigoHttp(error)
        }

        val res = repo.crear(crearOperacionPrueba())

        assertFalse(res.isSuccess)
        val err = res.exceptionOrNull() as? SesionSupabaseNoDisponibleException
        assertEquals(401, err?.codigoHttp)
        assertEquals(1, intentosPost)
        assertEquals(1, intentosRefresco)
    }

    @Test
    fun reintentoConOperacionYaExistente_esIdempotente() = runBlocking {
        val proveedor = object : ProveedorSesionOperacion {
            override suspend fun asegurarTokenVigente(forzarRefresco: Boolean): Result<String> =
                Result.success("jwt-vigente-123")
        }
        // Simula que el insertor remoto no duplica (en producción 23505/409 se absorbe)
        var llamadas = 0
        val repo = OperacionRepository(
            proveedorSesion = proveedor,
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { "uid-dueno" },
            insertorRemoto = { _, _, _ -> llamadas++ }
        )

        val op = crearOperacionPrueba("op-idem-1")
        assertTrue(repo.crear(op).isSuccess)
        assertTrue(repo.crear(op).isSuccess)
        assertEquals(2, llamadas)
    }

    @Test
    fun operacionDto_siempreSerializaOrigenTipoDetectadaInclusoConEncodeDefaultsFalse() {
        val jsonSinDefaults = Json { encodeDefaults = false }
        val dto = crearOperacionPrueba("op-ser-1").toDto(fechaCreacion = 1_700_000_000_123L)
        val payload = jsonSinDefaults.encodeToString(dto)

        assertTrue(
            "origen_tipo debe serializarse explícitamente incluso con encodeDefaults=false: $payload",
            payload.contains("\"origen_tipo\":\"DETECTADA\"")
        )
    }

    @Test
    fun lecturaSinSesion_noEjecutaConsultaYRetornaSesionNoDisponible() = runBlocking {
        val proveedor = object : ProveedorSesionOperacion {
            override suspend fun asegurarTokenVigente(forzarRefresco: Boolean): Result<String> =
                Result.failure(SesionSupabaseNoDisponibleException(message = "Sin sesión"))
        }
        val repo = OperacionRepository(
            proveedorSesion = proveedor,
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { "uid-dueno" }
        )

        val resNegocio = repo.obtenerDelNegocio("neg-1")
        val resId = repo.obtenerPorId("op-1")
        val resPush = repo.obtenerParaNotificacionPush("op-1")

        assertTrue(resNegocio.isFailure)
        assertTrue(resNegocio.exceptionOrNull() is SesionSupabaseNoDisponibleException)
        assertTrue(resId.isFailure)
        assertTrue(resId.exceptionOrNull() is SesionSupabaseNoDisponibleException)
        assertTrue(resPush.isFailure)
        assertTrue(resPush.exceptionOrNull() is SesionSupabaseNoDisponibleException)
    }

    @Test
    fun obtenerParaNotificacionPush_noConsultaCambiosDeEstadoYConservaDatosDeNotificacion() = runBlocking {
        var lecturasOperacion = 0
        var lecturasHistorial = 0
        val proveedor = object : ProveedorSesionOperacion {
            override suspend fun asegurarTokenVigente(forzarRefresco: Boolean): Result<String> =
                Result.success("token-valido")
        }
        val dto = OperacionRepository.OperacionDto(
            id = "op-push-1",
            negocioId = "neg-1",
            trabajadorAsignadoId = "trab-1",
            metodoPago = TipoMetodoCobro.YAPE,
            metodoCobroId = "met-1",
            monto = 55.5,
            estado = EstadoOperacion.ASIGNADA,
            origenTipo = "DETECTADA",
            origenEventoId = "ev-1",
            fechaHora = 1_700_000_000_000L,
            fechaCreacion = 1_700_000_000_100L,
            notifSnapshotTitulo = "Yape!",
            notifSnapshotTexto = "Yape! Maria L. te envió un pago por S/ 55.50",
            notifSnapshotApp = "com.bcp.innovacxion.yapeapp",
        )
        val repo = OperacionRepository(
            proveedorSesion = proveedor,
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { "uid-trab" },
            lectorOperacionPorId = {
                lecturasOperacion++
                dto
            },
            lectorHistorialPorOperacionId = {
                lecturasHistorial++
                listOf(
                    OperacionRepository.CambioDeEstadoDto("op-push-1", EstadoOperacion.SIN_ASIGNAR, 1_700_000_000_000L),
                    OperacionRepository.CambioDeEstadoDto("op-push-1", EstadoOperacion.ASIGNADA, 1_700_000_000_050L),
                )
            }
        )

        // 1. Flujo push FCM: solo consulta 'operaciones', 0 consultas a 'cambios_de_estado'
        val resPush = repo.obtenerParaNotificacionPush("op-push-1")
        assertTrue(resPush.isSuccess)
        val opPush = resPush.getOrThrow()!!
        assertEquals(1, lecturasOperacion)
        assertEquals(0, lecturasHistorial)
        assertEquals("op-push-1", opPush.id)
        assertEquals("neg-1", opPush.negocioId)
        assertEquals(55.5, opPush.monto, 0.001)
        assertEquals(EstadoOperacion.ASIGNADA, opPush.estado)
        assertEquals(TipoMetodoCobro.YAPE, opPush.metodoPago)
        assertEquals("Maria L.", opPush.pagador)
        assertEquals(1_700_000_000_100L, opPush.fechaCreacion)
        assertEquals("Yape!", opPush.notifSnapshotTitulo)
        assertEquals("Yape! Maria L. te envió un pago por S/ 55.50", opPush.notifSnapshotTexto)

        // 2. Otras pantallas que llaman a obtenerPorId siguen obteniendo el historial completo
        val resCompleto = repo.obtenerPorId("op-push-1")
        assertTrue(resCompleto.isSuccess)
        val opCompleta = resCompleto.getOrThrow()!!
        assertEquals(2, lecturasOperacion)
        assertEquals(1, lecturasHistorial)
        assertEquals(2, opCompleta.historial.size)
    }

    @Test
    fun awaitInitializationBloqueado_noEsperaIndefinidamenteYUsaTokenDisponible() = runBlocking {
        val nuncaTermina = kotlinx.coroutines.CompletableDeferred<Unit>()
        val sesionVig = io.github.jan.supabase.auth.user.UserSession(
            accessToken = "jwt-bg-ok",
            refreshToken = "ref-1",
            expiresIn = 3600L,
            tokenType = "bearer",
            user = io.github.jan.supabase.auth.user.UserInfo(
                id = "uid-dueno",
                aud = "authenticated"
            )
        )

        var inserciones = 0
        val proveedorConTimeout = object : ProveedorSesionOperacion {
            override suspend fun asegurarTokenVigente(forzarRefresco: Boolean): Result<String> =
                SupabaseProveedorSesionOperacion.asegurarTokenVigenteCon(
                    forzarRefresco = forzarRefresco,
                    timeoutMs = 150L,
                    awaitInitFn = { nuncaTermina.await() },
                    sesionActualFn = { sesionVig },
                    refrescarFn = {},
                    sesionGuardadaLocalFn = { "uid-dueno" }
                )
        }

        val repo = OperacionRepository(
            proveedorSesion = proveedorConTimeout,
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { "uid-dueno" },
            insertorRemoto = { _, _, _ -> inserciones++ }
        )

        val inicio = System.currentTimeMillis()
        val res = repo.crear(crearOperacionPrueba("op-timeout-ok"))
        val transcurrido = System.currentTimeMillis() - inicio

        assertTrue(res.isSuccess)
        assertEquals(1, inserciones)
        assertTrue("No debe bloquear > 5s (fue ${transcurrido}ms)", transcurrido < 5_000L)
    }

    @Test
    fun sinSesionNiTokenTrasTimeout_noDescartaYRetornaErrorRecuperable() = runBlocking {
        val nuncaTermina = kotlinx.coroutines.CompletableDeferred<Unit>()
        val proveedorSinToken = object : ProveedorSesionOperacion {
            override suspend fun asegurarTokenVigente(forzarRefresco: Boolean): Result<String> =
                SupabaseProveedorSesionOperacion.asegurarTokenVigenteCon(
                    forzarRefresco = forzarRefresco,
                    timeoutMs = 100L,
                    awaitInitFn = { nuncaTermina.await() },
                    sesionActualFn = { null },
                    refrescarFn = {},
                    sesionGuardadaLocalFn = { "uid-dueno" }
                )
        }

        var inserciones = 0
        val repo = OperacionRepository(
            proveedorSesion = proveedorSinToken,
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { "uid-dueno" },
            insertorRemoto = { _, _, _ -> inserciones++ }
        )

        val res = repo.crear(crearOperacionPrueba("op-sin-token"))
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull() is SesionSupabaseNoDisponibleException)
        assertEquals(0, inserciones)
    }

    @Test
    fun conTokenVigente_insertaUnaSolaVezSinDuplicar() = runBlocking {
        val sesionVig = io.github.jan.supabase.auth.user.UserSession(
            accessToken = "jwt-unico-1",
            refreshToken = "ref-1",
            expiresIn = 3600L,
            tokenType = "bearer",
            user = io.github.jan.supabase.auth.user.UserInfo(
                id = "uid-dueno",
                aud = "authenticated"
            )
        )

        var inserciones = 0
        val proveedor = object : ProveedorSesionOperacion {
            override suspend fun asegurarTokenVigente(forzarRefresco: Boolean): Result<String> =
                SupabaseProveedorSesionOperacion.asegurarTokenVigenteCon(
                    forzarRefresco = forzarRefresco,
                    timeoutMs = 1_000L,
                    awaitInitFn = {},
                    sesionActualFn = { sesionVig },
                    refrescarFn = {},
                    sesionGuardadaLocalFn = { "uid-dueno" }
                )
        }

        val repo = OperacionRepository(
            proveedorSesion = proveedor,
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { "uid-dueno" },
            insertorRemoto = { _, _, _ -> inserciones++ }
        )

        val res = repo.crear(crearOperacionPrueba("op-una-vez"))
        assertTrue(res.isSuccess)
        assertEquals(1, inserciones)
    }
}
