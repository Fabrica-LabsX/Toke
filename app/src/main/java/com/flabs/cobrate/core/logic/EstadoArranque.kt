// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import com.flabs.cobrate.core.data.EstadoSincronizacionRemota

/** Decisión pura de enrutamiento inicial al arrancar o completar login (CAPA 70 P7). */
enum class DecisionArranque {
    PERMANECER_EN_ARRANQUE,
    IR_A_BIENVENIDA,
    IR_A_INICIO,
}

/** Estado de pantalla cuando todavía no hay un negocio seleccionado en Home. */
enum class EstadoHubSinNegocio {
    CARGANDO,
    ERROR_SINCRONIZACION,
    ESPERANDO_ACEPTACION,
    PAUSADO,
    RECHAZADA,
    EMPEZAR,
}

object EstadoArranque {

    fun evaluarRutaInicial(
        estaInicializandoAuth: Boolean,
        recuperandoClave: Boolean,
        sesionActiva: Boolean,
        negociosStoreListo: Boolean,
        relacionesStoreListo: Boolean,
        estadoSync: EstadoSincronizacionRemota,
        negocioActivoId: String?,
        hayNegociosElegibles: Boolean,
    ): DecisionArranque {
        if (estaInicializandoAuth) return DecisionArranque.PERMANECER_EN_ARRANQUE
        if (!sesionActiva) return DecisionArranque.IR_A_BIENVENIDA
        if (recuperandoClave) return DecisionArranque.PERMANECER_EN_ARRANQUE
        if (!negociosStoreListo || !relacionesStoreListo) return DecisionArranque.PERMANECER_EN_ARRANQUE

        if (hayNegociosElegibles) {
            return if (negocioActivoId != null) {
                DecisionArranque.IR_A_INICIO
            } else {
                DecisionArranque.PERMANECER_EN_ARRANQUE
            }
        }

        // Sin negocios elegibles todavía: distinguir "cargando" de "confirmado vacío".
        return when (estadoSync) {
            EstadoSincronizacionRemota.IDLE,
            EstadoSincronizacionRemota.SINCRONIZANDO -> DecisionArranque.PERMANECER_EN_ARRANQUE
            EstadoSincronizacionRemota.EXITO,
            EstadoSincronizacionRemota.ERROR -> DecisionArranque.IR_A_INICIO
        }
    }

    fun evaluarHubSinNegocio(
        estaCargandoGlobal: Boolean,
        negociosStoreListo: Boolean,
        relacionesStoreListo: Boolean,
        estadoSync: EstadoSincronizacionRemota,
        hayNegociosVisibles: Boolean,
        tieneRelacionSolicitada: Boolean,
        tieneRelacionPausada: Boolean,
        tieneRelacionRechazada: Boolean,
        tieneRelacionActiva: Boolean,
    ): EstadoHubSinNegocio {
        if (estaCargandoGlobal || !negociosStoreListo || !relacionesStoreListo) {
            return EstadoHubSinNegocio.CARGANDO
        }
        if (tieneRelacionActiva) {
            // Auto-selección en curso: jamás mostrar "¿Cómo deseas empezar?".
            return EstadoHubSinNegocio.CARGANDO
        }
        return when {
            tieneRelacionSolicitada -> EstadoHubSinNegocio.ESPERANDO_ACEPTACION
            tieneRelacionPausada -> EstadoHubSinNegocio.PAUSADO
            tieneRelacionRechazada -> EstadoHubSinNegocio.RECHAZADA
            hayNegociosVisibles -> EstadoHubSinNegocio.CARGANDO
            estadoSync == EstadoSincronizacionRemota.SINCRONIZANDO -> EstadoHubSinNegocio.CARGANDO
            estadoSync == EstadoSincronizacionRemota.ERROR -> EstadoHubSinNegocio.ERROR_SINCRONIZACION
            else -> EstadoHubSinNegocio.EMPEZAR
        }
    }
}
