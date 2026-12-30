package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.security.AppLogger
import com.example.data.security.DatabaseKeyManager
import com.example.data.security.SecurityAuditLogger
import com.example.domain.Money
import java.io.File

@Database(
  entities = [
    AccountEntity::class,
    AccountCategoryEntity::class,
    MovementEntity::class,
    ObligationEntity::class,
    BudgetEntity::class,
    GoalEntity::class,
    WishlistEntity::class,
    NotificationLogEntity::class,
    CopilotSessionEntity::class,
    CopilotMessageEntity::class,
    CreditCardPaymentReceiptEntity::class
  ],
  version = FlujoControlDatabase.CURRENT_VERSION,
  exportSchema = true
)
abstract class FlujoControlDatabase : RoomDatabase() {

  abstract fun dao(): FlujoControlDao

  sealed class PromotionResult {
    data class Success(
      val database: FlujoControlDatabase,
      val corruptedBackupFileName: String? = null
    ) : PromotionResult()

    data class RecoveredOnly(
      val database: FlujoControlDatabase,
      val reason: String
    ) : PromotionResult()

    data class Failed(
      val reason: String,
      val cause: Throwable? = null
    ) : PromotionResult()
  }

  companion object {
    const val CURRENT_VERSION = 12

    @Volatile
    private var INSTANCE: FlujoControlDatabase? = null

    @Volatile
    internal var testPromotionFailureInjector: (() -> Unit)? = null

    @Volatile
    internal var testPostMoveFailureInjector: (() -> Unit)? = null

    @Volatile
    internal var testBackupWriteFailureInjector: (() -> Unit)? = null

    val MIGRATION_1_2 = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_movements_date` ON `movements` (`date`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_movements_accountId` ON `movements` (`accountId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_movements_toAccountId` ON `movements` (`toAccountId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_movements_type_date` ON `movements` (`type`, `date`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_obligations_linkedAccountId` ON `obligations` (`linkedAccountId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_obligations_done` ON `obligations` (`done`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_account_categories_accountId` ON `account_categories` (`accountId`)")
      }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `obligations` ADD COLUMN `reminderEnabled` INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE `obligations` ADD COLUMN `reminderDaysBefore` INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE `obligations` ADD COLUMN `reminderHour` INTEGER NOT NULL DEFAULT 9")
      }
    }

    /**
     * Fase 2 (Sección 4.0): Migración Room v3 -> v4.
     * Convierte todas las columnas monetarias (`REAL` en pesos) a `INTEGER` en centavos (`Long`)
     * mediante `CAST(ROUND(old * 100) AS INTEGER)`, convierte `apr` a puntos base (`INTEGER`),
     * y añade `catAnual` en `accounts` y `anchorMonth` en `obligations`.
     */
    val MIGRATION_3_4 = object : Migration(3, 4) {
      override fun migrate(db: SupportSQLiteDatabase) {
        // 1. accounts
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `accounts_new` (
            `id` TEXT NOT NULL,
            `name` TEXT NOT NULL,
            `bankName` TEXT NOT NULL,
            `type` TEXT NOT NULL,
            `balance` INTEGER NOT NULL,
            `totalOriginal` INTEGER,
            `monthlyPayment` INTEGER,
            `creditLimit` INTEGER,
            `cutoffDay` INTEGER,
            `paymentDueDay` INTEGER,
            `endDate` TEXT,
            `apr` INTEGER,
            `catAnual` INTEGER,
            `color` TEXT NOT NULL,
            `imageUrl` TEXT,
            `status` TEXT NOT NULL,
            PRIMARY KEY(`id`)
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          INSERT INTO `accounts_new` (
            `id`, `name`, `bankName`, `type`, `balance`,
            `totalOriginal`, `monthlyPayment`, `creditLimit`,
            `cutoffDay`, `paymentDueDay`, `endDate`,
            `apr`, `catAnual`, `color`, `imageUrl`, `status`
          )
          SELECT
            `id`, `name`, `bankName`, `type`,
            CAST(ROUND(`balance` * 100.0) AS INTEGER),
            CASE WHEN `totalOriginal` IS NULL THEN NULL ELSE CAST(ROUND(`totalOriginal` * 100.0) AS INTEGER) END,
            CASE WHEN `monthlyPayment` IS NULL THEN NULL ELSE CAST(ROUND(`monthlyPayment` * 100.0) AS INTEGER) END,
            CASE WHEN `creditLimit` IS NULL THEN NULL ELSE CAST(ROUND(`creditLimit` * 100.0) AS INTEGER) END,
            `cutoffDay`, `paymentDueDay`, `endDate`,
            CASE WHEN `apr` IS NULL THEN NULL ELSE CAST(ROUND(`apr` * 100.0) AS INTEGER) END,
            NULL,
            `color`, `imageUrl`, `status`
          FROM `accounts`
          """.trimIndent()
        )
        db.execSQL("DROP TABLE `accounts`")
        db.execSQL("ALTER TABLE `accounts_new` RENAME TO `accounts`")

        // 2. movements
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `movements_new` (
            `id` TEXT NOT NULL,
            `date` TEXT NOT NULL,
            `type` TEXT NOT NULL,
            `amount` INTEGER NOT NULL,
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
          INSERT INTO `movements_new` (
            `id`, `date`, `type`, `amount`, `accountId`, `toAccountId`,
            `title`, `category`, `obligationId`, `goalId`, `receipt`
          )
          SELECT
            `id`, `date`, `type`,
            CAST(ROUND(`amount` * 100.0) AS INTEGER),
            `accountId`, `toAccountId`, `title`, `category`,
            `obligationId`, `goalId`, `receipt`
          FROM `movements`
          """.trimIndent()
        )
        db.execSQL("DROP TABLE `movements`")
        db.execSQL("ALTER TABLE `movements_new` RENAME TO `movements`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_movements_date` ON `movements` (`date`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_movements_accountId` ON `movements` (`accountId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_movements_toAccountId` ON `movements` (`toAccountId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_movements_type_date` ON `movements` (`type`, `date`)")

        // 3. obligations
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `obligations_new` (
            `id` TEXT NOT NULL,
            `title` TEXT NOT NULL,
            `type` TEXT NOT NULL,
            `category` TEXT NOT NULL,
            `amount` INTEGER NOT NULL,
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
            `reminderEnabled` INTEGER NOT NULL,
            `reminderDaysBefore` INTEGER NOT NULL,
            `reminderHour` INTEGER NOT NULL,
            `anchorMonth` INTEGER,
            PRIMARY KEY(`id`)
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          INSERT INTO `obligations_new` (
            `id`, `title`, `type`, `category`, `amount`, `frequency`,
            `dayOfMonth`, `dayOfWeek`, `dueDate`,
            `totalInstallments`, `paidInstallments`, `paymentRestriction`,
            `linkedAccountId`, `lastPaidKey`, `done`,
            `reminderEnabled`, `reminderDaysBefore`, `reminderHour`, `anchorMonth`
          )
          SELECT
            `id`, `title`, `type`, `category`,
            CAST(ROUND(`amount` * 100.0) AS INTEGER),
            `frequency`, `dayOfMonth`, `dayOfWeek`, `dueDate`,
            `totalInstallments`, `paidInstallments`, `paymentRestriction`,
            `linkedAccountId`, `lastPaidKey`, `done`,
            `reminderEnabled`, `reminderDaysBefore`, `reminderHour`, NULL
          FROM `obligations`
          """.trimIndent()
        )
        db.execSQL("DROP TABLE `obligations`")
        db.execSQL("ALTER TABLE `obligations_new` RENAME TO `obligations`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_obligations_linkedAccountId` ON `obligations` (`linkedAccountId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_obligations_done` ON `obligations` (`done`)")

        // 4. budgets
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `budgets_new` (
            `category` TEXT NOT NULL,
            `monthlyLimit` INTEGER NOT NULL,
            PRIMARY KEY(`category`)
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          INSERT INTO `budgets_new` (`category`, `monthlyLimit`)
          SELECT `category`, CAST(ROUND(`monthlyLimit` * 100.0) AS INTEGER)
          FROM `budgets`
          """.trimIndent()
        )
        db.execSQL("DROP TABLE `budgets`")
        db.execSQL("ALTER TABLE `budgets_new` RENAME TO `budgets`")

        // 5. goals
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `goals_new` (
            `id` TEXT NOT NULL,
            `name` TEXT NOT NULL,
            `target` INTEGER NOT NULL,
            `saved` INTEGER NOT NULL,
            `deadline` TEXT NOT NULL,
            PRIMARY KEY(`id`)
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          INSERT INTO `goals_new` (`id`, `name`, `target`, `saved`, `deadline`)
          SELECT
            `id`, `name`,
            CAST(ROUND(`target` * 100.0) AS INTEGER),
            CAST(ROUND(`saved` * 100.0) AS INTEGER),
            `deadline`
          FROM `goals`
          """.trimIndent()
        )
        db.execSQL("DROP TABLE `goals`")
        db.execSQL("ALTER TABLE `goals_new` RENAME TO `goals`")

        // 6. wishlist
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `wishlist_new` (
            `id` TEXT NOT NULL,
            `type` TEXT NOT NULL,
            `title` TEXT NOT NULL,
            `store` TEXT NOT NULL,
            `preorderDate` TEXT NOT NULL,
            `releaseDate` TEXT NOT NULL,
            `currency` TEXT NOT NULL,
            `price` INTEGER NOT NULL,
            `url` TEXT NOT NULL,
            `notes` TEXT NOT NULL,
            `status` TEXT NOT NULL,
            `finalPaidAmountMxn` INTEGER,
            PRIMARY KEY(`id`)
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          INSERT INTO `wishlist_new` (
            `id`, `type`, `title`, `store`, `preorderDate`, `releaseDate`,
            `currency`, `price`, `url`, `notes`, `status`, `finalPaidAmountMxn`
          )
          SELECT
            `id`, `type`, `title`, `store`, `preorderDate`, `releaseDate`,
            `currency`, CAST(ROUND(`price` * 100.0) AS INTEGER), `url`, `notes`, `status`, NULL
          FROM `wishlist`
          """.trimIndent()
        )
        db.execSQL("DROP TABLE `wishlist`")
        db.execSQL("ALTER TABLE `wishlist_new` RENAME TO `wishlist`")
      }
    }

    private data class MigrationAuditSnapshot(
      val movementCount: Int,
      val movementTotalSumCents: Long,
      val movementSumsByAccount: Map<String, Long>,
      val accountCount: Int,
      val accountBalanceSumCents: Long,
      val accountBalancesById: Map<String, Long>,
      val obligationCount: Int
    )

    private fun captureMigrationAuditSnapshot(db: SupportSQLiteDatabase): MigrationAuditSnapshot {
      var movCount = 0
      var movTotal = 0L
      db.query("SELECT COUNT(*), COALESCE(SUM(amount), 0) FROM movements").use { c ->
        if (c.moveToFirst()) {
          movCount = c.getInt(0)
          movTotal = c.getLong(1)
        }
      }
      val movByAcc = LinkedHashMap<String, Long>()
      db.query("SELECT accountId, COALESCE(SUM(amount), 0) FROM movements GROUP BY accountId ORDER BY accountId").use { c ->
        while (c.moveToNext()) {
          movByAcc[c.getString(0)] = c.getLong(1)
        }
      }
      var accCount = 0
      var accBalTotal = 0L
      db.query("SELECT COUNT(*), COALESCE(SUM(balance), 0) FROM accounts").use { c ->
        if (c.moveToFirst()) {
          accCount = c.getInt(0)
          accBalTotal = c.getLong(1)
        }
      }
      val accBalances = LinkedHashMap<String, Long>()
      db.query("SELECT id, balance FROM accounts ORDER BY id").use { c ->
        while (c.moveToNext()) {
          accBalances[c.getString(0)] = c.getLong(1)
        }
      }
      var obCount = 0
      db.query("SELECT COUNT(*) FROM obligations").use { c ->
        if (c.moveToFirst()) {
          obCount = c.getInt(0)
        }
      }
      return MigrationAuditSnapshot(
        movementCount = movCount,
        movementTotalSumCents = movTotal,
        movementSumsByAccount = movByAcc,
        accountCount = accCount,
        accountBalanceSumCents = accBalTotal,
        accountBalancesById = accBalances,
        obligationCount = obCount
      )
    }

    internal fun runAuditedMigration(
      db: SupportSQLiteDatabase,
      fromVersion: Int,
      toVersion: Int,
      migrateSql: (SupportSQLiteDatabase) -> Unit
    ) {
      val before = try {
        captureMigrationAuditSnapshot(db)
      } catch (e: Throwable) {
        AppLogger.w("DbMigration", "No se pudo capturar instantánea previa a migración $fromVersion→$toVersion", e)
        null
      }

      migrateSql(db)

      val after = try {
        captureMigrationAuditSnapshot(db)
      } catch (e: Throwable) {
        AppLogger.w("DbMigration", "No se pudo capturar instantánea posterior a migración $fromVersion→$toVersion", e)
        null
      }

      if (before != null && after != null) {
        val diffs = mutableListOf<String>()
        if (before.movementCount != after.movementCount) {
          diffs += "movimientos ${before.movementCount} != ${after.movementCount}"
        }
        if (before.movementTotalSumCents != after.movementTotalSumCents) {
          diffs += "sumaMovs ${before.movementTotalSumCents} != ${after.movementTotalSumCents}"
        }
        if (before.movementSumsByAccount != after.movementSumsByAccount) {
          diffs += "sumasPorCuenta difieren (${before.movementSumsByAccount} vs ${after.movementSumsByAccount})"
        }
        if (before.accountCount != after.accountCount) {
          diffs += "cuentas ${before.accountCount} != ${after.accountCount}"
        }
        if (before.accountBalanceSumCents != after.accountBalanceSumCents) {
          diffs += "sumaSaldos ${before.accountBalanceSumCents} != ${after.accountBalanceSumCents}"
        }
        if (before.accountBalancesById != after.accountBalancesById) {
          diffs += "saldosPorCuenta difieren (${before.accountBalancesById} vs ${after.accountBalancesById})"
        }
        if (before.obligationCount != after.obligationCount) {
          diffs += "obligaciones ${before.obligationCount} != ${after.obligationCount}"
        }

        val formattedMovSum = Money.formatCents2(after.movementTotalSumCents)
        val formattedAccSum = Money.formatCents2(after.accountBalanceSumCents)
        if (diffs.isEmpty()) {
          val summary =
            "Migración $fromVersion→$toVersion: ${after.movementCount} movimientos, suma $formattedMovSum, ${after.accountCount} cuentas, sin cambios en importes (saldos=$formattedAccSum, obligaciones=${after.obligationCount})"
          AppLogger.i("DbMigration", summary)
          SecurityAuditLogger.recordEvent("DB_MIGRATION_AUDITED", summary)
        } else {
          val errSummary =
            "ERROR Migración $fromVersion→$toVersion detectó variaciones: ${diffs.joinToString("; ")}"
          AppLogger.e("DbMigration", errSummary)
          SecurityAuditLogger.recordEvent("DB_MIGRATION_INTEGRITY_ERROR", errSummary)
        }
      }
    }

    val MIGRATION_4_5 = object : Migration(4, 5) {
      override fun migrate(db: SupportSQLiteDatabase) {
        runAuditedMigration(db, fromVersion = 4, toVersion = 5) { sqlDb ->
          sqlDb.execSQL("ALTER TABLE `obligations` ADD COLUMN `isCutoffNotice` INTEGER NOT NULL DEFAULT 0")
          sqlDb.execSQL("UPDATE `obligations` SET `isCutoffNotice` = 1 WHERE LOWER(`title`) LIKE 'corte de tarjeta%'")
          sqlDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `notification_logs` (
              `id` TEXT NOT NULL,
              `obligationId` TEXT,
              `title` TEXT NOT NULL,
              `body` TEXT NOT NULL,
              `kind` TEXT NOT NULL,
              `scheduledAt` INTEGER NOT NULL,
              `sentAt` INTEGER,
              `status` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              PRIMARY KEY(`id`)
            )
            """.trimIndent()
          )
          sqlDb.execSQL("CREATE INDEX IF NOT EXISTS `index_notification_logs_status` ON `notification_logs` (`status`)")
          sqlDb.execSQL("CREATE INDEX IF NOT EXISTS `index_notification_logs_obligationId` ON `notification_logs` (`obligationId`)")
          sqlDb.execSQL("CREATE INDEX IF NOT EXISTS `index_notification_logs_scheduledAt` ON `notification_logs` (`scheduledAt`)")
        }
      }
    }

    val MIGRATION_5_6 = object : Migration(5, 6) {
      override fun migrate(db: SupportSQLiteDatabase) {
        runAuditedMigration(db, fromVersion = 5, toVersion = 6) { sqlDb ->
          sqlDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `copilot_sessions` (
              `id` TEXT NOT NULL,
              `title` TEXT NOT NULL,
              `tokenMode` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              `updatedAt` INTEGER NOT NULL,
              PRIMARY KEY(`id`)
            )
            """.trimIndent()
          )
          sqlDb.execSQL("CREATE INDEX IF NOT EXISTS `index_copilot_sessions_updatedAt` ON `copilot_sessions` (`updatedAt`)")
          sqlDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `copilot_messages` (
              `id` TEXT NOT NULL,
              `sessionId` TEXT NOT NULL,
              `role` TEXT NOT NULL,
              `text` TEXT NOT NULL,
              `timestamp` TEXT NOT NULL,
              `hasImage` INTEGER NOT NULL,
              `imageCaption` TEXT,
              `estimatedTokens` INTEGER NOT NULL,
              `createdAt` INTEGER NOT NULL,
              PRIMARY KEY(`id`)
            )
            """.trimIndent()
          )
          sqlDb.execSQL("CREATE INDEX IF NOT EXISTS `index_copilot_messages_sessionId` ON `copilot_messages` (`sessionId`)")
          sqlDb.execSQL("CREATE INDEX IF NOT EXISTS `index_copilot_messages_createdAt` ON `copilot_messages` (`createdAt`)")
        }
      }
    }

    val MIGRATION_6_7 = object : Migration(6, 7) {
      override fun migrate(db: SupportSQLiteDatabase) {
        runAuditedMigration(db, fromVersion = 6, toVersion = 7) { sqlDb ->
          sqlDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `credit_card_payment_receipts` (
              `movementId` TEXT NOT NULL,
              `creditAccountId` TEXT NOT NULL,
              `revolvingReducedCents` INTEGER NOT NULL,
              `msiAdvancedCents` INTEGER NOT NULL,
              `obligationSnapshotsJson` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              PRIMARY KEY(`movementId`)
            )
            """.trimIndent()
          )
          sqlDb.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_credit_card_payment_receipts_creditAccountId` ON `credit_card_payment_receipts` (`creditAccountId`)"
          )
        }
      }
    }

    val MIGRATION_7_8 = object : Migration(7, 8) {
      override fun migrate(db: SupportSQLiteDatabase) {
        runAuditedMigration(db, fromVersion = 7, toVersion = 8) { sqlDb ->
          sqlDb.execSQL(
            "ALTER TABLE `credit_card_payment_receipts` ADD COLUMN `partialMsiObligationId` TEXT DEFAULT NULL"
          )
          sqlDb.execSQL(
            "ALTER TABLE `credit_card_payment_receipts` ADD COLUMN `partialMsiInstallmentNumber` INTEGER DEFAULT NULL"
          )
          sqlDb.execSQL(
            "ALTER TABLE `credit_card_payment_receipts` ADD COLUMN `partialMsiAppliedCents` INTEGER NOT NULL DEFAULT 0"
          )
          sqlDb.execSQL(
            "ALTER TABLE `credit_card_payment_receipts` ADD COLUMN `partialMsiRemainingCents` INTEGER NOT NULL DEFAULT 0"
          )
          sqlDb.execSQL(
            "ALTER TABLE `credit_card_payment_receipts` ADD COLUMN `consumedPartialsJson` TEXT NOT NULL DEFAULT '[]'"
          )
        }
      }
    }

    val MIGRATION_8_9 = object : Migration(8, 9) {
      override fun migrate(db: SupportSQLiteDatabase) {
        runAuditedMigration(db, fromVersion = 8, toVersion = 9) { sqlDb ->
          sqlDb.execSQL(
            "ALTER TABLE `accounts` ADD COLUMN `paymentDueDaysAfterCutoff` INTEGER DEFAULT NULL"
          )
          sqlDb.execSQL(
            "ALTER TABLE `accounts` ADD COLUMN `minimumPaymentFixedCents` INTEGER DEFAULT NULL"
          )
        }
      }
    }

    val MIGRATION_9_10 = object : Migration(9, 10) {
      override fun migrate(db: SupportSQLiteDatabase) {
        runAuditedMigration(db, fromVersion = 9, toVersion = 10) { sqlDb ->
          sqlDb.execSQL("ALTER TABLE `wishlist` ADD COLUMN `imageUrl` TEXT DEFAULT NULL")
        }
      }
    }

    val MIGRATION_10_11 = object : Migration(10, 11) {
      override fun migrate(db: SupportSQLiteDatabase) {
        runAuditedMigration(db, fromVersion = 10, toVersion = 11) { sqlDb ->
          sqlDb.execSQL("ALTER TABLE `wishlist` ADD COLUMN `releaseDateEstimated` INTEGER NOT NULL DEFAULT 0")
          sqlDb.execSQL("ALTER TABLE `wishlist` ADD COLUMN `releaseOriginalLabel` TEXT DEFAULT NULL")
          sqlDb.execSQL("ALTER TABLE `wishlist` ADD COLUMN `storeStatus` TEXT DEFAULT NULL")
        }
      }
    }

    val MIGRATION_11_12 = object : Migration(11, 12) {
      override fun migrate(db: SupportSQLiteDatabase) {
        runAuditedMigration(db, fromVersion = 11, toVersion = 12) { sqlDb ->
          sqlDb.execSQL("ALTER TABLE `movements` ADD COLUMN `time` TEXT")
        }
      }
    }

    val ALL_MIGRATIONS: Array<Migration> = arrayOf(
      MIGRATION_1_2,
      MIGRATION_2_3,
      MIGRATION_3_4,
      MIGRATION_4_5,
      MIGRATION_5_6,
      MIGRATION_6_7,
      MIGRATION_7_8,
      MIGRATION_8_9,
      MIGRATION_9_10,
      MIGRATION_10_11,
      MIGRATION_11_12
    )

    private const val PREFS_NAME = "flujocontrol_native_prefs"
    const val PREF_LAST_OPENED_DB_SCHEMA_VERSION = "lastOpenedDbSchemaVersion"

    fun getLastOpenedDbSchemaVersion(context: Context): Int {
      return try {
        context.applicationContext
          .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
          .getInt(PREF_LAST_OPENED_DB_SCHEMA_VERSION, -1)
      } catch (_: Throwable) {
        -1
      }
    }

    internal fun setLastOpenedDbSchemaVersion(context: Context, version: Int) {
      runCatching {
        context.applicationContext
          .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
          .edit()
          .putInt(PREF_LAST_OPENED_DB_SCHEMA_VERSION, version)
          .commit()
      }
    }

    internal fun clearLastOpenedDbSchemaVersion(context: Context) {
      runCatching {
        context.applicationContext
          .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
          .edit()
          .remove(PREF_LAST_OPENED_DB_SCHEMA_VERSION)
          .commit()
      }
    }

    fun getDatabase(context: Context): FlujoControlDatabase {
      return INSTANCE ?: synchronized(this) {
        INSTANCE?.let { return@synchronized it }
        val appContext = context.applicationContext
        AppLogger.initialize(appContext)
        val dbFile = appContext.getDatabasePath(PreMigrationBackupManager.DB_NAME)

        // Fase 0 + 6.2.32 + 6.2.33: Respaldo JSON automático verificado ANTES de migrar (BD plana o cifrada).
        // Si ya se abrió con éxito la versión actual (>= CURRENT_VERSION), se salta por completo la
        // apertura en solo lectura y la sonda de SQLCipher para no bloquear arranques sanos.
        // Si no hay versión guardada o es menor a CURRENT_VERSION, se ejecuta la comprobación completa
        // y si hay migración pendiente cuyo respaldo falla, lanza PreMigrationBackupException sin migrar.
        val lastOpenedSchemaVersion = getLastOpenedDbSchemaVersion(appContext)
        if (dbFile.exists() && dbFile.length() > 0L && lastOpenedSchemaVersion < CURRENT_VERSION) {
          PreMigrationBackupManager.ensurePreMigrationBackupBeforeMigration(
            context = appContext,
            targetVersion = CURRENT_VERSION
          )
        }

        // Fase 1 (Sección 3.1.2): Cifrado de base de datos Room con SQLCipher y clave en AndroidKeyStore
        val encryptedFactory = DatabaseKeyManager.createEncryptedSupportFactory(
          context = appContext,
          dbName = PreMigrationBackupManager.DB_NAME
        )

        val candidate = Room.databaseBuilder(
          appContext,
          FlujoControlDatabase::class.java,
          PreMigrationBackupManager.DB_NAME
        )
          .openHelperFactory(encryptedFactory)
          .addMigrations(*ALL_MIGRATIONS)
          .build()

        val verifiedInstance = try {
          candidate.openHelper.writableDatabase
          candidate
        } catch (e: Throwable) {
          try {
            candidate.close()
          } catch (_: Throwable) {
          }
          AppLogger.e(
            "FlujoControlDB",
            "Error al abrir la base de datos cifrada con SQLCipher; archivos preservados intactos.",
            e
          )
          SecurityAuditLogger.recordEvent(
            "DB_OPEN_FAILED",
            "Error al abrir la base de datos cifrada con SQLCipher: ${e.javaClass.simpleName}. Archivos conservados intactos."
          )
          throw IllegalStateException(
            "No se pudo abrir tu base de datos cifrada. Tus datos están intactos en disco.",
            e
          )
        }

        setLastOpenedDbSchemaVersion(appContext, CURRENT_VERSION)
        INSTANCE = verifiedInstance
        verifiedInstance
      }
    }

    const val RECOVERY_DB_NAME = "flujocontrol_pro_db_recovery"

    /**
     * Restores a validated backup bundle into an encrypted recovery database instance
     * when the primary database cannot be opened, WITHOUT deleting or modifying the
     * original database file on disk (Regla #1).
     */
    suspend fun restoreIntoRecoveryDatabase(
      context: Context,
      bundle: com.example.domain.BackupBundleV3
    ): FlujoControlDatabase {
      val appContext = context.applicationContext
      AppLogger.initialize(appContext)
      val encryptedFactory = DatabaseKeyManager.createEncryptedSupportFactory(
        context = appContext,
        dbName = RECOVERY_DB_NAME
      )
      val recoveryDb = Room.databaseBuilder(
        appContext,
        FlujoControlDatabase::class.java,
        RECOVERY_DB_NAME
      )
        .openHelperFactory(encryptedFactory)
        .addMigrations(*ALL_MIGRATIONS)
        .build()

      val categoriesToSave = if (bundle.accountCategories.isNotEmpty()) {
        bundle.accountCategories
      } else {
        bundle.accounts.flatMap { acc ->
          com.example.domain.FinancialEngine.generateDefaultCategories(acc.id, acc.type)
        }
      }

      recoveryDb.dao().replaceAllDataTransaction(
        accounts = bundle.accounts,
        categories = categoriesToSave,
        movements = bundle.movements,
        obligations = bundle.obligations,
        budgets = bundle.budgets,
        goals = bundle.goals,
        wishlist = bundle.wishlist
      )

      synchronized(this) {
        try {
          INSTANCE?.close()
        } catch (_: Exception) {
        }
        INSTANCE = recoveryDb
      }
      SecurityAuditLogger.recordEvent(
        "DB_RECOVERY_RESTORED",
        "Respaldo restaurado en instancia cifrada de recuperación conservando intacto el archivo original."
      )
      return recoveryDb
    }

    /**
     * Ronda 3 — Promoción de BD de recuperación a primaria:
     * Tras restaurar exitosamente en RECOVERY_DB_NAME, respalda automáticamente en JSON
     * antes de tocar el primario, cierra la instancia activa, renombra el archivo primario
     * anterior con timestamp (`_corrupto_` o `_previo_`, NUNCA borrado), mueve/renombra los
     * archivos de la BD de recuperación (db, shm, wal) sobre el archivo primario, e inicializa
     * getDatabase(context) para que la app continúe en la rama normal de forma persistente.
     * Si la promoción falla en algún punto, reabre la BD de recuperación y avisa sin dejar a la app sin BD.
     */
    suspend fun promoteRecoveryDatabaseToPrimary(
      context: Context,
      backupJsonToSave: String? = null,
      previousFileSuffix: String = "corrupto"
    ): PromotionResult {
      val appContext = context.applicationContext
      AppLogger.initialize(appContext)
      val primaryFile = appContext.getDatabasePath(PreMigrationBackupManager.DB_NAME)
      val recoveryFile = appContext.getDatabasePath(RECOVERY_DB_NAME)

      // 1. Respaldo automático antes de promover (Punto 0b): validar respaldo previo antes de tocar primaryFile
      val priorValidBackupExists = PreMigrationBackupManager.listPreMigrationBackups(appContext)
        .any { it.exists() && it.length() > 0L }
      val jsonContent = backupJsonToSave
        ?: PreMigrationBackupManager.readLatestPreMigrationBackupJson(appContext)

      if (!jsonContent.isNullOrBlank()) {
        try {
          testBackupWriteFailureInjector?.invoke()
          PreMigrationBackupManager.writeAndRotateBackupFiles(
            filesDir = appContext.filesDir,
            fromVersion = CURRENT_VERSION,
            jsonContent = jsonContent,
            nowMillis = System.currentTimeMillis()
          )
        } catch (e: Throwable) {
          AppLogger.e("DbPromotion", "Fallo al escribir respaldo JSON previo a la promoción", e)
          if (!priorValidBackupExists) {
            clearLastOpenedDbSchemaVersion(appContext)
            return PromotionResult.Failed(
              reason = "No se pudo guardar el respaldo JSON previo y no existe otro respaldo válido. La base de datos primaria no se tocó.",
              cause = e
            )
          }
        }
      } else if (!priorValidBackupExists) {
        val msg = "No existe respaldo JSON válido previo ni contenido de respaldo para promover de forma segura."
        AppLogger.e("DbPromotion", msg)
        clearLastOpenedDbSchemaVersion(appContext)
        return PromotionResult.Failed(reason = msg)
      }

      if (!recoveryFile.exists()) {
        val msg = "La base de datos de recuperación no existe en disco; no se modificó la base de datos primaria."
        AppLogger.e("DbPromotion", msg)
        clearLastOpenedDbSchemaVersion(appContext)
        return PromotionResult.Failed(reason = msg)
      }

      // 2. Cerrar la instancia activa para liberar locks SQLite
      synchronized(this) {
        try {
          INSTANCE?.close()
        } catch (e: Throwable) {
          AppLogger.w("DbPromotion", "Advertencia al cerrar instancia previa antes de promover", e)
        }
        INSTANCE = null
      }

      var corruptedRenamedFile: File? = null
      var movedRecoveryToPrimary = false
      val timestamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())

      return try {
        testPromotionFailureInjector?.invoke()

        // 3. Renombrar el archivo primario original si existe (nunca borrado)
        if (primaryFile.exists()) {
          val corruptTarget = File(primaryFile.parentFile, "${primaryFile.name}_${previousFileSuffix}_$timestamp")
          val renamedPrimary = primaryFile.renameTo(corruptTarget)
          if (!renamedPrimary) {
            primaryFile.copyTo(corruptTarget, overwrite = true)
          }
          corruptedRenamedFile = corruptTarget

          val primaryShm = File("${primaryFile.absolutePath}-shm")
          if (primaryShm.exists()) primaryShm.renameTo(File("${corruptTarget.absolutePath}-shm"))
          val primaryWal = File("${primaryFile.absolutePath}-wal")
          if (primaryWal.exists()) primaryWal.renameTo(File("${corruptTarget.absolutePath}-wal"))
        }

        // 4. Mover/renombrar los archivos de recuperación sobre el archivo primario
        val moved = recoveryFile.renameTo(primaryFile)
        if (!moved) {
          recoveryFile.copyTo(primaryFile, overwrite = true)
          recoveryFile.delete()
        }
        movedRecoveryToPrimary = true

        val recoveryShm = File("${recoveryFile.absolutePath}-shm")
        if (recoveryShm.exists()) {
          val primaryShm = File("${primaryFile.absolutePath}-shm")
          if (!recoveryShm.renameTo(primaryShm)) {
            recoveryShm.copyTo(primaryShm, overwrite = true)
            recoveryShm.delete()
          }
        }

        val recoveryWal = File("${recoveryFile.absolutePath}-wal")
        if (recoveryWal.exists()) {
          val primaryWal = File("${primaryFile.absolutePath}-wal")
          if (!recoveryWal.renameTo(primaryWal)) {
            recoveryWal.copyTo(primaryWal, overwrite = true)
            recoveryWal.delete()
          }
        }

        testPostMoveFailureInjector?.invoke()

        // 5. Reabrir como base de datos primaria
        val promotedDb = getDatabase(appContext)
        setLastOpenedDbSchemaVersion(appContext, CURRENT_VERSION)
        AppLogger.i(
          "DbPromotion",
          "BD de recuperación promovida a primaria. Archivo original preservado como ${corruptedRenamedFile?.name ?: "ninguno"}."
        )
        SecurityAuditLogger.recordEvent(
          "DB_PROMOTED_PRIMARY",
          "Base de datos de recuperación promovida con éxito a primaria. Archivo corrupto conservado como ${corruptedRenamedFile?.name ?: "ninguno"}."
        )
        PromotionResult.Success(
          database = promotedDb,
          corruptedBackupFileName = corruptedRenamedFile?.name
        )
      } catch (e: Throwable) {
        AppLogger.e("DbPromotion", "Error al promover BD de recuperación a primaria (postMove=$movedRecoveryToPrimary)", e)
        SecurityAuditLogger.recordEvent(
          "DB_PROMOTION_FAILED",
          "Fallo al promover BD de recuperación a primaria (postMove=$movedRecoveryToPrimary): ${e.javaClass.simpleName}."
        )
        synchronized(this) {
          INSTANCE = null
        }

        // Ronda 4.1 Punto 6: Distinguir fallo ocurrido DESPUÉS de mover a primaria vs ANTES sin archivo de recuperación
        if (movedRecoveryToPrimary) {
          clearLastOpenedDbSchemaVersion(appContext)
          return PromotionResult.Failed(
            reason = "Los datos restaurados ya fueron movidos a la base de datos primaria (${primaryFile.name}), pero falló su reapertura (${e.message ?: e.javaClass.simpleName}). Tu archivo original sigue intacto como ${corruptedRenamedFile?.name ?: "_corrupto_"} y tu respaldo JSON está disponible para reintentar.",
            cause = e
          )
        }

        // Punto 0c: NUNCA abrir DB_NAME vacía si recoveryFile NO existe antes del movimiento
        if (!recoveryFile.exists()) {
          clearLastOpenedDbSchemaVersion(appContext)
          return PromotionResult.Failed(
            reason = "Falló la promoción antes de mover los archivos y el archivo de recuperación ya no está disponible. Tus archivos originales (${corruptedRenamedFile?.name ?: "_corrupto_"}) y tu respaldo JSON siguen intactos; selecciona de nuevo el respaldo para restaurar.",
            cause = e
          )
        }

        return try {
          val fallbackEncryptedFactory = DatabaseKeyManager.createEncryptedSupportFactory(
            context = appContext,
            dbName = RECOVERY_DB_NAME
          )
          val fallbackDb = Room.databaseBuilder(
            appContext,
            FlujoControlDatabase::class.java,
            RECOVERY_DB_NAME
          )
            .openHelperFactory(fallbackEncryptedFactory)
            .addMigrations(*ALL_MIGRATIONS)
            .build()

          fallbackDb.openHelper.writableDatabase
          synchronized(this) {
            INSTANCE = fallbackDb
          }
          clearLastOpenedDbSchemaVersion(appContext)
          PromotionResult.RecoveredOnly(
            database = fallbackDb,
            reason = "No se pudo promover a primaria (${e.message ?: e.javaClass.simpleName}), pero tus datos siguen cargados de forma segura en la base de recuperación y tu archivo original está intacto. Atención: vuelve a restaurar tras reiniciar la app si el bloqueo persiste."
          )
        } catch (fallbackError: Throwable) {
          AppLogger.e("DbPromotion", "Fallo también al reabrir la BD de recuperación", fallbackError)
          clearLastOpenedDbSchemaVersion(appContext)
          PromotionResult.Failed(
            reason = "No se pudo completar la promoción ni reabrir la recuperación. Tus datos permanecen protegidos en _corrupto_ y el respaldo JSON.",
            cause = fallbackError
          )
        }
      }
    }

    fun resetInstanceForTests() {
      synchronized(this) {
        try {
          INSTANCE?.close()
        } catch (_: Exception) {
        }
        INSTANCE = null
      }
    }
  }
}
