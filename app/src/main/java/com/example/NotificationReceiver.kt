package com.example

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.ObligationEntity
import com.example.data.security.AppLogger
import com.example.data.security.NotificationIdGenerator
import com.example.data.security.SecurityAuditLogger
import com.example.domain.FinancialEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Fase 1 (Secciones 3.3.1, 3.3.2, 3.3.3) y Fase 3 (Secciones 5.1.3, 5.2.1, 5.2.2, 5.3.4):
 * - WorkManager (`ReminderNotificationWorker`) es la vía principal de recordatorios.
 * - `AlarmManager` actúa únicamente como respaldo exacto (`setExactAndAllowWhileIdle`) cuando
 *   `canScheduleExactAlarms()` está disponible y concedido.
 * - Cuando dispara por una vía, cancela la otra para esa misma obligación y verifica
 *   `ReminderNotificationWorker.markAndCheckShouldNotifyThisPeriod(context, ob)` para garantizar
 *   que cada obligación emita **un único recordatorio** por periodo.
 * - Usa `goAsync()` con `CoroutineScope(SupervisorJob() + Dispatchers.IO)` cancelado en `finally` (Sección 5.3.4).
 * - Si la batería está baja, no reprograma bucles de 60s; deja que la tarea periódica diaria de WorkManager
 *   (`setRequiresBatteryNotLow(true)`) la recupere cuando la batería sea saludable (Sección 5.1.3).
 */
class NotificationReceiver : BroadcastReceiver() {

