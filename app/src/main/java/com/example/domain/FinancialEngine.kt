package com.example.domain

// PROHIBIDO: Double para dinero — usar Cents

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.example.data.local.AccountCategoryEntity
import com.example.data.local.AccountEntity
import com.example.data.local.BudgetEntity
import com.example.data.local.CreditCardPaymentReceiptEntity
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class AppScreen(val route: String, val title: String, val group: String) {
  DASHBOARD("DASHBOARD", "Inicio", "PRINCIPAL"),
  NOTIFICATIONS("NOTIFICATIONS", "Notificaciones", "PRINCIPAL"),
  AICOPILOT("AICOPILOT", "Copiloto IA", "PRINCIPAL"),
  ACCOUNTS("ACCOUNTS", "Cuentas y préstamos", "PRINCIPAL"),
  OBLIGATIONS("OBLIGATIONS", "Pagos programados", "PRINCIPAL"),
  MOVEMENTS("MOVEMENTS", "Movimientos", "PRINCIPAL"),
  CHARTS("CHARTS", "Gráficos", "ANÁLISIS Y METAS"),
  BUDGET("BUDGET", "Presupuesto 50/30/20", "ANÁLISIS Y METAS"),
  GOALS("GOALS", "Metas de ahorro", "ANÁLISIS Y METAS"),
  WISHLIST("WISHLIST", "Preventas y Deseos", "ANÁLISIS Y METAS"),
  CURRENCY_HISTORY("CURRENCY_HISTORY", "Mercado de Divisas", "ANÁLISIS Y METAS"),
  CALENDAR("CALENDAR", "Calendario", "ANÁLISIS Y METAS"),
  COACH("COACH", "Asesor financiero", "HERRAMIENTAS"),
  CATEGORY_MANAGER("CATEGORY_MANAGER", "Gestor de categorías", "HERRAMIENTAS"),
  DATA("DATA", "Respaldo y datos", "HERRAMIENTAS"),
  SETTINGS("SETTINGS", "Ajustes", "HERRAMIENTAS")
}

/**
 * Fase 2 (Sección 4.2.1): Clasificación canónica única de movimientos para métricas,
 * Dashboard, Gráficos, Presupuesto 50/30/20 y Asesor Financiero.
 * - `INCOME`: Ingresos ordinarios (`type == "INCOME"`).
 * - `EXPENSE`: Gastos ordinarios (`type == "EXPENSE"`).
 * - `DEBT_PAYMENT`: Abonos a tarjetas/préstamos (`type == "CREDIT_PAYMENT"`). Cuenta dentro del gasto
 *   de deuda del mes (`expM`, `debtPayments` y `byCat`) para que los abonos siempre sean visibles.
 * - `SAVING`: Aportes a metas de ahorro (`type == "SAVING"`).
 * - `TRANSFER`: Transferencias entre cuentas propias (`type == "TRANSFER"`). Se muestran por separado.
 * - `ADJUST`: Conciliaciones/ajustes manuales (`type == "ADJUST"`). Se muestran por separado.
 */
enum class MetricsFlowKind {
  INCOME,
  EXPENSE,
  DEBT_PAYMENT,
  SAVING,
  TRANSFER,
  ADJUST
}

@Immutable
data class CategorizedMovementMetric(
  val kind: MetricsFlowKind,
  val amountCents: Cents,
  val normalizedCategoryKey: String,
  val displayCategory: String,
  val countsAsIncome: Boolean,
  val countsAsExpense: Boolean,
  val countsAsDebtPayment: Boolean,
  val countsAsSaving: Boolean,
  val countsAsTransfer: Boolean,
  val countsAsAdjust: Boolean
)

@Immutable
data class ScoreBreakdown(
  val pillarSavings: Int = 10,
  val pillarLiquidity: Int = 10,
  val pillarUtilization: Int = 10,
  val pillarPunctuality: Int = 10,
  val pillarBudget: Int = 10
) {
  val totalScore: Int
    get() = (pillarSavings + pillarLiquidity + pillarUtilization + pillarPunctuality + pillarBudget).coerceIn(0, 100)
  val savingsPoints: Int get() = pillarSavings
  val liquidityPoints: Int get() = pillarLiquidity
  val debtPoints: Int get() = pillarUtilization
  val emergenciesAndGoalsPoints: Int get() = pillarPunctuality
  val budgetPoints: Int get() = pillarBudget
}

@Immutable
data class SingleDebtAmortizationResult(
  val months: Int,
  val totalInterest: Double,
  val paidOff: Boolean
)

@Immutable
data class AvalancheSimulationResult(
  val monthsWithoutExtra: Int,
  val monthsWithExtra: Int,
  val savedMonths: Int,
  val totalInterestWithoutExtra: Double,
  val totalInterestWithExtra: Double,
  val interestSaved: Double,
  val firstMonthInterest: Double,
  val totalMonthlyPayment: Double,
  val neverPaysOff: Boolean,
  val minPaymentNeededToAmortize: Double
)

@Immutable
data class InstallmentProgress(
  val totalInstallments: Int,
  val paidInstallments: Int,
  val remainingInstallments: Int,
  val remainingBalance: Double,
  val lastPartialInstallmentAmount: Double
)

@Immutable
data class MonthBarData(
  val ym: String,
  val label: String,
  val inc: Double,
  val exp: Double
)

@Immutable
data class ObligationWithDue(
  val obligation: ObligationEntity,
  val due: String,
  val days: Int,
  val paid: Boolean,
  val dueDayAdjustmentLabel: String? = null
)

@Immutable
data class CreditCardDebtBreakdown(
  val accountId: String,
  val revolvingBalanceCents: Cents = 0L,
  val msiRemainingCents: Cents = 0L,
  val msiMonthlyChargeCents: Cents = 0L,
  val totalDebtCents: Cents = 0L,
  val creditLimitCents: Cents = 0L,
  val availableCreditCents: Cents = 0L,
  val activeMsiCount: Int = 0,
  val utilizationPct: Double = 0.0,
  val displayUtilizationPct: Double = 0.0,
  val unconsumedPartialMsiCents: Cents = 0L
) {
  val revolvingBalance: Double get() = revolvingBalanceCents.toPesos()
  val msiRemaining: Double get() = msiRemainingCents.toPesos()
  val msiMonthlyCharge: Double get() = msiMonthlyChargeCents.toPesos()
  val totalDebt: Double get() = totalDebtCents.toPesos()
  val availableCredit: Double get() = availableCreditCents.toPesos()
  val unconsumedPartialMsi: Double get() = unconsumedPartialMsiCents.toPesos()
}

@Immutable
data class InstallmentPlanSplit(
  val totalPlanCents: Cents,
  val installments: Int,
  val monthlyBaseCents: Cents,
  val residualCents: Cents,
  val lastInstallmentCents: Cents
) {
  val totalPlan: Double get() = totalPlanCents.toPesos()
  val monthlyBase: Double get() = monthlyBaseCents.toPesos()
  val residual: Double get() = residualCents.toPesos()
  val lastInstallment: Double get() = lastInstallmentCents.toPesos()
}

/**
 * Auditoría bancaria (Bloques 1.2 & 3.1) — Única fuente de verdad del estado de cuenta de una tarjeta CREDIT.
 * Separa exactamente:
 * - Saldo facturado al corte actual (`billedRevolvingCents`) vs revolvente post-corte por facturar (`unbilledRevolvingCents`),
 * - Cargo MSI/meses exigible en el ciclo actual (`msiPeriodChargeCents`) vs el del próximo corte (`nextCycleMsiChargeCents`),
 * - Pago para no generar intereses (`paymentNoInterestCents`), pago mínimo (`minimumPaymentCents`),
 * - Estimado del próximo estado de cuenta (`nextStatementEstimateCents = unbilledRevolvingCents + nextCycleMsiChargeCents`),
 * - Deuda total (`totalDebtCents`) y crédito disponible (`availableCreditCents`).
 */
@Immutable
data class CreditCardStatementSummary(
  val accountId: String,
  val revolvingTotalCents: Cents = 0L,
  val purchasesSinceCutoffCents: Cents = 0L,
  val unbilledRevolvingCents: Cents = 0L,
  val billedRevolvingCents: Cents = 0L,
  val msiPeriodChargeCents: Cents = 0L,
  val paymentNoInterestCents: Cents = 0L,
  val minimumPaymentCents: Cents = 0L,
  val nextCycleMsiChargeCents: Cents = 0L,
  val nextStatementEstimateCents: Cents = 0L,
  val msiRemainingPrincipalCents: Cents = 0L,
  val totalDebtCents: Cents = 0L,
  val availableCreditCents: Cents = 0L,
  val creditLimitCents: Cents = 0L,
  val rawUtilizationPct: Double = 0.0,
  val displayUtilizationPct: Double = 0.0,
  val lastCutoffDateIso: String = "",
  val nextCutoffDateIso: String = "",
  val currentPaymentDueDateIso: String = "",
  val nextCyclePaymentDueDateIso: String = "",
  val statementCycleKey: String = "",
  val eligibleMsiObligations: List<ObligationEntity> = emptyList(),
  val unconsumedPartialMsiCents: Cents = 0L
) {
  val revolvingTotal: Double get() = revolvingTotalCents.toPesos()
  val purchasesSinceCutoff: Double get() = purchasesSinceCutoffCents.toPesos()
  val unbilledRevolving: Double get() = unbilledRevolvingCents.toPesos()
  val billedRevolving: Double get() = billedRevolvingCents.toPesos()
  val msiPeriodCharge: Double get() = msiPeriodChargeCents.toPesos()
  val paymentNoInterest: Double get() = paymentNoInterestCents.toPesos()
  val minimumPayment: Double get() = minimumPaymentCents.toPesos()
  val nextCycleMsiCharge: Double get() = nextCycleMsiChargeCents.toPesos()
  val nextStatementEstimate: Double get() = nextStatementEstimateCents.toPesos()
  val msiRemainingPrincipal: Double get() = msiRemainingPrincipalCents.toPesos()
  val totalDebt: Double get() = totalDebtCents.toPesos()
  val availableCredit: Double get() = availableCreditCents.toPesos()
  val unconsumedPartialMsi: Double get() = unconsumedPartialMsiCents.toPesos()
}

@Immutable
data class FinancialMetrics(
  val activeAccounts: List<AccountEntity> = emptyList(),
  val cancelledAccounts: List<AccountEntity> = emptyList(),
  val liquid: Double = 0.0,
  val debtCards: Double = 0.0,
  val debtCardsRevolving: Double = 0.0,
  val debtCardsMsi: Double = 0.0,
  val creditCardBreakdowns: Map<String, CreditCardDebtBreakdown> = emptyMap(),
  val creditCardStatements: Map<String, CreditCardStatementSummary> = emptyMap(),
  val debtLoans: Double = 0.0,
  val debt: Double = 0.0,
  val goalsSaved: Double = 0.0,
  val netWorth: Double = 0.0,
  val creditLimit: Double = 0.0,
  val utilization: Double = 0.0,
  val displayUtilization: Double = 0.0,
  val interestMonthly: Double = 0.0,
  val effectiveInterestMonthly: Double = 0.0,
  val interestAnnualEffective: Double = 0.0,
  val effectiveAnnualRatePct: Double = 0.0,
  val incM: Double = 0.0,
  val expM: Double = 0.0,
  val savM: Double = 0.0,
  val debtPaymentsM: Double = 0.0,
  val transferM: Double = 0.0,
  val adjustM: Double = 0.0,
  val avgMonthlyExpense: Double = 0.0,
  val avgMonthlyIncome3M: Double = 0.0,
  val hasSufficientExpenseData: Boolean = false,
  val byCat: List<Pair<String, Double>> = emptyList(),
  val months6: List<MonthBarData> = emptyList(),
  val overdue: List<ObligationWithDue> = emptyList(),
  val next14: List<ObligationWithDue> = emptyList(),
  val upcomingExp: Double = 0.0,
  val upcomingInc: Double = 0.0,
  val projectedEOM: Double = 0.0,
  val savingsRate: Double = 0.0,
  val freeCashflowRate: Double = 0.0,
  val explicitGoalSavingsRate: Double = 0.0,
  val emergencyMonths: Double = 0.0,
  val scoreBreakdown: ScoreBreakdown = ScoreBreakdown(),
  val score: Int = 50
)

@Immutable
data class AdviceItem(
  val level: String, // "danger", "warn", "info", "good"
  val title: String,
  val body: String,
  val ctaText: String? = null,
  val ctaScreen: AppScreen? = null
)

object FinancialEngine {

  const val MSI_PLAN_TRACE_RECEIPT_PREFIX = "SYSTEM_MSI_TRACE"
  const val MSI_PLAN_TRACE_RECEIPT_NEW = "SYSTEM_MSI_TRACE|NEW"
  const val MSI_PLAN_TRACE_RECEIPT_DEFERRED = "SYSTEM_MSI_TRACE|DEFERRED"

  fun isInstallmentPlanTraceMovement(mov: MovementEntity): Boolean {
    val r = mov.receipt ?: return false
    return r.startsWith(MSI_PLAN_TRACE_RECEIPT_PREFIX)
  }

  fun isDeferredInstallmentTraceMovement(mov: MovementEntity): Boolean {
    val r = mov.receipt ?: return false
    return r.startsWith(MSI_PLAN_TRACE_RECEIPT_DEFERRED)
  }

  val EXPENSE_CATEGORIES = listOf(
    "Vivienda",
    "Alimentación",
    "Transporte",
    "Servicios",
    "Salud",
    "Educación",
    "Suscripciones",
    "Entretenimiento",
    "Compras",
    "Deudas / MSI",
    "Crédito departamental",
    "Otros gastos"
  )

  val INCOME_CATEGORIES = listOf(
    "Sueldo",
    "Honorarios / Freelance",
    "Ventas / Negocio",
    "Rendimientos",
    "Otros ingresos"
  )

  val NEEDS_CATS = setOf("Vivienda", "Alimentación", "Transporte", "Servicios", "Salud", "Educación")
  val DEBT_CATS = setOf("Deudas / MSI", "Crédito departamental", "Pago de tarjeta")

  /**
   * Fase 2 (Sección 4.3.1): Porcentajes sugeridos para la regla 50/30/20 que suman exactamente 100%:
   * - Necesidades (50%): Vivienda 25%, Alimentación 12%, Transporte 6%, Servicios 4%, Salud 3% = 50%
   * - Gustos (30%): Entretenimiento 12%, Compras 10%, Suscripciones 8% = 30%
   * - Ahorro y Deuda (20%): Deudas / MSI 10%, Ahorro 10% = 20%
   */
  val SUGGESTED_BUDGET_PERCENTAGES: List<Pair<String, Int>> = listOf(
    // 50% Necesidades
    "Vivienda" to 25,
    "Alimentación" to 12,
    "Transporte" to 6,
    "Servicios" to 4,
    "Salud" to 3,
    // 30% Gustos
    "Entretenimiento" to 12,
    "Compras" to 10,
    "Suscripciones" to 8,
    // 20% Ahorro y Deudas
    "Deudas / MSI" to 10,
    "Ahorro" to 10
  )

  /**
   * Calcula los presupuestos sugeridos (50/30/20 = 100%) en centavos (`Cents`) y reparte
   * cualquier centavo residual por mayor resto para que la suma de las categorías sea
   * exactamente igual al ingreso base al centavo (p. ej. $9,999.00 -> $9,999.00; $3,333.00 -> $3,333.00;
   * $99.99 -> $99.99; $33.33 -> $33.33).
   */
  fun allocateSuggestedBudgets(baseIncome: Double): List<BudgetEntity> {
    val totalCents = max(0L, baseIncome.toCents())
    if (totalCents == 0L) return emptyList()
    val rawShares = SUGGESTED_BUDGET_PERCENTAGES.mapIndexed { idx, (catName, pct) ->
      val exactProduct = totalCents * pct.toLong()
      val baseCents = exactProduct / 100L
      val rem = exactProduct % 100L
      Triple(idx, catName, baseCents to rem)
    }
    val allocated = rawShares.map { it.third.first }.toLongArray()
    var residual = totalCents - allocated.sum()
    val orderByRemainder = rawShares.sortedWith(
      compareByDescending<Triple<Int, String, Pair<Long, Long>>> { it.third.second }
        .thenBy { it.first }
    )
    var i = 0
    while (residual > 0L && orderByRemainder.isNotEmpty()) {
      val targetIdx = orderByRemainder[i % orderByRemainder.size].first
      allocated[targetIdx] += 1L
      residual -= 1L
      i++
    }
    return SUGGESTED_BUDGET_PERCENTAGES.mapIndexed { idx, (catName, _) ->
      BudgetEntity(category = catName, monthlyLimitCents = allocated[idx])
    }
  }

  val BANK_PRESETS = listOf(
    "BBVA", "Banamex", "Banorte", "Santander", "HSBC", "Scotiabank",
    "Nu", "Mercado Pago", "Klar", "Ualá", "Hey Banco", "Inbursa",
    "Banco Azteca", "BanCoppel", "Liverpool", "Suburbia", "Palacio de Hierro",
    "American Express", "RappiCard", "Stori", "DiDi Card", "Efectivo", "Otro"
  )

  private val strictIsoFormatter: DateTimeFormatter = DateTimeFormatter
    .ofPattern("uuuu-MM-dd", Locale.US)
    .withResolverStyle(ResolverStyle.STRICT)

  private val MONTH_LABELS = arrayOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

  /**
   * Zona horaria unificada en toda la aplicación (`ZoneId.systemDefault()`).
   * Evita desfases de 1 día cerca de medianoche entre selectores UTC y fechas locales.
   */
  fun appZoneId(): ZoneId = ZoneId.systemDefault()

  fun uid(): String = UUID.randomUUID().toString().replace("-", "").take(12)

  fun todayLocalDate(): LocalDate = LocalDate.now(appZoneId())

