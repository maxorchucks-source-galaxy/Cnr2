package com.example

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.example.data.local.AccountingValidationException
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.domain.FinancialEngine
import com.example.domain.FinancialValidation
import com.example.domain.Money
import com.example.domain.MovementType
import com.example.domain.formatMxn
import com.example.domain.formatMxn0
import com.example.domain.toCents
import com.example.widget.FlujoQuickWidgetProvider
import com.example.widget.QuickMovementWidgetActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Receiver interno (`exported="false"`) para acciones lanzadas desde notificaciones del sistema
 * (DeleteIntent -> DISMISSED, botón manual del widget de divisas, y respuesta rápida en línea RemoteInput).
 */
class NotificationActionReceiver : BroadcastReceiver() {

  override fun onReceive(context: Context, intent: Intent) {
    val action = intent.action ?: return
    val appContext = context.applicationContext
    when (action) {
      ACTION_NOTIFICATION_DISMISSED -> {
        val logId = intent.getStringExtra(EXTRA_NOTIFICATION_LOG_ID)?.trim()
        if (logId.isNullOrBlank()) return
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
          try {
            NotificationLogTracker.markDismissed(appContext, logId)
          } catch (e: Throwable) {
            AppLogger.w("NotifActionReceiver", "Error al procesar descarte de notificación", e)
          } finally {
            pendingResult?.finish()
            scope.cancel()
          }
        }
      }

      ACTION_REFRESH_CURRENCY_WIDGET -> {
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
          try {
            ExchangeRateRepositoryHelper.refresh(appContext)
          } catch (e: Throwable) {
            AppLogger.w("NotifActionReceiver", "Error al actualizar divisas desde widget", e)
          } finally {
            pendingResult?.finish()
            scope.cancel()
          }
        }
      }

