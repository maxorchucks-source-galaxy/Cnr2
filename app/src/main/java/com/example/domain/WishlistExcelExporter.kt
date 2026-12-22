package com.example.domain

import com.example.data.local.WishlistEntity
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.Locale
import org.apache.poi.ss.usermodel.BorderStyle
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.ss.usermodel.HorizontalAlignment
import org.apache.poi.ss.usermodel.IndexedColors
import org.apache.poi.ss.usermodel.VerticalAlignment
import org.apache.poi.ss.util.CellRangeAddress
import org.apache.poi.xssf.usermodel.XSSFCellStyle
import org.apache.poi.xssf.usermodel.XSSFColor
import org.apache.poi.xssf.usermodel.XSSFWorkbook

/**
 * Ronda 4 (v6.2.8) + Tiendas JPY (v6.2.19):
 * Exportador binario .xlsx (Apache POI XSSFWorkbook) para Preventas y Deseos.
 * - Fechas reales de Excel (`yyyy-mm-dd`) cuando son ISO válidas.
 * - Formato específico `¥#,##0` para precios en JPY, `"HK$"#,##0.00` para HKD y `$#,##0.00` para MXN/USD/EUR.
 * - Totales por moneda sin sumar divisas mezcladas numéricamente.
 * - Columnas de `¿Fecha estimada?` y `Estado en tienda`.
 */
object WishlistExcelExporter {

  const val XLSX_MIME_TYPE =
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

  const val SHEET_PREORDERS = "Preventas"
  const val SHEET_WISHLIST = "Deseos"
  const val EMPTY_NOTE = "Sin registros"

  val HEADERS = listOf(
    "Nombre / Producto",
    "Tienda / Vendedor",
    "Moneda",
    "Precio",
    "Equivalente / Pagado (MXN)",
    "Fecha reserva",
    "Fecha salida",
    "Estado",
    "Enlace",
    "Notas",
    "Imagen (URL)",
    "¿Fecha estimada?",
    "Estado en tienda"
  )

  fun sanitizeExcelPlainText(raw: String): String {
    if (raw.isEmpty()) return ""
    val rawFirst = raw.firstOrNull()
    val trimmedFirst = raw.trimStart().firstOrNull()
    val needsPrefix = rawFirst == '\t' ||
      rawFirst == '\r' ||
      (trimmedFirst != null && (
        trimmedFirst == '=' ||
          trimmedFirst == '+' ||
          trimmedFirst == '-' ||
          trimmedFirst == '@' ||
          trimmedFirst == '\t' ||
          trimmedFirst == '\r'
        ))
    return if (needsPrefix) "'$raw" else raw
  }

  fun defaultFileName(exportDateIso: String = FinancialEngine.todayISO()): String {
    val cleanDate = exportDateIso.trim().ifBlank { FinancialEngine.todayISO() }
    return "preventas_y_deseos_$cleanDate.xlsx"
  }

  private fun xssfColorFromRgb(r: Int, g: Int, b: Int): XSSFColor {
    return XSSFColor(byteArrayOf(r.toByte(), g.toByte(), b.toByte()), null)
  }

  fun exportToBytes(
    items: List<WishlistEntity>,
    exportDateIso: String = FinancialEngine.todayISO(),
    convertToMxn: (Double, String) -> Double
  ): ByteArray {
    val preorders = items.filter { it.type == "PREORDER" }
    val wishlist = items.filter { it.type == "WISHLIST" }

    return XSSFWorkbook().use { workbook ->
      writeCategorySheet(
        workbook = workbook,
        sheetName = SHEET_PREORDERS,
        title = "Preventas — Exportado el $exportDateIso",
        headerColor = xssfColorFromRgb(0x1E, 0x3A, 0x8A),
        accentTintColor = xssfColorFromRgb(0xDB, 0xEA, 0xFE),
        items = preorders,
        convertToMxn = convertToMxn
      )
      writeCategorySheet(
        workbook = workbook,
        sheetName = SHEET_WISHLIST,
        title = "Lista de Deseos — Exportado el $exportDateIso",
        headerColor = xssfColorFromRgb(0x5B, 0x21, 0xB6),
        accentTintColor = xssfColorFromRgb(0xED, 0xE9, 0xFE),
        items = wishlist,
        convertToMxn = convertToMxn
      )

      val out = ByteArrayOutputStream()
      workbook.write(out)
      out.toByteArray()
    }
  }

