// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.logic.NivelConfianzaParseo
import com.flabs.cobrate.core.logic.NotificationParser
import com.flabs.cobrate.core.logic.ResultadoParseo
import com.flabs.cobrate.core.logic.YapeNotificationParser
import com.flabs.cobrate.core.model.MetodoDeCobro
import com.flabs.cobrate.core.model.Negocio
import com.flabs.cobrate.core.model.TipoMetodoCobro
import com.flabs.cobrate.core.model.TipoNegocio
import com.flabs.cobrate.services.BufferNotificacionesPendientes
import com.flabs.cobrate.services.CoordinadorReconexionListener
import com.flabs.cobrate.services.NotificacionPendienteContexto
import com.flabs.cobrate.services.ResolucionNegocioCobro
import com.flabs.cobrate.services.ResultadoResolucionNegocio
import com.flabs.cobrate.services.ResultadoSolicitudRebind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenerYResolucionNegocioTest {

    private val uidDueno = "uid-dueno-1"
    private val uidOtroDueno = "uid-otro-2"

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

    // ---- Pruebas del Listener (Objetivo C) ----

    @Test
    fun eventoDePagoRecibidoConListenerConectado() {
        val coord = CoordinadorReconexionListener()
        coord.onConnected()
        assertTrue(coord.conectado)

        // Si ya está conectado, no solicita requestRebind innecesario
        val rebind = coord.evaluarSolicitudRebind(tokeEncendido = true, permisoConcedido = true, ahoraMs = 5_000L)
        assertEquals(ResultadoSolicitudRebind.Omitido("ya_conectado"), rebind)

        val parseo = NotificationParser.parsear(
            "Confirmación de Pago",
            "Jose Vas* te envió un pago por S/ 10. El cód. de seguridad es: 690",
            YapeNotificationParser.PAQUETE_YAPE
        )
        assertEquals(ResultadoParseo.MontoDetectado(10.0, NivelConfianzaParseo.ALTA, "Jose Vas*"), parseo)
    }

    @Test
    fun desconexionYSolicitudControladaDeRecuperacionYConfirmacionReal() {
        val coord = CoordinadorReconexionListener(cooldownMs = 10_000L, maxIntentosVentana = 3, ventanaLimiteMs = 60_000L)
        coord.onConnected()
        assertTrue(coord.conectado)

        // Desconexión inesperada
        val debeRecuperar = coord.onDisconnected()
        assertTrue(debeRecuperar)
        assertFalse(coord.conectado)

        // Primera solicitud de recuperación permitida
        val r1 = coord.evaluarSolicitudRebind(tokeEncendido = true, permisoConcedido = true, ahoraMs = 1_000L)
        assertEquals(ResultadoSolicitudRebind.Solicitar(1), r1)
        assertTrue(coord.rebindPendiente)
        assertFalse(coord.conectado) // requestRebind NO significa conectado

        // Llamada repetida dentro del cooldown es omitida
        val rCooldown = coord.evaluarSolicitudRebind(tokeEncendido = true, permisoConcedido = true, ahoraMs = 5_000L)
        assertEquals(ResultadoSolicitudRebind.Omitido("cooldown_activo"), rCooldown)

        // Límite de intentos protege contra ciclos infinitos
        assertEquals(ResultadoSolicitudRebind.Solicitar(2), coord.evaluarSolicitudRebind(true, true, 12_000L))
        assertEquals(ResultadoSolicitudRebind.Solicitar(3), coord.evaluarSolicitudRebind(true, true, 23_000L))
        assertEquals(ResultadoSolicitudRebind.Omitido("limite_intentos_alcanzado"), coord.evaluarSolicitudRebind(true, true, 35_000L))

        // Confirmación real mediante onListenerConnected()
        val eraPendiente = coord.onConnected()
        assertTrue(eraPendiente)
        assertTrue(coord.conectado)
        assertFalse(coord.rebindPendiente)
    }

    @Test
    fun tokeApagadoYPermisoRevocadoNoSolicitanRebind() {
        val coord = CoordinadorReconexionListener()
        assertEquals(
            ResultadoSolicitudRebind.Omitido("toke_apagado"),
            coord.evaluarSolicitudRebind(tokeEncendido = false, permisoConcedido = true, ahoraMs = 1_000L)
        )
        assertEquals(
            ResultadoSolicitudRebind.Omitido("permiso_revocado"),
            coord.evaluarSolicitudRebind(tokeEncendido = true, permisoConcedido = false, ahoraMs = 1_000L)
        )

        // Desvinculación intencional tampoco dispara recuperación automática en onDisconnected
        coord.onConnected()
        coord.marcarDesvinculacionIntencional()
        assertFalse(coord.onDisconnected())
    }

    @Test
    fun notificacionRecibidaMientrasStoresInicializanSeProcesaCuandoContextoEstaListo() {
        val buffer = BufferNotificacionesPendientes(ttlPendienteMs = 60_000L)
        val item = itemPendiente(corrId = "p1", capturadaEnMs = 10_000L, sesion = null)

        assertTrue(buffer.encolarSiNoDuplicada(item, ahoraMs = 10_000L))
        assertEquals(1, buffer.cantidadPendiente())

        val drenaje = buffer.drenarVigentes(sesionActual = uidDueno, ahoraMs = 15_000L)
        assertEquals(1, drenaje.vigentes.size)
        assertEquals("p1", drenaje.vigentes.first().corrId)
        assertTrue(drenaje.descartadas.isEmpty())
        assertEquals(0, buffer.cantidadPendiente())
    }

    @Test
    fun cambioDeSesionDescartaEventoPendienteDeOtraCuenta() {
        val buffer = BufferNotificacionesPendientes(ttlPendienteMs = 60_000L)
        val item = itemPendiente(corrId = "p-old", capturadaEnMs = 10_000L, sesion = "uid-A")

        assertTrue(buffer.encolarSiNoDuplicada(item, ahoraMs = 10_000L))
        val descartadas = buffer.descartarPorCambioSesion("uid-B")
        assertEquals(listOf("p-old"), descartadas)
        assertEquals(0, buffer.cantidadPendiente())

        // También si se drena directamente con otra sesión
        val item2 = itemPendiente(corrId = "p-old-2", notifId = 11, capturadaEnMs = 11_000L, sesion = "uid-A")
        assertTrue(buffer.encolarSiNoDuplicada(item2, ahoraMs = 11_000L))
        val drenaje = buffer.drenarVigentes(sesionActual = "uid-B", ahoraMs = 12_000L)
        assertTrue(drenaje.vigentes.isEmpty())
        assertEquals(listOf("p-old-2" to "cambio_de_sesion"), drenaje.descartadas)
    }

    @Test
    fun duplicacionDeMismaNotificacionEsIgnorada() {
        val buffer = BufferNotificacionesPendientes()
        val item = itemPendiente(corrId = "dup1", notifId = 99, postTimeMs = 5000L, capturadaEnMs = 5000L)

        assertTrue(buffer.encolarSiNoDuplicada(item, 5000L))
        assertFalse(buffer.encolarSiNoDuplicada(item, 5100L))

        buffer.marcarProcesada(item.dedupeKey, 5200L)
        assertTrue(buffer.yaProcesada(item.dedupeKey, 6000L))
        assertFalse(buffer.encolarSiNoDuplicada(item, 6000L))
    }

    // ---- Pruebas de Resolución de Negocio Propietario (Objetivo B / C) ----

    @Test
    fun caso1_propietariaAColaboradoraB_BSeleccionado_ASinMetodo_NuncaCreaEnB() {
        val negA = negocio("A", uidDueno)
        val negB = negocio("B", uidOtroDueno)

        val res = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negA, negB),
            negocioActivoId = "B",
            metodosPorNegocio = emptyMap(),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertTrue(res is ResultadoResolucionNegocio.Resuelto)
        val resuelto = res as ResultadoResolucionNegocio.Resuelto
        assertEquals("A", resuelto.negocioId)
        assertEquals(null, resuelto.metodoCobroId)
    }

    @Test
    fun caso2_propietariaAColaboradoraB_BSeleccionado_AConYapeActivo_RegistraEnA() {
        val negA = negocio("A", uidDueno)
        val negB = negocio("B", uidOtroDueno)
        val mA = metodoYape("m-A", "A", activo = true)

        val res = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negA, negB),
            negocioActivoId = "B",
            metodosPorNegocio = mapOf("A" to listOf(mA)),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertEquals(
            ResultadoResolucionNegocio.Resuelto("A", "m-A", "REGLA_A_METODO_ACTIVO"),
            res
        )
    }

    @Test
    fun caso3_propietariaAyB_SoloATieneYapeActivo_RegistraEnA() {
        val negA = negocio("A", uidDueno)
        val negB = negocio("B", uidDueno)
        val mA = metodoYape("m-A", "A", activo = true)

        val res = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negA, negB),
            negocioActivoId = "B",
            metodosPorNegocio = mapOf("A" to listOf(mA)),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertEquals(
            ResultadoResolucionNegocio.Resuelto("A", "m-A", "REGLA_A_METODO_ACTIVO"),
            res
        )
    }

    @Test
    fun caso4_propietariaAyB_NingunoActivo_BSeleccionadoPropioVsSeleccionNoPropia() {
        val negA = negocio("A", uidDueno)
        val negB = negocio("B", uidDueno)
        val negAjeno = negocio("C", uidOtroDueno)

        // Si B es propio y es el seleccionado explícito, se resuelve B
        val resPropio = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negA, negB),
            negocioActivoId = "B",
            metodosPorNegocio = emptyMap(),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertEquals(
            ResultadoResolucionNegocio.Resuelto("B", null, "REGLA_B_SELECCION_PROPIA"),
            resPropio
        )

        // Si no hay selección propia inequívoca (null o negocio ajeno C), no adivina entre A y B
        val resSinSeleccion = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negA, negB, negAjeno),
            negocioActivoId = "C",
            metodosPorNegocio = emptyMap(),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertTrue(resSinSeleccion is ResultadoResolucionNegocio.Rechazado)
    }

    @Test
    fun caso5_exclusivamenteColaboradoraEnB_SinNegociosPropios_NoCreaOperacion() {
        val negB = negocio("B", uidOtroDueno)
        val mB = metodoYape("m-B", "B", activo = true)

        val res = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negB),
            negocioActivoId = "B",
            metodosPorNegocio = mapOf("B" to listOf(mB)),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertEquals(
            ResultadoResolucionNegocio.Rechazado("usuario_no_es_dueno_de_ningun_negocio"),
            res
        )
    }

    @Test
    fun caso6_unicoNegocioPropioA_SinYapeConfigurado_RegistraEnASinMetodo() {
        val negA = negocio("A", uidDueno)

        val res = ResolucionNegocioCobro.resolver(
            uid = uidDueno,
            todosNegocios = listOf(negA),
            negocioActivoId = "A",
            metodosPorNegocio = emptyMap(),
            tipoMetodo = TipoMetodoCobro.YAPE
        )
        assertEquals(
            ResultadoResolucionNegocio.Resuelto("A", null, "REGLA_B_SELECCION_PROPIA"),
            res
        )
    }
}
