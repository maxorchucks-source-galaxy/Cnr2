package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.CopilotMessageEntity
import com.example.data.local.CopilotSessionEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.BackupAndAiHelper
import com.example.domain.FinancialEngine
import com.example.ui.components.CopilotMarkdownParser
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Suite de pruebas matemáticas y de integridad para v6.1.4:
 * 1. Caso exacto Stori TDC ($4,300 límite, $0 corriente, 5 MSI = $2,181.29 -> Uso 51%, Disp $2,118.71).
 * 2. Combinación saldo corriente + múltiples MSI sin duplicación ni intereses falsos sobre MSI.
 * 3. Confirmación de pago MSI con saldo corriente en $0.00 y reversión exacta al borrar movimiento.
 * 4. Confirmación de pago MSI con saldo corriente > $0.00 sin doble descuento.
 * 5. No duplicación entre TDC y créditos departamentales/préstamos + ecuación de Patrimonio Neto.
 * 6. Filtrado histórico de movimientos por cuenta, año y mes.
 * 7. Optimización de tokens del Copiloto IA (Ahorro < Normal < Detallado) y prioridad Libre / Neutro.
 * 8. Parser Markdown nativo (negritas, cursivas, tachado, código en línea, encabezados y viñetas).
 * 9. Migración auditada Room v5 -> v6 y persistencia de sesiones/mensajes del Copiloto.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MathAndCopilotV614Test {

  private fun buildInMemoryDb(): FlujoControlDatabase {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    return Room.inMemoryDatabaseBuilder(ctx, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
  }

  @Test
  fun storiTdc_realWorldScreenshotScenario_msiOccupiesCreditLineWithoutDuplication() {
    val stori = AccountEntity(
      id = "acc_stori",
      name = "Stori tdc",
      bankName = "Stori",
      type = "CREDIT",
      balance = 0.0,
      creditLimit = 4300.0,
      cutoffDay = 12,
      paymentDueDay = 4,
      catAnual = 99.9,
      apr = 99.9,
      color = "#2E6F40"
    )
    val obligations = listOf(
      ObligationEntity(
        id = "ob_cut",
        title = "Corte de tarjeta: Stori tdc",
        type = "DEBT_INSTALLMENT",
        category = "Deudas / MSI",
        amount = 0.0,
        frequency = "MONTHLY",
        dayOfMonth = 12,
        linkedAccountId = "acc_stori",
        isCutoffNotice = true
      ),
      ObligationEntity(
        id = "ob_pay",
        title = "Pago tarjeta Stori tdc",
        type = "DEBT_INSTALLMENT",
        category = "Deudas / MSI",
        amount = 0.0,
        frequency = "MONTHLY",
        dayOfMonth = 4,
        linkedAccountId = "acc_stori",
        isCutoffNotice = false
      ),
      ObligationEntity(
        id = "msi_1",
        title = "Amazon meses",
        type = "DEBT_INSTALLMENT",
        category = "Deudas / MSI",
        amount = 42.19,
        frequency = "MONTHLY",
        dayOfMonth = 2,
        totalInstallments = 9,
        paidInstallments = 3,
        linkedAccountId = "acc_stori"
      ),
      ObligationEntity(
        id = "msi_2",
        title = "Amazon meses 2",
        type = "DEBT_INSTALLMENT",
        category = "Deudas / MSI",
        amount = 95.91,
        frequency = "MONTHLY",
        dayOfMonth = 2,
        totalInstallments = 6,
        paidInstallments = 3,
        linkedAccountId = "acc_stori"
      ),
      ObligationEntity(
        id = "msi_3",
        title = "Amazon meses 3",
        type = "DEBT_INSTALLMENT",
        category = "Deudas / MSI",
        amount = 142.67,
        frequency = "MONTHLY",
        dayOfMonth = 2,
        totalInstallments = 9,
        paidInstallments = 3,
        linkedAccountId = "acc_stori"
      ),
      ObligationEntity(
        id = "msi_4",
        title = "Amazon meses 4",
        type = "DEBT_INSTALLMENT",
        category = "Deudas / MSI",
        amount = 128.15,
        frequency = "MONTHLY",
        dayOfMonth = 2,
        totalInstallments = 9,
        paidInstallments = 5,
        linkedAccountId = "acc_stori"
      ),
      ObligationEntity(
        id = "msi_5",
        title = "Amazon meses 5",
        type = "DEBT_INSTALLMENT",
        category = "Deudas / MSI",
        amount = 67.95,
        frequency = "MONTHLY",
        dayOfMonth = 2,
        totalInstallments = 9,
        paidInstallments = 5,
        linkedAccountId = "acc_stori"
      )
    )

    val bd = FinancialEngine.computeCreditCardDebtBreakdown(stori, obligations)
    // Suma mensual exacta: 42.19 + 95.91 + 142.67 + 128.15 + 67.95 = 476.87 (47687 centavos)
    assertEquals(47687L, bd.msiMonthlyChargeCents)
    // Suma restante exacta: 6*42.19 + 3*95.91 + 6*142.67 + 4*128.15 + 4*67.95 = 2181.29 (218129 centavos)
    assertEquals(218129L, bd.msiRemainingCents)
    assertEquals(0L, bd.revolvingBalanceCents)
    assertEquals(218129L, bd.totalDebtCents)
    // Disponible exacto: 4300.00 - 2181.29 = 2118.71 (211871 centavos)
    assertEquals(211871L, bd.availableCreditCents)
    assertEquals(5, bd.activeMsiCount)
    assertEquals(51, bd.displayUtilizationPct.roundToInt())

    val metrics = FinancialEngine.computeMetrics(
      accounts = listOf(stori),
      movements = emptyList(),
      obligations = obligations,
      budgets = emptyList(),
      goals = emptyList()
    )
    assertEquals(2181.29, metrics.debtCards, 0.001)
    assertEquals(0.0, metrics.debtCardsRevolving, 0.001)
    assertEquals(2181.29, metrics.debtCardsMsi, 0.001)
    assertEquals(2181.29, metrics.debt, 0.001)
    assertEquals(-2181.29, metrics.netWorth, 0.001)
    assertEquals(51, metrics.displayUtilization.roundToInt())
    // MSI es 0% de interés -> no debe generar interés mensual sobre saldo MSI
    assertEquals(0.0, metrics.interestMonthly, 0.001)
  }

  @Test
  fun revolvingPlusMultipleMsi_sumExactWithoutDuplicatingRevolvingBalance() {
    val card = AccountEntity(
      id = "acc_bbva",
      name = "BBVA Azul",
      type = "CREDIT",
      balance = 1000.0, // Saldo corriente
      creditLimit = 10000.0,
      apr = 60.0
    )
    val obligations = listOf(
      ObligationEntity(
        id = "msi_a",
        title = "Monitor MSI",
        type = "DEBT_INSTALLMENT",
        category = "Compras",
        amount = 250.0,
        frequency = "MONTHLY",
        dayOfMonth = 5,
        totalInstallments = 6,
        paidInstallments = 4, // 2 cuotas restantes = $500
        linkedAccountId = "acc_bbva"
      ),
      ObligationEntity(
        id = "msi_b",
        title = "Teclado MSI",
        type = "DEBT_INSTALLMENT",
        category = "Compras",
        amount = 100.0,
        frequency = "MONTHLY",
        dayOfMonth = 5,
        totalInstallments = 3,
        paidInstallments = 0, // 3 cuotas restantes = $300
        linkedAccountId = "acc_bbva"
      ),
      ObligationEntity(
        id = "msi_done",
        title = "Compra terminada",
        type = "DEBT_INSTALLMENT",
        category = "Compras",
        amount = 200.0,
        frequency = "MONTHLY",
        dayOfMonth = 5,
        totalInstallments = 3,
        paidInstallments = 3,
        done = true,
        linkedAccountId = "acc_bbva"
      ),
      ObligationEntity(
        id = "cut_notice",
        title = "Corte de tarjeta: BBVA Azul",
        type = "DEBT_INSTALLMENT",
        category = "Deudas / MSI",
        amount = 999.0,
        frequency = "MONTHLY",
        dayOfMonth = 15,
        totalInstallments = 12,
        paidInstallments = 0,
        isCutoffNotice = true,
        linkedAccountId = "acc_bbva"
      )
    )

    val bd = FinancialEngine.computeCreditCardDebtBreakdown(card, obligations)
    assertEquals(100000L, bd.revolvingBalanceCents)
    assertEquals(80000L, bd.msiRemainingCents)
    assertEquals(180000L, bd.totalDebtCents) // $1,000 + $800 = $1,800 exacto
    assertEquals(820000L, bd.availableCreditCents) // $10,000 - $1,800 = $8,200 exacto
    assertEquals(18.0, bd.displayUtilizationPct, 0.001)

    val m = FinancialEngine.computeMetrics(listOf(card), emptyList(), obligations, emptyList(), emptyList())
    assertEquals(1800.0, m.debtCards, 0.001)
    // Interés simple mensual solo sobre $1,000 corriente al 60% anual -> 1000 * 0.60 / 12 = $50.00
    assertEquals(50.0, m.interestMonthly, 0.001)
  }

  @Test
  fun confirmMsiInstallmentOnCreditCard_withZeroRevolving_succeedsAndPreservesNetWorth() = runBlocking {
    val db = buildInMemoryDb()
    val dao = db.dao()

    val debit = AccountEntity(id = "acc_deb", name = "Débito", type = "DEBIT", balance = 10000.0)
    val tdc = AccountEntity(id = "acc_tdc", name = "Stori tdc", type = "CREDIT", balance = 0.0, creditLimit = 4300.0)
    val msi = ObligationEntity(
      id = "ob_msi_1",
      title = "Amazon meses",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amount = 100.0,
      frequency = "MONTHLY",
      dayOfMonth = 2,
      totalInstallments = 6,
      paidInstallments = 2, // Restan 4 = $400
      linkedAccountId = "acc_tdc"
    )
    dao.upsertAccounts(listOf(debit, tdc))
    dao.upsertObligation(msi)

    val beforeMetrics = FinancialEngine.computeMetrics(
      accounts = dao.getAllAccountsList(),
      movements = dao.getAllMovementsList(),
      obligations = dao.getAllObligationsList(),
      budgets = emptyList(),
      goals = emptyList()
    )
    assertEquals(10000.0, beforeMetrics.liquid, 0.001)
    assertEquals(400.0, beforeMetrics.debt, 0.001)
    assertEquals(9600.0, beforeMetrics.netWorth, 0.001)

    // Confirmar cuota 3/6 con saldo corriente de la tarjeta en $0.00
    val payMov = MovementEntity(
      id = "mov_msi_3",
      date = "2026-11-20",
      type = "CREDIT_PAYMENT",
      amount = 100.0,
      accountId = "acc_deb",
      toAccountId = "acc_tdc",
      title = "Amazon meses (Abono cuota)",
      category = "Deudas / MSI",
      obligationId = "ob_msi_1"
    )
    val updatedOb = msi.copy(
      paidInstallments = 3,
      lastPaidKey = FinancialEngine.periodKey(msi, "2026-11-20"),
      done = false
    )
    dao.confirmObligationTransaction(payMov, updatedOb)

    val afterMetrics = FinancialEngine.computeMetrics(
      accounts = dao.getAllAccountsList(),
      movements = dao.getAllMovementsList(),
      obligations = dao.getAllObligationsList(),
      budgets = emptyList(),
      goals = emptyList()
    )
    // Liquidez baja $100, deuda MSI baja $100, saldo corriente queda intacto en $0, patrimonio neto invariante ($9,600)
    assertEquals(9900.0, afterMetrics.liquid, 0.001)
    assertEquals(0L, dao.getAccountById("acc_tdc")!!.balanceCents)
    assertEquals(300.0, afterMetrics.debtCardsMsi, 0.001)
    assertEquals(300.0, afterMetrics.debt, 0.001)
    assertEquals(9600.0, afterMetrics.netWorth, 0.001)
    assertEquals(4000.0, afterMetrics.creditCardBreakdowns["acc_tdc"]!!.availableCredit, 0.001)

    // Eliminar movimiento revierte exactamente liquidez, cuotas y deuda MSI
    dao.deleteMovementTransaction("mov_msi_3")
    val revertedMetrics = FinancialEngine.computeMetrics(
      accounts = dao.getAllAccountsList(),
      movements = dao.getAllMovementsList(),
      obligations = dao.getAllObligationsList(),
      budgets = emptyList(),
      goals = emptyList()
    )
    assertEquals(10000.0, revertedMetrics.liquid, 0.001)
    assertEquals(400.0, revertedMetrics.debt, 0.001)
    assertEquals(9600.0, revertedMetrics.netWorth, 0.001)
    assertEquals(2, dao.getObligationById("ob_msi_1")!!.paidInstallments)

    db.close()
  }

  @Test
  fun confirmMsiInstallmentOnCreditCard_withNonZeroRevolving_neverDoubleSubtractsRevolving() = runBlocking {
    val db = buildInMemoryDb()
    val dao = db.dao()

    val debit = AccountEntity(id = "acc_deb", name = "Nómina", type = "DEBIT", balance = 10000.0)
    val tdc = AccountEntity(id = "acc_tdc", name = "TDC Oro", type = "CREDIT", balance = 1000.0, creditLimit = 5000.0)
    val msi = ObligationEntity(
      id = "ob_msi_last",
      title = "Audífonos MSI",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amount = 150.0,
      frequency = "MONTHLY",
      dayOfMonth = 10,
      totalInstallments = 4,
      paidInstallments = 3, // Última cuota restante = $150
      linkedAccountId = "acc_tdc"
    )
    dao.upsertAccounts(listOf(debit, tdc))
    dao.upsertObligation(msi)

    val before = FinancialEngine.computeMetrics(dao.getAllAccountsList(), emptyList(), dao.getAllObligationsList(), emptyList(), emptyList())
    assertEquals(1150.0, before.debtCards, 0.001) // 1000 corriente + 150 MSI
    assertEquals(8850.0, before.netWorth, 0.001)

    val payMov = MovementEntity(
      id = "mov_msi_final",
      date = "2026-11-20",
      type = "CREDIT_PAYMENT",
      amount = 150.0,
      accountId = "acc_deb",
      toAccountId = "acc_tdc",
      title = "Audífonos MSI (Abono cuota)",
      category = "Deudas / MSI",
      obligationId = "ob_msi_last"
    )
    dao.confirmObligationTransaction(
      payMov,
      msi.copy(paidInstallments = 4, lastPaidKey = FinancialEngine.periodKey(msi, "2026-11-20"), done = true)
    )

    // El saldo corriente DEBE seguir exactamente en $1,000.00 (no $850.00!)
    assertEquals(100000L, dao.getAccountById("acc_tdc")!!.balanceCents)
    val after = FinancialEngine.computeMetrics(dao.getAllAccountsList(), dao.getAllMovementsList(), dao.getAllObligationsList(), emptyList(), emptyList())
    assertEquals(9850.0, after.liquid, 0.001)
    assertEquals(1000.0, after.debtCardsRevolving, 0.001)
    assertEquals(0.0, after.debtCardsMsi, 0.001)
    assertEquals(1000.0, after.debtCards, 0.001)
    assertEquals(8850.0, after.netWorth, 0.001) // Invariante exacta!

    db.close()
  }

  @Test
  fun departmentalCreditAndLoans_neverDoubleCountObligations_andGlobalNetWorthHolds() {
    val accounts = listOf(
      AccountEntity(id = "c1", name = "Efectivo", type = "CASH", balance = 5000.0),
      AccountEntity(id = "d1", name = "Débito", type = "DEBIT", balance = 12000.0),
      AccountEntity(id = "t1", name = "TDC", type = "CREDIT", balance = 1200.0, creditLimit = 10000.0),
      AccountEntity(id = "dep1", name = "Liverpool", type = "DEPARTMENTAL_CREDIT", balance = 6500.0, totalOriginal = 10000.0, monthlyPayment = 650.0),
      AccountEntity(id = "loan1", name = "Préstamo Auto", type = "LOAN", balance = 3500.0, totalOriginal = 12000.0)
    )
    val obligations = listOf(
      ObligationEntity(
        id = "msi_tdc",
        title = "Celular MSI",
        type = "DEBT_INSTALLMENT",
        category = "Compras",
        amount = 200.0,
        frequency = "MONTHLY",
        dayOfMonth = 5,
        totalInstallments = 6,
        paidInstallments = 2, // 4 * 200 = $800 MSI TDC
        linkedAccountId = "t1"
      ),
      ObligationEntity(
        id = "dep_cuota",
        title = "Mensualidad Liverpool",
        type = "DEBT_INSTALLMENT",
        category = "Crédito departamental",
        amount = 650.0,
        frequency = "MONTHLY",
        dayOfMonth = 15,
        totalInstallments = 10,
        paidInstallments = 0, // NO debe duplicarse sobre dep1.balance ($6,500)
        linkedAccountId = "dep1"
      )
    )
    val goals = listOf(
      GoalEntity(id = "g1", name = "Emergencia", target = 10000.0, saved = 2500.0, deadline = "2027-12-31")
    )

    val m = FinancialEngine.computeMetrics(accounts, emptyList(), obligations, emptyList(), goals)
    assertEquals(17000.0, m.liquid, 0.001)
    assertEquals(1200.0, m.debtCardsRevolving, 0.001)
    assertEquals(800.0, m.debtCardsMsi, 0.001)
    assertEquals(2000.0, m.debtCards, 0.001)
    assertEquals(10000.0, m.debtLoans, 0.001) // 6500 + 3500 exacto, cero duplicación
    assertEquals(12000.0, m.debt, 0.001) // 2000 + 10000 exacto
    assertEquals(7500.0, m.netWorth, 0.001) // 17000 - 12000 + 2500 = 7500 exacto
  }

  @Test
  fun accountMovementHistory_yearAndMonthFiltering_isAccurate() {
    val movs = listOf(
      MovementEntity(id = "m1", date = "2026-11-18", type = "EXPENSE", amount = 250.0, accountId = "acc_stori", title = "Café", category = "Alimentación"),
      MovementEntity(id = "m2", date = "2026-11-02", type = "CREDIT_PAYMENT", amount = 142.67, accountId = "acc_deb", toAccountId = "acc_stori", title = "Abono MSI", category = "Deudas / MSI"),
      MovementEntity(id = "m3", date = "2026-08-14", type = "EXPENSE", amount = 500.0, accountId = "acc_stori", title = "Super", category = "Alimentación"),
      MovementEntity(id = "m4", date = "2025-12-20", type = "EXPENSE", amount = 900.0, accountId = "acc_stori", title = "Regalo", category = "Compras"),
      MovementEntity(id = "m5", date = "2026-11-10", type = "EXPENSE", amount = 100.0, accountId = "other_acc", title = "Ajeno", category = "Otros")
    )

    val years = FinancialEngine.extractAccountMovementYears(movs, "acc_stori")
    assertEquals(listOf(2026, 2025), years)

    val nov2026 = FinancialEngine.filterAccountMovementsByYearMonth(movs, "acc_stori", year = 2026, month = 11)
    assertEquals(2, nov2026.size)
    assertEquals(listOf("m1", "m2"), nov2026.map { it.id })

    val all2026 = FinancialEngine.filterAccountMovementsByYearMonth(movs, "acc_stori", year = 2026, month = null)
    assertEquals(3, all2026.size)

    val all2025 = FinancialEngine.filterAccountMovementsByYearMonth(movs, "acc_stori", year = 2025, month = null)
    assertEquals(1, all2025.size)
    assertEquals("m4", all2025.first().id)
  }

  @Test
  fun copilotTokenSavingModes_reduceTokens_andLibreNeutralPriorityWorks() {
    val metrics = FinancialEngine.computeMetrics(
      accounts = listOf(
        AccountEntity(id = "d1", name = "Débito", type = "DEBIT", balance = 15000.0),
        AccountEntity(id = "t1", name = "Stori", type = "CREDIT", balance = 0.0, creditLimit = 4300.0)
      ),
      movements = emptyList(),
      obligations = listOf(
        ObligationEntity(
          id = "o1",
          title = "Amazon",
          type = "DEBT_INSTALLMENT",
          category = "Compras",
          amount = 200.0,
          frequency = "MONTHLY",
          dayOfMonth = 2,
          totalInstallments = 6,
          paidInstallments = 1,
          linkedAccountId = "t1"
        )
      ),
      budgets = emptyList(),
      goals = emptyList()
    )

    val ecoCtx = BackupAndAiHelper.buildMinimalAiContext(
      question = "¿Cómo voy?",
      priority = BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
      metrics = metrics,
      tokenMode = BackupAndAiHelper.AiTokenMode.ECONOMY
    )
    val normalCtx = BackupAndAiHelper.buildMinimalAiContext(
      question = "¿Cómo voy?",
      priority = BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
      metrics = metrics,
      tokenMode = BackupAndAiHelper.AiTokenMode.NORMAL
    )
    val detailedCtx = BackupAndAiHelper.buildMinimalAiContext(
      question = "¿Cómo voy?",
      priority = BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
      metrics = metrics,
      tokenMode = BackupAndAiHelper.AiTokenMode.DETAILED
    )

    assertTrue("Modo Ahorro debe ser más compacto que Normal", ecoCtx.length < normalCtx.length)
    assertTrue("Modo Normal debe ser más compacto que Detallado", normalCtx.length < detailedCtx.length)
    assertTrue(
      "Tokens estimados Ahorro < Normal < Detallado",
      BackupAndAiHelper.estimateTokens(ecoCtx) < BackupAndAiHelper.estimateTokens(normalCtx) &&
        BackupAndAiHelper.estimateTokens(normalCtx) < BackupAndAiHelper.estimateTokens(detailedCtx)
    )
    assertTrue("Prioridad Libre/Neutro debe indicar modo objetivo sin sesgo", ecoCtx.contains("Modo Libre/Neutro"))
    assertTrue(BackupAndAiHelper.isNeutralPriority(BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL))
    assertFalse(BackupAndAiHelper.isNeutralPriority("Salir de deudas (Método Avalancha)"))
    assertTrue(BackupAndAiHelper.AiTokenMode.ECONOMY.maxOutputTokens < BackupAndAiHelper.AiTokenMode.NORMAL.maxOutputTokens)
    assertTrue(BackupAndAiHelper.AiTokenMode.NORMAL.maxOutputTokens < BackupAndAiHelper.AiTokenMode.DETAILED.maxOutputTokens)
  }

  @Test
  fun copilotMarkdownParser_parsesBoldItalicStrikethroughCodeHeadingsAndBullets() {
    val md = """
      ## Diagnóstico
      - Tu saldo es **${'$'}2,181.29** en *MSI* y ~~${'$'}0.00~~ en `Stori`
    """.trimIndent()

    val parsed = CopilotMarkdownParser.parse(md)
    assertTrue(parsed.text.contains("Diagnóstico"))
    assertTrue(parsed.text.contains("• "))
    assertFalse("No debe dejar marcadores ** crudos", parsed.text.contains("**"))
    assertFalse("No debe dejar marcadores ~~ crudos", parsed.text.contains("~~"))
    assertFalse("No debe dejar backticks crudos", parsed.text.contains("`"))

    assertTrue("Debe contener estilo negrita", parsed.spanStyles.any { it.item.fontWeight == FontWeight.ExtraBold })
    assertTrue("Debe contener estilo cursiva", parsed.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
    assertTrue("Debe contener estilo tachado", parsed.spanStyles.any { it.item.textDecoration == TextDecoration.LineThrough })
    assertTrue("Debe contener estilo monoespaciado", parsed.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })
  }

  @Test
  fun migrationV5ToV6_preservesAllFinancialDataAndPersistsCopilotSessions(): Unit = runBlocking {
    assertTrue(BuildConfig.VERSION_CODE >= 10)
    val versionParts = BuildConfig.VERSION_NAME.split(".").mapNotNull { it.toIntOrNull() }
    assertTrue("VERSION_NAME debe ser 6.2.0 o superior (actual=${BuildConfig.VERSION_NAME})", versionParts.size >= 3 && (versionParts[0] > 6 || (versionParts[0] == 6 && versionParts[1] >= 2)))
    val schema6 = java.io.File("schemas/com.example.data.local.FlujoControlDatabase/6.json")
      .takeIf { it.exists() }
      ?: java.io.File("app/schemas/com.example.data.local.FlujoControlDatabase/6.json")
    assertTrue("El esquema Room 6.json debe existir en el proyecto", schema6.exists())
    assertTrue(schema6.readText(Charsets.UTF_8).contains("\"version\": 6"))

    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbName = "test_v5_to_v6_${System.nanoTime()}.db"
    val dbFile = context.getDatabasePath(dbName)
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

    legacy.execSQL("INSERT INTO accounts VALUES ('a1','Stori tdc','Stori','CREDIT',0,NULL,NULL,430000,12,4,NULL,9990,9990,'#2E6F40',NULL,'ACTIVE')")
    legacy.execSQL("INSERT INTO movements VALUES ('m1','2026-11-18','EXPENSE',15000,'a1',NULL,'Café','Alimentación',NULL,NULL,NULL)")
    legacy.version = 5
    legacy.close()

    val migrated = Room.databaseBuilder(context, FlujoControlDatabase::class.java, dbName)
      .addMigrations(FlujoControlDatabase.MIGRATION_5_6, FlujoControlDatabase.MIGRATION_6_7, FlujoControlDatabase.MIGRATION_7_8)
      .allowMainThreadQueries()
      .build()

    val dao = migrated.dao()
    assertEquals(1, dao.getAllAccountsList().size)
    assertEquals(430000L, dao.getAccountById("a1")!!.creditLimitCents)
    assertEquals(15000L, dao.getAllMovementsList().first().amountCents)

    val session = CopilotSessionEntity(
      id = "sess_1",
      title = "Análisis Stori MSI",
      tokenMode = "ECONOMY",
      createdAt = 1000L,
      updatedAt = 1000L
    )
    dao.upsertCopilotSession(session)
    dao.insertCopilotMessage(
      CopilotMessageEntity(
        id = "msg_1",
        sessionId = "sess_1",
        role = "user",
        text = "¿Cuánto uso tengo en Stori?",
        timestamp = "12:00",
        hasImage = false,
        estimatedTokens = 7,
        createdAt = 1001L
      )
    )
    dao.renameCopilotSession("sess_1", "Plan Stori 2026", 2000L)

    val loadedSession = dao.getCopilotSessionById("sess_1")
    assertNotNull(loadedSession)
    assertEquals("Plan Stori 2026", loadedSession!!.title)
    assertEquals(1, dao.getCopilotMessagesForSessionList("sess_1").size)

    dao.deleteCopilotSessionWithMessagesTransaction("sess_1")
    assertEquals(0, dao.getAllCopilotSessionsList().size)
    assertEquals(0, dao.getCopilotMessagesForSessionList("sess_1").size)

    migrated.close()
    context.deleteDatabase(dbName)
    Unit
  }
}
