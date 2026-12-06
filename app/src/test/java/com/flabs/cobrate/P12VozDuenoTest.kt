// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.data.ConfiguracionDeVozLocalStore
import com.flabs.cobrate.core.data.aModelo
import com.flabs.cobrate.core.logic.AccionAvisoCobro
import com.flabs.cobrate.core.logic.DestinatarioAviso
import com.flabs.cobrate.core.logic.OperationNotifier
import com.flabs.cobrate.core.logic.RegistroAvisos
import com.flabs.cobrate.core.model.ConfiguracionDeVoz
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.ModoVoz
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.TipoMetodoCobro
import com.flabs.cobrate.features.planes.Plan
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pruebas unitarias CAPA 75 (P12):
 * interruptor "Escuchar mis cobros" exclusivo de cuentas dueñas, solo voz local sin notificación,
 * respeto de modo/plan/velocidad/vibración, bloqueo en otros dispositivos y ventana/dedupe P2.
 */
class P12VozDuenoTest {

    @Before
    fun setUp() {
        RegistroAvisos.limpiar()
    }

    private fun yapeOp(
        id: String = "op-yape-dueno-1",
        fechaHora: Long = 1_700_000_000_000L,
    ) = Operacion(
        id = id,
        negocioId = "2879b49d-d1f8-48b8-9aa8-8f508641b73e",
        trabajadorAsignadoId = null,
        metodoPago = TipoMetodoCobro.YAPE,
        monto = 35.50,
        estado = EstadoOperacion.SIN_ASIGNAR,
        origen = OrigenOperacion.Detectada("ev-yape-1"),
        fechaHora = fechaHora,
        pagador = "Juan P.",
        fechaCreacion = fechaHora,
        notifSnapshotTitulo = "Confirmación de Pago",
        notifSnapshotTexto = "Yape! Juan P. te envió un pago por S/ 35.50",
        notifSnapshotApp = "com.bcp.innovacxion.yapeapp",
    )

    @Test
    fun configPorDefectoVieneApagadoYJsonAntiguoDeserializaFalse() {
        val defecto = ConfiguracionDeVoz()
        assertFalse(defecto.escucharMisCobros)

        val json = Json { ignoreUnknownKeys = true }
        val jsonSinCampo = """{"activada":true,"modo":"BASICO","velocidad":1.25}"""
        val antiguo = json.decodeFromString<ConfiguracionDeVozLocalStore.ConfiguracionDeVozDto>(jsonSinCampo).aModelo()
        assertFalse(antiguo.escucharMisCobros)
        assertEquals(ModoVoz.BASICO, antiguo.modo)
        assertEquals(1.25f, antiguo.velocidad, 0.001f)

        val conCampoEncendido = json.encodeToString(
            ConfiguracionDeVozLocalStore.ConfiguracionDeVozDto(escucharMisCobros = true)
        )
        val recargado = json.decodeFromString<ConfiguracionDeVozLocalStore.ConfiguracionDeVozDto>(conCampoEncendido).aModelo()
        assertTrue(recargado.escucharMisCobros)
    }

    @Test
    fun destinatarioAviso_duenoSoloRecibeVozEnDispositivoDetectorConInterruptorEncendido() {
        // Por defecto (interruptor apagado): dueño omitido aunque detecte en su teléfono
        assertEquals(
            AccionAvisoCobro.OMITIR,
            DestinatarioAviso.decidirAviso(
                esDuenoDelNegocio = true,
                escucharMisCobrosDueno = false,
                detectadoEnEsteDispositivo = true,
            )
        )

        // Realtime / FCM en otro dispositivo del dueño con interruptor encendido: NO debe repetirlo
        assertEquals(
            AccionAvisoCobro.OMITIR,
            DestinatarioAviso.decidirAviso(
                esDuenoDelNegocio = true,
                escucharMisCobrosDueno = true,
                detectadoEnEsteDispositivo = false,
            )
        )

        // Celular del dueño donde detectó TokeNotificationListenerService con interruptor encendido: solo voz
        assertEquals(
            AccionAvisoCobro.SOLO_VOZ_DUENO,
            DestinatarioAviso.decidirAviso(
                esDuenoDelNegocio = true,
                escucharMisCobrosDueno = true,
                detectadoEnEsteDispositivo = true,
            )
        )

        // Colaborador: conserva notificación + voz
        assertEquals(
            AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR,
            DestinatarioAviso.decidirAviso(
                esDuenoDelNegocio = false,
                escucharMisCobrosDueno = false,
                detectadoEnEsteDispositivo = false,
            )
        )
        assertFalse(DestinatarioAviso.avisaPagoConfirmado(esDuenoDelNegocio = true))
        assertTrue(DestinatarioAviso.avisaPagoConfirmado(esDuenoDelNegocio = false))
    }

