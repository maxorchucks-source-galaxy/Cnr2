package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountingValidationException
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.FinancialEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Fase 0.3 (actualizado en Fase 2) — Verifica que los comportamientos previamente marcados con
 * `// COMPORTAMIENTO ACTUAL INCORRECTO — debe cambiar en Fase 2` ahora cumplen la matemática
 * financiera corregida de Fase 2.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase0BaselineMathTest {

  @Test
  fun baseline_computeMetrics_verifiesCorrectedPhase2Behavior() {
    val today = FinancialEngine.todayISO()
    val accounts = listOf(
      AccountEntity(
        id = "acc_debit",
        name = "Débito",
        type = "DEBIT",
        balance = 30000.0
      ),
      AccountEntity(
        id = "acc_card",
        name = "Tarjeta",
        type = "CREDIT",
        balance = 10000.0,
        creditLimit = 20000.0,
        apr = 60.0
      )
    )
    val movements = listOf(
      MovementEntity(
        id = "m_inc",
        date = today,
        type = "INCOME",
        amount = 10000.0,
        accountId = "acc_debit",
        title = "Sueldo",
        category = "Sueldo"
      ),
      MovementEntity(
        id = "m_exp",
        date = today,
        type = "EXPENSE",
        amount = 100.0,
        accountId = "acc_debit",
        title = "Café",
        category = "Alimentación"
      ),
      MovementEntity(
        id = "m_exp_prev1",
        date = java.time.LocalDate.parse(today).minusMonths(1).toString(),
        type = "EXPENSE",
        amount = 2100.0,
        accountId = "acc_debit",
        title = "Gasto mes anterior 1",
        category = "Alimentación"
      ),
      MovementEntity(
        id = "m_exp_prev2",
        date = java.time.LocalDate.parse(today).minusMonths(2).toString(),
        type = "EXPENSE",
        amount = 2100.0,
        accountId = "acc_debit",
        title = "Gasto mes anterior 2",
        category = "Alimentación"
      ),
      MovementEntity(
        id = "m_sav",
        date = today,
        type = "SAVING",
        amount = 1000.0,
        accountId = "acc_debit",
        goalId = "g1",
        title = "Ahorro",
        category = "Ahorro"
      ),
      MovementEntity(
        id = "m_pay_card",
        date = today,
        type = "CREDIT_PAYMENT",
        amount = 2000.0,
        accountId = "acc_debit",
        toAccountId = "acc_card",
        title = "Abono TDC",
        category = "Deudas / MSI"
      )
    )
    val goals = listOf(
      GoalEntity(id = "g1", name = "Emergencia", target = 50000.0, saved = 0.0, deadline = "2027-12-31")
    )

    val m = FinancialEngine.computeMetrics(
      accounts = accounts,
      movements = movements,
      obligations = emptyList(),
      budgets = emptyList(),
      goals = goals
    )

    // CORREGIDO EN AUDITORÍA BANCARIA:
    // 1. CREDIT_PAYMENT ($2,000) hacia una tarjeta CREDIT se registra en debtPaymentsM ($2,000)
    //    pero NO se duplica en expM ni en byCat porque los consumos en tarjeta ya cuentan como EXPENSE.
    //    Por tanto, expM = $100.00 (solo el gasto de café) y byCat contiene 1 categoría.
    assertEquals(100.0, m.expM, 0.001)
    assertEquals(2000.0, m.debtPaymentsM, 0.001)
    assertEquals(1, m.byCat.size)

    // 2. savingsRate = ((incM - expM) / incM) * 100 = ((10000 - 100) / 10000) * 100 = 99.0%
    //    freeCashflowRate = ((incM - expM - savM) / incM) * 100 = 89.0%
    //    y explicitGoalSavingsRate = (savM / incM) * 100 = 10.0%
    assertEquals(99.0, m.savingsRate, 0.001)
    assertEquals(89.0, m.freeCashflowRate, 0.001)
    assertEquals(10.0, m.explicitGoalSavingsRate, 0.001)

    // 3. emergencyMonths usa promedio histórico de gastos de los últimos 3 meses:
    //    (2100 + 2100 + 100) / 3 = 4300 / 3 -> 30000 / (4300 / 3) = 20.9302 meses (topeado en 36.0)
    val expectedAvgExp = (2100.0 + 2100.0 + 100.0) / 3.0
    assertEquals(30000.0 / expectedAvgExp, m.emergencyMonths, 0.01)
    assertTrue(m.emergencyMonths <= 36.0)

    // 4. interestMonthly nominal = 500.0 y interestAnnualEffective es interés compuesto (10000 * ((1+0.05)^12 - 1) ≈ 7958.56)
    assertEquals(500.0, m.interestMonthly, 0.001)
    assertTrue("Tasa anual efectiva compuesta para 60% nominal debe ser ~79.58%", m.interestAnnualEffective > 7950.0)
  }

  @Test
  fun baseline_periodKey_and_nextDueDate_verifiesCorrectedPhase2Behavior() {
    val obBimonthly = ObligationEntity(
      id = "ob_bi",
      title = "Luz CFE",
      type = "EXPENSE",
      category = "Servicios",
      amount = 850.0,
      frequency = "BIMONTHLY",
      dayOfMonth = 31,
      anchorMonth = 2 // Creada en febrero -> vence en meses pares (feb, abr, jun...)
    )

    // CORREGIDO EN FASE 2:
    // periodKey bimestral anclado al mes de creación (anchorMonth=2 agrupa feb/mar en el mismo bimestre y abr/may en el siguiente)
    assertEquals(
      FinancialEngine.periodKey(obBimonthly, "2026-02-15"),
      FinancialEngine.periodKey(obBimonthly, "2026-03-15")
    )
    assertTrue(
      FinancialEngine.periodKey(obBimonthly, "2026-02-15") !=
        FinancialEngine.periodKey(obBimonthly, "2026-04-15")
    )

    // CORREGIDO EN FASE 2:
    // resolveEffectiveDayOfMonth usa YearMonth.lengthOfMonth() (día 31 en enero/marzo -> 31, en febrero -> 28/29, en abril -> 30)
    assertEquals(31, FinancialEngine.resolveEffectiveDayOfMonth(2026, 1, 31))
    assertEquals(28, FinancialEngine.resolveEffectiveDayOfMonth(2026, 2, 31))
    assertEquals(29, FinancialEngine.resolveEffectiveDayOfMonth(2024, 2, 31))
    assertEquals(30, FinancialEngine.resolveEffectiveDayOfMonth(2026, 4, 31))
  }

  @Test
  fun baseline_suggestBudgets_verifiesCorrected100PercentSum() {
    // CORREGIDO EN FASE 2:
    // SUGGESTED_BUDGET_PERCENTAGES suma exactamente 100% (50% Necesidades + 30% Gustos + 20% Ahorro y Deuda)
    val sumPct = FinancialEngine.SUGGESTED_BUDGET_PERCENTAGES.sumOf { it.second }.toDouble()
    assertEquals(100.0, sumPct, 0.001)
  }

  @Test
  fun baseline_applyMovementBalanceInternal_rejectsMissingTargetAccountAtomically() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val dao = db.dao()

    dao.upsertAccount(
      AccountEntity(
        id = "acc_origin",
        name = "Cuenta Origen",
        type = "DEBIT",
        balance = 5000.0
      )
    )

    // CORREGIDO EN FASE 2:
    // Transferencia hacia una cuenta destino inexistente lanza AccountingValidationException
    // y NO debita la cuenta origen (el saldo permanece intacto en $5,000.00).
    try {
      dao.addMovementTransaction(
        MovementEntity(
          id = "mov_bad_transfer",
          date = "2026-11-07",
          type = "TRANSFER",
          amount = 1000.0,
          accountId = "acc_origin",
          toAccountId = "acc_inexistente",
          title = "Transferencia huérfana",
          category = "Transferencia"
        )
      )
      fail("Debió lanzar AccountingValidationException cuando la cuenta destino no existe")
    } catch (expected: AccountingValidationException) {
      assertTrue(expected.message!!.contains("destino"))
    }

    val originAfter = dao.getAccountById("acc_origin")!!
    val missingDest = dao.getAccountById("acc_inexistente")
    assertEquals(5000.0, originAfter.balance, 0.001)
    assertNull(missingDest)

    db.close()
  }
}
