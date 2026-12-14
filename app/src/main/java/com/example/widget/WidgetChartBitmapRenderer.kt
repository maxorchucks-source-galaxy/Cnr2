package com.example.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.example.data.local.AccountEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.FinancialEngine
import com.example.domain.toPesos
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

/**
 * Renderizador estático a Bitmap para módulos gráficos de RemoteViews (sin Canvas Compose en launcher):
 * - Gráfica de gastos de los últimos 7 / 30 días usando `FinancialEngine.categorizeForMetrics`.
 * - Cuadrícula mensual de calendario marcando días de corte, límite de pago y obligaciones programadas.
 */
object WidgetChartBitmapRenderer {

  fun renderRecentExpenseBarsBitmap(
    movements: List<MovementEntity>,
    skin: WidgetSkin,
    daysCount: Int = 7,
    widthPx: Int = 360,
    heightPx: Int = 130,
    today: LocalDate = FinancialEngine.todayLocalDate(),
    accounts: List<AccountEntity> = emptyList()
  ): Bitmap {
    val bmp = Bitmap.createBitmap(widthPx.coerceAtLeast(120), heightPx.coerceAtLeast(64), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)

    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = skin.cardSurfaceHex
      style = Paint.Style.FILL
    }
    canvas.drawRoundRect(RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat()), 18f, 18f, bgPaint)

    val bucketDates = (0 until daysCount).map { offset ->
      today.minusDays((daysCount - 1 - offset).toLong())
    }
    val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    val isoSet = bucketDates.mapIndexed { idx, d -> d.format(dateFormatter) to idx }.toMap()
    val dailyExpenseCents = LongArray(daysCount)
    val accountsById = accounts.associateBy { it.id }.takeIf { it.isNotEmpty() }

    for (m in movements) {
      val idx = isoSet[m.date] ?: continue
      val metric = FinancialEngine.categorizeForMetrics(m, accountsById)
      if (metric.countsAsExpense) {
        dailyExpenseCents[idx] += metric.amountCents
      }
    }

    val maxCents = max(1L, dailyExpenseCents.maxOrNull() ?: 0L)
    val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = skin.chartBarHex
      style = Paint.Style.FILL
    }
    val emptyBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = skin.secondaryTextHex
      alpha = 60
      style = Paint.Style.FILL
    }
    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = skin.secondaryTextHex
      textSize = 20f
      textAlign = Paint.Align.CENTER
    }
    val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = skin.primaryTextHex
      textSize = 22f
      isFakeBoldText = true
    }

    val totalRecentPesos = dailyExpenseCents.sum().toPesos()
    canvas.drawText("Gastos ${daysCount}d: ${FinancialEngine.money0(totalRecentPesos)}", 14f, 26f, headerPaint)

    val chartTop = 38f
    val chartBottom = heightPx - 26f
    val usableHeight = (chartBottom - chartTop).coerceAtLeast(24f)
    val slotW = (widthPx - 24f) / daysCount.coerceAtLeast(1)
    val barW = (slotW * 0.56f).coerceAtLeast(8f)

    for (i in 0 until daysCount) {
      val centerX = 12f + slotW * i + slotW / 2f
      val fraction = dailyExpenseCents[i].toFloat() / maxCents.toFloat()
      val barH = if (dailyExpenseCents[i] > 0L) max(8f, usableHeight * fraction) else 6f
      val rect = RectF(
        centerX - barW / 2f,
        chartBottom - barH,
        centerX + barW / 2f,
        chartBottom
      )
      canvas.drawRoundRect(rect, 6f, 6f, if (dailyExpenseCents[i] > 0L) barPaint else emptyBarPaint)
      val dayLabel = String.format(Locale.US, "%02d", bucketDates[i].dayOfMonth)
      canvas.drawText(dayLabel, centerX, heightPx - 6f, labelPaint)
    }

    return bmp
  }

  fun renderMiniCalendarBitmap(
    accounts: List<AccountEntity>,
    obligations: List<ObligationEntity>,
    skin: WidgetSkin,
    widthPx: Int = 360,
    heightPx: Int = 150,
    today: LocalDate = FinancialEngine.todayLocalDate()
  ): Bitmap {
    val bmp = Bitmap.createBitmap(widthPx.coerceAtLeast(160), heightPx.coerceAtLeast(100), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)

    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = skin.cardSurfaceHex
      style = Paint.Style.FILL
    }
    canvas.drawRoundRect(RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat()), 18f, 18f, bgPaint)

    val ym = YearMonth.from(today)
    val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = skin.primaryTextHex
      textSize = 22f
      isFakeBoldText = true
    }
    val monthNames = listOf(
      "Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio",
      "Julio", "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre"
    )
    val monthTitle = "${monthNames[(ym.monthValue - 1).coerceIn(0, 11)]} ${ym.year}"
    canvas.drawText(monthTitle, 14f, 25f, headerPaint)

    val paymentDays = mutableSetOf<Int>()
    val cutoffDays = mutableSetOf<Int>()
    accounts.filter { it.status != "CANCELLED" && it.type == "CREDIT" }.forEach { acc ->
      acc.cutoffDay?.let { cutoffDays.add(FinancialEngine.resolveEffectiveDayOfMonth(ym, it)) }
      paymentDays.addAll(FinancialEngine.creditCardCalendarPaymentDaysInMonth(acc, ym))
    }
    val accountsById = accounts.associateBy { it.id }
    val dateFmt = DateTimeFormatter.ISO_LOCAL_DATE
    for (day in 1..ym.lengthOfMonth()) {
      val iso = ym.atDay(day).format(dateFmt)
      for (ob in obligations) {
        val linkedAcc = ob.linkedAccountId?.let { accountsById[it] }
        if (FinancialEngine.isCreditCardMsiObligation(ob, linkedAcc)) continue
        if (FinancialEngine.isObligationDueInPeriod(ob, iso, excludeAlreadyPaid = false)) {
          if (ob.isCutoffNotice) cutoffDays.add(day) else paymentDays.add(day)
        }
      }
    }

    val dowLabels = listOf("D", "L", "M", "M", "J", "V", "S")
    val cellW = (widthPx - 20f) / 7f
    val startY = 44f
    val rowH = ((heightPx - startY - 6f) / 7f).coerceAtLeast(12f)

    val dowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = skin.secondaryTextHex
      textSize = 15f
      textAlign = Paint.Align.CENTER
      isFakeBoldText = true
    }
    dowLabels.forEachIndexed { idx, l ->
      canvas.drawText(l, 10f + cellW * idx + cellW / 2f, startY, dowPaint)
    }

    val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = skin.primaryTextHex
      textSize = 16f
      textAlign = Paint.Align.CENTER
    }
    val todayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = skin.accentTextHex
      alpha = 70
      style = Paint.Style.FILL
    }
    val payDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = skin.positiveTextHex
      style = Paint.Style.FILL
    }
    val cutoffDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = skin.warningHex
      style = Paint.Style.FILL
    }

    val firstDow = FinancialEngine.dayOfWeekZeroSunday(ym.atDay(1)) // 0=Dom..6=Sab
    for (day in 1..ym.lengthOfMonth()) {
      val slot = firstDow + (day - 1)
      val col = slot % 7
      val row = slot / 7
      val cx = 10f + cellW * col + cellW / 2f
      val cy = startY + (row + 1) * rowH

      if (day == today.dayOfMonth) {
        canvas.drawCircle(cx, cy - 5f, 11f, todayPaint)
      }
      canvas.drawText(day.toString(), cx, cy, dayPaint)
      if (day in paymentDays) {
        canvas.drawCircle(cx - 4f, cy + 5f, 3f, payDotPaint)
      }
      if (day in cutoffDays) {
        canvas.drawCircle(cx + 4f, cy + 5f, 3f, cutoffDotPaint)
      }
    }
    return bmp
  }
}
