// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.flabs.cobrate.R

/** Confirmación para cerrar la sesión. */
@Composable
fun ConfirmarCierreSesionDialog(
    recibiendoCobros: Boolean = false,
    onConfirmar: () -> Unit,
    onCancelar: () -> Unit
) {
    DialogoToke(
        titulo = stringResource(R.string.dialogo_cerrar_titulo),
        texto = if (recibiendoCobros) {
            stringResource(R.string.dialogo_cerrar_texto)
        } else {
            "¿Estás seguro?"
        },
        textoConfirmar = stringResource(R.string.dialogo_cerrar_confirmar),
        textoCancelar = stringResource(R.string.dialogo_cancelar),
        destructivo = true,
        onConfirmar = onConfirmar,
        onCancelar = onCancelar,
    )
}
