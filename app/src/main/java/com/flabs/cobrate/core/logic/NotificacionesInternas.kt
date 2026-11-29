// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.TipoMetodoCobro
import java.util.Locale

/**
 * Constructores de contenido de notificaciones internas de TOKE (CAPA 13 + CAPA 66 P3).
 *
 * Funciones PURAS: arman título y cuerpo respetando el snapshot original de Yape/Plin y la privacidad
 * (ModoVoz.CAUTELOSO o plan sin voz básica ocultan pagador y monto).
 */
object NotificacionesInternas {

    fun notificacionCobro(
        operacion: Operacion,
        modoCauteloso: Boolean,
        asignacionHabilitada: Boolean
    ): ContenidoNotificacion {
        val billetera = nombreBilletera(operacion.metodoPago)
        if (modoCauteloso) {
            val titulo = when {
                asignacionHabilitada && operacion.estado == EstadoOperacion.ASIGNADA -> "Nuevo pago asignado"
                asignacionHabilitada -> "Nuevo cobro por asignar"
                else -> "Nuevo pago recibido"
            }
            return ContenidoNotificacion(
                titulo = titulo,
                texto = "Tienes un nuevo pago registrado"
            )
        }

        val tituloOriginal = operacion.notifSnapshotTitulo?.takeIf { it.isNotBlank() }
        val textoOriginal = operacion.notifSnapshotTexto?.takeIf { it.isNotBlank() }
        val titulo = if (asignacionHabilitada && operacion.estado == EstadoOperacion.ASIGNADA) {
            "Nuevo pago asignado"
        } else {
            tituloOriginal ?: billetera ?: "Nuevo pago recibido"
        }

        val texto = textoOriginal ?: run {
            val montoFmt = String.format(Locale.US, "%.2f", operacion.monto)
            val quien = operacion.pagador?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
            "${billetera ?: "Cobro"}$quien: S/ $montoFmt"
        }

        return ContenidoNotificacion(titulo = titulo, texto = texto)
    }

    /** Contenido para alerta al Dueño; pasa el mensaje de la Alerta (CAPA 6c-3) tal cual. */
    fun notificacionAlertaDueño(mensaje: String): ContenidoNotificacion {
        return ContenidoNotificacion(titulo = "Alerta de cobro", texto = mensaje)
    }

    private fun nombreBilletera(metodo: TipoMetodoCobro?): String? =
        metodo?.name?.lowercase()?.replaceFirstChar { it.uppercase() }
}

/** Contenido ya construido de una notificación interna de TOKE. */
data class ContenidoNotificacion(
    val titulo: String,
    val texto: String
)
