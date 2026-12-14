// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.logic.NotificacionesInternas
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.TipoMetodoCobro
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificacionesInternasTest {
    private fun operacion(
        metodo: TipoMetodoCobro = TipoMetodoCobro.YAPE,
        pagador: String? = "Ana Ruiz",
        estado: EstadoOperacion = EstadoOperacion.CONFIRMADA,
    ) = Operacion(
        id = "op-1",
        negocioId = "negocio-1",
        metodoPago = metodo,
        monto = 25.5,
        estado = estado,
        origen = OrigenOperacion.Detectada(),
        fechaHora = 1L,
        pagador = pagador,
    )

    private fun texto(op: Operacion) = NotificacionesInternas.notificacionCobro(
        operacion = op,
        modoCauteloso = false,
        asignacionHabilitada = false,
        nombreNegocio = "Mercado Central",
    ).texto

    @Test
    fun yapeConPagadorIncluyePagadorMontoYNegocio() {
        assertEquals("Ana Ruiz te ha yapeado S/ 25.50 - Mercado Central", texto(operacion()))
    }

    @Test
    fun conservaNombreCensurado() {
        assertEquals("Juan P* te ha yapeado S/ 25.50 - Mercado Central", texto(operacion(pagador = "Juan P*")))
    }

    @Test
    fun sinPagadorUsaFraseImpersonalYOtrosMetodosDicenPagado() {
        assertEquals("Te han yapeado S/ 25.50 - Mercado Central", texto(operacion(pagador = null)))
        assertEquals(
            "Carlos Ruiz te ha pagado S/ 25.50 - Mercado Central",
            texto(operacion(metodo = TipoMetodoCobro.BCP, pagador = "Carlos Ruiz")),
        )
        assertEquals(
            "Te han pagado S/ 25.50 - Mercado Central",
            texto(operacion(metodo = TipoMetodoCobro.PLIN, pagador = null)),
        )
    }

    @Test
    fun cautelosoMantieneElCuerpoPrivadoYNombreDelNegocioEnTitulo() {
        val contenido = NotificacionesInternas.notificacionCobro(
            operacion = operacion(),
            modoCauteloso = true,
            asignacionHabilitada = true,
            nombreNegocio = "Mercado Central",
        )

        assertEquals("Nuevo pago recibido - Mercado Central", contenido.titulo)
        assertEquals("Tienes un nuevo pago registrado", contenido.texto)
    }

    @Test
    fun tituloDeOperacionAsignadaConservaElPrefijoYAgregaNegocio() {
        val contenido = NotificacionesInternas.notificacionCobro(
            operacion = operacion(estado = EstadoOperacion.ASIGNADA),
            modoCauteloso = false,
            asignacionHabilitada = true,
            nombreNegocio = "Mercado Central",
        )

        assertEquals("Nuevo pago asignado - Mercado Central", contenido.titulo)
    }
}
