// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate.features.operaciones

import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.MetodoDeCobro
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.TipoMetodoCobro
import com.flabs.cobrate.core.logic.PagadorExtractor
import java.text.Normalizer
import java.util.Locale

/**
 * Lógica de filtrado de la pantalla de Operaciones. Sin nada de interfaz:
 * recibe la lista y los filtros elegidos y devuelve la lista que se debe mostrar.
 */

enum class PestanaOperaciones { TODAS, PENDIENTES }

/** Rango de tiempo. [minutos] null significa día calendario o "sin límite". */
enum class RangoTiempo(val etiqueta: String, val minutos: Long?) {
    HOY("Hoy", null),
    AYER("Ayer", null),
    ANTEAYER("Anteayer", null),
    DIEZ_MIN("10 min", 10),
    TREINTA_MIN("30 min", 30),
    SESENTA_MIN("60 min", 60),
    UNA_HORA("1 h", 60),
    PERSONALIZADO("Todo", null),
}

/** Grupos de billetera que se pueden filtrar. [BANCOS] agrupa todo lo que no es Yape ni Plin. */
enum class FiltroBilletera(val etiqueta: String) {
    YAPE("Yape"),
    PLIN("Plin"),
    BANCOS("BCP / Bancos");

    fun coincide(metodo: TipoMetodoCobro?): Boolean = when (this) {
        YAPE -> metodo == TipoMetodoCobro.YAPE
        PLIN -> metodo == TipoMetodoCobro.PLIN
        BANCOS -> metodo != null && metodo != TipoMetodoCobro.YAPE && metodo != TipoMetodoCobro.PLIN
    }

    companion object {
        fun desdeTipo(tipo: TipoMetodoCobro): FiltroBilletera = when (tipo) {
            TipoMetodoCobro.YAPE -> YAPE
            TipoMetodoCobro.PLIN -> PLIN
            else -> BANCOS
        }
    }
}

data class FiltrosOperaciones(
    val pestana: PestanaOperaciones = PestanaOperaciones.TODAS,
    val texto: String = "",
    val rango: RangoTiempo = RangoTiempo.HOY,
    val billetera: FiltroBilletera? = null,
)

object FiltroOperaciones {

    /** Devuelve los grupos de billetera correspondientes a los métodos registrados en el negocio. */
    fun billeterasRegistradas(metodos: List<MetodoDeCobro>): List<FiltroBilletera> {
        val presentes = metodos.map { FiltroBilletera.desdeTipo(it.tipo) }.toSet()
        return FiltroBilletera.entries.filter { it in presentes }
    }

    /** Operaciones que cumplen todos los filtros, de la más reciente a la más antigua. */
    fun aplicar(
        operaciones: List<Operacion>,
        filtros: FiltrosOperaciones,
        ahora: Long,
        asignacionHabilitada: Boolean = true,
        nombreAutor: (Operacion) -> String? = { null },
    ): List<Operacion> {
        val inicioHoy = inicioDelDia(ahora)
        val inicioAyer = inicioDeHaceDias(ahora, 1)
        val inicioAnteayer = inicioDeHaceDias(ahora, 2)

        return operaciones.filter { op ->
            val cumplePestana = when (filtros.pestana) {
                PestanaOperaciones.PENDIENTES -> !asignacionHabilitada || op.estado == EstadoOperacion.SIN_ASIGNAR
                PestanaOperaciones.TODAS -> true
            }
            val cumpleBusqueda = coincideBusqueda(op, filtros.texto, nombreAutor(op))
            val cumpleTiempo = filtros.texto.isNotBlank() || when (filtros.rango) {
                RangoTiempo.HOY -> op.fechaHora >= inicioHoy
                RangoTiempo.AYER -> op.fechaHora >= inicioAyer && op.fechaHora < inicioHoy
                RangoTiempo.ANTEAYER -> op.fechaHora >= inicioAnteayer && op.fechaHora < inicioAyer
                RangoTiempo.DIEZ_MIN,
                RangoTiempo.TREINTA_MIN,
                RangoTiempo.SESENTA_MIN,
                RangoTiempo.UNA_HORA -> {
                    val limite = ahora - (filtros.rango.minutos ?: 0L) * 60 * 1000L
                    op.fechaHora >= limite
                }
                RangoTiempo.PERSONALIZADO -> true
            }
            val cumpleBilletera = filtros.billetera?.coincide(op.metodoPago) ?: true

            cumplePestana && cumpleBusqueda && cumpleTiempo && cumpleBilletera
        }.sortedByDescending { it.fechaHora }
    }

    /** Medianoche de hace [dias] días en la hora del celular, en milisegundos. */
    fun inicioDeHaceDias(ahora: Long, dias: Int): Long = java.util.Calendar.getInstance().apply {
        timeInMillis = ahora
        add(java.util.Calendar.DAY_OF_YEAR, -dias)
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Medianoche de hoy en la hora del celular, en milisegundos. */
    fun inicioDelDia(ahora: Long): Long = inicioDeHaceDias(ahora, 0)

    fun contarPendientes(operaciones: List<Operacion>, asignacionHabilitada: Boolean = true): Int =
        if (!asignacionHabilitada) 0 else operaciones.count { it.estado == EstadoOperacion.SIN_ASIGNAR }

    internal fun coincideBusqueda(op: Operacion, texto: String, nombreAutor: String? = null): Boolean {
        if (texto.isBlank()) return true
        val consulta = normalizar(texto)
        val pagador = op.pagador?.takeIf { it.isNotBlank() }
            ?: PagadorExtractor.resolverPagadorDesdeSnapshot(op.notifSnapshotTitulo, op.notifSnapshotTexto)
        val textos = listOfNotNull(
            op.id,
            pagador,
            nombreAutor,
            op.metodoPago?.name,
        ).map(::normalizar)

        if (textos.any { it.contains(consulta) }) return true

        val consultaMonto = normalizarConsultaMonto(texto)?.toDoubleOrNull()
            ?: return false
        if (montoEnCentavos(op.monto) == montoEnCentavos(consultaMonto)) return true
        // Un monto entero también sirve como prefijo: "25" encuentra 25.00 y 25.50.
        return consultaMonto % 1.0 == 0.0 && op.monto.toLong() == consultaMonto.toLong()
    }

    private fun normalizar(texto: String): String = Normalizer
        .normalize(texto, Normalizer.Form.NFD)
        .replace("\\p{Mn}+".toRegex(), "")
        .replace("*", "")
        .lowercase(Locale.ROOT)
        .trim()

    private fun normalizarConsultaMonto(texto: String): String? {
        val sinMoneda = texto.trim().replace(Regex("(?i)^s\\s*/\\s*"), "")
        val monto = sinMoneda.replace(" ", "").replace(',', '.')
        return monto.takeIf { it.isNotEmpty() && it.all { c -> c.isDigit() || c == '.' || c == '-' } }
    }

    private fun montoEnCentavos(monto: Double): Long = kotlin.math.round(monto * 100.0).toLong()
}
