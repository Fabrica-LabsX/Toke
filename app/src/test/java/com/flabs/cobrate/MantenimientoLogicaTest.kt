// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.features.mantenimiento.EstadoServicio
import com.flabs.cobrate.features.mantenimiento.MantenimientoLogica
import com.flabs.cobrate.features.mantenimiento.ModoServicio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MantenimientoLogicaTest {

    @Test
    fun modoDesconocidoSeTrataComoNormal() {
        assertEquals(ModoServicio.NORMAL, MantenimientoLogica.parsearModo("desconocido"))
        assertEquals(ModoServicio.NORMAL, MantenimientoLogica.parsearModo(null))
        assertEquals(ModoServicio.NORMAL, MantenimientoLogica.parsearModo(""))
        assertEquals(ModoServicio.AVISO, MantenimientoLogica.parsearModo("AVISO"))
        assertEquals(ModoServicio.MANTENIMIENTO, MantenimientoLogica.parsearModo("mantenimiento"))
    }

    @Test
    fun cacheVencidaDeMantenimientoNoBloquea() {
        val estado = EstadoServicio(modo = "mantenimiento")
        assertEquals(
            ModoServicio.MANTENIMIENTO,
            MantenimientoLogica.decidir(estado, cacheEdadMs = MantenimientoLogica.CACHE_MAX_EDAD_MS),
        )
        assertEquals(
            ModoServicio.NORMAL,
            MantenimientoLogica.decidir(estado, cacheEdadMs = MantenimientoLogica.CACHE_MAX_EDAD_MS + 1L),
        )
    }

    @Test
    fun cuentaRegresivaUsaHoraDelServidorYNoRelojDelCelular() {
        // Servidor dice que ahora es 2026-12-06T20:00:00Z, pero el celular está adelantado 1 hora.
        val servidorAhoraIso = "2026-12-06T20:00:00Z"
        val inicioProgramadoIso = "2026-12-06T20:10:00Z" // Faltan 10 minutos reales (600 s).
        val relojLocalAlRecibirMs = MantenimientoLogica.parsearInstanteMs("2026-12-06T21:00:00Z")!!

        val desfaseMs = MantenimientoLogica.calcularDesfaseRelojMs(servidorAhoraIso, relojLocalAlRecibirMs)
        val restantes = MantenimientoLogica.segundosRestantes(
            objetivoIso = inicioProgramadoIso,
            ahoraLocalMs = relojLocalAlRecibirMs + 30_000L, // Pasaron 30s desde que llegó la respuesta.
            desfaseRelojMs = desfaseMs,
        )
        assertEquals(570L, restantes)
    }

    @Test
    fun avisoReapareceCuandoCambiaActualizadoEn() {
        val claveDescarte = MantenimientoLogica.claveDescarte("2026-12-06T20:00:00Z")
        assertFalse(
            MantenimientoLogica.debeMostrarAviso(
                modo = ModoServicio.AVISO,
                actualizadoEn = "2026-12-06T20:00:00Z",
                descartadoClave = claveDescarte,
            )
        )
        assertTrue(
            MantenimientoLogica.debeMostrarAviso(
                modo = ModoServicio.AVISO,
                actualizadoEn = "2026-12-06T20:05:00Z",
                descartadoClave = claveDescarte,
            )
        )
    }

    @Test
    fun formatoHoraLimaEn12Horas() {
        // 2026-12-07T03:20:00Z = 2026-12-06 22:20 America/Lima (UTC-5) = 10:20 p. m.
        assertEquals("10:20 p. m.", MantenimientoLogica.formatoHoraLima12h("2026-12-07T03:20:00Z"))
    }

    @Test
    fun dialogoAvisoSeMuestraInicialYRecordatorio5MinUnaSolaVez() {
        val act1 = "2026-12-06T20:00:00Z"
        val clave1 = MantenimientoLogica.claveDescarte(act1)

        // Primera vez con actualizadoEn nuevo -> INICIAL
        assertEquals(
            MantenimientoLogica.TipoDialogoAviso.INICIAL,
            MantenimientoLogica.decidirDialogoAviso(
                modo = ModoServicio.AVISO,
                actualizadoEn = act1,
                claveMostrada = null,
                recordatorio5MinMostrado = false,
                segundosParaInicio = 600L,
            ),
        )

        // Ya mostrado inicial y faltan > 5 min -> NINGUNO
        assertEquals(
            MantenimientoLogica.TipoDialogoAviso.NINGUNO,
            MantenimientoLogica.decidirDialogoAviso(
                modo = ModoServicio.AVISO,
                actualizadoEn = act1,
                claveMostrada = clave1,
                recordatorio5MinMostrado = false,
                segundosParaInicio = 301L,
            ),
        )

        // Faltan <= 5 min y aún no se mostró recordatorio -> RECORDATORIO_5_MIN
        assertEquals(
            MantenimientoLogica.TipoDialogoAviso.RECORDATORIO_5_MIN,
            MantenimientoLogica.decidirDialogoAviso(
                modo = ModoServicio.AVISO,
                actualizadoEn = act1,
                claveMostrada = clave1,
                recordatorio5MinMostrado = false,
                segundosParaInicio = 300L,
            ),
        )

        // Ya se mostró el recordatorio -> NINGUNO
        assertEquals(
            MantenimientoLogica.TipoDialogoAviso.NINGUNO,
            MantenimientoLogica.decidirDialogoAviso(
                modo = ModoServicio.AVISO,
                actualizadoEn = act1,
                claveMostrada = clave1,
                recordatorio5MinMostrado = true,
                segundosParaInicio = 120L,
            ),
        )

        // Cambia actualizadoEn -> vuelve a mostrar INICIAL
        assertEquals(
            MantenimientoLogica.TipoDialogoAviso.INICIAL,
            MantenimientoLogica.decidirDialogoAviso(
                modo = ModoServicio.AVISO,
                actualizadoEn = "2026-12-06T20:05:00Z",
                claveMostrada = clave1,
                recordatorio5MinMostrado = true,
                segundosParaInicio = 120L,
            ),
        )
    }
}
