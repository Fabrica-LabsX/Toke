// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

/**
 * Quién recibe el aviso de "pago confirmado" (notificación y voz): el trabajador o colaborador.
 * El dueño no: él solo recibe los avisos de "esperando red" y "cobro no enviado".
 */
/** Acción que corresponde al receptor tras detectar o recibir un cobro. */
enum class AccionAvisoCobro {
    OMITIR,
    NOTIFICACION_Y_VOZ_COLABORADOR,
    SOLO_VOZ_DUENO,
}

object DestinatarioAviso {
    /** Solo el trabajador/colaborador recibe notificación de Android por pago confirmado. */
    fun avisaPagoConfirmado(esDuenoDelNegocio: Boolean): Boolean = !esDuenoDelNegocio

    /**
     * Decide si publicar notificación + voz (colaborador), dictar solo voz en el celular del dueño
     * que detectó el pago con "Escuchar mis cobros" encendido, o no avisar.
     */
    fun decidirAviso(
        esDuenoDelNegocio: Boolean,
        escucharMisCobrosDueno: Boolean = false,
        detectadoEnEsteDispositivo: Boolean = false,
    ): AccionAvisoCobro = when {
        !esDuenoDelNegocio -> AccionAvisoCobro.NOTIFICACION_Y_VOZ_COLABORADOR
        detectadoEnEsteDispositivo && escucharMisCobrosDueno -> AccionAvisoCobro.SOLO_VOZ_DUENO
        else -> AccionAvisoCobro.OMITIR
    }
}
