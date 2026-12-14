package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.ObligationEntity
import com.example.domain.FinancialEngine
import java.io.File
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Cobertura conservada de migración Room 7 -> 8, schema 8.json y pago adelantado a tarjeta (modelo manual 6.2.17).
 * Los escenarios del motor bancario anterior (revolvente vs MSI, abonos parciales MSI) fueron retirados en 6.2.17.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhaseRonda622BankPaymentTest {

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

  @Test
  fun case6_earlyPaymentOn20thCoversDec4DueDate_andMigration7to8AndSchema8Json() = runTest {
    val dao = db.dao()
    val debit = buildLiquid(balanceCents = 5_000_000L)
    val card = buildCard(balanceCents = 150_000L, cutoffDay = 12, paymentDueDay = 4)
    val pagoTarjeta = ObligationEntity(
      id = "pago_dec4",
      title = "Pago tarjeta Nu Morada",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 150_000L,
      frequency = "MONTHLY",
      dayOfMonth = 4,
      dueDate = null,
      totalInstallments = null,
      paidInstallments = null,
      linkedAccountId = card.id,
      done = false
    )
    dao.upsertAccount(debit)
    dao.upsertAccount(card)
    dao.upsertObligation(pagoTarjeta)

    // Pago adelantado el 20-nov para vencimiento 04-dic cubre el ciclo M-2026-12
    val early = dao.payNonCreditDebtTransaction(
      fromAccountId = debit.id,
      toDebtAccountId = card.id,
      amountCents = 150_000L,
      paymentDateIso = "2026-11-20"
    )
    assertEquals("M-2026-12", early.coveredPeriodKey)
    val obDec = dao.getObligationById(pagoTarjeta.id)!!
    assertEquals("M-2026-12", obDec.lastPaidKey)
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(obDec, "2026-11-20", card))
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(obDec, "2026-12-04", card))
    assertFalse(FinancialEngine.isObligationPaidThisPeriod(obDec, "2027-01-04", card))

    // Verificar migración Room 7 -> 8 -> 9 sobre base v7 real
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
      .addMigrations(FlujoControlDatabase.MIGRATION_7_8, FlujoControlDatabase.MIGRATION_8_9)
      .allowMainThreadQueries()
      .build()
    val migDao = migratedDb.dao()
    assertEquals(100_000L, migDao.getAccountById("tdc_v7")!!.balanceCents)
    migratedDb.openHelper.readableDatabase.query(
      "SELECT partialMsiAppliedCents, partialMsiRemainingCents, partialMsiObligationId, consumedPartialsJson FROM credit_card_payment_receipts WHERE movementId = 'mov_old'"
    ).use { cursor ->
      assertTrue(cursor.moveToFirst())
      assertEquals(0L, cursor.getLong(0))
      assertEquals(0L, cursor.getLong(1))
      assertTrue(cursor.isNull(2))
      assertEquals("[]", cursor.getString(3))
    }

    migratedDb.close()
    context.deleteDatabase(migDbName)

    assertTrue("VERSION_CODE debe ser >= 27", BuildConfig.VERSION_CODE >= 27)
    assertTrue(
      "VERSION_NAME debe iniciar en 6.2.x (actual=${BuildConfig.VERSION_NAME})",
      BuildConfig.VERSION_NAME.startsWith("6.2.")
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
