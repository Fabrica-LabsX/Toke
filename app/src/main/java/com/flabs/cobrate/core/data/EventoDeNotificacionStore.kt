// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * PRI-6: TOKE ya no guarda el texto original de las notificaciones. Solo se conservan los campos
 * normalizados de la operación (monto, billetera, hora, pagador). Este objeto únicamente borra,
 * una vez por arranque, las copias que dejaron versiones anteriores en el celular.
 */
object EventoDeNotificacionStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var iniciado = false

    fun init(context: Context) {
        if (iniciado) return
        iniciado = true
        val appContext = context.applicationContext
        scope.launch {
            runCatching {
                EventoDeNotificacionLocalStore(appContext).borrarTodo()
            }
        }
    }
}
