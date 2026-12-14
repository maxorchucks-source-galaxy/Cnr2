package com.example.domain

import androidx.room.Ignore
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/**
 * Fase 2 (Sección 4.0):
 * Tipo canónico para dinero en centavos enteros de 64 bits (`Long`).
 * Elimina errores de representación binaria IEEE-754 (p. ej. 0.10 * 10 = 1.00 exacto).
 */
typealias Cents = Long

object Money {
  const val MAX_PESOS: Double = 999_999_999.99
  const val MAX_CENTS: Cents = 99_999_999_999L
  const val MIN_VALID_CENTS: Cents = -99_999_999_999L

  private val mxLocale = Locale.forLanguageTag("es-MX")

  private val currencyFormat2 = ThreadLocal.withInitial {
    NumberFormat.getNumberInstance(mxLocale).apply {
      minimumFractionDigits = 2
      maximumFractionDigits = 2
    }
  }

  private val currencyFormat0 = ThreadLocal.withInitial {
    NumberFormat.getNumberInstance(mxLocale).apply {
      minimumFractionDigits = 0
      maximumFractionDigits = 0
    }
  }

  fun isValidPositiveAmount(amount: Double): Boolean {
    return amount.isFinite() && amount.toCents() > 0L && amount <= MAX_PESOS
  }

  fun isValidNonNegativeAmount(amount: Double): Boolean {
    return amount.isFinite() && amount.toCents() >= 0L && amount <= MAX_PESOS
  }

  fun isValidSignedAmount(amount: Double): Boolean {
    return amount.isFinite() && abs(amount) <= MAX_PESOS
  }

  /**
   * Comparación monetaria con tolerancia estricta de 1 centavo (nunca `== 0.0`).
   * Si la diferencia redondeada a centavos es 0L, los montos son contablemente idénticos.
   */
  fun diffInCents(a: Double, b: Double): Cents {
    if (!a.isFinite() || !b.isFinite()) return 0L
    return (a - b).toCents()
  }

  fun areEqualWithinOneCent(a: Double, b: Double): Boolean {
    return abs(diffInCents(a, b)) < 1L
  }

  /**
   * Fase 2 (Sección 4.6.6):
   * Parser decimal consciente del locale (`es-MX` / internacional).
   * - Acepta `1,5` (= 1.5), `1250.75`, `1,000.50` (separador miles `,` y decimal `.`),
   *   `1.000,50` (separador miles `.` y decimal `,`), y `$1,200.00`.
   * - Rechaza entradas ambiguas o malformadas devolviendo `null`.
   */
  fun parseDecimalInput(raw: String): Double? {
    val trimmed = raw.trim()
      .removePrefix("$")
      .replace("MXN", "", ignoreCase = true)
      .replace(" ", "")
      .trim()
    if (trimmed.isEmpty()) return null

    // Validar que solo contenga dígitos, signo opcional al inicio, puntos y comas
    if (!Regex("^[+-]?[0-9.,]+$").matches(trimmed)) return null

    val commaCount = trimmed.count { it == ',' }
    val dotCount = trimmed.count { it == '.' }

    val normalized = when {
      commaCount == 0 && dotCount == 0 -> trimmed
      commaCount == 0 && dotCount == 1 -> trimmed
      commaCount == 1 && dotCount == 0 -> {
        // ¿Es decimal ("1,5", "1,50") o separador de miles ("1,000" exacto de 3 dígitos)?
        // En español/MX cuando el usuario escribe una sola coma sin puntos:
        // "1,5" o "12,50" -> decimal; si tiene exactamente 3 dígitos después y >=1 antes ("1,000"):
        // tratamos "1,5" / "1,25" como decimal y "1,000" como 1000.0 salvo que empiece con "0,"
        val parts = trimmed.split(',')
        val intPart = parts[0].removePrefix("+").removePrefix("-")
        val fracPart = parts[1]
        if (fracPart.isEmpty() || intPart.isEmpty()) return null
        if (fracPart.length == 3 && intPart != "0" && intPart.length in 1..3) {
          // Ej. "1,000" o "25,000" -> 1000 / 25000
          parts[0] + parts[1]
        } else if (fracPart.length <= 4) {
          // Ej. "1,5" -> 1.5, "0,125" -> 0.125
          "${parts[0]}.${parts[1]}"
        } else {
          return null
        }
      }
      commaCount >= 1 && dotCount == 1 -> {
        val lastComma = trimmed.lastIndexOf(',')
        val lastDot = trimmed.lastIndexOf('.')
        if (lastDot > lastComma) {
          // Formato 1,000.50 o 1,234,567.89 (coma = miles, punto = decimal)
          val beforeDot = trimmed.substring(0, lastDot)
          val afterDot = trimmed.substring(lastDot + 1)
          if (!isValidThousandsGrouped(beforeDot, ',')) return null
          beforeDot.replace(",", "") + "." + afterDot
        } else {
          // Formato 1.000,50 (punto = miles, coma = decimal, con 1 punto y 1 coma)
          if (commaCount > 1) return null
          val beforeComma = trimmed.substring(0, lastComma)
          val afterComma = trimmed.substring(lastComma + 1)
          if (!isValidThousandsGrouped(beforeComma, '.')) return null
          beforeComma.replace(".", "") + "." + afterComma
        }
      }
      dotCount > 1 && commaCount == 1 -> {
        // Formato europeo 1.234.567,89
        val lastComma = trimmed.lastIndexOf(',')
        val lastDot = trimmed.lastIndexOf('.')
        if (lastComma < lastDot) return null
        val beforeComma = trimmed.substring(0, lastComma)
        val afterComma = trimmed.substring(lastComma + 1)
        if (!isValidThousandsGrouped(beforeComma, '.')) return null
        beforeComma.replace(".", "") + "." + afterComma
      }
      commaCount > 1 && dotCount == 0 -> {
        // Ej. "1,000,000" -> sólo válido si todos los bloques tras la primera coma tienen 3 dígitos
        if (!isValidThousandsGrouped(trimmed, ',')) return null
        trimmed.replace(",", "")
      }
      else -> return null
    }

    val parsed = normalized.toDoubleOrNull() ?: return null
    return if (parsed.isFinite()) parsed else null
  }