  fun todayISO(): String = todayLocalDate().format(strictIsoFormatter)

  /**
   * Fase 2 (Sección 4.5.5): Valida estrictamente una fecha ISO (`YYYY-MM-DD`),
   * verificando año, mes 1..12 y día real del mes (incluyendo años bisiestos).
   */
  fun parseIsoDateOrNull(dateStr: String?): LocalDate? {
    if (dateStr.isNullOrBlank()) return null
    val trimmed = dateStr.trim()
    if (trimmed.length != 10) return null
    return try {
      LocalDate.parse(trimmed, strictIsoFormatter)
    } catch (_: Exception) {
      null
    }
  }

  fun isValidIsoDate(dateStr: String?): Boolean = parseIsoDateOrNull(dateStr) != null

  /**
   * Convierte milisegundos de un `DatePickerState` (que Material 3 entrega en medianoche UTC)
   * a fecha local ISO sin sufrir desfase de huso horario.
   */
  fun epochMillisFromDatePickerToIso(utcMillis: Long): String {
    val ld = Instant.ofEpochMilli(utcMillis).atZone(ZoneId.of("UTC")).toLocalDate()
    return ld.format(strictIsoFormatter)
  }

  fun ymOf(dateStr: String?): String {
    val parsed = parseIsoDateOrNull(dateStr)
    if (parsed != null) {
      return "%04d-%02d".format(Locale.US, parsed.year, parsed.monthValue)
    }
    if (!dateStr.isNullOrBlank() && Regex("^\\d{4}-(0[1-9]|1[0-2])").containsMatchIn(dateStr.trim())) {
      return dateStr.trim().substring(0, 7)
    }
    throw IllegalArgumentException("Fecha inválida para extraer año-mes (se requiere formato ISO YYYY-MM-DD): '$dateStr'")
  }

  fun ymOfOrNull(dateStr: String?): String? {
    return try {
      ymOf(dateStr)
    } catch (_: IllegalArgumentException) {
      null
    }
  }

  fun money(n: Double): String {
    if (!n.isFinite()) return "$0.00"
    return n.toCents().formatMxn()
  }

  /**
   * Fase 2 (Sección 4.0): `money0()` usa `Long` (`roundToLong()` / `Cents.formatMxn0()`)
   * y nunca se satura en `Int.MAX_VALUE` (2,147,483,647).
   */
  fun money0(n: Double): String {
    if (!n.isFinite()) return "$0"
    return n.toCents().formatMxn0()
  }

  fun moneyCents(cents: Cents): String = cents.formatMxn()

  fun moneyCents0(cents: Cents): String = cents.formatMxn0()

  /**
   * Fase 2 (Sección 4.6.3): Normaliza nombres de categoría ignorando mayúsculas/minúsculas y acentos
   * para agrupar ("Alimentación" == "alimentación" == "ALIMENTACIÓN").
   */
  fun normalizeCategoryKey(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isBlank() || trimmed.startsWith("Sin categor", ignoreCase = true)) {
      return "sin categoria"
    }
    val decomposed = Normalizer.normalize(trimmed.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
  }

