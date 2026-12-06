// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.mantenimiento

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flabs.cobrate.R
import com.flabs.cobrate.ui.theme.PlusJakartaSans
import com.flabs.cobrate.ui.theme.tokePaleta

private fun estiloDialogo(peso: FontWeight, tam: Int) =
    TextStyle(fontFamily = PlusJakartaSans, fontWeight = peso, fontSize = tam.sp)

/**
 * Diálogo descartable de aviso previo de mantenimiento.
 * No bloquea la app ni el flujo de cobros; se cierra automáticamente si inicia el mantenimiento.
 */
@Composable
fun AvisoMantenimientoDialogo(
    estado: EstadoServicio,
    onEntendido: () -> Unit,
) {
    val paleta = tokePaleta()
    val titulo = estado.titulo?.trim()?.takeIf { it.isNotEmpty() }
    val mensaje = estado.mensaje?.trim()?.takeIf { it.isNotEmpty() }
    val inicioLima = remember(estado.inicioProgramado) {
        MantenimientoLogica.formatoHoraLima12h(estado.inicioProgramado)
    }
    val finLima = remember(estado.finEstimado) {
        MantenimientoLogica.formatoHoraLima12h(estado.finEstimado)
    }

    AlertDialog(
        onDismissRequest = onEntendido,
        containerColor = paleta.tarjeta,
        titleContentColor = paleta.textoPrincipal,
        textContentColor = paleta.textoSecundario,
        title = if (titulo != null) {
            {
                Text(
                    text = titulo,
                    style = estiloDialogo(FontWeight.ExtraBold, 18),
                    color = paleta.textoPrincipal,
                )
            }
        } else null,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mensaje != null) {
                    Text(
                        text = mensaje,
                        style = estiloDialogo(FontWeight.Medium, 14),
                        color = paleta.textoSecundario,
                    )
                }
                if (inicioLima != null) {
                    Text(
                        text = stringResource(R.string.mantenimiento_dialogo_inicio, inicioLima),
                        style = estiloDialogo(FontWeight.Bold, 13),
                        color = paleta.textoPrincipal,
                    )
                }
                if (finLima != null) {
                    Text(
                        text = stringResource(R.string.mantenimiento_dialogo_fin, finLima),
                        style = estiloDialogo(FontWeight.Bold, 13),
                        color = paleta.textoPrincipal,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onEntendido) {
                Text(
                    text = stringResource(R.string.mantenimiento_dialogo_entendido),
                    style = estiloDialogo(FontWeight.Bold, 14),
                    color = paleta.verde,
                )
            }
        },
    )
}