  private fun isValidThousandsGrouped(text: String, sep: Char): Boolean {
    val clean = text.removePrefix("+").removePrefix("-")
    val groups = clean.split(sep)
    if (groups.size < 2) return false
    if (groups.first().isEmpty() || groups.first().length > 3) return false
    return groups.drop(1).all { it.length == 3 && it.all(Char::isDigit) }
  }

  fun formatCents2(cents: Cents): String {
    val fmt = currencyFormat2.get()!!
    val sign = if (cents < 0L) "-" else ""
    val absPesos = BigDecimal.valueOf(abs(cents), 2)
    return "$sign$${fmt.format(absPesos)}"
  }

  fun formatCents0(cents: Cents): String {
    val fmt = currencyFormat0.get()!!
    val sign = if (cents < 0L) "-" else ""
    val roundedPesosLong = BigDecimal.valueOf(abs(cents), 2)
      .setScale(0, RoundingMode.HALF_EVEN)
      .toLong()
    return "$sign$${fmt.format(roundedPesosLong)}"
  }
}

/**
 * Convierte un monto en pesos (`Double`) a centavos (`Long`) usando redondeo bancario `HALF_EVEN`.
 */
fun Double.toCents(): Cents {
  if (!this.isFinite()) return 0L
  return BigDecimal.valueOf(this)
    .multiply(BigDecimal(100))
    .setScale(0, RoundingMode.HALF_EVEN)
    .toLong()
}

/**
 * Convierte centavos (`Long`) a pesos (`Double`) con escala exacta de 2 decimales.
 */
fun Cents.toPesos(): Double {
  return BigDecimal.valueOf(this, 2).toDouble()
}

fun Cents.toMoneyString(): String {
  return BigDecimal.valueOf(this, 2).setScale(2, RoundingMode.HALF_EVEN).toPlainString()
}

fun Cents.formatMxn(): String = Money.formatCents2(this)

fun Cents.formatMxn0(): String = Money.formatCents0(this)

fun Double.toBps(): Int {
  if (!this.isFinite()) return 0
  return BigDecimal.valueOf(this)
    .multiply(BigDecimal(100))
    .setScale(0, RoundingMode.HALF_EVEN)
    .toInt()
}

fun Int.bpsToPercent(): Double {
  return BigDecimal.valueOf(this.toLong(), 2).toDouble()
}

// --- Interfaces puente para compatibilidad con vistas manteniendo Entities.kt 100% en Cents (Long) ---

interface AccountMoneyBridge {
  val balanceCents: Cents
  val totalOriginalCents: Cents?
  val monthlyPaymentCents: Cents?
  val creditLimitCents: Cents?
  val minimumPaymentFixedCents: Cents?
  val aprBps: Int?
  val catBps: Int?

  @get:Ignore
  val balance: Double
    get() = balanceCents.toPesos()

  @get:Ignore
  val totalOriginal: Double?
    get() = totalOriginalCents?.toPesos()

  @get:Ignore
  val monthlyPayment: Double?
    get() = monthlyPaymentCents?.toPesos()

  @get:Ignore
  val creditLimit: Double?
    get() = creditLimitCents?.toPesos()

  @get:Ignore
  val minimumPaymentFixed: Double?
    get() = minimumPaymentFixedCents?.toPesos()

  @get:Ignore
  val apr: Double?
    get() = aprBps?.bpsToPercent()

  @get:Ignore
  val catAnual: Double?
    get() = (catBps ?: aprBps)?.bpsToPercent()
}

interface MovementMoneyBridge {
  val amountCents: Cents

  @get:Ignore
  val amount: Double
    get() = amountCents.toPesos()
}

interface ObligationMoneyBridge {
  val amountCents: Cents

  @get:Ignore
  val amount: Double
    get() = amountCents.toPesos()
}

interface BudgetMoneyBridge {
  val monthlyLimitCents: Cents

  @get:Ignore
  val monthlyLimit: Double
    get() = monthlyLimitCents.toPesos()
}

interface GoalMoneyBridge {
  val targetCents: Cents
  val savedCents: Cents

  @get:Ignore
  val target: Double
    get() = targetCents.toPesos()

  @get:Ignore
  val saved: Double
    get() = savedCents.toPesos()
}

interface WishlistMoneyBridge {
  val priceCents: Cents
  val finalPaidAmountMxnCents: Cents?

  @get:Ignore
  val price: Double
    get() = priceCents.toPesos()

  @get:Ignore
  val finalPaidAmountMxn: Double?
    get() = finalPaidAmountMxnCents?.toPesos()
}
