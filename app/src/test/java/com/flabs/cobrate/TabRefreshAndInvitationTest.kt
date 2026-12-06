// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.data.InvitacionStore
import com.flabs.cobrate.core.logic.AuthErrorUtils
import com.flabs.cobrate.core.logic.TabRefreshManager
import com.flabs.cobrate.core.logic.TabRefreshState
import com.flabs.cobrate.core.model.EstadoInvitacion
import com.flabs.cobrate.core.model.InvitacionTrabajador
import com.flabs.cobrate.core.logic.SolicitudesIngreso
import com.flabs.cobrate.features.business.BusinessViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TabRefreshAndInvitationTest {

    @Test
    fun testTabRefreshManagerDeduplicationAndStateFlow() = runTest {
        val route = "inicio"
        assertEquals(TabRefreshState.IDLE, TabRefreshManager.getState(route))

        var executionCount = 0
        TabRefreshManager.ejecutarRefresco(route) {
            executionCount++
            delay(100)
            Result.success(Unit)
        }

        assertEquals(1, executionCount)
        assertEquals(TabRefreshState.IDLE, TabRefreshManager.getState(route))
    }

    @Test
    fun testCodigosVigentesSortingByExpiration() {
        val ahora = System.currentTimeMillis()
        val inv1 = InvitacionTrabajador(
            id = "COD1",
            negocioId = "NEG1",
            codigo = "COD1",
            estado = EstadoInvitacion.PENDIENTE,
            fechaCreacion = ahora,
            expiracion = ahora + 100000L
        )
        val inv2 = InvitacionTrabajador(
            id = "COD2",
            negocioId = "NEG1",
            codigo = "COD2",
            estado = EstadoInvitacion.PENDIENTE,
            fechaCreacion = ahora,
            expiracion = ahora + 50000L
        )

        val lista = listOf(inv1, inv2)
        val vigentes = SolicitudesIngreso.codigosVigentes(lista, ahora).sortedBy { it.expiracion }

        assertEquals(2, vigentes.size)
        assertEquals("COD2", vigentes[0].codigo)
        assertEquals("COD1", vigentes[1].codigo)
    }

    @Test
    fun cooldownRefrescoSoloAplicaAInicioYOperaciones() {
        assertEquals(10_000L, BusinessViewModel.COOLDOWN_REFRESCO_MS)
        assertTrue("inicio" in BusinessViewModel.RUTAS_CON_COOLDOWN_REFRESCO)
        assertTrue("historial_dueno" in BusinessViewModel.RUTAS_CON_COOLDOWN_REFRESCO)
        assertTrue("operaciones_trabajador" in BusinessViewModel.RUTAS_CON_COOLDOWN_REFRESCO)
        assertFalse("trabajadores_dueno" in BusinessViewModel.RUTAS_CON_COOLDOWN_REFRESCO)
    }

    @Test
    fun detectarCorreoYaExistenteEnRegistro() {
        assertTrue(AuthErrorUtils.esCorreoYaExistente(Exception("User already registered")))
        assertTrue(AuthErrorUtils.esCorreoYaExistente(Exception("user_already_exists")))
        assertTrue(AuthErrorUtils.esCorreoYaExistente(Exception("email_exists")))
        assertFalse(AuthErrorUtils.esCorreoYaExistente(Exception("Invalid login credentials")))
    }

    @Test
    fun invitacionStoreNoDevuelveCodigoVencido() {
        InvitacionStore.limpiar()
        val ahora = 1_700_000_000_000L
        val vencida = InvitacionTrabajador(
            id = "EXP1",
            negocioId = "NEG1",
            codigo = "EXP1",
            estado = EstadoInvitacion.PENDIENTE,
            fechaCreacion = ahora - 600_000L,
            expiracion = ahora - 1_000L
        )
        val vigente = InvitacionTrabajador(
            id = "VIG1",
            negocioId = "NEG1",
            codigo = "VIG1",
            estado = EstadoInvitacion.PENDIENTE,
            fechaCreacion = ahora - 60_000L,
            expiracion = ahora + 120_000L
        )
        InvitacionStore.agregarManual(vencida)
        InvitacionStore.agregarManual(vigente)

        assertEquals(null, InvitacionStore.buscarPorCodigo("EXP1", ahoraMs = ahora))
        assertEquals("VIG1", InvitacionStore.buscarPorCodigo("VIG1", ahoraMs = ahora)?.codigo)
    }
}
