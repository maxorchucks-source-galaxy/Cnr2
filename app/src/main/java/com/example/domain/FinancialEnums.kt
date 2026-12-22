package com.example.domain

import com.example.ui.theme.M3ThemePalettes
import java.util.Locale

enum class AccountType {
  DEBIT,
  CASH,
  CREDIT,
  LOAN,
  DEPARTMENTAL_CREDIT,
  CREDIT_DEPT;

  companion object {
    fun isValid(raw: String?): Boolean = raw != null && raw.trim() in FinancialEnums.ACCOUNT_TYPES
    fun fromRaw(raw: String?): AccountType? = entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
  }
}

enum class AccountStatus {
  ACTIVE,
  CANCELLED;

  companion object {
    fun isValid(raw: String?): Boolean = raw != null && raw.trim() in FinancialEnums.ACCOUNT_STATUSES
  }
}

enum class MovementType {
  INCOME,
  EXPENSE,
  TRANSFER,
  CREDIT_PAYMENT,
  SAVING,
  ADJUST;

  companion object {
    fun isValid(raw: String?): Boolean = raw != null && raw.trim() in FinancialEnums.MOVEMENT_TYPES
    fun fromRaw(raw: String?): MovementType? = entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
  }
}

enum class ObligationType {
  EXPENSE,
  DEBT_INSTALLMENT,
  INCOME;

  companion object {
    fun isValid(raw: String?): Boolean = raw != null && raw.trim() in FinancialEnums.OBLIGATION_TYPES
  }
}

enum class ObligationFrequency {
  WEEKLY,
  MONTHLY,
  BIMONTHLY,
  ONCE,
  BIWEEKLY,
  YEARLY;

  companion object {
    fun isValid(raw: String?): Boolean = raw != null && raw.trim() in FinancialEnums.OBLIGATION_FREQUENCIES
  }
}

enum class PaymentRestriction {
  ANY,
  CASH_DEBIT_ONLY;

  companion object {
    fun isValid(raw: String?): Boolean = raw != null && raw.trim() in FinancialEnums.PAYMENT_RESTRICTIONS
  }
}

enum class WishlistType {
  PREORDER,
  WISHLIST;

  companion object {
    fun isValid(raw: String?): Boolean = raw != null && raw.trim() in FinancialEnums.WISHLIST_TYPES
  }
}

enum class WishlistCurrency {
  MXN,
  USD,
  JPY,
  EUR,
  HKD;

  companion object {
    fun isValid(raw: String?): Boolean = raw != null && raw.trim() in FinancialEnums.SUPPORTED_CURRENCIES
  }
}

enum class WishlistStatus {
  PENDING,
  ACQUIRED;

  companion object {
    fun isValid(raw: String?): Boolean = raw != null && raw.trim() in FinancialEnums.WISHLIST_STATUSES
  }
}

enum class AiProvider {
  GEMINI,
  DEEPSEEK,
  CLAUDE,
  OPENAI;

  companion object {
    fun fromRaw(raw: String?): AiProvider = entries.firstOrNull {
      it.name.equals(raw?.trim(), ignoreCase = true)
    } ?: GEMINI
  }
}

object FinancialValidation {
  fun isValidIsoDate(dateStr: String): Boolean = FinancialEnums.isValidStrictIsoDate(dateStr)

  fun isValidAmount(
    value: Double,
    allowZero: Boolean = true,
    allowNegative: Boolean = false
  ): Boolean = FinancialEnums.isValidFinancialAmount(value, allowZero = allowZero, allowNegative = allowNegative)

  fun sanitizeText(raw: String, maxLen: Int = 120): String {
    return raw.trim()
      .replace("<", "")
      .replace(">", "")
      .take(maxLen)
  }
}

/**
 * Fase 1 (Secciones 3.2.3 y 3.5.3):
 * Catálogo único de enums cerrados y validadores estrictos para cuentas, movimientos,
 * obligaciones, divisas, temas, modelos de IA, fechas ISO y URLs.
 */
object FinancialEnums {

  val ACCOUNT_TYPES = setOf(
    "DEBIT",
    "CASH",
    "CREDIT",
    "LOAN",
    "DEPARTMENTAL_CREDIT",
    "CREDIT_DEPT"
  )

