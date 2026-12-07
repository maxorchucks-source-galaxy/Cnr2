package com.example

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountCategoryEntity
import com.example.data.local.AccountEntity
import com.example.data.local.BudgetEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.local.PreMigrationBackupManager
import com.example.data.local.WishlistEntity
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.BackupSecurityException
import com.example.data.security.DatabaseKeyManager
import com.example.data.security.EncryptedBackupCodec
import com.example.data.security.NotificationIdGenerator
import com.example.data.security.SafeUrlOpener
import com.example.domain.AiProvider
import com.example.domain.BackupAndAiHelper
import com.example.domain.BackupValidationException
import com.example.domain.FinancialEngine
import com.example.domain.HtmlReportGenerator
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase1SecurityTest {

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    FlujoControlDatabase.resetInstanceForTests()
  }

  @After
  fun tearDown() {
    FlujoControlDatabase.resetInstanceForTests()
  }

  @Test
  fun legacyPlaintextAiPrefs_migrateToEncryptedVault_andDeleteLegacyFile_andNeverExposeRawKeyInState() {
    val legacyPrefs = context.getSharedPreferences(AiCredentialsRepository.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
    val secretGeminiKey = "AIzaSySecretKeyForTestingMigration123456789"
    legacyPrefs.edit()
      .putString("gemini_api_key", secretGeminiKey)
      .putString("openai_api_key", "sk-proj-TestOpenAiSecretKey987654")
      .putString("user_name", "Carlos")
      .commit()

    val repo = AiCredentialsRepository(context)

    val legacyAfter = context.getSharedPreferences(AiCredentialsRepository.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
    assertTrue("Legacy prefs must be empty after migration", legacyAfter.all.isEmpty())
    val legacyFile = File(context.applicationInfo.dataDir, "shared_prefs/${AiCredentialsRepository.LEGACY_PREFS_NAME}.xml")
    assertFalse("Legacy plaintext XML file must be deleted", legacyFile.exists())

    val chars = repo.readProviderApiKeyChars(AiProvider.GEMINI)
    assertNotNull(chars)
    assertEquals(secretGeminiKey, String(chars!!))

    val masked = repo.getMaskedKeyPreview(AiProvider.GEMINI)
    assertTrue("Masked preview must start with bullets", masked.startsWith("••••"))
    assertFalse("Masked preview must not contain full secret key", masked.contains("AIzaSySecretKey"))
    assertEquals("6789", masked.takeLast(4))

    assertFalse("Newly migrated key should not be >180 days old", repo.isKeyOlderThan180Days(AiProvider.GEMINI))
    val over180DaysFuture = System.currentTimeMillis() + (185L * 24L * 60L * 60L * 1000L)
    assertTrue(
      "Key saved >180 days ago must trigger rotation warning",
      repo.isKeyOlderThan180Days(AiProvider.GEMINI, nowMillis = over180DaysFuture)
    )

    repo.deleteProviderKey(AiProvider.GEMINI)
    assertEquals(null, repo.readProviderApiKeyChars(AiProvider.GEMINI))
  }

  @Test
  fun sqlCipherDatabase_encryptsPlaintextDb_preservingAll7Tables_andRejectsPlaintextSqliteHeader() = runBlocking {
    val dbFile = context.getDatabasePath(PreMigrationBackupManager.DB_NAME)
    dbFile.parentFile?.mkdirs()
    if (dbFile.exists()) dbFile.delete()

    // 1. Seed a v1 plaintext SQLite database with data in all 7 tables
    val plainDb = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
    plainDb.version = 1
    plainDb.execSQL(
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
        `color` TEXT NOT NULL,
        `imageUrl` TEXT,
        `status` TEXT NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent()
    )
    plainDb.execSQL(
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
    plainDb.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `movements` (
        `id` TEXT NOT NULL,
        `date` TEXT NOT NULL,
        `type` TEXT NOT NULL,
        `amount` REAL NOT NULL,
        `accountId` TEXT NOT NULL,
        `toAccountId` TEXT,
        `title` TEXT NOT NULL,
        `category` TEXT NOT NULL,
        `obligationId` TEXT,
        `goalId` TEXT,
        `receipt` TEXT,
        PRIMARY KEY(`id`)
      )
      """.trimIndent()
    )
    plainDb.execSQL(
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
        PRIMARY KEY(`id`)
      )
      """.trimIndent()
    )
    plainDb.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `budgets` (
        `category` TEXT NOT NULL,
        `monthlyLimit` REAL NOT NULL,
        PRIMARY KEY(`category`)
      )
      """.trimIndent()
    )
    plainDb.execSQL(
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
    plainDb.execSQL(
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
        PRIMARY KEY(`id`)
      )
      """.trimIndent()
    )

    plainDb.execSQL("INSERT INTO accounts (`id`,`name`,`bankName`,`type`,`balance`,`color`,`status`) VALUES ('acc_1','Nomina','BBVA','DEBIT',25000.0,'#2563eb','ACTIVE')")
    plainDb.execSQL("INSERT INTO account_categories VALUES ('cat_1','acc_1','Comida','EXPENSE','Utensils')")
    plainDb.execSQL("INSERT INTO movements (`id`,`date`,`type`,`amount`,`accountId`,`title`,`category`) VALUES ('mov_1','2026-05-01','EXPENSE',250.0,'acc_1','Cafe','Comida')")
    plainDb.execSQL("INSERT INTO obligations (`id`,`title`,`type`,`category`,`amount`,`frequency`,`dayOfMonth`,`paymentRestriction`,`linkedAccountId`,`done`) VALUES ('ob_1','Internet','EXPENSE','Servicios',699.0,'MONTHLY',15,'ANY','acc_1',0)")
    plainDb.execSQL("INSERT INTO budgets VALUES ('Comida',4000.0)")
    plainDb.execSQL("INSERT INTO goals VALUES ('goal_1','Emergencia',50000.0,10000.0,'2026-12-31')")
    plainDb.execSQL("INSERT INTO wishlist VALUES ('wish_1','WISHLIST','Monitor','Amazon','2026-05-01','2026-09-01','MXN',5000.0,'https://www.amazon.com.mx','','PENDING')")
    plainDb.close()

    assertTrue("Seeded DB must initially be detected as plaintext SQLite", DatabaseKeyManager.isPlaintextSqliteFile(dbFile))

    // 2. Open FlujoControlDatabase (which runs pre-migration backup, migrates v1->v3, and encrypts at rest)
    val roomDb = FlujoControlDatabase.getDatabase(context)
    val dao = roomDb.dao()

    assertEquals(1, dao.getAllAccountsSnapshot().size)
    assertEquals(1, dao.getAllCategoriesSnapshot().size)
    assertEquals(1, dao.getAllMovementsSnapshot().size)
    assertEquals(1, dao.getAllObligationsSnapshot().size)
    assertEquals(1, dao.getAllBudgetsSnapshot().size)
    assertEquals(1, dao.getAllGoalsSnapshot().size)
    assertEquals(1, dao.getAllWishlistSnapshot().size)

    // Close DB so encrypted open helper seals/encrypts the database file at rest
    FlujoControlDatabase.resetInstanceForTests()

    assertFalse(
      "Encrypted DB at rest must NOT have a plaintext 'SQLite format 3' header",
      DatabaseKeyManager.isPlaintextSqliteFile(dbFile)
    )
    Unit
  }

  @Test
  fun encryptedFlujoBackup_roundTrip_wrongPassword_andTamperedCiphertext() {
    val accounts = listOf(AccountEntity(id = "a1", name = "Débito", type = "DEBIT", balance = 1234.56))
    val categories = listOf(
      AccountCategoryEntity(id = "c1", accountId = "a1", name = "Despensa", type = "EXPENSE", icon = "ShoppingBag")
    )
    val movements = listOf(
      MovementEntity(
        id = "m1",
        date = "2026-05-10",
        type = "EXPENSE",
        amount = 150.0,
        accountId = "a1",
        title = "Supermercado",
        category = "Despensa"
      )
    )
    val obligations = listOf(
      ObligationEntity(
        id = "o1",
        title = "Luz",
        type = "EXPENSE",
        category = "Servicios",
        amount = 450.0,
        frequency = "MONTHLY",
        dayOfMonth = 10
      )
    )
    val budgets = listOf(BudgetEntity(category = "Despensa", monthlyLimit = 3000.0))
    val goals = listOf(GoalEntity(id = "g1", name = "Viaje", target = 15000.0, saved = 3000.0, deadline = "2026-12-01"))
    val wishlist = listOf(
      WishlistEntity(
        id = "w1",
        type = "WISHLIST",
        title = "Audífonos",
        store = "Tienda",
        preorderDate = "2026-05-01",
        releaseDate = "2026-08-01",
        currency = "MXN",
        price = 2500.0,
        url = "https://www.amazon.com.mx",
        status = "PENDING"
      )
    )

    val json = BackupAndAiHelper.exportBackupJson(
      userName = "Usuario",
      accounts = accounts,
      accountCategories = categories,
      movements = movements,
      obligations = obligations,
      budgets = budgets,
      goals = goals,
      wishlist = wishlist
    )
    val encryptedContainer = EncryptedBackupCodec.encryptToFlujoContainer(json, "ClaveFuerte#2026".toCharArray())

    assertTrue(EncryptedBackupCodec.isEncryptedContainer(encryptedContainer))
    assertFalse("Encrypted container must not leak plaintext movement titles", encryptedContainer.contains("Supermercado"))

    // 1. Round-trip with right password
    val decryptedJson = EncryptedBackupCodec.decryptFromFlujoContainer(encryptedContainer, "ClaveFuerte#2026".toCharArray())
    val parsed = BackupAndAiHelper.parseBackupJson(decryptedJson)
    assertEquals(1, parsed.accounts.size)
    assertEquals("Débito", parsed.accounts.first().name)
    assertEquals(1, parsed.movements.size)
    assertEquals(150.0, parsed.movements.first().amount, 0.001)

    // 2. Wrong password fails cleanly with BackupSecurityException
    try {
      EncryptedBackupCodec.decryptFromFlujoContainer(encryptedContainer, "ClaveIncorrecta999".toCharArray())
      fail("Should have thrown BackupSecurityException on wrong password")
    } catch (_: BackupSecurityException) {
      // Expected
    }

    // 3. Modify 1 byte of ciphertext -> HMAC verification fails before decrypting
    val obj = JSONObject(encryptedContainer)
    val ct = obj.getString("ciphertext")
    val flippedFirstChar = if (ct.first() == 'A') 'B' else 'A'
    obj.put("ciphertext", flippedFirstChar + ct.substring(1))
    try {
      EncryptedBackupCodec.decryptFromFlujoContainer(obj.toString(), "ClaveFuerte#2026".toCharArray())
      fail("Should have thrown BackupSecurityException on tampered ciphertext")
    } catch (_: BackupSecurityException) {
      // Expected
    }
  }

  @Test
  fun parseBackupJson_strictSchemaValidation_rejectsInvalidInputs() {
    // 1. Rejects unsupported version
    assertRejectsBackup("""{"version": 99, "accounts": []}""")

    // 2. Rejects amount > 999,999,999.99 (e.g. 1e15)
    assertRejectsBackup(
      """{
        "version": 3,
        "accounts": [{"id":"a1","name":"Cuenta","type":"DEBIT","balance":1000000000000000.0}],
        "obligations": [], "movements": [], "budgets": [], "goals": []
      }"""
    )

    // 3. Rejects invalid cutoffDay = 99
    assertRejectsBackup(
      """{
        "version": 3,
        "accounts": [{"id":"a1","name":"TDC","type":"CREDIT","balance":100.0,"creditLimit":5000.0,"cutoffDay":99,"paymentDueDay":15}],
        "obligations": [], "movements": [], "budgets": [], "goals": []
      }"""
    )

    // 4. Rejects invalid account type
    assertRejectsBackup(
      """{
        "version": 3,
        "accounts": [{"id":"a1","name":"TDC","type":"CRYPTO_HACK","balance":100.0}],
        "obligations": [], "movements": [], "budgets": [], "goals": []
      }"""
    )

    // 5. Rejects invalid ISO date in movement
    assertRejectsBackup(
      """{
        "version": 3,
        "accounts": [{"id":"a1","name":"Cuenta","type":"DEBIT","balance":100.0}],
        "obligations": [],
        "movements": [{"id":"m1","date":"2026-99-99","type":"EXPENSE","amount":50.0,"accountId":"a1","title":"Test","category":"General"}],
        "budgets": [], "goals": []
      }"""
    )

    // 6. Rejects duplicate primary keys
    assertRejectsBackup(
      """{
        "version": 3,
        "accounts": [
          {"id":"dup_1","name":"Cuenta 1","type":"DEBIT","balance":100.0},
          {"id":"dup_1","name":"Cuenta 2","type":"DEBIT","balance":200.0}
        ],
        "obligations": [], "movements": [], "budgets": [], "goals": []
      }"""
    )
  }

  private fun assertRejectsBackup(rawJson: String) {
    try {
      BackupAndAiHelper.parseBackupJson(rawJson)
      fail("Expected BackupValidationException for payload: $rawJson")
    } catch (_: BackupValidationException) {
      // Expected
    }
  }

  @Test
  fun csvFormulaInjection_escapesDangerousPrefixes() {
    val payload = "=cmd|'/c calc'!A0"
    val escaped = BackupAndAiHelper.escapeCsvCell(payload)
    assertEquals("\"'=cmd|'/c calc'!A0\"", escaped)

    assertEquals("\"'+SUM(A1:A2)\"", BackupAndAiHelper.escapeCsvCell("+SUM(A1:A2)"))
    assertEquals("\"'-10+20\"", BackupAndAiHelper.escapeCsvCell("-10+20"))
    assertEquals("\"'@IMPORTXML(A1,B1)\"", BackupAndAiHelper.escapeCsvCell("@IMPORTXML(A1,B1)"))
    assertEquals("\"'\tmalicious\"", BackupAndAiHelper.escapeCsvCell("\tmalicious"))
    assertEquals("\"'\rmalicious\"", BackupAndAiHelper.escapeCsvCell("\rmalicious"))
  }

  @Test
  fun htmlReportGenerator_escapesXssPayloads_includesCsp_andAvoidsInnerHtml() {
    val xssTitle = "<img src=x onerror=alert(1)>"
    val accounts = listOf(AccountEntity(id = "a1", name = "<script>alert(2)</script>", type = "DEBIT", balance = 500.0))
    val movements = listOf(
      MovementEntity(
        id = "m1",
        date = "2026-05-10",
        type = "EXPENSE",
        amount = 100.0,
        accountId = "a1",
        title = xssTitle,
        category = xssTitle
      )
    )
    val metrics = FinancialEngine.computeMetrics(
      accounts = accounts,
      movements = movements,
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList()
    )
    val html = HtmlReportGenerator.generateExecutiveHtmlReport(
      userName = "<b>Usuario</b>",
      periodLabel = "Mayo 2026 <img src=x onerror=alert(1)>",
      initialStartDate = "2026-05-01",
      initialEndDate = "2026-05-31",
      selectedAccountName = "<script>alert(2)</script>",
      accounts = accounts,
      movements = movements,
      metrics = metrics,
      advice = emptyList()
    )

    assertTrue("HTML report must include Content-Security-Policy meta tag", html.contains("http-equiv=\"Content-Security-Policy\""))
    assertTrue("HTML report must include no-referrer meta tag", html.contains("name=\"referrer\" content=\"no-referrer\""))
    assertFalse("HTML report must escape raw <img src=x onerror=alert(1)>", html.contains("<img src=x onerror=alert(1)>"))
    assertTrue("HTML report must contain escaped entity", html.contains("&lt;img src=x onerror=alert(1)&gt;"))
    assertFalse("HTML report must not use tr.innerHTML", html.contains("tr.innerHTML"))
  }

  @Test
  fun notificationReceiver_ignoresSpoofedIntents_andWorkManagerExcludesFinancialText() {
    val receiver = NotificationReceiver()

    val spoofedActionIntent = Intent("com.attacker.SPOOF_ACTION").apply {
      putExtra(NotificationReceiver.EXTRA_TITLE, "Fake title")
      putExtra(NotificationReceiver.EXTRA_MESSAGE, "Fake message")
    }
    receiver.onReceive(context, spoofedActionIntent)

    val emptyObligationIntent = Intent(context, NotificationReceiver::class.java).apply {
      action = NotificationReceiver.ACTION_TRIGGER_OBLIGATION_REMINDER
      putExtra(NotificationReceiver.EXTRA_OBLIGATION_ID, "   ")
    }
    receiver.onReceive(context, emptyObligationIntent)

    val inputData = ReminderNotificationWorker.buildSafeObligationInputData("ob_123")
    assertEquals("ob_123", inputData.getString(ReminderNotificationWorker.KEY_OBLIGATION_ID))
    assertEquals(null, inputData.getString("key_title"))
    assertEquals(null, inputData.getString("key_message"))
    assertFalse(inputData.keyValueMap.keys.any { it.contains("amount", ignoreCase = true) })

    val id1 = NotificationIdGenerator.nextId(context)
    val id2 = NotificationIdGenerator.nextId(context)
    assertTrue("Notification IDs must be strictly distinct", id1 != id2)
  }

  @Test
  fun safeUrlOpener_blocksNonHttpsAndDangerousSchemes() {
    assertFalse(SafeUrlOpener.isSafeExternalHttpsUrl("javascript:alert(1)"))
    assertFalse(SafeUrlOpener.isSafeExternalHttpsUrl("file:///data/data/com.example/databases/db"))
    assertFalse(SafeUrlOpener.isSafeExternalHttpsUrl("content://com.example.provider/secret"))
    assertFalse(SafeUrlOpener.isSafeExternalHttpsUrl("intent://scan/#Intent;scheme=zxing;end"))
    assertFalse(SafeUrlOpener.isSafeExternalHttpsUrl("http://insecure.example.com/item"))
    assertTrue(SafeUrlOpener.isSafeExternalHttpsUrl("https://www.amazon.com.mx/dp/B08N5WRWNW"))
  }
}
