package com.example

import com.example.data.local.FlujoControlDatabase
import com.example.data.local.WishlistEntity
import com.example.domain.WishlistExcelExporter
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.TimeUnit
import javax.xml.stream.XMLEventFactory
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Corrección de bugs v6.2.9 / code 19 (BD v8):
 * Pruebas unitarias puras (sin Robolectric ASM) para:
 * - Bug 1: mapeo de frecuencias y guardia de intervalo antes de respaldar.
 * - Bug 4: exportación .xlsx con Apache POI 5.2.5 + XMLBeans 5.1.1 + StAX API (XMLEventFactory).
 */
class PhaseCorreccionBugs629Test {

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
  fun bug1_01_frequencyMappingAndIntervalGuard_enforceExactCooldowns() {
    assertEquals(19, BuildConfig.VERSION_CODE)
    assertEquals("6.2.9", BuildConfig.VERSION_NAME)
    assertEquals(8, FlujoControlDatabase.CURRENT_VERSION)

    assertEquals(0L, AutoBackupFrequency.OFF.intervalDays)
    assertEquals(1L, AutoBackupFrequency.DAILY.intervalDays)
    assertEquals(7L, AutoBackupFrequency.WEEKLY.intervalDays)
    assertEquals(15L, AutoBackupFrequency.BIWEEKLY.intervalDays)
    assertEquals(30L, AutoBackupFrequency.MONTHLY.intervalDays)

    val lastAt = 1_796_000_000_000L

    // Sin respaldo previo -> no debe omitirse
    assertFalse(AutoBackupManager.shouldSkipDueToRecentBackup(0L, AutoBackupFrequency.WEEKLY, lastAt))

    // Con frecuencia semanal y respaldo reciente (1 minuto, 2 horas, 3 días, 6 días 22h) -> sí se omite
    assertTrue(
      AutoBackupManager.shouldSkipDueToRecentBackup(lastAt, AutoBackupFrequency.WEEKLY, lastAt + 60_000L)
    )
    assertTrue(
      AutoBackupManager.shouldSkipDueToRecentBackup(
        lastAt,
        AutoBackupFrequency.WEEKLY,
        lastAt + TimeUnit.DAYS.toMillis(3)
      )
    )
    assertTrue(
      AutoBackupManager.shouldSkipDueToRecentBackup(
        lastAt,
        AutoBackupFrequency.WEEKLY,
        lastAt + TimeUnit.DAYS.toMillis(7) - TimeUnit.HOURS.toMillis(2)
      )
    )

    // Al cumplirse el intervalo (o dentro de la ventana flex de 1h) -> permite ejecutar
    assertFalse(
      AutoBackupManager.shouldSkipDueToRecentBackup(
        lastAt,
        AutoBackupFrequency.WEEKLY,
        lastAt + TimeUnit.DAYS.toMillis(7)
      )
    )
    assertFalse(
      AutoBackupManager.shouldSkipDueToRecentBackup(
        lastAt,
        AutoBackupFrequency.DAILY,
        lastAt + TimeUnit.HOURS.toMillis(23)
      )
    )
    assertTrue(
      AutoBackupManager.shouldSkipDueToRecentBackup(
        lastAt,
        AutoBackupFrequency.DAILY,
        lastAt + TimeUnit.HOURS.toMillis(20)
      )
    )
  }

  @Test
  fun bug4_01_excelExport_poi525WithXmlBeans511AndStax_writesValidXlsxAndTotals() {
    // Verifica que javax.xml.stream.XMLEventFactory esté presente en el classpath (stax-api)
    val eventFactoryClass = XMLEventFactory::class.java
    assertNotNull(eventFactoryClass)

    val items = listOf(
      WishlistEntity(
        id = "pre_1",
        type = "PREORDER",
        title = "Control Pro Edición Limitada",
        store = "Amazon JP",
        preorderDate = "2026-12-01",
        releaseDate = "2027-03-10",
        currency = "JPY",
        price = 12_000.0,
        url = "https://amazon.co.jp/ctrl",
        notes = "Incluye envío",
        status = "PENDING"
      ),
      WishlistEntity(
        id = "wish_1",
        type = "WISHLIST",
        title = "SSD NVMe 2TB",
        store = "Mercado Libre",
        preorderDate = "2026-12-07",
        releaseDate = "",
        currency = "USD",
        price = 150.0,
        url = "https://mercadolibre.com.mx/ssd",
        notes = "",
        status = "PENDING"
      )
    )

    val bytes = WishlistExcelExporter.exportToBytes(
      items = items,
      exportDateIso = "2026-12-07",
      convertToMxn = ::sampleConvertToMxn
    )
    assertTrue(bytes.isNotEmpty())

    val outFile = File(tempFolder.root, WishlistExcelExporter.defaultFileName("2026-12-07"))
    outFile.writeBytes(bytes)
    assertTrue(outFile.exists() && outFile.length() > 0L)

    FileInputStream(outFile).use { fis ->
      XSSFWorkbook(fis).use { wb ->
        assertEquals(2, wb.numberOfSheets)
        assertEquals("Preventas", wb.getSheetName(0))
        assertEquals("Deseos", wb.getSheetName(1))

        val preSheet = wb.getSheet("Preventas")
        WishlistExcelExporter.HEADERS.forEachIndexed { col, expectedHeader ->
          assertEquals(expectedHeader, preSheet.getRow(1).getCell(col).stringCellValue)
          assertEquals(FillPatternType.SOLID_FOREGROUND, preSheet.getRow(1).getCell(col).cellStyle.fillPattern)
          assertTrue(wb.getFontAt(preSheet.getRow(1).getCell(col).cellStyle.fontIndex).bold)
        }
        assertEquals("Control Pro Edición Limitada", preSheet.getRow(2).getCell(0).stringCellValue)
        assertEquals(12_000.0, preSheet.getRow(2).getCell(3).numericCellValue, 0.01)
        assertEquals(1_680.0, preSheet.getRow(2).getCell(4).numericCellValue, 0.01)
        assertEquals("Total: 1 elemento", preSheet.getRow(3).getCell(0).stringCellValue)
        assertEquals(1_680.0, preSheet.getRow(3).getCell(4).numericCellValue, 0.01)

        val wishSheet = wb.getSheet("Deseos")
        assertEquals("SSD NVMe 2TB", wishSheet.getRow(2).getCell(0).stringCellValue)
        assertEquals(3_000.0, wishSheet.getRow(2).getCell(4).numericCellValue, 0.01)
        assertEquals("Total: 1 elemento", wishSheet.getRow(3).getCell(0).stringCellValue)
        assertEquals(3_000.0, wishSheet.getRow(3).getCell(4).numericCellValue, 0.01)
      }
    }
  }
}