  val ACCOUNT_STATUSES = setOf(
    "ACTIVE",
    "CANCELLED"
  )

  val CATEGORY_TYPES = setOf(
    "EXPENSE",
    "INCOME"
  )

  val MOVEMENT_TYPES = setOf(
    "INCOME",
    "EXPENSE",
    "TRANSFER",
    "CREDIT_PAYMENT",
    "SAVING",
    "ADJUST"
  )

  val OBLIGATION_TYPES = setOf(
    "EXPENSE",
    "DEBT_INSTALLMENT",
    "INCOME"
  )

  val OBLIGATION_FREQUENCIES = setOf(
    "WEEKLY",
    "MONTHLY",
    "BIMONTHLY",
    "ONCE",
    "BIWEEKLY",
    "YEARLY"
  )

  val PAYMENT_RESTRICTIONS = setOf(
    "ANY",
    "CASH_DEBIT_ONLY"
  )

  val WISHLIST_TYPES = setOf(
    "PREORDER",
    "WISHLIST"
  )

  val WISHLIST_STATUSES = setOf(
    "PENDING",
    "ACQUIRED"
  )

  val SUPPORTED_CURRENCIES = setOf(
    "MXN",
    "USD",
    "JPY",
    "EUR",
    "HKD"
  )

  val ALLOWED_AI_PROVIDERS = setOf(
    "GEMINI",
    "DEEPSEEK",
    "CLAUDE",
    "OPENAI"
  )

  val ALLOWED_AI_MODELS = setOf(
    "gemini-3.8-flash",
    "gemini-3.6-flash",
    "gemini-3.5-flash-lite",
    "gemini-3.1-flash-lite",
    "deepseek-chat",
    "deepseek-reasoner",
    "claude-3-7-sonnet-latest",
    "claude-3-5-sonnet-latest",
    "claude-3-5-haiku-latest",
    "gpt-4o-mini",
    "gpt-4o",
    "o3-mini"
  )

  val GEMINI_FALLBACK_ORDER = listOf(
    "gemini-3.8-flash",
    "gemini-3.5-flash-lite",
    "gemini-3.1-flash-lite"
  )

  val ALLOWED_THEME_MODES = setOf(
    "m3dark",
    "light",
    "dark",
    "system"
  )

  val ALLOWED_THEME_COLORS: Set<String> = M3ThemePalettes.ALL_THEME_KEYS

  const val MAX_FINANCIAL_AMOUNT = 999_999_999.99
  const val MAX_COLLECTION_ITEMS = 500
  const val MAX_MOVEMENTS_PER_BACKUP = 10_000
  const val MAX_MOVEMENTS_IN_BACKUP = 10_000
  const val MAX_ACCOUNTS_IN_BACKUP = 500
  const val MAX_OBLIGATIONS_IN_BACKUP = 500
  const val MAX_GOALS_IN_BACKUP = 500
  const val MAX_WISHLIST_IN_BACKUP = 500
  const val MAX_CATEGORIES_IN_BACKUP = 2_500
  const val MAX_BUDGETS_IN_BACKUP = 500
  const val MAX_USER_NAME_LENGTH = 100

  fun isValidFinancialAmount(
    value: Double,
    allowZero: Boolean = true,
    allowNegative: Boolean = false
  ): Boolean {
    if (value.isNaN() || value.isInfinite()) return false
    if (!allowNegative && value < 0.0) return false
    if (!allowZero && value == 0.0) return false
    return kotlin.math.abs(value) <= MAX_FINANCIAL_AMOUNT
  }

  /**
   * Valida estrictamente que la cadena tenga formato ISO `yyyy-MM-dd`
   * y que el año, mes (1..12) y día correspondan a una fecha calendario real
   * (incluyendo años bisiestos). Rechaza `2026-13-01`, `2026-02-30`, `2026-11-40`, etc.
   */
  fun isValidStrictIsoDate(dateStr: String): Boolean {
    if (dateStr.length != 10 || dateStr[4] != '-' || dateStr[7] != '-') return false
    val y = dateStr.substring(0, 4).toIntOrNull() ?: return false
    val m = dateStr.substring(5, 7).toIntOrNull() ?: return false
    val d = dateStr.substring(8, 10).toIntOrNull() ?: return false

    if (y !in 1900..2150) return false
    if (m !in 1..12) return false
    val maxDay = when (m) {
      1, 3, 5, 7, 8, 10, 12 -> 31
      4, 6, 9, 11 -> 30
      2 -> if (isLeapYear(y)) 29 else 28
      else -> return false
    }
    return d in 1..maxDay
  }

