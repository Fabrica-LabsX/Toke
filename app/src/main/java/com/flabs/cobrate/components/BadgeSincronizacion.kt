// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.flabs.cobrate.ui.theme.TokeMedidas
import com.flabs.cobrate.ui.theme.tokePaleta

/**
 * Badge del estado del servicio de TOKE, junto al de conexión (mismo tamaño y forma):
 *  - [operativo]: fondo verde con el icono de sincronización (sin check);
 *  - si no: fondo rojo suave con el icono de sincronización en rojo, sin check.
 * Al tocarlo se abre la pantalla de permisos ([onClick]).
 */
@Composable
fun BadgeSincronizacion(
    operativo: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paleta = tokePaleta()
    val fondo = when {
        operativo -> paleta.verdeVivo
        else -> paleta.rojo // rojo sólido, igual de firme que el verde del servicio activo
    }
    val borde = when {
        operativo -> paleta.verdeVivoBorde
        else -> paleta.rojo
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(TokeMedidas.BadgeRadio),
        color = fondo,
        border = BorderStroke(1.dp, borde),
        modifier = modifier.size(TokeMedidas.BadgeTamano),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(id = TokeIcons.Sincronizar), // solo el icono de sincronización, sin check
                contentDescription = if (operativo) {
                    "Servicio activo. Ver permisos"
                } else {
                    "Servicio con problemas. Ver permisos"
                },
                tint = if (operativo) Color.Black else Color.White,
                modifier = Modifier.size(TokeMedidas.BadgeIcono),
            )
        }
    }
}
