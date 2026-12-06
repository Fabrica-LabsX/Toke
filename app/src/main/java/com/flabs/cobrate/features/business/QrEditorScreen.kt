// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.business

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.flabs.cobrate.R
import com.flabs.cobrate.core.logic.LogSeguro
import com.flabs.cobrate.ui.theme.TokeMedidas
import com.flabs.cobrate.ui.theme.tokePaleta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private enum class ModoGestoRecorte {
    NINGUNO,
    MOVER_CUADRO,
    ESQUINA_SUP_IZQ,
    ESQUINA_SUP_DER,
    ESQUINA_INF_IZQ,
    ESQUINA_INF_DER,
    MOVER_FOTO,
}

/**
 * Pantalla completa de edición manual de QR:
 * - La foto inicia encuadrada a pantalla completa con zoom suave (1x a 5x).
 * - El usuario puede mover el recuadro verde o arrastrar sus esquinas para ajustarlo al QR.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrEditorScreen(
    imageUri: Uri,
    onCancel: () -> Unit,
    onConfirmCrop: (ByteArray) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val paleta = tokePaleta()
    val density = LocalDensity.current

    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var estaCargandoBitmap by remember { mutableStateOf(true) }

    LaunchedEffect(imageUri) {
        withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openInputStream(imageUri)?.use { inputStream ->
                    sourceBitmap = BitmapFactory.decodeStream(inputStream)
                }
            } catch (e: Exception) {
                LogSeguro.e("QrEditorScreen", "Error decodificando imagen", e)
            } finally {
                estaCargandoBitmap = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajustar QR", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        },
        containerColor = Color.Black
    ) { innerPadding ->
        if (estaCargandoBitmap || sourceBitmap == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("Preparando lienzo...", color = Color.White)
            }
            return@Scaffold
        }

        val bitmap = sourceBitmap!!

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Color.Black)
        ) {
            var zoom by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            var boxLeft by remember { mutableFloatStateOf(0f) }
            var boxTop by remember { mutableFloatStateOf(0f) }
            var boxSize by remember { mutableFloatStateOf(0f) }
            var baseScale by remember { mutableFloatStateOf(1f) }
            var canvasSize by remember { mutableStateOf(Size.Zero) }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val viewWidth = constraints.maxWidth.toFloat()
                val viewHeight = constraints.maxHeight.toFloat()
                val minBoxPx = with(density) { 96.dp.toPx() }
                val handleHitPx = with(density) { 32.dp.toPx() }
                val handleVisualPx = with(density) { 10.dp.toPx() }

                LaunchedEffect(bitmap, viewWidth, viewHeight) {
                    if (viewWidth > 0f && viewHeight > 0f) {
                        canvasSize = Size(viewWidth, viewHeight)
                        val fitScale = min(viewWidth / bitmap.width.toFloat(), viewHeight / bitmap.height.toFloat()) * 0.92f
                        baseScale = fitScale.coerceAtLeast(0.05f)
                        zoom = 1f
                        offset = Offset(
                            x = (viewWidth - bitmap.width * baseScale) / 2f,
                            y = (viewHeight - bitmap.height * baseScale) / 2f
                        )
                        val initialBox = (min(viewWidth, viewHeight) * 0.62f).coerceAtLeast(minBoxPx)
                        boxSize = initialBox
                        boxLeft = (viewWidth - initialBox) / 2f
                        boxTop = (viewHeight - initialBox) / 2f
                    }
                }

                val currentScale = baseScale * zoom

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(viewWidth, viewHeight, baseScale) {
                            awaitEachGesture {
                                val firstDown = awaitFirstDown(requireUnconsumed = false)
                                val p = firstDown.position
                                val right = boxLeft + boxSize
                                val bottom = boxTop + boxSize

                                var modo = when {
                                    hypot(p.x - boxLeft, p.y - boxTop) <= handleHitPx -> ModoGestoRecorte.ESQUINA_SUP_IZQ
                                    hypot(p.x - right, p.y - boxTop) <= handleHitPx -> ModoGestoRecorte.ESQUINA_SUP_DER
                                    hypot(p.x - boxLeft, p.y - bottom) <= handleHitPx -> ModoGestoRecorte.ESQUINA_INF_IZQ
                                    hypot(p.x - right, p.y - bottom) <= handleHitPx -> ModoGestoRecorte.ESQUINA_INF_DER
                                    p.x in boxLeft..right && p.y in boxTop..bottom -> ModoGestoRecorte.MOVER_CUADRO
                                    else -> ModoGestoRecorte.MOVER_FOTO
                                }

                                do {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2) {
                                        modo = ModoGestoRecorte.MOVER_FOTO
                                    }

                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()

                                    if (modo == ModoGestoRecorte.MOVER_FOTO) {
                                        val oldZoom = zoom
                                        val newZoom = (zoom * zoomChange).coerceIn(1f, 5f)
                                        val factor = if (oldZoom != 0f) newZoom / oldZoom else 1f
                                        val centroid = Offset(
                                            x = event.changes.map { it.position.x }.average().toFloat(),
                                            y = event.changes.map { it.position.y }.average().toFloat(),
                                        )
                                        zoom = newZoom
                                        offset = (offset - centroid) * factor + centroid + panChange
                                    } else if (pressedCount == 1) {
                                        val maxBox = min(viewWidth, viewHeight).coerceAtLeast(minBoxPx)
                                        when (modo) {
                                            ModoGestoRecorte.MOVER_CUADRO -> {
                                                boxLeft = (boxLeft + panChange.x).coerceIn(0f, max(0f, viewWidth - boxSize))
                                                boxTop = (boxTop + panChange.y).coerceIn(0f, max(0f, viewHeight - boxSize))
                                            }
                                            ModoGestoRecorte.ESQUINA_SUP_IZQ -> {
                                                val anchorX = boxLeft + boxSize
                                                val anchorY = boxTop + boxSize
                                                val delta = max(panChange.x, panChange.y)
                                                val maxAllowed = min(anchorX, anchorY).coerceAtMost(maxBox)
                                                val newSize = (boxSize - delta).coerceIn(minBoxPx, maxAllowed.coerceAtLeast(minBoxPx))
                                                boxSize = newSize
                                                boxLeft = anchorX - newSize
                                                boxTop = anchorY - newSize
                                            }
                                            ModoGestoRecorte.ESQUINA_SUP_DER -> {
                                                val anchorX = boxLeft
                                                val anchorY = boxTop + boxSize
                                                val delta = max(-panChange.x, panChange.y)
                                                val maxAllowed = min(viewWidth - anchorX, anchorY).coerceAtMost(maxBox)
                                                val newSize = (boxSize - delta).coerceIn(minBoxPx, maxAllowed.coerceAtLeast(minBoxPx))
                                                boxSize = newSize
                                                boxTop = anchorY - newSize
                                            }
                                            ModoGestoRecorte.ESQUINA_INF_IZQ -> {
                                                val anchorX = boxLeft + boxSize
                                                val anchorY = boxTop
                                                val delta = max(panChange.x, -panChange.y)
                                                val maxAllowed = min(anchorX, viewHeight - anchorY).coerceAtMost(maxBox)
                                                val newSize = (boxSize - delta).coerceIn(minBoxPx, maxAllowed.coerceAtLeast(minBoxPx))
                                                boxSize = newSize
                                                boxLeft = anchorX - newSize
                                            }
                                            ModoGestoRecorte.ESQUINA_INF_DER -> {
                                                val delta = max(panChange.x, panChange.y)
                                                val maxAllowed = min(viewWidth - boxLeft, viewHeight - boxTop).coerceAtMost(maxBox)
                                                boxSize = (boxSize + delta).coerceIn(minBoxPx, maxAllowed.coerceAtLeast(minBoxPx))
                                            }
                                            else -> Unit
                                        }
                                    }

                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                ) {
                    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        clipRect {
                            val currentImgWidth = max(1, (bitmap.width * currentScale).toInt())
                            val currentImgHeight = max(1, (bitmap.height * currentScale).toInt())
                            drawImage(
                                image = imageBitmap,
                                dstOffset = IntOffset(offset.x.toInt(), offset.y.toInt()),
                                dstSize = IntSize(currentImgWidth, currentImgHeight)
                            )
                        }

                        if (boxSize > 0f) {
                            val overlayPath = Path().apply {
                                addRect(Rect(0f, 0f, viewWidth, viewHeight))
                                addRect(Rect(boxLeft, boxTop, boxLeft + boxSize, boxTop + boxSize))
                                fillType = PathFillType.EvenOdd
                            }
                            drawPath(
                                path = overlayPath,
                                color = Color.Black.copy(alpha = 0.52f)
                            )

                            drawRect(
                                color = paleta.verdeVivo,
                                topLeft = Offset(boxLeft, boxTop),
                                size = Size(boxSize, boxSize),
                                style = Stroke(width = 2.5.dp.toPx())
                            )

                            val esquinas = listOf(
                                Offset(boxLeft, boxTop),
                                Offset(boxLeft + boxSize, boxTop),
                                Offset(boxLeft, boxTop + boxSize),
                                Offset(boxLeft + boxSize, boxTop + boxSize),
                            )
                            esquinas.forEach { pt ->
                                drawCircle(
                                    color = paleta.verdeVivo,
                                    radius = handleVisualPx,
                                    center = pt
                                )
                                drawCircle(
                                    color = Color.White,
                                    radius = handleVisualPx * 0.55f,
                                    center = pt
                                )
                            }
                        }
                    }
                }
            }

            // Panel inferior fijo (nunca tapa ni corta el recuadro verde)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.DarkGray, RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val viewCenter = Offset(canvasSize.width / 2f, canvasSize.height / 2f)

                        IconButton(
                            onClick = {
                                val oldZoom = zoom
                                zoom = (zoom - 0.35f).coerceIn(1f, 5f)
                                val ratio = if (oldZoom != 0f) zoom / oldZoom else 1f
                                offset = (offset - viewCenter) * ratio + viewCenter
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_remove),
                                contentDescription = "Alejar",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Slider(
                            value = zoom.coerceIn(1f, 5f),
                            onValueChange = { newZoom ->
                                val oldZoom = zoom
                                zoom = newZoom.coerceIn(1f, 5f)
                                val ratio = if (oldZoom != 0f) zoom / oldZoom else 1f
                                offset = (offset - viewCenter) * ratio + viewCenter
                            },
                            valueRange = 1f..5f,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = paleta.verde,
                                inactiveTrackColor = Color.Gray
                            )
                        )

                        IconButton(
                            onClick = {
                                val oldZoom = zoom
                                zoom = (zoom + 0.35f).coerceIn(1f, 5f)
                                val ratio = if (oldZoom != 0f) zoom / oldZoom else 1f
                                offset = (offset - viewCenter) * ratio + viewCenter
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = "Acercar",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Mueve o ajusta el recuadro verde sobre el QR",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.LightGray,
                    fontWeight = FontWeight.Medium
                )

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = {
                        val scale = (baseScale * zoom).coerceAtLeast(0.01f)
                        val origLeft = ((boxLeft - offset.x) / scale).toInt()
                        val origTop = ((boxTop - offset.y) / scale).toInt()
                        val origWidth = (boxSize / scale).toInt()
                        val origHeight = (boxSize / scale).toInt()

                        val finalLeft = max(0, min(bitmap.width - 1, origLeft))
                        val finalTop = max(0, min(bitmap.height - 1, origTop))
                        val finalWidth = max(1, min(bitmap.width - finalLeft, origWidth))
                        val finalHeight = max(1, min(bitmap.height - finalTop, origHeight))

                        scope.launch(Dispatchers.IO) {
                            try {
                                val cropped = Bitmap.createBitmap(bitmap, finalLeft, finalTop, finalWidth, finalHeight)
                                val outputStream = ByteArrayOutputStream()
                                cropped.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                                val resultBytes = outputStream.toByteArray()

                                withContext(Dispatchers.Main) {
                                    onConfirmCrop(resultBytes)
                                }
                            } catch (e: Exception) {
                                LogSeguro.e("QrEditorScreen", "Fallo al extraer recorte", e)
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(TokeMedidas.BotonAltura),
                    shape = RoundedCornerShape(9999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = paleta.verde,
                        contentColor = paleta.verdeTexto
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        "Confirmar Recorte",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