    @Test
    fun prepararPlanVoz_duenoCautelosoBasicoYPlanFreeSinPublicarNotificacion() {
        val op = yapeOp()

        // 1. Modo Básico en Pro: dicta billetera, pagador y monto, sin notificación Android
        val configBasico = ConfiguracionDeVoz(
            activada = false,
            modo = ModoVoz.BASICO,
            velocidad = 1.5f,
            vibrarAlAnunciar = true,
            escucharMisCobros = true,
        )
        val planProBasico = OperationNotifier.prepararPlanVoz(
            configGuardada = configBasico,
            plan = Plan.PRO,
            operacion = op,
            accion = AccionAvisoCobro.SOLO_VOZ_DUENO,
        )
        assertNotNull(planProBasico)
        assertFalse(planProBasico!!.publicarNotificacion)
        assertTrue(planProBasico.vibrar)
        assertEquals(1.5f, planProBasico.velocidad, 0.001f)
        assertEquals("Pago confirmado en Yape de Juan P., 35.5 soles.", planProBasico.frase)

        // 2. Plan Free con modo Básico guardado: forzado a Cauteloso ("Pago confirmado.")
        val planFreeForzado = OperationNotifier.prepararPlanVoz(
            configGuardada = configBasico,
            plan = Plan.FREE,
            operacion = op,
            accion = AccionAvisoCobro.SOLO_VOZ_DUENO,
        )
        assertNotNull(planFreeForzado)
        assertFalse(planFreeForzado!!.publicarNotificacion)
        assertEquals("Pago confirmado.", planFreeForzado.frase)

        // 3. Modo Cauteloso en Pro: sin datos sensibles
        val configCauteloso = configBasico.copy(modo = ModoVoz.CAUTELOSO, vibrarAlAnunciar = false)
        val planCauteloso = OperationNotifier.prepararPlanVoz(
            configGuardada = configCauteloso,
            plan = Plan.PRO,
            operacion = op,
            accion = AccionAvisoCobro.SOLO_VOZ_DUENO,
        )
        assertNotNull(planCauteloso)
        assertFalse(planCauteloso!!.publicarNotificacion)
        assertFalse(planCauteloso.vibrar)
        assertEquals("Pago confirmado.", planCauteloso.frase)

        // 4. Interruptor apagado (OMITIR): no suena nada
        assertNull(
            OperationNotifier.prepararPlanVoz(
                configGuardada = configBasico.copy(escucharMisCobros = false),
                plan = Plan.PRO,
                operacion = op,
                accion = AccionAvisoCobro.OMITIR,
            )
        )
    }

    @Test
    fun ventana10MinYDedupePersistenteProtegenVozDueno() {
        val ahora = 1_700_000_000_000L
        val reciente = yapeOp(id = "op-reciente", fechaHora = ahora - 2 * 60_000L)
        val antigua = yapeOp(id = "op-antigua", fechaHora = ahora - 11 * 60_000L)

        assertTrue(OperationNotifier.esOperacionRecienteParaAviso(reciente, ahora))
        assertFalse(OperationNotifier.esOperacionRecienteParaAviso(antigua, ahora))

        assertTrue(RegistroAvisos.intentarIniciar(reciente.id))
        RegistroAvisos.marcarCompletado(reciente.id)
        assertTrue(RegistroAvisos.yaCompletado(reciente.id))
        assertFalse(RegistroAvisos.intentarIniciar(reciente.id))
    }

    @Test
    fun vozDelNegocioApagadaSilenciaColaboradorPeroNoBloqueaEscucharMisCobrosDelDueno() {
        val op = yapeOp(id = "op-voz-negocio")
        val config = ConfiguracionDeVoz(
            activada = true,
            escucharMisCobros = true,
            modo = ModoVoz.BASICO,
            velocidad = 1.0f,
        )

        val planColabApagado = OperationNotifier.prepararPlanVoz(
            configGuardada = config,
            plan = Plan.PRO,
            operacion = op,
            accion = AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR,
            negocioVozActiva = false,
        )
        assertNotNull(planColabApagado)
        assertTrue(planColabApagado!!.publicarNotificacion)
        assertTrue(planColabApagado.vibrar)
        assertNull(planColabApagado.frase)

        val planColabEncendido = OperationNotifier.prepararPlanVoz(
            configGuardada = config,
            plan = Plan.PRO,
            operacion = op,
            accion = AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR,
            negocioVozActiva = true,
        )
        assertNotNull(planColabEncendido)
        assertEquals("Pago confirmado en Yape de Juan P., 35.5 soles.", planColabEncendido!!.frase)

        val planDuenoLocal = OperationNotifier.prepararPlanVoz(
            configGuardada = config,
            plan = Plan.PRO,
            operacion = op,
            accion = AccionAvisoCobro.SOLO_VOZ_DUENO,
            negocioVozActiva = false,
        )
        assertNotNull(planDuenoLocal)
        assertFalse(planDuenoLocal!!.publicarNotificacion)
        assertEquals("Pago confirmado en Yape de Juan P., 35.5 soles.", planDuenoLocal.frase)
    }

    @Test
    fun vozRapidaColaboradorEsPorNegocioYNoAfectaOtrosNegocios() {
        val negocioA = "negocio-a"
        val negocioB = "negocio-b"
        val opA = yapeOp(id = "op-neg-a").copy(negocioId = negocioA)
        val opB = yapeOp(id = "op-neg-b").copy(negocioId = negocioB)

        val config = ConfiguracionDeVoz(
            activada = true,
            modo = ModoVoz.BASICO,
            escucharMisCobros = true,
        ).conActivadaParaNegocio(negocioA, false)

        assertFalse(config.estaActivadaParaNegocio(negocioA))
        assertTrue(config.estaActivadaParaNegocio(negocioB))

        val planA = OperationNotifier.prepararPlanVoz(
            configGuardada = config,
            plan = Plan.PRO,
            operacion = opA,
            accion = AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR,
            negocioVozActiva = true,
        )
        assertNull(planA?.frase)

        val planB = OperationNotifier.prepararPlanVoz(
            configGuardada = config,
            plan = Plan.PRO,
            operacion = opB,
            accion = AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR,
            negocioVozActiva = true,
        )
        assertEquals("Pago confirmado en Yape de Juan P., 35.5 soles.", planB?.frase)

        val planDuenoB = OperationNotifier.prepararPlanVoz(
            configGuardada = config,
            plan = Plan.PRO,
            operacion = opB,
            accion = AccionAvisoCobro.SOLO_VOZ_DUENO,
            negocioVozActiva = true,
        )
        assertEquals("Pago confirmado en Yape de Juan P., 35.5 soles.", planDuenoB?.frase)
    }
}
