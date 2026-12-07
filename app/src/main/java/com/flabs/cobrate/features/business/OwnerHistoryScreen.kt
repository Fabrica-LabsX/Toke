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
    var operacionAConfirmar by remember { mutableStateOf<com.flabs.cobrate.core.model.Operacion?>(null) }

    LaunchedEffect(negocioId) {
        businessViewModel.cargarMetodos()
        businessViewModel.refrescarMisCobros()
    }

    OperacionesScreen(
        operaciones = operaciones,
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
