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
        asignacionHabilitada: Boolean,
        nombreNegocio: String? = null,
    ): ContenidoNotificacion {
        val negocio = nombreNegocio?.takeIf { it.isNotBlank() } ?: "tu negocio"
        val estaAsignado = asignacionHabilitada && operacion.estado == EstadoOperacion.ASIGNADA
        val titulo = if (estaAsignado) {
            "Nuevo pago asignado - $negocio"
        } else {
            "Nuevo pago recibido - $negocio"
        }

        if (modoCauteloso) {
            return ContenidoNotificacion(
                titulo = titulo,
                texto = "Tienes un nuevo pago registrado"
            )
        }

        val pagador = operacion.pagador?.takeIf { it.isNotBlank() }
            ?: PagadorExtractor.resolverPagadorDesdeSnapshot(
                operacion.notifSnapshotTitulo,
                operacion.notifSnapshotTexto,
            )
        val verbo = if (operacion.metodoPago == TipoMetodoCobro.YAPE) "yapeado" else "pagado"
        val monto = String.format(Locale.US, "%.2f", operacion.monto)
        val texto = if (pagador != null) {
            "$pagador te ha $verbo S/ $monto - $negocio"
        } else {
            "Te han $verbo S/ $monto - $negocio"
        }

        return ContenidoNotificacion(titulo = titulo, texto = texto)
    }

    /** Contenido para alerta al Dueño; pasa el mensaje de la Alerta (CAPA 6c-3) tal cual. */
    fun notificacionAlertaDueño(mensaje: String): ContenidoNotificacion {
        return ContenidoNotificacion(titulo = "Alerta de cobro", texto = mensaje)
    }

}

/** Contenido ya construido de una notificación interna de TOKE. */
data class ContenidoNotificacion(
    val titulo: String,
    val texto: String
)
