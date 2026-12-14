// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.InMemoryOperationStore
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.data.OperacionRepository
import com.flabs.cobrate.core.data.OperacionRepositoryContract
import com.flabs.cobrate.core.data.RealtimeSyncManager
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.logic.AndroidNotifier
import com.flabs.cobrate.core.logic.OperationNotifier
import com.flabs.cobrate.core.logic.ResultadoNotificacion
import com.flabs.cobrate.core.data.ResultadoConfirmarPago
import com.flabs.cobrate.core.data.ResultadoReclamo
import com.flabs.cobrate.core.model.Cuenta
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.EstadoRelacion
import com.flabs.cobrate.core.model.Negocio
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.RelacionCuentaNegocio
import com.flabs.cobrate.core.model.RolCuentaNegocio
import com.flabs.cobrate.core.model.TipoMetodoCobro
import com.flabs.cobrate.core.model.TipoNegocio
import com.flabs.cobrate.features.operaciones.AsignacionLogica
import com.flabs.cobrate.features.operaciones.FiltroBilletera
import com.flabs.cobrate.features.operaciones.FiltroOperaciones
import com.flabs.cobrate.features.operaciones.FiltrosOperaciones
import com.flabs.cobrate.features.operaciones.RangoTiempo
import com.flabs.cobrate.features.planes.PlanStore
import com.flabs.cobrate.features.worker.ResumenHoy
import com.flabs.cobrate.features.worker.WorkerViewModel
import com.flabs.cobrate.features.worker.operacionesVisiblesParaTrabajador
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.TimeZone

