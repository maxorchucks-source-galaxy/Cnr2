package com.example.data.local

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.AccountMoneyBridge
import com.example.domain.BudgetMoneyBridge
import com.example.domain.Cents
import com.example.domain.GoalMoneyBridge
import com.example.domain.MovementMoneyBridge
import com.example.domain.ObligationMoneyBridge
import com.example.domain.WishlistMoneyBridge

// Fase 2 (Sección 4.0): Todas las columnas monetarias se almacenan como Cents (Long) en SQLite (INTEGER).
// Las tasas porcentuales (APR / CAT) se almacenan en puntos base enteros (1% = 100 bps).

@Immutable
@Entity(tableName = "accounts")
data class AccountEntity(
  @PrimaryKey val id: String,
  val name: String,
  val bankName: String = "",
  val type: String, // DEBIT, CASH, CREDIT, LOAN, DEPARTMENTAL_CREDIT
  @ColumnInfo(name = "balance") override val balanceCents: Cents,
  @ColumnInfo(name = "totalOriginal") override val totalOriginalCents: Cents? = null,
  @ColumnInfo(name = "monthlyPayment") override val monthlyPaymentCents: Cents? = null,
  @ColumnInfo(name = "creditLimit") override val creditLimitCents: Cents? = null,
  val cutoffDay: Int? = null,
  val paymentDueDay: Int? = null,
  val endDate: String? = null,
  @ColumnInfo(name = "apr") override val aprBps: Int? = null,
  @ColumnInfo(name = "catAnual") override val catBps: Int? = null,
  val color: String = "#3b82f6",
  val imageUrl: String? = null,
  val status: String = "ACTIVE", // ACTIVE, CANCELLED
  val paymentDueDaysAfterCutoff: Int? = null,
  @ColumnInfo(name = "minimumPaymentFixedCents") override val minimumPaymentFixedCents: Cents? = null
) : AccountMoneyBridge {
  val isDebtType: Boolean
    get() = type in listOf("CREDIT", "LOAN", "DEPARTMENTAL_CREDIT", "CREDIT_DEPT")

  val isDepartmentalCredit: Boolean
    get() = type == "DEPARTMENTAL_CREDIT" || type == "CREDIT_DEPT"

  val canBeUsedForExpense: Boolean
    get() = !isDepartmentalCredit && type != "LOAN"

  val canBeUsedForIncome: Boolean
    get() = !isDebtType
}

@Immutable
@Entity(
  tableName = "account_categories",
  indices = [Index(value = ["accountId"])]
)
data class AccountCategoryEntity(
  @PrimaryKey val id: String,
  val accountId: String,
  val name: String,
  val type: String, // EXPENSE, INCOME
  val icon: String
)

@Immutable
@Entity(
  tableName = "movements",
  indices = [
    Index(value = ["date"]),
    Index(value = ["accountId"]),
    Index(value = ["toAccountId"]),
    Index(value = ["type", "date"])
  ]
)
data class MovementEntity(
  @PrimaryKey val id: String,
  val date: String, // YYYY-MM-DD
  val type: String, // INCOME, EXPENSE, TRANSFER, CREDIT_PAYMENT, SAVING, ADJUST
  @ColumnInfo(name = "amount") override val amountCents: Cents,
  val accountId: String,
  val toAccountId: String? = null,
  val title: String,
  val category: String,
  val obligationId: String? = null,
  val goalId: String? = null,
  val receipt: String? = null,
  val time: String? = null // HH:mm local time (nullable for legacy movements)
) : MovementMoneyBridge

@Immutable
@Entity(
  tableName = "obligations",
  indices = [
    Index(value = ["linkedAccountId"]),
    Index(value = ["done"])
  ]
)
data class ObligationEntity(
  @PrimaryKey val id: String,
  val title: String,
  val type: String, // EXPENSE, DEBT_INSTALLMENT, INCOME
  val category: String,
  @ColumnInfo(name = "amount") override val amountCents: Cents,
  val frequency: String, // WEEKLY, MONTHLY, BIMONTHLY, ONCE
  val dayOfMonth: Int? = null,
  val dayOfWeek: Int? = null,
  val dueDate: String? = null,
  val totalInstallments: Int? = null,
  val paidInstallments: Int? = null,
  val paymentRestriction: String = "ANY", // ANY, CASH_DEBIT_ONLY
  val linkedAccountId: String? = null,
  val lastPaidKey: String? = null,
  val done: Boolean = false,
  val reminderEnabled: Boolean = true,
  val reminderDaysBefore: Int = 1,
  val reminderHour: Int = 9,
  val anchorMonth: Int? = null,
  val isCutoffNotice: Boolean = false
) : ObligationMoneyBridge

