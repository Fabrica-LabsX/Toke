// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import androidx.work.ListenableWorker
import com.flabs.cobrate.core.data.ConfiguracionDeVozStore
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.EstadoOperativoStore
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.logic.AndroidNotifier
import com.flabs.cobrate.core.logic.CategoriaResultadoNotificacion
import com.flabs.cobrate.core.logic.EstadoRegistroAviso
import com.flabs.cobrate.core.logic.OperationNotifier
import com.flabs.cobrate.core.logic.RegistroAvisos
import com.flabs.cobrate.core.logic.ResultadoNotificacion
import com.flabs.cobrate.core.logic.categoria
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
import com.flabs.cobrate.services.CobroPushWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class NotificacionConfiabilidadTest {

    private val duenoId = "dueno-1"
    private val trabId = "trab-1"
    private val negocioId = "neg-1"

    @Before
    fun setUp() {
        RegistroAvisos.limpiar()
        CuentaStore.cerrarSesion()
        NegocioStore.limpiar()
        RelacionCuentaNegocioStore.limpiar()
        EstadoOperativoStore.setEncendido(null, true)
    }

    private fun configurarSesionColaborador() {
        CuentaStore.iniciarSesion(Cuenta(id = trabId, username = "trab", ultimoAcceso = 1L, fechaCreacion = 1L))
        NegocioStore.sincronizar(listOf(Negocio(negocioId, "Tienda", TipoNegocio.OTRO, duenoId)))
        RelacionCuentaNegocioStore.sincronizar(
            trabId,
            listOf(
                RelacionCuentaNegocio(
                    trabId,
                    negocioId,
                    RolCuentaNegocio.TRABAJADOR,
                    EstadoRelacion.ACTIVA,
                    1L,
                )
            )
        )
    }

    private fun configurarSesionDueno() {
        CuentaStore.iniciarSesion(Cuenta(id = duenoId, username = "dueno", ultimoAcceso = 1L, fechaCreacion = 1L))
        NegocioStore.sincronizar(listOf(Negocio(negocioId, "Tienda", TipoNegocio.OTRO, duenoId)))
        RelacionCuentaNegocioStore.limpiar()
    }

    private fun op(
        id: String = "op-notif-1",
        estado: EstadoOperacion = EstadoOperacion.SIN_ASIGNAR,
        ahoraMs: Long = 2_000_000_000L,
        fechaCreacion: Long = ahoraMs - 5_000L,
    ) = Operacion(
        id = id,
        negocioId = negocioId,
        trabajadorAsignadoId = if (estado == EstadoOperacion.ASIGNADA) trabId else null,
        metodoPago = TipoMetodoCobro.YAPE,
        metodoCobroId = null,
        monto = 45.0,
        estado = estado,
        origen = OrigenOperacion.Detectada("ev-$id"),
        fechaHora = fechaCreacion,
        pagador = "Maria L.",
        fechaCreacion = fechaCreacion,
    )

    // Caso 1 — Publicación exitosa
    @Test
    fun caso1_publicacionExitosaMarcaPublicadaSinBloqueoResidualYEvitaDuplicadoEnSegundaRuta() {
        configurarSesionColaborador()
        val ahora = 2_000_000_000L
        val operacion = op(id = "op-caso-1", ahoraMs = ahora)
        val publicaciones = AtomicInteger(0)

        val resRealtime = OperationNotifier.notificarInterno(
            operacion = operacion,
            ahoraMs = ahora,
            permisoConcedido = { true },
            estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
            publicarNotificacion = { _, _, _ -> publicaciones.incrementAndGet() },
        )

        assertEquals(ResultadoNotificacion.MOSTRADA, resRealtime)
        assertEquals(CategoriaResultadoNotificacion.PUBLICADA, resRealtime.categoria)
        assertEquals(1, publicaciones.get())
        assertEquals(EstadoRegistroAviso.PUBLICADA, RegistroAvisos.estadoDe(operacion.id))
        assertTrue(RegistroAvisos.fuePublicada(operacion.id))
        assertFalse(RegistroAvisos.fueOmitida(operacion.id))
        assertFalse(RegistroAvisos.estaEnCurso(operacion.id))

        // Segunda llegada por FCM no inicia ni vuelve a publicar
        assertFalse(RegistroAvisos.intentarIniciar(operacion.id, RegistroAvisos.PROPIETARIO_FCM))
        val resFcm = OperationNotifier.notificarInterno(
            operacion = operacion,
            ahoraMs = ahora,
            propietarioReserva = RegistroAvisos.PROPIETARIO_FCM,
            permisoConcedido = { true },
            estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
            publicarNotificacion = { _, _, _ -> publicaciones.incrementAndGet() },
        )
        assertEquals(ResultadoNotificacion.DUPLICADO, resFcm)
        assertEquals(1, publicaciones.get())
        assertFalse(RegistroAvisos.estaEnCurso(operacion.id))
    }

    // Caso 2 — Omisión intencional
    @Test
    fun caso2_omisionIntencionalRegistraEstadoTerminalDiferenciadoYEvitaReprocesamiento() {
        configurarSesionDueno()
        val ahora = 2_000_000_000L
        val operacion = op(id = "op-caso-2-dueno", ahoraMs = ahora)
        val publicaciones = AtomicInteger(0)

        val resDueno = OperationNotifier.notificarInterno(
            operacion = operacion,
            ahoraMs = ahora,
            detectadoEnEsteDispositivo = false,
            permisoConcedido = { true },
            estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
            publicarNotificacion = { _, _, _ -> publicaciones.incrementAndGet() },
        )

        assertEquals(ResultadoNotificacion.NO_DESTINATARIO, resDueno)
        assertEquals(CategoriaResultadoNotificacion.OMITIDA_INTENCIONALMENTE, resDueno.categoria)
        assertEquals(0, publicaciones.get())
        assertEquals(EstadoRegistroAviso.OMITIDA, RegistroAvisos.estadoDe(operacion.id))
        assertFalse(RegistroAvisos.fuePublicada(operacion.id))
        assertTrue(RegistroAvisos.fueOmitida(operacion.id))
        assertTrue(RegistroAvisos.yaCompletado(operacion.id))
        assertFalse(RegistroAvisos.estaEnCurso(operacion.id))

        // Segunda ruta (FCM) no vuelve a procesar la operación omitida
        assertFalse(RegistroAvisos.intentarIniciar(operacion.id, RegistroAvisos.PROPIETARIO_FCM))

        // También probar canal silenciado para colaborador + resultado de CobroPushWorker
        RegistroAvisos.limpiar()
        configurarSesionColaborador()
        val opSilenciada = op(id = "op-caso-2-canal", ahoraMs = ahora)
        var cancelada = false

        assertTrue(RegistroAvisos.intentarIniciar(opSilenciada.id, RegistroAvisos.PROPIETARIO_FCM))
        val workerRes = CobroPushWorker.ejecutarNotificacionCobro(
            operacionId = opSilenciada.id,
            runAttemptCount = 0,
            notificarFn = {
                OperationNotifier.notificarInterno(
                    operacion = opSilenciada,
                    ahoraMs = ahora,
                    propietarioReserva = RegistroAvisos.PROPIETARIO_FCM,
                    permisoConcedido = { true },
                    estadoCanal = { AndroidNotifier.EstadoCanalCobros.CANAL_SILENCIADO },
                    publicarNotificacion = { _, _, _ -> publicaciones.incrementAndGet() },
                )
            },
            cancelarNotifFn = { cancelada = true },
        )

        assertEquals(ListenableWorker.Result.success(), workerRes)
        assertTrue(cancelada)
        assertEquals(EstadoRegistroAviso.OMITIDA, RegistroAvisos.estadoDe(opSilenciada.id))
        assertFalse(RegistroAvisos.estaEnCurso(opSilenciada.id))
        assertEquals(0, publicaciones.get())
    }

    // Caso 3 — Fallo al publicar
    @Test
    fun caso3_falloAlPublicarLiberaEnCursoDevuelveRetryYPermiteRecuperacion() {
        configurarSesionColaborador()
        val ahora = 2_000_000_000L
        val operacion = op(id = "op-caso-3", ahoraMs = ahora)
        val intentos = AtomicInteger(0)

        // Intento 1: FCM reserva y CobroPushWorker falla al publicar
        assertTrue(RegistroAvisos.intentarIniciar(operacion.id, RegistroAvisos.PROPIETARIO_FCM))
        val resIntento1 = CobroPushWorker.ejecutarNotificacionCobro(
            operacionId = operacion.id,
            runAttemptCount = 0,
            notificarFn = {
                OperationNotifier.notificarInterno(
                    operacion = operacion,
                    ahoraMs = ahora,
                    propietarioReserva = RegistroAvisos.PROPIETARIO_FCM,
                    permisoConcedido = { true },
                    estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
                    publicarNotificacion = { _, _, _ ->
                        intentos.incrementAndGet()
                        throw IllegalStateException("Error transitorio de NotificationManager")
                    },
                )
            },
            cancelarNotifFn = {},
        )

        assertEquals(ListenableWorker.Result.retry(), resIntento1)
        assertEquals(1, intentos.get())
        assertEquals(EstadoRegistroAviso.NO_PROCESADO, RegistroAvisos.estadoDe(operacion.id))
        assertFalse(RegistroAvisos.fuePublicada(operacion.id))
        assertFalse(RegistroAvisos.fueOmitida(operacion.id))
        assertFalse(RegistroAvisos.estaEnCurso(operacion.id))

        // Intento 2: Reintento de WorkManager publica con éxito
        val resIntento2 = CobroPushWorker.ejecutarNotificacionCobro(
            operacionId = operacion.id,
            runAttemptCount = 1,
            notificarFn = {
                OperationNotifier.notificarInterno(
                    operacion = operacion,
                    ahoraMs = ahora,
                    propietarioReserva = RegistroAvisos.PROPIETARIO_FCM,
                    permisoConcedido = { true },
                    estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
                    publicarNotificacion = { _, _, _ -> intentos.incrementAndGet() },
                )
            },
            cancelarNotifFn = {},
        )

        assertEquals(ListenableWorker.Result.success(), resIntento2)
        assertEquals(2, intentos.get())
        assertEquals(EstadoRegistroAviso.PUBLICADA, RegistroAvisos.estadoDe(operacion.id))
        assertFalse(RegistroAvisos.estaEnCurso(operacion.id))
    }

    @Test
    fun caso3b_reintentosAgotadosEnWorkerDevuelveFailureSinLoopInfinito() {
        val opId = "op-caso-3b"
        assertTrue(RegistroAvisos.intentarIniciar(opId, RegistroAvisos.PROPIETARIO_FCM))
        var cancelada = false

        val resFinal = CobroPushWorker.ejecutarNotificacionCobro(
            operacionId = opId,
            runAttemptCount = CobroPushWorker.MAX_REINTENTOS_NOTIFICACION,
            notificarFn = { ResultadoNotificacion.FALLO_REINTENTABLE },
            cancelarNotifFn = { cancelada = true },
        )

        assertEquals(ListenableWorker.Result.failure(), resFinal)
        assertTrue(cancelada)
        assertFalse(RegistroAvisos.estaEnCurso(opId))
        assertFalse(RegistroAvisos.fuePublicada(opId))
    }

    // Caso 4 — Concurrencia FCM / Realtime
    @Test
    fun caso4_concurrenciaFcmYRealtimeSoloPublicaUnaVez() = runTest {
        configurarSesionColaborador()
        val ahora = 2_000_000_000L
        val operacion = op(id = "op-caso-4", ahoraMs = ahora)
        val publicaciones = AtomicInteger(0)
        val barrera = CountDownLatch(2)

        val fcmJob = async(Dispatchers.Default) {
            barrera.countDown()
            barrera.await(2, TimeUnit.SECONDS)
            if (RegistroAvisos.intentarIniciar(operacion.id, RegistroAvisos.PROPIETARIO_FCM)) {
                OperationNotifier.notificarInterno(
                    operacion = operacion,
                    ahoraMs = ahora,
                    propietarioReserva = RegistroAvisos.PROPIETARIO_FCM,
                    permisoConcedido = { true },
                    estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
                    publicarNotificacion = { _, _, _ ->
                        Thread.sleep(30)
                        publicaciones.incrementAndGet()
                    },
                )
            } else {
                ResultadoNotificacion.DUPLICADO
            }
        }

        val realtimeJob = async(Dispatchers.Default) {
            barrera.countDown()
            barrera.await(2, TimeUnit.SECONDS)
            OperationNotifier.notificarInterno(
                operacion = operacion,
                ahoraMs = ahora,
                permisoConcedido = { true },
                estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
                publicarNotificacion = { _, _, _ ->
                    Thread.sleep(30)
                    publicaciones.incrementAndGet()
                },
            )
        }

        val resultados = awaitAll(fcmJob, realtimeJob)
        assertEquals(1, publicaciones.get())
        assertEquals(1, resultados.count { it == ResultadoNotificacion.MOSTRADA })
        assertEquals(1, resultados.count { it == ResultadoNotificacion.DUPLICADO })
        assertEquals(EstadoRegistroAviso.PUBLICADA, RegistroAvisos.estadoDe(operacion.id))
        assertFalse(RegistroAvisos.estaEnCurso(operacion.id))
    }

    // Caso 5 — Error durante el procesamiento
    @Test
    fun caso5_excepcionTrasAdquirirBloqueoNoDejaAtascadoEnCursoYPermiteRecuperar() {
        configurarSesionColaborador()
        val ahora = 2_000_000_000L
        val operacion = op(id = "op-caso-5", ahoraMs = ahora)
        val publicaciones = AtomicInteger(0)

        var lanzoExcepcion = false
        try {
            OperationNotifier.notificarInterno(
                operacion = operacion,
                ahoraMs = ahora,
                permisoConcedido = { true },
                estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
                asignacionHabilitadaFn = { _, _ -> throw RuntimeException("Fallo inesperado en flujo") },
                publicarNotificacion = { _, _, _ -> publicaciones.incrementAndGet() },
            )
        } catch (_: RuntimeException) {
            lanzoExcepcion = true
        }

        assertTrue(lanzoExcepcion)
        assertFalse(RegistroAvisos.estaEnCurso(operacion.id))
        assertEquals(EstadoRegistroAviso.NO_PROCESADO, RegistroAvisos.estadoDe(operacion.id))
        assertEquals(0, publicaciones.get())

        // Nueva ejecución puede recuperar y publicar
        val recuperado = OperationNotifier.notificarInterno(
            operacion = operacion,
            ahoraMs = ahora,
            permisoConcedido = { true },
            estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
            publicarNotificacion = { _, _, _ -> publicaciones.incrementAndGet() },
        )
        assertEquals(ResultadoNotificacion.MOSTRADA, recuperado)
        assertEquals(1, publicaciones.get())
        assertEquals(EstadoRegistroAviso.PUBLICADA, RegistroAvisos.estadoDe(operacion.id))
    }

    // Caso 6 — Compatibilidad
    @Test
    fun caso6_compatibilidadReglasExistentesYSecurityException() {
        val ahora = 2_000_000_000L

        // 1. Carga no viva no contamina RegistroAvisos y devuelve CARGA_NO_VIVA
        configurarSesionColaborador()
        val opCarga = op(id = "op-caso-6-carga", ahoraMs = ahora)
        assertEquals(
            ResultadoNotificacion.CARGA_NO_VIVA,
            OperationNotifier.notificarInterno(
                operacion = opCarga,
                esEventoEnVivo = false,
                ahoraMs = ahora,
                permisoConcedido = { true },
                estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
                publicarNotificacion = { _, _, _ -> },
            )
        )
        assertEquals(EstadoRegistroAviso.NO_PROCESADO, RegistroAvisos.estadoDe(opCarga.id))

        // 2. Operación antigua (> 10 min) se omite terminalmente
        val opAntigua = op(id = "op-caso-6-antigua", ahoraMs = ahora, fechaCreacion = ahora - 11 * 60_000L)
        assertEquals(
            ResultadoNotificacion.OPERACION_ANTIGUA,
            OperationNotifier.notificarInterno(
                operacion = opAntigua,
                ahoraMs = ahora,
                permisoConcedido = { true },
                estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
                publicarNotificacion = { _, _, _ -> },
            )
        )
        assertEquals(EstadoRegistroAviso.OMITIDA, RegistroAvisos.estadoDe(opAntigua.id))

        // 3. Estado CONFIRMADA no es notificable
        val opConfirmada = op(id = "op-caso-6-conf", estado = EstadoOperacion.CONFIRMADA, ahoraMs = ahora)
        assertEquals(
            ResultadoNotificacion.ESTADO_NO_NOTIFICABLE,
            OperationNotifier.notificarInterno(
                operacion = opConfirmada,
                ahoraMs = ahora,
                permisoConcedido = { true },
                estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
                publicarNotificacion = { _, _, _ -> },
            )
        )
        assertEquals(EstadoRegistroAviso.OMITIDA, RegistroAvisos.estadoDe(opConfirmada.id))

        // 4. SecurityException al publicar se trata como SIN_PERMISO_NOTIFICACIONES (omisión terminal, no retryable)
        val opSec = op(id = "op-caso-6-sec", ahoraMs = ahora)
        val resSec = OperationNotifier.notificarInterno(
            operacion = opSec,
            ahoraMs = ahora,
            permisoConcedido = { true },
            estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
            publicarNotificacion = { _, _, _ -> throw SecurityException("POST_NOTIFICATIONS revocado") },
        )
        assertEquals(ResultadoNotificacion.SIN_PERMISO_NOTIFICACIONES, resSec)
        assertEquals(CategoriaResultadoNotificacion.OMITIDA_INTENCIONALMENTE, resSec.categoria)
        assertEquals(EstadoRegistroAviso.OMITIDA, RegistroAvisos.estadoDe(opSec.id))
    }

    @Test
    fun sinSesionTemporalNoOmiteDefinitivamenteYPermiteRecuperarTrasRestaurarSesion() {
        val ahora = 2_000_000_000L
        val operacion = op(id = "op-sin-sesion", ahoraMs = ahora)
        val publicaciones = AtomicInteger(0)

        // 1. Sin sesión: se clasifica como fallo reintentable, libera enCurso y no marca omitida
        assertTrue(RegistroAvisos.intentarIniciar(operacion.id, RegistroAvisos.PROPIETARIO_FCM))
        val resWorkerSinSesion = CobroPushWorker.ejecutarNotificacionCobro(
            operacionId = operacion.id,
            runAttemptCount = 0,
            notificarFn = {
                OperationNotifier.notificarInterno(
                    operacion = operacion,
                    ahoraMs = ahora,
                    propietarioReserva = RegistroAvisos.PROPIETARIO_FCM,
                    permisoConcedido = { true },
                    estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
                    publicarNotificacion = { _, _, _ -> publicaciones.incrementAndGet() },
                )
            },
            cancelarNotifFn = {},
        )

        assertEquals(ListenableWorker.Result.retry(), resWorkerSinSesion)
        assertEquals(CategoriaResultadoNotificacion.FALLO_REINTENTABLE, ResultadoNotificacion.SIN_SESION.categoria)
        assertEquals(0, publicaciones.get())
        assertEquals(EstadoRegistroAviso.NO_PROCESADO, RegistroAvisos.estadoDe(operacion.id))
        assertFalse(RegistroAvisos.fueOmitida(operacion.id))
        assertFalse(RegistroAvisos.estaEnCurso(operacion.id))

        // 2. Sesión restaurada: una nueva ejecución (FCM o Realtime) recupera y publica el aviso
        configurarSesionColaborador()
        val resRecuperado = CobroPushWorker.ejecutarNotificacionCobro(
            operacionId = operacion.id,
            runAttemptCount = 1,
            notificarFn = {
                OperationNotifier.notificarInterno(
                    operacion = operacion,
                    ahoraMs = ahora,
                    propietarioReserva = RegistroAvisos.PROPIETARIO_FCM,
                    permisoConcedido = { true },
                    estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
                    publicarNotificacion = { _, _, _ -> publicaciones.incrementAndGet() },
                )
            },
            cancelarNotifFn = {},
        )

        assertEquals(ListenableWorker.Result.success(), resRecuperado)
        assertEquals(1, publicaciones.get())
        assertEquals(EstadoRegistroAviso.PUBLICADA, RegistroAvisos.estadoDe(operacion.id))
        assertFalse(RegistroAvisos.estaEnCurso(operacion.id))
    }

    @Test
    fun notificacionDesdeConsultaMinimaPushConservaContenidoYValidaciones() {
        configurarSesionColaborador()
        val ahora = 2_000_000_000L
        val operacionMinima = op(id = "op-push-minima", estado = EstadoOperacion.ASIGNADA, ahoraMs = ahora).copy(
            notifSnapshotTitulo = "Yape!",
            notifSnapshotTexto = "Yape! Maria L. te envió un pago por S/ 45.00",
        )
        var tituloPublicado: String? = null
        var textoPublicado: String? = null

        val resultado = OperationNotifier.notificarInterno(
            operacion = operacionMinima,
            ahoraMs = ahora,
            propietarioReserva = RegistroAvisos.PROPIETARIO_FCM,
            permisoConcedido = { true },
            estadoCanal = { AndroidNotifier.EstadoCanalCobros.HABILITADO },
            publicarNotificacion = { titulo, texto, _ ->
                tituloPublicado = titulo
                textoPublicado = texto
            },
        )

        assertEquals(ResultadoNotificacion.MOSTRADA, resultado)
        assertEquals("Nuevo pago recibido - Tienda", tituloPublicado)
        assertEquals("Tienes un nuevo pago registrado", textoPublicado)
        assertEquals(EstadoRegistroAviso.PUBLICADA, RegistroAvisos.estadoDe(operacionMinima.id))
    }
}