  private fun writeCategorySheet(
    workbook: XSSFWorkbook,
    sheetName: String,
    title: String,
    headerColor: XSSFColor,
    accentTintColor: XSSFColor,
    items: List<WishlistEntity>,
    convertToMxn: (Double, String) -> Double
  ) {
    val sheet = workbook.createSheet(sheetName)
    val lastCol = HEADERS.lastIndex
    val maxCharWidths = IntArray(HEADERS.size) { idx -> HEADERS[idx].length }
    val dataFormat = workbook.createDataFormat()
    val currencyFormat = dataFormat.getFormat("$#,##0.00")
    val jpyFormat = dataFormat.getFormat("¥#,##0")
    val hkdFormat = dataFormat.getFormat("\"HK\$\"#,##0.00")
    val dateFormat = dataFormat.getFormat("yyyy-mm-dd")

    val titleFont = workbook.createFont().apply {
      bold = true
      fontHeightInPoints = 13
      color = IndexedColors.GREY_80_PERCENT.index
    }
    val titleStyle = workbook.createCellStyle().apply {
      setFont(titleFont)
      setFillForegroundColor(accentTintColor)
      setFillPattern(FillPatternType.SOLID_FOREGROUND)
      setAlignment(HorizontalAlignment.LEFT)
      setVerticalAlignment(VerticalAlignment.CENTER)
      applyThinBorders(this)
    }

    val headerFont = workbook.createFont().apply {
      bold = true
      fontHeightInPoints = 11
      color = IndexedColors.WHITE.index
    }
    val headerStyle = workbook.createCellStyle().apply {
      setFont(headerFont)
      setFillForegroundColor(headerColor)
      setFillPattern(FillPatternType.SOLID_FOREGROUND)
      setAlignment(HorizontalAlignment.CENTER)
      setVerticalAlignment(VerticalAlignment.CENTER)
      applyThinBorders(this)
    }

    val altBgColor = xssfColorFromRgb(0xF1, 0xF5, 0xF9)
    val totalsBgColor = xssfColorFromRgb(0xE2, 0xE8, 0xF0)

    val evenTextStyle = createDataStyle(workbook, isAlt = false, altBgColor = altBgColor, numericFormat = null)
    val oddTextStyle = createDataStyle(workbook, isAlt = true, altBgColor = altBgColor, numericFormat = null)
    val evenMoneyStyle = createDataStyle(workbook, isAlt = false, altBgColor = altBgColor, numericFormat = currencyFormat)
    val oddMoneyStyle = createDataStyle(workbook, isAlt = true, altBgColor = altBgColor, numericFormat = currencyFormat)
    val evenJpyStyle = createDataStyle(workbook, isAlt = false, altBgColor = altBgColor, numericFormat = jpyFormat)
    val oddJpyStyle = createDataStyle(workbook, isAlt = true, altBgColor = altBgColor, numericFormat = jpyFormat)
    val evenHkdStyle = createDataStyle(workbook, isAlt = false, altBgColor = altBgColor, numericFormat = hkdFormat)
    val oddHkdStyle = createDataStyle(workbook, isAlt = true, altBgColor = altBgColor, numericFormat = hkdFormat)
    val evenDateStyle = createDataStyle(
      workbook,
      isAlt = false,
      altBgColor = altBgColor,
      numericFormat = dateFormat,
      alignment = HorizontalAlignment.CENTER
    )
    val oddDateStyle = createDataStyle(
      workbook,
      isAlt = true,
      altBgColor = altBgColor,
      numericFormat = dateFormat,
      alignment = HorizontalAlignment.CENTER
    )

    val emptyFont = workbook.createFont().apply {
      italic = true
      fontHeightInPoints = 11
      color = IndexedColors.GREY_50_PERCENT.index
    }
    val emptyStyle = workbook.createCellStyle().apply {
      setFont(emptyFont)
      setAlignment(HorizontalAlignment.CENTER)
      setVerticalAlignment(VerticalAlignment.CENTER)
      applyThinBorders(this)
    }

    val totalsFont = workbook.createFont().apply {
      bold = true
      fontHeightInPoints = 11
      color = IndexedColors.BLACK.index
    }
    val totalsLabelStyle = workbook.createCellStyle().apply {
      setFont(totalsFont)
      setFillForegroundColor(totalsBgColor)
      setFillPattern(FillPatternType.SOLID_FOREGROUND)
      setAlignment(HorizontalAlignment.LEFT)
      setVerticalAlignment(VerticalAlignment.CENTER)
      setBorderTop(BorderStyle.MEDIUM)
      setBorderBottom(BorderStyle.MEDIUM)
      setBorderLeft(BorderStyle.THIN)
      setBorderRight(BorderStyle.THIN)
    }
    val totalsMoneyStyle = workbook.createCellStyle().apply {
      setFont(totalsFont)
      setFillForegroundColor(totalsBgColor)
      setFillPattern(FillPatternType.SOLID_FOREGROUND)
      setAlignment(HorizontalAlignment.RIGHT)
      setVerticalAlignment(VerticalAlignment.CENTER)
      this.dataFormat = currencyFormat
      setBorderTop(BorderStyle.MEDIUM)
      setBorderBottom(BorderStyle.MEDIUM)
      setBorderLeft(BorderStyle.THIN)
      setBorderRight(BorderStyle.THIN)
    }
    val totalsJpyStyle = workbook.createCellStyle().apply {
      setFont(totalsFont)
      setFillForegroundColor(totalsBgColor)
      setFillPattern(FillPatternType.SOLID_FOREGROUND)
      setAlignment(HorizontalAlignment.RIGHT)
      setVerticalAlignment(VerticalAlignment.CENTER)
      this.dataFormat = jpyFormat
      setBorderTop(BorderStyle.MEDIUM)
      setBorderBottom(BorderStyle.MEDIUM)
      setBorderLeft(BorderStyle.THIN)
      setBorderRight(BorderStyle.THIN)
    }
    val totalsHkdStyle = workbook.createCellStyle().apply {
      setFont(totalsFont)
      setFillForegroundColor(totalsBgColor)
      setFillPattern(FillPatternType.SOLID_FOREGROUND)
      setAlignment(HorizontalAlignment.RIGHT)
      setVerticalAlignment(VerticalAlignment.CENTER)
      this.dataFormat = hkdFormat
      setBorderTop(BorderStyle.MEDIUM)
      setBorderBottom(BorderStyle.MEDIUM)
      setBorderLeft(BorderStyle.THIN)
      setBorderRight(BorderStyle.THIN)
    }

    // Fila 0: Título con fecha de exportación
    val titleRow = sheet.createRow(0).apply { heightInPoints = 26f }
    for (col in 0..lastCol) {
      val cell = titleRow.createCell(col)
      if (col == 0) cell.setCellValue(title)
      cell.cellStyle = titleStyle
    }
    sheet.addMergedRegion(CellRangeAddress(0, 0, 0, lastCol))

    // Fila 1: Encabezados en negrita con fondo de color
    val headerRow = sheet.createRow(1).apply { heightInPoints = 24f }
    HEADERS.forEachIndexed { col, heading ->
      val cell = headerRow.createCell(col)
      cell.setCellValue(heading)
      cell.cellStyle = headerStyle
      if (heading.length > maxCharWidths[col]) {
        maxCharWidths[col] = heading.length
      }
    }

    var nextRowIndex = 2
    var sumMxnPrice = 0.0

    if (items.isEmpty()) {
      val emptyRow = sheet.createRow(nextRowIndex++).apply { heightInPoints = 22f }
      for (col in 0..lastCol) {
        val cell = emptyRow.createCell(col)
        if (col == 0) cell.setCellValue(EMPTY_NOTE)
        cell.cellStyle = emptyStyle
      }
      sheet.addMergedRegion(CellRangeAddress(2, 2, 0, lastCol))
    } else {
      items.forEachIndexed { idx, item ->
        val isAlt = idx % 2 == 1
        val textStyle = if (isAlt) oddTextStyle else evenTextStyle
        val moneyStyle = if (isAlt) oddMoneyStyle else evenMoneyStyle
        val jpyStyle = if (isAlt) oddJpyStyle else evenJpyStyle
        val hkdStyle = if (isAlt) oddHkdStyle else evenHkdStyle
        val dateStyle = if (isAlt) oddDateStyle else evenDateStyle

        val isAcquired = item.status == "ACQUIRED"
        val effectiveMxn = if (isAcquired && item.finalPaidAmountMxn != null) {
          item.finalPaidAmountMxn!!
        } else {
          runCatching { convertToMxn(item.price, item.currency) }.getOrDefault(item.price)
        }
        val statusLabel = if (isAcquired) "Comprado" else "Pendiente"
        val estimatedLabel = if (item.releaseDateEstimated) "Sí" else "No"
        val normCurrency = item.currency.trim().uppercase(Locale.US)

        sumMxnPrice += effectiveMxn

        val row = sheet.createRow(nextRowIndex++).apply { heightInPoints = 20f }

        val textValues = mapOf(
          0 to sanitizeExcelPlainText(item.title),
          1 to sanitizeExcelPlainText(item.store),
          2 to sanitizeExcelPlainText(normCurrency),
          7 to sanitizeExcelPlainText(statusLabel),
          8 to sanitizeExcelPlainText(item.url),
          9 to sanitizeExcelPlainText(item.notes),
          10 to sanitizeExcelPlainText(item.imageUrl.orEmpty()),
          11 to sanitizeExcelPlainText(estimatedLabel),
          12 to sanitizeExcelPlainText(item.storeStatus.orEmpty())
        )
        textValues.forEach { (col, value) ->
          val cell = row.createCell(col, CellType.STRING)
          cell.setCellValue(value)
          cell.cellStyle = textStyle
          if (value.length > maxCharWidths[col]) {
            maxCharWidths[col] = value.length
          }
        }

        // Col 5 & 6: Fechas reales en Excel (yyyy-mm-dd) cuando son ISO válidas
        writeDateCell(row, 5, item.preorderDate, dateStyle, textStyle, maxCharWidths)
        writeDateCell(row, 6, item.releaseDate, dateStyle, textStyle, maxCharWidths)

        // Col 3: Precio en moneda origen (¥#,##0 para JPY, "HK$"#,##0.00 para HKD)
        val priceCell = row.createCell(3)
        priceCell.setCellValue(item.price)
        priceCell.cellStyle = when (normCurrency) {
          "JPY" -> jpyStyle
          "HKD" -> hkdStyle
          else -> moneyStyle
        }
        val formattedPriceLen = when (normCurrency) {
          "JPY" -> "¥${"%,.0f".format(Locale.US, item.price)}".length
          "HKD" -> "HK\$${"%,.2f".format(Locale.US, item.price)}".length
          else -> "$${"%,.2f".format(Locale.US, item.price)}".length
        }
        if (formattedPriceLen > maxCharWidths[3]) maxCharWidths[3] = formattedPriceLen

        // Col 4: Equivalente / Pagado en MXN
        val mxnCell = row.createCell(4)
        mxnCell.setCellValue(effectiveMxn)
        mxnCell.cellStyle = moneyStyle
        val formattedMxnLen = "$${"%,.2f".format(Locale.US, effectiveMxn)}".length
        if (formattedMxnLen > maxCharWidths[4]) maxCharWidths[4] = formattedMxnLen
      }
    }

    // Fila final de totales: nunca sumar numéricamente divisas mezcladas
    val totalsRow = sheet.createRow(nextRowIndex).apply { heightInPoints = 22f }
    val countText = "Total: ${items.size} ${if (items.size == 1) "elemento" else "elementos"}"
    val sumsByCurrency = items
      .groupBy { it.currency.trim().uppercase(Locale.US).ifBlank { "MXN" } }
      .mapValues { (_, list) -> list.sumOf { it.price } }

    val currencySummary = when {
      items.isEmpty() -> "MXN"
      sumsByCurrency.size == 1 -> sumsByCurrency.keys.first()
      else -> "Mixta"
    }

    for (col in 0..lastCol) {
      val cell = totalsRow.createCell(col)
      when (col) {
        0 -> {
          cell.setCellValue(countText)
          cell.cellStyle = totalsLabelStyle
          if (countText.length > maxCharWidths[0]) maxCharWidths[0] = countText.length
        }
        2 -> {
          cell.setCellValue(currencySummary)
          cell.cellStyle = totalsLabelStyle
          if (currencySummary.length > maxCharWidths[2]) maxCharWidths[2] = currencySummary.length
        }
        3 -> {
          when {
            items.isEmpty() -> {
              cell.setCellValue(0.0)
              cell.cellStyle = totalsMoneyStyle
            }
            sumsByCurrency.size == 1 -> {
              val onlyCurr = sumsByCurrency.keys.first()
              val onlyTotal = sumsByCurrency.values.first()
              cell.setCellValue(onlyTotal)
              cell.cellStyle = when (onlyCurr) {
                "JPY" -> totalsJpyStyle
                "HKD" -> totalsHkdStyle
                else -> totalsMoneyStyle
              }
              val len = when (onlyCurr) {
                "JPY" -> "¥${"%,.0f".format(Locale.US, onlyTotal)}".length
                "HKD" -> "HK\$${"%,.2f".format(Locale.US, onlyTotal)}".length
                else -> "$${"%,.2f".format(Locale.US, onlyTotal)}".length
              }
              if (len > maxCharWidths[3]) maxCharWidths[3] = len
            }
            else -> {
              val multiSummary = sumsByCurrency.entries.joinToString(" | ") { (curr, total) ->
                if (curr == "JPY") {
                  "$curr ${"%,.0f".format(Locale.US, total)}"
                } else {
                  "$curr ${"%,.2f".format(Locale.US, total)}"
                }
              }
              cell.setCellValue(multiSummary)
              cell.cellStyle = totalsLabelStyle
              if (multiSummary.length > maxCharWidths[3]) maxCharWidths[3] = multiSummary.length
            }
          }
        }
        4 -> {
          cell.setCellValue(sumMxnPrice)
          cell.cellStyle = totalsMoneyStyle
          val len = "$${"%,.2f".format(Locale.US, sumMxnPrice)}".length
          if (len > maxCharWidths[4]) maxCharWidths[4] = len
        }
        else -> cell.cellStyle = totalsLabelStyle
      }
    }

    // Ancho automático calculado por longitud máxima sin usar java.awt.font (seguro en Android)
    for (col in 0..lastCol) {
      val targetChars = (maxCharWidths[col] + 4).coerceIn(12, 48)
      sheet.setColumnWidth(col, targetChars * 256)
    }
  }

