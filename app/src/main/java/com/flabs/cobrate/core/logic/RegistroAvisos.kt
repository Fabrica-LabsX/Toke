// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.logic

import java.util.Collections

/**
 * Registro en memoria para evitar notificaciones duplicadas entre Realtime y FCM Push (CAPA 53).
 * Mantiene un conjunto de operaciones en curso y hasta [MAX_CAPACIDAD] IDs completados.
 */
object RegistroAvisos {
    private const val MAX_CAPACIDAD = 200
    private val avisados = Collections.synchronizedList(mutableListOf<String>())
    private val enCurso = Collections.synchronizedSet(mutableSetOf<String>())

    /**
     * Intenta reservar [id] para procesarlo sin duplicar trabajo concurrente.
     * Devuelve false si ya está completado o en curso; true si se reservó.
     */
    fun intentarIniciar(id: String): Boolean {
        synchronized(avisados) {
            if (avisados.contains(id) || enCurso.contains(id)) {
                return false
            }
            enCurso.add(id)
            return true
        }
    }

    /** Marca [id] como completado definitivamente tras publicar el aviso con éxito. */
    fun marcarCompletado(id: String) {
        synchronized(avisados) {
            enCurso.remove(id)
            if (!avisados.contains(id)) {
                if (avisados.size >= MAX_CAPACIDAD) {
                    avisados.removeAt(0)
                }
                avisados.add(id)
            }
        }
    }

    /** Libera [id] de enCurso tras un fallo recuperable para permitir un reintento posterior. */
    fun liberarEnCurso(id: String) {
        synchronized(avisados) {
            enCurso.remove(id)
        }
    }

    fun yaCompletado(id: String): Boolean = synchronized(avisados) { avisados.contains(id) }

    fun estaEnCurso(id: String): Boolean = synchronized(avisados) { enCurso.contains(id) }

    /** Devuelve true si la operación ya fue avisada anteriormente. Si no, la registra y devuelve false. */
    fun yaNotificadoOAgregar(id: String): Boolean {
        synchronized(avisados) {
            if (avisados.contains(id)) {
                return true
            }
            if (avisados.size >= MAX_CAPACIDAD) {
                avisados.removeAt(0)
            }
            avisados.add(id)
            return false
        }
    }

    /** Limpia el registro (para pruebas). */
    fun limpiar() {
        synchronized(avisados) {
            avisados.clear()
            enCurso.clear()
        }
    }
}
