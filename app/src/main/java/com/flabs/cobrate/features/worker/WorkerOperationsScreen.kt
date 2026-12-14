// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.worker

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.features.operaciones.OperacionesScreen

internal fun operacionesVisiblesParaTrabajador(
    operaciones: List<Operacion>,
    identidad: String?,
    esRelacionActiva: Boolean,
    asignacionHabilitada: Boolean,
): List<Operacion> = if (!esRelacionActiva) emptyList() else operaciones.filter {
    it.historica ||
        it.trabajadorAsignadoId == identidad ||
        it.estado == EstadoOperacion.SIN_ASIGNAR ||
        it.estado == EstadoOperacion.CONFIRMADA ||
        !asignacionHabilitada
}

/**
 * Pantalla de Operaciones para Trabajador conforme a Ronda 9.
 */
@Composable
fun WorkerOperationsScreen(
    workerViewModel: WorkerViewModel,
    onEncontrarPedido: () -> Unit,
    onCerrarSesion: () -> Unit
) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        workerViewModel.notificarReanudacionMirror()
    }

    val operaciones by workerViewModel.operaciones.collectAsState()
    val identidad by workerViewModel.identidadTrabajador.collectAsState()
    val esRelacionActiva by workerViewModel.esRelacionActiva.collectAsState()
    val sesionActual by com.flabs.cobrate.core.data.CuentaStore.sesionActual.collectAsState()
    val cuentas by com.flabs.cobrate.core.data.CuentaStore.cuentas.collectAsState()
    val resolverNombreAutor = remember(sesionActual, cuentas) {
        { op: com.flabs.cobrate.core.model.Operacion ->
            com.flabs.cobrate.features.operaciones.ResolverAutorCobro.nombreParaOperacion(
                operacion = op,
                sesionActual = sesionActual,
                trabajadoresReales = emptyList(),
                cuentas = cuentas,
            )
        }
    }
    val asignacionHabilitada = com.flabs.cobrate.features.operaciones.rememberAsignacionHabilitada()

    val operacionesVisibles = remember(operaciones, identidad, esRelacionActiva, asignacionHabilitada) {
        operacionesVisiblesParaTrabajador(operaciones, identidad, esRelacionActiva, asignacionHabilitada)
    }
    var operacionAConfirmar by remember { mutableStateOf<com.flabs.cobrate.core.model.Operacion?>(null) }

    OperacionesScreen(
        operaciones = operacionesVisibles,
        nombreAutorOperacion = resolverNombreAutor,
        onReclamarOperacion = { id ->
            operacionAConfirmar = operacionesVisibles.find { it.id == id }
        }
    )

    operacionAConfirmar?.let { op ->
        com.flabs.cobrate.components.ConfirmarReclamoCobroDialog(
            operacion = op,
            onAceptar = {
                workerViewModel.reclamarOperacion(op.id)
                operacionAConfirmar = null
            },
            onRechazar = { operacionAConfirmar = null },
        )
    }
}
