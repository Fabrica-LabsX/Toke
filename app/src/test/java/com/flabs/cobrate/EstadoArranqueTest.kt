// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.data.EstadoSincronizacionRemota
import com.flabs.cobrate.core.logic.DecisionArranque
import com.flabs.cobrate.core.logic.EstadoArranque
import com.flabs.cobrate.core.logic.EstadoHubSinNegocio
import org.junit.Assert.assertEquals
import org.junit.Test

class EstadoArranqueTest {

    @Test
    fun mientrasCargaNegociosORelaciones_permaneceEnArranqueYSinParpadeo() {
        assertEquals(
            DecisionArranque.PERMANECER_EN_ARRANQUE,
            EstadoArranque.evaluarRutaInicial(
                estaInicializandoAuth = false,
                recuperandoClave = false,
                sesionActiva = true,
                negociosStoreListo = true,
                relacionesStoreListo = true,
                estadoSync = EstadoSincronizacionRemota.SINCRONIZANDO,
                negocioActivoId = null,
                hayNegociosElegibles = false,
            ),
        )
        assertEquals(
            DecisionArranque.PERMANECER_EN_ARRANQUE,
            EstadoArranque.evaluarRutaInicial(
                estaInicializandoAuth = false,
                recuperandoClave = false,
                sesionActiva = true,
                negociosStoreListo = true,
                relacionesStoreListo = true,
                estadoSync = EstadoSincronizacionRemota.EXITO,
                negocioActivoId = null,
                hayNegociosElegibles = true,
            ),
        )
    }

    @Test
    fun recuperacionEnCursoDetieneNavegacionAlHubAunqueExistaSesion() {
        assertEquals(
            DecisionArranque.PERMANECER_EN_ARRANQUE,
            EstadoArranque.evaluarRutaInicial(
                estaInicializandoAuth = false,
                recuperandoClave = true,
                sesionActiva = true,
                negociosStoreListo = true,
                relacionesStoreListo = true,
                estadoSync = EstadoSincronizacionRemota.EXITO,
                negocioActivoId = "neg-x",
                hayNegociosElegibles = true,
            ),
        )
    }

    @Test
    fun soloMuestraEmpezarCuandoSeConfirmaVacioYExitoSinRelaciones() {
        assertEquals(
            EstadoHubSinNegocio.CARGANDO,
            EstadoArranque.evaluarHubSinNegocio(
                estaCargandoGlobal = false,
                negociosStoreListo = true,
                relacionesStoreListo = true,
                estadoSync = EstadoSincronizacionRemota.SINCRONIZANDO,
                hayNegociosVisibles = false,
                tieneRelacionSolicitada = false,
                tieneRelacionPausada = false,
                tieneRelacionRechazada = false,
                tieneRelacionActiva = false,
            ),
        )
        assertEquals(
            EstadoHubSinNegocio.CARGANDO,
            EstadoArranque.evaluarHubSinNegocio(
                estaCargandoGlobal = false,
                negociosStoreListo = true,
                relacionesStoreListo = true,
                estadoSync = EstadoSincronizacionRemota.EXITO,
                hayNegociosVisibles = true,
                tieneRelacionSolicitada = false,
                tieneRelacionPausada = false,
                tieneRelacionRechazada = false,
                tieneRelacionActiva = true,
            ),
        )
        assertEquals(
            EstadoHubSinNegocio.EMPEZAR,
            EstadoArranque.evaluarHubSinNegocio(
                estaCargandoGlobal = false,
                negociosStoreListo = true,
                relacionesStoreListo = true,
                estadoSync = EstadoSincronizacionRemota.EXITO,
                hayNegociosVisibles = false,
                tieneRelacionSolicitada = false,
                tieneRelacionPausada = false,
                tieneRelacionRechazada = false,
                tieneRelacionActiva = false,
            ),
        )
    }

    @Test
    fun relacionSolicitadaConNegocioVisible_muestraEsperandoAceptacionYNoCargando() {
        assertEquals(
            EstadoHubSinNegocio.ESPERANDO_ACEPTACION,
            EstadoArranque.evaluarHubSinNegocio(
                estaCargandoGlobal = false,
                negociosStoreListo = true,
                relacionesStoreListo = true,
                estadoSync = EstadoSincronizacionRemota.EXITO,
                hayNegociosVisibles = true,
                tieneRelacionSolicitada = true,
                tieneRelacionPausada = false,
                tieneRelacionRechazada = false,
                tieneRelacionActiva = false,
            ),
        )
    }

    @Test
    fun sinNegociosConSyncIdle_muestraEmpezarYNoCargandoInfinito() {
        assertEquals(
            EstadoHubSinNegocio.EMPEZAR,
            EstadoArranque.evaluarHubSinNegocio(
                estaCargandoGlobal = false,
                negociosStoreListo = true,
                relacionesStoreListo = true,
                estadoSync = EstadoSincronizacionRemota.IDLE,
                hayNegociosVisibles = false,
                tieneRelacionSolicitada = false,
                tieneRelacionPausada = false,
                tieneRelacionRechazada = false,
                tieneRelacionActiva = false,
            ),
        )
    }

    @Test
    fun sinNegocioElegibleConSyncError_muestraErrorSincronizacion() {
        assertEquals(
            EstadoHubSinNegocio.ERROR_SINCRONIZACION,
            EstadoArranque.evaluarHubSinNegocio(
                estaCargandoGlobal = false,
                negociosStoreListo = true,
                relacionesStoreListo = true,
                estadoSync = EstadoSincronizacionRemota.ERROR,
                hayNegociosVisibles = false,
                tieneRelacionSolicitada = false,
                tieneRelacionPausada = false,
                tieneRelacionRechazada = false,
                tieneRelacionActiva = false,
            ),
        )
    }
}