  private fun isLeapYear(year: Int): Boolean {
    return (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
  }

  fun isValidUserName(name: String): Boolean {
    if (name.length > MAX_USER_NAME_LENGTH) return false
    if (name.contains('<') || name.contains('>')) return false
    return true
  }

  fun isValidCategoryName(category: String): Boolean {
    val trimmed = category.trim()
    if (trimmed.isEmpty() || trimmed.length > 80) return false
    return true
  }

  fun isSafeImageUrl(imageUrl: String?): Boolean {
    if (imageUrl.isNullOrBlank()) return true
    val trimmed = imageUrl.trim()
    val lower = trimmed.lowercase(Locale.US)
    if (lower.startsWith("data:image/")) {
      return !lower.contains("<script") && !lower.contains("javascript:")
    }
    return isSafeHttpsUrl(trimmed)
  }

  fun isSafeHttpsUrl(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return false
    val lower = trimmed.lowercase(Locale.US)
    if (!lower.startsWith("https://")) return false
    if (lower.contains("javascript:") || lower.contains("data:") || lower.contains("file:") || lower.contains("intent:")) {
      return false
    }
    return try {
      val uri = java.net.URI(trimmed)
      val scheme = uri.scheme?.lowercase(Locale.US)
      val host = uri.host
      scheme == "https" && !host.isNullOrBlank() && host.contains('.')
    } catch (_: Exception) {
      false
    }
  }

  fun isAllowedAiModel(model: String): Boolean {
    return model.trim() in ALLOWED_AI_MODELS
  }

  fun isAllowedAiModel(provider: String, model: String): Boolean {
    val cleanModel = model.trim()
    if (cleanModel !in ALLOWED_AI_MODELS) return false
    return when (provider.trim().uppercase(Locale.US)) {
      "DEEPSEEK" -> cleanModel.startsWith("deepseek-")
      "CLAUDE" -> cleanModel.startsWith("claude-")
      "OPENAI" -> cleanModel.startsWith("gpt-") || cleanModel.startsWith("o3-")
      "GEMINI" -> cleanModel.startsWith("gemini-")
      else -> false
    }
  }

  fun geminiFallbackChain(requestedModel: String): List<String> {
    return (listOf(requestedModel.trim()) + GEMINI_FALLBACK_ORDER)
      .distinct()
      .filter { isAllowedAiModel("GEMINI", it) }
  }

  fun sanitizeAiModel(model: String, provider: String = "GEMINI"): String {
    val clean = model.trim()
    if (isAllowedAiModel(provider, clean)) return clean
    return when (provider.uppercase(Locale.US)) {
      "DEEPSEEK" -> "deepseek-chat"
      "CLAUDE" -> "claude-3-7-sonnet-latest"
      "OPENAI" -> "gpt-4o-mini"
      else -> "gemini-3.8-flash"
    }
  }

  fun sanitizeThemeColor(colorKey: String?): String {
    val clean = colorKey?.trim()?.uppercase(Locale.US) ?: M3ThemePalettes.DEFAULT_THEME_COLOR_KEY
    return if (clean in ALLOWED_THEME_COLORS) clean else M3ThemePalettes.DEFAULT_THEME_COLOR_KEY
  }

  fun isValidCustomThemeHex(rawHex: String?): Boolean = M3ThemePalettes.isValidCustomHex(rawHex)

  fun sanitizeCustomThemeHex(rawHex: String?): String? = M3ThemePalettes.normalizeCustomHexOrNull(rawHex)

  fun sanitizeThemeMode(modeKey: String?): String {
    val clean = modeKey?.trim()?.lowercase(Locale.US) ?: "m3dark"
    return if (clean in ALLOWED_THEME_MODES) clean else "m3dark"
  }
}
