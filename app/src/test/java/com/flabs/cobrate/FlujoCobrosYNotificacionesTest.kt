// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.data.InMemoryOperationStore
import com.flabs.cobrate.core.data.RealtimeBackoff
import com.flabs.cobrate.core.data.RealtimeChannelDiff
import com.flabs.cobrate.core.data.RealtimeSyncManager
import com.flabs.cobrate.core.logic.AndroidNotifier
import com.flabs.cobrate.core.logic.AssignmentEngine
import com.flabs.cobrate.core.logic.NotificacionesInternas
import com.flabs.cobrate.core.logic.OperationNotifier
import com.flabs.cobrate.core.logic.PagadorExtractor
import com.flabs.cobrate.core.logic.RegistroAvisos
import com.flabs.cobrate.core.logic.ResultadoNotificacion
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.EstadoRelacion
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.RelacionCuentaNegocio
import com.flabs.cobrate.core.model.RolCuentaNegocio
import com.flabs.cobrate.core.model.TipoMetodoCobro
import com.flabs.cobrate.features.operaciones.AsignacionLogica
import com.flabs.cobrate.features.operaciones.ConstructorDetalleOperacion
import com.flabs.cobrate.features.operaciones.FiltroOperaciones
import com.flabs.cobrate.features.operaciones.FiltrosOperaciones
import com.flabs.cobrate.features.operaciones.PestanaOperaciones
import com.flabs.cobrate.features.operaciones.RangoTiempo
import com.flabs.cobrate.features.worker.ResumenHoy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FlujoCobrosYNotificacionesTest {

    @Before
    fun setUp() {
        RegistroAvisos.limpiar()
        InMemoryOperationStore.limpiar()
    }

    private fun op(
        id: String = "op-1",
        negocioId: String = "neg-1",
        estado: EstadoOperacion = EstadoOperacion.SIN_ASIGNAR,
        trabajadorId: String? = null,
        monto: Double = 25.0,
        fechaHora: Long = System.currentTimeMillis(),
    ) = Operacion(
        id = id,
        negocioId = negocioId,
        trabajadorAsignadoId = trabajadorId,
        metodoPago = TipoMetodoCobro.YAPE,
        metodoCobroId = null,
        monto = monto,
        estado = estado,
        origen = OrigenOperacion.Detectada("ev-1"),
        fechaHora = fechaHora,
    )

    @Test
    fun asignacionAutomaticaConUnUnicoTrabajador() {
        val trabajador = RelacionCuentaNegocio("trab-1", "neg-1", RolCuentaNegocio.TRABAJADOR, EstadoRelacion.ACTIVA, 100L)
        val resultado = AssignmentEngine.asignarSiCorresponde(op(), listOf(trabajador))
        assertEquals(EstadoOperacion.ASIGNADA, resultado.estado)
        assertEquals("trab-1", resultado.trabajadorAsignadoId)
    }

    @Test
    fun ceroTrabajadores_sinGavetaYHistoricoComoRecibido() {
        val habilitada = AsignacionLogica.habilitada(localesActivos = 0, servidor = 0)
        assertFalse(habilitada)
        val historica = op(estado = EstadoOperacion.SIN_ASIGNAR)
        assertTrue(AsignacionLogica.debeMostrarComoRecibido(historica.estado, habilitada))
        assertFalse(AsignacionLogica.esPendienteDeAsignar(historica.estado, habilitada))
        assertEquals(0, FiltroOperaciones.contarPendientes(listOf(historica), habilitada))
        assertEquals(0, com.flabs.cobrate.core.logic.DailySummary.operacionesPendientes(listOf(historica), habilitada))
        assertEquals(1, com.flabs.cobrate.core.logic.DailySummary.pagosRecibidos(listOf(historica), habilitada))

        val resumen = ResumenHoy.delNegocio(listOf(historica), System.currentTimeMillis(), asignacionHabilitada = habilitada)
        assertEquals(0, resumen.operacionesPendientes)
        assertEquals(1, resumen.pagosRecibidos)
    }

    @Test
    fun unTrabajador_sinGavetaYDetalleComoRecibido() {
        val habilitada = AsignacionLogica.habilitada(localesActivos = 1, servidor = 1)
        assertFalse(habilitada)
        val historica = op(estado = EstadoOperacion.SIN_ASIGNAR)
        val detalle = ConstructorDetalleOperacion.construir(
            operacion = historica,
            nombreNegocio = "x",
            tituloNotificacion = null,
            trabajadoresActivos = 1,
            nombreTrabajador = null,
        )
        assertTrue(detalle.recibido)
        val filtradas = FiltroOperaciones.aplicar(
            listOf(historica),
            FiltrosOperaciones(pestana = PestanaOperaciones.PENDIENTES, rango = RangoTiempo.PERSONALIZADO),
            System.currentTimeMillis(),
            asignacionHabilitada = habilitada,
        )
        assertEquals(1, filtradas.size)
    }

    @Test
    fun dosTrabajadores_conservaColaDeAsignacion() {
        val habilitada = AsignacionLogica.habilitada(localesActivos = 2, servidor = 2)
        assertTrue(habilitada)
        val pendiente = op(estado = EstadoOperacion.SIN_ASIGNAR)
        assertFalse(AsignacionLogica.debeMostrarComoRecibido(pendiente.estado, habilitada))
        assertTrue(AsignacionLogica.esPendienteDeAsignar(pendiente.estado, habilitada))
        assertEquals(1, FiltroOperaciones.contarPendientes(listOf(pendiente), habilitada))

        val detalle = ConstructorDetalleOperacion.construir(
            operacion = pendiente,
            nombreNegocio = "x",
            tituloNotificacion = null,
            trabajadoresActivos = 2,
            nombreTrabajador = null,
        )
        assertFalse(detalle.recibido)
    }

    @Test
    fun deduplicacionEntreFcmYRealtime_yReintentoTrasFallo() {
        val id = "op-dedup-1"
        assertTrue(RegistroAvisos.intentarIniciar(id))
        assertFalse(RegistroAvisos.intentarIniciar(id)) // Ya en curso: bloquea duplicado concurrente
        assertFalse(RegistroAvisos.yaCompletado(id)) // Aún no marcado definitivo antes de publicar

        // Simula fallo recuperable de red/Supabase: se libera para permitir reintento
        RegistroAvisos.liberarEnCurso(id)
        assertFalse(RegistroAvisos.yaCompletado(id))
        assertTrue(RegistroAvisos.intentarIniciar(id))

        // Tras publicar con éxito, queda marcado definitivamente
        RegistroAvisos.marcarCompletado(id)
        assertTrue(RegistroAvisos.yaCompletado(id))
        assertFalse(RegistroAvisos.intentarIniciar(id))
    }

    @Test
    fun dosCobrosConsecutivosTienenNotificacionesIndependientes() {
        val id1 = AndroidNotifier.notifIdParaOperacion("11111111-1111-1111-1111-111111111111")
        val id2 = AndroidNotifier.notifIdParaOperacion("22222222-2222-2222-2222-222222222222")
        assertNotEquals(id1, id2)
        assertTrue(id1 >= 10_000)
        assertTrue(id2 >= 10_000)
    }

    @Test
    fun realtimeParseaInsertUpdateYDeleteEnCache() = runTest {
        val recordInsert = buildJsonObject {
            put("id", "op-rt-1")
            put("negocio_id", "neg-1")
            put("monto", 42.5)
            put("estado", "ASIGNADA")
            put("trabajador_asignado_id", "trab-1")
            put("metodo_pago", "YAPE")
            put("fecha_hora", 1_700_000_000_000L)
        }
        val insertada = RealtimeSyncManager.parsearOperacionDesdeRecord(recordInsert)
        assertNotNull(insertada)
        InMemoryOperationStore.aplicarCambioRemotoRealtime(insertada!!)
        assertEquals(1, InMemoryOperationStore.operaciones.value.size)
        assertEquals(EstadoOperacion.ASIGNADA, InMemoryOperationStore.operaciones.value.first().estado)

        val recordUpdate = buildJsonObject {
            put("id", "op-rt-1")
            put("negocio_id", "neg-1")
            put("monto", 42.5)
            put("estado", "CONFIRMADA")
            put("trabajador_asignado_id", "trab-1")
        }
        val actualizada = RealtimeSyncManager.parsearOperacionDesdeRecord(recordUpdate, insertada)
        assertNotNull(actualizada)
        InMemoryOperationStore.aplicarCambioRemotoRealtime(actualizada!!)
        assertEquals(EstadoOperacion.CONFIRMADA, InMemoryOperationStore.operaciones.value.first().estado)

        InMemoryOperationStore.eliminarPorIdRemoto("op-rt-1", "neg-1")
        assertNull(InMemoryOperationStore.operaciones.value.find { it.id == "op-rt-1" })
    }

    @Test
    fun diferencialRealtimeDetectaCanalesAReconectar() {
        val diff = RealtimeChannelDiff.calcularDiferencial(
            canalesActivos = setOf("neg-a"),
            negocioIdsTarget = setOf("neg-a", "neg-b"),
        )
        assertEquals(setOf("neg-b"), diff.aIniciar)
        assertEquals(emptySet<String>(), diff.aDetener)
    }

    @Test
    fun resultadoNotificacionDistingueEstadosDeErrorYPermiso() {
        val valores = ResultadoNotificacion.entries.toSet()
        assertTrue(ResultadoNotificacion.SIN_SESION in valores)
        assertTrue(ResultadoNotificacion.SIN_PERMISO_NOTIFICACIONES in valores)
        assertTrue(ResultadoNotificacion.CANAL_SILENCIADO in valores)
        assertTrue(ResultadoNotificacion.MOSTRADA in valores)
        assertTrue(ResultadoNotificacion.DUPLICADO in valores)
        assertTrue(ResultadoNotificacion.OPERACION_ANTIGUA in valores)
        assertTrue(ResultadoNotificacion.CARGA_NO_VIVA in valores)
    }

    @Test
    fun ventanaAviso10MinRechazaOperacionesAntiguasYMapeaFechaCreacion() {
        val ahora = 2_000_000_000L
        assertEquals(10 * 60 * 1000L, OperationNotifier.VENTANA_AVISO_MS)

        val reciente = op(id = "op-rec", fechaHora = ahora - 60_000L)
            .copy(fechaCreacion = ahora - 5 * 60 * 1000L)
        val antigua = op(id = "op-ant", fechaHora = ahora - 60_000L)
            .copy(fechaCreacion = ahora - 11 * 60 * 1000L)

        assertTrue(OperationNotifier.esOperacionRecienteParaAviso(reciente, ahora))
        assertFalse(OperationNotifier.esOperacionRecienteParaAviso(antigua, ahora))

        val record = buildJsonObject {
            put("id", "op-fc-1")
            put("negocio_id", "neg-1")
            put("monto", 19.9)
            put("estado", "SIN_ASIGNAR")
            put("fecha_hora", 1_700_000_000_000L)
            put("fecha_creacion", 1_700_000_001_234L)
        }
        val parseada = RealtimeSyncManager.parsearOperacionDesdeRecord(record)
        assertEquals(1_700_000_001_234L, parseada?.fechaCreacion)
    }

    @Test
    fun backoffRealtimeCreceExponencialmenteConTopeDe30s() {
        assertEquals(2_000L, RealtimeBackoff.calcularDelayMs(0))
        assertEquals(4_000L, RealtimeBackoff.calcularDelayMs(1))
        assertEquals(8_000L, RealtimeBackoff.calcularDelayMs(2))
        assertEquals(16_000L, RealtimeBackoff.calcularDelayMs(3))
        assertEquals(30_000L, RealtimeBackoff.calcularDelayMs(4))
        assertEquals(30_000L, RealtimeBackoff.calcularDelayMs(10))
    }

    @Test
    fun filtroMirrorMantieneConfirmadaSinTrabajadorPeroOcultaAsignadaDeOtroTrabajador() {
        val sinAsignar = op(id = "op-sa", estado = EstadoOperacion.SIN_ASIGNAR, trabajadorId = null)
        val confirmadaGeneral = op(id = "op-cg", estado = EstadoOperacion.CONFIRMADA, trabajadorId = null)
        val asignadaMia = op(id = "op-mia", estado = EstadoOperacion.ASIGNADA, trabajadorId = "trab-1")
        val asignadaOtro = op(id = "op-otro", estado = EstadoOperacion.ASIGNADA, trabajadorId = "trab-2")

        assertTrue(InMemoryOperationStore.esVisibleEnMirror(sinAsignar, "neg-1", "trab-1", esDuenoOAdmin = false))
        assertTrue(InMemoryOperationStore.esVisibleEnMirror(confirmadaGeneral, "neg-1", "trab-1", esDuenoOAdmin = false))
        assertTrue(InMemoryOperationStore.esVisibleEnMirror(asignadaMia, "neg-1", "trab-1", esDuenoOAdmin = false))
        assertFalse(InMemoryOperationStore.esVisibleEnMirror(asignadaOtro, "neg-1", "trab-1", esDuenoOAdmin = false))
        assertTrue(InMemoryOperationStore.esVisibleEnMirror(asignadaOtro, "neg-1", "dueno-1", esDuenoOAdmin = true))
    }

    @Test
    fun notificacionVisibleUsaSnapshotYapeYPrivacidadYRespetaUnTrabajadorVsDos() {
        val record = buildJsonObject {
            put("id", "op-yape-1")
            put("negocio_id", "neg-x")
            put("monto", 25.50)
            put("estado", "ASIGNADA")
            put("trabajador_asignado_id", "trab-1")
            put("metodo_pago", "YAPE")
            put("fecha_hora", 1_700_000_000_000L)
            put("notif_snapshot_titulo", "Confirmación de Pago")
            put("notif_snapshot_texto", "Yape! Juan P. te envió un pago por S/ 25.50")
            put("notif_snapshot_app", "com.bcp.innovacxion.yapeapp")
        }
        val parseada = RealtimeSyncManager.parsearOperacionDesdeRecord(record)!!
        assertEquals("Confirmación de Pago", parseada.notifSnapshotTitulo)
        assertEquals("Yape! Juan P. te envió un pago por S/ 25.50", parseada.notifSnapshotTexto)
        assertEquals("com.bcp.innovacxion.yapeapp", parseada.notifSnapshotApp)
        assertEquals("Juan P.", parseada.pagador)

        // Sin asignación manual: el título identifica siempre el negocio, sin copiar texto de Yape.
        val unTrabajadorBasico = NotificacionesInternas.notificacionCobro(
            operacion = parseada,
            modoCauteloso = false,
            asignacionHabilitada = false,
            nombreNegocio = "Mercado Central",
        )
        assertEquals("Nuevo pago recibido - Mercado Central", unTrabajadorBasico.titulo)
        assertEquals("Juan P. te ha yapeado S/ 25.50 - Mercado Central", unTrabajadorBasico.texto)
        assertFalse(unTrabajadorBasico.texto.contains("Pago confirmado", ignoreCase = true))

        // Con 2+ trabajadores activos y ASIGNADA: título "Nuevo pago asignado", cuerpo original de Yape
        val dosTrabajadoresBasico = NotificacionesInternas.notificacionCobro(
            operacion = parseada,
            modoCauteloso = false,
            asignacionHabilitada = true,
            nombreNegocio = "Mercado Central",
        )
        assertEquals("Nuevo pago asignado - Mercado Central", dosTrabajadoresBasico.titulo)
        assertEquals("Juan P. te ha yapeado S/ 25.50 - Mercado Central", dosTrabajadoresBasico.texto)

        // En modo cauteloso o sin voz básica: texto genérico sin nombre ni monto
        val cautelosoUnTrabajador = NotificacionesInternas.notificacionCobro(
            operacion = parseada,
            modoCauteloso = true,
            asignacionHabilitada = false,
            nombreNegocio = "Mercado Central",
        )
        assertEquals("Nuevo pago recibido - Mercado Central", cautelosoUnTrabajador.titulo)
        assertFalse(cautelosoUnTrabajador.texto.contains("Juan"))
        assertFalse(cautelosoUnTrabajador.texto.contains("25.50"))
        assertFalse(cautelosoUnTrabajador.texto.contains("Pago confirmado", ignoreCase = true))

        // Compatibilidad con APK 1.6.0 donde notif_snapshot_titulo guardaba solo el nombre
        assertEquals("Ana R.", PagadorExtractor.resolverPagadorDesdeSnapshot("Ana R.", null))
    }
}
