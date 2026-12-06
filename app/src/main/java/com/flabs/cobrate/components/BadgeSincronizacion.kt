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
import com.flabs.cobrate.features.permisos.EstadoServicio
import com.flabs.cobrate.ui.theme.TokeMedidas
import com.flabs.cobrate.ui.theme.tokePaleta

/**
 * Badge del estado del servicio de TOKE, junto al de conexión (mismo tamaño y forma):
 *  - [EstadoServicio.OPERATIVO]: verde;
 *  - [EstadoServicio.PARCIAL]: amarillo/ámbar;
 *  - [EstadoServicio.DESACTIVADO]: rojo.
 * Al tocarlo se abre la pantalla de permisos ([onClick]).
 */
@Composable
fun BadgeSincronizacion(
    estado: EstadoServicio,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    soloTrabajador: Boolean = false,
) {
    val paleta = tokePaleta()
    val estadoVisual = if (soloTrabajador && estado == EstadoServicio.DESACTIVADO) {
        EstadoServicio.PARCIAL
    } else {
        estado
    }
    val fondo = when (estadoVisual) {
        EstadoServicio.OPERATIVO -> paleta.verde
        EstadoServicio.PARCIAL -> paleta.ambar
        EstadoServicio.DESACTIVADO -> paleta.rojo
    }
    val borde = when (estadoVisual) {
        EstadoServicio.OPERATIVO -> paleta.verde
        EstadoServicio.PARCIAL -> paleta.ambar
        EstadoServicio.DESACTIVADO -> paleta.rojo
    }
    val tint = when (estadoVisual) {
        EstadoServicio.OPERATIVO -> paleta.verdeTexto
        EstadoServicio.PARCIAL -> paleta.ambarTexto
        EstadoServicio.DESACTIVADO -> Color.White
    }
    val descripcion = when (estadoVisual) {
        EstadoServicio.OPERATIVO -> "Servicio activo. Ver permisos"
        EstadoServicio.PARCIAL -> "Servicio parcial. Ver permisos"
        EstadoServicio.DESACTIVADO -> "Servicio desactivado. Ver permisos"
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
                painter = painterResource(id = TokeIcons.Sincronizar),
                contentDescription = descripcion,
                tint = tint,
                modifier = Modifier.size(TokeMedidas.BadgeIcono),
            )
        }
    }
}
