package com.example

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.data.security.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Bug 2 (v6.2.9 / code 19):
 * ForegroundService dedicado (`specialUse`) propietario de la notificación permanente de acceso rápido
 * (`QUICK_ADD_NOTIFICATION_ID = 9901`) para evitar que MIUI/HyperOS/Android la cierren en segundo plano.
 */
class QuickAddForegroundService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val appCtx = applicationContext
    QuickAddNotificationManager.ensureChannelExists(appCtx)
    val placeholder = QuickAddNotificationManager.buildLightForegroundNotification(appCtx)
    startForegroundCompat(QuickAddNotificationManager.QUICK_ADD_NOTIFICATION_ID, placeholder)

    val action = intent?.action
    if (action == ACTION_STOP ||
      !QuickAddNotificationManager.isEnabled(appCtx) ||
      QuickAddNotificationManager.diagnoseUnavailableReason(appCtx) != null
    ) {
      stopForegroundCompat()
      QuickAddNotificationManager.cancelNotification(appCtx)
      stopSelf()
      return START_NOT_STICKY
    }

    val statusFeedback = intent?.getStringExtra(EXTRA_STATUS_FEEDBACK)
    serviceScope.launch {
      try {
        QuickAddNotificationManager.buildAndPublish(appCtx, statusFeedback = statusFeedback)
      } catch (t: Throwable) {
        AppLogger.w("QuickAddFgs", "Error al actualizar notificación desde QuickAddForegroundService", t)
      }
    }
    return START_STICKY
  }

  override fun onDestroy() {
    serviceScope.cancel()
    super.onDestroy()
  }

  private fun startForegroundCompat(notificationId: Int, notification: Notification) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      startForeground(
        notificationId,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
      )
    } else {
      startForeground(notificationId, notification)
    }
  }

  private fun stopForegroundCompat() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      stopForeground(STOP_FOREGROUND_REMOVE)
    } else {
      @Suppress("DEPRECATION")
      stopForeground(true)
    }
  }

  companion object {
    const val ACTION_START_OR_REFRESH = "com.aistudio.flujocontrol.pro.ACTION_QUICK_ADD_FGS_START"
    const val ACTION_STOP = "com.aistudio.flujocontrol.pro.ACTION_QUICK_ADD_FGS_STOP"
    const val EXTRA_STATUS_FEEDBACK = "extra_quick_add_status_feedback"

    fun startOrRefresh(context: Context, statusFeedback: String? = null): Boolean {
      val appCtx = context.applicationContext
      if (!QuickAddNotificationManager.isEnabled(appCtx)) {
        stop(appCtx)
        return false
      }
      if (QuickAddNotificationManager.diagnoseUnavailableReason(appCtx) != null) {
        return false
      }
      val serviceIntent = Intent(appCtx, QuickAddForegroundService::class.java).apply {
        action = ACTION_START_OR_REFRESH
        if (!statusFeedback.isNullOrBlank()) {
          putExtra(EXTRA_STATUS_FEEDBACK, statusFeedback)
        }
      }
      return try {
        ContextCompat.startForegroundService(appCtx, serviceIntent)
        true
      } catch (t: Throwable) {
        AppLogger.w(
          "QuickAddFgs",
          "No se pudo iniciar QuickAddForegroundService desde el contexto actual (${t.javaClass.simpleName})",
          t
        )
        false
      }
    }

    fun stop(context: Context) {
      val appCtx = context.applicationContext
      runCatching {
        appCtx.stopService(Intent(appCtx, QuickAddForegroundService::class.java))
      }
    }
  }
}
