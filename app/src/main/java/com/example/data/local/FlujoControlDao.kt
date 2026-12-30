package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.security.AppLogger
import com.example.domain.Cents
import com.example.domain.FinancialEngine
import com.example.domain.Money
import com.example.domain.MovementTimeFormatter
import com.example.domain.formatMxn
import com.example.domain.toCents
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

class AccountingValidationException(override val message: String) : IllegalArgumentException(message)

data class CategorySumTuple(
  val category: String,
  val totalCents: Long,
  val movementCount: Int
)

data class TypeSumTuple(
  val type: String,
  val totalCents: Long
)

data class CopilotSessionMessageCountTuple(
  val sessionId: String,
  val messageCount: Int
)

@Dao
interface FlujoControlDao {

  // --- Accounts ---
  @Query("SELECT * FROM accounts")
  fun getAllAccounts(): Flow<List<AccountEntity>>

  @Query("SELECT * FROM accounts")
  suspend fun getAllAccountsList(): List<AccountEntity>

  suspend fun getAllAccountsSnapshot(): List<AccountEntity> = getAllAccountsList()

  @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
  suspend fun getAccountById(id: String): AccountEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAccount(account: AccountEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAccounts(accounts: List<AccountEntity>)

  @Update
  suspend fun updateAccount(account: AccountEntity)

  @Query("DELETE FROM accounts WHERE id = :id")
  suspend fun deleteAccountById(id: String)

  @Query("DELETE FROM accounts")
  suspend fun clearAccounts()

  // --- Account Categories ---
  @Query("SELECT * FROM account_categories")
  fun getAllCategories(): Flow<List<AccountCategoryEntity>>

  @Query("SELECT * FROM account_categories")
  suspend fun getAllCategoriesList(): List<AccountCategoryEntity>

  suspend fun getAllCategoriesSnapshot(): List<AccountCategoryEntity> = getAllCategoriesList()

  @Query("SELECT * FROM account_categories WHERE accountId = :accountId")
  suspend fun getCategoriesForAccount(accountId: String): List<AccountCategoryEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertCategory(category: AccountCategoryEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertCategories(categories: List<AccountCategoryEntity>)

  @Query("DELETE FROM account_categories WHERE id = :id")
  suspend fun deleteCategoryById(id: String)

  @Query("DELETE FROM account_categories WHERE accountId = :accountId")
  suspend fun deleteCategoriesByAccount(accountId: String)

  @Query("DELETE FROM account_categories")
  suspend fun clearCategories()

  // --- Movements (Deterministic Ordering: date DESC, timed before null, time DESC, id DESC) ---
  @Query("SELECT * FROM movements ORDER BY date DESC, (time IS NULL) ASC, time DESC, id DESC")
  fun getAllMovements(): Flow<List<MovementEntity>>

  @Query("SELECT * FROM movements ORDER BY date DESC, (time IS NULL) ASC, time DESC, id DESC")
  suspend fun getAllMovementsList(): List<MovementEntity>

  suspend fun getAllMovementsSnapshot(): List<MovementEntity> = getAllMovementsList()

  @Query("SELECT * FROM movements WHERE id = :id LIMIT 1")
  suspend fun getMovementById(id: String): MovementEntity?

  @Query("SELECT * FROM movements WHERE accountId = :accountId OR toAccountId = :accountId ORDER BY date DESC, (time IS NULL) ASC, time DESC, id DESC")
  suspend fun getMovementsForAccount(accountId: String): List<MovementEntity>

  @Query("SELECT * FROM movements WHERE accountId = :accountId AND date >= :fromDate ORDER BY date DESC, (time IS NULL) ASC, time DESC, id DESC")
  suspend fun getMovementsForAccountSince(accountId: String, fromDate: String): List<MovementEntity>

  @Query(
    """
    SELECT * FROM movements
    WHERE toAccountId = :toAccountId
      AND type = 'CREDIT_PAYMENT'
      AND date > :afterDate
      AND date <= :upToDate
    ORDER BY date DESC, (time IS NULL) ASC, time DESC, id DESC
    """
  )
  suspend fun getCreditPaymentsToAccountInWindow(
    toAccountId: String,
    afterDate: String,
    upToDate: String
  ): List<MovementEntity>

  @Query("SELECT COUNT(*) FROM movements WHERE accountId = :accountId OR toAccountId = :accountId")
  suspend fun countMovementsForAccount(accountId: String): Int

  @Query("SELECT * FROM movements WHERE obligationId = :obligationId ORDER BY date DESC, (time IS NULL) ASC, time DESC, id DESC")
  suspend fun getMovementsForObligation(obligationId: String): List<MovementEntity>

  @Query("SELECT * FROM movements WHERE goalId = :goalId ORDER BY date DESC, (time IS NULL) ASC, time DESC, id DESC")
  suspend fun getMovementsForGoal(goalId: String): List<MovementEntity>

  // --- SQL Aggregations & Paginated Filtering (Fase 2 Sección 4.6.4 & Fase 3 Sección 5.3.2) ---
  @Query(
    """
    SELECT type, COALESCE(SUM(amount), 0) AS totalCents
    FROM movements
    WHERE date >= :startDate AND date <= :endDate
    GROUP BY type
    """
  )
  suspend fun getSumsByTypeInRange(startDate: String, endDate: String): List<TypeSumTuple>

  @Query(
    """
    SELECT category, COALESCE(SUM(amount), 0) AS totalCents, COUNT(*) AS movementCount
    FROM movements
    WHERE type = :type AND date >= :startDate AND date <= :endDate
    GROUP BY category
    ORDER BY totalCents DESC
    """
  )
  suspend fun getCategorySumsByTypeInRange(
    type: String,
    startDate: String,
    endDate: String
  ): List<CategorySumTuple>

  @Query(
    """
    SELECT COALESCE(SUM(balance), 0)
    FROM accounts
    WHERE status = 'ACTIVE' AND type IN ('DEBIT', 'CASH')
    """
  )
  suspend fun getLiquidBalanceSumCents(): Long

  @Query(
    """
    SELECT * FROM movements
    WHERE (:accountId = 'ALL' OR accountId = :accountId OR toAccountId = :accountId)
      AND (:typeFilter = 'ALL' OR type = :typeFilter)
      AND (:categoryFilter = 'ALL' OR LOWER(TRIM(category)) = LOWER(TRIM(:categoryFilter)))
      AND (:searchQuery = '' OR LOWER(title) LIKE '%' || LOWER(:searchQuery) || '%' OR LOWER(category) LIKE '%' || LOWER(:searchQuery) || '%')
    ORDER BY date DESC, (time IS NULL) ASC, time DESC, id DESC
    LIMIT :limit OFFSET :offset
    """
  )
  suspend fun getFilteredMovementsPaged(
    accountId: String = "ALL",
    typeFilter: String = "ALL",
    categoryFilter: String = "ALL",
    searchQuery: String = "",
    limit: Int = 50,
    offset: Int = 0
  ): List<MovementEntity>

  @Query(
    """
    SELECT * FROM movements
    WHERE (:accountFilter = 'ALL' OR :accountFilter = 'all' OR accountId = :accountFilter OR toAccountId = :accountFilter)
      AND (:typeFilter = 'ALL' OR :typeFilter = 'all' OR type = :typeFilter)
      AND (:categoryFilter = 'ALL' OR :categoryFilter = 'all' OR LOWER(TRIM(category)) = LOWER(TRIM(:categoryFilter)))
      AND (:searchQuery = '' OR LOWER(title) LIKE '%' || LOWER(:searchQuery) || '%' OR LOWER(category) LIKE '%' || LOWER(:searchQuery) || '%' OR LOWER(date) LIKE '%' || LOWER(:searchQuery) || '%')
    ORDER BY date DESC, (time IS NULL) ASC, time DESC, id DESC
    LIMIT :limit OFFSET :offset
    """
  )
  suspend fun getMovementsFilteredPaged(
    searchQuery: String = "",
    typeFilter: String = "ALL",
    accountFilter: String = "ALL",
    categoryFilter: String = "ALL",
    limit: Int = 50,
    offset: Int = 0
  ): List<MovementEntity>

  @Query(
    """
    SELECT COUNT(*) FROM movements
    WHERE (:accountFilter = 'ALL' OR :accountFilter = 'all' OR accountId = :accountFilter OR toAccountId = :accountFilter)
      AND (:typeFilter = 'ALL' OR :typeFilter = 'all' OR type = :typeFilter)
      AND (:categoryFilter = 'ALL' OR :categoryFilter = 'all' OR LOWER(TRIM(category)) = LOWER(TRIM(:categoryFilter)))
      AND (:searchQuery = '' OR LOWER(title) LIKE '%' || LOWER(:searchQuery) || '%' OR LOWER(category) LIKE '%' || LOWER(:searchQuery) || '%' OR LOWER(date) LIKE '%' || LOWER(:searchQuery) || '%')
    """
  )
  suspend fun countMovementsFiltered(
    searchQuery: String = "",
    typeFilter: String = "ALL",
    accountFilter: String = "ALL",
    categoryFilter: String = "ALL"
  ): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertMovement(movement: MovementEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertMovements(movements: List<MovementEntity>)

  @Delete
  suspend fun deleteMovement(movement: MovementEntity)

  @Query("DELETE FROM movements WHERE id = :id")
  suspend fun deleteMovementById(id: String)

  @Query("DELETE FROM movements")
  suspend fun clearMovements()

  // --- Obligations ---
  @Query("SELECT * FROM obligations")
  fun getAllObligations(): Flow<List<ObligationEntity>>

  @Query("SELECT * FROM obligations")
  suspend fun getAllObligationsList(): List<ObligationEntity>

  suspend fun getAllObligationsSnapshot(): List<ObligationEntity> = getAllObligationsList()

  @Query("SELECT * FROM obligations WHERE id = :id LIMIT 1")
  suspend fun getObligationById(id: String): ObligationEntity?

  @Query("SELECT * FROM obligations WHERE linkedAccountId = :accountId")
  suspend fun getObligationsForAccount(accountId: String): List<ObligationEntity>

  @Query("SELECT COUNT(*) FROM obligations WHERE linkedAccountId = :accountId")
  suspend fun countObligationsForAccount(accountId: String): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertObligation(obligation: ObligationEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertObligations(obligations: List<ObligationEntity>)

  @Query("DELETE FROM obligations WHERE id = :id")
  suspend fun deleteObligationById(id: String)

  @Query("DELETE FROM obligations")
  suspend fun clearObligations()

  // --- Budgets ---
  @Query("SELECT * FROM budgets")
  fun getAllBudgets(): Flow<List<BudgetEntity>>

  @Query("SELECT * FROM budgets")
  suspend fun getAllBudgetsList(): List<BudgetEntity>

  suspend fun getAllBudgetsSnapshot(): List<BudgetEntity> = getAllBudgetsList()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertBudget(budget: BudgetEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertBudgets(budgets: List<BudgetEntity>)

  @Query("DELETE FROM budgets WHERE category = :category")
  suspend fun deleteBudgetByCategory(category: String)

  @Query("DELETE FROM budgets")
  suspend fun clearBudgets()

  // --- Goals ---
  @Query("SELECT * FROM goals")
  fun getAllGoals(): Flow<List<GoalEntity>>

  @Query("SELECT * FROM goals")
  suspend fun getAllGoalsList(): List<GoalEntity>

  suspend fun getAllGoalsSnapshot(): List<GoalEntity> = getAllGoalsList()

  @Query("SELECT * FROM goals WHERE id = :id LIMIT 1")
  suspend fun getGoalById(id: String): GoalEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertGoal(goal: GoalEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertGoals(goals: List<GoalEntity>)

  @Query("DELETE FROM goals WHERE id = :id")
  suspend fun deleteGoalById(id: String)

  @Query("DELETE FROM goals")
  suspend fun clearGoals()

  // --- Wishlist ---
  @Query("SELECT * FROM wishlist")
  fun getAllWishlist(): Flow<List<WishlistEntity>>

  @Query("SELECT * FROM wishlist")
  suspend fun getAllWishlistList(): List<WishlistEntity>

  @Query("SELECT DISTINCT store FROM wishlist WHERE TRIM(store) != '' ORDER BY store ASC")
  fun getDistinctWishlistStoresFlow(): Flow<List<String>>

  @Query("SELECT DISTINCT store FROM wishlist WHERE TRIM(store) != '' ORDER BY store ASC")
  suspend fun getDistinctWishlistStoresList(): List<String>

  suspend fun getAllWishlistSnapshot(): List<WishlistEntity> = getAllWishlistList()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertWishlistItem(item: WishlistEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertWishlistItems(items: List<WishlistEntity>)

  @Query("DELETE FROM wishlist WHERE id = :id")
  suspend fun deleteWishlistById(id: String)

  @Query("DELETE FROM wishlist")
  suspend fun clearWishlist()

  // --- Notification Logs (Ronda 4 Punto 4) ---
  @Query("SELECT * FROM notification_logs ORDER BY COALESCE(sentAt, scheduledAt, createdAt) DESC, createdAt DESC")
  fun getAllNotificationLogs(): Flow<List<NotificationLogEntity>>

  @Query("SELECT * FROM notification_logs ORDER BY COALESCE(sentAt, scheduledAt, createdAt) DESC, createdAt DESC")
  suspend fun getAllNotificationLogsList(): List<NotificationLogEntity>

  @Query("SELECT * FROM notification_logs WHERE id = :id LIMIT 1")
  suspend fun getNotificationLogById(id: String): NotificationLogEntity?

  @Query("SELECT * FROM notification_logs WHERE obligationId = :obligationId AND status = 'SCHEDULED' ORDER BY createdAt DESC LIMIT 1")
  suspend fun getLatestScheduledNotificationForObligation(obligationId: String): NotificationLogEntity?

  @Query("SELECT * FROM notification_logs WHERE obligationId = :obligationId AND scheduledAt = :scheduledAt LIMIT 1")
  suspend fun findNotificationLogByObligationAndSchedule(obligationId: String, scheduledAt: Long): NotificationLogEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertNotificationLog(log: NotificationLogEntity)

  @Query("UPDATE notification_logs SET status = 'SENT', sentAt = :sentAt, title = :title, body = :body WHERE id = :id AND status IN ('SCHEDULED', 'SENT')")
  suspend fun markNotificationLogSent(id: String, sentAt: Long, title: String, body: String)

  @Query("UPDATE notification_logs SET status = 'READ' WHERE id = :id AND status IN ('SCHEDULED', 'SENT', 'MISSED')")
  suspend fun markNotificationLogRead(id: String)

  @Query("UPDATE notification_logs SET status = 'DISMISSED' WHERE id = :id AND status IN ('SCHEDULED', 'SENT')")
  suspend fun markNotificationLogDismissed(id: String)

  @Query("UPDATE notification_logs SET status = 'READ' WHERE status IN ('SENT', 'MISSED')")
  suspend fun markAllSentNotificationsRead()

  @Query("UPDATE notification_logs SET status = 'MISSED' WHERE status = 'SCHEDULED' AND scheduledAt < :cutoffEpochMs")
  suspend fun markExpiredNotificationsMissed(cutoffEpochMs: Long)

  @Query("DELETE FROM notification_logs")
  suspend fun clearNotificationLogs()

  // --- AI Copilot Persistent Sessions & Messages (v6.1.4) ---
  @Query("SELECT * FROM copilot_sessions ORDER BY updatedAt DESC")
  fun getAllCopilotSessions(): Flow<List<CopilotSessionEntity>>

  @Query("SELECT * FROM copilot_sessions ORDER BY updatedAt DESC")
  suspend fun getAllCopilotSessionsList(): List<CopilotSessionEntity>

  @Query("SELECT * FROM copilot_sessions WHERE id = :id LIMIT 1")
  suspend fun getCopilotSessionById(id: String): CopilotSessionEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertCopilotSession(session: CopilotSessionEntity)

  @Query("UPDATE copilot_sessions SET title = :title, updatedAt = :updatedAt WHERE id = :id")
  suspend fun renameCopilotSession(id: String, title: String, updatedAt: Long)

  @Query("UPDATE copilot_sessions SET updatedAt = :updatedAt WHERE id = :id")
  suspend fun touchCopilotSession(id: String, updatedAt: Long)

  @Query("DELETE FROM copilot_sessions WHERE id = :id")
  suspend fun deleteCopilotSessionById(id: String)

  @Query("SELECT * FROM copilot_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
  fun getCopilotMessagesForSession(sessionId: String): Flow<List<CopilotMessageEntity>>

  @Query("SELECT * FROM copilot_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
  suspend fun getCopilotMessagesForSessionList(sessionId: String): List<CopilotMessageEntity>

  @Query("SELECT sessionId, COUNT(*) AS messageCount FROM copilot_messages GROUP BY sessionId")
  fun getCopilotMessageCountsBySession(): Flow<List<CopilotSessionMessageCountTuple>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertCopilotMessage(message: CopilotMessageEntity)

  @Query("DELETE FROM copilot_messages WHERE sessionId = :sessionId")
  suspend fun deleteCopilotMessagesBySession(sessionId: String)

  @Transaction
  suspend fun deleteCopilotSessionWithMessagesTransaction(sessionId: String) {
    deleteCopilotMessagesBySession(sessionId)
    deleteCopilotSessionById(sessionId)
  }

  // --- Credit Card Payment Receipts table kept for Room v9 schema compatibility ---
  @Query("DELETE FROM credit_card_payment_receipts")
  suspend fun clearCreditCardPaymentReceipts()

  // --- Atomic Double-Entry Accounting & Validation (Fase 2 Sección 4.1 M-01) ---

  suspend fun validateMovementBeforeApply(
    mov: MovementEntity,
    allowOverdraft: Boolean = false
  ) {
    val amt = mov.amountCents
    if (mov.type == "ADJUST") {
      if (amt == 0L || abs(amt) > Money.MAX_CENTS) {
        throw AccountingValidationException("El ajuste de saldo debe ser distinto de cero y menor a $999,999,999.99")
      }
    } else {
      if (amt <= 0L || amt > Money.MAX_CENTS) {
        throw AccountingValidationException("El monto debe ser mayor a $0.00 y menor a $999,999,999.99")
      }
    }

    val fromAcc = getAccountById(mov.accountId)
      ?: throw AccountingValidationException("La cuenta seleccionada no existe")

    if (!mov.obligationId.isNullOrBlank()) {
      getObligationById(mov.obligationId)
        ?: throw AccountingValidationException("El pago programado vinculado no existe")
    }

    when (mov.type) {
      "INCOME" -> {
        if (fromAcc.isDebtType) {
          throw AccountingValidationException("No se puede registrar un ingreso directo en una cuenta de deuda (${fromAcc.name}). Utiliza abono a crédito.")
        }
      }
      "EXPENSE" -> {
        if (fromAcc.type in listOf("LOAN", "DEPARTMENTAL_CREDIT")) {
          throw AccountingValidationException("No se puede registrar un gasto directo desde una cuenta de tipo ${fromAcc.type} (${fromAcc.name}).")
        }
        if (!fromAcc.isDebtType && !allowOverdraft && amt > fromAcc.balanceCents) {
          throw AccountingValidationException(
            "Fondos insuficientes en ${fromAcc.name} (disponible: ${fromAcc.balanceCents.formatMxn()})"
          )
        }
      }
      "TRANSFER" -> {
        val toId = mov.toAccountId?.takeIf { it.isNotBlank() }
          ?: throw AccountingValidationException("Selecciona una cuenta de destino para la transferencia")
        if (toId == mov.accountId) {
          throw AccountingValidationException("La cuenta de origen y destino no pueden ser la misma")
        }
        getAccountById(toId)
          ?: throw AccountingValidationException("La cuenta de destino no existe")
        if (!fromAcc.isDebtType && !allowOverdraft && amt > fromAcc.balanceCents) {
          throw AccountingValidationException(
            "Fondos insuficientes en ${fromAcc.name} (disponible: ${fromAcc.balanceCents.formatMxn()})"
          )
        }
      }
      "CREDIT_PAYMENT" -> {
        if (fromAcc.isDebtType) {
          throw AccountingValidationException("El origen de un abono a crédito debe ser una cuenta líquida, no una cuenta de deuda (${fromAcc.name}).")
        }
        val toId = mov.toAccountId?.takeIf { it.isNotBlank() }
          ?: throw AccountingValidationException("Selecciona la tarjeta o préstamo a abonar")
        if (toId == mov.accountId) {
          throw AccountingValidationException("La cuenta de origen y destino no pueden ser la misma")
        }
        val toAcc = getAccountById(toId)
          ?: throw AccountingValidationException("La cuenta de deuda destino no existe")
        if (!toAcc.isDebtType) {
          throw AccountingValidationException("El destino de un abono a crédito debe ser una cuenta de deuda (${toAcc.name}).")
        }
        if (!allowOverdraft && amt > fromAcc.balanceCents) {
          throw AccountingValidationException(
            "Fondos insuficientes en ${fromAcc.name} (disponible: ${fromAcc.balanceCents.formatMxn()})"
          )
        }
        if (amt > toAcc.balanceCents) {
          throw AccountingValidationException(
            "El abono supera la deuda de ${toAcc.balanceCents.formatMxn()}"
          )
        }
      }
      "SAVING" -> {
        if (!fromAcc.isDebtType && !allowOverdraft && amt > fromAcc.balanceCents) {
          throw AccountingValidationException(
            "Fondos insuficientes en ${fromAcc.name} (disponible: ${fromAcc.balanceCents.formatMxn()})"
          )
        }
        val gId = mov.goalId?.takeIf { it.isNotBlank() }
          ?: throw AccountingValidationException("Selecciona una meta de ahorro válida")
        getGoalById(gId)
          ?: throw AccountingValidationException("La meta de ahorro seleccionada no existe")
      }
    }
  }

  suspend fun applyMovementBalanceInternal(mov: MovementEntity, sign: Int) {
    if (FinancialEngine.isInstallmentPlanTraceMovement(mov)) {
      return
    }
    val amt: Cents = mov.amountCents * sign.toLong()
    when (mov.type) {
      "INCOME", "ADJUST" -> {
        val acc = getAccountById(mov.accountId)
          ?: throw AccountingValidationException("La cuenta ${mov.accountId} no existe")
        updateAccount(acc.copy(balanceCents = acc.balanceCents + amt))
      }
      "EXPENSE" -> {
        val acc = getAccountById(mov.accountId)
          ?: throw AccountingValidationException("La cuenta ${mov.accountId} no existe")
        val newBalance = if (acc.isDebtType) acc.balanceCents + amt else acc.balanceCents - amt
        updateAccount(acc.copy(balanceCents = newBalance))
      }
      "CREDIT_PAYMENT" -> {
        val fromAcc = getAccountById(mov.accountId)
          ?: throw AccountingValidationException("La cuenta de origen ${mov.accountId} no existe")
        val toId = mov.toAccountId?.takeIf { it.isNotBlank() }
          ?: throw AccountingValidationException("Falta cuenta de destino en abono a deuda")
        if (toId == mov.accountId) {
          throw AccountingValidationException("La cuenta de origen y destino no pueden ser la misma")
        }
        val toAcc = getAccountById(toId)
          ?: throw AccountingValidationException("La cuenta de destino $toId no existe")

        updateAccount(fromAcc.copy(balanceCents = fromAcc.balanceCents - amt))
        updateAccount(toAcc.copy(balanceCents = toAcc.balanceCents - amt))
      }
      "TRANSFER" -> {
        val fromAcc = getAccountById(mov.accountId)
          ?: throw AccountingValidationException("La cuenta de origen ${mov.accountId} no existe")
        val toId = mov.toAccountId?.takeIf { it.isNotBlank() }
          ?: throw AccountingValidationException("Falta cuenta de destino en transferencia")
        if (toId == mov.accountId) {
          throw AccountingValidationException("La cuenta de origen y destino no pueden ser la misma")
        }
        val toAcc = getAccountById(toId)
          ?: throw AccountingValidationException("La cuenta de destino $toId no existe")

        updateAccount(fromAcc.copy(balanceCents = fromAcc.balanceCents - amt))
        updateAccount(toAcc.copy(balanceCents = toAcc.balanceCents + amt))
      }
      "SAVING" -> {
        val fromAcc = getAccountById(mov.accountId)
          ?: throw AccountingValidationException("La cuenta de origen ${mov.accountId} no existe")
        updateAccount(fromAcc.copy(balanceCents = fromAcc.balanceCents - amt))
      }
    }
  }

  suspend fun revertObligationEffectInternal(obligationId: String, excludedMovementId: String) {
    val ob = getObligationById(obligationId) ?: return
    val remainingMovs = getMovementsForObligation(obligationId)
      .filter { it.id != excludedMovementId && !FinancialEngine.isInstallmentPlanTraceMovement(it) }
    val newPaidCount = if (ob.totalInstallments != null || ob.paidInstallments != null) {
      val remainingPeriods = remainingMovs.map { FinancialEngine.periodKey(ob, it.date) }.toSet()
      val basePaid = ob.paidInstallments ?: 0
      val excludedMov = getMovementById(excludedMovementId)
      val excludedPeriod = excludedMov?.let { FinancialEngine.periodKey(ob, it.date) }
      val periodHasOtherPayment = excludedPeriod != null && excludedPeriod in remainingPeriods
      val recalculated = if (periodHasOtherPayment) {
        basePaid
      } else {
        max(0, basePaid - 1)
      }
      if (ob.totalInstallments != null) {
        recalculated.coerceAtMost(ob.totalInstallments)
      } else {
        recalculated
      }
    } else {
      null
    }
    val latestRemainingDate = remainingMovs.maxByOrNull { it.date }?.date
    val newLastPaidKey = if (latestRemainingDate != null) {
      FinancialEngine.periodKey(ob, latestRemainingDate)
    } else {
      null
    }
    val isDone = if (ob.frequency == "ONCE") {
      remainingMovs.isNotEmpty()
    } else if (ob.totalInstallments != null) {
      (newPaidCount ?: 0) >= ob.totalInstallments
    } else {
      false
    }
    upsertObligation(
      ob.copy(
        paidInstallments = newPaidCount,
        lastPaidKey = newLastPaidKey,
        done = isDone
      )
    )
  }

  suspend fun applyObligationEffectInternal(obligationId: String, movementDate: String) {
    val ob = getObligationById(obligationId) ?: return
    val nextPaid = (ob.paidInstallments ?: 0) + 1
    val isDone = (ob.frequency == "ONCE") ||
      (ob.totalInstallments != null && nextPaid >= ob.totalInstallments)
    upsertObligation(
      ob.copy(
        paidInstallments = if (ob.totalInstallments != null || ob.paidInstallments != null) nextPaid else null,
        lastPaidKey = FinancialEngine.periodKey(ob, movementDate),
        done = isDone
      )
    )
  }

  @Transaction
  suspend fun addMovementTransaction(mov: MovementEntity, allowOverdraft: Boolean = false) {
    validateMovementBeforeApply(mov, allowOverdraft = allowOverdraft)
    insertMovement(mov)
    applyMovementBalanceInternal(mov, 1)
    if (mov.type == "SAVING" && !mov.goalId.isNullOrBlank()) {
      val goal = getGoalById(mov.goalId)
        ?: throw AccountingValidationException("La meta de ahorro seleccionada no existe")
      upsertGoal(goal.copy(savedCents = (goal.savedCents + mov.amountCents).coerceAtLeast(0L)))
    }
  }

  @Transaction
  suspend fun deleteMovementTransaction(id: String): Boolean {
    val mov = getMovementById(id) ?: return false

    applyMovementBalanceInternal(mov, -1)

    if (!mov.obligationId.isNullOrBlank() && !FinancialEngine.isInstallmentPlanTraceMovement(mov)) {
      if (mov.type == "CREDIT_PAYMENT") {
        revertNonCreditDebtPaymentObligationInternal(mov)
      } else {
        revertObligationEffectInternal(mov.obligationId, excludedMovementId = id)
      }
    }

    if (!mov.goalId.isNullOrBlank()) {
      val goal = getGoalById(mov.goalId)
      if (goal != null) {
        upsertGoal(goal.copy(savedCents = max(0L, goal.savedCents - mov.amountCents)))
      }
    }

    deleteMovementById(id)
    return true
  }

  @Transaction
  suspend fun updateMovementTransaction(
    oldId: String,
    updatedMov: MovementEntity,
    allowOverdraft: Boolean = false
  ): Boolean {
    val existing = getMovementById(oldId) ?: return false

    // 1. Revertir efecto contable del movimiento anterior (cuenta, meta y obligación)
    applyMovementBalanceInternal(existing, -1)
    if (existing.type == "SAVING" && !existing.goalId.isNullOrBlank()) {
      val oldGoal = getGoalById(existing.goalId)
      if (oldGoal != null) {
        upsertGoal(oldGoal.copy(savedCents = max(0L, oldGoal.savedCents - existing.amountCents)))
      }
    }
    if (!existing.obligationId.isNullOrBlank() && !FinancialEngine.isInstallmentPlanTraceMovement(existing)) {
      revertObligationEffectInternal(existing.obligationId, excludedMovementId = existing.id)
    }

    // 2. Validar y guardar el movimiento actualizado conservando ID y metadatos vinculados
    val finalMov = updatedMov.copy(
      id = existing.id,
      obligationId = updatedMov.obligationId ?: existing.obligationId,
      goalId = if (updatedMov.type == "SAVING") (updatedMov.goalId ?: existing.goalId) else null,
      receipt = updatedMov.receipt ?: existing.receipt
    )
    validateMovementBeforeApply(finalMov, allowOverdraft = allowOverdraft)
    insertMovement(finalMov)

    // 3. Aplicar efecto contable del movimiento editado (cuenta, meta y obligación)
    applyMovementBalanceInternal(finalMov, 1)
    if (finalMov.type == "SAVING" && !finalMov.goalId.isNullOrBlank()) {
      val newGoal = getGoalById(finalMov.goalId)
        ?: throw AccountingValidationException("La meta de ahorro vinculada no existe")
      upsertGoal(newGoal.copy(savedCents = (newGoal.savedCents + finalMov.amountCents).coerceAtLeast(0L)))
    }
    if (!finalMov.obligationId.isNullOrBlank() && !FinancialEngine.isInstallmentPlanTraceMovement(finalMov)) {
      applyObligationEffectInternal(finalMov.obligationId, finalMov.date)
    }
    return true
  }

  @Transaction
  suspend fun adjustAccountBalanceTransaction(
    account: AccountEntity,
    realBalance: Double,
    mov: MovementEntity
  ) {
    val realCents = realBalance.toCents()
    val diffCents = realCents - account.balanceCents
    if (abs(diffCents) < 1L) return
    val currentAcc = getAccountById(account.id)
      ?: throw AccountingValidationException("La cuenta a conciliar no existe")
    val cleanMov = mov.copy(amountCents = diffCents)
    insertMovement(cleanMov)
    updateAccount(currentAcc.copy(balanceCents = realCents))
  }

  @Transaction
  suspend fun confirmObligationTransaction(
    mov: MovementEntity,
    updatedObligation: ObligationEntity,
    allowOverdraft: Boolean = false
  ) {
    val currentOb = getObligationById(updatedObligation.id)
      ?: throw AccountingValidationException("El pago programado no existe")
    if (currentOb.isCutoffNotice || updatedObligation.isCutoffNotice) {
      throw AccountingValidationException(
        "La fecha de corte es solo un aviso, no se puede confirmar ni pagar; el pago se confirma en la fecha de pago"
      )
    }
    val linkedAcc = currentOb.linkedAccountId?.let { getAccountById(it) }
    if (linkedAcc?.type == "CREDIT" && currentOb.totalInstallments != null) {
      throw AccountingValidationException(
        "Las mensualidades a meses de esta tarjeta son solo informativas y no se confirman."
      )
    }
    if (FinancialEngine.isObligationPaidThisPeriod(currentOb, mov.date, linkedAcc)) {
      throw AccountingValidationException("Ya está pagada en este periodo")
    }
    validateMovementBeforeApply(mov, allowOverdraft = allowOverdraft)
    insertMovement(mov)
    applyMovementBalanceInternal(mov, 1)
    upsertObligation(updatedObligation)
  }

  @Transaction
  suspend fun acquireWishlistItemTransaction(
    updatedItem: WishlistEntity,
    purchaseMovement: MovementEntity?,
    allowOverdraft: Boolean = false
  ) {
    if (purchaseMovement != null) {
      validateMovementBeforeApply(purchaseMovement, allowOverdraft = allowOverdraft)
      insertMovement(purchaseMovement)
      applyMovementBalanceInternal(purchaseMovement, 1)
    }
    upsertWishlistItem(updatedItem)
  }

  @Transaction
  suspend fun saveImportedWishlistBatchTransaction(
    wishlistItems: List<WishlistEntity>,
    obligations: List<ObligationEntity>
  ) {
    if (wishlistItems.isNotEmpty()) {
      upsertWishlistItems(wishlistItems)
    }
    if (obligations.isNotEmpty()) {
      upsertObligations(obligations)
    }
  }

  @Transaction
  suspend fun saveAccountWithCategoriesTransaction(
    account: AccountEntity,
    isNew: Boolean,
    defaultCategoriesProvider: (String, String) -> List<AccountCategoryEntity>
  ) {
    upsertAccount(account)
    if (isNew) {
      val existingCats = getCategoriesForAccount(account.id)
      if (existingCats.isEmpty()) {
        upsertCategories(defaultCategoriesProvider(account.id, account.type))
      }
    }
  }

  @Transaction
  suspend fun resetAccountCategoriesTransaction(accountId: String, defaults: List<AccountCategoryEntity>) {
    deleteCategoriesByAccount(accountId)
    upsertCategories(defaults)
  }

  /**
   * Fase 2 (Sección 4.1.2): Reglas contables al borrar cuenta.
   * Prohíbe borrar una cuenta con `balance != 0` o con movimientos/obligaciones que la referencian,
   * salvo que se indique `transferToAccountId` para reasignar saldo, movimientos y obligaciones.
   */
  @Transaction
  suspend fun deleteAccountWithCategoriesTransaction(
    accountId: String,
    transferToAccountId: String? = null
  ) {
    val acc = getAccountById(accountId)
      ?: throw AccountingValidationException("La cuenta no existe")
    val movs = getMovementsForAccount(accountId)
    val obs = getAllObligationsList().filter { it.linkedAccountId == accountId }

    if (transferToAccountId.isNullOrBlank()) {
      if (abs(acc.balanceCents) >= 1L) {
        throw AccountingValidationException(
          "No se puede eliminar \"${acc.name}\" porque tiene saldo de ${acc.balanceCents.formatMxn()}. Déjala en cero o transfiere su saldo a otra cuenta."
        )
      }
      if (movs.isNotEmpty() || obs.isNotEmpty()) {
        throw AccountingValidationException(
          "No se puede eliminar \"${acc.name}\" porque tiene ${movs.size} movimiento(s) y ${obs.size} pago(s) programado(s) vinculados. Reasígnalos a otra cuenta o márcala como cancelada."
        )
      }
    } else {
      if (transferToAccountId == accountId) {
        throw AccountingValidationException("La cuenta de destino para reasignar debe ser distinta")
      }
      val targetAcc = getAccountById(transferToAccountId)
        ?: throw AccountingValidationException("La cuenta de destino para reasignar no existe")

      // Transferir saldo contable a la cuenta destino respetando el signo de deuda vs activo líquido
      // Para preservar el patrimonio neto (Net Worth = Activos - Pasivos):
      // - Si ambas son del mismo tipo (ambas líquidas o ambas deudas): target.balance += acc.balance
      // - Si origen es deuda y destino líquida: el saldo de deuda resta al saldo líquido (target.balance -= acc.balance)
      // - Si origen es líquida y destino deuda: el saldo líquido amortiza la deuda (target.balance -= acc.balance)
      if (acc.balanceCents != 0L) {
        val newTargetBalance = when {
          acc.isDebtType == targetAcc.isDebtType -> targetAcc.balanceCents + acc.balanceCents
          acc.isDebtType && !targetAcc.isDebtType -> targetAcc.balanceCents - acc.balanceCents
          !acc.isDebtType && targetAcc.isDebtType -> targetAcc.balanceCents - acc.balanceCents
          else -> targetAcc.balanceCents + acc.balanceCents
        }
        updateAccount(targetAcc.copy(balanceCents = newTargetBalance))
      }

      // Reasignar movimientos para no dejar huérfanos sin borrarlos
      for (m in movs) {
        val newFrom = if (m.accountId == accountId) transferToAccountId else m.accountId
        val newTo = if (m.toAccountId == accountId) transferToAccountId else m.toAccountId
        insertMovement(m.copy(accountId = newFrom, toAccountId = newTo))
      }

      // Reasignar obligaciones vinculadas
      for (o in obs) {
        upsertObligation(o.copy(linkedAccountId = transferToAccountId))
      }
    }

    deleteAccountById(accountId)
    deleteCategoriesByAccount(accountId)
  }

  /**
   * Fase 2 (Sección 4.1.2): Reglas contables al borrar meta de ahorro.
   * Prohíbe borrar una meta con `saved != 0` salvo que:
   * - se devuelva el dinero a una cuenta líquida (`returnToAccountId`), creando el movimiento inverso; o
   * - se transfiera el ahorro acumulado a otra meta (`transferToGoalId`).
   */
  @Transaction
  suspend fun deleteGoalSafeTransaction(
    goalId: String,
    returnToAccountId: String? = null,
    transferToGoalId: String? = null,
    todayIso: String = FinancialEngine.todayISO(),
    currentTimeHHmm: String = MovementTimeFormatter.nowHHmm()
  ) {
    val goal = getGoalById(goalId)
      ?: throw AccountingValidationException("La meta de ahorro no existe")

    if (goal.savedCents > 0L) {
      when {
        !returnToAccountId.isNullOrBlank() -> {
          val targetAcc = getAccountById(returnToAccountId)
            ?: throw AccountingValidationException("La cuenta para devolver el ahorro no existe")
          if (targetAcc.isDebtType) {
            throw AccountingValidationException("Selecciona una cuenta de débito o efectivo para recibir la devolución de la meta")
          }
          // Crear movimiento de ahorro inverso (devolución) a la cuenta líquida sin inflar ingresos del mes
          val refundMov = MovementEntity(
            id = FinancialEngine.uid(),
            date = todayIso,
            type = "SAVING",
            amountCents = -goal.savedCents,
            accountId = targetAcc.id,
            goalId = goal.id,
            title = "Devolución de meta: ${goal.name}",
            category = "Ahorro",
            time = MovementTimeFormatter.sanitizeTimeOrNull(currentTimeHHmm) ?: MovementTimeFormatter.nowHHmm()
          )
          insertMovement(refundMov)
          updateAccount(targetAcc.copy(balanceCents = targetAcc.balanceCents + goal.savedCents))
        }
        !transferToGoalId.isNullOrBlank() -> {
          if (transferToGoalId == goalId) {
            throw AccountingValidationException("Selecciona una meta destino distinta")
          }
          val targetGoal = getGoalById(transferToGoalId)
            ?: throw AccountingValidationException("La meta destino no existe")
          upsertGoal(targetGoal.copy(savedCents = targetGoal.savedCents + goal.savedCents))
          val linkedMovs = getMovementsForGoal(goalId)
          for (m in linkedMovs) {
            insertMovement(m.copy(goalId = transferToGoalId))
          }
        }
        else -> {
          throw AccountingValidationException(
            "La meta \"${goal.name}\" tiene ${goal.savedCents.formatMxn()} ahorrados. Selecciona una cuenta para devolver el dinero o transfiérelo a otra meta antes de eliminarla."
          )
        }
      }
    }

    // Limpiar referencias de goalId en movimientos antiguos si se devolvió el dinero
    val remainingGoalMovs = getMovementsForGoal(goalId)
    for (m in remainingGoalMovs) {
      insertMovement(m.copy(goalId = null))
    }

    deleteGoalById(goalId)
  }

  /**
   * Auditoría contable (Bloque 2.5) — Alta atómica de meta con aporte inicial.
   * Si el aporte inicial falla por validación contable (fondos insuficientes, cuenta de deuda, etc.),
   * Room revierte toda la transacción y NO deja una meta fantasma con $0.
   */
  @Transaction
  suspend fun saveGoalWithInitialDepositTransaction(
    goal: GoalEntity,
    sourceAccountId: String? = null,
    allowOverdraft: Boolean = false,
    todayIso: String = FinancialEngine.todayISO(),
    currentTimeHHmm: String = MovementTimeFormatter.nowHHmm()
  ) {
    val existing = getGoalById(goal.id)
    if (existing == null) {
      if (goal.savedCents > 0L) {
        val fromId = sourceAccountId?.takeIf { it.isNotBlank() }
          ?: throw AccountingValidationException(
            "Para crear una meta con ahorro inicial (> $0) debes seleccionar una cuenta de origen líquida, o crearla con $0 y usar Aportar."
          )
        upsertGoal(goal.copy(savedCents = 0L))
        val initialSavMov = MovementEntity(
          id = FinancialEngine.uid(),
          date = todayIso,
          type = "SAVING",
          amountCents = goal.savedCents,
          accountId = fromId,
          goalId = goal.id,
          title = "Aporte inicial: ${goal.name}",
          category = "Ahorro",
          time = MovementTimeFormatter.sanitizeTimeOrNull(currentTimeHHmm) ?: MovementTimeFormatter.nowHHmm()
        )
        addMovementTransaction(initialSavMov, allowOverdraft = allowOverdraft)
      } else {
        upsertGoal(goal)
      }
    } else {
      upsertGoal(goal.copy(savedCents = existing.savedCents))
    }
  }

  data class NonCreditDebtPaymentResult(
    val movementId: String,
    val linkedObligationId: String?,
    val markedPeriodCovered: Boolean,
    val coveredPeriodKey: String?,
    val debtAccountName: String
  )

  private suspend fun revertNonCreditDebtPaymentObligationInternal(mov: MovementEntity) {
    val obId = mov.obligationId?.takeIf { it.isNotBlank() } ?: return
    val ob = getObligationById(obId) ?: return
    val linkedAcc = ob.linkedAccountId?.let { getAccountById(it) }
    val isManualCreditCardConfirm = linkedAcc?.type == "CREDIT" && ob.totalInstallments == null && !ob.isCutoffNotice
    // Si fue abono parcial (< cuota de la obligación en préstamo/departamental o Pagar tarjeta < cuota), nunca marcó periodo -> no revertir
    if (mov.amountCents < max(0L, ob.amountCents) && !isManualCreditCardConfirm) {
      return
    }
    val currentLastPaidKey = ob.lastPaidKey ?: return

    val movDateKey = FinancialEngine.periodKey(ob, mov.date)
    val obForTargetCalc = ob.copy(lastPaidKey = null)
    val targetDueIso = if (linkedAcc?.type == "CREDIT" && linkedAcc.cutoffDay in 1..31) {
      FinancialEngine.statementCycleDueDate(linkedAcc, mov.date).format(DateTimeFormatter.ISO_LOCAL_DATE)
    } else {
      FinancialEngine.targetDueDateForLoanPaymentIso(obForTargetCalc, mov.date, linkedAcc)
    }
    val movTargetKey = FinancialEngine.periodKey(ob, targetDueIso)

    // Guardado estricto: solo limpiar/revertir si el lastPaidKey actual coincide con el periodo del movimiento borrado
    if (currentLastPaidKey != movDateKey && currentLastPaidKey != movTargetKey) {
      return
    }

    val remainingFullSamePeriod = getMovementsForObligation(ob.id).any { rem ->
      if (rem.id == mov.id || FinancialEngine.isInstallmentPlanTraceMovement(rem)) return@any false
      if (rem.amountCents < max(0L, ob.amountCents) && !isManualCreditCardConfirm) return@any false
      val remDateKey = FinancialEngine.periodKey(ob, rem.date)
      val remTargetDue = if (linkedAcc?.type == "CREDIT" && linkedAcc.cutoffDay in 1..31) {
        FinancialEngine.statementCycleDueDate(linkedAcc, rem.date).format(DateTimeFormatter.ISO_LOCAL_DATE)
      } else {
        FinancialEngine.targetDueDateForLoanPaymentIso(obForTargetCalc, rem.date, linkedAcc)
      }
      val remTargetKey = FinancialEngine.periodKey(ob, remTargetDue)
      remDateKey == currentLastPaidKey || remTargetKey == currentLastPaidKey
    }
    if (remainingFullSamePeriod) {
      return
    }

    val newPaidCount = if (ob.totalInstallments != null || ob.paidInstallments != null) {
      val dec = max(0, (ob.paidInstallments ?: 0) - 1)
      ob.totalInstallments?.let { dec.coerceAtMost(it) } ?: dec
    } else {
      null
    }
    val newDone = if (ob.frequency == "ONCE") {
      false
    } else if (ob.totalInstallments != null) {
      (newPaidCount ?: 0) >= ob.totalInstallments
    } else {
      false
    }
    upsertObligation(
      ob.copy(
        paidInstallments = newPaidCount,
        lastPaidKey = null,
        done = newDone
      )
    )
  }

  /**
   * Ronda 6.2.3 / 6.2.17 — Pago unificado para cuentas de deuda (`CREDIT`, `LOAN`, `DEPARTMENTAL_CREDIT`):
   * - Para `CREDIT`: registra `CREDIT_PAYMENT` ("Pago tarjeta X"), descuenta saldo de tarjeta y cuenta líquida,
   *   y si hay obligación programada mensual (`totalInstallments == null`, `!isCutoffNotice`) pendiente cuyo monto
   *   queda cubierto, marca su periodo como cubierto. Nunca modifica MSI informativas.
   * - Para `LOAN` / `DEPARTMENTAL_CREDIT`: idéntico comportamiento de abono y avance de cuota.
   */
  @Transaction
  suspend fun payNonCreditDebtTransaction(
    fromAccountId: String,
    toDebtAccountId: String,
    amountCents: Cents,
    paymentDateIso: String,
    category: String = "",
    allowOverdraft: Boolean = false,
    paymentTimeHHmm: String = MovementTimeFormatter.nowHHmm()
  ): NonCreditDebtPaymentResult {
    val debtAcc = getAccountById(toDebtAccountId)
      ?: throw AccountingValidationException("La cuenta de deuda seleccionada no existe")
    val normalizedDate = paymentDateIso.trim().ifBlank { FinancialEngine.todayISO() }
    val defaultCat = if (debtAcc.type == "DEPARTMENTAL_CREDIT") "Crédito departamental" else "Deudas / MSI"
    val catName = category.trim().ifBlank { defaultCat }

    val linkedObs = getObligationsForAccount(toDebtAccountId)
      .filter { ob ->
        ob.linkedAccountId == toDebtAccountId &&
          !ob.done &&
          !ob.isCutoffNotice &&
          ob.type != "INCOME" &&
          (debtAcc.type != "CREDIT" || ob.totalInstallments == null)
      }
      .sortedWith(
        compareBy<ObligationEntity>(
          { FinancialEngine.isObligationPaidThisPeriod(it, normalizedDate, debtAcc) },
          { FinancialEngine.nextUnpaidDueDateIso(it, normalizedDate, debtAcc) },
          { it.amountCents != amountCents },
          { it.id }
        )
      )
    val targetOb = linkedObs.firstOrNull()
    val movTitle = if (debtAcc.type == "CREDIT") "Pago tarjeta ${debtAcc.name}" else "Abono a ${debtAcc.name}"

    val cleanMov = MovementEntity(
      id = FinancialEngine.uid(),
      date = normalizedDate,
      type = "CREDIT_PAYMENT",
      amountCents = amountCents,
      accountId = fromAccountId,
      toAccountId = toDebtAccountId,
      title = movTitle,
      category = catName,
      obligationId = targetOb?.id,
      time = MovementTimeFormatter.sanitizeTimeOrNull(paymentTimeHHmm) ?: MovementTimeFormatter.nowHHmm()
    )
    addMovementTransaction(cleanMov, allowOverdraft = allowOverdraft)

    var markedCovered = false
    var coveredKey: String? = null
    if (targetOb != null &&
      !FinancialEngine.isObligationPaidThisPeriod(targetOb, normalizedDate, debtAcc) &&
      amountCents >= max(0L, targetOb.amountCents)
    ) {
      coveredKey = if (debtAcc.type == "CREDIT" && debtAcc.cutoffDay in 1..31) {
        FinancialEngine.creditPaymentPeriodKey(debtAcc, targetOb, normalizedDate)
      } else {
        val targetDueIso = FinancialEngine.targetDueDateForLoanPaymentIso(targetOb, normalizedDate, debtAcc)
        FinancialEngine.periodKey(targetOb, targetDueIso)
      }
      val hasInstallmentTrack = debtAcc.type != "CREDIT" &&
        (targetOb.totalInstallments != null || targetOb.paidInstallments != null)
      val nextPaid = if (hasInstallmentTrack) {
        val incremented = (targetOb.paidInstallments ?: 0) + 1
        targetOb.totalInstallments?.let { min(it, incremented) } ?: incremented
      } else {
        targetOb.paidInstallments
      }
      val isDone = (targetOb.frequency == "ONCE") ||
        (debtAcc.type != "CREDIT" && targetOb.totalInstallments != null && (nextPaid ?: 0) >= targetOb.totalInstallments)

      upsertObligation(
        targetOb.copy(
          paidInstallments = nextPaid,
          lastPaidKey = coveredKey,
          done = isDone
        )
      )
      markedCovered = true
    }

    return NonCreditDebtPaymentResult(
      movementId = cleanMov.id,
      linkedObligationId = targetOb?.id,
      markedPeriodCovered = markedCovered,
      coveredPeriodKey = coveredKey,
      debtAccountName = debtAcc.name
    )
  }

  /**
   * Ronda 6.2.3 — Reconciliación idempotente y acotada por cuenta para abonos previos a esta corrección.
   * Recorre obligaciones activas vinculadas a cuentas `LOAN` / `DEPARTMENTAL_CREDIT` aún no marcadas
   * como cubiertas en el periodo de `referenceDateIso`, buscando movimientos `CREDIT_PAYMENT` existentes
   * con `toAccountId == cuenta`, `amountCents >= obligation.amountCents` y fecha en `(prevDue, targetDue]`.
   * No crea movimientos nuevos ni modifica saldos.
   */
  @Transaction
  suspend fun reconcilePendingNonCreditObligationsTransaction(
    referenceDateIso: String = FinancialEngine.todayISO()
  ): Int {
    val debtAccounts = getAllAccountsList().filter {
      it.status == "ACTIVE" && (it.type == "LOAN" || it.type == "DEPARTMENTAL_CREDIT")
    }
    if (debtAccounts.isEmpty()) return 0

    var reconciledCount = 0
    for (acc in debtAccounts) {
      val unpaidObs = getObligationsForAccount(acc.id)
        .filter { ob ->
          ob.linkedAccountId == acc.id &&
            !ob.done &&
            !ob.isCutoffNotice &&
            ob.type != "INCOME" &&
            !FinancialEngine.isObligationPaidThisPeriod(ob, referenceDateIso, acc)
        }
        .sortedWith(
          compareBy<ObligationEntity>(
            { FinancialEngine.nextUnpaidDueDateIso(it, referenceDateIso, acc) },
            { it.id }
          )
        )
      if (unpaidObs.isEmpty()) continue

      val claimedMovIds = HashSet<String>()
      for (ob in unpaidObs) {
        val targetDueIso = FinancialEngine.targetDueDateForLoanPaymentIso(ob, referenceDateIso, acc)
        val prevDueIso = FinancialEngine.previousDueDateIsoForWindow(ob, targetDueIso)
        val windowPayments = getCreditPaymentsToAccountInWindow(
          toAccountId = acc.id,
          afterDate = prevDueIso,
          upToDate = targetDueIso
        )
        val match = windowPayments.firstOrNull { mov ->
          mov.id !in claimedMovIds &&
            mov.amountCents >= max(0L, ob.amountCents) &&
            (mov.obligationId.isNullOrBlank() || mov.obligationId == ob.id)
        } ?: continue

        claimedMovIds.add(match.id)
        val coveredKey = FinancialEngine.periodKey(ob, targetDueIso)
        val hasInstallmentTrack = ob.totalInstallments != null || ob.paidInstallments != null
        val nextPaid = if (hasInstallmentTrack) {
          val incremented = (ob.paidInstallments ?: 0) + 1
          ob.totalInstallments?.let { min(it, incremented) } ?: incremented
        } else {
          null
        }
        val isDone = (ob.frequency == "ONCE") ||
          (ob.totalInstallments != null && (nextPaid ?: 0) >= ob.totalInstallments)

        upsertObligation(
          ob.copy(
            paidInstallments = nextPaid,
            lastPaidKey = coveredKey,
            done = isDone
          )
        )
        if (match.obligationId.isNullOrBlank()) {
          insertMovement(match.copy(obligationId = ob.id))
        }
        reconciledCount += 1
      }
    }
    return reconciledCount
  }

  @Transaction
  suspend fun clearAllTablesTransaction() {
    clearCreditCardPaymentReceipts()
    clearMovements()
    clearObligations()
    clearCategories()
    clearAccounts()
    clearBudgets()
    clearGoals()
    clearWishlist()
  }

  @Transaction
  suspend fun replaceAllDataTransaction(
    accounts: List<AccountEntity>,
    categories: List<AccountCategoryEntity>,
    movements: List<MovementEntity>,
    obligations: List<ObligationEntity>,
    budgets: List<BudgetEntity>,
    goals: List<GoalEntity>,
    wishlist: List<WishlistEntity>
  ) {
    clearCreditCardPaymentReceipts()
    clearMovements()
    clearObligations()
    clearCategories()
    clearAccounts()
    clearBudgets()
    clearGoals()
    clearWishlist()

    if (accounts.isNotEmpty()) upsertAccounts(accounts)
    if (categories.isNotEmpty()) upsertCategories(categories)
    if (movements.isNotEmpty()) insertMovements(movements)
    if (obligations.isNotEmpty()) upsertObligations(obligations)
    if (budgets.isNotEmpty()) upsertBudgets(budgets)
    if (goals.isNotEmpty()) upsertGoals(goals)
    if (wishlist.isNotEmpty()) upsertWishlistItems(wishlist)
  }
}