      ACTION_QUICK_ADD_REPLY -> {
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
          try {
            handleQuickAddReply(appContext, intent)
          } catch (e: Throwable) {
            AppLogger.e("QuickAddReply", "Error inesperado procesando respuesta rápida en notificación", e)
          } finally {
            pendingResult?.finish()
            scope.cancel()
          }
        }
      }
    }
  }

  private object ExchangeRateRepositoryHelper {
    suspend fun refresh(appContext: Context) {
      com.example.domain.ExchangeRateRepository.fetchAndPersistLiveRates(appContext)
      FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
    }
  }

  companion object {
    const val ACTION_NOTIFICATION_DISMISSED = "com.aistudio.flujocontrol.pro.ACTION_NOTIFICATION_DISMISSED"
    const val ACTION_REFRESH_CURRENCY_WIDGET = "com.aistudio.flujocontrol.pro.ACTION_REFRESH_CURRENCY_WIDGET"
    const val ACTION_QUICK_ADD_REPLY = "com.aistudio.flujocontrol.pro.ACTION_QUICK_ADD_REPLY"
    const val EXTRA_NOTIFICATION_LOG_ID = "extra_notification_log_id"

    private fun openFloatingForm(appContext: Context, movementType: String) {
      val formIntent = Intent(appContext, QuickMovementWidgetActivity::class.java).apply {
        putExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE, movementType)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
      }
      appContext.startActivity(formIntent)
    }

    /**
     * Procesa la respuesta rápida de `RemoteInput` en segundo plano sin abrir ninguna Activity
     * (salvo si el bloqueo biométrico está activo o si falta el par de cuentas de transferencia).
     */
    internal suspend fun handleQuickAddReply(context: Context, intent: Intent) {
      val appContext = context.applicationContext
      val rawType = intent.getStringExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE) ?: "EXPENSE"
      val movementType = MovementType.fromRaw(rawType) ?: MovementType.EXPENSE

      // Regla de seguridad (1d): si el bloqueo biométrico está activo, NO saltárselo.
      val biometricEnabled = try {
        AiCredentialsRepository(appContext).isBiometricLockEnabled()
      } catch (_: Throwable) {
        false
      }
      if (biometricEnabled) {
        AppLogger.w("QuickAddReply", "Respuesta en línea bloqueada por biometría activa; abriendo formulario protegido")
        QuickAddNotificationManager.buildAndPublish(
          appContext,
          statusFeedback = "Bloqueo biométrico activo: autentícate para registrar."
        )
        openFloatingForm(appContext, movementType.name)
        return
      }

      val remoteBundle = RemoteInput.getResultsFromIntent(intent)
      val rawAmountInput = remoteBundle?.getCharSequence(QuickAddNotificationManager.KEY_AMOUNT)?.toString().orEmpty()
      val parsedAmount = Money.parseDecimalInput(rawAmountInput)
      if (parsedAmount == null || !parsedAmount.isFinite() || parsedAmount <= 0.0 ||
        !FinancialValidation.isValidAmount(parsedAmount, allowZero = false)
      ) {
        AppLogger.w("QuickAddReply", "Monto inválido en respuesta rápida: '$rawAmountInput'")
        QuickAddNotificationManager.buildAndPublish(
          appContext,
          statusFeedback = "Monto no válido, inténtalo de nuevo"
        )
        return
      }

      val amountCents = parsedAmount.toCents()
      if (amountCents <= 0L) {
        AppLogger.w("QuickAddReply", "Monto en centavos <= 0 en respuesta rápida: '$rawAmountInput'")
        QuickAddNotificationManager.buildAndPublish(
          appContext,
          statusFeedback = "Monto no válido, inténtalo de nuevo"
        )
        return
      }

      val dao = FlujoControlDatabase.getDatabase(appContext).dao()
      val accounts = dao.getAllAccountsList()
      val liquidAccounts = QuickAddNotificationManager.activeLiquidAccounts(accounts)
      val defaults = QuickAddNotificationManager.getDefaults(appContext)
      val prefs = appContext.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)
      val allowOverdraft = prefs.getBoolean("allow_overdraft", false)
      val hideAmounts = ReminderNotificationWorker.isHideNotificationAmountsEnabled(appContext)

      val sourceAccount = when (movementType) {
        MovementType.EXPENSE -> {
          val acc = liquidAccounts.firstOrNull { it.id == defaults.expenseAccountId }
          if (acc == null) {
            AppLogger.w("QuickAddReply", "Sin cuenta predeterminada válida para gastos (id='${defaults.expenseAccountId}')")
            QuickAddNotificationManager.buildAndPublish(
              appContext,
              statusFeedback = "No tienes cuenta predeterminada para gastos. Configúrala en Ajustes."
            )
            return
          }
          acc
        }

        MovementType.INCOME -> {
          val acc = liquidAccounts.firstOrNull { it.id == defaults.incomeAccountId }
          if (acc == null) {
            AppLogger.w("QuickAddReply", "Sin cuenta predeterminada válida para ingresos (id='${defaults.incomeAccountId}')")
            QuickAddNotificationManager.buildAndPublish(
              appContext,
              statusFeedback = "No tienes cuenta predeterminada para ingresos. Configúrala en Ajustes."
            )
            return
          }
          acc
        }

        MovementType.TRANSFER -> {
          val fromAcc = liquidAccounts.firstOrNull { it.id == defaults.transferFromAccountId }
          val toAcc = liquidAccounts.firstOrNull { it.id == defaults.transferToAccountId }
          if (fromAcc == null || toAcc == null || fromAcc.id == toAcc.id) {
            AppLogger.i(
              "QuickAddReply",
              "Transferencia rápida sin par predeterminado válido; abriendo formulario flotante"
            )
            openFloatingForm(appContext, "TRANSFER")
            return
          }
          fromAcc
        }

        else -> {
          openFloatingForm(appContext, movementType.name)
          return
        }
      }

      val destAccount = if (movementType == MovementType.TRANSFER) {
        liquidAccounts.firstOrNull { it.id == defaults.transferToAccountId }
      } else {
        null
      }

      val cleanTitle = when (movementType) {
        MovementType.INCOME -> "Ingreso rápido"
        MovementType.EXPENSE -> "Gasto rápido"
        MovementType.TRANSFER -> "Transferencia rápida"
        else -> FinancialEngine.movementTypeLabel(movementType.name)
      }
      val cleanCategory = when (movementType) {
        MovementType.INCOME -> "Otros ingresos"
        MovementType.TRANSFER -> "Transferencia"
        else -> "Otros gastos"
      }

      val mov = MovementEntity(
        id = FinancialEngine.uid(),
        date = FinancialEngine.todayISO(),
        type = movementType.name,
        amountCents = amountCents,
        accountId = sourceAccount.id,
        toAccountId = destAccount?.id,
        title = cleanTitle,
        category = cleanCategory,
        time = com.example.domain.MovementTimeFormatter.nowHHmm()
      )

      try {
        dao.addMovementTransaction(mov, allowOverdraft = allowOverdraft)
        FlujoQuickWidgetProvider.refreshAllWidgets(appContext, refreshNotification = false)
        val formattedAmount = if (hideAmounts) {
          "••••"
        } else if (amountCents % 100L == 0L) {
          amountCents.formatMxn0()
        } else {
          amountCents.formatMxn()
        }
        val confirmation = when (movementType) {
          MovementType.EXPENSE -> "Gasto de $formattedAmount guardado en ${sourceAccount.name}"
          MovementType.INCOME -> "Ingreso de $formattedAmount guardado en ${sourceAccount.name}"
          MovementType.TRANSFER -> "Transferencia de $formattedAmount guardada (${sourceAccount.name} → ${destAccount?.name})"
          else -> "Movimiento guardado en ${sourceAccount.name}"
        }
        AppLogger.i("QuickAddReply", confirmation)
        QuickAddNotificationManager.buildAndPublish(appContext, statusFeedback = confirmation)
      } catch (e: AccountingValidationException) {
        val reason = e.message?.takeIf { it.isNotBlank() }
          ?: "Saldo insuficiente en ${sourceAccount.name}."
        AppLogger.w("QuickAddReply", "Validación contable rechazada: $reason", e)
        QuickAddNotificationManager.buildAndPublish(appContext, statusFeedback = reason)
      } catch (e: Throwable) {
        AppLogger.e("QuickAddReply", "Error al guardar movimiento en respuesta rápida", e)
        QuickAddNotificationManager.buildAndPublish(
          appContext,
          statusFeedback = "No se pudo guardar el movimiento. Inténtalo de nuevo."
        )
      }
    }
  }
}
