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

  override suspend fun doWork(): Result {
    if (!AutoBackupManager.isAutoBackupEnabled(applicationContext)) {
      return Result.success()
    }

    if (runAttemptCount >= MAX_RETRY_ATTEMPTS) {
      SecurityAuditLogger.record(
        "AUTO_BACKUP_RETRY_EXHAUSTED",
        "AutoBackupWorker alcanzó el límite de $MAX_RETRY_ATTEMPTS intentos"
      )
      return Result.failure()
    }

    val requiresBatteryNotLow = ReminderNotificationWorker.isBatteryNotLowConstraintEnabled(applicationContext)
    if (requiresBatteryNotLow && !ReminderNotificationWorker.isDeviceBatteryHealthyForBackgroundWork(applicationContext)) {
      AppLogger.i("AutoBackup", "Batería baja detectada; respaldo automático pospuesto al siguiente ciclo saludable")
      return Result.retry()
    }

    return when (AutoBackupManager.executeAutoBackup(applicationContext)) {
      is AutoBackupRunOutcome.Success,
      AutoBackupRunOutcome.SkippedDisabled -> Result.success()
      is AutoBackupRunOutcome.Failure -> Result.failure()
    }
  }

  companion object {
    const val MAX_RETRY_ATTEMPTS = 3
  }
}
