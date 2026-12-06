// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.mantenimiento

import kotlinx.serialization.Serializable

@Serializable
data class EstadoServicio(
    val modo: String = "normal",
    val titulo: String? = null,
    val mensaje: String? = null,
    val inicioProgramado: String? = null,
    val finEstimado: String? = null,
    val actualizadoEn: String? = null,
    val ahora: String? = null,
)

enum class ModoServicio {
    NORMAL,
    AVISO,
    MANTENIMIENTO,
}
