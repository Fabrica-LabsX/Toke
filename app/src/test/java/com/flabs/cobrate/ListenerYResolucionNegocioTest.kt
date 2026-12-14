// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.data.EstadoSincronizacion
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.InMemoryOperationStore
import com.flabs.cobrate.core.data.OperacionRepository
import com.flabs.cobrate.core.data.OperacionRepositoryContract
import com.flabs.cobrate.core.data.OperacionYaRegistradaException
import com.flabs.cobrate.core.data.ProveedorSesionOperacion
import com.flabs.cobrate.core.data.ResultadoConfirmarPago
import com.flabs.cobrate.core.data.ResultadoReclamo
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.logic.AndroidNotifier
import com.flabs.cobrate.core.logic.AssignmentEngine
import com.flabs.cobrate.core.logic.OperationNotifier
import com.flabs.cobrate.core.logic.ResultadoNotificacion
import com.flabs.cobrate.core.logic.YapeNotificationParser
import com.flabs.cobrate.core.model.CambioDeEstado
import com.flabs.cobrate.core.model.Cuenta
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.EstadoRelacion
import com.flabs.cobrate.core.model.EstadoServicios
import com.flabs.cobrate.core.model.MetodoDeCobro
import com.flabs.cobrate.core.model.Negocio
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.RelacionCuentaNegocio
import com.flabs.cobrate.core.model.RolCuentaNegocio
import com.flabs.cobrate.core.model.TipoMetodoCobro
import com.flabs.cobrate.core.model.TipoNegocio
import com.flabs.cobrate.services.BufferNotificacionesPendientes
import com.flabs.cobrate.services.CoordinadorReconexionListener
import com.flabs.cobrate.services.NotificacionPendienteContexto
import com.flabs.cobrate.services.ResolucionNegocioCobro
import com.flabs.cobrate.services.ResultadoResolucionNegocio
import com.flabs.cobrate.services.ResultadoSolicitudRebind
import com.flabs.cobrate.features.planes.EstadoPlan
import com.flabs.cobrate.features.planes.Plan
import com.flabs.cobrate.features.planes.PlanStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenerYResolucionNegocioTest {

    private val uidDueno = "uid-dueno-1"
    private val uidOtroDueno = "uid-otro-2"

    private class RepoColaCuota(
        private val crearFn: suspend (Operacion) -> Result<Operacion>,
    ) : OperacionRepositoryContract {
        override suspend fun crear(operacion: Operacion) = crearFn(operacion)
        override suspend fun obtenerPorId(id: String): Result<Operacion?> = Result.success(null)
        override suspend fun obtenerDelNegocio(negocioId: String): Result<List<Operacion>> = Result.success(emptyList())
        override suspend fun obtenerDeVariosNegocios(negocioIds: List<String>): Result<List<Operacion>> = Result.success(emptyList())
        override suspend fun reclamar(operacionId: String): Result<ResultadoReclamo> = Result.failure(UnsupportedOperationException())
        override suspend fun confirmarPago(operacionId: String): Result<ResultadoConfirmarPago> = Result.failure(UnsupportedOperationException())
    }

    private fun negocio(id: String, duenoId: String) = Negocio(
        id = id,
        nombre = "Negocio $id",
        tipo = TipoNegocio.ABARROTES,
        dueñoCuentaId = duenoId
    )

    private fun metodoYape(id: String, negocioId: String, activo: Boolean = true, oculto: Boolean = false) =
        MetodoDeCobro(
            id = id,
            negocioId = negocioId,
            tipo = TipoMetodoCobro.YAPE,
            datoDeCobro = "999999999",
            nombreDestinatario = "Titular",
            activo = activo,
            oculto = oculto
        )

    private fun itemPendiente(
        corrId: String = "c1",
        notifId: Int = 10,
        postTimeMs: Long = 1000L,
        capturadaEnMs: Long = 1000L,
        sesion: String? = null,
        texto: String = "Jose Vas* te envió un pago por S/ 10. El cód. de seguridad es: 690"
    ): NotificacionPendienteContexto {
        val key = BufferNotificacionesPendientes.construirClaveDedupe(
            paquete = YapeNotificationParser.PAQUETE_YAPE,
            notifId = notifId,
            postTimeMs = postTimeMs,
            titulo = "Confirmación de Pago",
            texto = texto
        )
        return NotificacionPendienteContexto(
            corrId = corrId,
            dedupeKey = key,
            paquete = YapeNotificationParser.PAQUETE_YAPE,
            titulo = "Confirmación de Pago",
            texto = texto,
            datosAdicionales = null,
            postTimeMs = postTimeMs,
            capturadaEnMs = capturadaEnMs,
            sesionAlCapturar = sesion
        )
    }

    private fun operacionPrueba(id: String, negocioId: String, eventoId: String): Operacion {
        val ahora = System.currentTimeMillis()
        return Operacion(
            id = id,
            negocioId = negocioId,
            metodoPago = TipoMetodoCobro.YAPE,
            monto = 10.0,
            estado = EstadoOperacion.SIN_ASIGNAR,
            origen = OrigenOperacion.Detectada(eventoId),
            fechaHora = ahora,
            fechaCreacion = ahora,
            historial = listOf(CambioDeEstado(ahora, EstadoOperacion.SIN_ASIGNAR))
        )
    }

    // ---- T1: Resolución de negocio ----

    @Test
    fun t1_unYapeEnA_BSinNada_resuelveA() {
        val negA = negocio("A", uidDueno)
        val negB = negocio("B", uidDueno)
        val mA = metodoYape("m-A", "A", activo = true)

        val res = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negA, negB),
            metodosPorNegocio = mapOf("A" to listOf(mA)),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertEquals(ResultadoResolucionNegocio.Resuelto("A", "m-A", "REGLA_METODO_VINCULADO"), res)
    }

    @Test
    fun t1_ningunYapeVinculado_devuelvePendienteAsignacionNoRechazado() {
        val negA = negocio("A", uidDueno)
        val negB = negocio("B", uidDueno)

        val res = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negA, negB),
            metodosPorNegocio = emptyMap(),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertEquals(
            ResultadoResolucionNegocio.PendienteAsignacion("sin_metodo_vinculado", listOf("A", "B")),
            res
        )
    }

    @Test
    fun t1_multiplesYapeVinculados_devuelvePendienteAsignacion() {
        val negA = negocio("A", uidDueno)
        val negB = negocio("B", uidDueno)
        val mA = metodoYape("m-A", "A", activo = true)
        val mB = metodoYape("m-B", "B", activo = true)

        val res = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negA, negB),
            metodosPorNegocio = mapOf("A" to listOf(mA), "B" to listOf(mB)),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertEquals(
            ResultadoResolucionNegocio.PendienteAsignacion("multiples_metodos_vinculados", listOf("A", "B")),
            res
        )
    }

    @Test
    fun t1_colaboradorDeBConYapePropioEnA_resuelveA() {
        val negA = negocio("A", uidDueno)
        val negB = negocio("B", uidOtroDueno)
        val mA = metodoYape("m-A", "A", activo = true)

        val res = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negA, negB),
            metodosPorNegocio = mapOf("A" to listOf(mA)),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertEquals(ResultadoResolucionNegocio.Resuelto("A", "m-A", "REGLA_METODO_VINCULADO"), res)
    }

    @Test
    fun t1_soloColaborador_rechazadoSinCrearOperacion() {
        val negB = negocio("B", uidOtroDueno)
        val mB = metodoYape("m-B", "B", activo = true)

        val res = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negB),
            metodosPorNegocio = mapOf("B" to listOf(mB)),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertEquals(ResultadoResolucionNegocio.Rechazado("usuario_no_es_dueno_de_ningun_negocio"), res)
    }

    @Test
    fun t1_billeteraOcultaSinQrPeroConDatos_resuelveNegocioYNoVaAPendientes() {
        val negA = negocio("A", uidDueno)
        val mAOculto = metodoYape("m-A-oculto", "A", activo = true, oculto = true).copy(qrUrl = null)

        val res = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negA),
            metodosPorNegocio = mapOf("A" to listOf(mAOculto)),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertEquals(ResultadoResolucionNegocio.Resuelto("A", "m-A-oculto", "REGLA_METODO_VINCULADO"), res)
    }

    // ---- T2: Sesión incierta ----

    @Test
    fun t2_capturaSinSesion_noCaducaYSeResuelveCuandoLlegaSesion() {
        val buffer = BufferNotificacionesPendientes(ttlPendienteMs = 60_000L)
        val item = itemPendiente(corrId = "sin-sesion", capturadaEnMs = 1_000L, sesion = null)

        assertTrue(buffer.encolarSiNoDuplicada(item, ahoraMs = 1_000L))
        // Aunque pasen 5 minutos (> TTL de 60s), el evento sin sesión no se descarta y se drena como tardío.
        val drenaje = buffer.drenarVigentes(sesionActual = uidDueno, ahoraMs = 301_000L)
        assertEquals(1, drenaje.vigentes.size)
        assertTrue(drenaje.vigentes.first().tardio)
        assertEquals("sin-sesion", drenaje.vigentes.first().item.corrId)
    }

    @Test
    fun t2_cambioDeCuentaAntesDeResolver_noSeProcesaConNuevaCuenta() {
        val buffer = BufferNotificacionesPendientes()
        val item = itemPendiente(corrId = "otra-cta", capturadaEnMs = 1_000L, sesion = "uid-A")

        assertTrue(buffer.encolarSiNoDuplicada(item, ahoraMs = 1_000L))
        val drenaje = buffer.drenarVigentes(sesionActual = "uid-B", ahoraMs = 2_000L)
        assertTrue(drenaje.vigentes.isEmpty())
        assertEquals(listOf("otra-cta" to "cambio_de_sesion"), drenaje.descartadas)
    }

    // ---- T3: Duplicados atómicos, clave estable y verificación en Supabase ----

    @Test
    fun t3_mismoEventoPorDosCaminos_reservaAtomicaProduceUnaSolaOperacion() {
        val buffer = BufferNotificacionesPendientes()
        val item = itemPendiente(corrId = "dup", notifId = 55, postTimeMs = 10_000L)

        val caminoEnVivo = buffer.intentarReservarParaProcesar(item.dedupeKey, 10_000L)
        val caminoRecuperacionActiva = buffer.intentarReservarParaProcesar(item.dedupeKey, 10_005L)

        assertTrue(caminoEnVivo)
        assertFalse(caminoRecuperacionActiva)
    }

    @Test
    fun t3_mismoEventoTrasReinicioSimulado_claveDeterministaYVerificacionOrigenEvitanDuplicado() = runBlocking {
        val key = BufferNotificacionesPendientes.construirClaveDedupe(
            YapeNotificationParser.PAQUETE_YAPE,
            77,
            20_000L,
            "Confirmación de Pago",
            "Jose Vas* te envió un pago por S/ 10. El cód. de seguridad es: 690"
        )
        val opId1 = BufferNotificacionesPendientes.idDeterministaOperacion(key)
        val opId2 = BufferNotificacionesPendientes.idDeterministaOperacion(key)
        val evtId1 = BufferNotificacionesPendientes.idDeterministaEvento(key)
        val evtId2 = BufferNotificacionesPendientes.idDeterministaEvento(key)
        assertEquals(opId1, opId2)
        assertEquals(evtId1, evtId2)

        var inserciones = 0
        val repo = OperacionRepository(
            proveedorSesion = object : ProveedorSesionOperacion {
                override suspend fun asegurarTokenVigente(forzarRefresco: Boolean) = Result.success("token")
            },
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { uidDueno },
            insertorRemoto = { _, _, _ -> inserciones++ },
            verificadorOrigenExistente = { true }
        )

        val resultado = repo.crear(operacionPrueba(opId1, "A", evtId1))
        assertTrue(resultado.isFailure)
        assertTrue(resultado.exceptionOrNull() is OperacionYaRegistradaException)
        assertEquals(0, inserciones)
    }

    // ---- T4: Desconexión durante un registro ----

    @Test
    fun t4_desconexionDuranteInsercion_terminaRegistroYNoAvisaDosVeces() = runBlocking {
        val coord = CoordinadorReconexionListener()
        val buffer = BufferNotificacionesPendientes()
        coord.onConnected(1_000L)

        val item = itemPendiente(corrId = "inflight", notifId = 88, postTimeMs = 1_000L)
        assertTrue(buffer.intentarReservarParaProcesar(item.dedupeKey, 1_000L))

        val insercionScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val inicioInsercion = CompletableDeferred<Unit>()
        val continuarInsercion = CompletableDeferred<Unit>()
        var avisos = 0

        val jobInsercion = insercionScope.async {
            inicioInsercion.complete(Unit)
            continuarInsercion.await()
            avisos += 1
            "registrada"
        }

        inicioInsercion.await()
        // Desconexión ocurre en medio de la inserción; el coordinador desconecta pero no cancela insercionScope.
        assertTrue(coord.onDisconnected(2_000L))
        assertFalse(coord.conectado)
        continuarInsercion.complete(Unit)

        assertEquals("registrada", jobInsercion.await())
        // Reconexión posterior no puede volver a reservar ni avisar el mismo evento.
        coord.onConnected(3_000L)
        assertFalse(buffer.intentarReservarParaProcesar(item.dedupeKey, 3_100L))
        assertEquals(1, avisos)
    }

    // ---- T5: Servicios del negocio correcto ----

    @Test
    fun t5_negocioSeleccionadoBConServiciosApagados_cobroAsignadoAA_usaEstadoServiciosDeA() {
        val negA = negocio("A", uidDueno)
        val negB = negocio("B", uidDueno)
        val mA = metodoYape("m-A", "A", activo = true)

        val res = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negA, negB),
            metodosPorNegocio = mapOf("A" to listOf(mA)),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertTrue(res is ResultadoResolucionNegocio.Resuelto)
        val asignadoId = (res as ResultadoResolucionNegocio.Resuelto).negocioId
        assertEquals("A", asignadoId)

        val estadoServicios = mapOf(
            "A" to EstadoServicios("A", activado = true),
            "B" to EstadoServicios("B", activado = false)
        )
        assertTrue(estadoServicios.getValue(asignadoId).activado)
    }

    // ---- T6: Límite de reconexiones ----

    @Test
    fun t6_conexionQueCaeCada2Segundos_respetaLimiteYSoloReiniciaTras30SegundosConectado() {
        val coord = CoordinadorReconexionListener(
            cooldownMs = 10_000L,
            maxIntentosVentana = 3,
            ventanaLimiteMs = 120_000L,
            tiempoEstableReinicioMs = 30_000L
        )

        var t = 1_000L
        // 3 ciclos de solicitud + conexión + caída a los 2 segundos: NO debe reiniciar el contador.
        repeat(3) { idx ->
            assertEquals(
                ResultadoSolicitudRebind.Solicitar(idx + 1),
                coord.evaluarSolicitudRebind(tokeEncendido = true, permisoConcedido = true, ahoraMs = t)
            )
            coord.onConnected(t + 500L)
            coord.onDisconnected(t + 2_500L)
            t += 12_000L
        }

        // Al 4to intento dentro de la ventana, el límite sigue vigente.
        assertEquals(
            ResultadoSolicitudRebind.Omitido("limite_intentos_alcanzado"),
            coord.evaluarSolicitudRebind(tokeEncendido = true, permisoConcedido = true, ahoraMs = t)
        )

        // Tras permanecer conectado >= 30s seguidos, el contador sí se reinicia.
        coord.onConnected(t + 1_000L)
        coord.onDisconnected(t + 32_000L)
        assertEquals(
            ResultadoSolicitudRebind.Solicitar(1),
            coord.evaluarSolicitudRebind(tokeEncendido = true, permisoConcedido = true, ahoraMs = t + 33_000L)
        )
    }

    // ---- T7: Cuota agotada ----

    @Test
    fun t7_rechazoPorCuota_vaASinRegistrarPorCuota_y_noAOperaciones() = runBlocking {
        InMemoryOperationStore.limpiar()
        val op = operacionPrueba("op-cuota-1", "A", "evt-cuota-1")
        val repoCuotaAgotada = OperacionRepository(
            proveedorSesion = object : ProveedorSesionOperacion {
                override suspend fun asegurarTokenVigente(forzarRefresco: Boolean) = Result.success("token")
            },
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { uidDueno },
            insertorRemoto = { _, _, _ -> throw Exception("CUOTA_AGOTADA") },
            verificadorOrigenExistente = { false }
        )

        val res = InMemoryOperationStore.agregar(op, repositoryOverride = repoCuotaAgotada)
        assertTrue(res.isFailure)
        assertFalse(InMemoryOperationStore.operaciones.value.any { it.id == "op-cuota-1" })
        assertTrue(InMemoryOperationStore.sinRegistrarPorCuota.value.any { it.id == "op-cuota-1" })
    }

    @Test
    fun cuotaFree_12RechazadosRetiene10YAlRecuperarseInsertaHistoricosSinAvisos() = runBlocking {
        CuentaStore.cerrarSesion()
        InMemoryOperationStore.limpiar()
        PlanStore.limpiar()
        CuentaStore.iniciarSesion(Cuenta(id = uidDueno, username = "dueno"))
        NegocioStore.sincronizar(listOf(negocio("A", uidDueno)))
        InMemoryOperationStore.cargarDeDisco(uidDueno)

        val repoCuotaAgotada = RepoColaCuota { Result.failure(IllegalStateException("CUOTA_AGOTADA")) }
        val fechaBase = System.currentTimeMillis() - 1000L
        repeat(12) { index ->
            InMemoryOperationStore.agregar(
                operacionPrueba("op-cola-$index", "A", "evt-cola-$index").copy(fechaHora = fechaBase + index),
                repositoryOverride = repoCuotaAgotada,
            )
        }

        val pendientes = InMemoryOperationStore.sinRegistrarPorCuota.value
        assertEquals(10, pendientes.size)
        assertEquals((0..9).map { "op-cola-$it" }, pendientes.map { it.id })
        val hoyLima = java.time.LocalDate.now(java.time.ZoneId.of("America/Lima")).toString()
        var ultimoAviso: String? = null
        var cantidadAvisos = 0
        repeat(2) {
            if (InMemoryOperationStore.debeNotificarLimitePendientesCuota(ultimoAviso, hoyLima)) {
                cantidadAvisos++
                ultimoAviso = hoyLima
            }
        }
        assertEquals(1, cantidadAvisos)

        val insertadas = mutableListOf<Operacion>()
        val repoDisponible = RepoColaCuota { operacion ->
            insertadas += operacion
            Result.success(operacion)
        }
        InMemoryOperationStore.procesarPendientesPorCuota(
            "A",
            EstadoPlan(Plan.FREE, null, limite = 20, usadas = 10, maxColaboradores = null),
            repoDisponible,
        )

        assertEquals(10, insertadas.size)
        assertEquals(pendientes.sortedBy { it.fechaHora }.map { it.id }, insertadas.map { it.id })
        assertTrue(insertadas.all { it.historica && it.estado == EstadoOperacion.CONFIRMADA })
        insertadas.zip(pendientes.sortedBy { it.fechaHora }).forEach { (insertada, pendiente) ->
            assertEquals(pendiente.fechaHora, insertada.fechaHora)
            assertTrue((insertada.fechaCreacion ?: 0L) > pendiente.fechaHora)
            assertEquals(null, insertada.trabajadorAsignadoId)
        }
        assertTrue(InMemoryOperationStore.sinRegistrarPorCuota.value.isEmpty())

        val trabajadorActivo = RelacionCuentaNegocio(
            cuentaId = "trabajador",
            negocioId = "A",
            rol = RolCuentaNegocio.TRABAJADOR,
            estado = EstadoRelacion.ACTIVA,
            fechaVinculacion = 1L,
        )
        assertEquals(insertadas.first(), AssignmentEngine.asignarSiCorresponde(insertadas.first(), listOf(trabajadorActivo)))

        var disparoAviso = false
        val resultadoAviso = OperationNotifier.notificarInterno(
            operacion = insertadas.first(),
            permisoConcedido = { disparoAviso = true; true },
            estadoCanal = { disparoAviso = true; AndroidNotifier.EstadoCanalCobros.HABILITADO },
            publicarNotificacion = { _, _, _ -> disparoAviso = true },
            hablarFn = { _, _ -> disparoAviso = true },
        )
        assertEquals(ResultadoNotificacion.OPERACION_HISTORICA, resultadoAviso)
        assertFalse(disparoAviso)

        CuentaStore.cerrarSesion()
        NegocioStore.limpiar()
        InMemoryOperationStore.limpiar()
    }

    @Test
    fun cuotaHistorica_rechazoPorCuotaConservaElPendiente() = runBlocking {
        CuentaStore.cerrarSesion()
        InMemoryOperationStore.limpiar()
        PlanStore.limpiar()
        CuentaStore.iniciarSesion(Cuenta(id = uidDueno, username = "dueno"))
        NegocioStore.sincronizar(listOf(negocio("A", uidDueno)))
        InMemoryOperationStore.cargarDeDisco(uidDueno)

        val original = operacionPrueba("op-cuota-retry", "A", "evt-cuota-retry")
        val repoCuotaAgotada = RepoColaCuota { Result.failure(IllegalStateException("CUOTA_AGOTADA")) }
        InMemoryOperationStore.agregar(original, repositoryOverride = repoCuotaAgotada)

        InMemoryOperationStore.procesarPendientesPorCuota(
            "A",
            EstadoPlan(Plan.FREE, null, limite = 20, usadas = 19, maxColaboradores = null),
            repoCuotaAgotada,
        )

        assertEquals(listOf(original.id), InMemoryOperationStore.sinRegistrarPorCuota.value.map { it.id })
        CuentaStore.cerrarSesion()
        NegocioStore.limpiar()
        InMemoryOperationStore.limpiar()
    }

    @Test
    fun cuotaFree_alSubirAProRegistraPendientesSinAlertas() = runBlocking {
        CuentaStore.cerrarSesion()
        InMemoryOperationStore.limpiar()
        PlanStore.limpiar()
        CuentaStore.iniciarSesion(Cuenta(id = uidDueno, username = "dueno"))
        NegocioStore.sincronizar(listOf(negocio("A", uidDueno)))
        InMemoryOperationStore.cargarDeDisco(uidDueno)

        val fechaBase = System.currentTimeMillis() - 1_000L
        val repoCuotaAgotada = RepoColaCuota {
            Result.failure(IllegalStateException("CUOTA_AGOTADA"))
        }
        repeat(3) { index ->
            InMemoryOperationStore.agregar(
                operacionPrueba("op-pro-$index", "A", "evt-pro-$index").copy(fechaHora = fechaBase + index),
                repositoryOverride = repoCuotaAgotada,
            )
        }
        val pendientes = InMemoryOperationStore.sinRegistrarPorCuota.value
        assertEquals(3, pendientes.size)

        val insertadas = mutableListOf<Operacion>()
        val repoPro = RepoColaCuota { operacion ->
            insertadas += operacion
            Result.success(operacion)
        }
        InMemoryOperationStore.procesarPendientesPorCuota(
            "A",
            EstadoPlan(Plan.PRO, null, limite = null, usadas = 0, maxColaboradores = null),
            repoPro,
        )

        assertEquals(pendientes.map { it.id }, insertadas.map { it.id })
        assertTrue(insertadas.all { it.historica && it.estado == EstadoOperacion.CONFIRMADA })
        assertTrue(insertadas.zip(pendientes).all { (registrada, original) ->
            registrada.fechaHora == original.fechaHora && registrada.fechaCreacion != original.fechaCreacion
        })
        assertTrue(InMemoryOperationStore.sinRegistrarPorCuota.value.isEmpty())

        var disparoAviso = false
        val resultadoAviso = OperationNotifier.notificarInterno(
            operacion = insertadas.first(),
            permisoConcedido = { disparoAviso = true; true },
            estadoCanal = { disparoAviso = true; AndroidNotifier.EstadoCanalCobros.HABILITADO },
            publicarNotificacion = { _, _, _ -> disparoAviso = true },
            hablarFn = { _, _ -> disparoAviso = true },
        )
        assertEquals(ResultadoNotificacion.OPERACION_HISTORICA, resultadoAviso)
        assertFalse(disparoAviso)

        CuentaStore.cerrarSesion()
        NegocioStore.limpiar()
        InMemoryOperationStore.limpiar()
    }

    // ---- C1, C2, C3 ----

    @Test
    fun c1_persistenciaPendientesTrasReinicioSimulado() = runBlocking {
        val discoSimulado = mutableMapOf<String, Pair<List<Operacion>, List<Operacion>>>()
        InMemoryOperationStore.limpiar()
        InMemoryOperationStore.guardarPendientesOverride = { uid, asig, cuota ->
            discoSimulado[uid] = asig to cuota
        }
        InMemoryOperationStore.leerPendientesOverride = { uid ->
            discoSimulado[uid] ?: (emptyList<Operacion>() to emptyList())
        }

        try {
            InMemoryOperationStore.cargarDeDisco(uidDueno)
            val opAsig = operacionPrueba("op-asig-1", "", "evt-asig-1")
            InMemoryOperationStore.registrarPendienteAsignacion(opAsig)
            InMemoryOperationStore.persistir()

            val opCuota = operacionPrueba("op-cuota-persist", "A", "evt-cuota-persist")
            val repoCuota = OperacionRepository(
                proveedorSesion = object : ProveedorSesionOperacion {
                    override suspend fun asegurarTokenVigente(forzarRefresco: Boolean) = Result.success("token")
                },
                validadorDueno = { _, _ -> true },
                sesionLocalUidProvider = { uidDueno },
                insertorRemoto = { _, _, _ -> throw Exception("CUOTA_AGOTADA") },
                verificadorOrigenExistente = { false }
            )
            InMemoryOperationStore.agregar(opCuota, repositoryOverride = repoCuota)

            // Simular reinicio de app
            InMemoryOperationStore.limpiar()
            assertTrue(InMemoryOperationStore.pendientesAsignacion.value.isEmpty())
            assertTrue(InMemoryOperationStore.operaciones.value.isEmpty())
            assertTrue(InMemoryOperationStore.sinRegistrarPorCuota.value.isEmpty())

            InMemoryOperationStore.cargarDeDisco(uidDueno)
            assertTrue(InMemoryOperationStore.pendientesAsignacion.value.any { it.id == "op-asig-1" })
            assertFalse(InMemoryOperationStore.operaciones.value.any { it.id == "op-cuota-persist" })
            assertTrue(InMemoryOperationStore.sinRegistrarPorCuota.value.any { it.id == "op-cuota-persist" })
        } finally {
            InMemoryOperationStore.guardarPendientesOverride = null
            InMemoryOperationStore.leerPendientesOverride = null
        }
    }

    @Test
    fun c1_noDuplicaMismoIdEnSinRegistrarPorCuota() = runBlocking {
        InMemoryOperationStore.limpiar()
        val op = operacionPrueba("op-duplicada", "A", "evt-dup")
        val repoCuota = OperacionRepository(
            proveedorSesion = object : ProveedorSesionOperacion {
                override suspend fun asegurarTokenVigente(forzarRefresco: Boolean) = Result.success("token")
            },
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { uidDueno },
            insertorRemoto = { _, _, _ -> throw Exception("CUOTA_AGOTADA") },
            verificadorOrigenExistente = { false }
        )
        InMemoryOperationStore.agregar(op, repositoryOverride = repoCuota)
        InMemoryOperationStore.agregar(op, repositoryOverride = repoCuota)

        assertEquals(1, InMemoryOperationStore.sinRegistrarPorCuota.value.count { it.id == "op-duplicada" })
        assertTrue(InMemoryOperationStore.operaciones.value.none { it.id == "op-duplicada" })
    }

    @Test
    fun c1_sincronizarNoConservaRechazadosEnOperaciones() = runBlocking {
        InMemoryOperationStore.limpiar()
        val remotas = listOf(operacionPrueba("op-remota-1", "A", "evt-rem-1"))
        InMemoryOperationStore.sincronizar("A", remotas)

        assertEquals(1, InMemoryOperationStore.operaciones.value.size)
        assertEquals("op-remota-1", InMemoryOperationStore.operaciones.value.first().id)
        assertTrue(InMemoryOperationStore.sinRegistrarPorCuota.value.isEmpty())
    }

    @Test
    fun c1_cargarDeDisco_conservaPendientesDeDiasAnterioresHastaCuatroDias() = runBlocking {
        InMemoryOperationStore.limpiar()
        val ahoraMs = System.currentTimeMillis()
        val opHoy = operacionPrueba("op-hoy", "A", "evt-hoy").copy(fechaHora = ahoraMs, fechaCreacion = ahoraMs)
        val opAyer = operacionPrueba("op-ayer", "A", "evt-ayer").copy(fechaHora = ahoraMs - 48 * 3600 * 1000L, fechaCreacion = ahoraMs - 48 * 3600 * 1000L)
        val opVencida = operacionPrueba("op-vencida", "A", "evt-vencida").copy(fechaHora = ahoraMs - 5 * 24 * 3600 * 1000L)

        InMemoryOperationStore.leerPendientesOverride = { _ ->
            Pair(emptyList(), listOf(opHoy, opAyer, opVencida))
        }

        try {
            InMemoryOperationStore.cargarDeDisco(uidDueno)

            assertTrue(InMemoryOperationStore.sinRegistrarPorCuota.value.any { it.id == "op-hoy" })
            assertTrue(InMemoryOperationStore.sinRegistrarPorCuota.value.any { it.id == "op-ayer" })
            assertFalse(InMemoryOperationStore.sinRegistrarPorCuota.value.any { it.id == "op-vencida" })
            assertTrue(InMemoryOperationStore.operaciones.value.none { it.id == "op-hoy" || it.id == "op-ayer" || it.id == "op-vencida" })
        } finally {
            InMemoryOperationStore.leerPendientesOverride = null
        }
    }

    @Test
    fun c2_sha256EvitaColisionesEntreClavesDistintas() {
        // "Aa" y "BB" tienen el mismo String.hashCode() (2112) pero distinto SHA-256.
        val k1 = BufferNotificacionesPendientes.construirClaveDedupe(
            YapeNotificationParser.PAQUETE_YAPE, 1, 1000L, "Confirmación de Pago", "Aa"
        )
        val k2 = BufferNotificacionesPendientes.construirClaveDedupe(
            YapeNotificationParser.PAQUETE_YAPE, 1, 1000L, "Confirmación de Pago", "BB"
        )
        assertFalse(k1 == k2)
        assertFalse(
            BufferNotificacionesPendientes.idDeterministaOperacion(k1) ==
                BufferNotificacionesPendientes.idDeterministaOperacion(k2)
        )
        assertFalse(
            BufferNotificacionesPendientes.idDeterministaEvento(k1) ==
                BufferNotificacionesPendientes.idDeterministaEvento(k2)
        )
    }

    @Test
    fun c3_asignarPendienteAA_oB_yErrorDeRedConservaPendiente() = runBlocking {
        InMemoryOperationStore.limpiar()
        val opA = operacionPrueba("op-pend-A", "", "evt-pend-A")
        val opB = operacionPrueba("op-pend-B", "", "evt-pend-B")
        InMemoryOperationStore.registrarPendienteAsignacion(opA)
        InMemoryOperationStore.registrarPendienteAsignacion(opB)

        val repoOk = OperacionRepository(
            proveedorSesion = object : ProveedorSesionOperacion {
                override suspend fun asegurarTokenVigente(forzarRefresco: Boolean) = Result.success("token")
            },
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { uidDueno },
            insertorRemoto = { _, _, _ -> },
            verificadorOrigenExistente = { false }
        )

        val resA = InMemoryOperationStore.asignarNegocioPendiente("op-pend-A", "A", repositoryOverride = repoOk)
        assertTrue(resA.isSuccess)
        assertTrue(InMemoryOperationStore.operaciones.value.any { it.id == "op-pend-A" && it.negocioId == "A" })
        assertFalse(InMemoryOperationStore.pendientesAsignacion.value.any { it.id == "op-pend-A" })

        val repoErrorRed = OperacionRepository(
            proveedorSesion = object : ProveedorSesionOperacion {
                override suspend fun asegurarTokenVigente(forzarRefresco: Boolean) = Result.success("token")
            },
            validadorDueno = { _, _ -> true },
            sesionLocalUidProvider = { uidDueno },
            insertorRemoto = { _, _, _ -> throw java.io.IOException("Sin red") },
            verificadorOrigenExistente = { false }
        )

        val resRed = InMemoryOperationStore.asignarNegocioPendiente("op-pend-B", "B", repositoryOverride = repoErrorRed)
        assertTrue(resRed.isFailure)
        assertTrue(InMemoryOperationStore.pendientesAsignacion.value.any { it.id == "op-pend-B" })

        val resB = InMemoryOperationStore.asignarNegocioPendiente("op-pend-B", "B", repositoryOverride = repoOk)
        assertTrue(resB.isSuccess)
        assertTrue(InMemoryOperationStore.operaciones.value.any { it.id == "op-pend-B" && it.negocioId == "B" })
        assertFalse(InMemoryOperationStore.pendientesAsignacion.value.any { it.id == "op-pend-B" })
    }

    @Test
    fun testRebindForzadoIgnoraCooldownYMaxIntentos() {
        val coord = CoordinadorReconexionListener(cooldownMs = 10_000L, maxIntentosVentana = 1)
        val ahora = System.currentTimeMillis()

        // Primer intento normal => Solicitar
        val res1 = coord.evaluarSolicitudRebind(tokeEncendido = true, permisoConcedido = true, ahoraMs = ahora)
        assertTrue(res1 is ResultadoSolicitudRebind.Solicitar)

        // Segundo intento en cooldown y habiendo alcanzado maxIntentos (1) => Omitido
        val res2 = coord.evaluarSolicitudRebind(tokeEncendido = true, permisoConcedido = true, ahoraMs = ahora + 1000L)
        assertTrue(res2 is ResultadoSolicitudRebind.Omitido)

        // Intento forzado (por actualización) => Ignora cooldown y límite y solicita
        val resForzado = coord.evaluarSolicitudRebind(tokeEncendido = true, permisoConcedido = true, ahoraMs = ahora + 1000L, forzar = true)
        assertTrue(resForzado is ResultadoSolicitudRebind.Solicitar)
    }

    @Test
    fun testIdentificadorOrigenEsIdenticoEntreCapturaYRecuperacion() {
        val paquete = "com.bcp.innovacxion.yapeapp"
        val notifId = 1234
        val postTimeMs = 1_700_000_000_000L
        val titulo = "Yape"
        val texto = "¡Te yaparon S/ 50.00 de Juan Pérez!"

        val claveCaptura = BufferNotificacionesPendientes.construirClaveDedupe(paquete, notifId, postTimeMs, titulo, texto)
        val claveRecuperacion = BufferNotificacionesPendientes.construirClaveDedupe(paquete, notifId, postTimeMs, titulo, texto)

        assertEquals(claveCaptura, claveRecuperacion)

        val eventoIdCaptura = BufferNotificacionesPendientes.idDeterministaEvento(claveCaptura)
        val eventoIdRecuperacion = BufferNotificacionesPendientes.idDeterministaEvento(claveRecuperacion)

        assertEquals(eventoIdCaptura, eventoIdRecuperacion)
    }
}