  override fun onReceive(context: Context, intent: Intent) {
    val action = intent.action
    when (action) {
      Intent.ACTION_BOOT_COMPLETED,
      Intent.ACTION_MY_PACKAGE_REPLACED -> {
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
          try {
            val dao = FlujoControlDatabase.getDatabase(context).dao()
            val obligations = dao.getAllObligationsList()
            val accounts = dao.getAllAccountsList()
            val requiresBatteryNotLow = ReminderNotificationWorker.isBatteryNotLowConstraintEnabled(context)
            ReminderNotificationWorker.syncAllObligationWork(
              context = context,
              obligations = obligations,
              requiresBatteryNotLow = requiresBatteryNotLow,
              forceAll = true,
              accounts = accounts
            )
            AutoBackupManager.syncScheduleFromPreferences(context)
            QuickAddNotificationManager.refreshIfEnabled(context)
          } catch (e: Exception) {
            AppLogger.e("NotificationReceiver", "Error al reprogramar avisos tras arranque", e)
          } finally {
            pendingResult?.finish()
            scope.cancel()
          }
        }
      }

      ACTION_TRIGGER_OBLIGATION_REMINDER -> {
        val obligationId = intent.getStringExtra(EXTRA_OBLIGATION_ID)?.trim()
        val isInternalTest = intent.getBooleanExtra(EXTRA_INTERNAL_TEST, false)

        if (obligationId.isNullOrBlank() && !isInternalTest) {
          SecurityAuditLogger.record(
            SecurityAuditLogger.Category.INTENT_REJECTED,
            "Broadcast rechazado: falta EXTRA_OBLIGATION_ID en ACTION_TRIGGER_OBLIGATION_REMINDER"
          )
          return
        }

        val requiresBatteryNotLow = ReminderNotificationWorker.isBatteryNotLowConstraintEnabled(context)
        // Fase 3 (Sección 5.1.3): Si la batería está baja, NO re-encolar a 60s en bucle;
        // WorkManager con setRequiresBatteryNotLow(true) y la revisión periódica diaria lo ejecutarán al recuperar batería.
        if (requiresBatteryNotLow && !ReminderNotificationWorker.isDeviceBatteryHealthyForBackgroundWork(context)) {
          return
        }

        if (obligationId.isNullOrBlank()) {
          SecurityAuditLogger.record(
            SecurityAuditLogger.Category.INTENT_REJECTED,
            "Broadcast rechazado: falta obligationId válido"
          )
          return
        }

        val validObligationId = obligationId
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
          try {
            val dao = FlujoControlDatabase.getDatabase(context).dao()
            val ob = dao.getObligationById(validObligationId)
            if (ob == null) {
              SecurityAuditLogger.record(
                SecurityAuditLogger.Category.INTENT_REJECTED,
                "Broadcast rechazado: obligationId inexistente"
              )
              return@launch
            }

            // Cancelar el trabajo puntual de WorkManager para evitar doble disparo
            ReminderNotificationWorker.cancelObligationWork(context, ob.id)

            val linkedAccount = ob.linkedAccountId?.let { dao.getAccountById(it) }
            if (FinancialEngine.isCreditCardMsiObligation(ob, linkedAccount)) {
              cancelObligationAlarm(context, ob.id)
              return@launch
            }
            if (!ob.done && ob.reminderEnabled && !FinancialEngine.isObligationPaidThisPeriod(ob, linkedAccount = linkedAccount)) {
              if (ReminderNotificationWorker.markAndCheckShouldNotifyThisPeriod(context, ob, cardAccount = linkedAccount)) {
                val hideAmounts = ReminderNotificationWorker.isHideNotificationAmountsEnabled(context)
                val title = buildTitleForObligation(ob)
                val message = buildMessageForObligation(
                  ob = ob,
                  hideAmounts = hideAmounts,
                  paymentDueDay = linkedAccount?.paymentDueDay,
                  cardAccount = linkedAccount
                )
                val notificationId = NotificationIdGenerator.idForObligation(context, ob.id)
                val logId = NotificationLogTracker.recordSent(
                  context = context,
                  obligationId = ob.id,
                  title = title,
                  body = message,
                  kind = NotificationLogTracker.kindForObligation(ob)
                )
                ReminderNotificationWorker.postHighPriorityNotification(
                  context = context,
                  title = title,
                  message = message,
                  notificationId = notificationId,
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
                linkedAccount = linkedAccount
              )
              if (nextDelay != null) {
                ReminderNotificationWorker.enqueueObligationWork(
                  context = context,
                  ob = ob,
                  delaySeconds = nextDelay,
                  requiresBatteryNotLow = requiresBatteryNotLow
                )
                scheduleExactBackupAlarmIfPermitted(context, ob, nextDelay)
              }
            }
          } catch (e: Exception) {
            AppLogger.e("NotificationReceiver", "Error al procesar alarma de obligación", e)
          } finally {
            pendingResult?.finish()
            scope.cancel()
          }
        }
      }

      else -> {
        SecurityAuditLogger.record(
          SecurityAuditLogger.Category.INTENT_REJECTED,
          "Broadcast rechazado por acción no autorizada: ${action ?: "null"}"
        )
      }
    }
  }

  companion object {
    const val CHANNEL_ID = "flujocontrol_reminders"
    const val ACTION_TRIGGER_OBLIGATION_REMINDER = "com.aistudio.flujocontrol.pro.ACTION_TRIGGER_OBLIGATION_REMINDER"
    const val INTERNAL_PERMISSION = "com.aistudio.flujocontrol.pro.permission.INTERNAL_NOTIFICATION"
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_MESSAGE = "extra_message"
    const val EXTRA_OBLIGATION_ID = "extra_obligation_id"
    const val EXTRA_INTERNAL_TEST = "extra_internal_test"

    fun buildTitleForObligation(ob: ObligationEntity): String {
      return when {
        ob.type == "INCOME" -> "Próximo ingreso: ${ob.title}"
        ob.isCutoffNotice -> "Aviso de fecha de corte: ${ob.title}"
        else -> "Pago programado próximo: ${ob.title}"
      }
    }

    fun buildMessageForObligation(
      ob: ObligationEntity,
      hideAmounts: Boolean = false,
      paymentDueDay: Int? = null,
      cardAccount: com.example.data.local.AccountEntity? = null
    ): String {
      val catBadge = ob.category.takeIf { it.isNotBlank() && !it.startsWith("Sin categor", ignoreCase = true) }
        ?.let { " [$it]" } ?: ""
      if (ob.isCutoffNotice) {
        val cardLabel = ob.title
          .removePrefix("Corte de tarjeta:")
          .removePrefix("Corte de tarjeta")
          .trim()
          .ifBlank { ob.title }
        val resolvedDueDay = cardAccount?.takeIf { it.type == "CREDIT" }
          ?.let { FinancialEngine.effectiveCardPaymentDueDay(it) }
          ?: paymentDueDay
        val dueSuffix = when {
          cardAccount?.type == "CREDIT" && cardAccount.paymentDueDaysAfterCutoff != null && cardAccount.cutoffDay != null -> {
            val effDate = FinancialEngine.statementCycleDueDate(cardAccount)
            " Tu fecha límite de pago es el ${FinancialEngine.formatShortDayMonth(effDate.toString())} (${cardAccount.paymentDueDaysAfterCutoff} días después del corte)."
          }
          resolvedDueDay != null -> " Tu fecha límite de pago es el día $resolvedDueDay."
          else -> ""
        }
        return "Aviso: hoy es el corte de tu tarjeta $cardLabel. Esto no es un pago.$dueSuffix"
      }
      val dueIso = FinancialEngine.nextUnpaidDueDateIso(ob, cardAccount = cardAccount)
      val isCreditMsi = cardAccount?.type == "CREDIT" && ob.totalInstallments != null
      val isOverdue = !isCreditMsi && FinancialEngine.daysUntil(dueIso) < 0
      val dueLabel = if (isOverdue) "Venció: $dueIso (atrasado)" else "Vence: $dueIso"
      val dateLabel = if (isOverdue) "Vencido: $dueIso (atrasado)" else "Fecha: $dueIso"
      if (hideAmounts) {
        return when {
          ob.type == "INCOME" ->
            "Tienes un ingreso programado$catBadge (${FinancialEngine.reminderBadgeLabel(ob)}) • $dateLabel"
          else ->
            "Tienes un compromiso financiero próximo$catBadge (${FinancialEngine.reminderBadgeLabel(ob)}) • $dueLabel"
        }
      }
      return when {
        ob.type == "INCOME" ->
          "Recibirás ${FinancialEngine.money(ob.amount)}$catBadge (${FinancialEngine.reminderBadgeLabel(ob)}) • $dateLabel"
        else ->
          "Recuerda cubrir ${FinancialEngine.money(ob.amount)}$catBadge (${FinancialEngine.reminderBadgeLabel(ob)}) • $dueLabel"
      }
    }

    fun canScheduleExactAlarmsSafely(context: Context): Boolean {
      return try {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          alarmManager.canScheduleExactAlarms()
        } else {
          true
        }
      } catch (_: Exception) {
        false
      }
    }

    @Suppress("UNUSED_PARAMETER")
    fun scheduleAlarm(
      context: Context,
      title: String = "",
      message: String = "",
      delaySeconds: Long,
      requestCode: Int = NotificationIdGenerator.nextId(context),
      obligationId: String? = null
    ) {
      val requiresBatteryNotLow = ReminderNotificationWorker.isBatteryNotLowConstraintEnabled(context)
      if (obligationId.isNullOrBlank()) {
        // Vía principal: WorkManager
        ReminderNotificationWorker.scheduleCustomWorkNotification(
          context = context,
          delaySeconds = delaySeconds,
          requiresBatteryNotLow = requiresBatteryNotLow
        )
        return
      }

      if (!canScheduleExactAlarmsSafely(context)) {
        return
      }

      val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
      val intent = Intent(context.applicationContext, NotificationReceiver::class.java).apply {
        action = ACTION_TRIGGER_OBLIGATION_REMINDER
        `package` = context.packageName
        putExtra(EXTRA_OBLIGATION_ID, obligationId)
      }
      val pendingIntent = PendingIntent.getBroadcast(
        context.applicationContext,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
      )
      val triggerAtMillis = System.currentTimeMillis() + (delaySeconds * 1000L)

      try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
          alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        } else {
          alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
      } catch (e: SecurityException) {
        AppLogger.w("NotificationReceiver", "Permiso de alarma exacta no concedido", e)
      } catch (e: Exception) {
        AppLogger.w("NotificationReceiver", "Error al programar alarma exacta en AlarmManager", e)
      }
    }

    fun scheduleExactBackupAlarmIfPermitted(
      context: Context,
      ob: ObligationEntity,
      delaySeconds: Long? = FinancialEngine.nextReminderDelaySeconds(ob)
    ): Boolean {
      if (delaySeconds == null || ob.done || !ob.reminderEnabled) {
        cancelObligationAlarm(context, ob.id)
        return false
      }
      if (!canScheduleExactAlarmsSafely(context)) {
        return false
      }
      val requestCode = NotificationIdGenerator.idForObligation(context, ob.id)
      scheduleAlarm(
        context = context,
        delaySeconds = delaySeconds,
        requestCode = requestCode,
        obligationId = ob.id
      )
      return true
    }

    fun cancelObligationAlarm(context: Context, obligationId: String) {
      try {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context.applicationContext, NotificationReceiver::class.java).apply {
          action = ACTION_TRIGGER_OBLIGATION_REMINDER
          `package` = context.packageName
        }
        val requestCode = NotificationIdGenerator.idForObligation(context, obligationId)
        val pendingIntent = PendingIntent.getBroadcast(
          context.applicationContext,
          requestCode,
          intent,
          PendingIntent.FLAG_NO_CREATE or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        if (pendingIntent != null) {
          alarmManager.cancel(pendingIntent)
          pendingIntent.cancel()
        }
      } catch (_: Exception) {
      }
    }

    /**
     * Punto de entrada unificado que delega la sincronización incremental (con diff) a `ReminderNotificationWorker`.
     */
    fun syncAllObligationAlarms(
      context: Context,
      obligations: List<ObligationEntity>,
      requiresBatteryNotLow: Boolean = ReminderNotificationWorker.isBatteryNotLowConstraintEnabled(context),
      forceAll: Boolean = false,
      accounts: List<AccountEntity> = emptyList()
    ): Int {
      return ReminderNotificationWorker.syncAllObligationWork(
        context = context,
        obligations = obligations,
        requiresBatteryNotLow = requiresBatteryNotLow,
        forceAll = forceAll,
        accounts = accounts
      )
    }
  }
}
