package com.example

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.security.AppLogger
import com.example.data.security.SecurityAuditLogger

class AutoBackupWorker(
  appContext: Context,
  workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

  override suspend fun doWork(): Result =
    runAutoBackupWork(applicationContext, runAttemptCount)

  companion object {
    const val MAX_RETRY_ATTEMPTS = 3

    internal suspend fun runAutoBackupWork(
      appContext: Context,
      runAttemptCount: Int,
      nowMillis: Long = System.currentTimeMillis()
    ): Result {
      val effectiveFrequency = AutoBackupManager.getEffectiveFrequency(appContext)
      if (effectiveFrequency == AutoBackupFrequency.OFF) {
        return Result.success()
      }

      val settings = AutoBackupManager.readSettings(appContext)
      if (AutoBackupManager.shouldSkipDueToRecentBackup(settings.lastBackupAtMs, effectiveFrequency, nowMillis = nowMillis)) {
        AppLogger.i(
          "AutoBackup",
          "Respaldo automático omitido por guardia de intervalo (${effectiveFrequency.label})"
        )
        return Result.success()
      }

      if (runAttemptCount >= MAX_RETRY_ATTEMPTS) {
        SecurityAuditLogger.record(
          "AUTO_BACKUP_RETRY_EXHAUSTED",
          "AutoBackupWorker alcanzó el límite de $MAX_RETRY_ATTEMPTS intentos"
        )
        return Result.failure()
      }

      val requiresBatteryNotLow = ReminderNotificationWorker.isBatteryNotLowConstraintEnabled(appContext)
      if (requiresBatteryNotLow && !ReminderNotificationWorker.isDeviceBatteryHealthyForBackgroundWork(appContext)) {
        AppLogger.i("AutoBackup", "Batería baja detectada; respaldo automático pospuesto al siguiente ciclo saludable")
        return Result.retry()
      }

      return when (AutoBackupManager.executeAutoBackup(appContext, nowMillis = nowMillis)) {
        is AutoBackupRunOutcome.Success,
        AutoBackupRunOutcome.SkippedDisabled -> Result.success()
        is AutoBackupRunOutcome.Failure -> Result.failure()
      }
    }
  }
}
