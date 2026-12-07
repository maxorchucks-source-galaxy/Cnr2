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
 * Auditoría Técnica Matemática, Contable y Bancaria (Bloques 1, 2 y 3).
 * Verifica al centavo exacto:
 * 1. Frontera estricta de corte y separación de saldo facturado vs compras post-corte.
 * 2. Cierre del agujero de 18 días en ciclos MSI cuando `paymentDueDay < cutoffDay` + exclusión de MSI futuros.
 * 3. `payCreditCardTransaction` sin evaporación de centavos (`ΔnetWorth == 0`), pago puntual/adelantado,
 *    liquidación total explícita y reversión exacta al centavo en `deleteMovementTransaction`.
 * 4. Eliminación de doble conteo `EXPENSE` + `CREDIT_PAYMENT` en tarjetas `CREDIT` (manteniendo `LOAN`),
 *    `savingsRate` real, `freeCashflowRate` y `ScoreBreakdown`.
 * 5. Interés mensual nominal exacto (`apr / 12`) vs interés anual efectivo y proyección 14 días deduplicada.
 * 6. Atomicidad de `saveGoalWithInitialDepositTransaction` y migración Room v6 -> v7 sin pérdida de datos.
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
  // ESCENARIO 1 — Frontera de corte y separación Facturado vs Post-Corte
  // =========================================================================
  @Test
  fun escenario1_cutoffBoundaryAndStatementSeparation_exactToCent() {
    val cardOnCutoff = buildCard(balanceCents = 250_000L, limitCents = 2_000_000L, cutoffDay = 12, paymentDueDay = 4)
    val movs = listOf(
      MovementEntity(
        id = "m_pre",
        date = "2026-11-10",
        type = "EXPENSE",
        amountCents = 200_000L, // $2,000.00 pre-corte
        accountId = cardOnCutoff.id,
        title = "Súper pre-corte",
        category = "Alimentación"
      ),
      MovementEntity(
        id = "m_day12",
        date = "2026-11-12",
        type = "EXPENSE",
        amountCents = 50_000L, // $500.00 el mero día de corte (pertenece a ESTE corte!)
        accountId = cardOnCutoff.id,
        title = "Compra día de corte",
        category = "Compras"
      ),
      MovementEntity(
        id = "m_post",
        date = "2026-11-15",
        type = "EXPENSE",
        amountCents = 300_000L, // $3,000.00 post-corte (próximo mes)
        accountId = cardOnCutoff.id,
        title = "Compra post-corte",
        category = "Compras"
      )
    )
    val msi = buildMsi(amountCents = 100_000L, totalInstallments = 6, paidInstallments = 0, dueDate = "2026-12-04")

    // El mero día de corte (12-nov): compra del 12-nov NO es post-corte -> pertenece al corte actual
    val cutoffSummary = FinancialEngine.computeCreditCardStatementSummary(
      account = cardOnCutoff,
      movements = movs,
      obligations = listOf(msi),
      referenceDateIso = "2026-11-12"
    )
    assertEquals(0L, cutoffSummary.purchasesSinceCutoffCents)
    assertEquals(250_000L, cutoffSummary.billedRevolvingCents)
    assertEquals(100_000L, cutoffSummary.msiPeriodChargeCents)
    assertEquals(350_000L, cutoffSummary.paymentNoInterestCents)

    // El 18-nov (después del corte del 12-nov y con la compra del 15-nov acumulada en balanceCents = $5,500)
    val cardAfterCutoff = cardOnCutoff.copy(balanceCents = 550_000L)
    val postSummary = FinancialEngine.computeCreditCardStatementSummary(
      account = cardAfterCutoff,
      movements = movs,
      obligations = listOf(msi),
      referenceDateIso = "2026-11-18"
    )

    assertEquals(550_000L, postSummary.revolvingTotalCents)
    assertEquals(300_000L, postSummary.purchasesSinceCutoffCents)
    assertEquals(250_000L, postSummary.billedRevolvingCents)
    assertEquals(100_000L, postSummary.msiPeriodChargeCents)
    assertEquals(350_000L, postSummary.paymentNoInterestCents) // $2,500 + $1,000 (JAMÁS suma los $3,000 post-corte)
    assertEquals(107_500L, postSummary.minimumPaymentCents) // $1,000 + 3% de $2,500 ($75) = $1,075.00
    assertEquals(600_000L, postSummary.msiRemainingPrincipalCents)
    assertEquals(1_150_000L, postSummary.totalDebtCents) // $5,500 + $6,000
    assertEquals(850_000L, postSummary.availableCreditCents) // $20,000 - $11,500
    assertEquals("2026-11-12", postSummary.lastCutoffDateIso)
    assertEquals("2026-12-12", postSummary.nextCutoffDateIso)
    assertEquals("2026-12-04", postSummary.currentPaymentDueDateIso)
    assertEquals("M-2026-12", postSummary.statementCycleKey)
  }

  // =========================================================================
  // ESCENARIO 2 — Cierre del agujero de 18 días (paymentDueDay < cutoffDay)
  // =========================================================================
  @Test
  fun escenario2_msiCycleRolloverAcrossCutoff_no18DayBlindSpotAndExcludesFutureMsi() = runTest {
    val dao = db.dao()
    val debit = buildDebit(balanceCents = 5_000_000L)
    val card = buildCard(balanceCents = 0L, limitCents = 2_000_000L, cutoffDay = 12, paymentDueDay = 4)
    val msi = buildMsi(
      id = "msi_cycle",
      accountId = card.id,
      amountCents = 100_000L,
      totalInstallments = 6,
      paidInstallments = 0,
      dayOfMonth = 4,
      dueDate = "2026-11-04"
    )
    // MSI registrado después del corte del 12-nov cuyo primer cobro cae hasta enero (siguiente corte)
    val futureMsi = buildMsi(
      id = "msi_future",
      accountId = card.id,
      amountCents = 200_000L,
      totalInstallments = 3,
      paidInstallments = 0,
      dayOfMonth = 4,
      dueDate = "2027-01-04"
    )

    dao.upsertAccount(debit)
    dao.upsertAccount(card)
    dao.upsertObligation(msi)
    dao.upsertObligation(futureMsi)

    // 1) Pago el 04-nov (ciclo del corte 12-oct, vence 04-nov -> clave M-2026-11)
    val payNov4 = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = card.id,
      amountCents = 100_000L,
      paymentDateIso = "2026-11-04"
    )
    assertEquals(1, payNov4.advancedMsiCount)
    assertEquals("M-2026-11", payNov4.coveredPeriodKey)

    val msiAfterNov4 = dao.getObligationById("msi_cycle")!!
    assertEquals(1, msiAfterNov4.paidInstallments)
    assertEquals("M-2026-11", msiAfterNov4.lastPaidKey)

    // Del 05-nov al 11-nov sigue cubierto para el ciclo del 12-oct
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(msiAfterNov4, "2026-11-10", card))
    assertEquals(0L, FinancialEngine.creditPeriodMsiChargeCents(card, listOf(msiAfterNov4, futureMsi), "2026-11-10"))

    // 2) El 12-nov cierra nuevo corte (vence 04-dic -> M-2026-12): del 13 al 30-nov DEBE estar PENDIENTE (NO 18 días ciegos!)
    for (checkDate in listOf("2026-11-12", "2026-11-13", "2026-11-18", "2026-11-30")) {
      assertFalse(
        "El $checkDate la MSI debe aparecer pendiente para el corte del 12-nov",
        FinancialEngine.isObligationPaidThisPeriod(msiAfterNov4, checkDate, card)
      )
      // Solo cuenta msi_cycle ($1,000); msi_future (dueDate 2027-01-04) NO entra todavía
      assertEquals(
        "El $checkDate solo msi_cycle debe entrar al ciclo M-2026-12",
        100_000L,
        FinancialEngine.creditPeriodMsiChargeCents(card, listOf(msiAfterNov4, futureMsi), checkDate)
      )
    }

    // 3) Pago adelantado el 20-nov (antes de la fecha límite 04-dic) -> avanza 1 -> 2 y marca M-2026-12
    val payNov20 = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = card.id,
      amountCents = 100_000L,
      paymentDateIso = "2026-11-20"
    )
    assertEquals(1, payNov20.advancedMsiCount)
    assertEquals("M-2026-12", payNov20.coveredPeriodKey)

    val msiAfterNov20 = dao.getObligationById("msi_cycle")!!
    assertEquals(2, msiAfterNov20.paidInstallments)
    assertEquals("M-2026-12", msiAfterNov20.lastPaidKey)

    // Cubierto del 20-nov al 11-dic
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(msiAfterNov20, "2026-11-25", card))
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(msiAfterNov20, "2026-12-04", card))
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(msiAfterNov20, "2026-12-11", card))

    // Tras el corte del 12-dic (vence 04-ene-2027 -> M-2027-01), vuelven a ser exigibles AMBAS (msi_cycle + futureMsi)
    assertFalse(FinancialEngine.isObligationPaidThisPeriod(msiAfterNov20, "2026-12-13", card))
    assertEquals(
      300_000L, // $1,000 + $2,000
      FinancialEngine.creditPeriodMsiChargeCents(card, listOf(msiAfterNov20, futureMsi), "2026-12-13")
    )
  }

  // =========================================================================
  // ESCENARIO 3 — Cero evaporación (ΔnetWorth == 0) + Reversión exacta al centavo
  // =========================================================================
  @Test
  fun escenario3_payCreditCard_zeroEvaporation_andExactCentRollback() = runTest {
    val dao = db.dao()
    val debit = buildDebit(balanceCents = 5_000_000L) // $50,000
    val cardOnlyMsi = buildCard(id = "tdc_only_msi", balanceCents = 0L, limitCents = 2_000_000L)
    val msiOnly = buildMsi(id = "msi_only", accountId = cardOnlyMsi.id, amountCents = 100_000L, totalInstallments = 6, paidInstallments = 0)
    dao.upsertAccount(debit)
    dao.upsertAccount(cardOnlyMsi)
    dao.upsertObligation(msiOnly)

    // 3a) Ronda 6.2.2: Pago parcial $300 cuando revolvente=$0 y cuota MSI=$1,000 ->
    // se acepta como abono parcial a cuota 1/6 (ΔnetWorth == 0) y se revierte exacto al borrarlo
    val partialRes = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = cardOnlyMsi.id,
      amountCents = 30_000L,
      paymentDateIso = "2026-11-20"
    )
    assertEquals(0, partialRes.advancedMsiCount)
    assertEquals(30_000L, partialRes.partialAppliedCents)
    assertEquals(4_970_000L, dao.getAccountById(debit.id)!!.balanceCents)
    assertEquals(0, dao.getObligationById("msi_only")!!.paidInstallments)
    val partialReceipt3a = dao.getCreditCardPaymentReceiptByMovementId(partialRes.movementId)!!
    assertEquals(30_000L, partialReceipt3a.partialMsiRemainingCents)
    assertEquals(
      570_000L,
      FinancialEngine.creditOccupiedCents(cardOnlyMsi, dao.getAllObligationsList(), partialReceipt3a.partialMsiRemainingCents)
    )
    assertTrue(dao.deleteMovementTransaction(partialRes.movementId))
    assertEquals(5_000_000L, dao.getAccountById(debit.id)!!.balanceCents)
    assertEquals(0, dao.getObligationById("msi_only")!!.paidInstallments)
    assertEquals(0, dao.getAllMovementsList().size)

    // 3b) Tarjeta con $2,500 revolvente + 6x $1,000 MSI ($8,500 deuda total) + recordatorio automático
    val card = buildCard(id = "tdc_mix", balanceCents = 250_000L, limitCents = 2_000_000L, cutoffDay = 12, paymentDueDay = 4)
    val msi = buildMsi(id = "msi_mix", accountId = card.id, amountCents = 100_000L, totalInstallments = 6, paidInstallments = 0, dueDate = "2026-12-04")
    val autoOb = ObligationEntity(
      id = "ob_auto_mix",
      title = "Pago tarjeta TDC Audit",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 350_000L,
      frequency = "MONTHLY",
      dayOfMonth = 4,
      totalInstallments = null,
      paidInstallments = null,
      linkedAccountId = card.id,
      lastPaidKey = null,
      done = false,
      isCutoffNotice = false
    )
    dao.upsertAccount(card)
    dao.upsertObligation(msi)
    dao.upsertObligation(autoOb)

    fun netWorthCents(): Long {
      val accs = kotlinx.coroutines.runBlocking { dao.getAllAccountsList() }
      val obs = kotlinx.coroutines.runBlocking { dao.getAllObligationsList() }
      val partialsByAcc = kotlinx.coroutines.runBlocking { dao.getAllCreditCardPaymentReceiptsList() }
        .filter { it.partialMsiRemainingCents > 0L }
        .groupBy { it.creditAccountId }
        .mapValues { (_, list) -> list.sumOf { it.partialMsiRemainingCents } }
      val liq = accs.filter { !it.isDebtType }.sumOf { it.balanceCents }
      val debt = accs.filter { it.isDebtType }.sumOf {
        FinancialEngine.creditOccupiedCents(it, obs, partialsByAcc[it.id] ?: 0L)
      }
      return liq - debt
    }

    val initialNetWorth = netWorthCents()

    // Pago intermedio $4,000 ($2,500 rev -> 0, $1,000 MSI ciclo 1/6, $500 abono parcial a cuota 2/6) -> ACEPTADO y reversible exacto
    val midRes = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = card.id,
      amountCents = 400_000L,
      paymentDateIso = "2026-11-20"
    )
    assertEquals(1, midRes.advancedMsiCount)
    assertEquals(100_000L, midRes.msiAdvancedCents)
    assertEquals(250_000L, midRes.revolvingReducedCents)
    assertEquals(50_000L, midRes.partialAppliedCents)
    assertEquals("ΔnetWorth debe ser exactamente 0 tras abono parcial", initialNetWorth, netWorthCents())
    assertTrue(dao.deleteMovementTransaction(midRes.movementId))
    assertEquals(initialNetWorth, netWorthCents())

    // Pago > deuda total ($9,000 > $8,500) -> RECHAZO atómico
    var rejectedOverTotalDebt = false
    try {
      dao.payCreditCardTransaction(
        fromAccountId = debit.id,
        creditAccountId = card.id,
        amountCents = 900_000L,
        paymentDateIso = "2026-11-20"
      )
    } catch (_: AccountingValidationException) {
      rejectedOverTotalDebt = true
    }
    assertTrue("Pago superior a deuda total ($9,000 > $8,500) debe rechazarse", rejectedOverTotalDebt)
    assertEquals(initialNetWorth, netWorthCents())

    // 3c) Pago puntual "Sin intereses" $3,500 el 20-nov (antes del límite 04-dic)
    val res = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = card.id,
      amountCents = 350_000L,
      paymentDateIso = "2026-11-20"
    )
    assertEquals(1, res.advancedMsiCount)
    assertEquals(100_000L, res.msiAdvancedCents)
    assertEquals(250_000L, res.revolvingReducedCents)
    assertEquals(4_650_000L, dao.getAccountById(debit.id)!!.balanceCents)
    assertEquals(0L, dao.getAccountById(card.id)!!.balanceCents)
    assertEquals(1, dao.getObligationById("msi_mix")!!.paidInstallments)
    assertEquals("M-2026-12", dao.getObligationById("msi_mix")!!.lastPaidKey)
    assertEquals("M-2026-12", dao.getObligationById("ob_auto_mix")!!.lastPaidKey)
    assertEquals("ΔnetWorth debe ser exactamente 0", initialNetWorth, netWorthCents())
    assertNotNull(dao.getCreditCardPaymentReceiptByMovementId(res.movementId))

    // 3d) Reversión exacta al centavo en deleteMovementTransaction
    assertTrue(dao.deleteMovementTransaction(res.movementId))
    assertEquals(5_000_000L, dao.getAccountById(debit.id)!!.balanceCents)
    assertEquals(250_000L, dao.getAccountById(card.id)!!.balanceCents)
    assertEquals(0, dao.getObligationById("msi_mix")!!.paidInstallments)
    assertNull(dao.getObligationById("msi_mix")!!.lastPaidKey)
    assertFalse(dao.getObligationById("msi_mix")!!.done)
    assertNull(dao.getObligationById("ob_auto_mix")!!.lastPaidKey)
    assertNull(dao.getCreditCardPaymentReceiptByMovementId(res.movementId))
    assertEquals(initialNetWorth, netWorthCents())

    // 3e) Liquidación total explícita ($8,500 = $2,500 revolvente + 6x $1,000 MSI) y reversión completa
    val fullRes = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = card.id,
      amountCents = 850_000L,
      paymentDateIso = "2026-11-20"
    )
    assertEquals(6, fullRes.advancedMsiCount)
    assertEquals(600_000L, fullRes.msiAdvancedCents)
    assertEquals(250_000L, fullRes.revolvingReducedCents)
    assertEquals(0L, dao.getAccountById(card.id)!!.balanceCents)
    assertEquals(6, dao.getObligationById("msi_mix")!!.paidInstallments)
    assertTrue(dao.getObligationById("msi_mix")!!.done)
    assertEquals(initialNetWorth, netWorthCents())

    assertTrue(dao.deleteMovementTransaction(fullRes.movementId))
    assertEquals(250_000L, dao.getAccountById(card.id)!!.balanceCents)
    assertEquals(0, dao.getObligationById("msi_mix")!!.paidInstallments)
    assertFalse(dao.getObligationById("msi_mix")!!.done)
    assertEquals(initialNetWorth, netWorthCents())
  }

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
      .addMigrations(FlujoControlDatabase.MIGRATION_6_7, FlujoControlDatabase.MIGRATION_7_8)
      .allowMainThreadQueries()
      .build()

    val migDao = migrated.dao()
    assertEquals(2, migDao.getAllAccountsList().size)
    val payRes = migDao.payCreditCardTransaction(
      fromAccountId = "deb_v6",
      creditAccountId = "tdc_v6",
      amountCents = 100_000L,
      paymentDateIso = "2026-11-20"
    )
    assertNotNull(migDao.getCreditCardPaymentReceiptByMovementId(payRes.movementId))
    assertEquals(0L, migDao.getAccountById("tdc_v6")!!.balanceCents)
    assertTrue(migDao.deleteMovementTransaction(payRes.movementId))
    assertEquals(100_000L, migDao.getAccountById("tdc_v6")!!.balanceCents)
    assertEquals(500_000L, migDao.getAccountById("deb_v6")!!.balanceCents)
    migrated.close()
    context.deleteDatabase(migDbName)
  }

  // =========================================================================
  // ESCENARIO 7 — Caso real Nu México (límite $4,000, corte 15, pago 25) exacto al centavo
  // =========================================================================
  @Test
  fun escenario7_nuBankRealWorldScenario_cutoff15_due25_exactToCent() = runTest {
    val dao = db.dao()
    val debit = buildDebit(id = "deb_nu", balanceCents = 1_000_000L) // $10,000.00
    val nuCard = AccountEntity(
      id = "tdc_nu",
      name = "Nu Morada",
      bankName = "Nu",
      type = "CREDIT",
      balanceCents = 55_300L, // $553.00 compras post-corte (después del 15-nov)
      creditLimitCents = 400_000L, // $4,000.00
      cutoffDay = 15,
      paymentDueDay = 25,
      aprBps = 6900,
      color = "#820ad1",
      status = "ACTIVE"
    )

    // Compras normales registradas entre el 16 y 18 de noviembre suman $553.00 (ya vigentes en 18-nov y 22-nov)
    val movs = listOf(
      MovementEntity(
        id = "nu_m1",
        date = "2026-11-16",
        type = "EXPENSE",
        amountCents = 30_000L, // $300.00
        accountId = nuCard.id,
        title = "Farmacia",
        category = "Salud"
      ),
      MovementEntity(
        id = "nu_m2",
        date = "2026-11-18",
        type = "EXPENSE",
        amountCents = 25_300L, // $253.00
        accountId = nuCard.id,
        title = "Cafetería y súper",
        category = "Alimentación"
      )
    )

    // Compra diferida el 17-nov: "Comida para gatos" total $699.45 a 3 meses
    val split = FinancialEngine.splitInstallmentPlanTotal(totalPlanCents = 69_945L, installments = 3)
    assertEquals(23_315L, split.monthlyBaseCents) // $233.15
    assertEquals(0L, split.residualCents)
    assertEquals(23_315L, split.lastInstallmentCents)

    val autoFirstDue = FinancialEngine.defaultFirstInstallmentDueDateForCard(nuCard, "2026-11-17")
    assertEquals("2026-12-25", autoFirstDue)

    val gatosPlan = ObligationEntity(
      id = "ob_gatos_nu",
      title = "Comida para gatos (Nu 3 meses)",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = split.monthlyBaseCents, // $233.15
      frequency = "MONTHLY",
      dayOfMonth = 25,
      dueDate = autoFirstDue, // 2026-12-25
      totalInstallments = 3,
      paidInstallments = 0,
      linkedAccountId = nuCard.id,
      done = false,
      isCutoffNotice = false
    )

    // 7a) Verificación exacta el 18-nov y 22-nov (corte 15-nov al corriente en $0.00)
    for (refDate in listOf("2026-11-18", "2026-11-22")) {
      val s = FinancialEngine.computeCreditCardStatementSummary(
        account = nuCard,
        movements = movs,
        obligations = listOf(gatosPlan),
        referenceDateIso = refDate
      )
      assertEquals("billedRevolvingCents en $refDate", 0L, s.billedRevolvingCents)
      assertEquals("unbilledRevolvingCents en $refDate", 55_300L, s.unbilledRevolvingCents)
      assertEquals("msiPeriodChargeCents en $refDate", 0L, s.msiPeriodChargeCents)
      assertEquals("paymentNoInterestCents en $refDate", 0L, s.paymentNoInterestCents)
      assertEquals("minimumPaymentCents en $refDate", 0L, s.minimumPaymentCents)
      assertEquals("nextCycleMsiChargeCents en $refDate", 23_315L, s.nextCycleMsiChargeCents)
      assertEquals("nextStatementEstimateCents en $refDate", 78_615L, s.nextStatementEstimateCents) // $553.00 + $233.15
      assertEquals("msiRemainingPrincipalCents en $refDate", 69_945L, s.msiRemainingPrincipalCents) // $699.45 (JAMÁS $2,098.35!)
      assertEquals("totalDebtCents en $refDate", 125_245L, s.totalDebtCents) // $1,252.45
      assertEquals("availableCreditCents en $refDate", 274_755L, s.availableCreditCents) // $2,747.55
      assertEquals("2026-11-15", s.lastCutoffDateIso)
      assertEquals("2026-12-15", s.nextCutoffDateIso)
      assertEquals("2026-11-25", s.currentPaymentDueDateIso)
      assertEquals("2026-12-25", s.nextCyclePaymentDueDateIso)
    }

    // 7b) Protección legacy: incluso si en BD existiera una obligación vieja con dueDate == null y paid == 0,
    // no debe cobrar en el ciclo cerrado del 15-nov cuando hay compras post-corte
    val legacyNullDuePlan = gatosPlan.copy(id = "ob_gatos_legacy", dueDate = null)
    val legacySummaryNov22 = FinancialEngine.computeCreditCardStatementSummary(
      account = nuCard,
      movements = movs,
      obligations = listOf(legacyNullDuePlan),
      referenceDateIso = "2026-11-22"
    )
    assertEquals(0L, legacySummaryNov22.msiPeriodChargeCents)
    assertEquals(0L, legacySummaryNov22.paymentNoInterestCents)
    assertEquals(23_315L, legacySummaryNov22.nextCycleMsiChargeCents)
    assertEquals(78_615L, legacySummaryNov22.nextStatementEstimateCents)

    // 7c) Al llegar el 15-dic (cierre del nuevo corte) -> ahora SÍ exige $786.15 para no generar intereses!
    val dec15Summary = FinancialEngine.computeCreditCardStatementSummary(
      account = nuCard,
      movements = movs,
      obligations = listOf(gatosPlan),
      referenceDateIso = "2026-12-15"
    )
    assertEquals(55_300L, dec15Summary.billedRevolvingCents)
    assertEquals(0L, dec15Summary.unbilledRevolvingCents)
    assertEquals(23_315L, dec15Summary.msiPeriodChargeCents)
    assertEquals(78_615L, dec15Summary.paymentNoInterestCents) // $553.00 + $233.15
    assertEquals("2026-12-25", dec15Summary.currentPaymentDueDateIso)

    // 7d) Pago de $786.15 el 20-dic -> avanza 0 -> 1 cuota, baja revolvente $553 -> $0, deuda total = $466.30, disponible = $3,533.70
    dao.upsertAccount(debit)
    dao.upsertAccount(nuCard)
    movs.forEach { dao.insertMovement(it) }
    dao.upsertObligation(gatosPlan)

    val payDec20 = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = nuCard.id,
      amountCents = 78_615L,
      paymentDateIso = "2026-12-20"
    )
    assertEquals(1, payDec20.advancedMsiCount)
    assertEquals(23_315L, payDec20.msiAdvancedCents)
    assertEquals(55_300L, payDec20.revolvingReducedCents)

    val cardAfter = dao.getAccountById(nuCard.id)!!
    val obAfter = dao.getObligationById(gatosPlan.id)!!
    assertEquals(0L, cardAfter.balanceCents)
    assertEquals(1, obAfter.paidInstallments)
    assertEquals(46_630L, FinancialEngine.msiRemainingPrincipalCents(listOf(obAfter), nuCard.id)) // $466.30
    assertEquals(46_630L, FinancialEngine.creditOccupiedCents(cardAfter, listOf(obAfter)))
    assertEquals(353_370L, FinancialEngine.creditAvailableCents(cardAfter, listOf(obAfter))) // $3,533.70
  }

  // =========================================================================
  // ESCENARIO 8 — Centavos residuales ($1,000/3), Diferir compra existente y Prepago post-corte
  // =========================================================================
  @Test
  fun escenario8_totalVsMonthlyInputAndPrepaymentToNextCycle() = runTest {
    val dao = db.dao()

    // 8a) División con centavos residuales: $1,000.00 / 3 = $333.33 base, +1¢ residual -> última cuota $333.34
    val split1000 = FinancialEngine.splitInstallmentPlanTotal(totalPlanCents = 100_000L, installments = 3)
    assertEquals(33_333L, split1000.monthlyBaseCents)
    assertEquals(1L, split1000.residualCents)
    assertEquals(33_334L, split1000.lastInstallmentCents)
    assertEquals(100_000L, split1000.monthlyBaseCents * 2L + split1000.lastInstallmentCents)

    // 8b) Diferir compra existente en Nu sin duplicar deuda:
    // Saldo inicial revolvente = $1,203.00 ($553.00 compras + $650.00 compra que se difiere a 3 meses por $699.45 con interés)
    val debit = buildDebit(id = "deb_prepay", balanceCents = 1_000_000L) // $10,000.00
    val nuCard = AccountEntity(
      id = "tdc_nu_defer",
      name = "Nu Morada",
      bankName = "Nu",
      type = "CREDIT",
      balanceCents = 120_300L, // $1,203.00 antes de diferir
      creditLimitCents = 400_000L,
      cutoffDay = 15,
      paymentDueDay = 25,
      color = "#820ad1",
      status = "ACTIVE"
    )
    dao.upsertAccount(debit)
    dao.upsertAccount(nuCard)

    val mPost = MovementEntity(
      id = "m_post_nu",
      date = "2026-11-18",
      type = "EXPENSE",
      amountCents = 55_300L, // $553.00 post-corte
      accountId = nuCard.id,
      title = "Compras noviembre",
      category = "Alimentación"
    )
    dao.insertMovement(mPost)

    val deferredPlan = ObligationEntity(
      id = "ob_deferred_gatos",
      title = "Comida gatos diferida",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 23_315L, // $233.15 x 3 = $699.45
      frequency = "MONTHLY",
      dayOfMonth = 25,
      dueDate = "2026-12-25",
      totalInstallments = 3,
      paidInstallments = 0,
      linkedAccountId = nuCard.id,
      done = false,
      isCutoffNotice = false
    )

    // Al guardar con deferExistingPrincipalCents = $650.00 -> saldo revolvente baja atómicamente de $1,203.00 a $553.00
    dao.saveObligationWithDeferralTransaction(
      obligation = deferredPlan,
      deferExistingPrincipalCents = 65_000L
    )

    val cardAfterDefer = dao.getAccountById(nuCard.id)!!
    val obsAfterDefer = dao.getAllObligationsList()
    assertEquals(55_300L, cardAfterDefer.balanceCents) // $553.00 (no duplica los $650!)
    assertEquals(125_245L, FinancialEngine.creditOccupiedCents(cardAfterDefer, obsAfterDefer)) // $553.00 + $699.45 = $1,252.45

    // 8c) Prepago voluntario de $200.00 el 22-nov cuando el corte actual es $0.00
    val beforeSummary = FinancialEngine.computeCreditCardStatementSummary(
      account = cardAfterDefer,
      movements = listOf(mPost),
      obligations = obsAfterDefer,
      referenceDateIso = "2026-11-22"
    )
    assertEquals(0L, beforeSummary.paymentNoInterestCents)
    assertEquals(78_615L, beforeSummary.nextStatementEstimateCents) // $553.00 + $233.15

    val initialLiquid = dao.getAccountById(debit.id)!!.balanceCents
    val initialDebt = FinancialEngine.creditOccupiedCents(cardAfterDefer, obsAfterDefer)
    val initialNetWorth = initialLiquid - initialDebt

    val prepayRes = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = nuCard.id,
      amountCents = 20_000L, // $200.00 adelanto al próximo corte
      paymentDateIso = "2026-11-22"
    )
    assertEquals(0, prepayRes.advancedMsiCount) // NO avanza la cuota de dic!
    assertEquals(0L, prepayRes.msiAdvancedCents)
    assertEquals(20_000L, prepayRes.revolvingReducedCents)

    val cardAfterPrepay = dao.getAccountById(nuCard.id)!!
    val debitAfterPrepay = dao.getAccountById(debit.id)!!
    assertEquals(35_300L, cardAfterPrepay.balanceCents) // $553.00 - $200.00 = $353.00
    assertEquals(980_000L, debitAfterPrepay.balanceCents)
    assertEquals(0, dao.getObligationById(deferredPlan.id)!!.paidInstallments)

    val afterNetWorth = debitAfterPrepay.balanceCents - FinancialEngine.creditOccupiedCents(cardAfterPrepay, dao.getAllObligationsList())
    assertEquals("Prepago voluntario debe preservar ΔnetWorth == 0", initialNetWorth, afterNetWorth)

    val afterSummary = FinancialEngine.computeCreditCardStatementSummary(
      account = cardAfterPrepay,
      movements = listOf(mPost),
      obligations = dao.getAllObligationsList(),
      referenceDateIso = "2026-11-22"
    )
    assertEquals(0L, afterSummary.paymentNoInterestCents)
    assertEquals(35_300L, afterSummary.unbilledRevolvingCents)
    assertEquals(23_315L, afterSummary.nextCycleMsiChargeCents)
    assertEquals(58_615L, afterSummary.nextStatementEstimateCents) // $786.15 - $200.00 = $586.15!
  }

  // =========================================================================
  // ESCENARIO 9 — Reglas bancarias universales: rastro MSI en historial sin doble conteo,
  //               auto-vencimiento próximo corte y reseteo al pagar antes de fecha límite
  // =========================================================================
  @Test
  fun escenario9_universalCreditCardRules_traceHistory_andStatementReset() = runTest {
    val dao = db.dao()
    val debit = buildDebit(id = "deb_univ", balanceCents = 2_000_000L) // $20,000.00
    // Tarjeta genérica cualquiera (corte día 10, límite de pago día 28, límite $15,000.00)
    val univCard = AccountEntity(
      id = "tdc_univ",
      name = "Clásica Universal",
      bankName = "Genérico",
      type = "CREDIT",
      balanceCents = 250_000L, // $2,000.00 facturado + $500.00 post-corte
      creditLimitCents = 1_500_000L,
      cutoffDay = 10,
      paymentDueDay = 28,
      aprBps = 4800,
      color = "#0284c7",
      status = "ACTIVE"
    )
    val preMov = MovementEntity(
      id = "u_pre",
      date = "2026-11-08",
      type = "EXPENSE",
      amountCents = 200_000L, // $2,000.00 pre-corte
      accountId = univCard.id,
      title = "Supermercado",
      category = "Alimentación"
    )
    val postMov = MovementEntity(
      id = "u_post",
      date = "2026-11-12",
      type = "EXPENSE",
      amountCents = 50_000L, // $500.00 post-corte
      accountId = univCard.id,
      title = "Farmacia post-corte",
      category = "Salud"
    )
    // MSI ya facturada en el corte actual (vence 2026-11-28)
    val existingMsi = ObligationEntity(
      id = "ob_univ_prev_msi",
      title = "Audífonos",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 30_000L, // $300.00/mes x 4 (1/4 pagada, quedan 3)
      frequency = "MONTHLY",
      dayOfMonth = 28,
      dueDate = "2026-11-28",
      totalInstallments = 4,
      paidInstallments = 1,
      linkedAccountId = univCard.id,
      done = false
    )

    dao.upsertAccount(debit)
    dao.upsertAccount(univCard)
    dao.insertMovement(preMov)
    dao.insertMovement(postMov)
    dao.upsertObligation(existingMsi)

    // 1) Registrar nueva compra a 3 meses el 2026-11-14 (después del corte 10-nov) SIN especificar dueDate:
    //    - División HALF_EVEN de $1,200.00 / 3 = $400.00/mes (jamás $3,600.00)
    //    - Debe asignar dueDate = 2026-12-28 (próximo corte) y dejar rastro visible en getMovementsForAccount
    val split = FinancialEngine.splitInstallmentPlanTotal(totalPlanCents = 120_000L, installments = 3)
    assertEquals(40_000L, split.monthlyBaseCents)

    val newMsiNoDue = ObligationEntity(
      id = "ob_univ_new_msi",
      title = "Monitor 4K",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = split.monthlyBaseCents,
      frequency = "MONTHLY",
      dayOfMonth = null,
      dueDate = null,
      totalInstallments = 3,
      paidInstallments = 0,
      linkedAccountId = univCard.id,
      done = false
    )
    dao.saveObligationWithDeferralTransaction(
      obligation = newMsiNoDue,
      deferExistingPrincipalCents = 0L,
      purchaseDateIso = "2026-11-14"
    )

    val savedNewMsi = dao.getObligationById("ob_univ_new_msi")!!
    assertEquals("2026-12-28", savedNewMsi.dueDate)
    assertEquals(28, savedNewMsi.dayOfMonth)
    assertEquals("No debe alterar saldo revolvente al registrar MSI", 250_000L, dao.getAccountById(univCard.id)!!.balanceCents)

    val cardMovsAfterPlan = dao.getMovementsForAccount(univCard.id)
    val msiTrace = cardMovsAfterPlan.firstOrNull { it.obligationId == "ob_univ_new_msi" }
    assertNotNull("Debe dejar rastro en el historial de la tarjeta", msiTrace)
    assertTrue(msiTrace!!.title.contains("Compra a meses"))
    assertTrue(msiTrace.title.contains("Monitor 4K"))
    assertEquals(120_000L, msiTrace.amountCents)
    assertTrue(FinancialEngine.isInstallmentPlanTraceMovement(msiTrace))

    // 2) Resumen al 2026-11-18: el rastro MSI NO infla purchasesSinceCutoffCents ni paymentNoInterestCents
    val obsAll = dao.getAllObligationsList()
    val movsAll = dao.getAllMovementsList()
    val cardNow = dao.getAccountById(univCard.id)!!
    val summaryBeforePay = FinancialEngine.computeCreditCardStatementSummary(
      account = cardNow,
      movements = movsAll,
      obligations = obsAll,
      referenceDateIso = "2026-11-18"
    )
    assertEquals(50_000L, summaryBeforePay.purchasesSinceCutoffCents) // SOLO los $500 de farmacia
    assertEquals(200_000L, summaryBeforePay.billedRevolvingCents)
    assertEquals(30_000L, summaryBeforePay.msiPeriodChargeCents) // SOLO Audífonos ($300), NO Monitor 4K ($400)
    assertEquals(230_000L, summaryBeforePay.paymentNoInterestCents) // $2,000 + $300
    assertEquals(70_000L, summaryBeforePay.nextCycleMsiChargeCents) // $300 Audífonos + $400 Monitor 4K
    assertEquals(120_000L, summaryBeforePay.nextStatementEstimateCents) // $500 post-corte + $700 MSI próximo corte

    // 3) Pagar $2,300.00 el 2026-11-20 (antes de la fecha límite 2026-11-28):
    //    - Cubre Audífonos (2/4) y liquida saldo facturado ($2,000), dejando paymentNoInterestCents == 0L
    //    - Deja detalle de cuota cubierta en el movimiento CREDIT_PAYMENT
    //    - Mantiene intacto nextStatementEstimateCents ($1,200.00) y ΔnetWorth == 0
    val netWorthBefore = dao.getAccountById(debit.id)!!.balanceCents -
      FinancialEngine.creditOccupiedCents(cardNow, obsAll)

    val payRes = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = univCard.id,
      amountCents = 230_000L,
      paymentDateIso = "2026-11-20"
    )
    assertEquals(1, payRes.advancedMsiCount)
    assertEquals(30_000L, payRes.msiAdvancedCents)
    assertEquals(200_000L, payRes.revolvingReducedCents)

    val payMov = dao.getMovementsForAccount(univCard.id).first { it.id == payRes.movementId }
    assertTrue("El movimiento de pago debe detallar la cuota cubierta", payMov.title.contains("Audífonos (2/4)"))

    val cardAfterPay = dao.getAccountById(univCard.id)!!
    val obsAfterPay = dao.getAllObligationsList()
    val netWorthAfter = dao.getAccountById(debit.id)!!.balanceCents -
      FinancialEngine.creditOccupiedCents(cardAfterPay, obsAfterPay)
    assertEquals("ΔnetWorth debe ser exactamente 0", netWorthBefore, netWorthAfter)

    val summaryAfterPay = FinancialEngine.computeCreditCardStatementSummary(
      account = cardAfterPay,
      movements = dao.getAllMovementsList(),
      obligations = obsAfterPay,
      referenceDateIso = "2026-11-20"
    )
    assertEquals(0L, summaryAfterPay.billedRevolvingCents)
    assertEquals(0L, summaryAfterPay.msiPeriodChargeCents)
    assertEquals(0L, summaryAfterPay.paymentNoInterestCents) // "Cubierto"
    assertEquals(50_000L, summaryAfterPay.unbilledRevolvingCents)
    assertEquals(70_000L, summaryAfterPay.nextCycleMsiChargeCents)
    assertEquals(120_000L, summaryAfterPay.nextStatementEstimateCents) // Intacto para el próximo corte

    // 4) Abono por adelantado de $200.00 contra unbilledRevolvingCents cuando el corte actual ya está en $0.00
    val prepayRes = dao.payCreditCardTransaction(
      fromAccountId = debit.id,
      creditAccountId = univCard.id,
      amountCents = 20_000L,
      paymentDateIso = "2026-11-22"
    )
    assertEquals(0, prepayRes.advancedMsiCount)
    assertEquals(20_000L, prepayRes.revolvingReducedCents)

    val summaryAfterPrepay = FinancialEngine.computeCreditCardStatementSummary(
      account = dao.getAccountById(univCard.id)!!,
      movements = dao.getAllMovementsList(),
      obligations = dao.getAllObligationsList(),
      referenceDateIso = "2026-11-22"
    )
    assertEquals(0L, summaryAfterPrepay.paymentNoInterestCents)
    assertEquals(30_000L, summaryAfterPrepay.unbilledRevolvingCents)
    assertEquals(100_000L, summaryAfterPrepay.nextStatementEstimateCents)

    // 5) Verificar que eliminar un movimiento rastro MSI no corrompe el saldo revolvente ni las cuotas de la obligación
    val balBeforeDeleteTrace = dao.getAccountById(univCard.id)!!.balanceCents
    assertTrue(dao.deleteMovementTransaction(msiTrace.id))
    assertEquals(balBeforeDeleteTrace, dao.getAccountById(univCard.id)!!.balanceCents)
    val obAfterTraceDelete = dao.getObligationById("ob_univ_new_msi")!!
    assertEquals(0, obAfterTraceDelete.paidInstallments)
    assertEquals(false, obAfterTraceDelete.done)

    // 6) También vía FinancialEngine / MainViewModel.saveObligation sin dueDate explícito asigna próximo corte si es post-corte
    val obViaVm = FinancialEngine.normalizeInstallmentObligationForCreditCard(
      ob = newMsiNoDue.copy(id = "ob_vm_norm", dueDate = null, dayOfMonth = null),
      cardAccount = univCard,
      purchaseDateIso = "2026-11-14",
      totalFinancedCents = 100_000L
    )
    assertEquals(33_333L, obViaVm.amountCents)
    assertEquals("2026-12-28", obViaVm.dueDate)
  }
}
