package com.example.data.local

import com.example.domain.Cents
import com.example.domain.toBps
import com.example.domain.toCents

/**
 * Constructores de fábrica y extensiones `.copy(...)` que convierten de forma determinista
 * con `RoundingMode.HALF_EVEN` hacia `Cents` (`Long`) y `aprBps` (`Int`).
 */
fun AccountEntity(
  id: String,
  name: String,
  bankName: String = "",
  type: String,
  balance: Double = 0.0,
  totalOriginal: Double? = null,
  monthlyPayment: Double? = null,
  creditLimit: Double? = null,
  cutoffDay: Int? = null,
  paymentDueDay: Int? = null,
  endDate: String? = null,
  apr: Double? = null,
  catAnual: Double? = null,
  color: String = "#3b82f6",
  imageUrl: String? = null,
  status: String = "ACTIVE",
  paymentDueDaysAfterCutoff: Int? = null,
  minimumPaymentFixed: Double? = null
): AccountEntity = AccountEntity(
  id = id,
  name = name,
  bankName = bankName,
  type = type,
  balanceCents = balance.toCents(),
  totalOriginalCents = totalOriginal?.toCents(),
  monthlyPaymentCents = monthlyPayment?.toCents(),
  creditLimitCents = creditLimit?.toCents(),
  cutoffDay = cutoffDay,
  paymentDueDay = paymentDueDay,
  endDate = endDate,
  aprBps = apr?.toBps(),
  catBps = catAnual?.toBps(),
  color = color,
  imageUrl = imageUrl,
  status = status,
  paymentDueDaysAfterCutoff = paymentDueDaysAfterCutoff,
  minimumPaymentFixedCents = minimumPaymentFixed?.toCents()
)

fun AccountEntity.copy(
  id: String = this.id,
  name: String = this.name,
  bankName: String = this.bankName,
  type: String = this.type,
  balance: Double = this.balance,
  totalOriginal: Double? = this.totalOriginal,
  monthlyPayment: Double? = this.monthlyPayment,
  creditLimit: Double? = this.creditLimit,
  cutoffDay: Int? = this.cutoffDay,
  paymentDueDay: Int? = this.paymentDueDay,
  endDate: String? = this.endDate,
  apr: Double? = this.apr,
  catAnual: Double? = this.catAnual,
  color: String = this.color,
  imageUrl: String? = this.imageUrl,
  status: String = this.status,
  paymentDueDaysAfterCutoff: Int? = this.paymentDueDaysAfterCutoff,
  minimumPaymentFixed: Double? = this.minimumPaymentFixed
): AccountEntity = AccountEntity(
  id = id,
  name = name,
  bankName = bankName,
  type = type,
  balanceCents = balance.toCents(),
  totalOriginalCents = totalOriginal?.toCents(),
  monthlyPaymentCents = monthlyPayment?.toCents(),
  creditLimitCents = creditLimit?.toCents(),
  cutoffDay = cutoffDay,
  paymentDueDay = paymentDueDay,
  endDate = endDate,
  aprBps = apr?.toBps(),
  catBps = catAnual?.toBps(),
  color = color,
  imageUrl = imageUrl,
  status = status,
  paymentDueDaysAfterCutoff = paymentDueDaysAfterCutoff,
  minimumPaymentFixedCents = minimumPaymentFixed?.toCents()
)

fun MovementEntity(
  id: String,
  date: String,
  type: String,
  amount: Double,
  accountId: String,
  toAccountId: String? = null,
  title: String,
  category: String,
  obligationId: String? = null,
  goalId: String? = null,
  receipt: String? = null,
  time: String? = null
): MovementEntity = MovementEntity(
  id = id,
  date = date,
  type = type,
  amountCents = amount.toCents(),
  accountId = accountId,
  toAccountId = toAccountId,
  title = title,
  category = category,
  obligationId = obligationId,
  goalId = goalId,
  receipt = receipt,
  time = time
)

fun MovementEntity.copy(
  id: String = this.id,
  date: String = this.date,
  type: String = this.type,
  amount: Double = this.amount,
  accountId: String = this.accountId,
  toAccountId: String? = this.toAccountId,
  title: String = this.title,
  category: String = this.category,
  obligationId: String? = this.obligationId,
  goalId: String? = this.goalId,
  receipt: String? = this.receipt,
  time: String? = this.time
): MovementEntity = MovementEntity(
  id = id,
  date = date,
  type = type,
  amountCents = amount.toCents(),
  accountId = accountId,
  toAccountId = toAccountId,
  title = title,
  category = category,
  obligationId = obligationId,
  goalId = goalId,
  receipt = receipt,
  time = time
)

fun ObligationEntity(
  id: String,
  title: String,
  type: String,
  category: String,
  amount: Double,
  frequency: String,
  dayOfMonth: Int? = null,
  dayOfWeek: Int? = null,
  dueDate: String? = null,
  totalInstallments: Int? = null,
  paidInstallments: Int? = null,
  paymentRestriction: String = "ANY",
  linkedAccountId: String? = null,
  lastPaidKey: String? = null,
  done: Boolean = false,
  reminderEnabled: Boolean = true,
  reminderDaysBefore: Int = 1,
  reminderHour: Int = 9,
  anchorMonth: Int? = null,
  isCutoffNotice: Boolean = false
): ObligationEntity = ObligationEntity(
  id = id,
  title = title,
  type = type,
  category = category,
  amountCents = amount.toCents(),
  frequency = frequency,
  dayOfMonth = dayOfMonth,
  dayOfWeek = dayOfWeek,
  dueDate = dueDate,
  totalInstallments = totalInstallments,
  paidInstallments = paidInstallments,
  paymentRestriction = paymentRestriction,
  linkedAccountId = linkedAccountId,
  lastPaidKey = lastPaidKey,
  done = done,
  reminderEnabled = reminderEnabled,
  reminderDaysBefore = reminderDaysBefore,
  reminderHour = reminderHour,
  anchorMonth = anchorMonth,
  isCutoffNotice = isCutoffNotice
)

