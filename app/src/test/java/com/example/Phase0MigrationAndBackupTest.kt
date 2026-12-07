package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.PreMigrationBackupManager
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Fase 0 — Red de Seguridad:
 * Verifica:
 * 1. Creación de respaldo JSON automático en almacenamiento interno privado (`context.filesDir`)
 *    antes de aplicar migraciones de Room.
 * 2. Retención de únicamente los 2 últimos respaldos pre-migración.
 * 3. Migración explícita Room v1 -> v2 -> v3 (`MIGRATION_1_2` y `MIGRATION_2_3`) sin
 *    `fallbackToDestructiveMigration` y sin pérdida de datos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase0MigrationAndBackupTest {

  private fun createLegacyV1Database(context: Context, dbName: String) {
    val dbFile = context.getDatabasePath(dbName)
    dbFile.parentFile?.mkdirs()
    if (dbFile.exists()) dbFile.delete()

    val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
    db.version = 1

    // Tablas exactas de la versión 1 (sin índices v2 y sin columnas reminder* de v3 en obligations)
    db.execSQL(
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

    db.execSQL(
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

    db.execSQL(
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

    db.execSQL(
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

    db.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `budgets` (
        `category` TEXT NOT NULL,
        `monthlyLimit` REAL NOT NULL,
        PRIMARY KEY(`category`)
      )
      """.trimIndent()
    )

    db.execSQL(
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

    db.execSQL(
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

    // Insertar datos de usuario en v1
    db.execSQL(
      """
      INSERT INTO `accounts` (`id`, `name`, `bankName`, `type`, `balance`, `color`, `status`)
      VALUES ('acc_1', 'Nómina BBVA', 'BBVA', 'DEBIT', 18450.75, '#2563eb', 'ACTIVE')
      """.trimIndent()
    )
    db.execSQL(
      """
      INSERT INTO `movements` (`id`, `date`, `type`, `amount`, `accountId`, `title`, `category`)
      VALUES ('mov_1', '2026-11-01', 'INCOME', 18450.75, 'acc_1', 'Quincena', 'Sueldo')
      """.trimIndent()
    )
    db.execSQL(
      """
      INSERT INTO `obligations` (`id`, `title`, `type`, `category`, `amount`, `frequency`, `dayOfMonth`, `paymentRestriction`, `linkedAccountId`, `done`)
      VALUES ('ob_1', 'Internet Fibra', 'EXPENSE', 'Servicios', 699.0, 'MONTHLY', 15, 'ANY', 'acc_1', 0)
      """.trimIndent()
    )

    db.close()
  }

  @Test
  fun preMigrationBackup_and_migrationV1ToV3_preservesAllUserData() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val testDbName = "test_flujo_migration_v1_v3.db"
    createLegacyV1Database(context, testDbName)

    // 1. Ejecutar respaldo pre-migración automático antes de migrar a v3
    val backupFile = PreMigrationBackupManager.backupBeforeMigrationIfNeeded(
      context = context,
      targetVersion = FlujoControlDatabase.CURRENT_VERSION,
      dbName = testDbName
    )
    assertNotNull("El archivo de respaldo pre-migración debe crearse en context.filesDir", backupFile)
    assertTrue("El respaldo debe existir en almacenamiento interno privado", backupFile!!.exists())
    assertEquals("backup-pre-migracion-v1.json", backupFile.name)

    val backupJson = JSONObject(backupFile.readText(Charsets.UTF_8))
    assertEquals(1, backupJson.getInt("schemaFromVersion"))
    assertEquals(1, backupJson.getJSONArray("accounts").length())
    assertEquals(18450.75, backupJson.getJSONArray("accounts").getJSONObject(0).getDouble("balance"), 0.001)
    assertEquals(1, backupJson.getJSONArray("obligations").length())

    // 2. Ejecutar migración explícita Room v1 -> v2 -> v3 sin fallbackToDestructiveMigration
    val roomDb = Room.databaseBuilder(
      context,
      FlujoControlDatabase::class.java,
      testDbName
    )
      .addMigrations(
        FlujoControlDatabase.MIGRATION_1_2,
        FlujoControlDatabase.MIGRATION_2_3,
        FlujoControlDatabase.MIGRATION_3_4,
        FlujoControlDatabase.MIGRATION_4_5,
        FlujoControlDatabase.MIGRATION_5_6,
        FlujoControlDatabase.MIGRATION_6_7,
        FlujoControlDatabase.MIGRATION_7_8
      )
      .allowMainThreadQueries()
      .build()

    val dao = roomDb.dao()
    val migratedAccounts = dao.getAllAccounts().first()
    val migratedMovements = dao.getAllMovements().first()
    val migratedObligations = dao.getAllObligationsList()

    assertEquals(1, migratedAccounts.size)
    assertEquals("Nómina BBVA", migratedAccounts[0].name)
    assertEquals(18450.75, migratedAccounts[0].balance, 0.001)

    assertEquals(1, migratedMovements.size)
    assertEquals("Quincena", migratedMovements[0].title)

    assertEquals(1, migratedObligations.size)
    val ob = migratedObligations[0]
    assertEquals("Internet Fibra", ob.title)
    // Valores por defecto agregados en MIGRATION_2_3
    assertTrue(ob.reminderEnabled)
    assertEquals(1, ob.reminderDaysBefore)
    assertEquals(9, ob.reminderHour)

    roomDb.close()
    context.deleteDatabase(testDbName)
    Unit
  }

  @Test
  fun preMigrationBackupRotation_retainsOnlyLastTwoBackups() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val testDir = File(context.filesDir, "rotation_test").apply {
      deleteRecursively()
      mkdirs()
    }

    PreMigrationBackupManager.writeAndRotateBackupFiles(testDir, 1, """{"v":1}""", nowMillis = 1000L)
    PreMigrationBackupManager.writeAndRotateBackupFiles(testDir, 2, """{"v":2}""", nowMillis = 2000L)
    PreMigrationBackupManager.writeAndRotateBackupFiles(testDir, 3, """{"v":3}""", nowMillis = 3000L)

    val retained = testDir.listFiles { f ->
      f.name.startsWith(PreMigrationBackupManager.BACKUP_PREFIX) && f.name.endsWith(".json")
    }?.map { it.name }?.sorted() ?: emptyList()

    assertEquals(2, retained.size)
    assertTrue(retained.contains("backup-pre-migracion-v2.json"))
    assertTrue(retained.contains("backup-pre-migracion-v3.json"))

    testDir.deleteRecursively()
  }
}
