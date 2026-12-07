package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.AccountingValidationException
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.ObligationEntity
import com.example.domain.FinancialEngine
import com.example.ui.components.PayCardDialog
import java.io.File
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Ronda 6.2.2 — Pago de tarjeta estilo banco (aceptar cualquier monto > $0 y <= deuda total).
 *
 * Pruebas obligatorias:
 * 1. Revolvente $1,418.97 + MSI del ciclo $476.87, pago $1,900.00 -> aceptado; revolvente 0;
 *    cuotas del ciclo avanzadas; deuda total baja $1,900.00 exactos; $4.16 queda como abono parcial.
 * 2. Siguiente pago de $50.00 -> consume primero el abono parcial de $4.16 y aplica $38.03 del nuevo pago
 *    para completar $42.19, dejando $11.97 como abono parcial a la siguiente cuota.
 * 3. Pago > deuda total -> rechazado con "El pago supera tu deuda total de $X" en DAO y en PayCardDialog sin cerrarlo.
 * 4. Pago de $300.00 cuando revolvente = $100.00 y siguiente cuota MSI = $476.87 -> aceptado;
 *    revolvente = $0.00; $200.00 registrados como abono parcial a esa cuota.
 * 5. Reversión al eliminar cualquiera de los pagos anteriores -> restaura saldo líquido, revolvente,
 *    cuotas MSI y abonos parciales al centavo exacto (ΔnetWorth == 0).
 * 6. Pago adelantado el día 20 cubriendo vencimiento del día 4 (M-2026-12) y migración Room 7 -> 8 (8.json > 10KB + identityHash).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhaseRonda622BankPaymentTest {

  @get:Rule
  val composeRule = createComposeRule()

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

  private fun buildLiquid(id: String = "deb_1", balanceCents: Long = 10_000_00L) = AccountEntity(
    id = id,
    name = "BBVA Débito",
    bankName = "BBVA",
    type = "DEBIT",
    balanceCents = balanceCents,
    color = "#10b981",
    status = "ACTIVE"
  )

  private fun buildCard(
    id: String = "tdc_bank",
    balanceCents: Long,
    limitCents: Long = 2_000_000L,
    cutoffDay: Int = 15,
    paymentDueDay: Int = 25
  ) = AccountEntity(
    id = id,
    name = "Nu Morada",
    bankName = "Nu",
    type = "CREDIT",
    balanceCents = balanceCents,
    creditLimitCents = limitCents,
    cutoffDay = cutoffDay,
    paymentDueDay = paymentDueDay,
    aprBps = 4500,
    color = "#820ad1",
    status = "ACTIVE"
  )

  private fun netWorthCents(): Long {
    val accs = kotlinx.coroutines.runBlocking { db.dao().getAllAccountsList() }
    val obs = kotlinx.coroutines.runBlocking { db.dao().getAllObligationsList() }
    val partialsByAcc = kotlinx.coroutines.runBlocking { db.dao().getAllCreditCardPaymentReceiptsList() }
      .filter { it.partialMsiRemainingCents > 0L }
      .groupBy { it.creditAccountId }
      .mapValues { (_, list) -> list.sumOf { it.partialMsiRemainingCents } }
    val liq = accs.filter { !it.isDebtType }.sumOf { it.balanceCents }
    val debt = accs.filter { it.isDebtType }.sumOf { acc ->
      FinancialEngine.creditOccupiedCents(acc, obs, partialsByAcc[acc.id] ?: 0L)
    }
    return liq - debt
  }

  @Test
  fun case1_revolventePlusCycleMsi_overpay1900Creates416Partial_andTotalDebtDropsExact1900() = runTest {
    val dao = db.dao()
    val debit = buildLiquid(balanceCents = 5_000_000L) // $50,000.00
    val card = buildCard(balanceCents = 141_897L) // $1,418.97
    val msiCycle = ObligationEntity(
      id = "msi_cycle",
      title = "Laptop MSI",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 47_687L, // $476.87/mes x 6 = $2,861.22
      frequency = "MONTHLY",
      dayOfMonth = 25,
      dueDate = "2026-11-25",
      totalInstallments = 6,
      paidInstallments = 0,
      linkedAccountId = card.id,
      done = false
    )
    dao.upsertAccount(debit)
    dao.upsertAccount(card)
    dao.upsertObligation(msiCycle)

    val initialSummary = FinancialEngine.computeCreditCardStatementSummary(
      account = card,
      movements = emptyList(),
      obligations = listOf(msiCycle),
      referenceDateIso = "2026-11-20"
    )
    assertEquals(189_584L, initialSummary.paymentNoInterestCents) // $1,418.97 + $476.87 = $1,895.84
    assertEquals(428_019L, initialSummary.totalDebtCents) // $1,418.97 + $2,861.22 = $4,280.19
    val initialNetWorth = netWorthCents()

    // Pago $1,900.00 -> excede en $4.16 al corte ($1,895.84)
    val res = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = card.id,
      amountCents = 190_000L,
      paymentDateIso = "2026-11-20"
    )

    assertEquals(190_000L, res.amountCents)
    assertEquals(141_897L, res.revolvingReducedCents)
    assertEquals(1, res.advancedMsiCount)
    assertEquals(47_687L, res.msiAdvancedCents)
    assertEquals(416L, res.partialAppliedCents) // $4.16 exactos
    assertEquals(msiCycle.id, res.partialObligationId)

    val cardAfter = dao.getAccountById(card.id)!!
    val obAfter = dao.getObligationById(msiCycle.id)!!
    val receiptAfter = dao.getCreditCardPaymentReceiptByMovementId(res.movementId)!!
    assertEquals(0L, cardAfter.balanceCents)
    assertEquals(1, obAfter.paidInstallments)
    assertEquals(416L, receiptAfter.partialMsiAppliedCents)
    assertEquals(416L, receiptAfter.partialMsiRemainingCents)
    assertEquals(2, receiptAfter.partialMsiInstallmentNumber)

    val afterSummary = FinancialEngine.computeCreditCardStatementSummary(
      account = cardAfter,
      movements = dao.getMovementsForAccount(card.id),
      obligations = listOf(obAfter),
      referenceDateIso = "2026-11-20",
      unconsumedPartialMsiCents = receiptAfter.partialMsiRemainingCents,
      partialByObligationId = mapOf(msiCycle.id to receiptAfter.partialMsiRemainingCents)
    )
    assertEquals(0L, afterSummary.paymentNoInterestCents)
    // Deuda total baja exactamente $1,900.00 (428_019 - 190_000 = 238_019)
    assertEquals(428_019L - 190_000L, afterSummary.totalDebtCents)
    assertEquals("ΔnetWorth == 0", initialNetWorth, netWorthCents())
  }

  @Test
  fun case2_nextPayment50_consumes416PartialPlus3803For4219_andLeaves1197Partial() = runTest {
    val dao = db.dao()
    val debit = buildLiquid(balanceCents = 5_000_000L)
    val card = buildCard(balanceCents = 141_897L)
    // MSI del ciclo actual (1 cuota única de $476.87) y siguiente MSI futura de $42.19
    val msiCycleDone = ObligationEntity(
      id = "msi_cycle_one",
      title = "Compra ciclo 1",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 47_687L,
      frequency = "MONTHLY",
      dayOfMonth = 25,
      dueDate = "2026-11-25",
      totalInstallments = 1,
      paidInstallments = 0,
      linkedAccountId = card.id,
      done = false
    )
    val msiNext = ObligationEntity(
      id = "msi_next_4219",
      title = "Suscripción 4 MSI",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 4_219L, // $42.19/mes x 4 = $168.76
      frequency = "MONTHLY",
      dayOfMonth = 25,
      dueDate = "2026-12-25",
      totalInstallments = 4,
      paidInstallments = 0,
      linkedAccountId = card.id,
      done = false
    )
    dao.upsertAccount(debit)
    dao.upsertAccount(card)
    dao.upsertObligations(listOf(msiCycleDone, msiNext))

    val initialNetWorth = netWorthCents()

    // P1: $1,900.00 -> cubre $1,418.97 rev + $476.87 (1/1 done) y deja $4.16 (416c) como abono parcial a msiNext ($42.19)
    val p1 = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = card.id,
      amountCents = 190_000L,
      paymentDateIso = "2026-11-20"
    )
    assertEquals(416L, p1.partialAppliedCents)
    assertEquals(msiNext.id, p1.partialObligationId)

    // P2: $50.00 -> consume $4.16 previos + $38.03 nuevos = $42.19 (avanza cuota 1/4) y deja $11.97 parcial hacia cuota 2/4
    val p2 = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = card.id,
      amountCents = 5_000L,
      paymentDateIso = "2026-11-22"
    )

    assertEquals(5_000L, p2.amountCents)
    assertEquals(416L, p2.partialConsumedCents) // consumió $4.16 de P1
    assertEquals(1, p2.advancedMsiCount)
    assertEquals(4_219L, p2.msiAdvancedCents) // completó $42.19 ($4.16 + $38.03)
    assertEquals(0L, p2.revolvingReducedCents)
    assertEquals(1_197L, p2.partialAppliedCents) // $50.00 - $38.03 = $11.97

    val r1After = dao.getCreditCardPaymentReceiptByMovementId(p1.movementId)!!
    val r2After = dao.getCreditCardPaymentReceiptByMovementId(p2.movementId)!!
    assertEquals(0L, r1After.partialMsiRemainingCents)
    assertEquals(1_197L, r2After.partialMsiRemainingCents)
    assertEquals(2, r2After.partialMsiInstallmentNumber)
    assertEquals(1, dao.getObligationById(msiNext.id)!!.paidInstallments)
    assertEquals("ΔnetWorth == 0 tras consumir parcial", initialNetWorth, netWorthCents())
  }

  @Test
  fun case3_paymentOverTotalDebt_isRejectedInDaoAndPayCardDialogStaysOpenWithError() = runTest {
    val dao = db.dao()
    val debit = buildLiquid(balanceCents = 5_000_000L)
    val card = buildCard(balanceCents = 100_000L) // $1,000.00 rev
    val msi = ObligationEntity(
      id = "msi_total_check",
      title = "Compra MSI",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 50_000L, // $500 x 3 = $1,500.00 -> deuda total = $2,500.00
      frequency = "MONTHLY",
      dayOfMonth = 25,
      dueDate = "2026-11-25",
      totalInstallments = 3,
      paidInstallments = 0,
      linkedAccountId = card.id,
      done = false
    )
    dao.upsertAccount(debit)
    dao.upsertAccount(card)
    dao.upsertObligation(msi)

    // P1: pago de $10.00? primero validar rechazo sobre deuda total neta ($2,500.00)
    var thrownMsg: String? = null
    try {
      dao.payCreditCardTransaction(
        fromAccountId = debit.id,
        creditAccountId = card.id,
        amountCents = 250_001L, // $2,500.01 (> $2,500.00)
        paymentDateIso = "2026-11-20"
      )
    } catch (e: AccountingValidationException) {
      thrownMsg = e.message
    }
    assertNotNull("Debe rechazar pago > deuda total", thrownMsg)
    assertTrue(
      "Mensaje debe indicar 'El pago supera tu deuda total de', actual=$thrownMsg",
      thrownMsg!!.contains("El pago supera tu deuda total de")
    )
    assertEquals(5_000_000L, dao.getAccountById(debit.id)!!.balanceCents)
    assertEquals(0, dao.getAllMovementsList().size)

    // UI Compose: PayCardDialog muestra Pago para no generar intereses, Pago mínimo y Deuda total,
    // y si el usuario ingresa > deuda total NO cierra el diálogo ni ejecuta onPay
    var dismissed = false
    var payCalled = false
    composeRule.setContent {
      MaterialTheme {
        PayCardDialog(
          debtAccount = card,
          liquidAccounts = listOf(debit),
          obligations = listOf(msi),
          movements = emptyList(),
          onDismiss = { dismissed = true },
          onPay = { _, _, _, _, _ -> payCalled = true }
        )
      }
    }

    composeRule.onNodeWithText("Pago para no generar intereses:", substring = true)
      .performScrollTo()
      .assertIsDisplayed()
    composeRule.onNodeWithText("Pago mínimo: $530.00 • Deuda total:", substring = true)
      .performScrollTo()
      .assertIsDisplayed()

    composeRule.onNodeWithTag("pay_card_amount_input")
      .performScrollTo()
      .performTextReplacement("3000.00")
    composeRule.onNodeWithTag("pay_card_error_text", useUnmergedTree = true)
      .performScrollTo()
      .assertIsDisplayed()
    composeRule.onNodeWithTag("pay_card_confirm_button").performClick()

    assertFalse("PayCardDialog NO debe cerrarse cuando supera deuda total", dismissed)
    assertFalse("No debe invocar onPay cuando supera deuda total", payCalled)
  }

  @Test
  fun case4_pay300_on100RevolvingAnd47687Msi_clearsRevolvingAndRecords200Partial() = runTest {
    val dao = db.dao()
    val debit = buildLiquid(balanceCents = 5_000_000L)
    val card = buildCard(balanceCents = 10_000L) // $100.00 revolvente
    val msi = ObligationEntity(
      id = "msi_476",
      title = "TV MSI",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 47_687L, // $476.87/mes x 3
      frequency = "MONTHLY",
      dayOfMonth = 25,
      dueDate = "2026-11-25",
      totalInstallments = 3,
      paidInstallments = 0,
      linkedAccountId = card.id,
      done = false
    )
    dao.upsertAccount(debit)
    dao.upsertAccount(card)
    dao.upsertObligation(msi)

    val initialNetWorth = netWorthCents()

    val res = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = card.id,
      amountCents = 30_000L, // $300.00
      paymentDateIso = "2026-11-20"
    )

    assertEquals(10_000L, res.revolvingReducedCents)
    assertEquals(0, res.advancedMsiCount)
    assertEquals(20_000L, res.partialAppliedCents) // $200.00 a abono parcial de cuota 1/3
    assertEquals(0L, dao.getAccountById(card.id)!!.balanceCents)
    assertEquals(0, dao.getObligationById(msi.id)!!.paidInstallments)

    val receipt = dao.getCreditCardPaymentReceiptByMovementId(res.movementId)!!
    assertEquals(20_000L, receipt.partialMsiAppliedCents)
    assertEquals(20_000L, receipt.partialMsiRemainingCents)
    assertEquals(1, receipt.partialMsiInstallmentNumber)
    assertEquals(initialNetWorth, netWorthCents())

    // Restante para completar "Sin intereses" ahora debe ser $476.87 - $200.00 = $276.87
    val summaryAfter = FinancialEngine.computeCreditCardStatementSummary(
      account = dao.getAccountById(card.id)!!,
      movements = emptyList(),
      obligations = listOf(dao.getObligationById(msi.id)!!),
      referenceDateIso = "2026-11-20",
      unconsumedPartialMsiCents = receipt.partialMsiRemainingCents,
      partialByObligationId = mapOf(msi.id to receipt.partialMsiRemainingCents)
    )
    assertEquals(27_687L, summaryAfter.paymentNoInterestCents)
  }

  @Test
  fun case5_exactRollback_restoresLiquidRevolvingMsiAndPartialReceiptsToZeroDiff() = runTest {
    val dao = db.dao()
    val debit = buildLiquid(balanceCents = 5_000_000L)
    val card = buildCard(balanceCents = 141_897L)
    val msiCycle = ObligationEntity(
      id = "msi_c",
      title = "Ciclo MSI",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 47_687L,
      frequency = "MONTHLY",
      dayOfMonth = 25,
      dueDate = "2026-11-25",
      totalInstallments = 1,
      paidInstallments = 0,
      linkedAccountId = card.id,
      done = false
    )
    val msiFuture = ObligationEntity(
      id = "msi_f",
      title = "Futura $42.19",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 4_219L,
      frequency = "MONTHLY",
      dayOfMonth = 25,
      dueDate = "2026-12-25",
      totalInstallments = 4,
      paidInstallments = 0,
      linkedAccountId = card.id,
      done = false
    )
    dao.upsertAccount(debit)
    dao.upsertAccount(card)
    dao.upsertObligations(listOf(msiCycle, msiFuture))

    val nwInitial = netWorthCents()

    val p1 = dao.payCreditCardTransaction(debit.id, card.id, 190_000L, "2026-11-20")
    val p2 = dao.payCreditCardTransaction(debit.id, card.id, 5_000L, "2026-11-22")

    // Eliminar P2 ($50.00): restaura P1.partialMsiRemainingCents = 416c, msiFuture = 0/4, líquido +$50
    assertTrue(dao.deleteMovementTransaction(p2.movementId))
    assertNull(dao.getCreditCardPaymentReceiptByMovementId(p2.movementId))
    assertEquals(5_000_000L - 190_000L, dao.getAccountById(debit.id)!!.balanceCents)
    assertEquals(0L, dao.getAccountById(card.id)!!.balanceCents)
    assertEquals(0, dao.getObligationById(msiFuture.id)!!.paidInstallments)
    assertNull(dao.getObligationById(msiFuture.id)!!.lastPaidKey)
    assertEquals(416L, dao.getCreditCardPaymentReceiptByMovementId(p1.movementId)!!.partialMsiRemainingCents)
    assertEquals(nwInitial, netWorthCents())

    // Eliminar P1 ($1,900.00): restaura todo al estado inicial exacto
    assertTrue(dao.deleteMovementTransaction(p1.movementId))
    assertNull(dao.getCreditCardPaymentReceiptByMovementId(p1.movementId))
    assertEquals(5_000_000L, dao.getAccountById(debit.id)!!.balanceCents)
    assertEquals(141_897L, dao.getAccountById(card.id)!!.balanceCents)
    assertEquals(0, dao.getObligationById(msiCycle.id)!!.paidInstallments)
    assertFalse(dao.getObligationById(msiCycle.id)!!.done)
    assertNull(dao.getObligationById(msiCycle.id)!!.lastPaidKey)
    assertEquals(0, dao.getPendingPartialReceiptsForAccount(card.id).size)
    assertEquals(nwInitial, netWorthCents())
  }

  @Test
  fun case6_earlyPaymentOn20thCoversDec4DueDate_andMigration7to8AndSchema8Json() = runTest {
    val dao = db.dao()
    val debit = buildLiquid(balanceCents = 5_000_000L)
    val card = buildCard(balanceCents = 100_000L, cutoffDay = 12, paymentDueDay = 4)
    val msi = ObligationEntity(
      id = "msi_dec4",
      title = "Compra MSI",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 50_000L,
      frequency = "MONTHLY",
      dayOfMonth = 4,
      dueDate = "2026-12-04",
      totalInstallments = 6,
      paidInstallments = 0,
      linkedAccountId = card.id,
      done = false
    )
    dao.upsertAccount(debit)
    dao.upsertAccount(card)
    dao.upsertObligation(msi)

    // Pago adelantado el 20-nov para vencimiento 04-dic
    val early = dao.payCreditCardTransaction(debit.id, card.id, 150_000L, "2026-11-20")
    assertEquals("M-2026-12", early.coveredPeriodKey)
    val obDec = dao.getObligationById(msi.id)!!
    assertEquals("M-2026-12", obDec.lastPaidKey)
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(obDec, "2026-11-20", card))
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(obDec, "2026-12-04", card))
    assertFalse(FinancialEngine.isObligationPaidThisPeriod(obDec, "2027-01-04", card))

    // Verificar migración Room 7 -> 8 sobre base v7 real
    val migDbName = "test_mig_v7_to_v8_${System.currentTimeMillis()}"
    context.deleteDatabase(migDbName)
    val dbFile = context.getDatabasePath(migDbName)
    dbFile.parentFile?.mkdirs()

    val legacy = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
    legacy.execSQL("CREATE TABLE IF NOT EXISTS accounts (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, bankName TEXT NOT NULL, type TEXT NOT NULL, balance INTEGER NOT NULL, totalOriginal INTEGER, monthlyPayment INTEGER, creditLimit INTEGER, cutoffDay INTEGER, paymentDueDay INTEGER, endDate TEXT, apr INTEGER, catAnual INTEGER, color TEXT NOT NULL, imageUrl TEXT, status TEXT NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS account_categories (id TEXT NOT NULL PRIMARY KEY, accountId TEXT NOT NULL, name TEXT NOT NULL, type TEXT NOT NULL, icon TEXT NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS movements (id TEXT NOT NULL PRIMARY KEY, date TEXT NOT NULL, type TEXT NOT NULL, amount INTEGER NOT NULL, accountId TEXT NOT NULL, toAccountId TEXT, title TEXT NOT NULL, category TEXT NOT NULL, obligationId TEXT, goalId TEXT, receipt TEXT)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS obligations (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, type TEXT NOT NULL, category TEXT NOT NULL, amount INTEGER NOT NULL, frequency TEXT NOT NULL, dayOfMonth INTEGER, dayOfWeek INTEGER, dueDate TEXT, totalInstallments INTEGER, paidInstallments INTEGER, paymentRestriction TEXT NOT NULL, linkedAccountId TEXT, lastPaidKey TEXT, done INTEGER NOT NULL, reminderEnabled INTEGER NOT NULL, reminderDaysBefore INTEGER NOT NULL, reminderHour INTEGER NOT NULL, anchorMonth INTEGER, isCutoffNotice INTEGER NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS budgets (category TEXT NOT NULL PRIMARY KEY, monthlyLimit INTEGER NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS goals (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, target INTEGER NOT NULL, saved INTEGER NOT NULL, deadline TEXT NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS wishlist (id TEXT NOT NULL PRIMARY KEY, type TEXT NOT NULL, title TEXT NOT NULL, store TEXT NOT NULL, preorderDate TEXT NOT NULL, releaseDate TEXT NOT NULL, currency TEXT NOT NULL, price INTEGER NOT NULL, url TEXT NOT NULL, notes TEXT NOT NULL, status TEXT NOT NULL, finalPaidAmountMxn INTEGER)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS notification_logs (id TEXT NOT NULL PRIMARY KEY, obligationId TEXT, title TEXT NOT NULL, body TEXT NOT NULL, kind TEXT NOT NULL, scheduledAt INTEGER NOT NULL, sentAt INTEGER, status TEXT NOT NULL, createdAt INTEGER NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS copilot_sessions (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, tokenMode TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS copilot_messages (id TEXT NOT NULL PRIMARY KEY, sessionId TEXT NOT NULL, role TEXT NOT NULL, text TEXT NOT NULL, timestamp TEXT NOT NULL, hasImage INTEGER NOT NULL, imageCaption TEXT, estimatedTokens INTEGER NOT NULL, createdAt INTEGER NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS credit_card_payment_receipts (movementId TEXT NOT NULL PRIMARY KEY, creditAccountId TEXT NOT NULL, revolvingReducedCents INTEGER NOT NULL, msiAdvancedCents INTEGER NOT NULL, obligationSnapshotsJson TEXT NOT NULL, createdAt INTEGER NOT NULL)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_movements_date ON movements (date)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_movements_accountId ON movements (accountId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_movements_toAccountId ON movements (toAccountId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_movements_type_date ON movements (type, date)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_obligations_linkedAccountId ON obligations (linkedAccountId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_obligations_done ON obligations (done)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_account_categories_accountId ON account_categories (accountId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_notification_logs_status ON notification_logs (status)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_notification_logs_obligationId ON notification_logs (obligationId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_notification_logs_scheduledAt ON notification_logs (scheduledAt)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_copilot_sessions_updatedAt ON copilot_sessions (updatedAt)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_copilot_messages_sessionId ON copilot_messages (sessionId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_copilot_messages_createdAt ON copilot_messages (createdAt)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_credit_card_payment_receipts_creditAccountId ON credit_card_payment_receipts (creditAccountId)")
    legacy.execSQL("INSERT INTO accounts VALUES ('deb_v7','Nómina','BBVA','DEBIT',500000,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,'#10b981',NULL,'ACTIVE')")
    legacy.execSQL("INSERT INTO accounts VALUES ('tdc_v7','Oro','BBVA','CREDIT',100000,NULL,NULL,1000000,12,4,NULL,5000,NULL,'#1d4ed8',NULL,'ACTIVE')")
    legacy.execSQL("INSERT INTO credit_card_payment_receipts VALUES ('mov_old','tdc_v7',50000,0,'[]',1700000000)")
    legacy.version = 7
    legacy.close()

    val migratedDb = Room.databaseBuilder(context, FlujoControlDatabase::class.java, migDbName)
      .addMigrations(FlujoControlDatabase.MIGRATION_7_8)
      .allowMainThreadQueries()
      .build()
    val migDao = migratedDb.dao()
    val oldReceipt = migDao.getCreditCardPaymentReceiptByMovementId("mov_old")!!
    assertEquals(0L, oldReceipt.partialMsiAppliedCents)
    assertEquals(0L, oldReceipt.partialMsiRemainingCents)
    assertNull(oldReceipt.partialMsiObligationId)
    assertEquals("[]", oldReceipt.consumedPartialsJson)

    migratedDb.close()
    context.deleteDatabase(migDbName)

    // Verificar versión >= 6.2.2 (v12+) y existencia de 8.json (> 10 KB, identityHash válido)
    assertTrue("VERSION_CODE debe ser >= 12", BuildConfig.VERSION_CODE >= 12)
    assertTrue(
      "VERSION_NAME debe iniciar en 6.2.x y ser >= 6.2.2 (actual=${BuildConfig.VERSION_NAME})",
      BuildConfig.VERSION_NAME.startsWith("6.2.") && BuildConfig.VERSION_NAME >= "6.2.2"
    )
    val schema8 = File("schemas/com.example.data.local.FlujoControlDatabase/8.json")
      .takeIf { it.exists() }
      ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/8.json")
    assertTrue("8.json debe existir", schema8.exists())
    assertTrue("8.json debe pesar > 10 KB (actual=${schema8.length()})", schema8.length() > 10_240L)
    val schemaJson = JSONObject(schema8.readText())
    val dbObj = schemaJson.getJSONObject("database")
    assertEquals(8, dbObj.getInt("version"))
    assertTrue("identityHash no debe estar vacío", dbObj.getString("identityHash").isNotBlank())
  }
}
