package com.example

import com.example.data.local.FlujoControlDatabase
import com.example.data.local.WishlistEntity
import com.example.domain.WishlistExcelExporter
import java.io.File
import java.io.FileInputStream
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Ronda 4 (v6.2.8 / code 18 / BD v8):
 * Pruebas unitarias puras de exportación .xlsx con Apache POI (datos reales y listas vacías).
 */
class PhaseRonda629Ronda4Test {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private fun sampleConvertToMxn(amount: Double, currency: String): Double {
    return when (currency) {
      "USD" -> amount * 20.0
      "JPY" -> amount * 0.14
      "EUR" -> amount * 22.0
      else -> amount
    }
  }

  @Test
  fun r4_01_excelExport_withSampleData_generatesValidXlsxWithTwoSheetsHeadersRowsAndTotals() {
    assertTrue(BuildConfig.VERSION_CODE >= 29)
    assertTrue(BuildConfig.VERSION_NAME.isNotBlank())
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)

    val items = listOf(
      WishlistEntity(
        id = "pre_1",
        type = "PREORDER",
        title = "Figura Link Tears of the Kingdom",
        store = "AmiAmi",
        preorderDate = "2026-10-01",
        releaseDate = "2027-02-15",
        currency = "JPY",
        price = 10_000.0,
        url = "https://amiami.com/item1",
        notes = "Pago al enviar",
        status = "PENDING"
      ),
      WishlistEntity(
        id = "pre_2",
        type = "PREORDER",
        title = "Teclado Mecánico Low Profile",
        store = "Amazon MX",
        preorderDate = "2026-11-10",
        releaseDate = "2026-12-01",
        currency = "MXN",
        price = 2_450.0,
        url = "https://amazon.com.mx/kb",
        notes = "Liquidado",
        status = "ACQUIRED",
        finalPaidAmountMxn = 2_400.0
      ),
      WishlistEntity(
        id = "wish_1",
        type = "WISHLIST",
        title = "Monitor 27 pulgadas 4K",
        store = "Mercado Libre",
        preorderDate = "2026-11-20",
        releaseDate = "",
        currency = "USD",
        price = 300.0,
        url = "https://mercadolibre.com.mx/mon",
        notes = "Esperar Buen Fin",
        status = "PENDING"
      )
    )

    val exportDate = "2026-12-07"
    assertEquals("preventas_y_deseos_2026-12-07.xlsx", WishlistExcelExporter.defaultFileName(exportDate))

    val bytes = WishlistExcelExporter.exportToBytes(
      items = items,
      exportDateIso = exportDate,
      convertToMxn = ::sampleConvertToMxn
    )
    assertTrue("El archivo .xlsx generado no debe estar vacío", bytes.isNotEmpty())

    val outFile = File(tempFolder.root, WishlistExcelExporter.defaultFileName(exportDate))
    outFile.writeBytes(bytes)
    assertTrue(outFile.exists() && outFile.length() > 0L)

