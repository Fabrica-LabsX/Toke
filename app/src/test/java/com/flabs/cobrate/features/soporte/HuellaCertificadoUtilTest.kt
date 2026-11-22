// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.soporte

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pruebas unitarias para la utilidad de formateo y clasificación de la huella SHA-256
 * del certificado del APK. Se ejecutan en JVM sin necesidad de emulador.
 */
class HuellaCertificadoUtilTest {

    @Test
    fun formatearHuellaConvierteHexadecimalConDosPuntosYMayusculas() {
        val bytes = byteArrayOf(0x34.toByte(), 0xA2.toByte(), 0x8F.toByte(), 0x05.toByte(), 0x00.toByte())
        val resultado = HuellaCertificadoUtil.formatearHuella(bytes)
        assertEquals("34:A2:8F:05:00", resultado)
    }

    @Test
    fun calcularSha256ArrojaHashEstandarConocido() {
        // Vector estándar: SHA-256 de arreglo vacío
        val sha256Vacio = HuellaCertificadoUtil.calcularSha256(ByteArray(0))
        val formateado = HuellaCertificadoUtil.formatearHuella(sha256Vacio)
        assertEquals("E3:B0:C4:42:98:FC:1C:14:9A:FB:F4:C8:99:6F:B9:24:27:AE:41:E4:64:9B:93:4C:A4:95:99:1B:78:52:B8:55", formateado)
    }

    @Test
    fun clasificarFirmaReconoceFirmaOficialDeRelease() {
        val huellaOficial = HuellaCertificadoUtil.HUELLA_PRODUCCION_OFICIAL
        val tipoRelease = HuellaCertificadoUtil.clasificarFirma(huellaOficial, esDebug = false)
        val tipoReleaseEnDebug = HuellaCertificadoUtil.clasificarFirma(huellaOficial, esDebug = true)

        assertEquals(HuellaCertificadoUtil.TipoFirmaCertificado.OFICIAL_RELEASE, tipoRelease)
        assertEquals(HuellaCertificadoUtil.TipoFirmaCertificado.OFICIAL_RELEASE, tipoReleaseEnDebug)
        assertEquals("Firma oficial de release (producción)", HuellaCertificadoUtil.descripcionFirma(tipoRelease))
    }

    @Test
    fun clasificarFirmaDistingueFirmaDebugYModificada() {
        val huellaDistinta = "AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF"

        val tipoDebug = HuellaCertificadoUtil.clasificarFirma(huellaDistinta, esDebug = true)
        assertEquals(HuellaCertificadoUtil.TipoFirmaCertificado.DEBUG_DESARROLLO, tipoDebug)
        assertEquals("Firma de desarrollo / Debug – no para uso en producción", HuellaCertificadoUtil.descripcionFirma(tipoDebug))

        val tipoModificada = HuellaCertificadoUtil.clasificarFirma(huellaDistinta, esDebug = false)
        assertEquals(HuellaCertificadoUtil.TipoFirmaCertificado.MODIFICADA_O_NO_OFICIAL, tipoModificada)
        assertEquals("Firma no oficial / modificada", HuellaCertificadoUtil.descripcionFirma(tipoModificada))

        val tipoDesconocida = HuellaCertificadoUtil.clasificarFirma("NO DISPONIBLE", esDebug = false)
        assertEquals(HuellaCertificadoUtil.TipoFirmaCertificado.DESCONOCIDA, tipoDesconocida)
        assertEquals("Firma no verificable", HuellaCertificadoUtil.descripcionFirma(tipoDesconocida))
    }
}