/**
 * Pruebas unitarias CAPA 74 (P11):
 * verifica la ruta completa de cobros Yape (fetch/Realtime -> InMemoryOperationStore ->
 * filtro por rol -> pantalla del colaborador y dueño) con 0 y 1 trabajador.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class P11CobrosColaboradorTest {

    private val dispatcher = StandardTestDispatcher()

    private val negocioX = "neg-prueba-x"
    private val duenoId = "dueno-x"
    private val trabId = "trabajador-x"

    private class RepoStub(
        var remotas: List<Operacion> = emptyList(),
    ) : OperacionRepositoryContract {
        override suspend fun crear(operacion: Operacion): Result<Operacion> = Result.success(operacion)
        override suspend fun obtenerPorId(id: String): Result<Operacion?> = Result.success(remotas.find { it.id == id })
        override suspend fun obtenerDelNegocio(negocioId: String): Result<List<Operacion>> =
            Result.success(remotas.filter { it.negocioId == negocioId })
        override suspend fun obtenerDeVariosNegocios(negocioIds: List<String>): Result<List<Operacion>> =
            Result.success(remotas.filter { it.negocioId in negocioIds })
        override suspend fun reclamar(operacionId: String): Result<ResultadoReclamo> =
            Result.success(ResultadoReclamo(true, "Ok"))
        override suspend fun confirmarPago(operacionId: String): Result<ResultadoConfirmarPago> =
            Result.success(ResultadoConfirmarPago(true, "Ok"))
    }

    private fun opYape(
        id: String,
        estado: EstadoOperacion = EstadoOperacion.SIN_ASIGNAR,
        trabajadorId: String? = null,
        monto: Double = 32.5,
        fechaHora: Long = System.currentTimeMillis(),
    ) = Operacion(
        id = id,
        negocioId = negocioX,
        trabajadorAsignadoId = trabajadorId,
        metodoPago = TipoMetodoCobro.YAPE,
        monto = monto,
        estado = estado,
        origen = OrigenOperacion.Detectada("ev-$id"),
        fechaHora = fechaHora,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        CuentaStore.cerrarSesion()
        InMemoryOperationStore.limpiar()
        RelacionCuentaNegocioStore.limpiar()
        NegocioStore.limpiar()
        PlanStore.limpiar()
    }

    @After
    fun tearDown() {
        CuentaStore.cerrarSesion()
        InMemoryOperationStore.limpiar()
        RelacionCuentaNegocioStore.limpiar()
        NegocioStore.limpiar()
        PlanStore.limpiar()
        Dispatchers.resetMain()
    }

    @Test
    fun colaboradorUnTrabajador_veCobroYapeRecienCreadoAunqueRelacionAunNoCargoEnReconcile() = runBlocking {
        CuentaStore.iniciarSesion(Cuenta(id = trabId, username = "Comet1", ultimoAcceso = 1L, fechaCreacion = 1L))
        NegocioStore.sincronizar(listOf(Negocio(negocioX, "x", TipoNegocio.OTRO, duenoId)))
        NegocioStore.seleccionarNegocio(negocioX)

        val yapeSinAsignar = opYape("op-yape-sa", estado = EstadoOperacion.SIN_ASIGNAR, trabajadorId = null)
        val yapeAsignada = opYape("op-yape-asig", estado = EstadoOperacion.ASIGNADA, trabajadorId = trabId)
        val repo = RepoStub(listOf(yapeSinAsignar, yapeAsignada))

        // 1. Aún sin relación ACTIVA cargada en RelacionCuentaNegocioStore, reconciliarMirror no descarta cobros
        InMemoryOperationStore.reconciliarMirror(negocioX, repo)
        assertEquals(2, InMemoryOperationStore.operaciones.value.size)

        // 2. WorkerViewModel oculta mientras no hay relación ACTIVA y muestra todo al cargarse ACTIVA
        val workerVm = WorkerViewModel(repo)
        assertTrue(workerVm.operaciones.value.isEmpty())

        RelacionCuentaNegocioStore.sincronizar(
            trabId,
            listOf(RelacionCuentaNegocio(trabId, negocioX, RolCuentaNegocio.TRABAJADOR, EstadoRelacion.ACTIVA, 100L))
        )
        dispatcher.scheduler.advanceUntilIdle()

        assertTrue(workerVm.esRelacionActiva.value)
        assertEquals(2, workerVm.operaciones.value.size)

        val habilitada = InMemoryOperationStore.asignacionHabilitadaEnNegocio(negocioX)
        assertFalse(habilitada)
        val filtradas = FiltroOperaciones.aplicar(
            workerVm.operaciones.value,
            FiltrosOperaciones(rango = RangoTiempo.PERSONALIZADO, billetera = FiltroBilletera.YAPE),
            System.currentTimeMillis(),
            asignacionHabilitada = habilitada,
        )
        assertEquals(2, filtradas.size)

        val resumen = ResumenHoy.delTrabajador(
            workerVm.operaciones.value,
            miCuentaId = trabId,
            ahora = System.currentTimeMillis(),
            asignacionHabilitada = habilitada,
        )
        assertEquals(2, resumen.pagosRecibidos)
        assertEquals(65.0, resumen.totalDelDia, 0.001)
    }

    @Test
    fun historicosConfirmados_seVenEnRegistroColaboradorEnPosicionOriginalYNoAlertan() {
        val ahora = System.currentTimeMillis()
        val historico = opYape(
            id = "op-historica",
            estado = EstadoOperacion.CONFIRMADA,
            fechaHora = ahora - 2 * 24 * 60 * 60 * 1000L,
        ).copy(historica = true, fechaCreacion = ahora)
        val reciente = opYape(
            id = "op-reciente",
            estado = EstadoOperacion.CONFIRMADA,
            trabajadorId = trabId,
            fechaHora = ahora,
        )

        val visiblesColaborador = operacionesVisiblesParaTrabajador(
            operaciones = listOf(historico, reciente),
            identidad = trabId,
            esRelacionActiva = true,
            asignacionHabilitada = true,
        )
        assertTrue(visiblesColaborador.any { it.id == historico.id })

        val ordenadas = FiltroOperaciones.aplicar(
            visiblesColaborador,
            FiltrosOperaciones(rango = RangoTiempo.PERSONALIZADO),
            ahora,
        )
        assertEquals(listOf(reciente.id, historico.id), ordenadas.map { it.id })

        var intentoDeAviso = false
        val resultadoAviso = OperationNotifier.notificarInterno(
            operacion = historico,
            permisoConcedido = { intentoDeAviso = true; true },
            estadoCanal = { intentoDeAviso = true; AndroidNotifier.EstadoCanalCobros.HABILITADO },
            publicarNotificacion = { _, _, _ -> intentoDeAviso = true },
            hablarFn = { _, _ -> intentoDeAviso = true },
        )
        assertEquals(ResultadoNotificacion.OPERACION_HISTORICA, resultadoAviso)
        assertFalse(intentoDeAviso)
    }

    @Test
    fun soloDuenoCeroTrabajadores_cobroYapeApareceEnStoreYFiltros() = runBlocking {
        CuentaStore.iniciarSesion(Cuenta(id = duenoId, username = "test", ultimoAcceso = 1L, fechaCreacion = 1L))
        NegocioStore.sincronizar(listOf(Negocio(negocioX, "x", TipoNegocio.OTRO, duenoId)))
        NegocioStore.seleccionarNegocio(negocioX)

        val cobro = opYape("op-dueno-0w", estado = EstadoOperacion.SIN_ASIGNAR, trabajadorId = null, monto = 18.0)
        val repo = RepoStub(listOf(cobro))

        InMemoryOperationStore.reconciliarMirror(negocioX, repo)
        assertEquals(1, InMemoryOperationStore.operaciones.value.size)

        val habilitada = AsignacionLogica.habilitada(localesActivos = 0, servidor = 0)
        assertFalse(habilitada)

        val resumen = ResumenHoy.delNegocio(
            InMemoryOperationStore.operaciones.value,
            System.currentTimeMillis(),
            asignacionHabilitada = habilitada,
        )
        assertEquals(1, resumen.pagosRecibidos)
        assertEquals(0, resumen.operacionesPendientes)
        assertEquals(18.0, resumen.totalDelDia, 0.001)

        val enLista = FiltroOperaciones.aplicar(
            InMemoryOperationStore.operaciones.value,
            FiltrosOperaciones(rango = RangoTiempo.PERSONALIZADO, billetera = FiltroBilletera.YAPE),
            System.currentTimeMillis(),
            asignacionHabilitada = habilitada,
        )
        assertEquals(1, enLista.size)
    }

    @Test
    fun realtimeYDtosToleranMayusculasMinusculasYValoresDesconocidosSinPerderYape() {
        val json = Json { ignoreUnknownKeys = true }
        val dtoRaw = """
            [
              {"id":"1","negocio_id":"$negocioX","trabajador_asignado_id":null,"metodo_pago":"yape","monto":12.0,"estado":"sin_asignar","fecha_hora":1700000000000},
              {"id":"2","negocio_id":"$negocioX","trabajador_asignado_id":"$trabId","metodo_pago":"WALLET_NUEVA","monto":8.0,"estado":"ASIGNADA","origen_tipo":"DETECTADA","fecha_hora":1700000001000}
            ]
        """.trimIndent()
        val dtos = json.decodeFromString<List<OperacionRepository.OperacionDto>>(dtoRaw)
        assertEquals(2, dtos.size)
        assertEquals(TipoMetodoCobro.YAPE, dtos[0].metodoPago)
        assertEquals(EstadoOperacion.SIN_ASIGNAR, dtos[0].estado)
        assertNull(dtos[1].metodoPago)

        val recordRt = buildJsonObject {
            put("id", "rt-yape-1")
            put("negocio_id", negocioX)
            put("monto", 45.0)
            put("estado", "sin_asignar")
            put("metodo_pago", "yape")
            put("fecha_hora", 1_700_000_002_000L)
        }
        val opRt = RealtimeSyncManager.parsearOperacionDesdeRecord(recordRt)
        assertNotNull(opRt)
        assertEquals(TipoMetodoCobro.YAPE, opRt?.metodoPago)
        assertEquals(EstadoOperacion.SIN_ASIGNAR, opRt?.estado)
    }

    @Test
    fun planStore_aislaEstadoPorNegocioYNoFugaTrabajadoresDeOtroComercio() = runTest {
        PlanStore.limpiar()
        assertNull(PlanStore.estadoPara("neg-otro"))
        PlanStore.refrescar("neg-colab")
        assertNull(PlanStore.estadoPara("neg-colab"))
    }
}
