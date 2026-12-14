// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.model

/**
 * Representa un negocio (dueño) de TOKE V1.
 *
 * Modelo TOKE V1: cada negocio tiene un dueño ([dueñoCuentaId]) que lo crea y
 * administra, y un [tipo] que clasifica su rubro. La participación de otras
 * cuentas en el negocio se modela por separado en [RelacionCuentaNegocio].
 *
 * Sin lógica de negocio, solo la estructura de datos.
 */
data class Negocio(
    val id: String,
    val nombre: String,
    val tipo: TipoNegocio,
    // Cuenta que creó/administra el negocio.
    val dueñoCuentaId: String,
    // Color de marca de la empresa (formato Hex #RRGGBB).
    val colorMarca: String? = null,
    // Si el dueño habilitó "Avisar en voz alta" para los cobros que reciba el negocio.
    val vozActiva: Boolean = true,
    val modoVoz: ModoVoz = ModoVoz.CAUTELOSO,
    val velocidadVoz: Float = 1.0f,
)

/** Rubro general del negocio; su icono es el icono del negocio. MARISQUERIA se conserva solo para negocios antiguos (se ve como Restaurante). */
enum class TipoNegocio {
    RESTAURANTE,
    MARISQUERIA,
    ABARROTES,
    ROPA,
    ELECTRODOMESTICOS,
    FERRETERIA,
    SERVICIOS,
    SALUD,
    TRANSPORTE,
    OTRO
}
