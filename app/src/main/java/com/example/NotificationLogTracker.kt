package com.example

import android.content.Context
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.NotificationLogEntity
import com.example.data.local.ObligationEntity
import com.example.data.security.AppLogger
import com.example.domain.FinancialEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Administrador de trazabilidad de notificaciones en `notification_logs` (Ronda 4 Punto 4):
 * Registra cada aviso en todo su ciclo de vida:
 * SCHEDULED -> SENT -> READ / DISMISSED / MISSED.
 */
object NotificationLogTracker {

  private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  fun kindForObligation(ob: ObligationEntity): String =
    if (ob.isCutoffNotice) "CUTOFF" else "PAYMENT"

  suspend fun recordScheduled(
    context: Context,
    ob: ObligationEntity,
    scheduledAtMillis: Long
  ): String? {
    return try {
      val dao = FlujoControlDatabase.getDatabase(context.applicationContext).dao()
      val now = System.currentTimeMillis()
      dao.markExpiredNotificationsMissed(now - 24L * 60L * 60L * 1000L)

      val title = NotificationReceiver.buildTitleForObligation(ob)
      val hideAmounts = ReminderNotificationWorker.isHideNotificationAmountsEnabled(context)
      val linkedAccount = ob.linkedAccountId?.let { dao.getAccountById(it) }
      val body = NotificationReceiver.buildMessageForObligation(
        ob = ob,
        hideAmounts = hideAmounts,
        paymentDueDay = linkedAccount?.paymentDueDay,
        cardAccount = linkedAccount
      )

      val existing = dao.getLatestScheduledNotificationForObligation(ob.id)
      val id = existing?.id ?: FinancialEngine.uid()
      val entry = NotificationLogEntity(
        id = id,
        obligationId = ob.id,
        title = title,
        body = body,
        kind = kindForObligation(ob),
        scheduledAt = scheduledAtMillis,
        sentAt = existing?.sentAt,
        status = "SCHEDULED",
        createdAt = existing?.createdAt ?: now
      )
      dao.upsertNotificationLog(entry)
      id
    } catch (e: Throwable) {
      AppLogger.w("NotifTracker", "Error al registrar notificación programada", e)
      null
    }
  }

  fun recordScheduledAsync(
    context: Context,
    ob: ObligationEntity,
    scheduledAtMillis: Long
  ) {
    ioScope.launch {
      recordScheduled(context, ob, scheduledAtMillis)
    }
  }

  suspend fun recordSent(
    context: Context,
    obligationId: String? = null,
    title: String,
    body: String,
    kind: String = "REMINDER",
    explicitLogId: String? = null
  ): String {
    val now = System.currentTimeMillis()
    val fallbackId = explicitLogId ?: FinancialEngine.uid()
    return try {
      val dao = FlujoControlDatabase.getDatabase(context.applicationContext).dao()
      val existingScheduled = when {
        explicitLogId != null -> dao.getNotificationLogById(explicitLogId)
        !obligationId.isNullOrBlank() -> dao.getLatestScheduledNotificationForObligation(obligationId)
        else -> null
      }
      if (existingScheduled != null) {
        dao.markNotificationLogSent(
          id = existingScheduled.id,
          sentAt = now,
          title = title,
          body = body
        )
        existingScheduled.id
      } else {
        val log = NotificationLogEntity(
          id = fallbackId,
          obligationId = obligationId,
          title = title,
          body = body,
          kind = kind,
          scheduledAt = now,
          sentAt = now,
          status = "SENT",
          createdAt = now
        )
        dao.upsertNotificationLog(log)
        fallbackId
      }
    } catch (e: Throwable) {
      AppLogger.w("NotifTracker", "Error al registrar notificación enviada", e)
      fallbackId
    }
  }

  suspend fun markRead(context: Context, logId: String) {
    if (logId.isBlank()) return
    try {
      FlujoControlDatabase.getDatabase(context.applicationContext).dao().markNotificationLogRead(logId)
    } catch (e: Throwable) {
      AppLogger.w("NotifTracker", "Error al marcar notificación como leída", e)
    }
  }

  fun markReadAsync(context: Context, logId: String) {
    if (logId.isBlank()) return
    ioScope.launch {
      markRead(context, logId)
    }
  }

  suspend fun markDismissed(context: Context, logId: String) {
    if (logId.isBlank()) return
    try {
      FlujoControlDatabase.getDatabase(context.applicationContext).dao().markNotificationLogDismissed(logId)
    } catch (e: Throwable) {
      AppLogger.w("NotifTracker", "Error al marcar notificación como descartada", e)
    }
  }

  suspend fun refreshMissedStatuses(
    context: Context,
    gracePeriodMs: Long = 24L * 60L * 60L * 1000L
  ) {
    try {
      val cutoff = System.currentTimeMillis() - gracePeriodMs
      FlujoControlDatabase.getDatabase(context.applicationContext).dao().markExpiredNotificationsMissed(cutoff)
    } catch (e: Throwable) {
      AppLogger.w("NotifTracker", "Error al actualizar notificaciones perdidas", e)
    }
  }
}
