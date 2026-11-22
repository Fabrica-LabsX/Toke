// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.cobros
import com.flabs.cobrate.ui.theme.TokeRojo
import com.flabs.cobrate.ui.theme.TokeAmbarTexto

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flabs.cobrate.components.IconoMetodoPago
import com.flabs.cobrate.components.TokeIcons
import com.flabs.cobrate.core.model.TipoMetodoCobro
import com.flabs.cobrate.ui.theme.PlusJakartaSans
import com.flabs.cobrate.ui.theme.TokePaleta

/**
 * Piezas visuales de la ventana "Vincular un método de cobro": una fila por billetera o banco,
 * el aviso de Plin y los campos de datos. Todo con colores sólidos.
 */

/**
 * Pill amarilla/ámbar sólida para indicar métodos en estado "Próximamente".
 * Fondo ámbar sólido de TokePaleta, texto con contraste accesible y esquinas redondeadas.
 * Sin gradientes, transparencias ni glassmorphism.
 */
@Composable
fun PillProximamente(
    paleta: TokePaleta,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(9999.dp),
        color = paleta.ambar,
        modifier = modifier,
    ) {
        Text(
            text = "Próximamente",
            style = TextStyle(
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.2.sp,
            ),
            color = paleta.ambarTexto,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            maxLines = 1,
        )
    }
}

/**
 * Fila de una billetera o banco. Si [proximamente] o [yaExiste], queda deshabilitada,
 * no se puede tocar y muestra el indicador correspondiente.
 */
@Composable
fun OpcionMetodoFila(
    paleta: TokePaleta,
    tipo: TipoMetodoCobro,
    subtitulo: String?,
    habilitada: Boolean,
    yaExiste: Boolean,
    proximamente: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = habilitada,
        shape = RoundedCornerShape(18.dp),
        color = if (habilitada) paleta.tarjeta else paleta.tileFondo, // sin transparencia: el deshabilitado es un color sólido
        border = BorderStroke(1.dp, paleta.borde),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconoMetodoPago(tipo = tipo, tamano = 44.dp)
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = MetodosCobroLogica.nombreLegible(tipo),
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp,
                        ),
                        color = if (habilitada) paleta.textoPrincipal else paleta.textoSecundario,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (proximamente) {
                        PillProximamente(paleta = paleta)
                    } else if (yaExiste) {
                        Text(
                            text = " (Ya existe)",
                            style = TextStyle(
                                fontFamily = PlusJakartaSans,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                            ),
                            color = paleta.textoSecundario,
                            maxLines = 1,
                        )
                    }
                }
                if (subtitulo != null && !yaExiste && !proximamente) {
                    Text(
                        text = subtitulo,
                        style = TextStyle(
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp,
                        ),
                        color = paleta.textoSecundario,
                    )
                }
            }
            if (habilitada) {
                Icon(
                    painter = painterResource(id = TokeIcons.ChevronDerecha),
                    contentDescription = null,
                    tint = paleta.textoSecundario,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** Título de un grupo de opciones ("BANCOS", "BILLETERAS", ...). */
@Composable
fun TituloGrupo(paleta: TokePaleta, texto: String) {
    Text(
        text = texto.uppercase(),
        style = TextStyle(
            fontFamily = PlusJakartaSans,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            letterSpacing = 0.8.sp,
        ),
        color = paleta.textoSecundario,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
    )
}

/** Aviso previo de Plin: con qué billeteras y bancos trabaja. */
@Composable
fun AvisoPlin(paleta: TokePaleta) {
    val ambar = TokeAmbarTexto
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = paleta.ambarFondo,
        border = BorderStroke(1.dp, paleta.ambarBorde),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Icon(
                painter = painterResource(id = TokeIcons.Advertencia),
                contentDescription = null,
                tint = ambar,
                modifier = Modifier.size(24.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Plin trabaja con estas billeteras y bancos",
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                    ),
                    color = paleta.textoPrincipal,
                )
                Text(
                    text = "Elige en cuál recibes tus pagos Plin. Cada billetera o banco se puede vincular una sola vez.",
                    style = TextStyle(
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                    ),
                    color = paleta.textoSecundario,
                )
            }
        }
    }
}

/** Campo de texto con etiqueta clara arriba y una ayuda corta debajo. */
@Composable
fun CampoNuevoMetodo(
    paleta: TokePaleta,
    etiqueta: String,
    ayuda: String,
    valor: String,
    placeholder: String,
    teclado: KeyboardType,
    onCambia: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = etiqueta,
            style = TextStyle(
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
            ),
            color = paleta.textoPrincipal,
        )
        OutlinedTextField(
            value = valor,
            onValueChange = onCambia,
            placeholder = {
                Text(
                    text = placeholder,
                    style = TextStyle(fontFamily = PlusJakartaSans, fontSize = 16.sp),
                    color = paleta.textoSecundario,
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = teclado),
            shape = RoundedCornerShape(16.dp),
            textStyle = TextStyle(
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = paleta.textoPrincipal,
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = paleta.activo,
                unfocusedBorderColor = paleta.bordeControl,
                focusedContainerColor = paleta.tarjeta,
                unfocusedContainerColor = paleta.tarjeta,
                cursorColor = paleta.activo,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = ayuda,
            style = TextStyle(
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
            ),
            color = paleta.textoSecundario,
        )
    }
}
