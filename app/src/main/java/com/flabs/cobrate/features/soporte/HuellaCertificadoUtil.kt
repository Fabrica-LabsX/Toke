// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.soporte

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.flabs.cobrate.BuildConfig
import java.security.MessageDigest

/**
 * Utilidad para extraer y verificar la huella SHA-256 del certificado criptográfico
 * con el que fue firmado el APK en tiempo de ejecución.
 */
object HuellaCertificadoUtil {

    /**
     * Huella SHA-256 oficial del certificado de release de producción de TOKE (toke-release.jks).
     */
    const val HUELLA_PRODUCCION_OFICIAL = "34:A2:8F:90:A1:DB:EE:55:CB:8A:9F:68:D3:7A:55:A8:91:D8:8D:6D:46:E5:E6:92:87:E4:5A:2C:9B:AD:8B:55"

    enum class TipoFirmaCertificado {
        OFICIAL_RELEASE,
        DEBUG_DESARROLLO,
        MODIFICADA_O_NO_OFICIAL,
        DESCONOCIDA,
    }

    data class InfoHuella(
        val huellaSha256: String,
        val tipoFirma: TipoFirmaCertificado,
        val detalle: String,
    )

    /**
     * Calcula el digest criptográfico SHA-256 de un arreglo de bytes.
     */
    fun calcularSha256(bytes: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes)
    }

    /**
     * Formatea un arreglo de bytes en una cadena hexadecimal separada por dos puntos ("XX:XX:...").
     */
    fun formatearHuella(bytes: ByteArray): String =
        bytes.joinToString(":") { "%02X".format(it) }

    /**
     * Evalúa el tipo de firma en base a la huella calculada y el estado de depuración.
     */
    fun clasificarFirma(huella: String, esDebug: Boolean): TipoFirmaCertificado = when {
        huella.equals(HUELLA_PRODUCCION_OFICIAL, ignoreCase = true) -> TipoFirmaCertificado.OFICIAL_RELEASE
        esDebug -> TipoFirmaCertificado.DEBUG_DESARROLLO
        huella.isBlank() || huella == "NO DISPONIBLE" -> TipoFirmaCertificado.DESCONOCIDA
        else -> TipoFirmaCertificado.MODIFICADA_O_NO_OFICIAL
    }

    /**
     * Mensaje explicativo para el usuario sobre el estado de la firma.
     */
    fun descripcionFirma(tipo: TipoFirmaCertificado): String = when (tipo) {
        TipoFirmaCertificado.OFICIAL_RELEASE -> "Firma oficial de release (producción)"
        TipoFirmaCertificado.DEBUG_DESARROLLO -> "Firma de desarrollo / Debug – no para uso en producción"
        TipoFirmaCertificado.MODIFICADA_O_NO_OFICIAL -> "Firma no oficial / modificada"
        TipoFirmaCertificado.DESCONOCIDA -> "Firma no verificable"
    }

    /**
     * Obtiene en tiempo de ejecución la información de la firma del APK instalado.
     */
    fun obtenerInfoHuella(context: Context): InfoHuella {
        val certBytes: ByteArray? = runCatching {
            val pm = context.packageManager
            val pkg = context.packageName
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = info.signingInfo
                if (signingInfo != null) {
                    if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners.firstOrNull()?.toByteArray()
                    } else {
                        signingInfo.signingCertificateHistory?.firstOrNull()?.toByteArray()
                    }
                } else null
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures?.firstOrNull()?.toByteArray()
            }
        }.getOrNull()

        if (certBytes == null || certBytes.isEmpty()) {
            return InfoHuella(
                huellaSha256 = "NO DISPONIBLE",
                tipoFirma = TipoFirmaCertificado.DESCONOCIDA,
                detalle = descripcionFirma(TipoFirmaCertificado.DESCONOCIDA),
            )
        }

        val sha256 = calcularSha256(certBytes)
        val huella = formatearHuella(sha256)
        val esDebug = BuildConfig.DEBUG || ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0)
        val tipo = clasificarFirma(huella, esDebug)

        return InfoHuella(
            huellaSha256 = huella,
            tipoFirma = tipo,
            detalle = descripcionFirma(tipo),
        )
    }
}
