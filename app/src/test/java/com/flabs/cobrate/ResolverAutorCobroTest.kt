// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.model.Cuenta
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.EstadoRelacion
import com.flabs.cobrate.core.model.MiembroEquipo
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.RolCuentaNegocio
import com.flabs.cobrate.features.business.TrabajadorRealInfo
import com.flabs.cobrate.features.operaciones.ResolverAutorCobro
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResolverAutorCobroTest {

    private val sesionCelularB = Cuenta(
        id = "uid-b",
        username = "Comet2",
        correoVerificado = null,
        telefonoVerificado = null,
        fechaCreacion = 1L,
        ultimoAcceso = 1L,
    )

    private fun op(
        asignadoId: String?,
        estado: EstadoOperacion = EstadoOperacion.ASIGNADA,
    ) = Operacion(
        id = "op-1",
        negocioId = "neg-1",
        pagador = "LUIS LUQUE",
        monto = 1.0,
        fechaHora = 1000L,
        estado = estado,
        origen = OrigenOperacion.Detectada(),
        trabajadorAsignadoId = asignadoId,
    )

    @Test
    fun sinAsignarDevuelveNull() {
        assertNull(
            ResolverAutorCobro.nombreParaOperacion(
                operacion = op(asignadoId = null, estado = EstadoOperacion.SIN_ASIGNAR),
                sesionActual = sesionCelularB,
                trabajadoresReales = emptyList(),
            )
        )
    }

    @Test
    fun colaboradorRecienteResuelveAutorDesdeEquipoVisible() {
        val equipoVisible = listOf(
            MiembroEquipo("uid-a", "Comet1", RolCuentaNegocio.TRABAJADOR, EstadoRelacion.ACTIVA),
            MiembroEquipo("uid-b", "Comet2", RolCuentaNegocio.TRABAJADOR, EstadoRelacion.ACTIVA),
        )
        val nombre = ResolverAutorCobro.nombreParaOperacion(
            operacion = op(asignadoId = "uid-a"),
            sesionActual = sesionCelularB,
            trabajadoresReales = listOf(TrabajadorRealInfo("uid-b", "Comet2", EstadoRelacion.ACTIVA)),
            equipoVisible = equipoVisible,
        )
        assertEquals("Comet1", nombre)
    }

    @Test
    fun ignoraCargandoYResuelveDesdeEquipoOCuentas() {
        val nombre = ResolverAutorCobro.nombreParaOperacion(
            operacion = op(asignadoId = "uid-a"),
            sesionActual = sesionCelularB,
            trabajadoresReales = listOf(TrabajadorRealInfo("uid-a", "Cargando...", EstadoRelacion.ACTIVA)),
            cuentas = listOf(
                Cuenta("uid-a", "Comet1", null, null, 1L, 1L)
            ),
        )
        assertEquals("Comet1", nombre)
    }

    @Test
    fun trabajadorDesconocidoUsaRespaldoTrabajadorAsignado() {
        val nombre = ResolverAutorCobro.nombreParaOperacion(
            operacion = op(asignadoId = "uid-expulsado"),
            sesionActual = sesionCelularB,
            trabajadoresReales = emptyList(),
            equipoVisible = emptyList(),
            cuentas = emptyList(),
        )
        assertEquals("Trabajador asignado", nombre)
    }
}
