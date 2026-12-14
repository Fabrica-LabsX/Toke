// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.logic.VoicePhraseBuilder
import com.flabs.cobrate.core.model.ConfiguracionDeVoz
import com.flabs.cobrate.core.model.ModoVoz
import com.flabs.cobrate.core.model.ModoVozMigracion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class VozTest {
    private val cauteloso = ConfiguracionDeVoz(modo = ModoVoz.CAUTELOSO)
    private val basico = ConfiguracionDeVoz(modo = ModoVoz.BASICO)

    @Test
    fun cautelosoSoloConfirmaElPago() {
        val frase = VoicePhraseBuilder.construirFrase(cauteloso, 25.5, cliente = "Ana", billetera = "Yape")
        assertEquals("Pago confirmado.", frase)
        assertFalse(frase.contains("Yape") || frase.contains("Ana") || frase.contains("25"))
    }

    @Test
    fun basicoDictaBilleteraQuienPagoYMonto() {
        assertEquals(
            "Ana te ha yapeado 25.5 soles, Mercado Central",
            VoicePhraseBuilder.construirFrase(basico, 25.5, cliente = "Ana", billetera = "Yape", negocio = "Mercado Central"),
        )
        assertEquals(
            "Te han pagado 25 soles, Negocio Uno",
            VoicePhraseBuilder.construirFrase(basico, 25.0, billetera = "Plin", negocio = "Negocio Uno"),
        )
        assertEquals(
            "Te han yapeado 10 soles, tu negocio",
            VoicePhraseBuilder.construirFrase(basico, 10.0, billetera = "Yape"),
        )
    }

    @Test
    fun conservaPagadorCensuradoEnVozBasica() {
        assertEquals(
            "Juan P* te ha yapeado 25.55 soles, Mercado Central",
            VoicePhraseBuilder.construirFrase(
                basico,
                25.55,
                cliente = "Juan P*",
                billetera = "Yape",
                negocio = "Mercado Central",
            ),
        )
    }

    @Test
    fun migraLosModosAnteriores() {
        assertEquals(ModoVoz.CAUTELOSO, ModoVozMigracion.desdeGuardado("CAUTELOSO", null))
        assertEquals(ModoVoz.BASICO, ModoVozMigracion.desdeGuardado("NEGOCIO", null))
        assertEquals(ModoVoz.BASICO, ModoVozMigracion.desdeGuardado("BASICO", null))
        assertEquals(ModoVoz.CAUTELOSO, ModoVozMigracion.desdeGuardado("TOKI", "DISCRETO"))
        assertEquals(ModoVoz.CAUTELOSO, ModoVozMigracion.desdeGuardado("TOKI", null))
        assertEquals(ModoVoz.BASICO, ModoVozMigracion.desdeGuardado("TOKI", "NEGOCIO"))
        assertEquals(ModoVoz.CAUTELOSO, ModoVozMigracion.desdeGuardado("otro", null))
    }
}
