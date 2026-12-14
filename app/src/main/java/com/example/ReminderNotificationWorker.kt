package com.example

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.ObligationEntity
import com.example.data.security.AppLogger
import com.example.data.security.NotificationIdGenerator
import com.example.data.security.SecurityAuditLogger
import com.example.domain.FinancialEngine
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Fase 1 (Secciones 3.3.2 y 3.3.3) y Fase 3 (Secciones 5.1.3, 5.2.1, 5.2.2 y 5.2.3):
 *
 * DECISIÓN ARQUITECTÓNICA DE RECORDATORIOS (Sección 5.2.1 — E-04):
 * - **WorkManager es la vía principal** para todos los recordatorios puntuales y la revisión periódica diaria (24 h).
 * - **AlarmManager** se usa únicamente como respaldo exacto (`setExactAndAllowWhileIdle` cuando
 *   `canScheduleExactAlarms()` está concedido en API 31+).
 * - **Deduplicación mutua**: Al disparar un recordatorio por WorkManager, se cancela la alarma de respaldo
 *   de `AlarmManager` para esa obligación (`NotificationReceiver.cancelObligationAlarm`) y se registra
 *   la clave `(obligationId, periodKey)` en `PREF_LAST_NOTIFIED_PERIOD_PREFIX` para impedir avisos duplicados.
 *   Si dispara primero `AlarmManager`, cancela el trabajo puntual actual de WorkManager y reprograma el
 *   siguiente ciclo en WorkManager.
 * - **Sin `Result.retry()` infinito (Sección 5.1.3 — E-03)**: Si la batería está baja, devuelve `Result.success()`
 *   y deja que la `PeriodicWorkRequest` de 24 h (con `setRequiresBatteryNotLow(true)`) lo recupere cuando la
 *   batería vuelva a nivel óptimo. Los fallos inesperados tienen un límite estricto de `MAX_RETRY_ATTEMPTS = 3`.
 */
