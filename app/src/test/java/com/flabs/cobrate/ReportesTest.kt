// SPDX-FileCopyrightText: 2026 Diego Ale. C.
// SPDX-License-Identifier: LicenseRef-FSL-1.1-ALv2

package com.flabs.cobrate

import com.flabs.cobrate.core.model.EstadoOperacion
import com.flabs.cobrate.core.model.Operacion
import com.flabs.cobrate.core.model.OrigenOperacion
import com.flabs.cobrate.core.model.TipoMetodoCobro
import com.flabs.cobrate.features.reportes.PeriodoReporte
import com.flabs.cobrate.features.reportes.ReportesLogica
import com.flabs.cobrate.features.reportes.XlsxWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportesTest {
    private val utc = TimeZone.getTimeZone("UTC")

    private fun ms(y: Int, mes: Int, d: Int, h: Int = 12): Long =
        Calendar.getInstance(utc).apply { clear(); set(y, mes - 1, d, h, 0, 0) }.timeInMillis

    private fun op(id: String, fecha: Long, monto: Double) = Operacion(
        id = id, negocioId = "n", metodoPago = TipoMetodoCobro.YAPE, monto = monto,
        estado = EstadoOperacion.CONFIRMADA, origen = OrigenOperacion.Detectada("e"), fechaHora = fecha,
    )

    // Viernes 6 de noviembre de 2026, 15:00 UTC.
    private val ahora = ms(2026, 11, 6, 15)

    @Test
    fun iniciosDeCadaPeriodo() {
        assertEquals(ms(2026, 11, 6, 0), ReportesLogica.inicio(PeriodoReporte.DIA, ahora, utc))
        assertEquals(ms(2026, 11, 5, 0), ReportesLogica.inicio(PeriodoReporte.AYER, ahora, utc))
        assertEquals(ms(2026, 11, 4, 0), ReportesLogica.inicio(PeriodoReporte.ANTEAYER, ahora, utc))
        assertEquals(ms(2026, 11, 2, 0), ReportesLogica.inicio(PeriodoReporte.SEMANA, ahora, utc))
        assertEquals(ms(2026, 11, 1, 0), ReportesLogica.inicio(PeriodoReporte.MES, ahora, utc))
        assertEquals(ms(2026, 1, 1, 0), ReportesLogica.inicio(PeriodoReporte.ANIO, ahora, utc))
    }

    @Test
    fun filtraAyerYAnteayerCorrectamente() {
        val ops = listOf(
            op("hoy", ms(2026, 11, 6, 9), 10.0),
            op("ayer", ms(2026, 11, 5, 18), 20.0),
            op("anteayer", ms(2026, 11, 4, 14), 30.0),
            op("masAtras", ms(2026, 11, 3, 14), 40.0),
        )
        assertEquals(listOf("ayer"), ReportesLogica.filtrar(ops, PeriodoReporte.AYER, ahora, utc).map { it.id })
        assertEquals(listOf("anteayer"), ReportesLogica.filtrar(ops, PeriodoReporte.ANTEAYER, ahora, utc).map { it.id })
    }

    @Test
    fun laSemanaDeUnDomingoEmpiezaElLunesAnterior() {
        val domingo = ms(2026, 11, 8, 10)
        assertEquals(ms(2026, 11, 2, 0), ReportesLogica.inicio(PeriodoReporte.SEMANA, domingo, utc))
    }

    @Test
    fun filtraPorPeriodoYResume() {
        val ops = listOf(
            op("hoy", ms(2026, 11, 6, 9), 10.0),
            op("lunes", ms(2026, 11, 2, 9), 20.0),
            op("mesPasado", ms(2026, 10, 30, 9), 40.0),
            op("futuro", ms(2027, 1, 2, 9), 99.0),
        )
        assertEquals(listOf("hoy"), ReportesLogica.filtrar(ops, PeriodoReporte.DIA, ahora, utc).map { it.id })
        assertEquals(listOf("hoy", "lunes"), ReportesLogica.filtrar(ops, PeriodoReporte.SEMANA, ahora, utc).map { it.id })
        val resumen = ReportesLogica.resumen(ReportesLogica.filtrar(ops, PeriodoReporte.ANIO, ahora, utc))
        assertEquals(70.0, resumen.total, 0.001)
        assertEquals(3, resumen.cobros)
        assertEquals(0.0, ReportesLogica.resumen(emptyList()).promedio, 0.0)
    }

    @Test
    fun elExcelTieneLasPartesYElContenido() {
        val ops = listOf(op("a", ms(2026, 11, 6, 9), 12.5))
        val filas = ReportesLogica.filasExportacion(ops, emptyMap(), utc)
        assertEquals(3, filas.size) // encabezado + 1 cobro + total

        val salida = ByteArrayOutputStream()
        XlsxWriter.escribir(filas, salida)
        val partes = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(salida.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }.forEach { partes[it.name] = zip.readBytes().toString(Charsets.UTF_8) }
        }
        listOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml", "xl/worksheets/sheet1.xml")
            .forEach { assertTrue("Falta $it", it in partes) }
        val hoja = partes.getValue("xl/worksheets/sheet1.xml")
        assertTrue(hoja.contains("Yape"))
        assertTrue(hoja.contains("<v>12.5</v>"))
        assertTrue(hoja.contains("06/11/2026"))
    }

    @Test
    fun sinAsignacion_exportaColumnaAsignadoComoNOYPagadorEnBilletera() {
        val opSinAsignar = Operacion(
            id = "sa-1",
            negocioId = "n",
            metodoPago = TipoMetodoCobro.YAPE,
            monto = 18.0,
            estado = EstadoOperacion.SIN_ASIGNAR,
            origen = OrigenOperacion.Detectada("e"),
            fechaHora = ms(2026, 11, 6, 9),
            pagador = "Luis Walter",
        )
        val filas = ReportesLogica.filasExportacion(
            operaciones = listOf(opSinAsignar),
            nombres = emptyMap(),
            zona = utc,
            asignacionHabilitada = false,
        )
        val filaOperacion = filas[1].map {
            when (it) {
                is com.flabs.cobrate.features.reportes.Celda.Texto -> it.valor
                else -> ""
            }
        }
        assertEquals("06/11/2026", filaOperacion[0])
        assertEquals("Luis Walter S/18", filaOperacion[1])
        assertEquals("NO", filaOperacion[2])
    }

    @Test
    fun exportaFechaRepetidaPorCobroPagadorMontoYColumnaAsignado() {
        val ops = listOf(
            Operacion(
                id = "1",
                negocioId = "n",
                trabajadorAsignadoId = "u1",
                metodoPago = TipoMetodoCobro.YAPE,
                monto = 30.0,
                estado = EstadoOperacion.CONFIRMADA,
                origen = OrigenOperacion.Detectada("e1"),
                fechaHora = ms(2026, 11, 6, 9),
                pagador = "Luis Walter",
            ),
            Operacion(
                id = "2",
                negocioId = "n",
                trabajadorAsignadoId = "u2",
                metodoPago = TipoMetodoCobro.YAPE,
                monto = 15.5,
                estado = EstadoOperacion.CONFIRMADA,
                origen = OrigenOperacion.Detectada("e2"),
                fechaHora = ms(2026, 11, 6, 10),
                pagador = "Maria Perez",
            ),
            Operacion(
                id = "3",
                negocioId = "n",
                trabajadorAsignadoId = null,
                metodoPago = TipoMetodoCobro.PLIN,
                monto = 20.0,
                estado = EstadoOperacion.SIN_ASIGNAR,
                origen = OrigenOperacion.Detectada("e3"),
                fechaHora = ms(2026, 11, 6, 11),
                pagador = "Carlos Diaz",
            ),
        )
        val nombres = mapOf("u1" to "Juan", "u2" to "Ana")
        val filas = ReportesLogica.filasExportacion(ops, nombres, utc)
        // Encabezado: Fecha | Yape | Plin | ¿Asignado? | Total (S/)
        assertEquals(5, filas.size) // encabezado + 3 cobros + total
        assertEquals("¿Asignado?", (filas[0][3] as com.flabs.cobrate.features.reportes.Celda.Encabezado).valor)
        assertEquals("06/11/2026", (filas[1][0] as com.flabs.cobrate.features.reportes.Celda.Texto).valor)
        assertEquals("Luis Walter S/30", (filas[1][1] as com.flabs.cobrate.features.reportes.Celda.Texto).valor)
        assertEquals("Juan", (filas[1][3] as com.flabs.cobrate.features.reportes.Celda.Texto).valor)

        assertEquals("06/11/2026", (filas[2][0] as com.flabs.cobrate.features.reportes.Celda.Texto).valor)
        assertEquals("Maria Perez S/15.50", (filas[2][1] as com.flabs.cobrate.features.reportes.Celda.Texto).valor)
        assertEquals("Ana", (filas[2][3] as com.flabs.cobrate.features.reportes.Celda.Texto).valor)

        assertEquals("06/11/2026", (filas[3][0] as com.flabs.cobrate.features.reportes.Celda.Texto).valor)
        assertEquals("Carlos Diaz S/20", (filas[3][2] as com.flabs.cobrate.features.reportes.Celda.Texto).valor)
        assertEquals("NO", (filas[3][3] as com.flabs.cobrate.features.reportes.Celda.Texto).valor)
    }

    @Test
    fun escapaCaracteresDeXmlYNombraColumnas() {
        assertEquals("A &amp; B &lt;c&gt;", XlsxWriter.escapar("A & B <c>"))
        assertEquals("A", XlsxWriter.columna(0))
        assertEquals("Z", XlsxWriter.columna(25))
        assertEquals("AA", XlsxWriter.columna(26))
    }
}