  private fun writeDateCell(
    row: org.apache.poi.ss.usermodel.Row,
    col: Int,
    rawDate: String,
    dateStyle: XSSFCellStyle,
    textStyle: XSSFCellStyle,
    maxCharWidths: IntArray
  ) {
    val clean = rawDate.trim()
    val parsedLocalDate = parseStrictIsoLocalDate(clean)
    when {
      parsedLocalDate != null -> {
        val cell = row.createCell(col)
        cell.setCellValue(parsedLocalDate)
        cell.cellStyle = dateStyle
        if (10 > maxCharWidths[col]) maxCharWidths[col] = 10
      }
      clean.isBlank() -> {
        val cell = row.createCell(col, CellType.BLANK)
        cell.cellStyle = textStyle
      }
      else -> {
        val safe = sanitizeExcelPlainText(clean)
        val cell = row.createCell(col, CellType.STRING)
        cell.setCellValue(safe)
        cell.cellStyle = textStyle
        if (safe.length > maxCharWidths[col]) maxCharWidths[col] = safe.length
      }
    }
  }

  private fun parseStrictIsoLocalDate(raw: String): LocalDate? {
    if (!FinancialEnums.isValidStrictIsoDate(raw)) return null
    return runCatching { LocalDate.parse(raw) }.getOrNull()
  }