fun ObligationEntity.copy(
  id: String = this.id,
  title: String = this.title,
  type: String = this.type,
  category: String = this.category,
  amount: Double = this.amount,
  frequency: String = this.frequency,
  dayOfMonth: Int? = this.dayOfMonth,
  dayOfWeek: Int? = this.dayOfWeek,
  dueDate: String? = this.dueDate,
  totalInstallments: Int? = this.totalInstallments,
  paidInstallments: Int? = this.paidInstallments,
  paymentRestriction: String = this.paymentRestriction,
  linkedAccountId: String? = this.linkedAccountId,
  lastPaidKey: String? = this.lastPaidKey,
  done: Boolean = this.done,
  reminderEnabled: Boolean = this.reminderEnabled,
  reminderDaysBefore: Int = this.reminderDaysBefore,
  reminderHour: Int = this.reminderHour,
  anchorMonth: Int? = this.anchorMonth,
  isCutoffNotice: Boolean = this.isCutoffNotice
): ObligationEntity = ObligationEntity(
  id = id,
  title = title,
  type = type,
  category = category,
  amountCents = amount.toCents(),
  frequency = frequency,
  dayOfMonth = dayOfMonth,
  dayOfWeek = dayOfWeek,
  dueDate = dueDate,
  totalInstallments = totalInstallments,
  paidInstallments = paidInstallments,
  paymentRestriction = paymentRestriction,
  linkedAccountId = linkedAccountId,
  lastPaidKey = lastPaidKey,
  done = done,
  reminderEnabled = reminderEnabled,
  reminderDaysBefore = reminderDaysBefore,
  reminderHour = reminderHour,
  anchorMonth = anchorMonth,
  isCutoffNotice = isCutoffNotice
)

fun BudgetEntity(
  category: String,
  monthlyLimit: Double
): BudgetEntity = BudgetEntity(
  category = category,
  monthlyLimitCents = monthlyLimit.toCents()
)

fun BudgetEntity.copy(
  category: String = this.category,
  monthlyLimit: Double = this.monthlyLimit
): BudgetEntity = BudgetEntity(
  category = category,
  monthlyLimitCents = monthlyLimit.toCents()
)

fun GoalEntity(
  id: String,
  name: String,
  target: Double,
  saved: Double = 0.0,
  deadline: String
): GoalEntity = GoalEntity(
  id = id,
  name = name,
  targetCents = target.toCents(),
  savedCents = saved.toCents(),
  deadline = deadline
)

fun GoalEntity.copy(
  id: String = this.id,
  name: String = this.name,
  target: Double = this.target,
  saved: Double = this.saved,
  deadline: String = this.deadline
): GoalEntity = GoalEntity(
  id = id,
  name = name,
  targetCents = target.toCents(),
  savedCents = saved.toCents(),
  deadline = deadline
)

fun WishlistEntity(
  id: String,
  type: String,
  title: String,
  store: String = "",
  preorderDate: String = "",
  releaseDate: String = "",
  currency: String = "MXN",
  price: Double = 0.0,
  url: String = "",
  notes: String = "",
  status: String = "PENDING",
  finalPaidAmountMxn: Double? = null,
  imageUrl: String? = null,
  releaseDateEstimated: Boolean = false,
  releaseOriginalLabel: String? = null,
  storeStatus: String? = null
): WishlistEntity = WishlistEntity(
  id = id,
  type = type,
  title = title,
  store = store,
  preorderDate = preorderDate,
  releaseDate = releaseDate,
  currency = currency,
  priceCents = price.toCents(),
  url = url,
  notes = notes,
  status = status,
  finalPaidAmountMxnCents = finalPaidAmountMxn?.toCents(),
  imageUrl = imageUrl,
  releaseDateEstimated = releaseDateEstimated,
  releaseOriginalLabel = releaseOriginalLabel,
  storeStatus = storeStatus
)

fun WishlistEntity.copy(
  id: String = this.id,
  type: String = this.type,
  title: String = this.title,
  store: String = this.store,
  preorderDate: String = this.preorderDate,
  releaseDate: String = this.releaseDate,
  currency: String = this.currency,
  price: Double = this.price,
  url: String = this.url,
  notes: String = this.notes,
  status: String = this.status,
  finalPaidAmountMxnCents: Cents? = this.finalPaidAmountMxnCents,
  imageUrl: String? = this.imageUrl,
  releaseDateEstimated: Boolean = this.releaseDateEstimated,
  releaseOriginalLabel: String? = this.releaseOriginalLabel,
  storeStatus: String? = this.storeStatus
): WishlistEntity = WishlistEntity(
  id = id,
  type = type,
  title = title,
  store = store,
  preorderDate = preorderDate,
  releaseDate = releaseDate,
  currency = currency,
  priceCents = price.toCents(),
  url = url,
  notes = notes,
  status = status,
  finalPaidAmountMxnCents = finalPaidAmountMxnCents,
  imageUrl = imageUrl,
  releaseDateEstimated = releaseDateEstimated,
  releaseOriginalLabel = releaseOriginalLabel,
  storeStatus = storeStatus
)
