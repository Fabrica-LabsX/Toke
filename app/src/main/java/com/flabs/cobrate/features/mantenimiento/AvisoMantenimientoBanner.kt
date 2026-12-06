// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.mantenimiento

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flabs.cobrate.R
import com.flabs.cobrate.ui.theme.PlusJakartaSans
import com.flabs.cobrate.ui.theme.TokeMedidas
import com.flabs.cobrate.ui.theme.tokePaleta
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private fun estiloBanner(peso: FontWeight, tam: Int) =
    TextStyle(fontFamily = PlusJakartaSans, fontWeight = peso, fontSize = tam.sp)

/**
 * Banner superior discreto para avisos de mantenimiento programado.
 */
@Composable
fun AvisoMantenimientoBanner(
    estado: EstadoServicio,
    desfaseRelojMs: Long,
    onCerrar: () -> Unit,
) {
    val paleta = tokePaleta()
    val titulo = estado.titulo?.trim()?.takeIf { it.isNotEmpty() }
    val mensaje = estado.mensaje?.trim()?.takeIf { it.isNotEmpty() }

    var ahoraLocalMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(estado.inicioProgramado, desfaseRelojMs) {
        while (isActive) {
            ahoraLocalMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val segundos = MantenimientoLogica.segundosRestantes(
        objetivoIso = estado.inicioProgramado,
        ahoraLocalMs = ahoraLocalMs,
        desfaseRelojMs = desfaseRelojMs,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(paleta.fondo)
            .statusBarsPadding()
            .padding(horizontal = TokeMedidas.MargenLateral, vertical = 8.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = paleta.ambar,
            border = BorderStroke(1.dp, paleta.ambar),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (titulo != null) {
                        Text(
                            text = titulo,
                            style = estiloBanner(FontWeight.Bold, 14),
                            color = paleta.ambarTexto,
                        )
                    }
                    if (mensaje != null) {
                        Text(
                            text = mensaje,
                            style = estiloBanner(FontWeight.Medium, 13),
                            color = paleta.ambarTexto.copy(alpha = 0.85f),
                        )
                    }
                    if (segundos != null) {
                        Text(
                            text = stringResource(
                                R.string.mantenimiento_aviso_inicia_en,
                                MantenimientoLogica.formatoCuentaRegresiva(segundos),
                            ),
                            style = estiloBanner(FontWeight.Bold, 12),
                            color = paleta.ambarTexto,
                        )
                    }
                }
                IconButton(
                    onClick = onCerrar,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.mantenimiento_aviso_cerrar),
                        tint = paleta.ambarTexto,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
