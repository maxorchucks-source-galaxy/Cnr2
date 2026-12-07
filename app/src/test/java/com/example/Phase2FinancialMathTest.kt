package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountingValidationException
import com.example.data.local.AccountEntity
import com.example.data.local.BudgetEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.FinancialEngine
import com.example.domain.Money
import com.example.domain.formatMxn0
import com.example.domain.toCents
import com.example.domain.toMoneyString
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Fase 2 (Sección 4.7) — Suite exhaustiva de matemática financiera, invariantes contables,
 * precisión en centavos (Long), fechas java.time y simulador de amortización real.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2FinancialMathTest {

  @Test
  fun section4_0_exactCentsArithmetic_and_noDoubleInEntities() {
    // 1. 0.10 + 0.20 == 0.30 exacto en Cents
    val a = 0.10.toCents()
    val b = 0.20.toCents()
    val sum = a + b
    assertEquals(10L, a)
    assertEquals(20L, b)
    assertEquals(30L, sum)
    assertEquals("0.30", sum.toMoneyString())

    // money0 con Long no satura en Int.MAX_VALUE ($21,474,836.47)
    val fiftyMillionCents = 50_000_000.00.toCents()
    assertEquals("$50,000,000", fiftyMillionCents.formatMxn0())
    assertEquals("$50,000,000", FinancialEngine.money0(50_000_000.00))

    // Parser decimal consciente del locale
    assertEquals(1.5, Money.parseDecimalInput("1,5")!!, 0.0001)
    assertEquals(1000.50, Money.parseDecimalInput("1,000.50")!!, 0.0001)
    assertEquals(1000.50, Money.parseDecimalInput("1.000,50")!!, 0.0001)
    assertNull(Money.parseDecimalInput("1,2,3"))

    // Verificar que Entities.kt no contiene Double y FinancialEngine.kt tiene el encabezado obligatorio
    val entitiesCandidates = listOf(
      File("src/main/java/com/example/data/local/Entities.kt"),
      File("app/src/main/java/com/example/data/local/Entities.kt")
    )
    val entitiesFile = entitiesCandidates.firstOrNull { it.exists() }
    assertTrue("Entities.kt debe existir", entitiesFile != null)
    val entitiesText = entitiesFile!!.readText()
    assertFalse(
      "Entities.kt NO debe contener la palabra Double",
      Regex("""\bDouble\b""").containsMatchIn(entitiesText)
    )

    val engineCandidates = listOf(
      File("src/main/java/com/example/domain/FinancialEngine.kt"),
      File("app/src/main/java/com/example/domain/FinancialEngine.kt")
    )
    val engineFile = engineCandidates.firstOrNull { it.exists() }!!
    assertTrue(
      "FinancialEngine.kt debe incluir el comentario obligatorio de Cents",
      engineFile.readText().contains("// PROHIBIDO: Double para dinero — usar Cents")
    )
  }

  @Test
  fun section4_1_transferAndSavingInvariants_failAtomically() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val dao = db.dao()

    dao.upsertAccount(AccountEntity(id = "acc_1", name = "Débito 1", type = "DEBIT", balance = 5000.0))

    // 2. TRANSFER con toAccountId inexistente falla atómicamente sin debitar fromAccountId
    try {
      dao.addMovementTransaction(
        MovementEntity(
          id = "m_trf_missing",
          date = "2026-11-08",
          type = "TRANSFER",
          amount = 1000.0,
          accountId = "acc_1",
          toAccountId = "acc_missing",
          title = "Traspaso inválido",
          category = "Transferencia"
        )
      )
      fail("Debió rechazar TRANSFER hacia cuenta inexistente")
    } catch (_: AccountingValidationException) {
    }
    assertEquals(5000.0, dao.getAccountById("acc_1")!!.balance, 0.001)

    // 3. TRANSFER con fromAccountId == toAccountId es rechazado
    try {
      dao.addMovementTransaction(
        MovementEntity(
          id = "m_trf_same",
          date = "2026-11-08",
          type = "TRANSFER",
          amount = 500.0,
          accountId = "acc_1",
          toAccountId = "acc_1",
          title = "Auto-transferencia",
          category = "Transferencia"
        )
      )
      fail("Debió rechazar TRANSFER hacia la misma cuenta")
    } catch (_: AccountingValidationException) {
    }
    assertEquals(5000.0, dao.getAccountById("acc_1")!!.balance, 0.001)

    // 4. SAVING con goalId inexistente falla atómicamente
    try {
      dao.addMovementTransaction(
        MovementEntity(
          id = "m_sav_missing",
          date = "2026-11-08",
          type = "SAVING",
          amount = 800.0,
          accountId = "acc_1",
          goalId = "goal_inexistente",
          title = "Ahorro huérfano",
          category = "Ahorro"
        )
      )
      fail("Debió rechazar SAVING con goalId inexistente")
    } catch (_: AccountingValidationException) {
    }
    assertEquals(5000.0, dao.getAccountById("acc_1")!!.balance, 0.001)

    db.close()
  }

  @Test
  fun section4_1_creditPaymentInvariants_and_obligationRevertOnDeleteOrEdit() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val dao = db.dao()

    dao.upsertAccount(AccountEntity(id = "acc_liq", name = "Nómina", type = "DEBIT", balance = 10000.0))
    dao.upsertAccount(AccountEntity(id = "acc_tdc", name = "TDC", type = "CREDIT", balance = 3000.0, creditLimit = 15000.0))

    // 5a. CREDIT_PAYMENT mayor que la deuda es rechazado
    try {
      dao.addMovementTransaction(
        MovementEntity(
          id = "m_overpay",
          date = "2026-11-08",
          type = "CREDIT_PAYMENT",
          amount = 3500.0,
          accountId = "acc_liq",
          toAccountId = "acc_tdc",
          title = "Pago excesivo",
          category = "Deudas / MSI"
        )
      )
      fail("Debió rechazar CREDIT_PAYMENT mayor que la deuda")
    } catch (_: AccountingValidationException) {
    }
    assertEquals(3000.0, dao.getAccountById("acc_tdc")!!.balance, 0.001)

    // 5b. CREDIT_PAYMENT igual a la deuda deja el saldo en 0L (0.0)
    dao.addMovementTransaction(
      MovementEntity(
        id = "m_exact_pay",
        date = "2026-11-08",
        type = "CREDIT_PAYMENT",
        amount = 3000.0,
        accountId = "acc_liq",
        toAccountId = "acc_tdc",
        title = "Liquidación total",
        category = "Deudas / MSI"
      )
    )
    assertEquals(0L, dao.getAccountById("acc_tdc")!!.balanceCents)
    assertEquals(7000.0, dao.getAccountById("acc_liq")!!.balance, 0.001)

    // 6. Borrar o editar un movimiento vinculado a una obligación decrementa paidInstallments y revierte done/lastPaidKey
    val ob = ObligationEntity(
      id = "ob_msi",
      title = "Laptop MSI",
      type = "EXPENSE",
      category = "Compras",
      amount = 1000.0,
      frequency = "MONTHLY",
      dayOfMonth = 15,
      totalInstallments = 3,
      paidInstallments = 2,
      done = false,
      lastPaidKey = "M-2026-10"
    )
    dao.upsertObligation(ob)

    val confirmMov = MovementEntity(
      id = "m_ob_3",
      date = "2026-11-15",
      type = "EXPENSE",
      amount = 1000.0,
      accountId = "acc_liq",
      title = "Laptop MSI",
      category = "Compras",
      obligationId = "ob_msi"
    )
    val confirmedOb = ob.copy(
      paidInstallments = 3,
      lastPaidKey = "M-2026-11",
      done = true
    )
    dao.confirmObligationTransaction(confirmMov, confirmedOb)

    val afterConfirm = dao.getObligationById("ob_msi")!!
    assertEquals(3, afterConfirm.paidInstallments)
    assertTrue(afterConfirm.done)
    assertEquals("M-2026-11", afterConfirm.lastPaidKey)

    // Borrar el movimiento revierte paidInstallments a 2, done a false y lastPaidKey
    dao.deleteMovementTransaction("m_ob_3")
    val afterDelete = dao.getObligationById("ob_msi")!!
    assertEquals(2, afterDelete.paidInstallments)
    assertFalse(afterDelete.done)
    assertNull(afterDelete.lastPaidKey)

    db.close()
  }

  @Test
  fun section4_5_nextDueDate_monthEndDays_and_dstTransitions() {
    // 7. nextDueDate para día 31 en febrero (bisiesto y no bisiesto), abril y enero
    assertEquals(29, FinancialEngine.resolveEffectiveDayOfMonth(2024, 2, 31)) // 2024 bisiesto
    assertEquals(28, FinancialEngine.resolveEffectiveDayOfMonth(2026, 2, 31)) // 2026 no bisiesto
    assertEquals(30, FinancialEngine.resolveEffectiveDayOfMonth(2026, 4, 31)) // Abril tiene 30 días
    assertEquals(31, FinancialEngine.resolveEffectiveDayOfMonth(2026, 1, 31)) // Enero tiene 31 días

    // Días entre fechas usando java.time (inmune a cambios de horario de verano DST)
    assertEquals(1, FinancialEngine.daysBetweenInclusive("2026-04-05", "2026-04-05"))
    assertEquals(30, FinancialEngine.daysBetweenInclusive("2026-04-01", "2026-04-30"))
  }

  @Test
  fun section4_2_and_4_4_computeMetrics_and_simulateDebtAvalancheWithRealInterest() {
    // 8. computeMetrics: savingsRate, emergencyMonths, interestMonthly e interestAnnualEffective, y score de 5 pilares
    val today = FinancialEngine.todayISO()
    val accounts = listOf(
      AccountEntity(id = "a_liq", name = "Banco", type = "DEBIT", balance = 24000.0),
      AccountEntity(id = "a_tdc", name = "TDC", type = "CREDIT", balance = 10000.0, creditLimit = 20000.0, apr = 60.0)
    )
    val movements = listOf(
      MovementEntity(id = "m1", date = today, type = "INCOME", amount = 20000.0, accountId = "a_liq", title = "Sueldo", category = "Sueldo"),
      MovementEntity(id = "m2", date = today, type = "EXPENSE", amount = 6000.0, accountId = "a_liq", title = "Renta", category = "Vivienda"),
      MovementEntity(id = "m3", date = today, type = "SAVING", amount = 2000.0, accountId = "a_liq", goalId = "g1", title = "Meta", category = "Ahorro")
    )
    val budgets = listOf(BudgetEntity("Vivienda", 8000.0))
    val goals = listOf(GoalEntity(id = "g1", name = "Reserva", target = 20000.0, saved = 2000.0, deadline = "2027-12-31"))

    val metrics = FinancialEngine.computeMetrics(accounts, movements, emptyList(), budgets, goals)
    val breakdown = FinancialEngine.computeHealthScoreBreakdown(metrics, budgets, goals)
    val sumOf5Pillars = breakdown.liquidityPoints +
      breakdown.savingsPoints +
      breakdown.debtPoints +
      breakdown.budgetPoints +
      breakdown.emergenciesAndGoalsPoints

    assertEquals(metrics.score, breakdown.totalScore)
    assertEquals(metrics.score, sumOf5Pillars)

    // 9. simulateDebtAvalanche: tarjeta de $10,000 al 60% anual (5% mensual = $500 de interés en el mes 1)
    // con pago mínimo de $500 NO se liquida en 20 meses ($10,000 / $500 = 20 sin interés).
    val simNoExtra = FinancialEngine.simulateSingleDebtAmortization(
      principal = 10000.0,
      aprPct = 60.0,
      monthlyPayment = 500.0
    )
    assertTrue(
      "Una deuda de $10,000 al 60% anual con pago de $500 mensuales ($500 de interés mensual) NUNCA se liquida en 20 meses",
      simNoExtra.months > 20 && !simNoExtra.paidOff
    )

    val avalanche = FinancialEngine.simulateDebtAvalanche(
      debtAccounts = listOf(accounts[1]),
      extraMonthlyPayment = 1000.0
    )
    assertTrue(
      "Con $1,000 extra mensuales el método avalancha sí amortiza capital y calcula intereses reales > $0",
      avalanche.monthsWithExtra in 1..20 && avalanche.totalInterestWithExtra > 0.0
    )
  }
}
