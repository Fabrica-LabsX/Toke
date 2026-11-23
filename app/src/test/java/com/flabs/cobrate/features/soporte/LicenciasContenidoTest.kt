// SPDX-FileCopyrightText: 2026 Diego Ale. C. / Fábrica Labs
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.soporte

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LicenciasContenidoTest {

    @Test
    fun constantesDeLicenciaSonCorrectas() {
        assertEquals("LicenseRef-FSL-1.1-ALv2", LicenciasContenido.TOKE_SPDX)
        assertEquals("https://tokelabs.pages.dev/eula", LicenciasContenido.TOKE_EULA_URL)
        assertEquals("https://github.com/Fabrica-LabsX/Toke", LicenciasContenido.TOKE_REPO_URL)
        assertEquals("https://tokelabs.pages.dev/verificar", LicenciasContenido.TOKE_VERIFICAR_URL)
        assertTrue(LicenciasContenido.TOKE_TITULAR.contains("Diego Ale. C."))
        assertTrue(LicenciasContenido.TOKE_LICENCIA_NOMBRE.contains("Functional Source License"))
        assertTrue(LicenciasContenido.TOKE_RESUMEN.contains("FSL-1.1-ALv2"))
        assertTrue(LicenciasContenido.TOKE_RESUMEN.contains(LicenciasContenido.TOKE_EULA_URL))
    }
}
