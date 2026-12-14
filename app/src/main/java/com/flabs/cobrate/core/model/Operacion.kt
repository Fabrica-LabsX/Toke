// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.core.model

/**
 * Representa una operación de cobro en el sistema.
 * Sin lógica de negocio, solo la estructura de datos.
 *
 * Modelo TOKE V1: la operación pertenece a un [negocioId] y puede estar
 * asignada a un trabajador ([trabajadorAsignadoId]) o no (null si SIN_ASIGNAR).
 * El origen ([origen]) indica cómo se creó: pago detectado automáticamente.
 */
data class Operacion(
    val id: String,
    val negocioId: String,
    // Trabajador al que está asignada la operación (null si no asignada).
    val trabajadorAsignadoId: String? = null,
    // Método de pago asociado (Yape, Plin, etc.). Nuevo en Bloqueador 3.
    val metodoPago: TipoMetodoCobro? = null,
    // ID del método de cobro específico (referencia a metodos_de_cobro.id) (C11).
    val metodoCobroId: String? = null,
    val monto: Double,
    val estado: EstadoOperacion,
    val origen: OrigenOperacion,
    val fechaHora: Long,
    val historial: List<CambioDeEstado> = emptyList(),
    // Nombre de quien pagó, tal como lo muestra la billetera (puede venir censurado: "Juan P*").
    val pagador: String? = null,
    // Marca de creación en servidor (epoch ms) para filtrar avisos antiguos (P2).
    val fechaCreacion: Long? = null,
    // Snapshot original de la notificación detectada (P3).
    val notifSnapshotTitulo: String? = null,
    val notifSnapshotTexto: String? = null,
    val notifSnapshotApp: String? = null,
    // Cursor incremental en servidor para sincronización eficiente.
    val cambioSecuencia: Long? = null,
    // Cobro insertado después de la cuota diaria como registro histórico.
    val historica: Boolean = false,
)

/** Estados posibles de una operación de cobro. */
enum class EstadoOperacion {
    // Sin trabajador asignado todavía.
    SIN_ASIGNAR,
    // Asignada a un trabajador (pendiente de cobro).
    ASIGNADA,
    // Pago confirmado.
    CONFIRMADA,
    // Operación cerrada.
    CERRADA
}

/** Origen/forma en que se creó la operación. */
sealed class OrigenOperacion {
    /** Pago detectado automáticamente (vía notificación). */
    data class Detectada(val eventoId: String = "") : OrigenOperacion()
}

/** Un cambio de estado en el historial de una operación. */
data class CambioDeEstado(
    val timestamp: Long,
    val estado: EstadoOperacion
)