  private fun createDataStyle(
    workbook: XSSFWorkbook,
    isAlt: Boolean,
    altBgColor: XSSFColor,
    numericFormat: Short?,
    alignment: HorizontalAlignment = if (numericFormat != null) HorizontalAlignment.RIGHT else HorizontalAlignment.LEFT
  ): XSSFCellStyle {
    val font = workbook.createFont().apply {
      fontHeightInPoints = 10
      color = IndexedColors.BLACK.index
    }
    return workbook.createCellStyle().apply {
      setFont(font)
      if (isAlt) {
        setFillForegroundColor(altBgColor)
        setFillPattern(FillPatternType.SOLID_FOREGROUND)
      }
      setAlignment(alignment)
      setVerticalAlignment(VerticalAlignment.CENTER)
      if (numericFormat != null) {
        dataFormat = numericFormat
      }
      applyThinBorders(this)
    }
  }

  private fun applyThinBorders(style: XSSFCellStyle) {
    style.setBorderTop(BorderStyle.THIN)
    style.setBorderBottom(BorderStyle.THIN)
    style.setBorderLeft(BorderStyle.THIN)
    style.setBorderRight(BorderStyle.THIN)
    style.topBorderColor = IndexedColors.GREY_25_PERCENT.index
    style.bottomBorderColor = IndexedColors.GREY_25_PERCENT.index
    style.leftBorderColor = IndexedColors.GREY_25_PERCENT.index
    style.rightBorderColor = IndexedColors.GREY_25_PERCENT.index
  }
}
