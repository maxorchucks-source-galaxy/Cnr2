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

data class CreditCardPaymentResult(
  val movementId: String,
  val amountCents: Cents,
  val advancedMsiCount: Int,
  val msiAdvancedCents: Cents,
  val revolvingReducedCents: Cents,
  val coveredPeriodKey: String?,
  val partialAppliedCents: Cents = 0L,
  val partialConsumedCents: Cents = 0L,
  val partialObligationId: String? = null
)

data class CreditCardObligationRepairResult(
  val cardsProcessed: Int = 0,
  val msiDayRepairedCount: Int = 0,
  val cutoffConvertedCount: Int = 0,
  val cutoffDuplicateDeletedCount: Int = 0,
  val cutoffCreatedCount: Int = 0,
  val autoPaymentCreatedOrNormalizedCount: Int = 0,
  val autoPaymentAmountUpdatedCount: Int = 0
) {
  val totalWrites: Int
    get() = msiDayRepairedCount +
      cutoffConvertedCount +
      cutoffDuplicateDeletedCount +
      cutoffCreatedCount +
      autoPaymentCreatedOrNormalizedCount +
      autoPaymentAmountUpdatedCount
}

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

  // --- Movements (Deterministic Ordering: date DESC, id DESC) ---
  @Query("SELECT * FROM movements ORDER BY date DESC, id DESC")
  fun getAllMovements(): Flow<List<MovementEntity>>

  @Query("SELECT * FROM movements ORDER BY date DESC, id DESC")
  suspend fun getAllMovementsList(): List<MovementEntity>

  suspend fun getAllMovementsSnapshot(): List<MovementEntity> = getAllMovementsList()

  @Query("SELECT * FROM movements WHERE id = :id LIMIT 1")
  suspend fun getMovementById(id: String): MovementEntity?

  @Query("SELECT * FROM movements WHERE accountId = :accountId OR toAccountId = :accountId ORDER BY date DESC, id DESC")
  suspend fun getMovementsForAccount(accountId: String): List<MovementEntity>

  @Query("SELECT * FROM movements WHERE accountId = :accountId AND date >= :fromDate ORDER BY date DESC, id DESC")
  suspend fun getMovementsForAccountSince(accountId: String, fromDate: String): List<MovementEntity>

  @Query(
    """
    SELECT * FROM movements
    WHERE toAccountId = :toAccountId
      AND type = 'CREDIT_PAYMENT'
      AND date > :afterDate
      AND date <= :upToDate
    ORDER BY date DESC, id DESC
    """
  )
  suspend fun getCreditPaymentsToAccountInWindow(
    toAccountId: String,
    afterDate: String,
    upToDate: String
  ): List<MovementEntity>

  @Query("SELECT COUNT(*) FROM movements WHERE accountId = :accountId OR toAccountId = :accountId")
  suspend fun countMovementsForAccount(accountId: String): Int

  @Query("SELECT * FROM movements WHERE obligationId = :obligationId ORDER BY date DESC, id DESC")
  suspend fun getMovementsForObligation(obligationId: String): List<MovementEntity>

  @Query("SELECT * FROM movements WHERE goalId = :goalId ORDER BY date DESC, id DESC")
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
    ORDER BY date DESC, id DESC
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
    ORDER BY date DESC, id DESC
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

  // --- Credit Card Payment Receipts (Auditoría bancaria v7: reversión exacta al centavo) ---
  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertCreditCardPaymentReceipt(receipt: CreditCardPaymentReceiptEntity)

  @Query("SELECT * FROM credit_card_payment_receipts WHERE movementId = :movementId LIMIT 1")
  suspend fun getCreditCardPaymentReceiptByMovementId(movementId: String): CreditCardPaymentReceiptEntity?

  @Query("SELECT * FROM credit_card_payment_receipts")
  suspend fun getAllCreditCardPaymentReceiptsList(): List<CreditCardPaymentReceiptEntity>

  @Query("SELECT * FROM credit_card_payment_receipts WHERE partialMsiRemainingCents > 0 ORDER BY createdAt ASC, movementId ASC")
  fun getPendingPartialReceiptsFlow(): Flow<List<CreditCardPaymentReceiptEntity>>

  @Query("SELECT * FROM credit_card_payment_receipts WHERE creditAccountId = :creditAccountId AND partialMsiRemainingCents > 0 ORDER BY createdAt ASC, movementId ASC")
  suspend fun getPendingPartialReceiptsForAccount(creditAccountId: String): List<CreditCardPaymentReceiptEntity>

  @Query("DELETE FROM credit_card_payment_receipts WHERE movementId = :movementId")
  suspend fun deleteCreditCardPaymentReceiptByMovementId(movementId: String)

  @Query("DELETE FROM credit_card_payment_receipts")
  suspend fun clearCreditCardPaymentReceipts()

  // --- Atomic Double-Entry Accounting & Validation (Fase 2 Sección 4.1 M-01) ---

  /**
   * Determina si un movimiento `CREDIT_PAYMENT` corresponde al pago de una cuota MSI
   * vinculada a una Tarjeta de Crédito (`CREDIT`).
   * En el modelo unificado (`Deuda Total TDC = Saldo Corriente + Saldo MSI Restante`),
   * confirmar una cuota MSI reduce el saldo MSI al incrementar `paidInstallments`,
   * por lo que NO debe exigir ni descontar de `toAcc.balanceCents` (saldo corriente),
   * evitando bloqueos cuando `balanceCents == 0` y evitando doble descuento.
   */
  suspend fun isCreditCardMsiPaymentMovement(mov: MovementEntity): Boolean {
    if (mov.type != "CREDIT_PAYMENT") return false
    val toId = mov.toAccountId?.takeIf { it.isNotBlank() } ?: return false
    val obId = mov.obligationId?.takeIf { it.isNotBlank() } ?: return false
    val toAcc = getAccountById(toId) ?: return false
    if (toAcc.type != "CREDIT") return false
    val ob = getObligationById(obId) ?: return false
    return !ob.isCutoffNotice && (ob.totalInstallments ?: 0) > 0
  }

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
        val isCreditMsi = isCreditCardMsiPaymentMovement(mov)
        if (isCreditMsi) {
          val ob = mov.obligationId?.let { getObligationById(it) }
          val msiRemainingCents = if (ob != null) {
            val remCount = max(0, (ob.totalInstallments ?: 0) - (ob.paidInstallments ?: 0))
            remCount.toLong() * ob.amountCents
          } else {
            0L
          }
          if (msiRemainingCents <= 0L || amt > msiRemainingCents) {
            throw AccountingValidationException(
              "El abono MSI supera el saldo pendiente de la compra (${msiRemainingCents.formatMxn()})"
            )
          }
        } else if (amt > toAcc.balanceCents) {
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

        val isCreditMsi = isCreditCardMsiPaymentMovement(mov)
        updateAccount(fromAcc.copy(balanceCents = fromAcc.balanceCents - amt))
        if (!isCreditMsi) {
          updateAccount(toAcc.copy(balanceCents = toAcc.balanceCents - amt))
        }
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

    // Auditoría bancaria (Bloque 1.4): Reversión exacta al centavo de pagos únicos de tarjeta CREDIT
    val ccReceipt = if (mov.type == "CREDIT_PAYMENT") {
      getCreditCardPaymentReceiptByMovementId(id)
    } else null
    if (ccReceipt != null) {
      val fromAcc = getAccountById(mov.accountId)
      if (fromAcc != null) {
        updateAccount(fromAcc.copy(balanceCents = fromAcc.balanceCents + mov.amountCents))
      }
      val creditAcc = getAccountById(ccReceipt.creditAccountId)
      if (creditAcc != null && ccReceipt.revolvingReducedCents != 0L) {
        updateAccount(creditAcc.copy(balanceCents = creditAcc.balanceCents + ccReceipt.revolvingReducedCents))
      }
      if (ccReceipt.obligationSnapshotsJson.isNotBlank()) {
        val arr = JSONArray(ccReceipt.obligationSnapshotsJson)
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val obId = obj.optString("id", "")
          if (obId.isBlank()) continue
          val currentOb = getObligationById(obId) ?: continue
          val prevPaid: Int? = if (obj.isNull("paidInstallments")) null else obj.optInt("paidInstallments")
          val prevKey: String? = if (obj.isNull("lastPaidKey")) null else obj.optString("lastPaidKey")
          val prevDone: Boolean = obj.optBoolean("done", false)
          upsertObligation(
            currentOb.copy(
              paidInstallments = prevPaid,
              lastPaidKey = prevKey,
              done = prevDone
            )
          )
        }
      }
      if (ccReceipt.consumedPartialsJson.isNotBlank() && ccReceipt.consumedPartialsJson != "[]") {
        val consumedArr = JSONArray(ccReceipt.consumedPartialsJson)
        for (i in 0 until consumedArr.length()) {
          val obj = consumedArr.optJSONObject(i) ?: continue
          val priorMovId = obj.optString("movementId", "")
          val consumedCents = obj.optLong("consumedCents", 0L)
          if (priorMovId.isBlank() || consumedCents <= 0L) continue
          val priorReceipt = getCreditCardPaymentReceiptByMovementId(priorMovId) ?: continue
          val restoredRemaining = min(
            priorReceipt.partialMsiAppliedCents,
            max(0L, priorReceipt.partialMsiRemainingCents) + consumedCents
          )
          upsertCreditCardPaymentReceipt(
            priorReceipt.copy(partialMsiRemainingCents = restoredRemaining)
          )
        }
      }
      deleteCreditCardPaymentReceiptByMovementId(id)
      deleteMovementById(id)
      return true
    }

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
    if (existing.type == "CREDIT_PAYMENT" && getCreditCardPaymentReceiptByMovementId(existing.id) != null) {
      throw AccountingValidationException(
        "Los pagos de tarjeta aplicados con desglose de MSI no se editan directamente; elimínalo (se revertirá exacto al centavo) y registra el nuevo pago."
      )
    }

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
        "Las mensualidades de esta tarjeta avanzan solas al registrar el pago de la tarjeta"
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

  /**
   * Ronda 6.2.2 — Pago de tarjeta estilo banco (acepta cualquier monto `0 < amount <= deudaTotal`):
   * 1. Valida cuenta líquida origen, fondos (respetando `allowOverdraft`) y `0 < amountCents <= summary.totalDebtCents`
   *    (donde `summary.totalDebtCents = revolvente + principal MSI restante - abonos parciales pendientes`).
   * 2. Orden de aplicación dentro de la misma `@Transaction` garantizando `ΔnetWorth == 0`:
   *    - 2a-1: Saldo revolvente facturado al corte (`billedRevolvingCents`) hasta 0.
   *    - 2b: Cuotas MSI exigibles del ciclo actual en orden de vencimiento (consumiendo primero cualquier abono parcial previo de esa obligación).
   *    - 2a-2: Saldo revolvente post-corte (`unbilledRevolvingCents`) hasta dejar el revolvente total en 0.
   *    - Consome abonos parciales previos más antiguos contra su obligación objetivo antes de otras cuotas futuras si alcanza para completarlas.
   *    - 2c: Cuotas MSI de ciclos FUTUROS en orden cronológico global (`nextUnpaidDueDateIso`) avanzando mensualidades completas mientras alcance el remanente.
   *    - 2d: Si queda un remanente `< siguiente mensualidad`, lo registra como abono parcial en `credit_card_payment_receipts` apuntando a la siguiente cuota más próxima a vencer.
   * 3. Persiste snapshots previos y parciales consumidos en `credit_card_payment_receipts` para reversión exacta al centavo.
   */
  @Transaction
  suspend fun payCreditCardTransaction(
    fromAccountId: String,
    creditAccountId: String,
    amountCents: Cents,
    paymentDateIso: String,
    category: String = "Deudas / MSI",
    allowOverdraft: Boolean = false,
    msiIdsToAdvance: Set<String>? = null
  ): CreditCardPaymentResult {
    if (amountCents <= 0L || amountCents > 99_999_999_999L) {
      throw AccountingValidationException("El monto debe ser mayor a $0.00 y menor a $999,999,999.99")
    }
    if (fromAccountId.isBlank() || creditAccountId.isBlank()) {
      throw AccountingValidationException("Selecciona la cuenta de origen y la tarjeta a pagar")
    }
    if (fromAccountId == creditAccountId) {
      throw AccountingValidationException("La cuenta de origen y destino no pueden ser la misma")
    }

    val fromAcc = getAccountById(fromAccountId)
      ?: throw AccountingValidationException("La cuenta líquida seleccionada no existe")
    if (fromAcc.isDebtType) {
      throw AccountingValidationException(
        "El origen de un pago de tarjeta debe ser una cuenta líquida, no una cuenta de deuda (${fromAcc.name})."
      )
    }
    if (!allowOverdraft && amountCents > fromAcc.balanceCents) {
      throw AccountingValidationException(
        "Fondos insuficientes en ${fromAcc.name} (disponible: ${fromAcc.balanceCents.formatMxn()})"
      )
    }

    val creditAcc = getAccountById(creditAccountId)
      ?: throw AccountingValidationException("La tarjeta de crédito seleccionada no existe")
    if (creditAcc.type != "CREDIT") {
      throw AccountingValidationException("La cuenta destino (${creditAcc.name}) no es una tarjeta de crédito.")
    }

    val normalizedDate = paymentDateIso.trim().takeIf { FinancialEngine.isValidIsoDate(it) }
      ?: FinancialEngine.todayISO()

    val cardObs = getObligationsForAccount(creditAcc.id)
    val cardMovs = getMovementsForAccount(creditAcc.id).filter { it.accountId == creditAcc.id }
    val priorPartials = getPendingPartialReceiptsForAccount(creditAcc.id)
    val (pendingPartialTotalCents, pendingPartialByObId) = FinancialEngine.computePendingPartialMapForAccount(priorPartials)

    val summary = FinancialEngine.computeCreditCardStatementSummary(
      account = creditAcc,
      movements = cardMovs,
      obligations = cardObs,
      referenceDateIso = normalizedDate,
      unconsumedPartialMsiCents = pendingPartialTotalCents,
      partialByObligationId = pendingPartialByObId
    )
    if (summary.totalDebtCents <= 0L) {
      throw AccountingValidationException("La tarjeta ${creditAcc.name} no tiene deuda ni MSI pendientes por pagar.")
    }
    if (amountCents > summary.totalDebtCents) {
      throw AccountingValidationException(
        "El pago supera tu deuda total de ${summary.totalDebtCents.formatMxn()}"
      )
    }

    val cleanCat = category.trim().ifBlank { "Deudas / MSI" }
    val mov = MovementEntity(
      id = FinancialEngine.uid(),
      date = normalizedDate,
      type = "CREDIT_PAYMENT",
      amountCents = amountCents,
      accountId = fromAcc.id,
      toAccountId = creditAcc.id,
      title = "Pago tarjeta ${creditAcc.name}",
      category = cleanCat
    )
    insertMovement(mov)
    updateAccount(fromAcc.copy(balanceCents = fromAcc.balanceCents - amountCents))

    val snapshotsByObId = LinkedHashMap<String, ObligationEntity>()
    fun snapshotBeforeEdit(ob: ObligationEntity) {
      if (!snapshotsByObId.containsKey(ob.id)) {
        snapshotsByObId[ob.id] = ob
      }
    }

    data class WorkingPartial(
      var receipt: CreditCardPaymentReceiptEntity,
      var remainingCents: Cents,
      var dirty: Boolean = false
    )
    val workingPartials = priorPartials.map {
      WorkingPartial(receipt = it, remainingCents = max(0L, it.partialMsiRemainingCents))
    }.toMutableList()
    val consumedFromReceipt = LinkedHashMap<String, Cents>()
    var totalPartialConsumedCents: Cents = 0L

    fun availablePartialForObligation(obId: String): Cents {
      var sum = 0L
      for (wp in workingPartials) {
        if (wp.remainingCents > 0L && wp.receipt.partialMsiObligationId == obId) {
          sum += wp.remainingCents
        }
      }
      return sum
    }

    fun consumePartialsForObligation(obId: String, amountNeededFromPartials: Cents): Cents {
      var toTake = min(amountNeededFromPartials, availablePartialForObligation(obId))
      var taken = 0L
      for (wp in workingPartials) {
        if (toTake <= 0L) break
        if (wp.remainingCents <= 0L || wp.receipt.partialMsiObligationId != obId) continue
        val slice = min(toTake, wp.remainingCents)
        wp.remainingCents -= slice
        wp.dirty = true
        consumedFromReceipt[wp.receipt.movementId] = (consumedFromReceipt[wp.receipt.movementId] ?: 0L) + slice
        toTake -= slice
        taken += slice
        totalPartialConsumedCents += slice
      }
      return taken
    }

    val workingObs = cardObs.associateBy { it.id }.toMutableMap()
    val modifiedObIds = LinkedHashSet<String>()
    var remainingPaymentCents: Cents = amountCents
    var advancedMsiCount = 0
    var msiAdvancedCents: Cents = 0L
    var lastCoveredKey: String? = null
    val coveredMsiLabels = mutableListOf<String>()

    fun tryAdvanceOneInstallment(
      obId: String,
      periodKeyOverride: String? = null
    ): Boolean {
      val ob = workingObs[obId] ?: return false
      val totalInst = ob.totalInstallments ?: return false
      val currentPaid = max(0, ob.paidInstallments ?: 0)
      if (ob.done || currentPaid >= totalInst) return false
      val installmentCents = max(0L, ob.amountCents)
      if (installmentCents <= 0L) return false

      val availPartial = availablePartialForObligation(ob.id)
      val effectivePartial = min(installmentCents, availPartial)
      val cashRequired = installmentCents - effectivePartial
      if (remainingPaymentCents < cashRequired) return false

      snapshotBeforeEdit(ob)
      val consumedPartial = if (effectivePartial > 0L) {
        consumePartialsForObligation(ob.id, effectivePartial)
      } else {
        0L
      }
      val cashPaid = installmentCents - consumedPartial
      remainingPaymentCents -= cashPaid

      val targetPeriodKey = periodKeyOverride ?: run {
        val nextDueIso = FinancialEngine.nextUnpaidDueDateIso(ob, normalizedDate, creditAcc)
        FinancialEngine.periodKey(ob, nextDueIso)
      }
      val nextPaid = min(totalInst, currentPaid + 1)
      val updated = ob.copy(
        paidInstallments = nextPaid,
        lastPaidKey = targetPeriodKey,
        done = nextPaid >= totalInst
      )
      workingObs[ob.id] = updated
      modifiedObIds.add(ob.id)
      msiAdvancedCents += installmentCents
      advancedMsiCount += 1
      lastCoveredKey = targetPeriodKey
      coveredMsiLabels.add("${ob.title} ($nextPaid/$totalInst)")
      return true
    }

    // 2a-1: Primero saldo revolvente facturado al corte (permite liquidar corte sin tocar compras post-corte en "Sin intereses")
    var revolvingApplied: Cents = 0L
    val billedRevolvingToClear = min(summary.billedRevolvingCents, remainingPaymentCents)
    if (billedRevolvingToClear > 0L) {
      revolvingApplied += billedRevolvingToClear
      remainingPaymentCents -= billedRevolvingToClear
    }

    // 2b: Cuotas MSI vencidas del ciclo actual en orden de vencimiento (avanzan +1 cuando cubre su mensualidad completa)
    val excludedByUserIds: Set<String> = if (msiIdsToAdvance != null && amountCents < summary.totalDebtCents) {
      summary.eligibleMsiObligations.map { it.id }.filter { it !in msiIdsToAdvance }.toSet()
    } else {
      emptySet()
    }
    val cycleMsiCandidates = if (msiIdsToAdvance != null) {
      summary.eligibleMsiObligations.filter { it.id in msiIdsToAdvance }
    } else {
      summary.eligibleMsiObligations
    }
    for (eligibleOb in cycleMsiCandidates) {
      val cycleDueKey = FinancialEngine.creditStatementCycleKey(creditAcc, eligibleOb, normalizedDate)
      tryAdvanceOneInstallment(eligibleOb.id, periodKeyOverride = cycleDueKey)
    }

    // 2a-2: Terminar de llevar el saldo revolvente total (incluyendo post-corte) a 0 antes de cuotas futuras o abonos parciales
    val remainingRevolvingOnCard = max(0L, creditAcc.balanceCents - revolvingApplied)
    val postCutoffRevolvingApplied = min(remainingRevolvingOnCard, remainingPaymentCents)
    if (postCutoffRevolvingApplied > 0L) {
      revolvingApplied += postCutoffRevolvingApplied
      remainingPaymentCents -= postCutoffRevolvingApplied
    }
    val newBalanceCents = creditAcc.balanceCents - revolvingApplied

    // Antes de futuras generales: completar primero las cuotas más antiguas que ya tienen abono parcial pendiente
    if (workingPartials.any { it.remainingCents > 0L }) {
      val orderedPartialObIds = workingPartials
        .filter { it.remainingCents > 0L }
        .mapNotNull { it.receipt.partialMsiObligationId }
        .distinct()
      for (partialObId in orderedPartialObIds) {
        if (partialObId in excludedByUserIds) continue
        while (availablePartialForObligation(partialObId) > 0L) {
          if (!tryAdvanceOneInstallment(partialObId)) break
        }
      }
    }

    // 2c: Cuotas MSI de ciclos FUTUROS en orden cronológico global mientras alcance el remanente
    while (remainingPaymentCents > 0L) {
      val nextFutureMsi = workingObs.values
        .asSequence()
        .filter { ob ->
          ob.linkedAccountId == creditAcc.id &&
            ob.type == "DEBT_INSTALLMENT" &&
            !ob.done &&
            !ob.isCutoffNotice &&
            ob.id !in excludedByUserIds &&
            ob.totalInstallments != null &&
            max(0, ob.paidInstallments ?: 0) < ob.totalInstallments &&
            max(0L, ob.amountCents) > 0L
        }
        .map { ob ->
          val nextDueIso = FinancialEngine.nextUnpaidDueDateIso(ob, normalizedDate, creditAcc)
          val epoch = FinancialEngine.parseIsoDateOrNull(nextDueIso)?.toEpochDay() ?: Long.MAX_VALUE
          Triple(ob, nextDueIso, epoch)
        }
        .sortedWith(
          compareBy<Triple<ObligationEntity, String, Long>>(
            { it.third },
            { it.first.dayOfMonth ?: 31 },
            { it.first.id }
          )
        )
        .firstOrNull { (ob, _, _) ->
          val instCents = max(0L, ob.amountCents)
          val effectivePartial = min(instCents, availablePartialForObligation(ob.id))
          remainingPaymentCents >= (instCents - effectivePartial)
        } ?: break

      val nextDueKey = FinancialEngine.periodKey(nextFutureMsi.first, nextFutureMsi.second)
      if (!tryAdvanceOneInstallment(nextFutureMsi.first.id, periodKeyOverride = nextDueKey)) {
        break
      }
    }

    // 2d: Si queda remanente < siguiente mensualidad, registrarlo como ABONO PARCIAL a esa siguiente cuota
    var partialAppliedCents: Cents = 0L
    var partialObligationId: String? = null
    var partialInstallmentNumber: Int? = null
    var partialLabel: String? = null

    if (remainingPaymentCents > 0L) {
      val targetUpcoming = workingObs.values
        .asSequence()
        .filter { ob ->
          ob.linkedAccountId == creditAcc.id &&
            ob.type == "DEBT_INSTALLMENT" &&
            !ob.done &&
            !ob.isCutoffNotice &&
            ob.id !in excludedByUserIds &&
            ob.totalInstallments != null &&
            max(0, ob.paidInstallments ?: 0) < ob.totalInstallments &&
            max(0L, ob.amountCents) > 0L
        }
        .map { ob ->
          val nextDueIso = FinancialEngine.nextUnpaidDueDateIso(ob, normalizedDate, creditAcc)
          val epoch = FinancialEngine.parseIsoDateOrNull(nextDueIso)?.toEpochDay() ?: Long.MAX_VALUE
          val hasPriorPartial = availablePartialForObligation(ob.id) > 0L
          Triple(ob, epoch, hasPriorPartial)
        }
        .sortedWith(
          compareBy<Triple<ObligationEntity, Long, Boolean>>(
            { !it.third },
            { it.second },
            { it.first.dayOfMonth ?: 31 },
            { it.first.id }
          )
        )
        .firstOrNull()
        ?.first

      if (targetUpcoming != null) {
        val totalInst = targetUpcoming.totalInstallments ?: 1
        val nextNum = min(totalInst, max(0, targetUpcoming.paidInstallments ?: 0) + 1)
        partialAppliedCents = remainingPaymentCents
        partialObligationId = targetUpcoming.id
        partialInstallmentNumber = nextNum
        partialLabel = "${targetUpcoming.title} ($nextNum/$totalInst): ${partialAppliedCents.formatMxn()}"
        remainingPaymentCents = 0L
      } else {
        val maxApplicable = amountCents - remainingPaymentCents
        throw AccountingValidationException(
          "El monto ${amountCents.formatMxn()} excede lo aplicable (${maxApplicable.formatMxn()})."
        )
      }
    }

    // Persistir obligaciones modificadas en esta transacción
    for (obId in modifiedObIds) {
      workingObs[obId]?.let { upsertObligation(it) }
    }

    // Actualizar recibos previos cuyos abonos parciales fueron consumidos en esta transacción
    for (wp in workingPartials) {
      if (wp.dirty) {
        upsertCreditCardPaymentReceipt(wp.receipt.copy(partialMsiRemainingCents = wp.remainingCents))
      }
    }

    // Paso E: Actualizar recordatorio automático "Pago tarjeta X" (solo cuando existe saldo exigible en el ciclo
    // y el pago cubre el mínimo; si es un prepago cuando el corte ya está en $0, no altera el ciclo actual).
    val autoPaymentObs = workingObs.values.filter {
      it.linkedAccountId == creditAcc.id &&
        !it.done &&
        !it.isCutoffNotice &&
        it.totalInstallments == null &&
        !it.title.trim().startsWith("Corte de tarjeta", ignoreCase = true) &&
        (it.title.trim().startsWith("Pago tarjeta", ignoreCase = true) || it.type == "DEBT_INSTALLMENT")
    }
    if (summary.paymentNoInterestCents > 0L && amountCents >= summary.minimumPaymentCents) {
      for (autoOb in autoPaymentObs) {
        snapshotBeforeEdit(autoOb)
        val coveredKey = FinancialEngine.creditStatementCycleKey(creditAcc, autoOb, normalizedDate)
        upsertObligation(autoOb.copy(lastPaidKey = coveredKey))
        lastCoveredKey = coveredKey
      }
    }

    // Dejar rastro legible de las cuotas cubiertas y/o abono parcial en el movimiento del historial de la tarjeta
    val titleParts = mutableListOf<String>()
    if (coveredMsiLabels.isNotEmpty()) {
      titleParts.add("Cubre MSI: ${coveredMsiLabels.joinToString(", ")}")
    }
    if (partialLabel != null) {
      titleParts.add("Abono parcial $partialLabel")
    }
    if (titleParts.isNotEmpty()) {
      val enrichedTitle = "Pago tarjeta ${creditAcc.name} • ${titleParts.joinToString(" • ")}"
      insertMovement(mov.copy(title = enrichedTitle))
    }

    updateAccount(creditAcc.copy(balanceCents = newBalanceCents))

    // Paso F: Persistir comprobante estructurado para reversión exacta al centavo en deleteMovementTransaction
    val snapArr = JSONArray()
    for (snap in snapshotsByObId.values) {
      val obj = JSONObject()
      obj.put("id", snap.id)
      if (snap.paidInstallments != null) obj.put("paidInstallments", snap.paidInstallments) else obj.put("paidInstallments", JSONObject.NULL)
      if (snap.lastPaidKey != null) obj.put("lastPaidKey", snap.lastPaidKey) else obj.put("lastPaidKey", JSONObject.NULL)
      obj.put("done", snap.done)
      snapArr.put(obj)
    }
    val consumedArr = JSONArray()
    for ((priorMovId, cCents) in consumedFromReceipt) {
      if (cCents <= 0L) continue
      val obj = JSONObject()
      obj.put("movementId", priorMovId)
      obj.put("consumedCents", cCents)
      consumedArr.put(obj)
    }
    upsertCreditCardPaymentReceipt(
      CreditCardPaymentReceiptEntity(
        movementId = mov.id,
        creditAccountId = creditAcc.id,
        revolvingReducedCents = revolvingApplied,
        msiAdvancedCents = msiAdvancedCents,
        obligationSnapshotsJson = snapArr.toString(),
        createdAt = System.currentTimeMillis(),
        partialMsiObligationId = partialObligationId,
        partialMsiInstallmentNumber = partialInstallmentNumber,
        partialMsiAppliedCents = partialAppliedCents,
        partialMsiRemainingCents = partialAppliedCents,
        consumedPartialsJson = consumedArr.toString()
      )
    )

    return CreditCardPaymentResult(
      movementId = mov.id,
      amountCents = amountCents,
      advancedMsiCount = advancedMsiCount,
      msiAdvancedCents = msiAdvancedCents,
      revolvingReducedCents = revolvingApplied,
      coveredPeriodKey = lastCoveredKey ?: summary.statementCycleKey,
      partialAppliedCents = partialAppliedCents,
      partialConsumedCents = totalPartialConsumedCents,
      partialObligationId = partialObligationId
    )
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
    todayIso: String = FinancialEngine.todayISO()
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
            category = "Ahorro"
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
    todayIso: String = FinancialEngine.todayISO()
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
          category = "Ahorro"
        )
        addMovementTransaction(initialSavMov, allowOverdraft = allowOverdraft)
      } else {
        upsertGoal(goal)
      }
    } else {
      upsertGoal(goal.copy(savedCents = existing.savedCents))
    }
  }

  /**
   * Auditoría de producción (Bloque 1.2) — Alta atómica de plan a meses con opción de diferir una compra
   * ya cargada en el saldo revolvente de la tarjeta `CREDIT`, descontando el capital original de
   * `account.balanceCents` para evitar duplicar la deuda (una vez en revolvente y otra en MSI/meses).
   */
  @Transaction
  suspend fun saveObligationWithDeferralTransaction(
    obligation: ObligationEntity,
    deferExistingPrincipalCents: Cents = 0L,
    purchaseDateIso: String = FinancialEngine.todayISO()
  ) {
    val normalizedPurchaseDate = purchaseDateIso.trim().takeIf { FinancialEngine.isValidIsoDate(it) }
      ?: FinancialEngine.todayISO()
    val existingOb = getObligationById(obligation.id)
    val linkedAcc = obligation.linkedAccountId?.takeIf { it.isNotBlank() }?.let { getAccountById(it) }

    val normalizedOb = if (
      linkedAcc != null &&
      linkedAcc.type == "CREDIT" &&
      obligation.type == "DEBT_INSTALLMENT" &&
      !obligation.isCutoffNotice &&
      (obligation.totalInstallments ?: 0) >= 1
    ) {
      FinancialEngine.normalizeInstallmentObligationForCreditCard(
        ob = obligation,
        cardAccount = linkedAcc,
        purchaseDateIso = normalizedPurchaseDate,
        assignDefaultDueDateIfMissing = (existingOb == null)
      )
    } else {
      obligation
    }

    if (deferExistingPrincipalCents > 0L) {
      val accId = normalizedOb.linkedAccountId?.takeIf { it.isNotBlank() }
        ?: throw AccountingValidationException("Selecciona la tarjeta de crédito donde ya estaba cargada la compra a diferir.")
      val acc = linkedAcc
        ?: throw AccountingValidationException("La tarjeta de crédito seleccionada no existe.")
      if (acc.type != "CREDIT") {
        throw AccountingValidationException("Solo se pueden diferir compras existentes en tarjetas de crédito (${acc.name}).")
      }
      val availableRevolving = max(0L, acc.balanceCents)
      if (deferExistingPrincipalCents > availableRevolving) {
        throw AccountingValidationException(
          "El capital a diferir (${deferExistingPrincipalCents.formatMxn()}) excede el saldo revolvente actual de ${acc.name} (${availableRevolving.formatMxn()})."
        )
      }
      updateAccount(acc.copy(balanceCents = acc.balanceCents - deferExistingPrincipalCents))
    }

    upsertObligation(normalizedOb)

    val totalInst = normalizedOb.totalInstallments ?: 0
    if (
      existingOb == null &&
      linkedAcc != null &&
      linkedAcc.type == "CREDIT" &&
      normalizedOb.type == "DEBT_INSTALLMENT" &&
      !normalizedOb.isCutoffNotice &&
      totalInst >= 2 &&
      normalizedOb.amountCents > 0L
    ) {
      val hasExistingTrace = getMovementsForObligation(normalizedOb.id)
        .any { FinancialEngine.isInstallmentPlanTraceMovement(it) }
      if (!hasExistingTrace) {
        val totalPlanCents = normalizedOb.amountCents * totalInst.toLong()
        val paidCount = max(0, normalizedOb.paidInstallments ?: 0).coerceAtMost(totalInst)
        val nextInstLabel = if (paidCount == 0) "1/$totalInst" else "$paidCount/$totalInst"
        val traceTitle = if (deferExistingPrincipalCents > 0L) {
          "Compra diferida a meses ($totalInst cuotas de ${normalizedOb.amountCents.formatMxn()}): ${normalizedOb.title}"
        } else {
          "Compra a meses ($nextInstLabel • ${normalizedOb.amountCents.formatMxn()}/mes): ${normalizedOb.title}"
        }
        val traceReceipt = if (deferExistingPrincipalCents > 0L) {
          "${FinancialEngine.MSI_PLAN_TRACE_RECEIPT_DEFERRED}|${normalizedOb.id}"
        } else {
          "${FinancialEngine.MSI_PLAN_TRACE_RECEIPT_NEW}|${normalizedOb.id}"
        }
        insertMovement(
          MovementEntity(
            id = FinancialEngine.uid(),
            date = normalizedPurchaseDate,
            type = "EXPENSE",
            amountCents = totalPlanCents,
            accountId = linkedAcc.id,
            toAccountId = null,
            title = traceTitle,
            category = normalizedOb.category.ifBlank { "Deudas / MSI" },
            obligationId = normalizedOb.id,
            receipt = traceReceipt
          )
        )
      }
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
    // Si fue abono parcial (< cuota de la obligación), nunca marcó periodo ni avanzó cuotas -> no revertir
    if (mov.amountCents < max(0L, ob.amountCents)) {
      return
    }
    val currentLastPaidKey = ob.lastPaidKey ?: return

    val linkedAcc = ob.linkedAccountId?.let { getAccountById(it) }
    val movDateKey = FinancialEngine.periodKey(ob, mov.date)
    val obForTargetCalc = ob.copy(lastPaidKey = null)
    val targetDueIso = FinancialEngine.targetDueDateForLoanPaymentIso(obForTargetCalc, mov.date, linkedAcc)
    val movTargetKey = FinancialEngine.periodKey(ob, targetDueIso)

    // Guardado estricto: solo limpiar/revertir si el lastPaidKey actual coincide con el periodo del movimiento borrado
    if (currentLastPaidKey != movDateKey && currentLastPaidKey != movTargetKey) {
      return
    }

    val remainingFullSamePeriod = getMovementsForObligation(ob.id).any { rem ->
      if (rem.id == mov.id || FinancialEngine.isInstallmentPlanTraceMovement(rem)) return@any false
      if (rem.amountCents < max(0L, ob.amountCents)) return@any false
      val remDateKey = FinancialEngine.periodKey(ob, rem.date)
      val remTargetKey = FinancialEngine.periodKey(
        ob,
        FinancialEngine.targetDueDateForLoanPaymentIso(obForTargetCalc, rem.date, linkedAcc)
      )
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
   * Ronda 6.2.3 — Pago atómico para cuentas de deuda no tarjeta (`LOAN` / `DEPARTMENTAL_CREDIT`).
   * 1a. Selecciona obligación activa vinculada (`!done && !isCutoffNotice && type != INCOME`)
   *     por próximo vencimiento más cercano y, en empate, monto exacto igual al pago.
   * 1b. Registra `CREDIT_PAYMENT` con `obligationId` (si existe).
   * 1c. Si `amountCents >= obligation.amountCents`, marca `lastPaidKey` con la clave del periodo de la
   *     fecha de vencimiento (no del día de pago) y avanza cuota si tiene plazo fijo configurado.
   */
  @Transaction
  suspend fun payNonCreditDebtTransaction(
    fromAccountId: String,
    toDebtAccountId: String,
    amountCents: Cents,
    paymentDateIso: String,
    category: String = "",
    allowOverdraft: Boolean = false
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
          ob.type != "INCOME"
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

    val cleanMov = MovementEntity(
      id = FinancialEngine.uid(),
      date = normalizedDate,
      type = "CREDIT_PAYMENT",
      amountCents = amountCents,
      accountId = fromAccountId,
      toAccountId = toDebtAccountId,
      title = "Abono a ${debtAcc.name}",
      category = catName,
      obligationId = targetOb?.id
    )
    addMovementTransaction(cleanMov, allowOverdraft = allowOverdraft)

    var markedCovered = false
    var coveredKey: String? = null
    if (targetOb != null && amountCents >= max(0L, targetOb.amountCents)) {
      val targetDueIso = FinancialEngine.targetDueDateForLoanPaymentIso(targetOb, normalizedDate, debtAcc)
      coveredKey = FinancialEngine.periodKey(targetOb, targetDueIso)
      val hasInstallmentTrack = targetOb.totalInstallments != null || targetOb.paidInstallments != null
      val nextPaid = if (hasInstallmentTrack) {
        val incremented = (targetOb.paidInstallments ?: 0) + 1
        targetOb.totalInstallments?.let { min(it, incremented) } ?: incremented
      } else {
        null
      }
      val isDone = (targetOb.frequency == "ONCE") ||
        (targetOb.totalInstallments != null && (nextPaid ?: 0) >= targetOb.totalInstallments)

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

  /**
   * Corrección v6.2.15 — Auto-reparación idempotente de obligaciones vinculadas a tarjetas `CREDIT` activas:
   * 1. MSI activas con `dayOfMonth != paymentDueDay` se corrigen al `paymentDueDay` (sin tocar montos/cuotas/fechas).
   * 2. Avisos legacy `"Corte de tarjeta..."` con `isCutoffNotice = false` se convierten en aviso informativo real
   *    (o se eliminan si ya existe uno válido `isCutoffNotice = true`, nunca borrando otros títulos).
   * 3. Garantiza exactamente 1 aviso de corte (`isCutoffNotice = true`, `dayOfMonth = cutoffDay`, `$0`) y
   *    1 recordatorio automático `"Pago tarjeta {nombre}"` (`totalInstallments = null`, `dayOfMonth = paymentDueDay`).
   * 4. Refresca el monto de `"Pago tarjeta {nombre}"` con `monthlyPayment` (> 0) o `computeCreditCardStatementSummary(...).paymentNoInterestCents`.
   */
  @Transaction
  suspend fun reconcileAndRepairCreditCardObligationsTransaction(
    referenceDateIso: String = FinancialEngine.todayISO(),
    defaultReminderDaysBefore: Int = 1,
    defaultReminderHour: Int = 9
  ): CreditCardObligationRepairResult {
    val creditCards = getAllAccountsList().filter {
      it.status == "ACTIVE" &&
        it.type == "CREDIT" &&
        it.cutoffDay != null && it.cutoffDay in 1..31 &&
        ((it.paymentDueDay != null && it.paymentDueDay in 1..31) ||
          (it.paymentDueDaysAfterCutoff != null && it.paymentDueDaysAfterCutoff in 1..31))
    }
    if (creditCards.isEmpty()) return CreditCardObligationRepairResult()

    var cardsProcessed = 0
    var msiDayRepairedCount = 0
    var cutoffConvertedCount = 0
    var cutoffDuplicateDeletedCount = 0
    var cutoffCreatedCount = 0
    var autoPaymentCreatedOrNormalizedCount = 0
    var autoPaymentAmountUpdatedCount = 0

    for (acc in creditCards) {
      val cutoffDay = acc.cutoffDay ?: continue
      val paymentDueDay = FinancialEngine.effectiveCardPaymentDueDay(acc, referenceDateIso) ?: continue
      cardsProcessed++
      var cardMsiRepaired = 0
      var cardCutoffConverted = 0
      var cardCutoffDupDeleted = 0
      var cardCutoffCreated = 0
      var cardAutoNormalized = 0
      var cardAmtUpdated = 0

      val initialObs = getObligationsForAccount(acc.id).filter { it.linkedAccountId == acc.id }
      val defaultCat = getCategoriesForAccount(acc.id).firstOrNull()?.name ?: "Deudas / MSI"

      // 1. MSI activas con dayOfMonth desfasado -> paymentDueDay
      for (ob in initialObs) {
        if (!ob.done && !ob.isCutoffNotice && ob.type == "DEBT_INSTALLMENT" && ob.totalInstallments != null) {
          if (ob.dayOfMonth != paymentDueDay) {
            upsertObligation(ob.copy(dayOfMonth = paymentDueDay))
            msiDayRepairedCount++
            cardMsiRepaired++
          }
        }
      }

      // 2. Avisos legacy mal marcados ("Corte de tarjeta..." con isCutoffNotice = false)
      val cutoffTitle = "Corte de tarjeta: ${acc.name}"
      val validCutoffs = initialObs.filter { !it.done && it.isCutoffNotice }
      val legacyCutoffs = initialObs.filter {
        !it.done &&
          it.totalInstallments == null &&
          !it.isCutoffNotice &&
          it.title.trim().startsWith("Corte de tarjeta", ignoreCase = true)
      }

      if (validCutoffs.isEmpty()) {
        val toConvert = legacyCutoffs.firstOrNull()
        if (toConvert != null) {
          val converted = toConvert.copy(
            title = cutoffTitle,
            type = "DEBT_INSTALLMENT",
            amountCents = 0L,
            frequency = "MONTHLY",
            dayOfMonth = cutoffDay,
            totalInstallments = null,
            paidInstallments = null,
            isCutoffNotice = true
          )
          upsertObligation(converted)
          cutoffConvertedCount++
          cardCutoffConverted++
          for (extraLegacy in legacyCutoffs.drop(1)) {
            deleteObligationById(extraLegacy.id)
            cutoffDuplicateDeletedCount++
            cardCutoffDupDeleted++
          }
        } else {
          val createdCutoff = ObligationEntity(
            id = FinancialEngine.uid(),
            title = cutoffTitle,
            type = "DEBT_INSTALLMENT",
            category = defaultCat,
            amountCents = 0L,
            frequency = "MONTHLY",
            dayOfMonth = cutoffDay,
            dueDate = acc.endDate,
            totalInstallments = null,
            paidInstallments = null,
            done = false,
            paymentRestriction = "CASH_DEBIT_ONLY",
            linkedAccountId = acc.id,
            lastPaidKey = null,
            reminderEnabled = true,
            reminderDaysBefore = defaultReminderDaysBefore.coerceIn(0, 14),
            reminderHour = defaultReminderHour.coerceIn(0, 23),
            isCutoffNotice = true
          )
          upsertObligation(createdCutoff)
          cutoffCreatedCount++
          cardCutoffCreated++
        }
      } else {
        // Garantizar que el aviso de corte existente tenga día/monto/campos consistentes y eliminar duplicados exactos de corte
        val primaryCutoff = validCutoffs.first()
        val normalizedCutoff = primaryCutoff.copy(
          title = cutoffTitle,
          type = "DEBT_INSTALLMENT",
          amountCents = 0L,
          frequency = "MONTHLY",
          dayOfMonth = cutoffDay,
          totalInstallments = null,
          paidInstallments = null,
          isCutoffNotice = true
        )
        if (normalizedCutoff != primaryCutoff) {
          upsertObligation(normalizedCutoff)
          cutoffConvertedCount++
          cardCutoffConverted++
        }
        for (extraValid in validCutoffs.drop(1)) {
          deleteObligationById(extraValid.id)
          cutoffDuplicateDeletedCount++
          cardCutoffDupDeleted++
        }
        for (legacyDup in legacyCutoffs) {
          deleteObligationById(legacyDup.id)
          cutoffDuplicateDeletedCount++
          cardCutoffDupDeleted++
        }
      }

      // 3 & 4. Garantizar singleton "Pago tarjeta {nombre}" y refrescar su monto
      val refreshedObs = getObligationsForAccount(acc.id).filter { it.linkedAccountId == acc.id }
      val expectedPayTitle = "Pago tarjeta ${acc.name}"
      val mp = acc.monthlyPayment
      val targetAmountCents = if (mp != null && mp > 0.0) {
        mp.toCents()
      } else {
        val cutoffIso = FinancialEngine.lastCutoffDate(cutoffDay, referenceDateIso).toString()
        val accountMovements = getMovementsForAccountSince(acc.id, cutoffIso)
        FinancialEngine.computeCreditCardStatementSummary(
          account = acc,
          movements = accountMovements,
          obligations = refreshedObs,
          referenceDateIso = referenceDateIso
        ).paymentNoInterestCents
      }

      val explicitAutoPaymentCandidates = refreshedObs.filter {
        !it.done &&
          !it.isCutoffNotice &&
          it.totalInstallments == null &&
          it.title.trim().startsWith("Pago tarjeta", ignoreCase = true)
      }
      val legacyAutoPaymentCandidate = if (explicitAutoPaymentCandidates.isEmpty()) {
        refreshedObs.firstOrNull {
          !it.done &&
            !it.isCutoffNotice &&
            it.totalInstallments == null &&
            it.type == "DEBT_INSTALLMENT" &&
            it.frequency == "MONTHLY" &&
            it.paymentRestriction == "CASH_DEBIT_ONLY" &&
            !it.title.trim().startsWith("Corte de tarjeta", ignoreCase = true)
        }
      } else {
        null
      }
      val primaryAuto = explicitAutoPaymentCandidates.firstOrNull {
        it.title.trim().equals(expectedPayTitle, ignoreCase = true)
      } ?: explicitAutoPaymentCandidates.firstOrNull()
        ?: legacyAutoPaymentCandidate

      if (primaryAuto == null) {
        val newAuto = ObligationEntity(
          id = FinancialEngine.uid(),
          title = expectedPayTitle,
          type = "DEBT_INSTALLMENT",
          category = defaultCat,
          amountCents = max(0L, targetAmountCents),
          frequency = "MONTHLY",
          dayOfMonth = paymentDueDay,
          dueDate = acc.endDate,
          totalInstallments = null,
          paidInstallments = null,
          done = false,
          paymentRestriction = "CASH_DEBIT_ONLY",
          linkedAccountId = acc.id,
          lastPaidKey = null,
          reminderEnabled = true,
          reminderDaysBefore = defaultReminderDaysBefore.coerceIn(0, 14),
          reminderHour = defaultReminderHour.coerceIn(0, 23),
          isCutoffNotice = false
        )
        upsertObligation(newAuto)
        autoPaymentCreatedOrNormalizedCount++
        cardAutoNormalized++
        if (targetAmountCents > 0L) {
          autoPaymentAmountUpdatedCount++
          cardAmtUpdated++
        }
      } else {
        val normalizedAuto = primaryAuto.copy(
          title = expectedPayTitle,
          type = "DEBT_INSTALLMENT",
          category = primaryAuto.category.ifBlank { defaultCat },
          amountCents = max(0L, targetAmountCents),
          frequency = "MONTHLY",
          dayOfMonth = paymentDueDay,
          totalInstallments = null,
          paidInstallments = null,
          isCutoffNotice = false
        )
        val structuralChanged = primaryAuto.copy(amountCents = normalizedAuto.amountCents) != normalizedAuto
        val amountChanged = primaryAuto.amountCents != normalizedAuto.amountCents
        if (structuralChanged || amountChanged) {
          upsertObligation(normalizedAuto)
          if (structuralChanged) {
            autoPaymentCreatedOrNormalizedCount++
            cardAutoNormalized++
          }
          if (amountChanged) {
            autoPaymentAmountUpdatedCount++
            cardAmtUpdated++
          }
        }
        for (extraAuto in explicitAutoPaymentCandidates) {
          if (extraAuto.id != primaryAuto.id) {
            deleteObligationById(extraAuto.id)
            cutoffDuplicateDeletedCount++
            cardCutoffDupDeleted++
          }
        }
      }

      val cardWrites = cardMsiRepaired + cardCutoffConverted + cardCutoffDupDeleted +
        cardCutoffCreated + cardAutoNormalized + cardAmtUpdated
      if (cardWrites > 0) {
        AppLogger.i(
          "CreditRepair",
          "cardId=${acc.id} msiDayRepaired=$cardMsiRepaired cutoffConv=$cardCutoffConverted cutoffDupDel=$cardCutoffDupDeleted cutoffCreated=$cardCutoffCreated autoNorm=$cardAutoNormalized amtRefreshed=$cardAmtUpdated"
        )
      }
    }

    return CreditCardObligationRepairResult(
      cardsProcessed = cardsProcessed,
      msiDayRepairedCount = msiDayRepairedCount,
      cutoffConvertedCount = cutoffConvertedCount,
      cutoffDuplicateDeletedCount = cutoffDuplicateDeletedCount,
      cutoffCreatedCount = cutoffCreatedCount,
      autoPaymentCreatedOrNormalizedCount = autoPaymentCreatedOrNormalizedCount,
      autoPaymentAmountUpdatedCount = autoPaymentAmountUpdatedCount
    )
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
