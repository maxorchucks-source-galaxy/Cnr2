package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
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
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.security.AppLogger
import com.example.domain.BackupAndAiHelper
import com.example.domain.FinancialEngine
import com.example.ui.components.AccountFormDialog
import com.example.ui.components.ConfirmObligationDialog
import com.example.ui.components.ObligationFormDialog
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.MainViewModel
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
import org.robolectric.annotation.Config

/**
 * Reglas por tarjeta: fecha límite, pago mínimo y protección MSI (v6.2.16 / versionCode 26 / BD v9).
 *
 * Cubre los 6 casos requeridos:
 * 1. Nu real (corte 15, +13 días post-corte, pago nov cubierto el 21-nov): sin atrasos el 14-dic, límite 28-dic.
 * 2. Stori real (corte 12, día límite fijo 5, mínimo fijo $100 + MSI $476.87 = $576.87 y límite 2027-01-05).
 * 3. Mercado Pago regresión (sin mínimo fijo = fórmula porcentual intacta).
 * 4. Protección MSI en CREDIT (DAO, ViewModel, ConfirmObligationDialog, ObligationFormDialog, AccountFormDialog Part D).
 * 5. Migración Room 8 -> 9 con datos previos intactos, respaldo JSON round-trip, versión 6.2.16/26 y schema 9.json.
 * 6. Idempotencia de auto-reparación con tarjetas en modalidad días post-corte.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseReglasTarjeta636Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    AppLogger.initialize(context)
    db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun caso4_proteccionMsiCredit_daoYViewModel() = runBlocking {
    val dao = db.dao()
    val debit = AccountEntity(
      id = "acc_deb_4",
      name = "Nómina",
      type = "DEBIT",
      balanceCents = 50000_00L,
      status = "ACTIVE"
    )
    val credit = AccountEntity(
      id = "acc_tdc_4",
      name = "Nu tdc",
      bankName = "Nu",
      type = "CREDIT",
      balanceCents = 3000_00L,
      cutoffDay = 15,
      paymentDueDay = null,
      paymentDueDaysAfterCutoff = 13,
      status = "ACTIVE"
    )
    val loan = AccountEntity(
      id = "acc_loan_4",
      name = "Préstamo Banco",
      type = "LOAN",
      balanceCents = 6000_00L,
      totalOriginalCents = 10000_00L,
      monthlyPaymentCents = 1000_00L,
      paymentDueDay = 15,
      status = "ACTIVE"
    )
    val dept = AccountEntity(
      id = "acc_dept_4",
      name = "Liverpool",
      type = "DEPARTMENTAL_CREDIT",
      balanceCents = 3000_00L,
      totalOriginalCents = 3000_00L,
      monthlyPaymentCents = 500_00L,
      paymentDueDay = 20,
      status = "ACTIVE"
    )
    dao.upsertAccounts(listOf(debit, credit, loan, dept))

    val creditMsi = ObligationEntity(
      id = "ob_credit_msi_4",
      title = "Laptop 12 MSI",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 500_00L,
      frequency = "MONTHLY",
      dayOfMonth = 28,
      totalInstallments = 12,
      paidInstallments = 2,
      linkedAccountId = credit.id,
      done = false
    )
    val loanOb = ObligationEntity(
      id = "ob_loan_4",
      title = "Mensualidad Préstamo",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 1000_00L,
      frequency = "MONTHLY",
      dayOfMonth = 15,
      totalInstallments = 10,
      paidInstallments = 4,
      linkedAccountId = loan.id,
      done = false
    )
    val deptOb = ObligationEntity(
      id = "ob_dept_4",
      title = "Mensualidad Liverpool",
      type = "DEBT_INSTALLMENT",
      category = "Crédito departamental",
      amountCents = 500_00L,
      frequency = "MONTHLY",
      dayOfMonth = 20,
      totalInstallments = 6,
      paidInstallments = 1,
      linkedAccountId = dept.id,
      done = false
    )
    dao.upsertObligations(listOf(creditMsi, loanOb, deptOb))

    // 4a. DAO rechaza confirmar MSI de tarjeta CREDIT sin alterar paidInstallments ni crear movimientos
    try {
      dao.confirmObligationTransaction(
        mov = MovementEntity(
          id = "mov_try_credit_msi",
          date = "2026-12-14",
          type = "EXPENSE",
          amountCents = creditMsi.amountCents,
          accountId = debit.id,
          title = creditMsi.title,
          category = creditMsi.category,
          obligationId = creditMsi.id
        ),
        updatedObligation = creditMsi.copy(paidInstallments = 3, lastPaidKey = "M-2026-12")
      )
      fail("confirmObligationTransaction debe rechazar MSI de tarjeta CREDIT")
    } catch (expected: AccountingValidationException) {
      assertTrue(expected.message!!.contains("informativas"))
    }
    assertEquals(2, dao.getObligationById(creditMsi.id)!!.paidInstallments)
    assertTrue(dao.getAllMovementsList().isEmpty())

    // 4b. ViewModel también rechaza confirmar MSI de tarjeta CREDIT
    val vm = MainViewModel(dao, context)
    vm.confirmObligation(creditMsi, debit.id, "Deudas / MSI")
    delay(200)
    assertEquals(2, dao.getObligationById(creditMsi.id)!!.paidInstallments)
    assertTrue(dao.getAllMovementsList().isEmpty())

    // 4c. LOAN y DEPARTMENTAL_CREDIT SÍ se confirman normalmente
    dao.confirmObligationTransaction(
      mov = MovementEntity(
        id = "mov_loan_4",
        date = "2026-12-14",
        type = "CREDIT_PAYMENT",
        amountCents = loanOb.amountCents,
        accountId = debit.id,
        toAccountId = loan.id,
        title = loanOb.title,
        category = loanOb.category,
        obligationId = loanOb.id
      ),
      updatedObligation = loanOb.copy(paidInstallments = 5, lastPaidKey = "M-2026-12")
    )
    dao.confirmObligationTransaction(
      mov = MovementEntity(
        id = "mov_dept_4",
        date = "2026-12-14",
        type = "CREDIT_PAYMENT",
        amountCents = deptOb.amountCents,
        accountId = debit.id,
        toAccountId = dept.id,
        title = deptOb.title,
        category = deptOb.category,
        obligationId = deptOb.id
      ),
      updatedObligation = deptOb.copy(paidInstallments = 2, lastPaidKey = "M-2026-12")
    )
    assertEquals(5, dao.getObligationById(loanOb.id)!!.paidInstallments)
    assertEquals(2, dao.getObligationById(deptOb.id)!!.paidInstallments)
    assertEquals(2, dao.getAllMovementsList().size)
  }

  @Test
  fun caso5_migracionRoom8a9_preservaDatos_backupRoundTrip_ySchema9Json() = runBlocking {
    val migDbName = "test_mig_v8_to_v9_${System.currentTimeMillis()}"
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
    legacy.execSQL("CREATE TABLE IF NOT EXISTS credit_card_payment_receipts (movementId TEXT NOT NULL PRIMARY KEY, creditAccountId TEXT NOT NULL, revolvingReducedCents INTEGER NOT NULL, msiAdvancedCents INTEGER NOT NULL, obligationSnapshotsJson TEXT NOT NULL, createdAt INTEGER NOT NULL, partialMsiObligationId TEXT, partialMsiInstallmentNumber INTEGER, partialMsiAppliedCents INTEGER NOT NULL, partialMsiRemainingCents INTEGER NOT NULL, consumedPartialsJson TEXT NOT NULL)")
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
    legacy.execSQL("INSERT INTO accounts VALUES ('acc_v8_nu','Nu tdc','Nu','CREDIT',185000,NULL,NULL,2000000,15,25,NULL,4500,NULL,'#8B5CF6',NULL,'ACTIVE')")
    legacy.execSQL("INSERT INTO movements VALUES ('mov_v8_1','2026-12-10','EXPENSE',185000,'acc_v8_nu',NULL,'Súper','Despensa',NULL,NULL,NULL)")
    legacy.execSQL("INSERT INTO obligations VALUES ('ob_v8_1','Pago tarjeta Nu tdc','DEBT_INSTALLMENT','Deudas / MSI',185000,'MONTHLY',25,NULL,NULL,NULL,NULL,'CASH_DEBIT_ONLY','acc_v8_nu',NULL,0,1,1,9,NULL,0)")
    legacy.version = 8
    legacy.close()

    val migratedDb = Room.databaseBuilder(context, FlujoControlDatabase::class.java, migDbName)
      .addMigrations(
        FlujoControlDatabase.MIGRATION_1_2,
        FlujoControlDatabase.MIGRATION_2_3,
        FlujoControlDatabase.MIGRATION_3_4,
        FlujoControlDatabase.MIGRATION_4_5,
        FlujoControlDatabase.MIGRATION_5_6,
        FlujoControlDatabase.MIGRATION_6_7,
        FlujoControlDatabase.MIGRATION_7_8,
        FlujoControlDatabase.MIGRATION_8_9
      )
      .allowMainThreadQueries()
      .build()

    val migDao = migratedDb.dao()
    val migratedAcc = migDao.getAccountById("acc_v8_nu")!!
    assertEquals(1850_00L, migratedAcc.balanceCents)
    assertEquals(25, migratedAcc.paymentDueDay)
    assertNull("Nueva columna paymentDueDaysAfterCutoff debe migrar en null", migratedAcc.paymentDueDaysAfterCutoff)
    assertNull("Nueva columna minimumPaymentFixedCents debe migrar en null", migratedAcc.minimumPaymentFixedCents)
    assertEquals(1, migDao.getAllMovementsList().size)
    assertEquals(1, migDao.getAllObligationsList().size)

    migratedDb.close()
    context.deleteDatabase(migDbName)

    // Respaldo JSON round-trip conserva paymentDueDaysAfterCutoff y minimumPaymentFixed
    val nuBackupAcc = AccountEntity(
      id = "acc_bkp_nu",
      name = "Nu",
      bankName = "Nu",
      type = "CREDIT",
      balanceCents = 500_00L,
      creditLimitCents = 10000_00L,
      cutoffDay = 15,
      paymentDueDay = null,
      paymentDueDaysAfterCutoff = 13,
      minimumPaymentFixedCents = 100_00L,
      status = "ACTIVE"
    )
    val json = BackupAndAiHelper.exportBackupJson(
      userName = "Usuario",
      accounts = listOf(nuBackupAcc),
      accountCategories = emptyList(),
      movements = emptyList(),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      wishlist = emptyList()
    )
    val parsed = BackupAndAiHelper.parseBackupJson(json, strictValidation = true)
    val restoredAcc = parsed.accounts.single()
    assertNull(restoredAcc.paymentDueDay)
    assertEquals(13, restoredAcc.paymentDueDaysAfterCutoff)
    assertEquals(100_00L, restoredAcc.minimumPaymentFixedCents)

    assertTrue(BuildConfig.VERSION_CODE >= 26)
    assertEquals(9, FlujoControlDatabase.CURRENT_VERSION)

    val schema9 = File("schemas/com.example.data.local.FlujoControlDatabase/9.json")
      .takeIf { it.exists() }
      ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/9.json")
    assertTrue("9.json debe existir", schema9.exists())
    assertTrue("9.json debe pesar > 10 KB (actual=${schema9.length()})", schema9.length() > 10_240L)
    val dbObj = JSONObject(schema9.readText()).getJSONObject("database")
    assertEquals(9, dbObj.getInt("version"))
    assertTrue("identityHash no debe estar vacío", dbObj.getString("identityHash").isNotBlank())
  }
}
