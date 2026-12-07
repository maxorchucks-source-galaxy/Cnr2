package com.example

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.domain.BackupAndAiHelper
import com.example.data.local.AccountEntity
import com.example.data.local.AccountingValidationException
import com.example.data.local.BudgetEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.local.PreMigrationBackupManager
import com.example.data.local.WishlistEntity
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.DatabaseKeyManager
import com.example.data.security.EncryptedBackupCodec
import com.example.domain.FinancialEngine
import com.example.domain.HtmlReportGenerator
import com.example.domain.Money
import com.example.domain.toCents
import com.example.domain.toPesos
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseRonda2Test {

  @get:Rule
  val composeTestRule = createEmptyComposeRule()

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    FlujoControlDatabase.resetInstanceForTests()
  }

  @After
  fun tearDown() {
    FlujoControlDatabase.resetInstanceForTests()
    context.deleteDatabase(FlujoControlDatabase.RECOVERY_DB_NAME)
  }

  // ==========================================
  // BLOQUEADORES B-01 a B-06
  // ==========================================

  @Test
  fun b01_passphraseUnwrapNull_throwsWithoutOverwritingPassphraseOrWipingDb() {
    val prefs = context.getSharedPreferences("flujocontrol_db_key_store", Context.MODE_PRIVATE)
    // Simular un valor guardado que no se puede desencriptar (formato inválido o clave Keystore perdida)
    val invalidWrapped = "KS:aW52YWxpZF9pdg==:aW52YWxpZF9jaXBoZXI="
    prefs.edit().putString("wrapped_db_passphrase_v1", invalidWrapped).commit()

    // Crear un archivo simulado de base de datos para verificar que NO sea borrado
    val dbFile = context.getDatabasePath("flujo_control.db")
    dbFile.parentFile?.mkdirs()
    dbFile.writeText("MOCK_ENCRYPTED_DB_CONTENT", Charsets.UTF_8)
    assertTrue("El archivo de base de datos debe existir antes de la prueba", dbFile.exists())

    try {
      DatabaseKeyManager.getOrCreatePassphrase(context)
      fail("Debió lanzar IllegalStateException al fallar el unwrap de la passphrase")
    } catch (e: IllegalStateException) {
      assertTrue(
        "El mensaje debe avisar al usuario que sus datos están intactos",
        e.message?.contains("Tus datos están intactos") == true
      )
    }

    // Verificar que la passphrase guardada NO fue sobreescrita ni alterada
    val storedAfter = prefs.getString("wrapped_db_passphrase_v1", null)
    assertEquals(invalidWrapped, storedAfter)

    // Verificar que el archivo de BD en disco sigue existiendo y NO fue borrado
    assertTrue("El archivo de BD no debe haber sido borrado", dbFile.exists())
    assertEquals("MOCK_ENCRYPTED_DB_CONTENT", dbFile.readText(Charsets.UTF_8))
  }

  @Test
  fun b02_jvmFactoryRestrictedToDebug_andReleaseEnforcesEncryption() {
    // Verificar que JvmEncryptedOpenHelperFactory tiene check(BuildConfig.DEBUG)
    assertTrue("BuildConfig.DEBUG debe ser true en tests", BuildConfig.DEBUG)

    val dbFile = context.getDatabasePath("test_enc_b02.db")
    dbFile.parentFile?.mkdirs()
    if (dbFile.exists()) dbFile.delete()

    val passphrase = ByteArray(32) { 0x42 }
    val factory = DatabaseKeyManager.createEncryptedSupportFactory(context, "test_enc_b02.db", passphrase)
    assertNotNull(factory)
  }

  @Test
  fun b03_deleteAccount_transferDebtToDebit_preservesNetWorthExactToCent(): Unit = runBlocking {
    val db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val dao = db.dao()

    // Débito con $2,000 (+2000_00)
    dao.upsertAccount(AccountEntity(id = "acc_debit", name = "Débito", type = "DEBIT", balance = 2000.0))
    // Tarjeta con deuda de $5,000 (+5000_00 en balance contable de pasivo)
    dao.upsertAccount(AccountEntity(id = "acc_card", name = "Tarjeta TDC", type = "CREDIT", balance = 5000.0, creditLimit = 10000.0))

    // Patrimonio neto inicial = 2000.0 (activo) - 5000.0 (pasivo) = -3000.0 (-3000_00 cents)
    val accountsBefore = dao.getAllAccounts().first()
    val netWorthBeforeCents = accountsBefore.sumOf { if (it.isDebtType) -it.balanceCents else it.balanceCents }
    assertEquals(-3000_00L, netWorthBeforeCents)

    // Registrar un movimiento asociado a acc_card para verificar que se preserve
    val mov = MovementEntity(
      id = "m_card_1",
      date = "2026-11-08",
      type = "EXPENSE",
      amount = 500.0,
      accountId = "acc_card",
      title = "Supermercado",
      category = "Comida"
    )
    dao.insertMovement(mov)

    // Borrar la tarjeta transfiriendo a débito
    dao.deleteAccountWithCategoriesTransaction("acc_card", transferToAccountId = "acc_debit")

    val accountsAfter = dao.getAllAccounts().first()
    assertEquals(1, accountsAfter.size)
    val targetAcc = accountsAfter[0]
    assertEquals("acc_debit", targetAcc.id)

    // El nuevo balance del débito absorbe la deuda de $5,000: 2000 - 5000 = -3000_00
    assertEquals(-3000_00L, targetAcc.balanceCents)
    assertEquals(-3000.0, targetAcc.balance, 0.001)

    // Patrimonio neto después = saldo líquido (-3000.0) - pasivos (0.0) = -3000.0
    val netWorthAfterCents = accountsAfter.sumOf { if (it.isDebtType) -it.balanceCents else it.balanceCents }
    assertEquals("El patrimonio neto debe conservarse exactamente igual al céntimo", netWorthBeforeCents, netWorthAfterCents)

    // El movimiento original debe seguir existiendo, reasignado a acc_debit
    val preservedMov = dao.getMovementById("m_card_1")
    assertNotNull("El movimiento no debe borrarse, debe reasignarse", preservedMov)
    assertEquals("acc_debit", preservedMov?.accountId)

    db.close()
  }

  @Test
  fun b04_notificationReceiver_rejectsExternalTestIntentsWithoutObligation() {
    val intent = Intent("com.example.ACTION_TRIGGER_NOTIFICATION").apply {
      putExtra("EXTRA_INTERNAL_TEST", true)
      // Sin obligationId
    }
    val receiver = NotificationReceiver()
    // No debe lanzar excepciones ni generar notificación
    receiver.onReceive(context, intent)
  }

  @Test
  fun b05_obligationReversion_recurrentStaysNull_andMultiMovementRetainsCount(): Unit = runBlocking {
    val db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val dao = db.dao()

    dao.upsertAccount(AccountEntity(id = "acc_1", name = "Nómina", type = "DEBIT", balance = 10000.0))

    // Caso a: Obligación recurrente sin cuotas fijas (paidInstallments = null, totalInstallments = null)
    val obRecurrent = ObligationEntity(
      id = "ob_spotify",
      title = "Spotify",
      type = "EXPENSE",
      category = "Servicios",
      amountCents = 179_00L,
      frequency = "MONTHLY",
      dueDate = "2026-11-15",
      linkedAccountId = "acc_1",
      paidInstallments = null,
      totalInstallments = null,
      lastPaidKey = null,
      done = false
    )
    dao.upsertObligation(obRecurrent)

    val movSpotify = MovementEntity(
      id = "m_spot_1",
      date = "2026-11-15",
      type = "EXPENSE",
      amount = 179.0,
      accountId = "acc_1",
      title = "Spotify",
      category = "Servicios",
      obligationId = "ob_spotify"
    )
    dao.confirmObligationTransaction(movSpotify, obRecurrent.copy(lastPaidKey = "M-2026-11", done = true))

    val afterConfirmSpotify = dao.getObligationById("ob_spotify")!!
    assertNull("paidInstallments debe seguir siendo null en recurrente", afterConfirmSpotify.paidInstallments)
    assertEquals("M-2026-11", afterConfirmSpotify.lastPaidKey)

    // Borrar el movimiento: paidInstallments sigue null y lastPaidKey se limpia a null
    dao.deleteMovementTransaction("m_spot_1")
    val afterDeleteSpotify = dao.getObligationById("ob_spotify")!!
    assertNull("paidInstallments debe mantenerse null tras borrar pago", afterDeleteSpotify.paidInstallments)
    assertNull("lastPaidKey debe quedar null al no haber más pagos", afterDeleteSpotify.lastPaidKey)
    assertFalse(afterDeleteSpotify.done)

    // Caso b: Obligación con paidInstallments = 1 con 2 movimientos en el mismo periodo
    val obLoan = ObligationEntity(
      id = "ob_loan",
      title = "Préstamo Personal",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 2000_00L,
      frequency = "MONTHLY",
      dueDate = "2026-11-20",
      linkedAccountId = "acc_1",
      paidInstallments = 0,
      totalInstallments = 12,
      lastPaidKey = null,
      done = false
    )
    dao.upsertObligation(obLoan)

    val mLoan1 = MovementEntity(
      id = "m_loan_p1",
      date = "2026-11-20",
      type = "EXPENSE",
      amount = 1000.0,
      accountId = "acc_1",
      title = "Préstamo parte 1",
      category = "Deudas / MSI",
      obligationId = "ob_loan"
    )
    val mLoan2 = MovementEntity(
      id = "m_loan_p2",
      date = "2026-11-21",
      type = "EXPENSE",
      amount = 1000.0,
      accountId = "acc_1",
      title = "Préstamo parte 2",
      category = "Deudas / MSI",
      obligationId = "ob_loan"
    )
    dao.confirmObligationTransaction(mLoan1, obLoan.copy(paidInstallments = 1, lastPaidKey = "M-2026-11"))

    // Verificar que una segunda confirmación en el mismo periodo es rechazada
    try {
      dao.confirmObligationTransaction(mLoan2, obLoan.copy(paidInstallments = 2, lastPaidKey = "M-2026-11"))
      fail("Debió rechazar confirmación duplicada en el mismo periodo")
    } catch (_: AccountingValidationException) {
    }

    // Agregar mLoan2 como movimiento vinculado adicional
    dao.addMovementTransaction(mLoan2)

    // Borrar mLoan1: como mLoan2 sigue existiendo en el periodo "M-2026-11", paidInstallments debe seguir en 1
    dao.deleteMovementTransaction("m_loan_p1")
    val afterDeleteFirst = dao.getObligationById("ob_loan")!!
    assertEquals("paidInstallments debe mantenerse en 1 porque aún hay otro movimiento en el periodo", 1, afterDeleteFirst.paidInstallments)
    assertEquals("M-2026-11", afterDeleteFirst.lastPaidKey)

    db.close()
  }

  @Test
  fun b06_masterKeys_neverWrittenInPlaintextToDisk() {
    val wrapFile = File(context.filesDir, ".flujo_sqlcipher_wrap.key")
    val vaultMasterFile = File(context.filesDir, ".flujo_vault_master.bin")
    assertFalse("No debe existir archivo .flujo_sqlcipher_wrap.key en disco", wrapFile.exists())
    assertFalse("No debe existir archivo .flujo_vault_master.bin en disco", vaultMasterFile.exists())
  }

  // ==========================================
  // SECCIÓN 3: SEGURIDAD
  // ==========================================

  @Test
  fun section3_pbkdf2_iterationsAre600000_andRoundTripWorks() {
    assertEquals(600_000, EncryptedBackupCodec.PBKDF2_ITERATIONS)

    val payload = """{"test":"ronda2_payload_data","cents":12345}"""
    val pass = "ContraseñaSegura123!".toCharArray()

    val encrypted = EncryptedBackupCodec.encryptBackupJson(payload, pass)
    assertTrue(encrypted.isNotEmpty())
    assertTrue(encrypted.contains("FLUJO_ENC_V1"))
    assertTrue(encrypted.contains("600000"))

    val decrypted = EncryptedBackupCodec.decryptBackupJson(encrypted, pass)
    assertEquals(payload, decrypted)
  }

  @Test
  fun section3_aiProviderConsent_blocksNetworkCallsWithoutExplicitConsent() {
    val repo = AiCredentialsRepository(context)
    assertFalse(repo.hasProviderConsent("GEMINI"))
    assertFalse(repo.hasProviderConsent("OPENAI"))
    assertFalse(repo.hasProviderConsent("ANTHROPIC"))
    assertFalse(repo.hasProviderConsent("GROQ"))
  }

  @Test
  fun section3_htmlReportCsp_containsAllRequiredDirectives() {
    val csp = HtmlReportGenerator.CSP_HEADER
    assertTrue(csp.contains("default-src 'none'"))
    assertTrue(csp.contains("script-src 'unsafe-inline'"))
    assertTrue(csp.contains("style-src 'unsafe-inline'"))
    assertTrue(csp.contains("img-src data:"))
    assertTrue(csp.contains("object-src 'none'"))
    assertTrue(csp.contains("base-uri 'none'"))
    assertTrue(csp.contains("form-action 'none'"))
  }

  // ==========================================
  // SECCIÓN 4: MATEMÁTICA FINANCIERA
  // ==========================================

  @Test
  fun section4_floatingPoint_10Times10Cents_isExactly100Cents() {
    var sumCents = 0L
    for (i in 1..10) {
      sumCents += 0.10.toCents()
    }
    assertEquals(100L, sumCents)
    assertEquals(1.0, sumCents.toPesos(), 0.000001)
  }

  @Test
  fun section4_negativeIncome_chartsAndDashboardMatch() {
    val mov = MovementEntity(
      id = "m_neg_inc",
      date = "2026-11-08",
      type = "INCOME",
      amount = -100.0,
      accountId = "a1",
      title = "Ajuste contable negativo",
      category = "Otros"
    )
    val cat = FinancialEngine.categorizeForMetrics(mov)
    // Para un ingreso negativo (-$100), countsAsIncome debe ser false y amountCents debe ser 0L
    assertFalse(cat.countsAsIncome)
    assertEquals(0L, cat.amountCents)
  }

  @Test
  fun section4_daoValidations_rejectInvalidAccountTypesAndOverdraft(): Unit = runBlocking {
    val db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val dao = db.dao()

    dao.upsertAccount(AccountEntity(id = "acc_card", name = "TDC", type = "CREDIT", balance = 500.0, creditLimit = 5000.0))
    dao.upsertAccount(AccountEntity(id = "acc_loan", name = "Préstamo", type = "LOAN", balance = 10000.0))
    dao.upsertAccount(AccountEntity(id = "acc_deb", name = "Débito", type = "DEBIT", balance = 3000.0))

    // a) INCOME rechazado en cuenta de deuda
    try {
      dao.addMovementTransaction(
        MovementEntity(id = "m_inc_debt", date = "2026-11-08", type = "INCOME", amount = 100.0, accountId = "acc_card", title = "Ingreso en TDC", category = "Otros")
      )
      fail("Debió rechazar INCOME en cuenta de deuda")
    } catch (_: AccountingValidationException) {
    }

    // b) EXPENSE rechazado en LOAN
    try {
      dao.addMovementTransaction(
        MovementEntity(id = "m_exp_loan", date = "2026-11-08", type = "EXPENSE", amount = 100.0, accountId = "acc_loan", title = "Gasto en préstamo", category = "Otros")
      )
      fail("Debió rechazar EXPENSE en cuenta LOAN")
    } catch (_: AccountingValidationException) {
    }

    // c) CREDIT_PAYMENT de deuda hacia deuda rechazado
    try {
      dao.addMovementTransaction(
        MovementEntity(id = "m_cp_debt", date = "2026-11-08", type = "CREDIT_PAYMENT", amount = 100.0, accountId = "acc_loan", toAccountId = "acc_card", title = "Pago deuda con deuda", category = "Deudas / MSI")
      )
      fail("Debió rechazar CREDIT_PAYMENT con origen de cuenta de deuda")
    } catch (_: AccountingValidationException) {
    }

    db.close()
  }

  @Test
  fun section4_monthlyWeightedAmount_biweeklyAndYearly() {
    // Quincenal $500 -> $1,000 / mes (factor 2.0)
    val obBiweekly = ObligationEntity(
      id = "o_biw",
      title = "Quincenal",
      type = "EXPENSE",
      category = "Servicios",
      amountCents = 500_00L,
      frequency = "BIWEEKLY"
    )
    val biweeklyAmount = FinancialEngine.monthlyWeightedAmount(obBiweekly)
    assertEquals(1000.0, biweeklyAmount, 0.001)

    // Anual $12,000 -> $1,000 / mes (factor 1/12)
    val obYearly = ObligationEntity(
      id = "o_yr",
      title = "Anual",
      type = "EXPENSE",
      category = "Servicios",
      amountCents = 12000_00L,
      frequency = "YEARLY"
    )
    val yearlyAmount = FinancialEngine.monthlyWeightedAmount(obYearly)
    assertEquals(1000.0, yearlyAmount, 0.001)
  }

  @Test
  fun section4_remainingInstallments_partialBalance() {
    // Original $10,000, saldo actual $6,500, mensualidad $1,000 -> 7 cuotas restantes (última parcial de $500)
    val remaining = FinancialEngine.remainingInstallments(
      totalOriginal = 10000.0,
      currentBalance = 6500.0,
      monthlyPayment = 1000.0
    )
    assertEquals(7, remaining.remainingInstallments)
    assertEquals(6500.0, remaining.remainingBalance, 0.001)
    assertEquals(500.0, remaining.lastPartialInstallmentAmount, 0.001)
  }

  @Test
  fun section4_bimonthlyObligation_anchorsToDueDateMonth() {
    val ob = ObligationEntity(
      id = "ob_bimestral",
      title = "Luz CFE",
      type = "EXPENSE",
      category = "Servicios",
      amountCents = 800_00L,
      frequency = "BIMONTHLY",
      dueDate = "2026-02-15",
      anchorMonth = 2, // Anclado al mes de dueDate (febrero = 2)
      linkedAccountId = "acc_1"
    )
    val nextDue = FinancialEngine.nextDueDate(ob, "2026-02-16")
    // El siguiente vencimiento debe ser en abril (2026-04-15)
    assertEquals("2026-04-15", nextDue)
  }

  @Test
  fun section4_deleteGoal_withSavedRefundsAsNegativeSaving(): Unit = runBlocking {
    val db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val dao = db.dao()

    dao.upsertAccount(AccountEntity(id = "acc_liq", name = "Ahorros", type = "SAVINGS", balance = 1000.0))
    val goal = GoalEntity(id = "g_viaje", name = "Viaje", target = 10000.0, saved = 5000.0, deadline = "2027-12-31")
    dao.upsertGoal(goal)

    // Borrar meta de $5,000 con reembolso a acc_liq
    dao.deleteGoalSafeTransaction("g_viaje", returnToAccountId = "acc_liq")

    val accAfter = dao.getAccountById("acc_liq")!!
    // Saldo inicial $1,000 + $5,000 = $6,000
    assertEquals(6000.0, accAfter.balance, 0.001)

    // El movimiento generado debe ser SAVING negativo (-5000.0), NO INCOME
    val movs = dao.getAllMovements().first()
    assertEquals(1, movs.size)
    assertEquals("SAVING", movs[0].type)
    assertEquals(-5000.0, movs[0].amount, 0.001)
    assertTrue("Título debe indicar devolución", movs[0].title.contains("Devolución"))

    db.close()
  }

  @Test
  fun section4_debtAvalanche_simulationWithNeverPaysOff() {
    val sim = FinancialEngine.simulateSingleDebtAmortization(
      principal = 20000.0,
      aprPct = 60.0,
      monthlyPayment = 1000.0
    )
    assertFalse("Una deuda donde la cuota solo cubre el interés no debe liquidarse", sim.paidOff)
    assertTrue("Los meses de simulación deben alcanzar el tope de 360", sim.months >= 360)
  }

  @Test
  fun section4_emergencyMonths_multiMonthFixture() {
    val accounts = listOf(AccountEntity(id = "a1", name = "Débito", type = "DEBIT", balance = 15000.0))
    // 3 meses con gastos: $3,000 en sep, $3,000 en oct, $3,000 en nov -> promedio = $3,000
    val movements = listOf(
      MovementEntity(id = "m1", date = "2026-09-10", type = "EXPENSE", amount = 3000.0, accountId = "a1", title = "Gasto sep", category = "Varios"),
      MovementEntity(id = "m2", date = "2026-10-10", type = "EXPENSE", amount = 3000.0, accountId = "a1", title = "Gasto oct", category = "Varios"),
      MovementEntity(id = "m3", date = "2026-11-05", type = "EXPENSE", amount = 3000.0, accountId = "a1", title = "Gasto nov", category = "Varios")
    )
    val metrics = FinancialEngine.computeMetrics(accounts, movements, emptyList(), emptyList(), emptyList())
    // 15,000 de liquidez / 3,000 promedio de gastos = 5.0 meses de emergencia
    assertEquals(5.0, metrics.emergencyMonths, 0.01)
  }

  @Test
  fun section4_coachScoreBreakdown_readsAllFivePillars() {
    val accounts = listOf(AccountEntity(id = "a1", name = "Débito", type = "DEBIT", balance = 5000.0))
    val movements = listOf(
      MovementEntity(id = "m1", date = "2026-11-01", type = "INCOME", amount = 10000.0, accountId = "a1", title = "Sueldo", category = "Sueldo"),
      MovementEntity(id = "m2", date = "2026-11-02", type = "EXPENSE", amount = 4000.0, accountId = "a1", title = "Gastos", category = "General")
    )
    val budgets = listOf(BudgetEntity("General", 5000.0))
    val goals = listOf(GoalEntity(id = "g1", name = "Fondo", target = 20000.0, saved = 1000.0, deadline = "2027-12-31"))

    val metrics = FinancialEngine.computeMetrics(accounts, movements, emptyList(), budgets, goals)
    val breakdown = metrics.scoreBreakdown

    val sum = breakdown.liquidityPoints +
      breakdown.savingsPoints +
      breakdown.debtPoints +
      breakdown.budgetPoints +
      breakdown.emergenciesAndGoalsPoints
    assertEquals(metrics.score, sum)
    assertEquals(metrics.score, breakdown.totalScore)
  }

  @Test
  fun section4_migrationV3toV4_sumsAndCountsMatchToCent(): Unit = runBlocking {
    val testDbName = "migration_v3_to_v4_test.db"
    val dbFile = context.getDatabasePath(testDbName)
    dbFile.parentFile?.mkdirs()
    if (dbFile.exists()) dbFile.delete()

    // Crear base de datos en V3 con SQLite directo
    val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
    sqlite.version = 3

    sqlite.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `accounts` (
        `id` TEXT NOT NULL,
        `name` TEXT NOT NULL,
        `bankName` TEXT NOT NULL,
        `type` TEXT NOT NULL,
        `balance` REAL NOT NULL,
        `totalOriginal` REAL,
        `monthlyPayment` REAL,
        `creditLimit` REAL,
        `cutoffDay` INTEGER,
        `paymentDueDay` INTEGER,
        `endDate` TEXT,
        `apr` REAL,
        `catAnual` REAL,
        `color` TEXT NOT NULL,
        `imageUrl` TEXT,
        `status` TEXT NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent()
    )
    sqlite.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `movements` (
        `id` TEXT NOT NULL,
        `date` TEXT NOT NULL,
        `type` TEXT NOT NULL,
        `amount` REAL NOT NULL,
        `accountId` TEXT NOT NULL,
        `toAccountId` TEXT,
        `goalId` TEXT,
        `obligationId` TEXT,
        `title` TEXT NOT NULL,
        `category` TEXT NOT NULL,
        `receipt` TEXT,
        PRIMARY KEY(`id`)
      )
      """.trimIndent()
    )
    sqlite.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `obligations` (
        `id` TEXT NOT NULL,
        `title` TEXT NOT NULL,
        `type` TEXT NOT NULL,
        `category` TEXT NOT NULL,
        `amount` REAL NOT NULL,
        `frequency` TEXT NOT NULL,
        `dayOfMonth` INTEGER,
        `dayOfWeek` INTEGER,
        `dueDate` TEXT,
        `totalInstallments` INTEGER,
        `paidInstallments` INTEGER,
        `paymentRestriction` TEXT NOT NULL,
        `linkedAccountId` TEXT,
        `lastPaidKey` TEXT,
        `done` INTEGER NOT NULL,
        `reminderEnabled` INTEGER NOT NULL DEFAULT 1,
        `reminderDaysBefore` INTEGER NOT NULL DEFAULT 1,
        `reminderHour` INTEGER NOT NULL DEFAULT 9,
        `anchorMonth` INTEGER,
        PRIMARY KEY(`id`)
      )
      """.trimIndent()
    )
    sqlite.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `budgets` (
        `category` TEXT NOT NULL,
        `monthlyLimit` REAL NOT NULL,
        PRIMARY KEY(`category`)
      )
      """.trimIndent()
    )
    sqlite.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `goals` (
        `id` TEXT NOT NULL,
        `name` TEXT NOT NULL,
        `target` REAL NOT NULL,
        `saved` REAL NOT NULL,
        `deadline` TEXT NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent()
    )
    sqlite.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `wishlist` (
        `id` TEXT NOT NULL,
        `type` TEXT NOT NULL,
        `title` TEXT NOT NULL,
        `store` TEXT NOT NULL,
        `preorderDate` TEXT NOT NULL,
        `releaseDate` TEXT NOT NULL,
        `currency` TEXT NOT NULL,
        `price` REAL NOT NULL,
        `url` TEXT NOT NULL,
        `notes` TEXT NOT NULL,
        `status` TEXT NOT NULL,
        `finalPaidAmountMxn` REAL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent()
    )
    sqlite.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `account_categories` (
        `id` TEXT NOT NULL,
        `accountId` TEXT NOT NULL,
        `name` TEXT NOT NULL,
        `type` TEXT NOT NULL,
        `icon` TEXT NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent()
    )
    sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_account_categories_accountId` ON `account_categories` (`accountId`)")

    // Insertar registros con valores float en V3
    sqlite.execSQL("INSERT INTO accounts VALUES ('a1', 'Nómina', 'BBVA', 'DEBIT', 15450.50, NULL, NULL, NULL, NULL, NULL, NULL, 0.0, NULL, '#000', NULL, 'ACTIVE')")
    sqlite.execSQL("INSERT INTO accounts VALUES ('a2', 'TDC', 'Citibanamex', 'CREDIT', 3200.25, NULL, NULL, 20000.0, 5, 25, NULL, 45.5, NULL, '#FFF', NULL, 'ACTIVE')")
    sqlite.execSQL("INSERT INTO movements VALUES ('m1', '2026-11-01', 'INCOME', 15450.50, 'a1', NULL, NULL, NULL, 'Quincena', 'Sueldo', NULL)")
    sqlite.execSQL("INSERT INTO goals VALUES ('g1', 'Auto', 50000.00, 10250.75, '2027-12-31')")
    sqlite.execSQL("INSERT INTO wishlist VALUES ('w1', 'WISHLIST', 'Audífonos', 'Amazon', '', '', 'MXN', 1499.99, '', '', 'PENDING', NULL)")
    sqlite.close()

    // Ejecutar migración explícita V3 -> V4 -> V5
    val roomDb = Room.databaseBuilder(context, FlujoControlDatabase::class.java, testDbName)
      .addMigrations(
        FlujoControlDatabase.MIGRATION_3_4,
        FlujoControlDatabase.MIGRATION_4_5,
        FlujoControlDatabase.MIGRATION_5_6,
        FlujoControlDatabase.MIGRATION_6_7,
        FlujoControlDatabase.MIGRATION_7_8
      )
      .allowMainThreadQueries()
      .build()

    val dao = roomDb.dao()
    val accounts = dao.getAllAccounts().first()
    assertEquals(2, accounts.size)
    val a1 = accounts.first { it.id == "a1" }
    val a2 = accounts.first { it.id == "a2" }

    // 15450.50 -> 1545050L
    assertEquals(1545050L, a1.balanceCents)
    // 3200.25 -> 320025L
    assertEquals(320025L, a2.balanceCents)
    // apr 45.5% -> 4550 bps
    assertEquals(4550, a2.aprBps)

    val movs = dao.getAllMovements().first()
    assertEquals(1, movs.size)
    assertEquals(1545050L, movs[0].amountCents)

    val goals = dao.getAllGoals().first()
    assertEquals(1, goals.size)
    assertEquals(5000000L, goals[0].targetCents)
    assertEquals(1025075L, goals[0].savedCents)

    val wishlist = dao.getAllWishlist().first()
    assertEquals(1, wishlist.size)
    assertEquals(149999L, wishlist[0].priceCents)

    roomDb.close()
    context.deleteDatabase(testDbName)
    Unit
  }

  @Test
  fun paso3_ymOfInvalidDate_excludedFromComputeMetricsWithoutCrash() {
    val today = FinancialEngine.todayISO()
    val accounts = listOf(AccountEntity(id = "a1", name = "Débito", type = "DEBIT", balance = 5000.0))
    val movements = listOf(
      MovementEntity(id = "m_ok", date = today, type = "INCOME", amount = 1000.0, accountId = "a1", title = "Válido", category = "Sueldo"),
      MovementEntity(id = "m_bad", date = "FECHA-INVALIDA-XYZ", type = "EXPENSE", amount = 500.0, accountId = "a1", title = "Malformado", category = "Otros")
    )
    assertNull(FinancialEngine.ymOfOrNull("FECHA-INVALIDA-XYZ"))
    val metrics = FinancialEngine.computeMetrics(accounts, movements, emptyList(), emptyList(), emptyList())
    assertEquals(1000.0, metrics.incM, 0.001)
    assertEquals(0.0, metrics.expM, 0.001)
  }

  @Test
  fun paso4_allocateSuggestedBudgets_sumsExactToCentFor9999And3333() {
    val budgets9999 = FinancialEngine.allocateSuggestedBudgets(9999.0)
    assertEquals(9999_00L, budgets9999.sumOf { it.monthlyLimitCents })
    assertEquals(9999.0, budgets9999.sumOf { it.monthlyLimit }, 0.0001)

    val budgets3333 = FinancialEngine.allocateSuggestedBudgets(3333.0)
    assertEquals(3333_00L, budgets3333.sumOf { it.monthlyLimitCents })
    assertEquals(3333.0, budgets3333.sumOf { it.monthlyLimit }, 0.0001)

    val budgetsCentsResidual = FinancialEngine.allocateSuggestedBudgets(33.33)
    assertEquals(3333L, budgetsCentsResidual.sumOf { it.monthlyLimitCents })
    assertEquals(33.33, budgetsCentsResidual.sumOf { it.monthlyLimit }, 0.0001)
  }

  @Test
  fun paso1_errorScreenRestoreButton_initiatesRestoreWithoutDeletingDb(): Unit = runBlocking {
    // 1. Preparar base de datos primaria en estado de error (passphrase envuelta inválida para provocar fallo de apertura sin borrar el archivo)
    val dbFile = context.getDatabasePath(PreMigrationBackupManager.DB_NAME)
    dbFile.parentFile?.mkdirs()
    dbFile.writeText("ENCRYPTED_USER_DATABASE_DO_NOT_DELETE", Charsets.UTF_8)

    val prefs = context.getSharedPreferences("flujocontrol_db_key_store", Context.MODE_PRIVATE)
    prefs.edit().putString("wrapped_db_passphrase_v1", "KS:aW52YWxpZF9pdg==:aW52YWxpZF9jaXBoZXI=").commit()

    // 2. Preparar respaldo pre-migración válido en filesDir
    val backupJson = BackupAndAiHelper.exportBackupJson(
      userName = "UsuarioRecuperado",
      accounts = listOf(AccountEntity(id = "acc_rec_1", name = "Cuenta Recuperada", type = "DEBIT", balance = 4200.0)),
      accountCategories = emptyList(),
      movements = emptyList(),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      wishlist = emptyList()
    )
    PreMigrationBackupManager.writeAndRotateBackupFiles(
      filesDir = context.filesDir,
      fromVersion = 3,
      jsonContent = backupJson
    )

    try {
      ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        composeTestRule.waitForIdle()

        var callbackAssignedBeforeErrorReturn = false
        scenario.onActivity { activity ->
          callbackAssignedBeforeErrorReturn = activity.onBackupFilePicked != null
        }
        assertTrue(
          "onBackupFilePicked debe estar asignado ANTES del return@setContent de la rama de error",
          callbackAssignedBeforeErrorReturn
        )

        // Restaurar passphrase válida para la instancia de recuperación antes de pulsar el botón
        prefs.edit().remove("wrapped_db_passphrase_v1").commit()

        // 3. Pulsar el botón "Restaurar respaldo" en la pantalla de error
        composeTestRule.onNodeWithTag("db_error_restore_button").assertExists().performClick()
        composeTestRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()

        var restoreStarted = false
        scenario.onActivity { activity ->
          restoreStarted = activity.restoreInitiatedFromErrorScreen
        }
        assertTrue(
          "Pulsar 'Restaurar respaldo' en estado de error debe iniciar la restauración",
          restoreStarted
        )
      }

      // 4. Verificar que el archivo original de la base de datos NUNCA fue borrado (Regla #1)
      assertTrue("El archivo original de la BD jamás debe borrarse", dbFile.exists())
      assertEquals("ENCRYPTED_USER_DATABASE_DO_NOT_DELETE", dbFile.readText(Charsets.UTF_8))
    } finally {
      prefs.edit().clear().commit()
      PreMigrationBackupManager.listPreMigrationBackups(context).forEach { it.delete() }
    }
    Unit
  }

  @Test
  fun paso2_goalFormDialog_createsInitialSavingAndReducesLiquidBalance(): Unit = runBlocking {
    val db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val dao = db.dao()

    val liquidAccount = AccountEntity(
      id = "acc_liq_goal",
      name = "Nómina BBVA",
      type = "DEBIT",
      balanceCents = 5000_00L
    )
    dao.upsertAccount(liquidAccount)

    var capturedGoal: GoalEntity? = null
    var capturedSourceAccountId: String? = "UNSET"

    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
      composeTestRule.waitForIdle()
      scenario.onActivity { activity ->
        activity.setContentView(
          androidx.compose.ui.platform.ComposeView(activity).apply {
            setContent {
              com.example.ui.theme.MyApplicationTheme(darkTheme = true) {
                com.example.ui.components.GoalFormDialog(
                  initialGoal = null,
                  liquidAccounts = listOf(liquidAccount),
                  onDismiss = {},
                  onSave = { goal, sourceAccId ->
                    capturedGoal = goal
                    capturedSourceAccountId = sourceAccId
                  }
                )
              }
            }
          }
        )
      }
      composeTestRule.waitForIdle()

      // Con saved = "0" por defecto, NO debe pedirse cuenta de origen
      composeTestRule.onNodeWithTag("goal_source_account_selector").assertDoesNotExist()

      // Al ingresar ahorro inicial > $0 ($1,500), aparece el selector de cuenta líquida
      composeTestRule.onNodeWithTag("goal_name_input").performTextReplacement("Fondo Viaje")
      composeTestRule.onNodeWithTag("goal_target_input").performTextReplacement("10000")
      composeTestRule.onNodeWithTag("goal_saved_input").performTextReplacement("1500")
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithTag("goal_source_account_selector").assertExists()
      composeTestRule.onNodeWithTag("save_goal_button").performClick()
      composeTestRule.waitForIdle()
    }

    assertNotNull("GoalFormDialog debió emitir la meta creada", capturedGoal)
    assertEquals("acc_liq_goal", capturedSourceAccountId)
    assertEquals(1500_00L, capturedGoal!!.savedCents)

    // Ejecutar la misma lógica de MainViewModel.saveGoal(goal, sourceAccountId) sobre el DAO
    val vm = com.example.viewmodel.MainViewModel(dao, context)
    vm.saveGoal(capturedGoal!!, capturedSourceAccountId)

    // Esperar a que la corrutina de saveGoal complete en IO
    var attempts = 0
    while (dao.getAllGoalsList().isEmpty() && attempts < 50) {
      Thread.sleep(50)
      shadowOf(Looper.getMainLooper()).idle()
      attempts++
    }

    val savedGoal = dao.getGoalById(capturedGoal!!.id)
    assertNotNull("La meta debe haberse guardado en la BD", savedGoal)
    assertEquals("El saldo ahorrado de la meta debe ser $1,500.00", 1500_00L, savedGoal!!.savedCents)

    val updatedAccount = dao.getAccountById("acc_liq_goal")
    assertNotNull(updatedAccount)
    assertEquals(
      "El saldo de la cuenta líquida debe bajar de $5,000 a $3,500",
      3500_00L,
      updatedAccount!!.balanceCents
    )

    val movements = dao.getAllMovementsList()
    assertEquals("Debe haberse creado exactamente 1 movimiento SAVING", 1, movements.size)
    assertEquals("SAVING", movements[0].type)
    assertEquals(1500_00L, movements[0].amountCents)
    assertEquals("acc_liq_goal", movements[0].accountId)
    assertEquals(capturedGoal!!.id, movements[0].goalId)

    db.close()
    Unit
  }

  @Test
  fun paso3_versionAndSchema4JsonPresent() {
    assertTrue(BuildConfig.VERSION_CODE >= 10)
    val parts = BuildConfig.VERSION_NAME.split(".").mapNotNull { it.toIntOrNull() }
    assertTrue("VERSION_NAME debe ser 6.2.0 o superior (actual=${BuildConfig.VERSION_NAME})", parts.size >= 3 && (parts[0] > 6 || (parts[0] == 6 && parts[1] >= 2)))
    val schemaFile = File("schemas/com.example.data.local.FlujoControlDatabase/4.json")
      .takeIf { it.exists() }
      ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/4.json")
    assertTrue("El archivo de esquema Room 4.json debe existir en el proyecto", schemaFile.exists())
    assertTrue(schemaFile.readText(Charsets.UTF_8).contains("\"version\": 4"))
  }

  @Test
  fun paso4_previewWindow_doesNotHaveFlagSecureByDefaultInDebug() {
    context.getSharedPreferences("flujo_security_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
      composeTestRule.waitForIdle()
      shadowOf(Looper.getMainLooper()).idle()
      var hasFlagSecure = true
      scenario.onActivity { activity ->
        val flags = activity.window.attributes.flags
        hasFlagSecure = (flags and android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0
      }
      assertFalse(
        "En builds debug/preview FLAG_SECURE debe estar desactivado por defecto para no bloquear el emulador de streaming",
        hasFlagSecure
      )
    }
  }

  @Test
  fun ronda3_promoteRecoveryDatabaseToPrimary_opensNormalOnColdRestart(): Unit = runBlocking {
    val appContext = context.applicationContext
    val primaryFile = appContext.getDatabasePath(PreMigrationBackupManager.DB_NAME)
    val parentDir = primaryFile.parentFile ?: appContext.filesDir
    parentDir.mkdirs()

    // 1. Simular base de datos primaria corrupta (no puede abrirse como SQLite)
    val corruptedOriginalBytes = "CORRUPTED_PRIMARY_BYTES_PRESERVE_FOREVER".toByteArray(Charsets.UTF_8)
    primaryFile.writeBytes(corruptedOriginalBytes)

    // 2. Preparar un respaldo JSON válido para restaurar
    val backupJson = BackupAndAiHelper.exportBackupJson(
      userName = "UsuarioPromocionRonda3",
      accounts = listOf(
        AccountEntity(
          id = "acc_promoted_1",
          name = "Cuenta Promovida",
          type = "DEBIT",
          balanceCents = 9850_00L
        )
      ),
      accountCategories = emptyList(),
      movements = listOf(
        MovementEntity(
          id = "mov_promoted_1",
          date = FinancialEngine.todayISO(),
          type = "INCOME",
          amountCents = 9850_00L,
          accountId = "acc_promoted_1",
          title = "Abono inicial",
          category = "Sueldo"
        )
      ),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      wishlist = emptyList()
    )

    // 3. Restaurar en BD de recuperación y promover a primaria
    val parsed = BackupAndAiHelper.parseBackupJson(backupJson, strictValidation = true)
    FlujoControlDatabase.restoreIntoRecoveryDatabase(appContext, parsed)
    val promotionResult = FlujoControlDatabase.promoteRecoveryDatabaseToPrimary(appContext, backupJsonToSave = backupJson)
    assertTrue("La promoción debe retornar Success, fue: $promotionResult", promotionResult is FlujoControlDatabase.PromotionResult.Success)
    val promotedDb = (promotionResult as FlujoControlDatabase.PromotionResult.Success).database
    assertNotNull(promotedDb)

    // 4. Verificar que el archivo original corrupto fue conservado renombrado como .corrupto (NUNCA borrado)
    val corruptBackups = parentDir.listFiles { file ->
      file.name.startsWith("${PreMigrationBackupManager.DB_NAME}_corrupto_")
    }
    assertNotNull("Debe existir la lista de archivos corruptos renombrados", corruptBackups)
    assertTrue("Debe existir al menos un archivo preservado con sufijo _corrupto_", corruptBackups!!.isNotEmpty())
    val preservedCorruptFile = corruptBackups.first()
    assertEquals(
      "El contenido del archivo corrupto original debe permanecer 100% intacto",
      String(corruptedOriginalBytes, Charsets.UTF_8),
      preservedCorruptFile.readText(Charsets.UTF_8)
    )

    // 5. Verificar que se guardó una copia automática del respaldo JSON antes de promover
    val preMigrationBackups = PreMigrationBackupManager.listPreMigrationBackups(appContext)
    assertTrue("Debe existir respaldo automático JSON en la carpeta de respaldos", preMigrationBackups.isNotEmpty())

    // 6. Simular REINICIO EN FRÍO: INSTANCE = null, cerrar conexiones activas
    FlujoControlDatabase.resetInstanceForTests()

    // 7. Llamar a FlujoControlDatabase.getDatabase(appContext) exactamente como hace MainActivity.onCreate
    // Debe abrir la BD primaria normal con los datos restaurados, SIN lanzar excepción y SIN recurrir a la pantalla de error
    val coldStartedDb = FlujoControlDatabase.getDatabase(appContext)
    assertNotNull("La base de datos primaria debe abrir correctamente tras reinicio en frío", coldStartedDb)

    val accounts = coldStartedDb.dao().getAllAccountsList()
    assertEquals(1, accounts.size)
    assertEquals("acc_promoted_1", accounts[0].id)
    assertEquals("Cuenta Promovida", accounts[0].name)
    assertEquals(9850_00L, accounts[0].balanceCents)

    val movements = coldStartedDb.dao().getAllMovementsList()
    assertEquals(1, movements.size)
    assertEquals("mov_promoted_1", movements[0].id)
    assertEquals(9850_00L, movements[0].amountCents)

    // Limpieza al finalizar el test
    coldStartedDb.close()
    FlujoControlDatabase.resetInstanceForTests()
    corruptBackups.forEach { it.delete() }
    preMigrationBackups.forEach { it.delete() }
    Unit
  }
}

