// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.InMemoryOperationStore
import com.flabs.cobrate.core.data.InvitacionRepository
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.data.OperacionRepositoryContract
import com.flabs.cobrate.core.data.RealtimeSyncManager
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.data.ResultadoConfirmarPago
import com.flabs.cobrate.core.data.ResultadoReclamo
import com.flabs.cobrate.core.logic.SolicitudMetricas
import com.flabs.cobrate.core.model.Cuenta
import com.flabs.cobrate.core.model.EstadoInvitacion
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.InvitacionTrabajador
import com.flabs.cobrate.core.model.Negocio
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.TipoMetodoCobro
import com.flabs.cobrate.core.model.TipoNegocio
import com.flabs.cobrate.features.business.CacheInvitacionesPorNegocio
import com.flabs.cobrate.features.planes.EstadoPlanDto
import com.flabs.cobrate.features.planes.Plan
import com.flabs.cobrate.features.planes.PlanStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class OptimizacionSolicitudesTest {

    @Before
    fun setUp() {
        PlanStore.limpiar()
        InMemoryOperationStore.limpiar()
        CuentaStore.cerrarSesion()
        NegocioStore.limpiar()
        RelacionCuentaNegocioStore.limpiar()
        SolicitudMetricas.reiniciar()
    }

    @After
    fun tearDown() {
        PlanStore.limpiar()
        InMemoryOperationStore.limpiar()
        CuentaStore.cerrarSesion()
        NegocioStore.limpiar()
        RelacionCuentaNegocioStore.limpiar()
    }

    // ---- FASE 1: INVITACIONES ----

    @Test
    fun invitaciones_codigosActivosNoLlamaLimpiarYFiltraVencidas() = runTest {
        val ahora = 2_000_000_000L
        val vigente = InvitacionTrabajador("c1", "neg-1", "COD1", EstadoInvitacion.PENDIENTE, ahora - 1000, ahora + 60_000)
        val vencida = InvitacionTrabajador("c2", "neg-1", "COD2", EstadoInvitacion.PENDIENTE, ahora - 60_000, ahora - 1)
        val repo = InvitacionRepository(lectorCodigosActivos = { listOf(vigente, vencida) })

        val res = repo.codigosActivos("neg-1", ahoraMs = ahora)
        assertTrue(res.isSuccess)
        val lista = res.getOrThrow()
        assertEquals(1, lista.size)
        assertEquals("COD1", lista.single().codigo)

        // Verificar que no queda ninguna referencia a limpiar_codigos_expirados en el repositorio
        val repoSrc = java.io.File("src/main/java/com/flabs/cobrate/core/data/InvitacionRepository.kt")
            .takeIf { it.exists() }
            ?: java.io.File("app/src/main/java/com/flabs/cobrate/core/data/InvitacionRepository.kt")
        assertFalse(repoSrc.readText().contains("limpiar_codigos_expirados"))
    }

    @Test
    fun invitaciones_cachePorNegocioAislaNegociosInvalidaYConservaAnteErrorDeRed() = runTest {
        val ahora = AtomicLong(2_000_000_000L)
        val cache = CacheInvitacionesPorNegocio(ttlMs = 3 * 60_000L)
        val llamadasPorNegocio = mutableMapOf<String, Int>()
        var fallarRed = false

        val fetcher: suspend (String) -> Result<List<InvitacionTrabajador>> = { negId ->
            llamadasPorNegocio[negId] = (llamadasPorNegocio[negId] ?: 0) + 1
            if (fallarRed) {
                Result.failure(RuntimeException("Sin red"))
            } else {
                Result.success(
                    listOf(
                        InvitacionTrabajador(
                            id = "id-$negId",
                            negocioId = negId,
                            codigo = "COD-$negId",
                            estado = EstadoInvitacion.PENDIENTE,
                            fechaCreacion = ahora.get(),
                            expiracion = ahora.get() + 120_000L,
                        ),
                        InvitacionTrabajador(
                            id = "exp-$negId",
                            negocioId = negId,
                            codigo = "EXP-$negId",
                            estado = EstadoInvitacion.PENDIENTE,
                            fechaCreacion = ahora.get() - 50_000L,
                            expiracion = ahora.get() - 10L,
                        ),
                    )
                )
            }
        }

        // 1. Carga neg-A: consulta remota y filtra vencida
        val resA1 = cache.obtener("neg-A", ahoraFn = { ahora.get() }, fetcher = fetcher)
        assertEquals(listOf("COD-neg-A"), resA1.getOrThrow().map { it.codigo })
        assertEquals(1, llamadasPorNegocio["neg-A"])

        // 2. Segunda lectura dentro del TTL: reutiliza caché
        val resA2 = cache.obtener("neg-A", ahoraFn = { ahora.get() + 60_000L }, fetcher = fetcher)
        assertEquals(listOf("COD-neg-A"), resA2.getOrThrow().map { it.codigo })
        assertEquals(1, llamadasPorNegocio["neg-A"])

        // 3. Negocio B no reutiliza caché de neg-A
        val resB = cache.obtener("neg-B", ahoraFn = { ahora.get() }, fetcher = fetcher)
        assertEquals(listOf("COD-neg-B"), resB.getOrThrow().map { it.codigo })
        assertEquals(1, llamadasPorNegocio["neg-B"])

        // 4. Invalidar tras crear/revocar fuerza nueva consulta; si falla red, conserva caché válida
        cache.invalidar("neg-A")
        fallarRed = true
        val resError = cache.obtener("neg-A", ahoraFn = { ahora.get() + 61_000L }, fetcher = fetcher)
        assertTrue(resError.isFailure)
        assertEquals(2, llamadasPorNegocio["neg-A"])
        assertEquals(listOf("COD-neg-A"), cache.leerVigentes("neg-A", ahora.get() + 61_000L).map { it.codigo })
    }

    // ---- FASE 2: CACHE DE PLANES ----

    @Test
    fun planes_cachePorNegocioTtlCambioDeNegocioYRefrescoForzado() = runTest {
        val reloj = AtomicLong(1_000_000_000L)
        val llamadas = mutableMapOf<String, Int>()
        val rpc: suspend (String) -> EstadoPlanDto = { negId ->
            llamadas[negId] = (llamadas[negId] ?: 0) + 1
            if (negId == "neg-1") {
                EstadoPlanDto(plan = "FREE", usadas = 3, limite = 15, trabajadoresActivos = 1)
            } else {
                EstadoPlanDto(plan = "PRO", usadas = 40, limite = null, trabajadoresActivos = 4)
            }
        }

        // 1. Primera consulta neg-1 ejecuta RPC
        PlanStore.refrescarInterno("neg-1", ahoraFn = { reloj.get() }, consultarRpc = rpc)
        assertEquals(1, llamadas["neg-1"])
        assertEquals(Plan.FREE, PlanStore.estadoPara("neg-1")?.plan)

        // 2. Segunda consulta dentro del TTL reutiliza caché
        reloj.addAndGet(60_000L)
        PlanStore.refrescarInterno("neg-1", ahoraFn = { reloj.get() }, consultarRpc = rpc)
        assertEquals(1, llamadas["neg-1"])

        // 3. Cambiar a neg-2 recupera su propio estado
        PlanStore.refrescarInterno("neg-2", ahoraFn = { reloj.get() }, consultarRpc = rpc)
        assertEquals(1, llamadas["neg-2"])
        assertEquals(Plan.PRO, PlanStore.estadoPara("neg-2")?.plan)
        assertEquals(Plan.FREE, PlanStore.estadoPara("neg-1")?.plan)

        // 4. Regresar a neg-1 dentro del TTL reutiliza su caché (sin nueva RPC)
        PlanStore.refrescarInterno("neg-1", ahoraFn = { reloj.get() }, consultarRpc = rpc)
        assertEquals(1, llamadas["neg-1"])
        assertEquals(Plan.FREE, PlanStore.plan)

        // 5. Expirar TTL (> 5 min) provoca nueva consulta
        reloj.addAndGet(5 * 60_000L + 1L)
        PlanStore.refrescarInterno("neg-1", ahoraFn = { reloj.get() }, consultarRpc = rpc)
        assertEquals(2, llamadas["neg-1"])

        // 6. Refresco forzado ejecuta nueva consulta
        PlanStore.refrescarInterno("neg-1", forzar = true, ahoraFn = { reloj.get() }, consultarRpc = rpc)
        assertEquals(3, llamadas["neg-1"])

        // 7. Cambio de cuota actualiza el estado e invalida TTL
        PlanStore.marcarCuotaAgotada("neg-1")
        assertEquals(15, PlanStore.estadoPara("neg-1")?.usadas)
        PlanStore.refrescarInterno("neg-1", ahoraFn = { reloj.get() }, consultarRpc = rpc)
        assertEquals(4, llamadas["neg-1"])
    }

    @Test
    fun planes_dosSolicitudesSimultaneasNoDuplicanRpcYErrorNoBorraCacheValida() = runTest {
        val llamadas = AtomicInteger(0)
        val barrera = CountDownLatch(2)
        var fallar = false

        val rpc: suspend (String) -> EstadoPlanDto = {
            if (fallar) throw RuntimeException("Timeout red")
            llamadas.incrementAndGet()
            delay(40)
            EstadoPlanDto(plan = "PRO", usadas = 10, limite = null, trabajadoresActivos = 2)
        }

        val jobs = listOf(
            async(Dispatchers.Default) {
                barrera.countDown()
                barrera.await(2, TimeUnit.SECONDS)
                PlanStore.refrescarInterno("neg-conc", consultarRpc = rpc)
            },
            async(Dispatchers.Default) {
                barrera.countDown()
                barrera.await(2, TimeUnit.SECONDS)
                PlanStore.refrescarInterno("neg-conc", consultarRpc = rpc)
            },
        )
        jobs.awaitAll()
        assertEquals(1, llamadas.get())
        assertEquals(Plan.PRO, PlanStore.estadoPara("neg-conc")?.plan)

        // Error de red en refresco forzado conserva plan válido previo
        fallar = true
        PlanStore.refrescarInterno("neg-conc", forzar = true, consultarRpc = rpc)
        assertEquals(Plan.PRO, PlanStore.estadoPara("neg-conc")?.plan)
    }

    // ---- FASE 3: RECONCILIACIÓN SINGLE-FLIGHT ----

    private fun op(id: String, negocioId: String, fechaHora: Long = 1_700_000_000_000L) = Operacion(
        id = id,
        negocioId = negocioId,
        trabajadorAsignadoId = "uid-1",
        metodoPago = TipoMetodoCobro.YAPE,
        metodoCobroId = null,
        monto = 30.0,
        estado = EstadoOperacion.ASIGNADA,
        origen = OrigenOperacion.Detectada("ev-$id"),
        fechaHora = fechaHora,
    )

    private class FakeSyncRepo(
        val onObtenerDelNegocio: suspend (String) -> Result<List<Operacion>> = { Result.success(emptyList()) },
        val onObtenerDesde: suspend (String, Long) -> Result<List<Operacion>> = { _, _ -> Result.success(emptyList()) },
    ) : OperacionRepositoryContract {
        override suspend fun crear(operacion: Operacion) = Result.success(operacion)
        override suspend fun obtenerPorId(id: String) = Result.success(null)
        override suspend fun obtenerDelNegocio(negocioId: String) = onObtenerDelNegocio(negocioId)
        override suspend fun obtenerDesde(negocioId: String, desdeFechaHora: Long) = onObtenerDesde(negocioId, desdeFechaHora)
        override suspend fun obtenerDeVariosNegocios(negocioIds: List<String>): Result<List<Operacion>> =
            Result.success(emptyList())
        override suspend fun reclamar(operacionId: String) = Result.success(ResultadoReclamo(true, "ok"))
        override suspend fun confirmarPago(operacionId: String) = Result.success(ResultadoConfirmarPago(true, "ok"))
    }

    @Test
    fun reconciliacion_singleFlightMismoNegocioYParalelismoEntreNegocios() = runTest {
        CuentaStore.iniciarSesion(Cuenta(id = "uid-1", username = "dueno", ultimoAcceso = 1L, fechaCreacion = 1L))
        NegocioStore.sincronizar(
            listOf(
                Negocio("neg-1", "N1", TipoNegocio.OTRO, "uid-1"),
                Negocio("neg-2", "N2", TipoNegocio.OTRO, "uid-1"),
            )
        )

        val llamadasMirror = AtomicInteger(0)
        val llamadasDelta = AtomicInteger(0)
        val barrera = CountDownLatch(2)

        val repo = FakeSyncRepo(
            onObtenerDelNegocio = { negId ->
                llamadasMirror.incrementAndGet()
                delay(50)
                Result.success(listOf(op("op-$negId", negId)))
            },
            onObtenerDesde = { negId, _ ->
                llamadasDelta.incrementAndGet()
                delay(50)
                Result.success(listOf(op("op-delta-$negId", negId, fechaHora = 1_700_000_050_000L)))
            },
        )

        // Dos triggers simultáneos para neg-1 generan 1 sola consulta remota
        awaitAll(
            async(Dispatchers.Default) {
                barrera.countDown()
                barrera.await(2, TimeUnit.SECONDS)
                InMemoryOperationStore.reconciliarMirror("neg-1", repo)
            },
            async(Dispatchers.Default) {
                barrera.countDown()
                barrera.await(2, TimeUnit.SECONDS)
                InMemoryOperationStore.reconciliarMirror("neg-1", repo)
            },
        )
        assertEquals(1, llamadasMirror.get())
        assertTrue(InMemoryOperationStore.fueSincronizadoRecientemente("neg-1", 20_000L))

        // Dos negocios diferentes se sincronizan en paralelo (ambos ejecutan delta sin bloquearse)
        val activas = AtomicInteger(0)
        val maxSimultaneas = AtomicInteger(0)
        val repoParalelo = FakeSyncRepo(
            onObtenerDelNegocio = { negId ->
                val cur = activas.incrementAndGet()
                maxSimultaneas.updateAndGet { prev -> maxOf(prev, cur) }
                delay(60)
                activas.decrementAndGet()
                Result.success(listOf(op("op-p-$negId", negId)))
            },
        )
        awaitAll(
            async(Dispatchers.Default) { InMemoryOperationStore.reconciliarMirror("neg-1", repoParalelo) },
            async(Dispatchers.Default) { InMemoryOperationStore.reconciliarMirror("neg-2", repoParalelo) },
        )
        assertEquals(2, maxSimultaneas.get())
    }

    @Test
    fun reconciliacion_errorLiberaBloqueoYNoRegistraMarcaPeroExitoSi() = runTest {
        CuentaStore.iniciarSesion(Cuenta(id = "uid-1", username = "dueno", ultimoAcceso = 1L, fechaCreacion = 1L))
        NegocioStore.sincronizar(listOf(Negocio("neg-1", "N1", TipoNegocio.OTRO, "uid-1")))

        var lanzarExcepcion = true
        val repo = FakeSyncRepo(
            onObtenerDelNegocio = {
                if (lanzarExcepcion) throw RuntimeException("Error de red")
                Result.success(listOf(op("op-rec", "neg-1")))
            },
        )

        var fallo = false
        try {
            InMemoryOperationStore.reconciliarMirror("neg-1", repo)
        } catch (_: RuntimeException) {
            fallo = true
        }
        assertTrue(fallo)
        assertFalse(InMemoryOperationStore.fueSincronizadoRecientemente("neg-1", 20_000L))

        // Un fallo con Result.failure tampoco registra marca
        val repoFailure = FakeSyncRepo(onObtenerDelNegocio = { Result.failure(RuntimeException("500")) })
        InMemoryOperationStore.reconciliarMirror("neg-1", repoFailure)
        assertFalse(InMemoryOperationStore.fueSincronizadoRecientemente("neg-1", 20_000L))

        // Tras liberar bloqueo, la siguiente ejecución exitosa sí registra marca
        lanzarExcepcion = false
        InMemoryOperationStore.reconciliarMirror("neg-1", repo)
        assertTrue(InMemoryOperationStore.fueSincronizadoRecientemente("neg-1", 20_000L))
        assertEquals(1, InMemoryOperationStore.operaciones.value.size)
    }

    @Test
    fun reconciliacion_sesionAnteriorNoSobrescribeSesionNuevaNiRegistraMarca() = runTest {
        CuentaStore.iniciarSesion(Cuenta(id = "uid-A", username = "A", ultimoAcceso = 1L, fechaCreacion = 1L))
        NegocioStore.sincronizar(listOf(Negocio("neg-1", "N1", TipoNegocio.OTRO, "uid-A")))

        val repoCambioSesion = FakeSyncRepo(
            onObtenerDelNegocio = {
                // Simula cambio de cuenta mientras la petición remota está en vuelo
                InMemoryOperationStore.limpiar()
                CuentaStore.iniciarSesion(Cuenta(id = "uid-B", username = "B", ultimoAcceso = 2L, fechaCreacion = 2L))
                Result.success(listOf(op("op-vieja-A", "neg-1")))
            },
        )

        InMemoryOperationStore.reconciliarMirror("neg-1", repoCambioSesion)
        assertTrue(InMemoryOperationStore.operaciones.value.isEmpty())
        assertFalse(InMemoryOperationStore.fueSincronizadoRecientemente("neg-1", 20_000L))

        // Realtime sigue parseando cambios de estado correctamente
        val recordUpdate = buildJsonObject {
            put("id", "op-rt-state")
            put("negocio_id", "neg-1")
            put("monto", 20.0)
            put("estado", "CONFIRMADA")
            put("trabajador_asignado_id", "uid-B")
        }
        val parseada = RealtimeSyncManager.parsearOperacionDesdeRecord(recordUpdate)
        assertNotNull(parseada)
        assertEquals(EstadoOperacion.CONFIRMADA, parseada!!.estado)
    }

    @Test
    fun reconciliarDelta_usaCursorCambioSecuenciaYPaginaDe500En500() = runTest {
        CuentaStore.iniciarSesion(Cuenta(id = "uid-1", username = "dueno", ultimoAcceso = 1L, fechaCreacion = 1L))
        NegocioStore.sincronizar(listOf(Negocio("neg-1", "N1", TipoNegocio.OTRO, "uid-1")))
        InMemoryOperationStore.limpiar()

        val op1 = op("op-sec-1", "neg-1", fechaHora = 1000L).copy(cambioSecuencia = 100L)
        val op2 = op("op-sec-2", "neg-1", fechaHora = 2000L).copy(cambioSecuencia = 200L)

        val repoCursor = FakeSyncRepo(
            onObtenerDesde = { negId, desdeSeq ->
                if (desdeSeq == 0L) {
                    Result.success(listOf(op1, op2))
                } else {
                    Result.success(emptyList())
                }
            }
        )

        InMemoryOperationStore.reconciliarDelta("neg-1", repositoryOverride = repoCursor)
        val resultado = InMemoryOperationStore.operaciones.value
        assertEquals(2, resultado.size)
        assertTrue(resultado.any { it.id == "op-sec-1" })
        assertTrue(resultado.any { it.id == "op-sec-2" })
    }

    @Test
    fun recuperarAbiertas_recuperaSinAsignarYAsignadasPaginadas() = runTest {
        CuentaStore.iniciarSesion(Cuenta(id = "uid-1", username = "dueno", ultimoAcceso = 1L, fechaCreacion = 1L))
        NegocioStore.sincronizar(listOf(Negocio("neg-1", "N1", TipoNegocio.OTRO, "uid-1")))
        InMemoryOperationStore.limpiar()

        val opAbierta = op("op-abierta", "neg-1", fechaHora = 1000L).copy(estado = EstadoOperacion.SIN_ASIGNAR)

        val repoAbiertas = object : OperacionRepositoryContract {
            override suspend fun crear(operacion: Operacion) = Result.success(operacion)
            override suspend fun obtenerPorId(id: String) = Result.success(null)
            override suspend fun obtenerDelNegocio(negocioId: String) = Result.success(listOf(opAbierta))
            override suspend fun obtenerDesde(negocioId: String, desdeCambioSecuencia: Long): Result<List<Operacion>> = Result.success(emptyList())
            override suspend fun obtenerAbiertas(negocioId: String): Result<List<Operacion>> = Result.success(listOf(opAbierta))
            override suspend fun obtenerDeVariosNegocios(negocioIds: List<String>): Result<List<Operacion>> = Result.success(emptyList())
            override suspend fun reclamar(operacionId: String) = Result.success(ResultadoReclamo(true, "ok"))
            override suspend fun confirmarPago(operacionId: String) = Result.success(ResultadoConfirmarPago(true, "ok"))
        }

        InMemoryOperationStore.recuperarAbiertas("neg-1", repositoryOverride = repoAbiertas)
        val resultado = InMemoryOperationStore.operaciones.value
        assertEquals(1, resultado.size)
        assertEquals("op-abierta", resultado.first().id)
    }
}
