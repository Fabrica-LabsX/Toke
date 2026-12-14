// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import com.flabs.cobrate.core.model.ConfiguracionDeVoz
import com.flabs.cobrate.core.model.ModoVoz
import java.util.Locale

/**
 * Construye la frase de voz que se anuncia al confirmarse un pago.
 *
 * Función pura: no depende de Android ni de estado global.
 *
 * Dos modos:
 * - CAUTELOSO: "Pago confirmado." No menciona billetera, quién pagó ni monto.
 * - BASICO: dicta el pagador, monto y negocio. Si no se conoce el pagador, usa una frase impersonal.
 */
object VoicePhraseBuilder {

    /**
     * @param config configuración de voz vigente.
     * @param monto monto del pago en soles.
     * @param cliente quién pagó, si se sabe (el modelo de operaciones todavía no lo guarda).
     * @param billetera billetera o banco por el que llegó el pago, si se sabe.
     * @param negocio nombre del negocio que recibió el pago.
     */
    fun construirFrase(
        config: ConfiguracionDeVoz,
        monto: Double,
        cliente: String? = null,
        billetera: String? = null,
        negocio: String? = null,
    ): String = when (config.modo) {
        ModoVoz.CAUTELOSO -> "Pago confirmado."
        ModoVoz.BASICO -> {
            val quien = cliente?.takeIf { it.isNotBlank() }?.trim()
            val verbo = if (billetera.equals("Yape", ignoreCase = true)) "yapeado" else "pagado"
            val inicio = quien?.let { "$it te ha $verbo" } ?: "Te han $verbo"
            val nombreNegocio = negocio?.takeIf { it.isNotBlank() }?.trim() ?: "tu negocio"
            "$inicio ${formatearMonto(monto)} soles, $nombreNegocio"
        }
    }

    /** 25.0 -> "25", 25.5 -> "25.5", 25.55 -> "25.55". */
    private fun formatearMonto(monto: Double): String {
        val redondeado = Math.round(monto * 100.0) / 100.0
        return if (redondeado == redondeado.toLong().toDouble()) {
            redondeado.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", redondeado)
                .trimEnd('0')
                .trimEnd('.')
        }
    }
}