@Immutable
@Entity(tableName = "budgets")
data class BudgetEntity(
  @PrimaryKey val category: String,
  @ColumnInfo(name = "monthlyLimit") override val monthlyLimitCents: Cents
) : BudgetMoneyBridge

@Immutable
@Entity(tableName = "goals")
data class GoalEntity(
  @PrimaryKey val id: String,
  val name: String,
  @ColumnInfo(name = "target") override val targetCents: Cents,
  @ColumnInfo(name = "saved") override val savedCents: Cents,
  val deadline: String
) : GoalMoneyBridge

@Immutable
@Entity(tableName = "wishlist")
data class WishlistEntity(
  @PrimaryKey val id: String,
  val type: String, // PREORDER, WISHLIST
  val title: String,
  val store: String = "",
  val preorderDate: String = "",
  val releaseDate: String = "",
  val currency: String = "MXN", // MXN, USD, JPY, EUR, HKD
  @ColumnInfo(name = "price") override val priceCents: Cents,
  val url: String = "",
  val notes: String = "",
  val status: String = "PENDING", // PENDING, ACQUIRED
  @ColumnInfo(name = "finalPaidAmountMxn") override val finalPaidAmountMxnCents: Cents? = null,
  val imageUrl: String? = null,
  val releaseDateEstimated: Boolean = false,
  val releaseOriginalLabel: String? = null,
  val storeStatus: String? = null
) : WishlistMoneyBridge

@Immutable
@Entity(
  tableName = "notification_logs",
  indices = [
    Index(value = ["status"]),
    Index(value = ["obligationId"]),
    Index(value = ["scheduledAt"])
  ]
)
data class NotificationLogEntity(
  @PrimaryKey val id: String,
  val obligationId: String? = null,
  val title: String,
  val body: String,
  val kind: String, // CUTOFF, PAYMENT, REMINDER, DIGEST
  val scheduledAt: Long,
  val sentAt: Long? = null,
  val status: String, // SCHEDULED, SENT, READ, DISMISSED, MISSED
  val createdAt: Long
)

@Immutable
@Entity(
  tableName = "copilot_sessions",
  indices = [Index(value = ["updatedAt"])]
)
data class CopilotSessionEntity(
  @PrimaryKey val id: String,
  val title: String,
  val tokenMode: String = "ECONOMY", // ECONOMY, NORMAL, DETAILED
  val createdAt: Long,
  val updatedAt: Long
)

@Immutable
@Entity(
  tableName = "copilot_messages",
  indices = [
    Index(value = ["sessionId"]),
    Index(value = ["createdAt"])
  ]
)
data class CopilotMessageEntity(
  @PrimaryKey val id: String,
  val sessionId: String,
  val role: String, // user, assistant
  val text: String,
  val timestamp: String,
  val hasImage: Boolean = false,
  val imageCaption: String? = null,
  val estimatedTokens: Int = 0,
  val createdAt: Long
)

/**
 * Auditoría bancaria — Metadatos estructurados de cada pago único de tarjeta (`payCreditCardTransaction`)
 * para permitir reversión exacta al centavo en `deleteMovementTransaction`:
 * guarda la porción aplicada a saldo revolvente, a MSI y los snapshots previos de cada obligación modificada.
 */
@Immutable
@Entity(
  tableName = "credit_card_payment_receipts",
  indices = [Index(value = ["creditAccountId"])]
)
data class CreditCardPaymentReceiptEntity(
  @PrimaryKey val movementId: String,
  val creditAccountId: String,
  val revolvingReducedCents: Cents,
  val msiAdvancedCents: Cents,
  val obligationSnapshotsJson: String,
  val createdAt: Long,
  val partialMsiObligationId: String? = null,
  val partialMsiInstallmentNumber: Int? = null,
  val partialMsiAppliedCents: Cents = 0L,
  val partialMsiRemainingCents: Cents = 0L,
  val consumedPartialsJson: String = "[]"
)


