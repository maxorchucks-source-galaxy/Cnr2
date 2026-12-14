package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.AccountingValidationException
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.FinancialEngine
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.pow

/**
 * Auditoría Técnica Matemática y Contable.
 * Verifica al centavo exacto:
 * 4. Eliminación de doble conteo `EXPENSE` + `CREDIT_PAYMENT` en tarjetas `CREDIT` (manteniendo `LOAN`),
 *    `savingsRate` real, `freeCashflowRate` y `ScoreBreakdown`.
 * 5. Interés mensual nominal exacto (`apr / 12`) vs interés anual efectivo y proyección 14 días deduplicada.
 * 6. Atomicidad de `saveGoalWithInitialDepositTransaction` y migración Room v6 -> v9 sin pérdida de datos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CreditCardCutoffAndMathAuditTest {

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
  }

  @After
  fun tearDown() {
    db.close()
  }

  private fun buildCard(
    id: String = "tdc_audit",
    balanceCents: Long = 0L,
    limitCents: Long = 2_000_000L, // $20,000.00
    cutoffDay: Int? = 12,
    paymentDueDay: Int? = 4,
    apr: Double? = 60.0
  ) = AccountEntity(
    id = id,
    name = "TDC Audit",
    bankName = "BBVA",
    type = "CREDIT",
    balanceCents = balanceCents,
    creditLimitCents = limitCents,
    cutoffDay = cutoffDay,
    paymentDueDay = paymentDueDay,
    aprBps = apr?.let { (it * 100.0).toInt() },
    color = "#1d4ed8",
    status = "ACTIVE"
  )

  private fun buildDebit(
    id: String = "deb_audit",
    balanceCents: Long = 5_000_000L // $50,000.00
  ) = AccountEntity(
    id = id,
    name = "Nómina BBVA",
    bankName = "BBVA",
    type = "DEBIT",
    balanceCents = balanceCents,
    color = "#10b981",
    status = "ACTIVE"
  )

  private fun buildMsi(
    id: String = "msi_1",
    accountId: String = "tdc_audit",
    amountCents: Long = 100_000L, // $1,000.00
    totalInstallments: Int = 6,
    paidInstallments: Int = 0,
    dayOfMonth: Int = 4,
    dueDate: String? = "2026-12-04",
    lastPaidKey: String? = null
  ) = ObligationEntity(
    id = id,
    title = "Laptop 6 MSI",
    type = "DEBT_INSTALLMENT",
    category = "Deudas / MSI",
    amountCents = amountCents,
    frequency = "MONTHLY",
    dayOfMonth = dayOfMonth,
    dueDate = dueDate,
    totalInstallments = totalInstallments,
    paidInstallments = paidInstallments,
    linkedAccountId = accountId,
    lastPaidKey = lastPaidKey,
    done = paidInstallments >= totalInstallments,
    isCutoffNotice = false
  )

  // =========================================================================
  // ESCENARIO 4 — Sin doble conteo TDC + savingsRate real + Score sin castigo
  // =========================================================================
  @Test
  fun escenario4_noCreditCardDoubleCounting_andRealSavingsRate() {
    val todayIso = FinancialEngine.todayISO()
    val debit = buildDebit(balanceCents = 1_000_000L)
    val card = buildCard(balanceCents = 0L)
    val loan = AccountEntity(
      id = "loan_1",
      name = "Préstamo Auto",
      bankName = "BBVA",
      type = "LOAN",
      balanceCents = 10_000_000L,
      monthlyPaymentCents = 200_000L,
      aprBps = 1400,
      color = "#f59e0b",
      status = "ACTIVE"
    )

    val movs = listOf(
      MovementEntity(id = "m1", date = todayIso, type = "INCOME", amountCents = 2_000_000L, accountId = debit.id, title = "Nómina", category = "Sueldo"),
      MovementEntity(id = "m2", date = todayIso, type = "EXPENSE", amountCents = 500_000L, accountId = card.id, title = "Super TDC", category = "Alimentación"),
      MovementEntity(id = "m3", date = todayIso, type = "CREDIT_PAYMENT", amountCents = 500_000L, accountId = debit.id, toAccountId = card.id, title = "Pago tarjeta", category = "Deudas / MSI"),
      MovementEntity(id = "m4", date = todayIso, type = "SAVING", amountCents = 300_000L, accountId = debit.id, goalId = "g1", title = "Ahorro fondo", category = "Ahorro"),
      MovementEntity(id = "m5", date = todayIso, type = "CREDIT_PAYMENT", amountCents = 200_000L, accountId = debit.id, toAccountId = loan.id, title = "Abono préstamo", category = "Deudas / MSI")
    )

    val metrics = FinancialEngine.computeMetrics(
      accounts = listOf(debit, card, loan),
      movements = movs,
      obligations = emptyList(),
      budgets = emptyList(),
      goals = listOf(GoalEntity(id = "g1", name = "Fondo", targetCents = 1_000_000L, savedCents = 300_000L, deadline = "2027-12-31"))
    )

    // expM = $5,000 (EXPENSE TDC) + $2,000 (CREDIT_PAYMENT LOAN) = $7,000.00 (NO $12,000!)
    assertEquals(20_000.0, metrics.incM, 0.005)
    assertEquals(7_000.0, metrics.expM, 0.005)
    assertEquals(7_000.0, metrics.debtPaymentsM, 0.005) // $5,000 pago TDC + $2,000 abono LOAN
    assertEquals(3_000.0, metrics.savM, 0.005)
    assertEquals(65.0, metrics.savingsRate, 0.01) // (20,000 - 7,000) / 20,000 = 65%
    assertEquals(50.0, metrics.freeCashflowRate, 0.01) // (20,000 - 7,000 - 3,000) / 20,000 = 50%
    assertEquals(7_000.0, metrics.months6.last().exp, 0.005)
    assertEquals(20, metrics.scoreBreakdown.pillarSavings)

    // Verificar explícitamente que aportar a ahorro NO penaliza savingsRate ni el pilar de ahorro
    val mSav = FinancialEngine.computeMetrics(
      accounts = listOf(debit),
      movements = listOf(
        MovementEntity(id = "s1", date = todayIso, type = "INCOME", amountCents = 1_000_000L, accountId = debit.id, title = "Ingreso", category = "Sueldo"),
        MovementEntity(id = "s2", date = todayIso, type = "EXPENSE", amountCents = 500_000L, accountId = debit.id, title = "Gasto", category = "Alimentación"),
        MovementEntity(id = "s3", date = todayIso, type = "SAVING", amountCents = 300_000L, accountId = debit.id, goalId = "g1", title = "Aporte", category = "Ahorro")
      ),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList()
    )
    assertEquals(50.0, mSav.savingsRate, 0.01)
    assertEquals(20.0, mSav.freeCashflowRate, 0.01)
    assertEquals(20, mSav.scoreBreakdown.pillarSavings)
  }

  // =========================================================================
  // ESCENARIO 5 — Interés mensual exacto vs anual efectivo + Proyección 14d deduplicada
  // =========================================================================
  @Test
  fun escenario5_accurateInterestAndDeduplicated14DayProjection() {
    val today = FinancialEngine.todayLocalDate()
    val in5Days = today.plusDays(5)
    val in2Days = today.plusDays(2)
    val cutoffClosed = today.minusDays(5)

    val debit = buildDebit(balanceCents = 2_000_000L) // $20,000
    val card = buildCard(
      id = "tdc_int",
      balanceCents = 1_000_000L, // $10,000 revolvente facturado
      limitCents = 3_000_000L,
      cutoffDay = cutoffClosed.dayOfMonth,
      paymentDueDay = in5Days.dayOfMonth,
      apr = 60.0
    )
    val msi = buildMsi(
      id = "msi_proj",
      accountId = card.id,
      amountCents = 100_000L, // $1,000
      totalInstallments = 6,
      paidInstallments = 0,
      dayOfMonth = in5Days.dayOfMonth,
      dueDate = in5Days.toString()
    )
    val autoPay = ObligationEntity(
      id = "auto_proj",
      title = "Pago tarjeta TDC Audit",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 1_100_000L, // $11,000 (pago sin intereses)
      frequency = "MONTHLY",
      dayOfMonth = in5Days.dayOfMonth,
      totalInstallments = null,
      paidInstallments = null,
      linkedAccountId = card.id,
      done = false,
      isCutoffNotice = false
    )
    val cutoffNotice = ObligationEntity(
      id = "cut_proj",
      title = "Corte de tarjeta: TDC Audit",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 0L,
      frequency = "MONTHLY",
      dayOfMonth = in2Days.dayOfMonth,
      totalInstallments = null,
      paidInstallments = null,
      linkedAccountId = card.id,
      done = false,
      isCutoffNotice = true
    )

    val metrics = FinancialEngine.computeMetrics(
      accounts = listOf(debit, card),
      movements = emptyList(),
      obligations = listOf(msi, autoPay, cutoffNotice),
      budgets = emptyList(),
      goals = emptyList()
    )

    // Interés mensual exacto = $10,000 * (60% / 12) = $500.00 (NO $663.21!)
    assertEquals(500.0, metrics.interestMonthly, 0.01)
    assertEquals(500.0, metrics.effectiveInterestMonthly, 0.01)
    val expectedAnnualEffective = 10_000.0 * ((1.0 + 0.60 / 12.0).pow(12.0) - 1.0) // $7,958.563...
    assertEquals(expectedAnnualEffective, metrics.interestAnnualEffective, 0.02)

    // Proyección 14 días: la TDC se proyecta UNA SOLA VEZ por su paymentNoInterestCents ($11,000.00),
    // jamás duplicando autoPay + MSI ni sumando aviso de corte!
    assertEquals(11_000.0, metrics.upcomingExp, 0.01)
    assertEquals(9_000.0, metrics.projectedEOM, 0.01) // $20,000 - $11,000
  }

  // =========================================================================
  // ESCENARIO 6 — Atomicidad de saveGoalWithInitialDeposit + Migración Room v6 -> v7
  // =========================================================================
  @Test
  fun escenario6_atomicGoalDepositAndMigrationV6ToV7() = runTest {
    val dao = db.dao()
    val debit = buildDebit(id = "deb_goal", balanceCents = 100_000L) // $1,000.00
    dao.upsertAccount(debit)

    // 6a) Meta con aporte inicial $5,000 > saldo $1,000 -> debe fallar y revertir SIN dejar meta fantasma
    var failedInsufficient = false
    try {
      dao.saveGoalWithInitialDepositTransaction(
        goal = GoalEntity(id = "g_ghost", name = "Viaje", targetCents = 1_000_000L, savedCents = 500_000L, deadline = "2027-06-01"),
        sourceAccountId = debit.id,
        allowOverdraft = false
      )
    } catch (_: AccountingValidationException) {
      failedInsufficient = true
    }
    assertTrue("Debe rechazar aporte inicial por fondos insuficientes", failedInsufficient)
    assertEquals("No debe quedar ninguna meta fantasma tras rollback", 0, dao.getAllGoalsList().size)
    assertEquals(100_000L, dao.getAccountById(debit.id)!!.balanceCents)

    // 6b) Meta con aporte inicial $400 <= saldo $1,000 -> éxito atómico
    dao.saveGoalWithInitialDepositTransaction(
      goal = GoalEntity(id = "g_ok", name = "Fondo", targetCents = 1_000_000L, savedCents = 40_000L, deadline = "2027-06-01"),
      sourceAccountId = debit.id,
      allowOverdraft = false
    )
    assertEquals(40_000L, dao.getGoalById("g_ok")!!.savedCents)
    assertEquals(60_000L, dao.getAccountById(debit.id)!!.balanceCents)
    assertEquals(1, dao.getAllMovementsList().size)

    // 6c) Migración explícita Room v6 -> v7 preservando datos y habilitando credit_card_payment_receipts
    val migDbName = "audit_mig_v6_to_v7.db"
    context.deleteDatabase(migDbName)
    val dbFile = context.getDatabasePath(migDbName)
    dbFile.parentFile?.mkdirs()

    val legacy = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
    legacy.execSQL("CREATE TABLE IF NOT EXISTS accounts (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, bankName TEXT NOT NULL, type TEXT NOT NULL, balance INTEGER NOT NULL, totalOriginal INTEGER, monthlyPayment INTEGER, creditLimit INTEGER, cutoffDay INTEGER, paymentDueDay INTEGER, endDate TEXT, apr INTEGER, catAnual INTEGER, color TEXT NOT NULL, imageUrl TEXT, status TEXT NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS account_categories (id TEXT NOT NULL PRIMARY KEY, accountId TEXT NOT NULL, name TEXT NOT NULL, type TEXT NOT NULL, icon TEXT NOT NULL)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_account_categories_accountId ON account_categories (accountId)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS movements (id TEXT NOT NULL PRIMARY KEY, date TEXT NOT NULL, type TEXT NOT NULL, amount INTEGER NOT NULL, accountId TEXT NOT NULL, toAccountId TEXT, title TEXT NOT NULL, category TEXT NOT NULL, obligationId TEXT, goalId TEXT, receipt TEXT)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_movements_date ON movements (date)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_movements_accountId ON movements (accountId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_movements_toAccountId ON movements (toAccountId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_movements_type_date ON movements (type, date)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS obligations (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, type TEXT NOT NULL, category TEXT NOT NULL, amount INTEGER NOT NULL, frequency TEXT NOT NULL, dayOfMonth INTEGER, dayOfWeek INTEGER, dueDate TEXT, totalInstallments INTEGER, paidInstallments INTEGER, paymentRestriction TEXT NOT NULL, linkedAccountId TEXT, lastPaidKey TEXT, done INTEGER NOT NULL, reminderEnabled INTEGER NOT NULL, reminderDaysBefore INTEGER NOT NULL, reminderHour INTEGER NOT NULL, anchorMonth INTEGER, isCutoffNotice INTEGER NOT NULL)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_obligations_linkedAccountId ON obligations (linkedAccountId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_obligations_done ON obligations (done)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS budgets (category TEXT NOT NULL PRIMARY KEY, monthlyLimit INTEGER NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS goals (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, target INTEGER NOT NULL, saved INTEGER NOT NULL, deadline TEXT NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS wishlist (id TEXT NOT NULL PRIMARY KEY, type TEXT NOT NULL, title TEXT NOT NULL, store TEXT NOT NULL, preorderDate TEXT NOT NULL, releaseDate TEXT NOT NULL, currency TEXT NOT NULL, price INTEGER NOT NULL, url TEXT NOT NULL, notes TEXT NOT NULL, status TEXT NOT NULL, finalPaidAmountMxn INTEGER)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS notification_logs (id TEXT NOT NULL PRIMARY KEY, obligationId TEXT, title TEXT NOT NULL, body TEXT NOT NULL, kind TEXT NOT NULL, scheduledAt INTEGER NOT NULL, sentAt INTEGER, status TEXT NOT NULL, createdAt INTEGER NOT NULL)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_notification_logs_status ON notification_logs (status)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_notification_logs_obligationId ON notification_logs (obligationId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_notification_logs_scheduledAt ON notification_logs (scheduledAt)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS copilot_sessions (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, tokenMode TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_copilot_sessions_updatedAt ON copilot_sessions (updatedAt)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS copilot_messages (id TEXT NOT NULL PRIMARY KEY, sessionId TEXT NOT NULL, role TEXT NOT NULL, text TEXT NOT NULL, timestamp TEXT NOT NULL, hasImage INTEGER NOT NULL, imageCaption TEXT, estimatedTokens INTEGER NOT NULL, createdAt INTEGER NOT NULL)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_copilot_messages_sessionId ON copilot_messages (sessionId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_copilot_messages_createdAt ON copilot_messages (createdAt)")

    legacy.execSQL("INSERT INTO accounts VALUES ('deb_v6','Nómina','BBVA','DEBIT',500000,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,'#10b981',NULL,'ACTIVE')")
    legacy.execSQL("INSERT INTO accounts VALUES ('tdc_v6','Oro','BBVA','CREDIT',100000,NULL,NULL,1000000,12,4,NULL,5000,NULL,'#1d4ed8',NULL,'ACTIVE')")
    legacy.version = 6
    legacy.close()

    val migrated = Room.databaseBuilder(context, FlujoControlDatabase::class.java, migDbName)
      .addMigrations(
        FlujoControlDatabase.MIGRATION_6_7,
        FlujoControlDatabase.MIGRATION_7_8,
        FlujoControlDatabase.MIGRATION_8_9
      )
      .allowMainThreadQueries()
      .build()

    val migDao = migrated.dao()
    assertEquals(2, migDao.getAllAccountsList().size)
    val payRes = migDao.payNonCreditDebtTransaction(
      fromAccountId = "deb_v6",
      toDebtAccountId = "tdc_v6",
      amountCents = 100_000L,
      paymentDateIso = "2026-11-20"
    )
    assertEquals(0L, migDao.getAccountById("tdc_v6")!!.balanceCents)
    assertEquals(400_000L, migDao.getAccountById("deb_v6")!!.balanceCents)
    assertTrue(migDao.deleteMovementTransaction(payRes.movementId))
    assertEquals(100_000L, migDao.getAccountById("tdc_v6")!!.balanceCents)
    assertEquals(500_000L, migDao.getAccountById("deb_v6")!!.balanceCents)
    migrated.close()
    context.deleteDatabase(migDbName)
  }
}

