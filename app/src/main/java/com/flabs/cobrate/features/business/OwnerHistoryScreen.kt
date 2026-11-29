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

    LaunchedEffect(negocioId) {
        businessViewModel.cargarMetodos()
        businessViewModel.refrescarMisCobros()
    }

    OperacionesScreen(
        operaciones = operaciones,
        onReclamarOperacion = { id ->
            // Asignación/reclamo de operación
        },
        onSeleccionarOperacion = onSeleccionarOperacion
    )
}