  fun canonicalCategoryDisplayName(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isBlank() || trimmed.startsWith("Sin categor", ignoreCase = true)) {
      return "Sin categoría"
    }
    val key = normalizeCategoryKey(trimmed)
    val standard = (EXPENSE_CATEGORIES + INCOME_CATEGORIES + listOf("Ahorro", "Pago de tarjeta", "Transferencia"))
      .firstOrNull { normalizeCategoryKey(it) == key }
    return standard ?: trimmed
  }

  /**
   * Auditoría contable (Bloque 2.1): Única fuente de verdad para clasificar cada movimiento en métricas.
   * - `CREDIT_PAYMENT` hacia una tarjeta `CREDIT` (`canBeUsedForExpense == true`) NO se suma a `expM` ni a
   *   `months6.exp` porque sus consumos ya fueron contabilizados como `EXPENSE` al comprar; se mantiene
   *   `countsAsDebtPayment = true` para reflejar el flujo de caja de pagos de deuda (`debtPaymentsM`).
   * - `CREDIT_PAYMENT` hacia `LOAN` o `DEPARTMENTAL_CREDIT` (`canBeUsedForExpense == false`) SÍ cuenta en
   *   `countsAsExpense = true` y `countsAsDebtPayment = true` porque esas cuentas no admiten compras `EXPENSE`.
   * - `EXPENSE` en categorías de deuda cuenta en `countsAsDebtPayment = true` sin duplicarse.
   * - `TRANSFER` y `ADJUST` se contabilizan por separado y jamás se mezclan con ingresos ni gastos.
   */
  fun categorizeForMetrics(
    mov: MovementEntity,
    accountsById: Map<String, AccountEntity>? = null
  ): CategorizedMovementMetric {
    val dispCat = canonicalCategoryDisplayName(
      if (mov.type == "CREDIT_PAYMENT" && mov.category.isBlank()) "Deudas / MSI" else mov.category
    )
    val normKey = normalizeCategoryKey(dispCat)
    val amt = mov.amountCents
    return when (mov.type) {
      "INCOME" -> CategorizedMovementMetric(
        kind = MetricsFlowKind.INCOME,
        amountCents = max(0L, amt),
        normalizedCategoryKey = normKey,
        displayCategory = dispCat,
        countsAsIncome = amt > 0L,
        countsAsExpense = false,
        countsAsDebtPayment = false,
        countsAsSaving = false,
        countsAsTransfer = false,
        countsAsAdjust = false
      )
      "EXPENSE" -> {
        val isDeferredTrace = isDeferredInstallmentTraceMovement(mov)
        val isDebtCat = dispCat in DEBT_CATS || normKey in setOf("deudas / msi", "credito departamental", "pago de tarjeta")
        CategorizedMovementMetric(
          kind = MetricsFlowKind.EXPENSE,
          amountCents = max(0L, amt),
          normalizedCategoryKey = normKey,
          displayCategory = dispCat,
          countsAsIncome = false,
          countsAsExpense = !isDeferredTrace && amt > 0L,
          countsAsDebtPayment = !isDeferredTrace && amt > 0L && isDebtCat,
          countsAsSaving = false,
          countsAsTransfer = false,
          countsAsAdjust = false
        )
      }
      "CREDIT_PAYMENT" -> {
        val debtCat = if (dispCat == "Sin categoría") "Deudas / MSI" else dispCat
        val targetAcc = mov.toAccountId?.let { accountsById?.get(it) }
        val isNonExpenseDebtAccount = targetAcc != null && !targetAcc.canBeUsedForExpense
        CategorizedMovementMetric(
          kind = MetricsFlowKind.DEBT_PAYMENT,
          amountCents = max(0L, amt),
          normalizedCategoryKey = normalizeCategoryKey(debtCat),
          displayCategory = debtCat,
          countsAsIncome = false,
          countsAsExpense = amt > 0L && isNonExpenseDebtAccount,
          countsAsDebtPayment = amt > 0L,
          countsAsSaving = false,
          countsAsTransfer = false,
          countsAsAdjust = false
        )
      }
      "SAVING" -> CategorizedMovementMetric(
        kind = MetricsFlowKind.SAVING,
        amountCents = max(0L, amt),
        normalizedCategoryKey = normKey,
        displayCategory = if (dispCat == "Sin categoría") "Ahorro" else dispCat,
        countsAsIncome = false,
        countsAsExpense = false,
        countsAsDebtPayment = false,
        countsAsSaving = amt > 0L,
        countsAsTransfer = false,
        countsAsAdjust = false
      )
      "TRANSFER" -> CategorizedMovementMetric(
        kind = MetricsFlowKind.TRANSFER,
        amountCents = max(0L, amt),
        normalizedCategoryKey = normKey,
        displayCategory = if (dispCat == "Sin categoría") "Transferencia" else dispCat,
        countsAsIncome = false,
        countsAsExpense = false,
        countsAsDebtPayment = false,
        countsAsSaving = false,
        countsAsTransfer = amt > 0L,
        countsAsAdjust = false
      )
      "ADJUST" -> CategorizedMovementMetric(
        kind = MetricsFlowKind.ADJUST,
        amountCents = amt,
        normalizedCategoryKey = normKey,
        displayCategory = dispCat,
        countsAsIncome = false,
        countsAsExpense = false,
        countsAsDebtPayment = false,
        countsAsSaving = false,
        countsAsTransfer = false,
        countsAsAdjust = amt != 0L
      )
      else -> CategorizedMovementMetric(
        kind = MetricsFlowKind.EXPENSE,
        amountCents = max(0L, amt),
        normalizedCategoryKey = normKey,
        displayCategory = dispCat,
        countsAsIncome = false,
        countsAsExpense = false,
        countsAsDebtPayment = false,
        countsAsSaving = false,
        countsAsTransfer = false,
        countsAsAdjust = false
      )
    }
  }

  /**
   * Fase 2 (Sección 4.3.2): Cálculo reconciliado del bloque 20% Ahorro y Pago de Deuda sin duplicar el ahorro.
   * `savingsAndDebt = savM + debtPayments + max(0, incM - expM - savM)`
   * Nota: si `debtPayments` ya está incluido dentro de `expM`, `incM - expM - savM` es el excedente líquido libre
   * después de todos los gastos (incluidos pagos de deuda) y después de los apartados a metas (`savM`).
   */
  fun computeSavingsAndDebtBucketCents(
    incMCents: Cents,
    expMCents: Cents,
    savMCents: Cents,
    debtPaymentsCents: Cents
  ): Cents {
    val unallocatedSurplus = max(0L, incMCents - expMCents - savMCents)
    return savMCents + debtPaymentsCents + unallocatedSurplus
  }

  fun computeSavingsAndDebtBucket(
    incM: Double,
    expM: Double,
    savM: Double,
    debtPayments: Double
  ): Double {
    return computeSavingsAndDebtBucketCents(
      incMCents = incM.toCents(),
      expMCents = expM.toCents(),
      savMCents = savM.toCents(),
      debtPaymentsCents = debtPayments.toCents()
    ).toPesos()
  }

  /**
   * Fase 2 (Sección 4.2.4): Tasa efectiva anual con capitalización mensual a partir de APR nominal:
   * `TEA = (1 + (apr/100)/12)^12 - 1`.
   * Ejemplo: APR 60% -> (1 + 0.05)^12 - 1 = 79.5856% (~79.6%).
   */
  fun effectiveAnnualRateFromNominal(aprPct: Double): Double {
    if (!aprPct.isFinite() || aprPct <= 0.0) return 0.0
    val monthlyRate = (aprPct / 100.0) / 12.0
    return ((1.0 + monthlyRate).pow(12.0) - 1.0) * 100.0
  }

  /**
   * Fase 2 (Sección 4.4.5): Calcula cuotas restantes y saldo real considerando última cuota parcial.
   */
  fun remainingInstallments(
    totalOriginal: Double,
    currentBalance: Double,
    monthlyPayment: Double
  ): InstallmentProgress {
    val origCents = max(0L, totalOriginal.toCents())
    val balCents = max(0L, currentBalance.toCents())
    val monthlyCents = max(0L, monthlyPayment.toCents())
    if (monthlyCents <= 0L) {
      return InstallmentProgress(
        totalInstallments = 0,
        paidInstallments = 0,
        remainingInstallments = 0,
        remainingBalance = balCents.toPesos(),
        lastPartialInstallmentAmount = 0.0
      )
    }
    val effectiveOrig = max(origCents, balCents)
    val totalInst = ceil(effectiveOrig.toDouble() / monthlyCents.toDouble()).toInt().coerceAtLeast(1)
    val remInst = if (balCents == 0L) 0 else ceil(balCents.toDouble() / monthlyCents.toDouble()).toInt().coerceAtLeast(1)
    val paidInst = (totalInst - remInst).coerceIn(0, totalInst)
    val remainderCents = balCents % monthlyCents
    val lastInstallmentCents = if (balCents == 0L) 0L else if (remainderCents == 0L) monthlyCents else remainderCents
    return InstallmentProgress(
      totalInstallments = totalInst,
      paidInstallments = paidInst,
      remainingInstallments = remInst,
      remainingBalance = balCents.toPesos(),
      lastPartialInstallmentAmount = lastInstallmentCents.toPesos()
    )
  }

  /**
   * Fase 2 (Sección 4.4.2): Simulador de liquidación de deudas (Método Avalancha) con amortización
   * real mes a mes: `interes = saldo * (apr/100/12)`, `capital = pago - interes`, `saldo -= capital`,
   * hasta saldar o hasta 600 meses.
   */
  fun simulateDebtAvalanche(
    debtAccounts: List<AccountEntity>,
    extraMonthlyPayment: Double
  ): AvalancheSimulationResult {
    val activeDebts = debtAccounts
      .filter { it.status != "CANCELLED" && it.isDebtType && it.balanceCents > 0L }
      .sortedByDescending { it.apr ?: 0.0 }

    if (activeDebts.isEmpty()) {
      return AvalancheSimulationResult(
        monthsWithoutExtra = 0,
        monthsWithExtra = 0,
        savedMonths = 0,
        totalInterestWithoutExtra = 0.0,
        totalInterestWithExtra = 0.0,
        interestSaved = 0.0,
        firstMonthInterest = 0.0,
        totalMonthlyPayment = 0.0,
        neverPaysOff = false,
        minPaymentNeededToAmortize = 0.0
      )
    }

    val baseMinPayment = activeDebts.sumOf { acc ->
      (acc.monthlyPayment?.takeIf { it > 0.0 }) ?: max(500.0, acc.balance * 0.05)
    }
    val extraClean = max(0.0, if (extraMonthlyPayment.isFinite()) extraMonthlyPayment else 0.0)
    val totalPayment = baseMinPayment + extraClean

    val firstMonthInterest = activeDebts.sumOf { acc ->
      val apr = max(0.0, acc.apr ?: 0.0)
      if (acc.balance > 0.0 && apr > 0.0) acc.balance * (apr / 100.0 / 12.0) else 0.0
    }

    fun runSchedule(monthlyBudget: Double): Pair<Int, Double> {
      val balances = activeDebts.map { it.balance }.toDoubleArray()
      val aprs = activeDebts.map { max(0.0, it.apr ?: 0.0) }.toDoubleArray()
      val minPayments = activeDebts.map { acc ->
        (acc.monthlyPayment?.takeIf { it > 0.0 }) ?: max(500.0, acc.balance * 0.05)
      }.toDoubleArray()

      var months = 0
      var cumulativeInterest = 0.0

      while (months < 600 && balances.any { it > 0.005 }) {
        months++
        var remainingBudget = monthlyBudget

        // 1. Capitalizar interés del mes en cada deuda activa
        for (i in balances.indices) {
          if (balances[i] > 0.005 && aprs[i] > 0.0) {
            val monthlyInt = balances[i] * (aprs[i] / 100.0 / 12.0)
            balances[i] += monthlyInt
            cumulativeInterest += monthlyInt
          }
        }

        // 2. Cubrir pagos mínimos de cada cuenta
        for (i in balances.indices) {
          if (balances[i] > 0.005 && remainingBudget > 0.0) {
            val pay = min(remainingBudget, min(balances[i], minPayments[i]))
            balances[i] -= pay
            remainingBudget -= pay
          }
        }

        // 3. Dirigir todo el excedente (Avalancha) a la deuda con mayor APR aún con saldo
        for (i in balances.indices) {
          if (balances[i] > 0.005 && remainingBudget > 0.0) {
            val pay = min(remainingBudget, balances[i])
            balances[i] -= pay
            remainingBudget -= pay
          }
        }
      }
      return months to cumulativeInterest
    }

    val (monthsBase, interestBase) = runSchedule(baseMinPayment)
    val (monthsExtra, interestExtra) = runSchedule(totalPayment)
    val neverPays = totalPayment <= firstMonthInterest + 0.01 || monthsExtra >= 600

    return AvalancheSimulationResult(
      monthsWithoutExtra = monthsBase,
      monthsWithExtra = monthsExtra,
      savedMonths = max(0, monthsBase - monthsExtra),
      totalInterestWithoutExtra = interestBase,
      totalInterestWithExtra = interestExtra,
      interestSaved = max(0.0, interestBase - interestExtra),
      firstMonthInterest = firstMonthInterest,
      totalMonthlyPayment = totalPayment,
      neverPaysOff = neverPays,
      minPaymentNeededToAmortize = ceil(firstMonthInterest + 10.0)
    )
  }

  /**
   * Simulador directo para una sola deuda con saldo, pago mensual fijo y APR nominal:
   * devuelve `SingleDebtAmortizationResult(months, totalInterest, paidOff)`.
   */
  fun simulateSingleDebtAmortization(
    principal: Double,
    aprPct: Double = 0.0,
    monthlyPayment: Double = 0.0
  ): SingleDebtAmortizationResult {
    if (principal <= 0.0) return SingleDebtAmortizationResult(0, 0.0, true)
    val monthlyRate = max(0.0, aprPct) / 100.0 / 12.0
    val firstInterest = principal * monthlyRate
    if (monthlyPayment <= firstInterest + 0.005) {
      return SingleDebtAmortizationResult(600, firstInterest * 600.0, false)
    }
    var balance = principal
    var months = 0
    var totalInterest = 0.0
    while (balance > 0.005 && months < 600) {
      months++
      val interest = balance * monthlyRate
      totalInterest += interest
      val principalPaid = monthlyPayment - interest
      balance = max(0.0, balance - principalPaid)
    }
    return SingleDebtAmortizationResult(months, totalInterest, balance <= 0.005)
  }

  /**
   * Fase 2 (Sección 4.6.5): Costo mensualizado ponderado por frecuencia de una obligación.
   * Semanal × (52/12 ≈ 4.3333), Mensual × 1, Bimestral × 0.5, Única vez × 1.
   */
  fun monthlyWeightedAmount(ob: ObligationEntity): Double {
    val factor = when (ob.frequency) {
      "WEEKLY" -> 52.0 / 12.0
      "BIWEEKLY" -> 2.0
      "BIMONTHLY" -> 0.5
      "YEARLY" -> 1.0 / 12.0
      "MONTHLY", "ONCE" -> 1.0
      else -> 1.0
    }
    return ob.amount * factor
  }

  /**
   * Fase 2 (Sección 4.4.1): Meses calendario reales entre `today` y la fecha límite de una meta.
   * Si la fecha límite ya venció o es este mismo mes, devuelve `<= 0`.
   */
  fun goalMonthsRemaining(deadlineIso: String, today: LocalDate = todayLocalDate()): Long {
    val deadlineDate = parseIsoDateOrNull(deadlineIso) ?: return 1L
    val currentYm = YearMonth.from(today)
    val targetYm = YearMonth.from(deadlineDate)
    return ChronoUnit.MONTHS.between(currentYm, targetYm)
  }

  fun isGoalOverdue(deadlineIso: String, today: LocalDate = todayLocalDate()): Boolean {
    val deadlineDate = parseIsoDateOrNull(deadlineIso) ?: return false
    return deadlineDate.isBefore(today)
  }

  fun parseHexColor(hex: String?, fallback: Color = com.example.ui.theme.BluePrimaryDark): Color {
    if (hex.isNullOrBlank()) return fallback
    return try {
      val clean = hex.trim().removePrefix("#")
      val colorLong = when (clean.length) {
        6 -> ("FF$clean").toLong(16)
        8 -> clean.toLong(16)
        else -> return fallback
      }
      Color(colorLong)
    } catch (_: Exception) {
      fallback
    }
  }

  fun contentColorForBackground(backgroundColor: Color): Color {
    return if (backgroundColor.luminance() > 0.50f) com.example.ui.theme.LightTextPrimary else Color.White
  }

  fun readableAccentColor(color: Color, isDarkTheme: Boolean = false): Color {
    if (isDarkTheme || color.luminance() <= 0.55f) return color
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    hsv[1] = max(hsv[1], 0.78f)
    hsv[2] = min(hsv[2], 0.58f)
    return Color(android.graphics.Color.HSVToColor(hsv))
  }

  fun colorToHsv(color: Color): FloatArray {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    return hsv
  }

  fun hsvToHex(hue: Float, saturation: Float, value: Float): String {
    val argb = android.graphics.Color.HSVToColor(
      floatArrayOf(
        hue.coerceIn(0f, 360f),
        saturation.coerceIn(0f, 1f),
        value.coerceIn(0f, 1f)
      )
    )
    return String.format(Locale.US, "#%06X", 0xFFFFFF and argb)
  }

  fun generateShadesForHue(hue: Float): List<String> {
    val specs = listOf(
      0.35f to 0.98f,
      0.55f to 0.98f,
      0.75f to 0.98f,
      0.92f to 0.96f,
      1.00f to 0.90f,
      0.90f to 0.80f,
      0.85f to 0.70f,
      0.80f to 0.60f,
      0.75f to 0.50f,
      0.50f to 0.78f,
      0.35f to 0.62f,
      0.90f to 0.38f
    )
    return specs.map { (sat, v) -> hsvToHex(hue, sat, v) }.distinct()
  }

  fun randomVibrantHex(): String {
    val randomHue = (0..359).random().toFloat()
    val randomSat = (65..98).random() / 100f
    val randomVal = (72..98).random() / 100f
    return hsvToHex(randomHue, randomSat, randomVal)
  }

  fun accountTypeLabel(type: String): String = when (type) {
    "DEBIT" -> "Débito / Nómina"
    "CASH" -> "Efectivo"
    "CREDIT" -> "Tarjeta de Crédito"
    "LOAN" -> "Préstamo Personal"
    "DEPARTMENTAL_CREDIT" -> "Crédito Departamental"
    else -> type
  }

  fun movementTypeLabel(type: String): String = when (type) {
    "INCOME" -> "Ingreso"
    "EXPENSE" -> "Gasto"
    "CREDIT_PAYMENT" -> "Abono a deuda"
    "TRANSFER" -> "Transferencia"
    "SAVING" -> "Ahorro a meta"
    "ADJUST" -> "Ajuste de saldo"
    else -> type
  }

  fun frequencyLabel(freq: String): String = when (freq) {
    "WEEKLY" -> "Semanal"
    "MONTHLY" -> "Mensual"
    "BIMONTHLY" -> "Bimestral"
    "ONCE" -> "Única vez"
    else -> freq
  }

  fun generateDefaultCategories(accountId: String, accountType: String): List<AccountCategoryEntity> {
    val list = mutableListOf<AccountCategoryEntity>()
    fun add(name: String, type: String, icon: String) {
      list.add(
        AccountCategoryEntity(
          id = uid(),
          accountId = accountId,
          name = name,
          type = type,
          icon = icon
        )
      )
    }

    when (accountType) {
      "DEBIT", "CASH" -> {
        add("Sueldo", "INCOME", "Briefcase")
        add("Honorarios / Freelance", "INCOME", "CircleDollarSign")
        add("Ventas / Negocio", "INCOME", "TrendingUp")
        add("Rendimientos", "INCOME", "Gift")
        add("Vivienda", "EXPENSE", "Home")
        add("Alimentación", "EXPENSE", "Utensils")
        add("Transporte", "EXPENSE", "Car")
        add("Servicios", "EXPENSE", "Zap")
        add("Salud", "EXPENSE", "HeartPulse")
        add("Educación", "EXPENSE", "GraduationCap")
        add("Suscripciones", "EXPENSE", "Tv")
        add("Entretenimiento", "EXPENSE", "Gamepad2")
        add("Compras", "EXPENSE", "ShoppingBag")
        add("Otros gastos", "EXPENSE", "Tag")
      }
      "CREDIT" -> {
        add("Alimentación", "EXPENSE", "Utensils")
        add("Suscripciones", "EXPENSE", "Tv")
        add("Compras", "EXPENSE", "ShoppingBag")
        add("Transporte", "EXPENSE", "Car")
        add("Salud", "EXPENSE", "HeartPulse")
        add("Entretenimiento", "EXPENSE", "Gamepad2")
        add("Deudas / MSI", "EXPENSE", "CreditCard")
        add("Otros gastos", "EXPENSE", "Tag")
      }
      "DEPARTMENTAL_CREDIT" -> {
        add("Compras", "EXPENSE", "ShoppingBag")
        add("Crédito departamental", "EXPENSE", "Building2")
        add("Deudas / MSI", "EXPENSE", "CreditCard")
        add("Otros gastos", "EXPENSE", "Tag")
      }
      "LOAN" -> {
        add("Deudas / MSI", "EXPENSE", "CreditCard")
        add("Otros gastos", "EXPENSE", "Tag")
      }
      else -> {
        add("Otros gastos", "EXPENSE", "Tag")
      }
    }
    return list
  }

  /**
   * Fase 2 (Sección 4.5.1): Determina el mes ancla (1..12) para obligaciones bimestrales.
   * Si `ob.anchorMonth` está definido (1..12), se usa ese mes.
   * Si no, se infiere del mes de `ob.dueDate` (si existe), o por defecto 1 (enero).
   */
  fun resolveBimonthlyAnchorMonth(ob: ObligationEntity): Int {
    ob.anchorMonth?.takeIf { it in 1..12 }?.let { return it }
    val fromDueDate = parseIsoDateOrNull(ob.dueDate)?.monthValue
    if (fromDueDate != null) return fromDueDate
    return 1
  }

  /**
   * Indica si una obligación bimestral vence en el mes `monthValue` (1..12) del año `year`.
   * Una obligación creada/anclada en febrero (`anchorMonth = 2`) vence en feb (2), abr (4), jun (6), ago (8), oct (10), dic (12).
   */
  fun isBimonthlyDueMonth(ob: ObligationEntity, year: Int, monthValue: Int): Boolean {
    val anchor = resolveBimonthlyAnchorMonth(ob)
    val diff = ((monthValue - anchor) % 2 + 2) % 2
    return diff == 0
  }

  /**
   * Fase 2 (Sección 4.5.3): Si la obligación es del día 30 o 31 y el mes tiene menos días
   * (p. ej. 30 o 28/29 en febrero), vence el último día real de ese mes (nunca se trunca a 28 en meses de 30/31 días).
   */
  fun resolveEffectiveDayOfMonth(ym: YearMonth, requestedDay: Int?): Int {
    val desired = (requestedDay ?: 1).coerceIn(1, 31)
    return min(desired, ym.lengthOfMonth())
  }

  fun resolveEffectiveDayOfMonth(year: Int, monthValue: Int, requestedDay: Int?): Int {
    val ym = YearMonth.of(year, monthValue.coerceIn(1, 12))
    return resolveEffectiveDayOfMonth(ym, requestedDay)
  }

  fun dueDayAdjustmentNote(ob: ObligationEntity, dueIso: String): String? {
    if (ob.frequency !in listOf("MONTHLY", "BIMONTHLY")) return null
    val desired = (ob.dayOfMonth ?: 1).coerceIn(1, 31)
    val dueDate = parseIsoDateOrNull(dueIso) ?: return null
    return if (dueDate.dayOfMonth < desired) {
      "Vence el ${dueDate.dayOfMonth} (tu día es el $desired)"
    } else {
      null
    }
  }

  /**
   * Fase 2 (Sección 4.5.6): La semana en toda la app se define de domingo (0) a sábado (6).
   * - `dayOfWeek` en `ObligationEntity`: 0 = Domingo, 1 = Lunes, ..., 6 = Sábado.
   */
  fun dayOfWeekZeroSunday(date: LocalDate): Int {
    // java.time.DayOfWeek: MONDAY=1 .. SUNDAY=7 -> % 7 convierte SUNDAY en 0 y MONDAY en 1
    return date.dayOfWeek.value % 7
  }

  fun isoDateToDayOfWeekZeroBased(dateStr: String?): Int? {
    return parseIsoDateOrNull(dateStr)?.let { dayOfWeekZeroSunday(it) }
  }

  fun periodKey(ob: ObligationEntity, dateISO: String = todayISO()): String {
    val date = parseIsoDateOrNull(dateISO) ?: todayLocalDate()
    val y = date.year
    val m = date.monthValue

    return when (ob.frequency) {
      "ONCE" -> "ONCE"
      "WEEKLY" -> {
        val dow = dayOfWeekZeroSunday(date) // 0 = Domingo .. 6 = Sábado
        val sunday = date.minusDays(dow.toLong())
        "W-${sunday.format(strictIsoFormatter)}"
      }
      "BIMONTHLY" -> {
        val anchor = resolveBimonthlyAnchorMonth(ob)
        // Anclar cada bimestre al mes de inicio (p. ej. anchor=2 agrupa feb-mar como un bimestre y abr-may como el siguiente)
        val totalMonthsFromEpoch = y * 12 + (m - 1)
        val anchorOffset = anchor - 1
        val biIndex = Math.floorDiv(totalMonthsFromEpoch - anchorOffset, 2)
        "B-$anchor-$biIndex"
      }
      else -> {
        val mm = m.toString().padStart(2, '0')
        "M-$y-$mm"
      }
    }
  }

  /**
   * Ronda 6 (2c): Fecha de vencimiento inmediata sin recursión (no consulta `isObligationPaidThisPeriod`),
   * usada para reconocer pagos adelantados cuyo `lastPaidKey` corresponde al vencimiento próximo.
   */
  internal fun upcomingImmediateDueDateIso(
    ob: ObligationEntity,
    referenceDateIso: String = todayISO()
  ): String? {
    val ref = parseIsoDateOrNull(referenceDateIso) ?: todayLocalDate()
    val explicitDue = parseIsoDateOrNull(ob.dueDate)

    if (ob.frequency == "ONCE") {
      return explicitDue?.format(strictIsoFormatter)
    }
    if (explicitDue != null && !explicitDue.isBefore(ref)) {
      return explicitDue.format(strictIsoFormatter)
    }

    return when (ob.frequency) {
      "WEEKLY" -> {
        val targetDow = (ob.dayOfWeek ?: 1).coerceIn(0, 6)
        val currentDow = dayOfWeekZeroSunday(ref)
        val diff = (targetDow - currentDow + 7) % 7
        ref.plusDays(diff.toLong()).format(strictIsoFormatter)
      }
      "BIMONTHLY" -> {
        var ym = YearMonth.from(ref)
        val targetDay = ob.dayOfMonth ?: explicitDue?.dayOfMonth
        for (step in 0..12) {
          if (isBimonthlyDueMonth(ob, ym.year, ym.monthValue)) {
            val candidate = ym.atDay(resolveEffectiveDayOfMonth(ym, targetDay))
            if (!candidate.isBefore(ref)) {
              return candidate.format(strictIsoFormatter)
            }
          }
          ym = ym.plusMonths(1)
        }
        null
      }
      else -> {
        var ym = YearMonth.from(ref)
        val targetDay = ob.dayOfMonth ?: explicitDue?.dayOfMonth
        var candidate = ym.atDay(resolveEffectiveDayOfMonth(ym, targetDay))
        if (candidate.isBefore(ref)) {
          ym = ym.plusMonths(1)
          candidate = ym.atDay(resolveEffectiveDayOfMonth(ym, targetDay))
        }
        candidate.format(strictIsoFormatter)
      }
    }
  }

  /**
   * Ronda 6.2.3 — Fecha de vencimiento objetivo para abonos a préstamos / créditos departamentales.
   * Si la obligación aún no está cubierta en el ciclo actual, devuelve la fecha límite inmediata
   * (`upcomingImmediateDueDateIso`, p. ej. `2026-12-04` al pagar el `2026-11-20` o `2026-12-03`).
   * Si ya estaba cubierta en el periodo actual, devuelve la siguiente fecha sin cubrir.
   */
  fun targetDueDateForLoanPaymentIso(
    ob: ObligationEntity,
    paymentDateIso: String = todayISO(),
    debtAccount: AccountEntity? = null
  ): String {
    if (ob.frequency == "ONCE") {
      return ob.dueDate?.takeIf { isValidIsoDate(it) } ?: paymentDateIso
    }
    return if (isObligationPaidThisPeriod(ob, paymentDateIso, debtAccount)) {
      nextUnpaidDueDateIso(ob, paymentDateIso, debtAccount)
    } else {
      upcomingImmediateDueDateIso(ob, paymentDateIso) ?: paymentDateIso
    }
  }

  /**
   * Ronda 6.2.3 — Fecha de vencimiento anterior (límite inferior exclusivo `date > prevDue`)
   * para delimitar la ventana `(prevDue, targetDue]` durante la reconciliación de abonos previos.
   */
  fun previousDueDateIsoForWindow(
    ob: ObligationEntity,
    targetDueDateIso: String
  ): String {
    val target = parseIsoDateOrNull(targetDueDateIso) ?: todayLocalDate()
    val explicitDue = parseIsoDateOrNull(ob.dueDate)
    return when (ob.frequency) {
      "WEEKLY" -> target.minusWeeks(1).format(strictIsoFormatter)
      "BIMONTHLY" -> {
        val prevYm = YearMonth.from(target).minusMonths(2)
        val day = resolveEffectiveDayOfMonth(prevYm, ob.dayOfMonth ?: explicitDue?.dayOfMonth ?: target.dayOfMonth)
        prevYm.atDay(day).format(strictIsoFormatter)
      }
      else -> {
        val prevYm = YearMonth.from(target).minusMonths(1)
        val day = resolveEffectiveDayOfMonth(prevYm, ob.dayOfMonth ?: explicitDue?.dayOfMonth ?: target.dayOfMonth)
        prevYm.atDay(day).format(strictIsoFormatter)
      }
    }
  }

  /**
   * Ronda 6 (2c): Fecha de vencimiento del periodo actual para evaluar si una obligación MSI
   * ya venció en la fecha de pago (`vencimiento <= fechaPago`) sin adelantar MSI futuras.
   */
  fun currentPeriodDueDateForObligation(
    ob: ObligationEntity,
    referenceDateIso: String = todayISO()
  ): LocalDate? {
    val ref = parseIsoDateOrNull(referenceDateIso) ?: todayLocalDate()
    val explicitDue = parseIsoDateOrNull(ob.dueDate)
    if (ob.frequency == "ONCE") return explicitDue
    if (explicitDue != null && explicitDue.isAfter(ref)) {
      return explicitDue
    }
    return when (ob.frequency) {
      "WEEKLY" -> {
        val targetDow = (ob.dayOfWeek ?: 1).coerceIn(0, 6)
        val currentDow = dayOfWeekZeroSunday(ref)
        val sunday = ref.minusDays(currentDow.toLong())
        sunday.plusDays(targetDow.toLong())
      }
      "BIMONTHLY" -> {
        val ym = YearMonth.from(ref)
        val targetDay = ob.dayOfMonth ?: explicitDue?.dayOfMonth
        if (isBimonthlyDueMonth(ob, ym.year, ym.monthValue)) {
          ym.atDay(resolveEffectiveDayOfMonth(ym, targetDay))
        } else {
          val nextYm = ym.plusMonths(1)
          nextYm.atDay(resolveEffectiveDayOfMonth(nextYm, targetDay))
        }
      }
      else -> {
        val ym = YearMonth.from(ref)
        val targetDay = ob.dayOfMonth ?: explicitDue?.dayOfMonth
        ym.atDay(resolveEffectiveDayOfMonth(ym, targetDay))
      }
    }
  }

  /**
   * Ronda 6 (2c/2d): Resuelve la fecha de vencimiento objetivo cuya clave de periodo debe
   * almacenarse en `lastPaidKey` al registrar un pago en `paymentDateIso`.
   * Garantiza que un pago adelantado (ej. pagar el 2026-11-20 un vencimiento del 2026-12-04)
   * guarde la clave del periodo del vencimiento (`M-2026-12`) y NO del día de pago (`M-2026-11`).
   */
  fun dueDateForPaymentPeriodKey(
    ob: ObligationEntity,
    paymentDateIso: String = todayISO(),
    cardCutoffDay: Int? = null
  ): String {
    val payDate = parseIsoDateOrNull(paymentDateIso) ?: todayLocalDate()
    val explicitDue = parseIsoDateOrNull(ob.dueDate)

    if (ob.frequency == "ONCE") {
      return explicitDue?.format(strictIsoFormatter) ?: payDate.format(strictIsoFormatter)
    }
    if (explicitDue != null && !explicitDue.isBefore(payDate)) {
      return explicitDue.format(strictIsoFormatter)
    }

    val currentDue = currentPeriodDueDateForObligation(ob, paymentDateIso)
      ?: return upcomingImmediateDueDateIso(ob, paymentDateIso) ?: payDate.format(strictIsoFormatter)
    val upcomingDueIso = upcomingImmediateDueDateIso(ob, paymentDateIso)
    val upcomingDue = parseIsoDateOrNull(upcomingDueIso) ?: currentDue

    // Si ya se cubrió el periodo del mes de pago, el pago corresponde al próximo vencimiento
    if (ob.lastPaidKey != null && ob.lastPaidKey == periodKey(ob, currentDue.format(strictIsoFormatter))) {
      return upcomingDue.format(strictIsoFormatter)
    }

    // Si el vencimiento de este mes ya pasó:
    // - Si existe corte de tarjeta posterior a ese vencimiento (ya cerró ese ciclo) -> ciclo siguiente (upcomingDue)
    // - O si estamos más cerca del siguiente vencimiento que del pasado (ej. pago el 20 para día 4) -> upcomingDue
    if (currentDue.isBefore(payDate)) {
      if (cardCutoffDay != null && cardCutoffDay in 1..31) {
        val lastCutoff = lastCutoffDate(cardCutoffDay, paymentDateIso)
        if (lastCutoff.isAfter(currentDue)) {
          return upcomingDue.format(strictIsoFormatter)
        }
      }
      val daysSincePastDue = ChronoUnit.DAYS.between(currentDue, payDate)
      val daysUntilNextDue = ChronoUnit.DAYS.between(payDate, upcomingDue)
      if (daysUntilNextDue in 0L..daysSincePastDue) {
        return upcomingDue.format(strictIsoFormatter)
      }
      return currentDue.format(strictIsoFormatter)
    }

    return currentDue.format(strictIsoFormatter)
  }

  /**
   * Ronda 6 (2c/2d): Clave de periodo basada en la fecha de vencimiento objetivo (no en la fecha de pago).
   */
  fun periodKeyForPayment(
    ob: ObligationEntity,
    paymentDateIso: String = todayISO(),
    cardCutoffDay: Int? = null
  ): String {
    val dueIso = dueDateForPaymentPeriodKey(ob, paymentDateIso, cardCutoffDay)
    return periodKey(ob, dueIso)
  }

  /**
   * Regla 6.2.16 — Única fuente de verdad para la fecha límite de pago a partir de la fecha de corte:
   * - Si `paymentDueDaysAfterCutoff != null` (`1..31`), suma `N` días naturales a `cutoffDate`.
   * - Si `paymentDueDay != null` (`1..31`), usa ese día fijo (del mes del corte si es posterior al corte, o del mes siguiente).
   */
  fun effectiveDueDateFromCutoffDate(
    cutoffDate: LocalDate,
    paymentDueDay: Int?,
    paymentDueDaysAfterCutoff: Int? = null
  ): LocalDate {
    val afterDays = paymentDueDaysAfterCutoff?.takeIf { it in 1..31 }
    if (afterDays != null) {
      return cutoffDate.plusDays(afterDays.toLong())
    }
    val dueDay = paymentDueDay?.takeIf { it in 1..31 } ?: return cutoffDate
    val cutYm = YearMonth.from(cutoffDate)
    val sameMonthDue = cutYm.atDay(resolveEffectiveDayOfMonth(cutYm, dueDay))
    return if (sameMonthDue.isAfter(cutoffDate)) {
      sameMonthDue
    } else {
      val nextYm = cutYm.plusMonths(1)
      nextYm.atDay(resolveEffectiveDayOfMonth(nextYm, dueDay))
    }
  }

  /**
   * Auditoría bancaria (Bloque 1.3) — Fecha límite de pago correspondiente al último corte cerrado.
   * Soporta tanto día fijo mensual (`paymentDueDay`) como días después del corte (`paymentDueDaysAfterCutoff`).
   */
  fun statementCycleDueDate(
    cutoffDay: Int?,
    paymentDueDay: Int?,
    referenceDateIso: String = todayISO(),
    paymentDueDaysAfterCutoff: Int? = null
  ): LocalDate {
    val today = parseIsoDateOrNull(referenceDateIso) ?: todayLocalDate()
    if (cutoffDay != null && cutoffDay in 1..31) {
      val lastCut = lastCutoffDate(cutoffDay, referenceDateIso)
      return effectiveDueDateFromCutoffDate(lastCut, paymentDueDay, paymentDueDaysAfterCutoff)
    }
    val ym = YearMonth.from(today)
    val dueDay = paymentDueDay?.takeIf { it in 1..31 }
      ?: paymentDueDaysAfterCutoff?.takeIf { it in 1..31 }
      ?: today.dayOfMonth
    return ym.atDay(resolveEffectiveDayOfMonth(ym, dueDay))
  }

  fun statementCycleDueDate(
    account: AccountEntity,
    referenceDateIso: String = todayISO()
  ): LocalDate = statementCycleDueDate(
    cutoffDay = account.cutoffDay,
    paymentDueDay = account.paymentDueDay,
    referenceDateIso = referenceDateIso,
    paymentDueDaysAfterCutoff = account.paymentDueDaysAfterCutoff
  )

  fun effectiveCardPaymentDueDay(
    account: AccountEntity,
    referenceDateIso: String = todayISO()
  ): Int? {
    val afterDays = account.paymentDueDaysAfterCutoff?.takeIf { it in 1..31 }
    if (afterDays != null) {
      if (account.cutoffDay != null && account.cutoffDay in 1..31) {
        return statementCycleDueDate(account, referenceDateIso).dayOfMonth
      }
      return afterDays
    }
    return account.paymentDueDay?.takeIf { it in 1..31 }
  }

  fun creditDueRuleSummaryLabel(
    account: AccountEntity,
    referenceDateIso: String = todayISO()
  ): String {
    val afterDays = account.paymentDueDaysAfterCutoff?.takeIf { it in 1..31 }
    return if (afterDays != null) {
      if (account.cutoffDay != null && account.cutoffDay in 1..31) {
        val eff = statementCycleDueDate(account, referenceDateIso)
        "$afterDays días post-corte (día ${eff.dayOfMonth})"
      } else {
        "$afterDays días post-corte"
      }
    } else {
      "día ${account.paymentDueDay ?: "--"}"
    }
  }

  fun creditCardCalendarPaymentDaysInMonth(
    account: AccountEntity,
    ym: YearMonth
  ): Set<Int> {
    if (account.type == "CREDIT" && account.cutoffDay != null && account.cutoffDay in 1..31 &&
      (account.paymentDueDaysAfterCutoff != null || account.paymentDueDay != null)
    ) {
      val result = LinkedHashSet<Int>(2)
      for (cutYm in listOf(ym.minusMonths(1), ym)) {
        val cutDate = cutYm.atDay(resolveEffectiveDayOfMonth(cutYm, account.cutoffDay))
        val dueDate = effectiveDueDateFromCutoffDate(
          cutoffDate = cutDate,
          paymentDueDay = account.paymentDueDay,
          paymentDueDaysAfterCutoff = account.paymentDueDaysAfterCutoff
        )
        if (YearMonth.from(dueDate) == ym) {
          result.add(dueDate.dayOfMonth)
        }
      }
      return result
    }
    return account.paymentDueDay?.takeIf { it in 1..31 }?.let {
      setOf(resolveEffectiveDayOfMonth(ym, it))
    } ?: emptySet()
  }

  /**
   * Auditoría bancaria (Bloque 1.2) — Próxima fecha de corte estrictamente posterior a `lastCutoffDate`.
   */
  fun nextCutoffDate(
    cutoffDay: Int?,
    referenceDateIso: String = todayISO()
  ): LocalDate {
    val today = parseIsoDateOrNull(referenceDateIso) ?: todayLocalDate()
    if (cutoffDay != null && cutoffDay in 1..31) {
      val lastCut = lastCutoffDate(cutoffDay, referenceDateIso)
      val nextYm = YearMonth.from(lastCut).plusMonths(1)
      return nextYm.atDay(resolveEffectiveDayOfMonth(nextYm, cutoffDay))
    }
    return YearMonth.from(today).plusMonths(1).atDay(1)
  }

  /**
   * Auditoría de producción (Bloque 3.1) — Fecha límite de pago del SIGUIENTE corte (posterior al corte actual).
   */
  fun nextStatementCycleDueDate(
    cutoffDay: Int?,
    paymentDueDay: Int?,
    referenceDateIso: String = todayISO(),
    paymentDueDaysAfterCutoff: Int? = null
  ): LocalDate {
    val nextCut = nextCutoffDate(cutoffDay, referenceDateIso)
    return statementCycleDueDate(
      cutoffDay = cutoffDay,
      paymentDueDay = paymentDueDay,
      referenceDateIso = nextCut.format(strictIsoFormatter),
      paymentDueDaysAfterCutoff = paymentDueDaysAfterCutoff
    )
  }

  fun nextStatementCycleDueDate(
    account: AccountEntity,
    referenceDateIso: String = todayISO()
  ): LocalDate = nextStatementCycleDueDate(
    cutoffDay = account.cutoffDay,
    paymentDueDay = account.paymentDueDay,
    referenceDateIso = referenceDateIso,
    paymentDueDaysAfterCutoff = account.paymentDueDaysAfterCutoff
  )

  /**
   * Auditoría de producción (Bloque 2.1) — Calcula automáticamente el primer vencimiento (`dueDate`)
   * de una compra a meses en tarjeta `CREDIT` según la fecha de la compra y la regla de vencimiento.
   */
  fun defaultFirstInstallmentDueDateForCard(
    account: AccountEntity,
    purchaseDateIso: String = todayISO()
  ): String {
    val purchaseDate = parseIsoDateOrNull(purchaseDateIso) ?: todayLocalDate()
    val cutoff = account.cutoffDay
    if (cutoff != null && cutoff in 1..31) {
      val lastCut = lastCutoffDate(cutoff, purchaseDateIso)
      val firstDue = if (!purchaseDate.isAfter(lastCut)) {
        statementCycleDueDate(account, purchaseDateIso)
      } else {
        nextStatementCycleDueDate(account, purchaseDateIso)
      }
      return firstDue.format(strictIsoFormatter)
    }
    val dueDay = effectiveCardPaymentDueDay(account, purchaseDateIso) ?: cutoff
    val candidate = statementCycleDueDate(cutoff, dueDay, purchaseDateIso, account.paymentDueDaysAfterCutoff)
    val resolved = if (candidate.isBefore(purchaseDate)) {
      val nextYm = YearMonth.from(candidate).plusMonths(1)
      nextYm.atDay(resolveEffectiveDayOfMonth(nextYm, dueDay))
    } else {
      candidate
    }
    return resolved.format(strictIsoFormatter)
  }

  /**
   * Normaliza una obligación `DEBT_INSTALLMENT` vinculada a tarjeta `CREDIT`:
   * - Si se recibe `totalFinancedCents`, divide `totalFinanced / cuotas` con redondeo `HALF_EVEN`.
   * - Si no trae `dueDate` explícito, asigna automáticamente el vencimiento del corte vigente o del
   *   próximo corte (`nextCyclePaymentDueDateIso` cuando `purchaseDateIso > lastCutoffDate`).
   */
  fun normalizeInstallmentObligationForCreditCard(
    ob: ObligationEntity,
    cardAccount: AccountEntity?,
    purchaseDateIso: String = todayISO(),
    totalFinancedCents: Cents? = null,
    assignDefaultDueDateIfMissing: Boolean = true
  ): ObligationEntity {
    if (cardAccount == null || cardAccount.type != "CREDIT") return ob
    if (ob.type != "DEBT_INSTALLMENT" || ob.isCutoffNotice) return ob
    val totalInst = ob.totalInstallments ?: return ob
    if (totalInst <= 0) return ob

    val resolvedMonthlyCents = if (totalFinancedCents != null && totalFinancedCents > 0L) {
      splitInstallmentPlanTotal(totalFinancedCents, totalInst).monthlyBaseCents
    } else {
      ob.amountCents
    }
    val resolvedDueDate = ob.dueDate?.takeIf { isValidIsoDate(it) }
      ?: if (assignDefaultDueDateIfMissing) {
        defaultFirstInstallmentDueDateForCard(cardAccount, purchaseDateIso)
      } else {
        null
      }
    val resolvedDayOfMonth = effectiveCardPaymentDueDay(cardAccount, resolvedDueDate ?: purchaseDateIso)
      ?: parseIsoDateOrNull(resolvedDueDate)?.dayOfMonth
      ?: ob.dayOfMonth
      ?: cardAccount.cutoffDay

    return ob.copy(
      amountCents = resolvedMonthlyCents,
      dueDate = resolvedDueDate,
      dayOfMonth = resolvedDayOfMonth
    )
  }

  /**
   * Formatea una fecha ISO (`2026-12-15`) a etiqueta corta legible (`15 dic`).
   */
  fun formatShortDayMonth(dateIso: String?): String {
    val ld = parseIsoDateOrNull(dateIso) ?: return ""
    val mLabel = MONTH_LABELS.getOrNull(ld.monthValue - 1) ?: ""
    return "${ld.dayOfMonth} $mLabel".trim()
  }

  /**
   * Auditoría de producción (Bloque 1.1) — Divide exactamente el monto total de un plan a meses
   * (`totalPlanCents`) en `installments` pagos mensuales usando `BigDecimal` (`RoundingMode.HALF_EVEN`),
   * reportando centavos residuales y la última cuota ajustada para que la suma de todas las cuotas
   * sea exactamente igual al total financiado.
   */
  fun splitInstallmentPlanTotal(
    totalPlanCents: Cents,
    installments: Int
  ): InstallmentPlanSplit {
    val safeTotal = max(0L, totalPlanCents)
    val safeCount = max(1, installments)
    val baseMonthly = BigDecimal.valueOf(safeTotal)
      .divide(BigDecimal.valueOf(safeCount.toLong()), 0, RoundingMode.HALF_EVEN)
      .toLong()
    val residual = safeTotal - (baseMonthly * safeCount.toLong())
    val lastInstallment = max(0L, baseMonthly + residual)
    return InstallmentPlanSplit(
      totalPlanCents = safeTotal,
      installments = safeCount,
      monthlyBaseCents = baseMonthly,
      residualCents = residual,
      lastInstallmentCents = lastInstallment
    )
  }

  /**
   * Auditoría bancaria (Bloque 1.3) — Clave única del ciclo de estado de cuenta de una tarjeta CREDIT.
   * Basada en la fecha límite del último corte cerrado (p. ej. "M-2026-12" tras el corte del 12-nov),
   * eliminando los 18 días ciegos cuando `paymentDueDay < cutoffDay`.
   */
  fun creditStatementCycleKey(
    account: AccountEntity,
    ob: ObligationEntity? = null,
    referenceDateIso: String = todayISO()
  ): String {
    val cycleDue = statementCycleDueDate(
      cutoffDay = account.cutoffDay,
      paymentDueDay = account.paymentDueDay ?: ob?.dayOfMonth,
      referenceDateIso = referenceDateIso,
      paymentDueDaysAfterCutoff = account.paymentDueDaysAfterCutoff
    )
    val cycleDueIso = cycleDue.format(strictIsoFormatter)
    return if (ob != null) {
      periodKey(ob, cycleDueIso)
    } else {
      "M-%04d-%02d".format(Locale.US, cycleDue.year, cycleDue.monthValue)
    }
  }

  internal fun comparePeriodKeys(keyA: String?, keyB: String?): Int? {
    if (keyA == null || keyB == null) return null
    if (keyA == keyB) return 0
    if (keyA.startsWith("M-") && keyB.startsWith("M-") && keyA.length == 9 && keyB.length == 9) {
      val yA = keyA.substring(2, 6).toIntOrNull() ?: return null
      val mA = keyA.substring(7, 9).toIntOrNull() ?: return null
      val yB = keyB.substring(2, 6).toIntOrNull() ?: return null
      val mB = keyB.substring(7, 9).toIntOrNull() ?: return null
      return (yA * 12 + mA).compareTo(yB * 12 + mB)
    }
    if (keyA.startsWith("W-") && keyB.startsWith("W-")) {
      val dA = parseIsoDateOrNull(keyA.removePrefix("W-")) ?: return null
      val dB = parseIsoDateOrNull(keyB.removePrefix("W-")) ?: return null
      return dA.compareTo(dB)
    }
    if (keyA.startsWith("B-") && keyB.startsWith("B-")) {
      val partsA = keyA.split('-')
      val partsB = keyB.split('-')
      if (partsA.size == 3 && partsB.size == 3 && partsA[1] == partsB[1]) {
        val idxA = partsA[2].toIntOrNull() ?: return null
        val idxB = partsB[2].toIntOrNull() ?: return null
        return idxA.compareTo(idxB)
      }
    }
    return null
  }

  internal fun isPeriodKeyCovered(paidKey: String?, targetKey: String): Boolean {
    if (paidKey == null) return false
    if (paidKey == targetKey) return true
    val cmp = comparePeriodKeys(paidKey, targetKey) ?: return false
    return cmp >= 0
  }

  fun nextUnpaidDueDateIso(
    ob: ObligationEntity,
    referenceDateIso: String = todayISO(),
    cardAccount: AccountEntity? = null
  ): String {
    if (ob.frequency == "ONCE") {
      return ob.dueDate?.takeIf { isValidIsoDate(it) } ?: referenceDateIso
    }
    val refDate = parseIsoDateOrNull(referenceDateIso) ?: todayLocalDate()
    val explicitDue = parseIsoDateOrNull(ob.dueDate)
    val maxSteps = max(24, (ob.totalInstallments ?: 12) + 6)

    return when (ob.frequency) {
      "WEEKLY" -> {
        val targetDow = (ob.dayOfWeek ?: explicitDue?.let { dayOfWeekZeroSunday(it) } ?: 1).coerceIn(0, 6)
        val refSunday = refDate.minusDays(dayOfWeekZeroSunday(refDate).toLong())
        val thisWeekCandidate = refSunday.plusDays(targetDow.toLong())
        val lastPaidSunday = ob.lastPaidKey
          ?.takeIf { it.startsWith("W-") }
          ?.let { parseIsoDateOrNull(it.removePrefix("W-")) }

        val startAnchor = when {
          explicitDue != null && !explicitDue.isBefore(refDate) -> explicitDue
          lastPaidSunday != null && ChronoUnit.WEEKS.between(lastPaidSunday, refSunday) in 0L..(maxSteps - 2).toLong() ->
            lastPaidSunday.plusDays(targetDow.toLong())
          explicitDue != null && explicitDue.isBefore(refDate) &&
            ChronoUnit.WEEKS.between(explicitDue, refDate) <= (maxSteps - 2).toLong() ->
            explicitDue
          else -> thisWeekCandidate
        }

        var cursor = startAnchor
        for (i in 0 until maxSteps) {
          val iso = cursor.format(strictIsoFormatter)
          val key = periodKey(ob, iso)
          if (!isPeriodKeyCovered(ob.lastPaidKey, key)) {
            return iso
          }
          cursor = cursor.plusWeeks(1)
        }
        cursor.format(strictIsoFormatter)
      }

      "BIMONTHLY" -> {
        val afterCutoffDays = cardAccount?.takeIf { it.type == "CREDIT" && !ob.isCutoffNotice }
          ?.paymentDueDaysAfterCutoff?.takeIf { it in 1..31 }
        val cardCutoff = cardAccount?.cutoffDay?.takeIf { it in 1..31 }
        if (afterCutoffDays != null && cardCutoff != null) {
          val lastCut = lastCutoffDate(cardCutoff, referenceDateIso)
          val cycleDue = effectiveDueDateFromCutoffDate(lastCut, null, afterCutoffDays)
          var cutYm = YearMonth.from(lastCut)
          if (ob.totalInstallments != null && explicitDue != null && explicitDue.isAfter(cycleDue)) {
            var probeYm = YearMonth.from(explicitDue).minusMonths(2)
            for (s in 0..4) {
              val probeCut = probeYm.atDay(resolveEffectiveDayOfMonth(probeYm, cardCutoff))
              val probeDue = effectiveDueDateFromCutoffDate(probeCut, null, afterCutoffDays)
              if (!probeDue.isBefore(explicitDue)) {
                cutYm = probeYm
                break
              }
              probeYm = probeYm.plusMonths(1)
            }
          }
          for (i in 0 until maxSteps * 2) {
            val cutDate = cutYm.atDay(resolveEffectiveDayOfMonth(cutYm, cardCutoff))
            val candidate = effectiveDueDateFromCutoffDate(cutDate, null, afterCutoffDays)
            if (isBimonthlyDueMonth(ob, candidate.year, candidate.monthValue)) {
              val iso = candidate.format(strictIsoFormatter)
              val key = periodKey(ob, iso)
              if (!isPeriodKeyCovered(ob.lastPaidKey, key)) {
                return iso
              }
            }
            cutYm = cutYm.plusMonths(1)
          }
          return effectiveDueDateFromCutoffDate(
            cutYm.atDay(resolveEffectiveDayOfMonth(cutYm, cardCutoff)),
            null,
            afterCutoffDays
          ).format(strictIsoFormatter)
        }

        val targetDay = when {
          cardAccount?.type == "CREDIT" && ob.isCutoffNotice ->
            cardAccount.cutoffDay?.takeIf { it in 1..31 } ?: ob.dayOfMonth ?: explicitDue?.dayOfMonth ?: refDate.dayOfMonth
          cardAccount?.type == "CREDIT" && (ob.totalInstallments != null || !ob.isCutoffNotice) ->
            effectiveCardPaymentDueDay(cardAccount, referenceDateIso) ?: ob.dayOfMonth ?: explicitDue?.dayOfMonth ?: refDate.dayOfMonth
          else -> ob.dayOfMonth ?: explicitDue?.dayOfMonth ?: refDate.dayOfMonth
        }
        val anchor = resolveBimonthlyAnchorMonth(ob)
        val refYm = YearMonth.from(refDate)
        val currentBimesterDueYm = if (isBimonthlyDueMonth(ob, refYm.year, refYm.monthValue)) {
          refYm
        } else {
          refYm.minusMonths(1)
        }
        val parsedLastPaidYm = ob.lastPaidKey
          ?.takeIf { it.startsWith("B-") }
          ?.split('-')
          ?.let { parts ->
            val a = parts.getOrNull(1)?.toIntOrNull()
            val biIdx = parts.getOrNull(2)?.toLongOrNull()
            if (a != null && biIdx != null && a == anchor) {
              val totalMonths = biIdx * 2L + (a - 1).toLong()
              val y = Math.floorDiv(totalMonths, 12L).toInt()
              val m = Math.floorMod(totalMonths, 12L).toInt() + 1
              YearMonth.of(y, m)
            } else null
          }

        val startYm = when {
          explicitDue != null && !explicitDue.isBefore(refDate) -> YearMonth.from(explicitDue)
          parsedLastPaidYm != null && ChronoUnit.MONTHS.between(parsedLastPaidYm, refYm) in 0L..(maxSteps * 2 - 2).toLong() ->
            parsedLastPaidYm
          explicitDue != null && explicitDue.isBefore(refDate) &&
            ChronoUnit.MONTHS.between(YearMonth.from(explicitDue), refYm) <= (maxSteps * 2 - 2).toLong() ->
            YearMonth.from(explicitDue)
          else -> currentBimesterDueYm
        }

        var ym = startYm
        for (i in 0 until maxSteps * 2) {
          if (isBimonthlyDueMonth(ob, ym.year, ym.monthValue)) {
            val candidate = ym.atDay(resolveEffectiveDayOfMonth(ym, targetDay))
            val iso = candidate.format(strictIsoFormatter)
            val key = periodKey(ob, iso)
            if (!isPeriodKeyCovered(ob.lastPaidKey, key)) {
              return iso
            }
          }
          ym = ym.plusMonths(1)
        }
        startYm.atDay(resolveEffectiveDayOfMonth(startYm, targetDay)).format(strictIsoFormatter)
      }

      else -> {
        val isCreditCard = cardAccount?.type == "CREDIT"
        val afterCutoffDays = if (isCreditCard && !ob.isCutoffNotice) {
          cardAccount?.paymentDueDaysAfterCutoff?.takeIf { it in 1..31 }
        } else null
        val cardCutoff = cardAccount?.cutoffDay?.takeIf { it in 1..31 }
        if (afterCutoffDays != null && cardCutoff != null) {
          val lastCut = lastCutoffDate(cardCutoff, referenceDateIso)
          val cycleDue = effectiveDueDateFromCutoffDate(lastCut, null, afterCutoffDays)
          var cutYm = YearMonth.from(lastCut)
          if (ob.totalInstallments != null && explicitDue != null && explicitDue.isAfter(cycleDue)) {
            var probeYm = YearMonth.from(explicitDue).minusMonths(2)
            for (s in 0..4) {
              val probeCut = probeYm.atDay(resolveEffectiveDayOfMonth(probeYm, cardCutoff))
              val probeDue = effectiveDueDateFromCutoffDate(probeCut, null, afterCutoffDays)
              if (!probeDue.isBefore(explicitDue)) {
                cutYm = probeYm
                break
              }
              probeYm = probeYm.plusMonths(1)
            }
          }
          for (i in 0 until maxSteps) {
            val cutDate = cutYm.atDay(resolveEffectiveDayOfMonth(cutYm, cardCutoff))
            val candidate = effectiveDueDateFromCutoffDate(cutDate, null, afterCutoffDays)
            val iso = candidate.format(strictIsoFormatter)
            val key = periodKey(ob, iso)
            if (!isPeriodKeyCovered(ob.lastPaidKey, key)) {
              return iso
            }
            cutYm = cutYm.plusMonths(1)
          }
          return effectiveDueDateFromCutoffDate(
            cutYm.atDay(resolveEffectiveDayOfMonth(cutYm, cardCutoff)),
            null,
            afterCutoffDays
          ).format(strictIsoFormatter)
        }

        val targetDay = when {
          isCreditCard && ob.isCutoffNotice ->
            cardAccount?.cutoffDay?.takeIf { it in 1..31 } ?: ob.dayOfMonth ?: explicitDue?.dayOfMonth ?: refDate.dayOfMonth
          isCreditCard && (ob.totalInstallments != null || !ob.isCutoffNotice) ->
            cardAccount?.let { effectiveCardPaymentDueDay(it, referenceDateIso) } ?: ob.dayOfMonth ?: explicitDue?.dayOfMonth ?: refDate.dayOfMonth
          else -> ob.dayOfMonth ?: explicitDue?.dayOfMonth ?: refDate.dayOfMonth
        }
        val refYm = YearMonth.from(refDate)
        val parsedLastPaidYm = ob.lastPaidKey
          ?.takeIf { it.startsWith("M-") && it.length == 9 }
          ?.let { key ->
            val y = key.substring(2, 6).toIntOrNull()
            val m = key.substring(7, 9).toIntOrNull()
            if (y != null && m != null && m in 1..12) YearMonth.of(y, m) else null
          }

        val startYm = if (isCreditCard && cardAccount != null) {
          when {
            ob.isCutoffNotice -> {
              val thisMonthCutoff = refYm.atDay(resolveEffectiveDayOfMonth(refYm, targetDay))
              if (!thisMonthCutoff.isBefore(refDate)) refYm else refYm.plusMonths(1)
            }
            cardAccount.cutoffDay != null && cardAccount.cutoffDay in 1..31 -> {
              val cycleDue = statementCycleDueDate(cardAccount.cutoffDay, targetDay, referenceDateIso, cardAccount.paymentDueDaysAfterCutoff)
              val cycleDueYm = YearMonth.from(cycleDue)
              if (ob.totalInstallments != null && explicitDue != null && explicitDue.isAfter(cycleDue)) {
                YearMonth.from(explicitDue)
              } else {
                cycleDueYm
              }
            }
            explicitDue != null && !explicitDue.isBefore(refDate) -> YearMonth.from(explicitDue)
            parsedLastPaidYm != null && ChronoUnit.MONTHS.between(parsedLastPaidYm, refYm) in 0L..(maxSteps - 2).toLong() ->
              parsedLastPaidYm
            else -> refYm
          }
        } else {
          when {
            explicitDue != null && !explicitDue.isBefore(refDate) -> YearMonth.from(explicitDue)
            parsedLastPaidYm != null && ChronoUnit.MONTHS.between(parsedLastPaidYm, refYm) in 0L..(maxSteps - 2).toLong() ->
              parsedLastPaidYm
            explicitDue != null && explicitDue.isBefore(refDate) &&
              ChronoUnit.MONTHS.between(YearMonth.from(explicitDue), refYm) <= (maxSteps - 2).toLong() ->
              YearMonth.from(explicitDue)
            else -> refYm
          }
        }

        var ym = startYm
        for (i in 0 until maxSteps) {
          val candidate = ym.atDay(resolveEffectiveDayOfMonth(ym, targetDay))
          val iso = candidate.format(strictIsoFormatter)
          val key = periodKey(ob, iso)
          if (!isPeriodKeyCovered(ob.lastPaidKey, key)) {
            return iso
          }
          ym = ym.plusMonths(1)
        }
        startYm.atDay(resolveEffectiveDayOfMonth(startYm, targetDay)).format(strictIsoFormatter)
      }
    }
  }

  fun isObligationPaidThisPeriod(
    ob: ObligationEntity,
    referenceDateIso: String = todayISO(),
    linkedAccount: AccountEntity? = null
  ): Boolean {
    if (ob.done) return true
    if (ob.totalInstallments != null && (ob.paidInstallments ?: 0) >= ob.totalInstallments) return true
    val paidKey = ob.lastPaidKey ?: return false
    if (linkedAccount != null && linkedAccount.type == "CREDIT" && linkedAccount.cutoffDay != null && linkedAccount.cutoffDay in 1..31) {
      return isPeriodKeyCovered(paidKey, creditStatementCycleKey(linkedAccount, ob, referenceDateIso))
    }
    if (isPeriodKeyCovered(paidKey, periodKey(ob, referenceDateIso))) return true
    val upcomingIso = upcomingImmediateDueDateIso(ob, referenceDateIso)
    return upcomingIso != null && isPeriodKeyCovered(paidKey, periodKey(ob, upcomingIso))
  }

  /**
   * Fase 2 (Sección 4.5.2): Función unificada para saber si una obligación vence en una fecha `dateIso`
   * y aún está pendiente de pago en ese periodo. Usada tanto en Dashboard como en `CalendarScreen`.
   */
  fun isObligationDueInPeriod(
    ob: ObligationEntity,
    dateIso: String,
    excludeAlreadyPaid: Boolean = true
  ): Boolean {
    if (ob.done) return false
    if (ob.totalInstallments != null && (ob.paidInstallments ?: 0) >= ob.totalInstallments) return false
    if (excludeAlreadyPaid && isObligationPaidThisPeriod(ob, dateIso)) return false

    val date = parseIsoDateOrNull(dateIso) ?: return false
    val ym = YearMonth.from(date)
    return when (ob.frequency) {
      "ONCE" -> ob.dueDate == dateIso
      "WEEKLY" -> (ob.dayOfWeek ?: 1) == dayOfWeekZeroSunday(date)
      "BIMONTHLY" -> {
        val effectiveDay = resolveEffectiveDayOfMonth(ym, ob.dayOfMonth)
        date.dayOfMonth == effectiveDay && isBimonthlyDueMonth(ob, ym.year, ym.monthValue)
      }
      else -> {
        val effectiveDay = resolveEffectiveDayOfMonth(ym, ob.dayOfMonth)
        date.dayOfMonth == effectiveDay
      }
    }
  }

  fun nextDueDate(ob: ObligationEntity, fromDateIso: String = todayISO()): String {
    val today = parseIsoDateOrNull(fromDateIso) ?: todayLocalDate()

    if (ob.frequency == "ONCE") {
      return ob.dueDate?.takeIf { isValidIsoDate(it) } ?: today.format(strictIsoFormatter)
    }

    if (ob.frequency == "WEEKLY") {
      val targetDow = (ob.dayOfWeek ?: 1).coerceIn(0, 6) // 0=Dom..6=Sáb
      val currentDow = dayOfWeekZeroSunday(today)
      var diff = (targetDow - currentDow + 7) % 7
      if (diff == 0 && isObligationPaidThisPeriod(ob, today.format(strictIsoFormatter))) {
        diff = 7
      }
      return today.plusDays(diff.toLong()).format(strictIsoFormatter)
    }

    if (ob.frequency == "BIMONTHLY") {
      var ym = YearMonth.from(today)
      val targetDay = ob.dayOfMonth ?: parseIsoDateOrNull(ob.dueDate)?.dayOfMonth
      // Buscar el primer mes bimestral válido a partir del mes actual (máximo 12 iteraciones)
      for (step in 0..12) {
        if (isBimonthlyDueMonth(ob, ym.year, ym.monthValue)) {
          val day = resolveEffectiveDayOfMonth(ym, targetDay)
          val candidate = ym.atDay(day)
          val candidateIso = candidate.format(strictIsoFormatter)
          if (!candidate.isBefore(today) && !isObligationPaidThisPeriod(ob, candidateIso)) {
            return candidateIso
          }
        }
        ym = ym.plusMonths(1)
      }
      val fallbackDay = resolveEffectiveDayOfMonth(ym, targetDay)
      return ym.atDay(fallbackDay).format(strictIsoFormatter)
    }

    // MONTHLY
    var ym = YearMonth.from(today)
    val targetDay = ob.dayOfMonth ?: parseIsoDateOrNull(ob.dueDate)?.dayOfMonth
    val dayThisMonth = resolveEffectiveDayOfMonth(ym, targetDay)
    var candidate = ym.atDay(dayThisMonth)
    if (candidate.isBefore(today) || isObligationPaidThisPeriod(ob, candidate.format(strictIsoFormatter))) {
      ym = ym.plusMonths(1)
      candidate = ym.atDay(resolveEffectiveDayOfMonth(ym, targetDay))
    }
    return candidate.format(strictIsoFormatter)
  }

  /**
   * Fase 2 (Sección 4.5.4): Diferencia exacta en días calendario usando `java.time.LocalDate`
   * y `ChronoUnit.DAYS.between`, inmune a cambios de horario de verano (DST).
   */
  fun daysUntil(dateStr: String, fromDateIso: String = todayISO()): Int {
    val target = parseIsoDateOrNull(dateStr) ?: return 0
    val base = parseIsoDateOrNull(fromDateIso) ?: todayLocalDate()
    return ChronoUnit.DAYS.between(base, target).toInt()
  }

  fun daysBetweenInclusive(startDateIso: String, endDateIso: String): Int {
    val d1 = parseIsoDateOrNull(startDateIso) ?: return 30
    val d2 = parseIsoDateOrNull(endDateIso) ?: return 30
    return max(1, ChronoUnit.DAYS.between(d1, d2).toInt() + 1)
  }

  fun reminderBadgeLabel(ob: ObligationEntity): String {
    if (!ob.reminderEnabled) return "Sin aviso"
    val daysLabel = when (ob.reminderDaysBefore) {
      0 -> "El mismo día"
      1 -> "1 día antes"
      else -> "${ob.reminderDaysBefore} días antes"
    }
    val hourStr = String.format(Locale.US, "%02d:00", ob.reminderHour.coerceIn(0, 23))
    return "Aviso: $daysLabel • $hourStr"
  }

  fun nextReminderDateTimeLabel(ob: ObligationEntity): String {
    if (!ob.reminderEnabled) return "Desactivado"
    val dueStr = nextDueDate(ob)
    val dueDate = parseIsoDateOrNull(dueStr) ?: return dueStr
    val remDate = dueDate.minusDays(ob.reminderDaysBefore.coerceIn(0, 14).toLong())
    val hourStr = String.format(Locale.US, "%02d:00", ob.reminderHour.coerceIn(0, 23))
    return "${remDate.format(strictIsoFormatter)} a las $hourStr"
  }

  fun nextReminderDelaySeconds(ob: ObligationEntity, forceNextCycle: Boolean = false): Long? {
    if (!ob.reminderEnabled || ob.done) return null
    if (!forceNextCycle && isObligationPaidThisPeriod(ob)) return null
    return try {
      val dueStr = nextDueDate(ob)
      val dueDate = parseIsoDateOrNull(dueStr) ?: return null
      val hour = ob.reminderHour.coerceIn(0, 23)
      val daysBefore = ob.reminderDaysBefore.coerceIn(0, 14).toLong()
      val zone = appZoneId()
      val nowInstant = Instant.now()

      val dueDateTime = LocalDateTime.of(dueDate, LocalTime.of(hour, 0)).atZone(zone).toInstant()
      val targetDateTime = LocalDateTime.of(dueDate.minusDays(daysBefore), LocalTime.of(hour, 0)).atZone(zone).toInstant()

      if (!forceNextCycle && targetDateTime.toEpochMilli() > nowInstant.toEpochMilli() + 5_000L) {
        return (targetDateTime.toEpochMilli() - nowInstant.toEpochMilli()) / 1000L
      }

      if (!forceNextCycle && dueDateTime.toEpochMilli() > nowInstant.toEpochMilli() + 5_000L) {
        return (dueDateTime.toEpochMilli() - nowInstant.toEpochMilli()) / 1000L
      }

      val nextCycleDueDate = when (ob.frequency) {
        "ONCE" -> return null
        "WEEKLY" -> dueDate.plusDays(7)
        "BIMONTHLY" -> {
          val nextYm = YearMonth.from(dueDate).plusMonths(2)
          nextYm.atDay(resolveEffectiveDayOfMonth(nextYm, ob.dayOfMonth))
        }
        else -> {
          val nextYm = YearMonth.from(dueDate).plusMonths(1)
          nextYm.atDay(resolveEffectiveDayOfMonth(nextYm, ob.dayOfMonth))
        }
      }
      val nextCycleTarget = LocalDateTime.of(nextCycleDueDate.minusDays(daysBefore), LocalTime.of(hour, 0))
        .atZone(zone)
        .toInstant()
      val nextDiffSec = (nextCycleTarget.toEpochMilli() - nowInstant.toEpochMilli()) / 1000L
      if (nextDiffSec > 5L) nextDiffSec else null
    } catch (_: Exception) {
      null
    }
  }

  /**
   * Fase 2 (Sección 4.4.4): Único cálculo oficial de Puntaje de Salud Financiera (0..100) en 5 pilares.
   * Cada pilar aporta entre 0 y 20 puntos y la suma exacta de los 5 pilares es `totalScore` (`m.score`).
   * - Pilar 1 (0..20): Tasa de ahorro e inversión mensual (`savingsRate` o `explicitGoalSavingsRate`).
   * - Pilar 2 (0..20): Liquidez y fondo de emergencia (`emergencyMonths`).
   * - Pilar 3 (0..20): Utilización de líneas de crédito (`utilization`).
   * - Pilar 4 (0..20): Puntualidad de pagos programados (`overdue.size`).
   * - Pilar 5 (0..20): Control de presupuesto 50/30/20 y flujo proyectado (`budgets`, `projectedEOM`).
   */
  fun computeHealthScoreBreakdown(
    savingsRate: Double,
    explicitGoalSavingsRate: Double,
    emergencyMonths: Double,
    hasSufficientExpenseData: Boolean,
    liquidCents: Cents,
    utilization: Double,
    creditLimitCents: Cents,
    debtCents: Cents,
    overdueCount: Int,
    budgets: List<BudgetEntity>,
    byCatMapCents: Map<String, Cents>,
    projectedEomCents: Cents
  ): ScoreBreakdown {
    val effectiveSavRate = savingsRate
    val pillarSavings = when {
      effectiveSavRate >= 20.0 -> 20
      effectiveSavRate >= 10.0 -> 14
      effectiveSavRate > 0.0 -> 8
      else -> 3
    }

    val pillarLiquidity = when {
      !hasSufficientExpenseData -> if (liquidCents > 0L) 14 else 6
      emergencyMonths >= 3.0 -> 20
      emergencyMonths >= 1.5 -> 14
      emergencyMonths >= 0.5 -> 9
      else -> 4
    }

    val pillarUtilization = if (creditLimitCents <= 0L) {
      if (debtCents == 0L) 20 else 14
    } else {
      when {
        utilization <= 30.0 -> 20
        utilization <= 50.0 -> 14
        utilization <= 75.0 -> 8
        else -> 3
      }
    }

    val pillarPunctuality = if (overdueCount == 0) {
      20
    } else {
      max(2, 20 - overdueCount * 6)
    }

    val baseBudgetPoints = if (budgets.isEmpty()) {
      14
    } else {
      val exceeded = budgets.count { b ->
        val key = normalizeCategoryKey(b.category)
        (byCatMapCents[key] ?: 0L) > b.monthlyLimitCents && b.monthlyLimitCents > 0L
      }
      max(4, 20 - exceeded * 5)
    }
    val pillarBudget = if (projectedEomCents < 0L) {
      max(2, baseBudgetPoints - 4)
    } else {
      baseBudgetPoints
    }

    return ScoreBreakdown(
      pillarSavings = pillarSavings,
      pillarLiquidity = pillarLiquidity,
      pillarUtilization = pillarUtilization,
      pillarPunctuality = pillarPunctuality,
      pillarBudget = pillarBudget
    )
  }

  fun computeHealthScoreBreakdown(
    m: FinancialMetrics,
    budgets: List<BudgetEntity> = emptyList(),
    goals: List<GoalEntity> = emptyList()
  ): ScoreBreakdown = m.scoreBreakdown

  /**
   * Ronda 5A — Fuente única del capital MSI pendiente para una cuenta específica (en centavos exactos).
   * Suma ÚNICAMENTE obligaciones que cumplen TODAS estas condiciones:
   * - linkedAccountId == accountId
   * - type == "DEBT_INSTALLMENT"
   * - !done
   * - !isCutoffNotice
   * - totalInstallments != null
   * - (paidInstallments ?: 0) < totalInstallments
   *
   * Cada obligación aporta `max(0L, amountCents) * (totalInstallments - paidInstallments)`.
   * Excluye automáticamente avisos de corte (`isCutoffNotice == true`) y recordatorios automáticos
   * de pago de tarjeta (`totalInstallments == null`), sin depender nunca del título.
   */
  fun msiRemainingPrincipalCents(
    obligations: List<ObligationEntity>,
    accountId: String
  ): Cents {
    var total: Cents = 0L
    for (ob in obligations) {
      if (ob.linkedAccountId != accountId) continue
      if (ob.type != "DEBT_INSTALLMENT") continue
      if (ob.done) continue
      if (ob.isCutoffNotice) continue
      val totalInst = ob.totalInstallments ?: continue
      val paidInst = max(0, ob.paidInstallments ?: 0)
      if (paidInst >= totalInst) continue
      val remainingCount = (totalInst - paidInst).toLong()
      total += max(0L, ob.amountCents) * remainingCount
    }
    return total
  }

  /**
   * Ronda 5A — Crédito ocupado real de una cuenta (en centavos exactos).
   * Para tarjetas de crédito (`type == "CREDIT"`): suma el saldo revolvente (`max(0, balanceCents)`)
   * más el capital MSI pendiente (`msiRemainingPrincipalCents`).
   * Para préstamos y créditos departamentales (`LOAN`, `DEPARTMENTAL_CREDIT`, `CREDIT_DEPT`) y otras
   * cuentas: devuelve únicamente `max(0, balanceCents)` porque su saldo ya representa la deuda total
   * y sus obligaciones son el plan de pagos de esa misma deuda (evitando duplicación).
   */
  fun computePendingPartialMapForAccount(
    receipts: List<CreditCardPaymentReceiptEntity>
  ): Pair<Cents, Map<String, Cents>> {
    if (receipts.isEmpty()) return 0L to emptyMap()
    var total: Cents = 0L
    val byOb = LinkedHashMap<String, Cents>()
    for (r in receipts) {
      val rem = max(0L, r.partialMsiRemainingCents)
      if (rem <= 0L) continue
      total += rem
      val obId = r.partialMsiObligationId?.takeIf { it.isNotBlank() } ?: continue
      byOb[obId] = (byOb[obId] ?: 0L) + rem
    }
    return total to byOb
  }

  fun creditOccupiedCents(
    account: AccountEntity,
    obligations: List<ObligationEntity>,
    unconsumedPartialMsiCents: Cents = 0L
  ): Cents {
    val baseBalance = max(0L, account.balanceCents)
    return if (account.type == "CREDIT") {
      val rawMsi = msiRemainingPrincipalCents(obligations, account.id)
      val appliedPartial = min(rawMsi, max(0L, unconsumedPartialMsiCents))
      baseBalance + (rawMsi - appliedPartial)
    } else {
      baseBalance
    }
  }

  /**
   * Ronda 5A — Crédito disponible real de una cuenta (en centavos exactos), topeado inferiormente en 0.
   */
  fun creditAvailableCents(
    account: AccountEntity,
    obligations: List<ObligationEntity>,
    unconsumedPartialMsiCents: Cents = 0L
  ): Cents {
    val limitCents = max(0L, account.creditLimitCents ?: 0L)
    return max(0L, limitCents - creditOccupiedCents(account, obligations, unconsumedPartialMsiCents))
  }

  /**
   * Ronda 5A — Porcentaje real (sin tope superior) de uso de línea de crédito usando crédito ocupado.
   */
  fun creditUtilizationPct(
    account: AccountEntity,
    obligations: List<ObligationEntity>,
    unconsumedPartialMsiCents: Cents = 0L
  ): Double {
    val limitCents = account.creditLimitCents ?: 0L
    if (limitCents <= 0L) return 0.0
    return (creditOccupiedCents(account, obligations, unconsumedPartialMsiCents).toDouble() / limitCents.toDouble()) * 100.0
  }

  /**
   * Ronda 5A — Porcentaje de uso para barra/UI (topeado a 0..100%), manteniendo montos reales sin topar.
   */
  fun creditDisplayUtilizationPct(
    account: AccountEntity,
    obligations: List<ObligationEntity>,
    unconsumedPartialMsiCents: Cents = 0L
  ): Double = creditUtilizationPct(account, obligations, unconsumedPartialMsiCents).coerceIn(0.0, 100.0)

  /**
   * Desglose completo de deuda de una tarjeta de crédito construido sobre la fuente única
   * (`msiRemainingPrincipalCents`, `creditOccupiedCents`, `creditAvailableCents`).
   */
  fun computeCreditCardDebtBreakdown(
    account: AccountEntity,
    obligations: List<ObligationEntity>,
    unconsumedPartialMsiCents: Cents = 0L
  ): CreditCardDebtBreakdown {
    val revolvingCents = max(0L, account.balanceCents)
    val rawMsiRemaining = if (account.type == "CREDIT") {
      msiRemainingPrincipalCents(obligations, account.id)
    } else 0L
    val appliedPartial = min(rawMsiRemaining, max(0L, unconsumedPartialMsiCents))
    val msiRemaining = rawMsiRemaining - appliedPartial
    var monthlyCharge: Cents = 0L
    var activeCount = 0
    if (account.type == "CREDIT") {
      for (ob in obligations) {
        if (ob.linkedAccountId != account.id) continue
        if (ob.type != "DEBT_INSTALLMENT") continue
        if (ob.done || ob.isCutoffNotice) continue
        val totalInst = ob.totalInstallments ?: continue
        val paidInst = max(0, ob.paidInstallments ?: 0)
        if (paidInst >= totalInst) continue
        monthlyCharge += max(0L, ob.amountCents)
        activeCount++
      }
    }
    val totalOccupied = creditOccupiedCents(account, obligations, unconsumedPartialMsiCents)
    val limitCents = max(0L, account.creditLimitCents ?: 0L)
    val availCents = creditAvailableCents(account, obligations, unconsumedPartialMsiCents)
    val rawPct = creditUtilizationPct(account, obligations, unconsumedPartialMsiCents)
    val dispPct = rawPct.coerceIn(0.0, 100.0)
    return CreditCardDebtBreakdown(
      accountId = account.id,
      revolvingBalanceCents = revolvingCents,
      msiRemainingCents = msiRemaining,
      msiMonthlyChargeCents = monthlyCharge,
      totalDebtCents = totalOccupied,
      creditLimitCents = limitCents,
      availableCreditCents = availCents,
      activeMsiCount = activeCount,
      utilizationPct = rawPct,
      displayUtilizationPct = dispPct,
      unconsumedPartialMsiCents = appliedPartial
    )
  }

  /**
   * Ronda 6 (1c) — Porcentaje del saldo revolvente aplicado al cálculo del pago mínimo bancario.
   * Centralizado como constante de dominio para ajustarlo sin migrar el esquema de base de datos.
   */
  const val MIN_PAYMENT_REVOLVING_PCT: Int = 3

  /**
   * Ronda 6 (1b) — Calcula la fecha del último corte (`<= referenceDateIso`) para un `cutoffDay` dado.
   * Si `cutoffDay` es nulo o fuera de 1..31, devuelve el primer día del mes actual.
   * Si hoy es el día de corte, devuelve la fecha de hoy.
   */
  fun lastCutoffDate(
    cutoffDay: Int?,
    referenceDateIso: String = todayISO()
  ): LocalDate {
    val today = parseIsoDateOrNull(referenceDateIso) ?: todayLocalDate()
    if (cutoffDay == null || cutoffDay !in 1..31) {
      return today.withDayOfMonth(1)
    }
    val thisYm = YearMonth.from(today)
    val thisMonthCutoff = thisYm.atDay(resolveEffectiveDayOfMonth(thisYm, cutoffDay))
    return if (!thisMonthCutoff.isAfter(today)) {
      thisMonthCutoff
    } else {
      val prevYm = thisYm.minusMonths(1)
      prevYm.atDay(resolveEffectiveDayOfMonth(prevYm, cutoffDay))
    }
  }

  /**
   * Auditoría bancaria (Bloque 1.1) — "Compras desde el corte" (en centavos exactos):
   * Suma de movimientos `EXPENSE` de ESA tarjeta con fecha posterior al último corte y hasta `referenceDateIso`.
   * - Cuando `cutoffDay` es válido (1..31): cuenta SIEMPRE fechas ESTRICTAMENTE posteriores
   *   (`movDate > lastCutoffDate` y `movDate <= referenceDateIso`). Las compras del mero día de corte
   *   pertenecen al corte que cierra ese día, NO al siguiente mes.
   * - Cuando `cutoffDay` es null: cuenta desde el día 1 del mes actual inclusive (`>= día 1` y `<= hoy`).
   */
  fun creditPurchasesSinceCutoffCents(
    account: AccountEntity,
    movements: List<MovementEntity>,
    referenceDateIso: String = todayISO()
  ): Cents {
    val today = parseIsoDateOrNull(referenceDateIso) ?: todayLocalDate()
    val cutoff = lastCutoffDate(account.cutoffDay, referenceDateIso)
    val includeStartBoundary = account.cutoffDay == null || account.cutoffDay !in 1..31

    var sumCents: Cents = 0L
    for (mov in movements) {
      if (mov.accountId != account.id) continue
      if (mov.type != "EXPENSE") continue
      if (isInstallmentPlanTraceMovement(mov)) continue
      if (mov.amountCents <= 0L) continue
      val movDate = parseIsoDateOrNull(mov.date) ?: continue
      if (movDate.isAfter(today)) continue
      val afterStart = if (includeStartBoundary) !movDate.isBefore(cutoff) else movDate.isAfter(cutoff)
      if (afterStart) {
        sumCents += mov.amountCents
      }
    }
    return sumCents
  }

  /**
   * Auditoría bancaria / producción (Bloques 1.2, 1.3 y 2.2) — Lista determinista de obligaciones MSI / planes
   * fijos activos de la tarjeta exigibles en el ciclo de estado de cuenta actual y aún NO cubiertos.
   * - Excluye obligaciones cuya fecha de primer cobro (`dueDate`) es posterior a la fecha límite del corte actual.
   * - Protección legacy (Bloque 2.2): si una obligación existente en BD tiene `dueDate == null` y
   *   `paidInstallments == 0`, NO se cobra de golpe en un ciclo cerrado cuyo `lastCutoffDate` ya pasó si además
   *   la tarjeta ya tiene compras post-corte (queda proyectada para el próximo corte hasta que se asigne fecha).
   */
  fun creditEligibleMsiForStatementCycle(
    account: AccountEntity,
    obligations: List<ObligationEntity>,
    referenceDateIso: String = todayISO(),
    movements: List<MovementEntity> = emptyList()
  ): List<ObligationEntity> {
    if (account.type != "CREDIT") return emptyList()
    val refDate = parseIsoDateOrNull(referenceDateIso) ?: todayLocalDate()
    val statementDue = statementCycleDueDate(account, referenceDateIso)
    val statementYm = YearMonth.from(statementDue)
    val refYm = YearMonth.from(refDate)
    val hasValidCutoff = account.cutoffDay != null && account.cutoffDay in 1..31
    val lastCut = lastCutoffDate(account.cutoffDay, referenceDateIso)
    val hasPostCutoffPurchases = hasValidCutoff &&
      refDate.isAfter(lastCut) &&
      movements.isNotEmpty() &&
      creditPurchasesSinceCutoffCents(account, movements, referenceDateIso) > 0L

    return obligations
      .asSequence()
      .filter { ob ->
        if (ob.linkedAccountId != account.id) return@filter false
        if (ob.type != "DEBT_INSTALLMENT") return@filter false
        if (ob.done || ob.isCutoffNotice) return@filter false
        val totalInst = ob.totalInstallments ?: return@filter false
        val paidInst = max(0, ob.paidInstallments ?: 0)
        if (paidInst >= totalInst) return@filter false
        if (isObligationPaidThisPeriod(ob, referenceDateIso, account)) return@filter false

        val explicitDue = parseIsoDateOrNull(ob.dueDate)
        if (explicitDue != null && explicitDue.isAfter(statementDue)) return@filter false
        if (explicitDue == null && paidInst == 0 && hasPostCutoffPurchases) return@filter false

        when (ob.frequency) {
          "ONCE" -> explicitDue != null && !explicitDue.isAfter(statementDue)
          "BIMONTHLY" -> isBimonthlyDueMonth(ob, statementYm.year, statementYm.monthValue) ||
            isBimonthlyDueMonth(ob, refYm.year, refYm.monthValue)
          else -> true
        }
      }
      .sortedWith(
        compareBy<ObligationEntity>(
          { parseIsoDateOrNull(it.dueDate)?.toEpochDay() ?: Long.MAX_VALUE },
          { it.dayOfMonth ?: 31 },
          { it.id }
        )
      )
      .toList()
  }

  /**
   * Auditoría bancaria (Bloque 1.2/1.3) — Suma de 1 mensualidad de cada obligación MSI activa de la tarjeta
   * exigible en el ciclo de estado de cuenta actual y aún no cubierta (en centavos exactos).
   */
  fun creditPeriodMsiChargeCents(
    account: AccountEntity,
    obligations: List<ObligationEntity>,
    referenceDateIso: String = todayISO(),
    movements: List<MovementEntity> = emptyList()
  ): Cents = creditEligibleMsiForStatementCycle(account, obligations, referenceDateIso, movements)
    .sumOf { max(0L, it.amountCents) }

  /**
   * Auditoría bancaria (Bloque 1.2) — Fórmula pura del "Pago mínimo" bancario (en centavos exactos):
   * `min(topePago, cargoMsiPeriodo + roundHalfEven(saldoFacturado * MIN_PAYMENT_REVOLVING_PCT / 100))`.
   * Usa `BigDecimal` con `RoundingMode.HALF_EVEN` para evitar errores de punto flotante.
   */
  fun creditMinimumPaymentCents(
    totalDebtCents: Cents,
    revolvingBalanceCents: Cents,
    msiPeriodChargeCents: Cents,
    minimumPaymentFixedCents: Cents? = null
  ): Cents {
    val safeTotalDebt = max(0L, totalDebtCents)
    if (safeTotalDebt <= 0L) return 0L
    val safeMsiCharge = max(0L, msiPeriodChargeCents)
    if (minimumPaymentFixedCents != null) {
      val fixedPlusMsi = max(0L, minimumPaymentFixedCents) + safeMsiCharge
      return min(safeTotalDebt, fixedPlusMsi)
    }
    val safeRevolving = max(0L, revolvingBalanceCents)
    val revolvingPctCents = if (safeRevolving > 0L) {
      BigDecimal.valueOf(safeRevolving)
        .multiply(BigDecimal.valueOf(MIN_PAYMENT_REVOLVING_PCT.toLong()))
        .divide(BigDecimal.valueOf(100L), 0, RoundingMode.HALF_EVEN)
        .toLong()
    } else {
      0L
    }
    val rawMin = safeMsiCharge + revolvingPctCents
    return min(safeTotalDebt, rawMin)
  }

  /**
   * Auditoría bancaria / producción (Bloques 1.2 y 3.1) — Única fuente de verdad del resumen de estado de cuenta
   * de una tarjeta `CREDIT` en México:
   * - `unbilledRevolvingCents = min(revolvingTotalCents, purchasesSinceCutoffCents)` (soporta prepagos y diferimientos)
   * - `billedRevolvingCents = max(0L, revolvingTotalCents - unbilledRevolvingCents)`
   * - `paymentNoInterestCents = min(totalDebtCents, billedRevolvingCents + msiPeriodChargeCents)`
   * - `nextCycleMsiChargeCents`: cuotas MSI/planes fijos que caerán en el siguiente corte
   * - `nextStatementEstimateCents = unbilledRevolvingCents + nextCycleMsiChargeCents`
   */
  fun computeCreditCardStatementSummary(
    account: AccountEntity,
    movements: List<MovementEntity>,
    obligations: List<ObligationEntity>,
    referenceDateIso: String = todayISO(),
    unconsumedPartialMsiCents: Cents = 0L,
    partialByObligationId: Map<String, Cents> = emptyMap()
  ): CreditCardStatementSummary {
    val lastCut = lastCutoffDate(account.cutoffDay, referenceDateIso)
    val nextCut = nextCutoffDate(account.cutoffDay, referenceDateIso)
    val nextCutIso = nextCut.format(strictIsoFormatter)
    val dueDate = statementCycleDueDate(account, referenceDateIso)
    val nextCycleDueDate = statementCycleDueDate(account, nextCutIso)
    val nextCycleDueIso = nextCycleDueDate.format(strictIsoFormatter)
    val nextCycleYm = YearMonth.from(nextCycleDueDate)
    val cycleKey = creditStatementCycleKey(account, null, referenceDateIso)

    val revolvingTotalCents = max(0L, account.balanceCents)
    val purchasesSinceCutoffCents = if (account.type == "CREDIT") {
      creditPurchasesSinceCutoffCents(account, movements, referenceDateIso)
    } else {
      0L
    }
    val unbilledRevolvingCents = min(revolvingTotalCents, purchasesSinceCutoffCents)
    val billedRevolvingCents = max(0L, revolvingTotalCents - unbilledRevolvingCents)
    val eligibleMsi = if (account.type == "CREDIT") {
      creditEligibleMsiForStatementCycle(account, obligations, referenceDateIso, movements)
    } else {
      emptyList()
    }
    val eligibleMsiIds = eligibleMsi.map { it.id }.toSet()
    val rawMsiPeriodChargeCents = eligibleMsi.sumOf { max(0L, it.amountCents) }
    val msiPeriodPartialApplied = eligibleMsi.sumOf { ob ->
      min(max(0L, ob.amountCents), max(0L, partialByObligationId[ob.id] ?: 0L))
    }
    val msiPeriodChargeCents = max(0L, rawMsiPeriodChargeCents - msiPeriodPartialApplied)

    // Bloque 3.1: Cargo MSI/planes fijos que corresponderá al próximo estado de cuenta (`nextCycleDueDate`)
    var nextCycleMsiChargeCents: Cents = 0L
    if (account.type == "CREDIT") {
      for (ob in obligations) {
        if (ob.linkedAccountId != account.id) continue
        if (ob.type != "DEBT_INSTALLMENT") continue
        if (ob.done || ob.isCutoffNotice) continue
        val totalInst = ob.totalInstallments ?: continue
        val paidInst = max(0, ob.paidInstallments ?: 0)
        val remaining = totalInst - paidInst
        if (remaining <= 0) continue

        val explicitDue = parseIsoDateOrNull(ob.dueDate)
        if (explicitDue != null && explicitDue.isAfter(nextCycleDueDate)) continue

        val nextCycleObKey = periodKey(ob, nextCycleDueIso)
        if (isPeriodKeyCovered(ob.lastPaidKey, nextCycleObKey)) continue

        val freqMatches = when (ob.frequency) {
          "ONCE" -> explicitDue != null && explicitDue.isAfter(dueDate) && !explicitDue.isAfter(nextCycleDueDate)
          "BIMONTHLY" -> isBimonthlyDueMonth(ob, nextCycleYm.year, nextCycleYm.monthValue)
          else -> true
        }
        if (!freqMatches) continue

        val isPendingInCurrentCycle = ob.id in eligibleMsiIds
        val qualifiesForNextCycle = if (isPendingInCurrentCycle) remaining >= 2 else remaining >= 1
        if (qualifiesForNextCycle) {
          val obMonthly = max(0L, ob.amountCents)
          val partialCreditForNext = if (!isPendingInCurrentCycle) {
            min(obMonthly, max(0L, partialByObligationId[ob.id] ?: 0L))
          } else {
            0L
          }
          nextCycleMsiChargeCents += max(0L, obMonthly - partialCreditForNext)
        }
      }
    }

    val nextStatementEstimateCents = unbilledRevolvingCents + nextCycleMsiChargeCents
    val rawMsiRemainingCents = if (account.type == "CREDIT") {
      msiRemainingPrincipalCents(obligations, account.id)
    } else {
      0L
    }
    val appliedPartialCents = min(rawMsiRemainingCents, max(0L, unconsumedPartialMsiCents))
    val msiRemainingCents = rawMsiRemainingCents - appliedPartialCents
    val totalDebtCents = revolvingTotalCents + msiRemainingCents
    val paymentNoInterestCents = min(totalDebtCents, billedRevolvingCents + msiPeriodChargeCents)
    val minimumPaymentCents = creditMinimumPaymentCents(
      totalDebtCents = paymentNoInterestCents,
      revolvingBalanceCents = billedRevolvingCents,
      msiPeriodChargeCents = msiPeriodChargeCents,
      minimumPaymentFixedCents = account.minimumPaymentFixedCents
    )
    val limitCents = max(0L, account.creditLimitCents ?: 0L)
    val availableCents = max(0L, limitCents - totalDebtCents)
    val rawUtil = if (limitCents > 0L) {
      (totalDebtCents.toDouble() / limitCents.toDouble()) * 100.0
    } else {
      0.0
    }
    val displayUtil = rawUtil.coerceIn(0.0, 100.0)

    return CreditCardStatementSummary(
      accountId = account.id,
      revolvingTotalCents = revolvingTotalCents,
      purchasesSinceCutoffCents = purchasesSinceCutoffCents,
      unbilledRevolvingCents = unbilledRevolvingCents,
      billedRevolvingCents = billedRevolvingCents,
      msiPeriodChargeCents = msiPeriodChargeCents,
      paymentNoInterestCents = paymentNoInterestCents,
      minimumPaymentCents = minimumPaymentCents,
      nextCycleMsiChargeCents = nextCycleMsiChargeCents,
      nextStatementEstimateCents = nextStatementEstimateCents,
      msiRemainingPrincipalCents = msiRemainingCents,
      totalDebtCents = totalDebtCents,
      availableCreditCents = availableCents,
      creditLimitCents = limitCents,
      rawUtilizationPct = rawUtil,
      displayUtilizationPct = displayUtil,
      lastCutoffDateIso = lastCut.format(strictIsoFormatter),
      nextCutoffDateIso = nextCutIso,
      currentPaymentDueDateIso = dueDate.format(strictIsoFormatter),
      nextCyclePaymentDueDateIso = nextCycleDueIso,
      statementCycleKey = cycleKey,
      eligibleMsiObligations = eligibleMsi,
      unconsumedPartialMsiCents = appliedPartialCents
    )
  }

  /**
   * Sobrecarga de "Pago mínimo" delegando en `computeCreditCardStatementSummary`.
   */
  fun creditMinimumPaymentCents(
    account: AccountEntity,
    obligations: List<ObligationEntity>,
    referenceDateIso: String = todayISO()
  ): Cents {
    if (account.type != "CREDIT") return max(0L, account.balanceCents)
    return computeCreditCardStatementSummary(
      account = account,
      movements = emptyList(),
      obligations = obligations,
      referenceDateIso = referenceDateIso
    ).minimumPaymentCents
  }

  fun creditMinimumPaymentCents(
    account: AccountEntity,
    movements: List<MovementEntity>,
    obligations: List<ObligationEntity>,
    referenceDateIso: String = todayISO()
  ): Cents {
    if (account.type != "CREDIT") return max(0L, account.balanceCents)
    return computeCreditCardStatementSummary(
      account = account,
      movements = movements,
      obligations = obligations,
      referenceDateIso = referenceDateIso
    ).minimumPaymentCents
  }

  /**
   * Extrae los años distintos con movimientos para una cuenta específica ordenados descendentemente.
   */
  fun extractAccountMovementYears(
    movements: List<MovementEntity>,
    accountId: String
  ): List<Int> = movements
    .asSequence()
    .filter { it.accountId == accountId || it.toAccountId == accountId }
    .mapNotNull { it.date.take(4).toIntOrNull() }
    .distinct()
    .sortedDescending()
    .toList()

  /**
   * Filtra movimientos de una cuenta específica por año y opcionalmente por mes (1..12).
   */
  fun filterAccountMovementsByYearMonth(
    movements: List<MovementEntity>,
    accountId: String,
    year: Int,
    month: Int? = null
  ): List<MovementEntity> {
    val prefix = if (month != null) {
      "%04d-%02d".format(Locale.US, year, month)
    } else {
      "%04d-".format(Locale.US, year)
    }
    return movements.filter { mov ->
      (mov.accountId == accountId || mov.toAccountId == accountId) && mov.date.startsWith(prefix)
    }
  }

  fun computeMetrics(
    accounts: List<AccountEntity>,
    movements: List<MovementEntity>,
    obligations: List<ObligationEntity>,
    budgets: List<BudgetEntity>,
    goals: List<GoalEntity>,
    creditCardReceipts: List<CreditCardPaymentReceiptEntity> = emptyList(),
    referenceDateIso: String? = null
  ): FinancialMetrics {
    // 1. Una sola pasada O(A) sobre cuentas en centavos exactos (`Cents`)
    val todayDate = referenceDateIso?.let { parseIsoDateOrNull(it) } ?: todayLocalDate()
    val todayIso = todayDate.format(strictIsoFormatter)
    val activeAccounts = ArrayList<AccountEntity>(accounts.size)
    val cancelledAccounts = ArrayList<AccountEntity>()
    val accountsById = accounts.associateBy { it.id }
    var liquidCents: Cents = 0L
    var debtCardsCents: Cents = 0L
    var debtCardsRevolvingCents: Cents = 0L
    var debtCardsMsiCents: Cents = 0L
    val creditCardBreakdowns = LinkedHashMap<String, CreditCardDebtBreakdown>()
    val creditCardStatements = LinkedHashMap<String, CreditCardStatementSummary>()
    var debtLoansCents: Cents = 0L
    var creditLimitCents: Cents = 0L
    var interestMonthlyPesos = 0.0
    var interestAnnualEffectivePesos = 0.0
    var weightedEffectiveAnnualSum = 0.0
    var debtWithAprPesos = 0.0

    val hasActiveCreditCards = accounts.any { it.status != "CANCELLED" && it.type == "CREDIT" }
    val movementsByAccountId: Map<String, List<MovementEntity>> = if (hasActiveCreditCards) {
      movements.groupBy { it.accountId }
    } else {
      emptyMap()
    }
    val obligationsByAccountId: Map<String, List<ObligationEntity>> = if (hasActiveCreditCards) {
      val grouped = LinkedHashMap<String, MutableList<ObligationEntity>>()
      for (ob in obligations) {
        val accId = ob.linkedAccountId ?: continue
        grouped.getOrPut(accId) { ArrayList() }.add(ob)
      }
      grouped
    } else {
      emptyMap()
    }
    val pendingReceiptsByAccountId: Map<String, List<CreditCardPaymentReceiptEntity>> =
      if (hasActiveCreditCards && creditCardReceipts.isNotEmpty()) {
        creditCardReceipts
          .filter { it.partialMsiRemainingCents > 0L }
          .groupBy { it.creditAccountId }
      } else {
        emptyMap()
      }

    for (acc in accounts) {
      if (acc.status == "CANCELLED") {
        cancelledAccounts.add(acc)
      } else {
        activeAccounts.add(acc)
        when (acc.type) {
          "DEBIT", "CASH" -> liquidCents += acc.balanceCents
          "CREDIT" -> {
            // Ronda 5A + Auditoría bancaria: única fuente de verdad (estado de cuenta + desglose de deuda)
            val cardMovements = movementsByAccountId[acc.id].orEmpty()
            val cardObligations = obligationsByAccountId[acc.id].orEmpty()
            val (partialTotalCents, partialByObId) = computePendingPartialMapForAccount(
              pendingReceiptsByAccountId[acc.id].orEmpty()
            )
            val bd = computeCreditCardDebtBreakdown(acc, cardObligations, partialTotalCents)
            val stmt = computeCreditCardStatementSummary(
              account = acc,
              movements = cardMovements,
              obligations = cardObligations,
              referenceDateIso = todayIso,
              unconsumedPartialMsiCents = partialTotalCents,
              partialByObligationId = partialByObId
            )
            creditCardBreakdowns[acc.id] = bd
            creditCardStatements[acc.id] = stmt
            debtCardsRevolvingCents += bd.revolvingBalanceCents
            debtCardsMsiCents += bd.msiRemainingCents
            debtCardsCents += bd.totalDebtCents
            creditLimitCents += max(0L, acc.creditLimitCents ?: 0L)
          }
          "LOAN", "DEPARTMENTAL_CREDIT", "CREDIT_DEPT" -> {
            // Su saldo ya representa la deuda total; sus obligaciones son el plan de pagos (no sumar MSI)
            debtLoansCents += max(0L, acc.balanceCents)
          }
        }
        // Auditoría (Bloque 2.3): Interés del mes actual = saldo * (apr / 100 / 12).
        // Proyección anual compuesta = saldo * (TEA / 100), NUNCA TEA / 12.
        val aprPct = acc.apr ?: 0.0
        if (acc.isDebtType && acc.balanceCents > 0L && aprPct > 0.0) {
          val balPesos = acc.balanceCents.toPesos()
          val monthlyInterest = (balPesos * (aprPct / 100.0)) / 12.0
          val effAnnualPct = effectiveAnnualRateFromNominal(aprPct)
          val annualEffectiveInterest = balPesos * (effAnnualPct / 100.0)
          interestMonthlyPesos += monthlyInterest
          interestAnnualEffectivePesos += annualEffectiveInterest
          weightedEffectiveAnnualSum += balPesos * effAnnualPct
          debtWithAprPesos += balPesos
        }
      }
    }

    val debtCents: Cents = debtCardsCents + debtLoansCents
    var goalsSavedCents: Cents = 0L
    for (g in goals) {
      goalsSavedCents += max(0L, g.savedCents)
    }
    val netWorthCents: Cents = liquidCents - debtCents + goalsSavedCents
    val rawUtilization = if (creditLimitCents > 0L) {
      (debtCardsCents.toDouble() / creditLimitCents.toDouble()) * 100.0
    } else {
      0.0
    }
    val displayUtilization = rawUtilization.coerceIn(0.0, 100.0)
    val weightedEffectiveAnnualPct = if (debtWithAprPesos > 0.0) {
      weightedEffectiveAnnualSum / debtWithAprPesos
    } else {
      0.0
    }

    // 2. Cubetas de 6 meses usando java.time.YearMonth y una sola pasada O(N) en centavos
    val currentYmObj = YearMonth.from(todayDate)
    val ym = "%04d-%02d".format(Locale.US, currentYmObj.year, currentYmObj.monthValue)
    val monthKeys = Array(6) { "" }
    val monthLabels = Array(6) { "" }
    val monthIncBucketsCents = LongArray(6)
    val monthExpBucketsCents = LongArray(6)
    val monthKeyToIndex = HashMap<String, Int>(8)

    for (idx in 0..5) {
      val offset = (5 - idx).toLong()
      val ymTarget = currentYmObj.minusMonths(offset)
      val k = "%04d-%02d".format(Locale.US, ymTarget.year, ymTarget.monthValue)
      monthKeys[idx] = k
      monthLabels[idx] = MONTH_LABELS[ymTarget.monthValue - 1]
      monthKeyToIndex[k] = idx
    }

    var incMCents: Cents = 0L
    var expMCents: Cents = 0L
    var savMCents: Cents = 0L
    var debtPaymentsMCents: Cents = 0L
    var transferMCents: Cents = 0L
    var adjustMCents: Cents = 0L
    val byCatCentsMap = HashMap<String, Cents>()
    val byCatDisplayNames = HashMap<String, String>()

    for (m in movements) {
      val movYm = try {
        ymOf(m.date)
      } catch (_: IllegalArgumentException) {
        com.example.data.security.SecurityAuditLogger.recordEvent(
          "INVALID_MOVEMENT_DATE",
          "Movimiento ${m.id} excluido de métricas por fecha inválida"
        )
        continue
      }
      val catMetric = categorizeForMetrics(m, accountsById)
      if (movYm == ym) {
        if (catMetric.countsAsIncome) {
          incMCents += catMetric.amountCents
        }
        if (catMetric.countsAsExpense) {
          expMCents += catMetric.amountCents
          val key = catMetric.normalizedCategoryKey
          byCatCentsMap[key] = (byCatCentsMap[key] ?: 0L) + catMetric.amountCents
          if (!byCatDisplayNames.containsKey(key)) {
            byCatDisplayNames[key] = catMetric.displayCategory
          }
        }
        if (catMetric.countsAsDebtPayment) {
          debtPaymentsMCents += catMetric.amountCents
        }
        if (catMetric.countsAsSaving) {
          savMCents += catMetric.amountCents
        }
        if (catMetric.countsAsTransfer) {
          transferMCents += catMetric.amountCents
        }
        if (catMetric.countsAsAdjust) {
          adjustMCents += catMetric.amountCents
        }
      }

      val bucketIdx = monthKeyToIndex[movYm]
      if (bucketIdx != null) {
        if (catMetric.countsAsIncome) {
          monthIncBucketsCents[bucketIdx] += catMetric.amountCents
        }
        if (catMetric.countsAsExpense) {
          monthExpBucketsCents[bucketIdx] += catMetric.amountCents
        }
      }
    }

    val byCat = byCatCentsMap.entries
      .sortedByDescending { it.value }
      .map { (normKey, cents) ->
        (byCatDisplayNames[normKey] ?: normKey) to cents.toPesos()
      }

    val months6 = List(6) { idx ->
      MonthBarData(
        ym = monthKeys[idx],
        label = monthLabels[idx],
        inc = monthIncBucketsCents[idx].toPesos(),
        exp = monthExpBucketsCents[idx].toPesos()
      )
    }

    // 3. Obligaciones próximas (14 días) con ciclo bancario real y sin doble conteo de tarjeta CREDIT
    val activeObs = ArrayList<ObligationWithDue>(obligations.size)
    for (o in obligations) {
      if (!o.done && (o.totalInstallments == null || (o.paidInstallments ?: 0) < o.totalInstallments)) {
        val linkedAcc = o.linkedAccountId?.let { accountsById[it] }
        val due = nextUnpaidDueDateIso(o, todayIso, linkedAcc)
        activeObs.add(
          ObligationWithDue(
            obligation = o,
            due = due,
            days = daysUntil(due, todayIso),
            paid = isObligationPaidThisPeriod(o, todayIso, linkedAcc),
            dueDayAdjustmentLabel = dueDayAdjustmentNote(o, due)
          )
        )
      }
    }
    activeObs.sortBy { it.days }

    val overdue = ArrayList<ObligationWithDue>()
    val next14 = ArrayList<ObligationWithDue>()
    var upcomingExpCents: Cents = 0L
    var upcomingIncCents: Cents = 0L
    val projectedCreditCardIds = HashSet<String>()

    for (item in activeObs) {
      if (!item.paid) {
        val linkedAcc = item.obligation.linkedAccountId?.let { accountsById[it] }
        val isCreditMsi = linkedAcc?.type == "CREDIT" && item.obligation.totalInstallments != null
        if (!item.obligation.isCutoffNotice && !isCreditMsi && item.days < 0) {
          overdue.add(item)
        }
        if (item.days <= 14) {
          next14.add(item)
          if (!item.obligation.isCutoffNotice) {
            if (item.obligation.type == "INCOME") {
              val occurrencesIn14Days = if (item.obligation.frequency == "WEEKLY" && item.days in 0..7) 2L else 1L
              upcomingIncCents += item.obligation.amountCents * occurrencesIn14Days
            } else if (linkedAcc?.type == "CREDIT") {
              // Auditoría (Bloque 2.4): Proyectar una sola vez por tarjeta el pago para no generar intereses
              // (`billedRevolvingCents + msiPeriodChargeCents`) sin duplicar `"Pago tarjeta X"` + MSI.
              if (projectedCreditCardIds.add(linkedAcc.id)) {
                val stmt = creditCardStatements[linkedAcc.id]
                upcomingExpCents += stmt?.paymentNoInterestCents ?: item.obligation.amountCents
              }
            } else {
              val occurrencesIn14Days = if (item.obligation.frequency == "WEEKLY" && item.days in 0..7) 2L else 1L
              upcomingExpCents += item.obligation.amountCents * occurrencesIn14Days
            }
          }
        }
      }
    }

    val projectedEomCents: Cents = liquidCents + upcomingIncCents - upcomingExpCents

    // Auditoría (Bloque 2.2):
    // - `savingsRate = (incM - expM) / incM * 100` (ahorro total real del mes: metas + excedente;
    //   negativo únicamente si expM > incM).
    // - `freeCashflowRate = (incM - expM - savM) / incM * 100` (flujo libre aún no asignado a metas).
    // - `explicitGoalSavingsRate = savM / incM * 100` (aportes explícitos a metas).
    val savingsRate = if (incMCents > 0L) {
      ((incMCents - expMCents).toDouble() / incMCents.toDouble()) * 100.0
    } else {
      0.0
    }
    val freeCashflowRate = if (incMCents > 0L) {
      ((incMCents - expMCents - savMCents).toDouble() / incMCents.toDouble()) * 100.0
    } else {
      0.0
    }
    val explicitGoalSavingsRate = if (incMCents > 0L) {
      (savMCents.toDouble() / incMCents.toDouble()) * 100.0
    } else {
      0.0
    }

    // Fase 2 (Sección 4.2.3): `emergencyMonths` usa el promedio de gasto de los últimos 3 meses con denominador fijo (3.0).
    // Requiere al menos 3 meses con actividad de gasto para considerarse "suficiente"; de lo contrario marca falta de datos.
    val last3MonthsExp = monthExpBucketsCents.takeLast(3)
    val monthsWithExpCount = last3MonthsExp.count { it > 0L }
    val hasSufficientExpenseData = monthsWithExpCount >= 3
    val avgExpCents: Double = last3MonthsExp.sum().toDouble() / 3.0
    val emergencyMonths = if (hasSufficientExpenseData && avgExpCents > 0.0) {
      min(36.0, (liquidCents + goalsSavedCents).toDouble() / avgExpCents)
    } else {
      0.0
    }

    // Promedio de ingresos de los últimos 3 meses con actividad (para Presupuesto 50/30/20 cuando incM == 0)
    val last3Inc = monthIncBucketsCents.takeLast(3).filter { it > 0L }
    val avgInc3MPesos = if (last3Inc.isNotEmpty()) (last3Inc.average() / 100.0) else 0.0

    // Puntaje unificado en 5 pilares (0..100) usando el ahorro total real (`savingsRate`)
    val scoreBreakdown = computeHealthScoreBreakdown(
      savingsRate = savingsRate,
      explicitGoalSavingsRate = explicitGoalSavingsRate,
      emergencyMonths = emergencyMonths,
      hasSufficientExpenseData = hasSufficientExpenseData,
      liquidCents = liquidCents,
      utilization = rawUtilization,
      creditLimitCents = creditLimitCents,
      debtCents = debtCents,
      overdueCount = overdue.size,
      budgets = budgets,
      byCatMapCents = byCatCentsMap,
      projectedEomCents = projectedEomCents
    )

    return FinancialMetrics(
      activeAccounts = activeAccounts,
      cancelledAccounts = cancelledAccounts,
      liquid = liquidCents.toPesos(),
      debtCards = debtCardsCents.toPesos(),
      debtCardsRevolving = debtCardsRevolvingCents.toPesos(),
      debtCardsMsi = debtCardsMsiCents.toPesos(),
      creditCardBreakdowns = creditCardBreakdowns,
      creditCardStatements = creditCardStatements,
      debtLoans = debtLoansCents.toPesos(),
      debt = debtCents.toPesos(),
      goalsSaved = goalsSavedCents.toPesos(),
      netWorth = netWorthCents.toPesos(),
      creditLimit = creditLimitCents.toPesos(),
      utilization = rawUtilization,
      displayUtilization = displayUtilization,
      interestMonthly = interestMonthlyPesos,
      effectiveInterestMonthly = interestMonthlyPesos,
      interestAnnualEffective = interestAnnualEffectivePesos,
      effectiveAnnualRatePct = weightedEffectiveAnnualPct,
      incM = incMCents.toPesos(),
      expM = expMCents.toPesos(),
      savM = savMCents.toPesos(),
      debtPaymentsM = debtPaymentsMCents.toPesos(),
      transferM = transferMCents.toPesos(),
      adjustM = adjustMCents.toPesos(),
      avgMonthlyExpense = avgExpCents / 100.0,
      avgMonthlyIncome3M = avgInc3MPesos,
      hasSufficientExpenseData = hasSufficientExpenseData,
      byCat = byCat,
      months6 = months6,
      overdue = overdue,
      next14 = next14,
      upcomingExp = upcomingExpCents.toPesos(),
      upcomingInc = upcomingIncCents.toPesos(),
      projectedEOM = projectedEomCents.toPesos(),
      savingsRate = savingsRate,
      freeCashflowRate = freeCashflowRate,
      explicitGoalSavingsRate = explicitGoalSavingsRate,
      emergencyMonths = emergencyMonths,
      scoreBreakdown = scoreBreakdown,
      score = scoreBreakdown.totalScore
    )
  }

  fun buildAdvice(
    accounts: List<AccountEntity>,
    budgets: List<BudgetEntity>,
    goals: List<GoalEntity>,
    m: FinancialMetrics
  ): List<AdviceItem> {
    val tips = mutableListOf<AdviceItem>()

    if (m.overdue.isNotEmpty()) {
      val sum = m.overdue.sumOf { it.obligation.amount }
      tips.add(
        AdviceItem(
          level = "danger",
          title = "${m.overdue.size} pago(s) vencido(s) por ${money(sum)}",
          body = "Prioriza liquidarlos hoy para evitar cargos moratorios e impacto en tu historial crediticio.",
          ctaText = "Ver pagos",
          ctaScreen = AppScreen.OBLIGATIONS
        )
      )
    }

    if (m.projectedEOM < 0.0) {
      tips.add(
        AdviceItem(
          level = "danger",
          title = "Proyección a 14 días en déficit (${money(m.projectedEOM)})",
          body = "Tus pagos próximos a 14 días (${money(m.upcomingExp)}) superan tu liquidez disponible (${money(m.liquid)}). Pospón gastos no esenciales.",
          ctaText = "Revisar calendario",
          ctaScreen = AppScreen.CALENDAR
        )
      )
    }

    if (m.creditLimit > 0.0 && m.displayUtilization > 30.0) {
      val targetDebt = m.creditLimit * 0.30
      val needPay = max(0.0, m.debtCards - targetDebt)
      val cappedPct = m.displayUtilization.roundToInt()
      tips.add(
        AdviceItem(
          level = if (m.displayUtilization > 60.0) "danger" else "warn",
          title = "Uso de tarjetas al $cappedPct% (recomendado ≤ 30%)",
          body = "Abona al menos ${money(needPay)} antes de tu fecha de corte para mejorar tu puntaje y reducir intereses.",
          ctaText = "Ver tarjetas",
          ctaScreen = AppScreen.ACCOUNTS
        )
      )
    }

    val debtAccounts = accounts
      .filter { it.status != "CANCELLED" && it.isDebtType && it.balanceCents > 0L && (it.apr ?: 0.0) > 0.0 }
      .sortedByDescending { it.apr ?: 0.0 }

    if (debtAccounts.isNotEmpty() && m.interestMonthly > 50.0) {
      val top = debtAccounts.first()
      val effTea = effectiveAnnualRateFromNominal(top.apr ?: 0.0)
      tips.add(
        AdviceItem(
          level = "warn",
          title = "Interés simple: ${money(m.interestMonthly)}/mes (TEA efectiva ${"%.1f".format(Locale.US, effTea)}%)",
          body = "Método Avalancha: dirige pagos extra a \"${top.name}\" (${top.apr ?: 0.0}% nominal anual / ${"%.1f".format(Locale.US, effTea)}% efectiva con capitalización mensual).",
          ctaText = "Plan de deuda",
          ctaScreen = AppScreen.COACH
        )
      )
    }

    if (m.incM > 0.0 && m.savingsRate < 15.0) {
      val suggested = max(0.0, m.incM * 0.20 - max(0.0, m.incM - m.expM))
      tips.add(
        AdviceItem(
          level = "info",
          title = "Tasa de ahorro libre del mes: ${m.savingsRate.roundToInt()}% (meta 20%)",
          body = "Según la regla 50/30/20, intenta separar ${money(suggested)} adicionales al recibir tus ingresos.",
          ctaText = "Presupuesto 50/30/20",
          ctaScreen = AppScreen.BUDGET
        )
      )
    }

    val catMap = m.byCat.associate { normalizeCategoryKey(it.first) to it.second }
    budgets.forEach { b ->
      val spent = catMap[normalizeCategoryKey(b.category)] ?: 0.0
      if (b.monthlyLimit > 0.0 && spent > b.monthlyLimit) {
        tips.add(
          AdviceItem(
            level = "warn",
            title = "Presupuesto excedido en ${b.category}",
            body = "Gastaste ${money(spent)} de un límite de ${money(b.monthlyLimit)} (+${money(spent - b.monthlyLimit)}).",
            ctaText = "Ajustar límite",
            ctaScreen = AppScreen.BUDGET
          )
        )
      }
    }

    if (m.hasSufficientExpenseData && m.emergencyMonths < 3.0 && m.avgMonthlyExpense > 0.0) {
      val target = m.avgMonthlyExpense * 3.0
      tips.add(
        AdviceItem(
          level = "info",
          title = "Fondo de emergencia: ${"%.1f".format(Locale.US, m.emergencyMonths)} meses cubiertos",
          body = "Tu colchón ideal de 3 meses (según tu gasto promedio) equivale a ${money(target)}. Automatiza un apartado mensual.",
          ctaText = "Crear meta",
          ctaScreen = AppScreen.GOALS
        )
      )
    }

    if (tips.isEmpty()) {
      tips.add(
        AdviceItem(
          level = "good",
          title = "¡Finanzas bajo control!",
          body = "Sin pagos vencidos, liquidez positiva y uso saludable de crédito. Mantén el ritmo aportando a tus metas.",
          ctaText = "Ver metas",
          ctaScreen = AppScreen.GOALS
        )
      )
    }

    return tips
  }
}
