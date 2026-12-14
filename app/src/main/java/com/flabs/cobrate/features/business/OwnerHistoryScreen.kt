// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.business

import androidx.compose.runtime.*
import com.flabs.cobrate.features.operaciones.OperacionesScreen

/**
 * Historial del dueño: pantalla de Operaciones unificada conforme a la Ronda 9 de Figma.
 */
@Composable
fun OwnerHistoryScreen(
    businessViewModel: BusinessViewModel,
    onRefrescarTab: (() -> Unit)? = null,
    onSeleccionarOperacion: ((String) -> Unit)? = null,
) {
    val operaciones by businessViewModel.operaciones.collectAsState()
    val negocioId by businessViewModel.negocioActualId.collectAsState()
    val sesionActual by com.flabs.cobrate.core.data.CuentaStore.sesionActual.collectAsState()
    val trabajadoresReales by businessViewModel.trabajadoresReales.collectAsState()
    val equipoVisible by businessViewModel.equipoVisible.collectAsState()
    val cuentas by com.flabs.cobrate.core.data.CuentaStore.cuentas.collectAsState()
    val resolverNombreAutor = remember(sesionActual, trabajadoresReales, equipoVisible, cuentas) {
        { op: com.flabs.cobrate.core.model.Operacion ->
            com.flabs.cobrate.features.operaciones.ResolverAutorCobro.nombreParaOperacion(
                operacion = op,
                sesionActual = sesionActual,
                trabajadoresReales = trabajadoresReales,
                equipoVisible = equipoVisible,
                cuentas = cuentas,
            )
        }
    }
    var operacionAConfirmar by remember { mutableStateOf<com.flabs.cobrate.core.model.Operacion?>(null) }

    LaunchedEffect(negocioId) {
        businessViewModel.cargarMetodos()
        businessViewModel.refrescarMisCobros()
    }

    OperacionesScreen(
        operaciones = operaciones,
        nombreAutorOperacion = resolverNombreAutor,
        onReclamarOperacion = { id ->
            operacionAConfirmar = operaciones.find { it.id == id }
        },
        onSeleccionarOperacion = onSeleccionarOperacion
    )

    operacionAConfirmar?.let { op ->
        com.flabs.cobrate.components.ConfirmarReclamoCobroDialog(
            operacion = op,
            onAceptar = {
                businessViewModel.reclamarOperacion(op.id)
                operacionAConfirmar = null
            },
            onRechazar = { operacionAConfirmar = null },
        )
    }
}