class ReminderNotificationWorker(
  appContext: Context,
  workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

  override suspend fun doWork(): Result {
    if (runAttemptCount >= MAX_RETRY_ATTEMPTS) {
      SecurityAuditLogger.record(
        "WORKER_RETRY_EXHAUSTED",
        "ReminderNotificationWorker alcanzó el límite de $MAX_RETRY_ATTEMPTS intentos"
      )
      return Result.failure()
    }

    val requiresBatteryNotLow = isBatteryNotLowConstraintEnabled(applicationContext)

    // Fase 3 (Sección 5.1.3): Si la batería está baja, NO hacemos Result.retry() infinito;
    // devolvemos Result.success() y la revisión periódica diaria (PeriodicWorkRequest 24h) lo recuperará.
    if (requiresBatteryNotLow && !isDeviceBatteryHealthyForBackgroundWork(applicationContext)) {
      return Result.success()
    }

    val mode = inputData.getString(KEY_WORK_MODE) ?: MODE_SINGLE_OBLIGATION

    return try {
      when (mode) {
        MODE_DAILY_PERIODIC -> executeDailyPeriodicCheck()
        MODE_CUSTOM_NOTIFICATION -> {
          val customTitle = "Recordatorio de FlujoControl Pro"
          val customMsg = "Las notificaciones en segundo plano con protección de batería están activas."
          val logId = NotificationLogTracker.recordSent(
            context = applicationContext,
            title = customTitle,
            body = customMsg,
            kind = "REMINDER"
          )
          postHighPriorityNotification(
            context = applicationContext,
            title = customTitle,
            message = customMsg,
            notificationId = NotificationIdGenerator.nextId(applicationContext),
            hideAmounts = isHideNotificationAmountsEnabled(applicationContext),
            logId = logId
          )
          Result.success()
        }
        else -> executeSingleObligationReminder()
      }
    } catch (e: Exception) {
      AppLogger.e("ReminderWorker", "Fallo en ReminderNotificationWorker intento=${runAttemptCount + 1}", e)
      SecurityAuditLogger.record(
        "WORKER_EXEC_ERR",
        "Intento ${runAttemptCount + 1}/$MAX_RETRY_ATTEMPTS falló: ${e.javaClass.simpleName}"
      )
      if (runAttemptCount + 1 >= MAX_RETRY_ATTEMPTS) {
        Result.failure()
      } else {
        Result.retry()
      }
    }
  }

  private suspend fun executeSingleObligationReminder(): Result {
    val obligationId = inputData.getString(KEY_OBLIGATION_ID)
    if (obligationId.isNullOrBlank()) {
      return Result.success()
    }

    val dao = FlujoControlDatabase.getDatabase(applicationContext).dao()
    val ob = dao.getObligationById(obligationId) ?: return Result.success()

    // Fase 3 (Sección 5.2.1): Al disparar WorkManager (vía principal), cancelar el respaldo de AlarmManager
    NotificationReceiver.cancelObligationAlarm(applicationContext, ob.id)

    val linkedAcc = ob.linkedAccountId?.let { dao.getAccountById(it) }
    if (FinancialEngine.isCreditCardMsiObligation(ob, linkedAcc)) {
      cancelObligationWork(applicationContext, ob.id)
      return Result.success()
    }
    if (!ob.done && ob.reminderEnabled && !FinancialEngine.isObligationPaidThisPeriod(ob, linkedAccount = linkedAcc)) {
      if (markAndCheckShouldNotifyThisPeriod(applicationContext, ob, cardAccount = linkedAcc)) {
        val hideAmounts = isHideNotificationAmountsEnabled(applicationContext)
        val title = NotificationReceiver.buildTitleForObligation(ob)
        val message = NotificationReceiver.buildMessageForObligation(
          ob = ob,
          hideAmounts = hideAmounts,
          paymentDueDay = linkedAcc?.paymentDueDay,
          cardAccount = linkedAcc
        )
        val logId = NotificationLogTracker.recordSent(
          context = applicationContext,
          obligationId = ob.id,
          title = title,
          body = message,
          kind = NotificationLogTracker.kindForObligation(ob)
        )
        postHighPriorityNotification(
          context = applicationContext,
          title = title,
          message = message,
          notificationId = NotificationIdGenerator.idForObligation(applicationContext, ob.id),
          hideAmounts = hideAmounts,
          obligationId = ob.id,
          logId = logId,
          isCutoffNotice = ob.isCutoffNotice
        )
      }
    }

    if (!ob.done && ob.reminderEnabled && ob.frequency != "ONCE") {
      val nextDelay = FinancialEngine.nextReminderDelaySeconds(
        ob = ob,
        forceNextCycle = true,
        linkedAccount = linkedAcc
      )
      if (nextDelay != null) {
        val requiresBatteryNotLow = isBatteryNotLowConstraintEnabled(applicationContext)
        enqueueObligationWork(
          context = applicationContext,
          ob = ob,
          delaySeconds = nextDelay,
          requiresBatteryNotLow = requiresBatteryNotLow
        )
        NotificationReceiver.scheduleExactBackupAlarmIfPermitted(
          context = applicationContext,
          ob = ob,
          delaySeconds = nextDelay
        )
      }
    }

    return Result.success()
  }

  private suspend fun executeDailyPeriodicCheck(): Result {
    val dao = FlujoControlDatabase.getDatabase(applicationContext).dao()
    val obligations = dao.getAllObligationsList()
    val accountsMap = dao.getAllAccountsList().associateBy { it.id }
    val activeReminders = obligations.filter { ob ->
      val linkedAcc = ob.linkedAccountId?.let { accountsMap[it] }
      !ob.done &&
        ob.reminderEnabled &&
        !FinancialEngine.isCreditCardMsiObligation(ob, linkedAcc) &&
        !FinancialEngine.isObligationPaidThisPeriod(ob, linkedAccount = linkedAcc)
    }

    val dueSoon = activeReminders.filter { ob ->
      val linkedAcc = ob.linkedAccountId?.let { accountsMap[it] }
      val dueStr = FinancialEngine.nextUnpaidDueDateIso(ob, cardAccount = linkedAcc)
      val daysLeft = FinancialEngine.daysUntil(dueStr)
      (!ob.isCutoffNotice && daysLeft < 0) || (daysLeft in 0..ob.reminderDaysBefore.coerceIn(0, 30))
    }

    if (dueSoon.isNotEmpty()) {
      val todayIso = FinancialEngine.todayISO()
      val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      val lastDigestDate = prefs.getString(KEY_LAST_DAILY_DIGEST_DATE, "")
      if (lastDigestDate != todayIso) {
        val hideAmounts = isHideNotificationAmountsEnabled(applicationContext)
        val totalDue = dueSoon.filterNot { it.isCutoffNotice }.sumOf { it.amount }
        val overdueCount = dueSoon.count { ob ->
          val linkedAcc = ob.linkedAccountId?.let { accountsMap[it] }
          val isCreditMsi = linkedAcc?.type == "CREDIT" && ob.totalInstallments != null
          !ob.isCutoffNotice && !isCreditMsi && FinancialEngine.daysUntil(
            FinancialEngine.nextUnpaidDueDateIso(ob, cardAccount = linkedAcc)
          ) < 0
        }
        val names = dueSoon.take(3).joinToString(", ") { ob ->
          val dueIso = FinancialEngine.nextUnpaidDueDateIso(ob, cardAccount = ob.linkedAccountId?.let { accountsMap[it] })
          "${ob.title} ($dueIso)"
        }
        val firstOb = dueSoon.first()
        val firstLinkedAcc = firstOb.linkedAccountId?.let { accountsMap[it] }
        val title = when {
          dueSoon.size == 1 -> NotificationReceiver.buildTitleForObligation(firstOb)
          overdueCount > 0 -> "Revisión diaria: $overdueCount vencido(s) (${dueSoon.size} por atender)"
          else -> "Revisión diaria: ${dueSoon.size} compromisos próximos"
        }
        val msg = when {
          dueSoon.size == 1 -> NotificationReceiver.buildMessageForObligation(
            ob = firstOb,
            hideAmounts = hideAmounts,
            paymentDueDay = firstLinkedAcc?.paymentDueDay,
            cardAccount = firstLinkedAcc
          )
          hideAmounts -> "Tienes ${dueSoon.size} compromiso(s) pendientes por revisar: $names"
          else -> "Tienes ${dueSoon.size} aviso(s)/pago(s) pendientes (${FinancialEngine.money(totalDue)}): $names"
        }
        val singleKind = if (dueSoon.size == 1) NotificationLogTracker.kindForObligation(firstOb) else "DIGEST"
        val logId = NotificationLogTracker.recordSent(
          context = applicationContext,
          obligationId = if (dueSoon.size == 1) firstOb.id else null,
          title = title,
          body = msg,
          kind = singleKind
        )
        postHighPriorityNotification(
          context = applicationContext,
          title = title,
          message = msg,
          notificationId = DAILY_DIGEST_NOTIFICATION_ID,
          hideAmounts = hideAmounts,
          obligationId = if (dueSoon.size == 1) firstOb.id else null,
          logId = logId,
          isCutoffNotice = dueSoon.size == 1 && firstOb.isCutoffNotice
        )
        prefs.edit().putString(KEY_LAST_DAILY_DIGEST_DATE, todayIso).apply()
      }
    }

    val requiresBatteryNotLow = isBatteryNotLowConstraintEnabled(applicationContext)
    activeReminders.forEach { ob ->
      val linkedAcc = ob.linkedAccountId?.let { accountsMap[it] }
      val delaySec = FinancialEngine.nextReminderDelaySeconds(ob, linkedAccount = linkedAcc)
      if (delaySec != null) {
        enqueueObligationWork(
          context = applicationContext,
          ob = ob,
          delaySeconds = delaySec,
          requiresBatteryNotLow = requiresBatteryNotLow
        )
      }
    }

    return Result.success()
  }

  companion object {
    const val PREFS_NAME = "flujocontrol_native_prefs"
    const val PREF_REQUIRES_BATTERY_NOT_LOW = "work_requires_battery_not_low"
    const val PREF_HIDE_NOTIFICATION_AMOUNTS = "pref_hide_notification_amounts"
    private const val KEY_LAST_DAILY_DIGEST_DATE = "work_last_daily_digest_date"
    private const val PREF_LAST_NOTIFIED_PERIOD_PREFIX = "rem_notified_period_"

    const val MAX_RETRY_ATTEMPTS = 3

    const val KEY_WORK_MODE = "key_work_mode"
    const val KEY_OBLIGATION_ID = "key_obligation_id"

    const val MODE_SINGLE_OBLIGATION = "MODE_SINGLE_OBLIGATION"
    const val MODE_DAILY_PERIODIC = "MODE_DAILY_PERIODIC"
    const val MODE_CUSTOM_NOTIFICATION = "MODE_CUSTOM_NOTIFICATION"

    const val UNIQUE_DAILY_WORK_NAME = "flujocontrol_daily_obligation_check"
    private const val UNIQUE_OBLIGATION_WORK_PREFIX = "flujocontrol_obligation_work_"
    private const val TAG_OBLIGATION_REMINDER_WORK = "tag_flujocontrol_obligation_reminder"
    private const val DAILY_DIGEST_NOTIFICATION_ID = 9482

    // Fase 3 (Sección 5.2.3): Cache de firmas por obligación para sincronización incremental (diff) fuera del hilo principal
    private val syncedSignatures = ConcurrentHashMap<String, String>()

    fun clearSyncCacheForTesting() {
      syncedSignatures.clear()
    }

    private fun buildReminderSignature(
      ob: ObligationEntity,
      requiresBatteryNotLow: Boolean,
      linkedAccount: AccountEntity? = null
    ): String {
      return listOf(
        ob.done,
        ob.reminderEnabled,
        ob.reminderDaysBefore,
        ob.reminderHour,
        ob.frequency,
        ob.dayOfMonth,
        ob.dayOfWeek,
        ob.dueDate,
        ob.anchorMonth,
        ob.isCutoffNotice,
        ob.lastPaidKey,
        ob.paidInstallments,
        ob.totalInstallments,
        linkedAccount?.type,
        linkedAccount?.cutoffDay,
        linkedAccount?.paymentDueDay,
        linkedAccount?.paymentDueDaysAfterCutoff,
        requiresBatteryNotLow
      ).joinToString("|")
    }

    @Synchronized
    fun markAndCheckShouldNotifyThisPeriod(
      context: Context,
      ob: ObligationEntity,
      cardAccount: com.example.data.local.AccountEntity? = null
    ): Boolean {
      val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      val unpaidDue = FinancialEngine.nextUnpaidDueDateIso(ob, cardAccount = cardAccount)
      val periodKey = "${FinancialEngine.periodKey(ob, unpaidDue)}_$unpaidDue"
      val prefKey = "$PREF_LAST_NOTIFIED_PERIOD_PREFIX${ob.id}"
      val lastNotified = prefs.getString(prefKey, null)
      if (lastNotified == periodKey) {
        return false
      }
      prefs.edit().putString(prefKey, periodKey).apply()
      return true
    }

    fun hasNotificationPermission(context: Context): Boolean {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val granted = ContextCompat.checkSelfPermission(
          context,
          Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return false
      }
      return try {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
      } catch (_: Exception) {
        true
      }
    }

    fun isBatteryNotLowConstraintEnabled(context: Context): Boolean {
      val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      return prefs.getBoolean(PREF_REQUIRES_BATTERY_NOT_LOW, true)
    }

    fun isHideNotificationAmountsEnabled(context: Context): Boolean {
      val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      return prefs.getBoolean(PREF_HIDE_NOTIFICATION_AMOUNTS, false)
    }

    fun setHideNotificationAmountsEnabled(context: Context, enabled: Boolean) {
      context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(PREF_HIDE_NOTIFICATION_AMOUNTS, enabled)
        .apply()
    }

    fun buildWorkConstraints(requiresBatteryNotLow: Boolean = true): Constraints {
      return Constraints.Builder()
        .setRequiresBatteryNotLow(requiresBatteryNotLow)
        .build()
    }

    fun isDeviceBatteryHealthyForBackgroundWork(context: Context): Boolean {
      return try {
        val batteryStatus: Intent? = IntentFilter(Intent.ACTION_BATTERY_CHANGED).let { filter ->
          context.applicationContext.registerReceiver(null, filter)
        }
        if (batteryStatus == null) return true

        val status = batteryStatus.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
          status == BatteryManager.BATTERY_STATUS_FULL

        if (isCharging) return true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
          val batteryLow = batteryStatus.getBooleanExtra(BatteryManager.EXTRA_BATTERY_LOW, false)
          if (batteryLow) return false
        }

        val level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) {
          val pct = (level * 100) / scale
          pct > 15
        } else {
          true
        }
      } catch (_: Exception) {
        true
      }
    }

    fun getDeviceBatteryStatusSummary(context: Context): String {
      return try {
        val batteryStatus: Intent = IntentFilter(Intent.ACTION_BATTERY_CHANGED).let { filter ->
          context.applicationContext.registerReceiver(null, filter)
        } ?: return "Batería óptima"

        val status = batteryStatus.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
          status == BatteryManager.BATTERY_STATUS_FULL
        val level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 100
        val healthy = isDeviceBatteryHealthyForBackgroundWork(context)
        when {
          isCharging -> "Cargando ($pct%)"
          healthy -> "Nivel óptimo ($pct%)"
          else -> "Batería baja ($pct% - tareas pospuestas)"
        }
      } catch (_: Exception) {
        "Batería verificada"
      }
    }

    /**
     * Crea el Data de entrada para WorkManager conteniendo únicamente el modo y el ID de la obligación,
     * sin montos ni conceptos financieros en texto plano (Sección 3.3.2).
     */
    fun buildSafeObligationInputData(obligationId: String): Data {
      return Data.Builder()
        .putString(KEY_WORK_MODE, MODE_SINGLE_OBLIGATION)
        .putString(KEY_OBLIGATION_ID, obligationId)
        .build()
    }

    fun enqueueObligationWork(
      context: Context,
      ob: ObligationEntity,
      delaySeconds: Long? = FinancialEngine.nextReminderDelaySeconds(ob),
      requiresBatteryNotLow: Boolean = isBatteryNotLowConstraintEnabled(context)
    ): Boolean {
      val workManager = try {
        WorkManager.getInstance(context.applicationContext)
      } catch (_: Exception) {
        return false
      }
      val uniqueWorkName = "$UNIQUE_OBLIGATION_WORK_PREFIX${ob.id}"

      if (delaySeconds == null || ob.done || !ob.reminderEnabled) {
        workManager.cancelUniqueWork(uniqueWorkName)
        return false
      }

      val constraints = buildWorkConstraints(requiresBatteryNotLow = requiresBatteryNotLow)
      val inputData = buildSafeObligationInputData(ob.id)

      val workRequest = OneTimeWorkRequestBuilder<ReminderNotificationWorker>()
        .setConstraints(constraints)
        .setInitialDelay(delaySeconds.coerceAtLeast(5L), TimeUnit.SECONDS)
        .setInputData(inputData)
        .setBackoffCriteria(
          BackoffPolicy.EXPONENTIAL,
          WorkRequest.MIN_BACKOFF_MILLIS,
          TimeUnit.MILLISECONDS
        )
        .addTag(TAG_OBLIGATION_REMINDER_WORK)
        .build()

      workManager.enqueueUniqueWork(
        uniqueWorkName,
        ExistingWorkPolicy.REPLACE,
        workRequest
      )
      val scheduledAtMillis = System.currentTimeMillis() + delaySeconds.coerceAtLeast(5L) * 1000L
      NotificationLogTracker.recordScheduledAsync(context.applicationContext, ob, scheduledAtMillis)
      return true
    }

    fun cancelObligationWork(context: Context, obligationId: String) {
      try {
        val workManager = WorkManager.getInstance(context.applicationContext)
        workManager.cancelUniqueWork("$UNIQUE_OBLIGATION_WORK_PREFIX$obligationId")
      } catch (e: Exception) {
        AppLogger.w("ReminderWorker", "No se pudo cancelar trabajo de obligación $obligationId", e)
      }
    }

    fun enqueueDailyPeriodicCheck(
      context: Context,
      requiresBatteryNotLow: Boolean = isBatteryNotLowConstraintEnabled(context)
    ) {
      try {
        val workManager = WorkManager.getInstance(context.applicationContext)
        val constraints = buildWorkConstraints(requiresBatteryNotLow = requiresBatteryNotLow)
        val inputData = Data.Builder()
          .putString(KEY_WORK_MODE, MODE_DAILY_PERIODIC)
          .build()

        val periodicRequest = PeriodicWorkRequestBuilder<ReminderNotificationWorker>(
          24, TimeUnit.HOURS,
          2, TimeUnit.HOURS
        )
          .setConstraints(constraints)
          .setInputData(inputData)
          .setBackoffCriteria(
            BackoffPolicy.EXPONENTIAL,
            WorkRequest.MIN_BACKOFF_MILLIS,
            TimeUnit.MILLISECONDS
          )
          .addTag(TAG_OBLIGATION_REMINDER_WORK)
          .build()

        workManager.enqueueUniquePeriodicWork(
          UNIQUE_DAILY_WORK_NAME,
          ExistingPeriodicWorkPolicy.UPDATE,
          periodicRequest
        )
      } catch (e: Exception) {
        AppLogger.w("ReminderWorker", "No se pudo programar revisión periódica diaria", e)
      }
    }

    @Suppress("UNUSED_PARAMETER")
    fun scheduleCustomWorkNotification(
      context: Context,
      title: String = "",
      message: String = "",
      delaySeconds: Long,
      requiresBatteryNotLow: Boolean = isBatteryNotLowConstraintEnabled(context)
    ) {
      try {
        val workManager = WorkManager.getInstance(context.applicationContext)
        val constraints = buildWorkConstraints(requiresBatteryNotLow = requiresBatteryNotLow)
        val inputData = Data.Builder()
          .putString(KEY_WORK_MODE, MODE_CUSTOM_NOTIFICATION)
          .build()

        val customRequest = OneTimeWorkRequestBuilder<ReminderNotificationWorker>()
          .setConstraints(constraints)
          .setInitialDelay(delaySeconds.coerceAtLeast(1L), TimeUnit.SECONDS)
          .setInputData(inputData)
          .setBackoffCriteria(
            BackoffPolicy.EXPONENTIAL,
            WorkRequest.MIN_BACKOFF_MILLIS,
            TimeUnit.MILLISECONDS
          )
          .build()

        workManager.enqueue(customRequest)
      } catch (e: Exception) {
        AppLogger.w("ReminderWorker", "No se pudo encolar notificación personalizada", e)
      }
    }

    /**
     * Fase 3 (Secciones 5.2.1 y 5.2.3):
     * Sincroniza obligaciones mediante diff incremental (solo reprograma las que cambiaron de firma
     * y cancela las que se eliminaron o desactivaron).
     */
    fun syncAllObligationWork(
      context: Context,
      obligations: List<ObligationEntity>,
      requiresBatteryNotLow: Boolean = isBatteryNotLowConstraintEnabled(context),
      forceAll: Boolean = false,
      accounts: List<AccountEntity> = emptyList()
    ): Int {
      enqueueDailyPeriodicCheck(context, requiresBatteryNotLow = requiresBatteryNotLow)
      val currentIds = obligations.map { it.id }.toSet()
      val accountsById = accounts.associateBy { it.id }

      // Cancelar obligaciones que fueron eliminadas
      val removedIds = syncedSignatures.keys.filter { it !in currentIds }
      for (removedId in removedIds) {
        syncedSignatures.remove(removedId)
        cancelObligationWork(context, removedId)
        NotificationReceiver.cancelObligationAlarm(context, removedId)
      }

      var activeCount = 0
      obligations.forEach { ob ->
        val linkedAcc = ob.linkedAccountId?.let { accountsById[it] }
        val newSig = buildReminderSignature(ob, requiresBatteryNotLow, linkedAcc)
        val oldSig = syncedSignatures[ob.id]
        val changed = forceAll || oldSig != newSig

        if (FinancialEngine.isCreditCardMsiObligation(ob, linkedAcc)) {
          if (changed) {
            cancelObligationWork(context, ob.id)
            NotificationReceiver.cancelObligationAlarm(context, ob.id)
            syncedSignatures[ob.id] = newSig
          }
          return@forEach
        }

        if (!ob.done && ob.reminderEnabled) {
          val delaySec = FinancialEngine.nextReminderDelaySeconds(ob, linkedAccount = linkedAcc)
          if (delaySec != null) {
            activeCount++
            if (changed) {
              enqueueObligationWork(
                context = context,
                ob = ob,
                delaySeconds = delaySec,
                requiresBatteryNotLow = requiresBatteryNotLow
              )
              NotificationReceiver.scheduleExactBackupAlarmIfPermitted(
                context = context,
                ob = ob,
                delaySeconds = delaySec
              )
              syncedSignatures[ob.id] = newSig
            }
          } else {
            cancelObligationWork(context, ob.id)
            NotificationReceiver.cancelObligationAlarm(context, ob.id)
            syncedSignatures[ob.id] = newSig
          }
        } else {
          if (changed) {
            cancelObligationWork(context, ob.id)
            NotificationReceiver.cancelObligationAlarm(context, ob.id)
            syncedSignatures[ob.id] = newSig
          }
        }
      }
      return activeCount
    }

    const val EXTRA_OPEN_SCREEN = "extra_open_screen"
    const val EXTRA_NOTIFICATION_LOG_ID = "extra_notification_log_id"
    const val EXTRA_OBLIGATION_ID = "extra_obligation_id"

    fun postHighPriorityNotification(
      context: Context,
      title: String,
      message: String,
      notificationId: Int,
      hideAmounts: Boolean = isHideNotificationAmountsEnabled(context),
      obligationId: String? = null,
      logId: String? = null,
      @Suppress("UNUSED_PARAMETER") isCutoffNotice: Boolean = false
    ) {
      // Fase 3 (Sección 5.2.2): Verificar permiso POST_NOTIFICATIONS y canales habilitados antes de notify()
      if (!hasNotificationPermission(context)) {
        return
      }

      val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = NotificationChannel(
          NotificationReceiver.CHANNEL_ID,
          "Recordatorios de FlujoControl Pro",
          NotificationManager.IMPORTANCE_HIGH
        ).apply {
          description = "Avisos de pagos próximos, vencimientos, fechas de corte y recordatorios financieros"
          enableVibration(true)
          lockscreenVisibility = if (hideAmounts) {
            android.app.Notification.VISIBILITY_SECRET
          } else {
            android.app.Notification.VISIBILITY_PRIVATE
          }
        }
        notificationManager.createNotificationChannel(channel)
      }

      val resolvedReqBase = (logId?.hashCode() ?: notificationId).let { if (it == 0) 7001 else it }

      val openAppIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(EXTRA_OPEN_SCREEN, com.example.domain.AppScreen.NOTIFICATIONS.route)
        if (!logId.isNullOrBlank()) putExtra(EXTRA_NOTIFICATION_LOG_ID, logId)
        if (!obligationId.isNullOrBlank()) putExtra(EXTRA_OBLIGATION_ID, obligationId)
      }
      val pendingIntent = PendingIntent.getActivity(
        context,
        resolvedReqBase,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
      )

      val dismissIntent = Intent(context, NotificationActionReceiver::class.java).apply {
        action = NotificationActionReceiver.ACTION_NOTIFICATION_DISMISSED
        if (!logId.isNullOrBlank()) {
          putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_LOG_ID, logId)
        }
      }
      val deletePendingIntent = if (!logId.isNullOrBlank()) {
        PendingIntent.getBroadcast(
          context,
          resolvedReqBase + 17,
          dismissIntent,
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
      } else {
        null
      }

      val publicNotification = NotificationCompat.Builder(context, NotificationReceiver.CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("FlujoControl Pro")
        .setContentText("Tienes un compromiso financiero próximo por revisar.")
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .build()

      val visibility = if (hideAmounts) {
        NotificationCompat.VISIBILITY_SECRET
      } else {
        NotificationCompat.VISIBILITY_PRIVATE
      }

      val builder = NotificationCompat.Builder(context, NotificationReceiver.CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle(title)
        .setContentText(message)
        .setStyle(NotificationCompat.BigTextStyle().bigText(message))
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setVisibility(visibility)
        .setPublicVersion(publicNotification)
        .setAutoCancel(true)
        .setContentIntent(pendingIntent)

      if (deletePendingIntent != null) {
        builder.setDeleteIntent(deletePendingIntent)
      }

      // Nunca se agregan botones de confirmar/pagar en avisos de corte (Punto 1b)
      notificationManager.notify(notificationId, builder.build())
    }
  }
}