    FileInputStream(outFile).use { fis ->
      XSSFWorkbook(fis).use { wb ->
        assertEquals(2, wb.numberOfSheets)
        assertEquals("Preventas", wb.getSheetName(0))
        assertEquals("Deseos", wb.getSheetName(1))

        // Verificar hoja 1: Preventas (2 registros -> filas: 0=título, 1=encabezados, 2..3=datos, 4=totales)
        val preSheet = wb.getSheet("Preventas")
        assertTrue(preSheet.getRow(0).getCell(0).stringCellValue.contains(exportDate))

        val headerRow = preSheet.getRow(1)
        WishlistExcelExporter.HEADERS.forEachIndexed { col, expectedHeader ->
          assertEquals(expectedHeader, headerRow.getCell(col).stringCellValue)
          assertEquals(FillPatternType.SOLID_FOREGROUND, headerRow.getCell(col).cellStyle.fillPattern)
          assertTrue(wb.getFontAt(headerRow.getCell(col).cellStyle.fontIndexAsInt).bold)
        }

        assertEquals("Figura Link Tears of the Kingdom", preSheet.getRow(2).getCell(0).stringCellValue)
        assertEquals("AmiAmi", preSheet.getRow(2).getCell(1).stringCellValue)
        assertEquals("JPY", preSheet.getRow(2).getCell(2).stringCellValue)
        assertEquals(10_000.0, preSheet.getRow(2).getCell(3).numericCellValue, 0.01)
        assertEquals(1_400.0, preSheet.getRow(2).getCell(4).numericCellValue, 0.01)
        assertEquals("Pendiente", preSheet.getRow(2).getCell(7).stringCellValue)
        assertEquals("https://amiami.com/item1", preSheet.getRow(2).getCell(8).stringCellValue)
        assertEquals("Pago al enviar", preSheet.getRow(2).getCell(9).stringCellValue)

        assertEquals("Teclado Mecánico Low Profile", preSheet.getRow(3).getCell(0).stringCellValue)
        assertEquals("Comprado", preSheet.getRow(3).getCell(7).stringCellValue)
        assertEquals(2_400.0, preSheet.getRow(3).getCell(4).numericCellValue, 0.01)
        assertEquals(FillPatternType.SOLID_FOREGROUND, preSheet.getRow(3).getCell(0).cellStyle.fillPattern)

        val preTotals = preSheet.getRow(4)
        assertEquals("Total: 2 elementos", preTotals.getCell(0).stringCellValue)
        assertEquals("Mixta", preTotals.getCell(2).stringCellValue)
        assertEquals("JPY 10,000 | MXN 2,450.00", preTotals.getCell(3).stringCellValue)
        assertEquals(3_800.0, preTotals.getCell(4).numericCellValue, 0.01)

        // Verificar hoja 2: Deseos (1 registro -> filas: 0=título, 1=encabezados, 2=dato, 3=totales)
        val wishSheet = wb.getSheet("Deseos")
        assertTrue(wishSheet.getRow(0).getCell(0).stringCellValue.contains(exportDate))
        assertEquals("Monitor 27 pulgadas 4K", wishSheet.getRow(2).getCell(0).stringCellValue)
        assertEquals(300.0, wishSheet.getRow(2).getCell(3).numericCellValue, 0.01)
        assertEquals(6_000.0, wishSheet.getRow(2).getCell(4).numericCellValue, 0.01)
        assertEquals("Total: 1 elemento", wishSheet.getRow(3).getCell(0).stringCellValue)
        assertEquals(300.0, wishSheet.getRow(3).getCell(3).numericCellValue, 0.01)
        assertEquals(6_000.0, wishSheet.getRow(3).getCell(4).numericCellValue, 0.01)

        // Anchos automáticos aplicados en todas las columnas
        for (col in WishlistExcelExporter.HEADERS.indices) {
          assertTrue(preSheet.getColumnWidth(col) > 0)
          assertTrue(wishSheet.getColumnWidth(col) > 0)
        }
      }
    }
  }

  @Test
  fun r4_02_excelExport_withEmptyLists_keepsHeadersAndWritesSinRegistrosNote() {
    val bytes = WishlistExcelExporter.exportToBytes(
      items = emptyList(),
      exportDateIso = "2026-12-07",
      convertToMxn = ::sampleConvertToMxn
    )
    val outFile = File(tempFolder.root, "vacio.xlsx")
    outFile.writeBytes(bytes)

    FileInputStream(outFile).use { fis ->
      XSSFWorkbook(fis).use { wb ->
        assertEquals(2, wb.numberOfSheets)
        listOf("Preventas", "Deseos").forEach { name ->
          val sheet = wb.getSheet(name)
          WishlistExcelExporter.HEADERS.forEachIndexed { col, expectedHeader ->
            assertEquals(expectedHeader, sheet.getRow(1).getCell(col).stringCellValue)
          }
          assertEquals("Sin registros", sheet.getRow(2).getCell(0).stringCellValue)
          assertEquals("Total: 0 elementos", sheet.getRow(3).getCell(0).stringCellValue)
          assertEquals(0.0, sheet.getRow(3).getCell(3).numericCellValue, 0.001)
          assertEquals(0.0, sheet.getRow(3).getCell(4).numericCellValue, 0.001)
        }
      }
    }
  }
}
