// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.permisos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.flabs.cobrate.core.data.CuentaStore
import com.flabs.cobrate.core.data.NegocioStore
import com.flabs.cobrate.core.data.RelacionCuentaNegocioStore
import com.flabs.cobrate.core.logic.PermisoPublicarNotificaciones
import com.flabs.cobrate.core.logic.PermisosChecker
import com.flabs.cobrate.core.logic.RequisitosPermisos

/** Lo que el sistema tiene concedido en este momento. */
data class PermisosActuales(
    val accesoNotificaciones: Boolean,
    val bateriaSinRestricciones: Boolean,
    /** El sistema permite a TOKE mostrar notificaciones (permiso de Android 13+ o interruptor de Ajustes). */
    val avisos: Boolean = true,
)

/**
 * Lee los permisos reales del sistema y los vuelve a leer cada vez que la app regresa a primer
 * plano (por ejemplo, tras concederlos en Ajustes).
 */
@Composable
fun rememberPermisosActuales(): PermisosActuales {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var acceso by remember { mutableStateOf(PermisosChecker.accesoNotificacionesConcedido(context)) }
    var bateria by remember { mutableStateOf(PermisosChecker.segundoPlanoSinRestricciones(context)) }
    var avisos by remember { mutableStateOf(PermisoPublicarNotificaciones.estaConcedido(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                acceso = PermisosChecker.accesoNotificacionesConcedido(context)
                bateria = PermisosChecker.segundoPlanoSinRestricciones(context)
                avisos = PermisoPublicarNotificaciones.estaConcedido(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return PermisosActuales(accesoNotificaciones = acceso, bateriaSinRestricciones = bateria, avisos = avisos)
}

/**
 * Estado del servicio de TOKE para la cuenta actual, según el rol (qué permisos le exigen) y
 * lo que el sistema tiene concedido.
 */
@Composable
fun rememberEstadoServicio(): EstadoServicio {
    val permisos = rememberPermisosActuales()
    val sesion by CuentaStore.sesionActual.collectAsState()
    val negocioActivoId by NegocioStore.negocioActivoId.collectAsState()
    val negocios by NegocioStore.negocios.collectAsState()
    val relaciones by RelacionCuentaNegocioStore.relaciones.collectAsState()
    val cuentaId = sesion?.id

    val requisitos = remember(cuentaId, negocioActivoId, negocios, relaciones) {
        RequisitosPermisos.paraNegocioActivo(cuentaId ?: "", negocioActivoId, negocios, relaciones)
    }
    return EvaluadorServicio.evaluar(
        requiereAcceso = EvaluadorServicio.requiereAccesoNotificaciones(requisitos),
        accesoConcedido = permisos.accesoNotificaciones,
        requiereBateria = EvaluadorServicio.requiereBateria(requisitos),
        bateriaSinRestricciones = permisos.bateriaSinRestricciones,
        requiereAvisos = EvaluadorServicio.requiereAvisos(requisitos),
        avisosConcedido = permisos.avisos,
    )
}
