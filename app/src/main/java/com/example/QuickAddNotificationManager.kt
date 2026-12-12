package com.example

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import android.widget.Toast
import androidx.compose.runtime.Immutable
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.domain.formatMxn0
import com.example.widget.FlujoQuickWidgetProvider
import com.example.widget.QuickMovementWidgetActivity
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@Immutable
data class QuickAddDefaults(
  val expenseAccountId: String = "",
  val incomeAccountId: String = "",
  val transferFromAccountId: String = "",
  val transferToAccountId: String = ""
)

/**
 * Notificación permanente silenciosa de acceso rápido ("＋ Ingreso", "＋ Gasto" y "⇄ Transferir") — Rondas 4, 4.1 y v6.1.3.
 *
 * - Vista colapsada (`RemoteViews`): saldo disponible + 2 botones ("＋ Gasto", "⇄ Transferir") que abren el diálogo flotante transparente.
 * - Vista desplegada (`RemoteViews`): saldo, estado de confirmación/error y los 3 botones al diálogo flotante.
 * - Acciones nativas (`addAction`):
 *   - Cuando el bloqueo biométrico está desactivado, incorporan `RemoteInput` (`KEY_AMOUNT`, etiqueta `"Monto"`, entrada libre)
 *     apuntando a `NotificationActionReceiver` para registrar el movimiento sin salir de la barra de notificaciones.
 *   - En Transferir sin par predeterminado válido (`origen == destino` o sin configurar), abre el formulario flotante en lugar de inventar cuentas.
 *   - Cuando el bloqueo biométrico está activo, NO adjunta `RemoteInput` y todas las acciones abren `QuickMovementWidgetActivity` protegido con biometría.
 * - Ciclo de vida persistente (v6.2.9 / Bug 2): delega la propiedad de `QUICK_ADD_NOTIFICATION_ID` a
 *   `QuickAddForegroundService` (`foregroundServiceType="specialUse"`, `START_STICKY`) para sobrevivir
 *   en segundo plano en MIUI/HyperOS y Android recientes sin crear WakeLocks ni trabajo periódico.
 */
object QuickAddNotificationManager {

  const val CHANNEL_ID = "flujocontrol_quick_add"
  const val QUICK_ADD_NOTIFICATION_ID = 9901
  const val PREF_QUICK_ADD_NOTIFICATION_ENABLED = "pref_quick_add_notification_enabled"
  const val PREF_QUICK_ADD_EXPENSE_ACCOUNT = "pref_quick_add_expense_account"
  const val PREF_QUICK_ADD_INCOME_ACCOUNT = "pref_quick_add_income_account"
  const val PREF_QUICK_ADD_TRANSFER_FROM = "pref_quick_add_transfer_from"
  const val PREF_QUICK_ADD_TRANSFER_TO = "pref_quick_add_transfer_to"
  const val KEY_AMOUNT = "key_quick_add_amount"

  private const val PREFS_NAME = "flujocontrol_native_prefs"

  private const val REQ_OPEN_APP = 9910
  private const val REQ_EXPENSE = 9911
  private const val REQ_TRANSFER = 9912
  private const val REQ_INCOME = 9913
  private const val REQ_INLINE_INCOME = 9921
  private const val REQ_INLINE_EXPENSE = 9922
  private const val REQ_INLINE_TRANSFER = 9923

  private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val publishSeq = AtomicLong(0L)
  @Volatile
  private var pendingPublishJob: Job? = null

  @Volatile
  internal var lastBlockedReasonForTests: String? = null

  fun activeLiquidAccounts(accounts: List<AccountEntity>): List<AccountEntity> =
    accounts.filter { it.status != "CANCELLED" && !it.isDebtType }

  fun getDefaults(context: Context): QuickAddDefaults {
    return try {
      val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      QuickAddDefaults(
        expenseAccountId = prefs.getString(PREF_QUICK_ADD_EXPENSE_ACCOUNT, "") ?: "",
        incomeAccountId = prefs.getString(PREF_QUICK_ADD_INCOME_ACCOUNT, "") ?: "",
        transferFromAccountId = prefs.getString(PREF_QUICK_ADD_TRANSFER_FROM, "") ?: "",
        transferToAccountId = prefs.getString(PREF_QUICK_ADD_TRANSFER_TO, "") ?: ""
      )
    } catch (_: Throwable) {
      QuickAddDefaults()
    }
  }

  fun setDefaultExpenseAccount(context: Context, accountId: String) {
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString(PREF_QUICK_ADD_EXPENSE_ACCOUNT, accountId.trim())
      .apply()
  }

  fun setDefaultIncomeAccount(context: Context, accountId: String) {
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString(PREF_QUICK_ADD_INCOME_ACCOUNT, accountId.trim())
      .apply()
  }

  fun setDefaultTransferPair(context: Context, fromAccountId: String, toAccountId: String) {
    val cleanFrom = fromAccountId.trim()
    val cleanTo = toAccountId.trim()
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString(PREF_QUICK_ADD_TRANSFER_FROM, cleanFrom)
      .putString(PREF_QUICK_ADD_TRANSFER_TO, if (cleanFrom == cleanTo) "" else cleanTo)
      .apply()
  }

  /**
   * Asigna valores iniciales sensatos (primera cuenta líquida activa) cuando el usuario activa
   * acceso rápido por primera vez o faltan cuentas predeterminadas de gasto/ingreso.
   * Devuelve el par (defaultsActualizados, cuentaAsignadaSiCambio).
   */
  fun ensureInitialDefaultsIfMissing(
    context: Context,
    accounts: List<AccountEntity>
  ): Pair<QuickAddDefaults, AccountEntity?> {
    val liquid = activeLiquidAccounts(accounts)
    val current = getDefaults(context)
    if (liquid.isEmpty()) return current to null

    val first = liquid.first()
    var newExpense = current.expenseAccountId
    var newIncome = current.incomeAccountId
    var newFrom = current.transferFromAccountId
    var newTo = current.transferToAccountId
    var assignedAccount: AccountEntity? = null

    if (liquid.none { it.id == newExpense }) {
      newExpense = first.id
      assignedAccount = first
    }
    if (liquid.none { it.id == newIncome }) {
      newIncome = first.id
      if (assignedAccount == null) assignedAccount = first
    }
    if (liquid.size >= 2) {
      val validPair = liquid.any { it.id == newFrom } &&
        liquid.any { it.id == newTo } &&
        newFrom != newTo
      if (!validPair && current.transferFromAccountId.isBlank() && current.transferToAccountId.isBlank()) {
        newFrom = liquid[0].id
        newTo = liquid[1].id
        if (assignedAccount == null) assignedAccount = first
      }
    }

    if (newExpense != current.expenseAccountId ||
      newIncome != current.incomeAccountId ||
      newFrom != current.transferFromAccountId ||
      newTo != current.transferToAccountId
    ) {
      context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(PREF_QUICK_ADD_EXPENSE_ACCOUNT, newExpense)
        .putString(PREF_QUICK_ADD_INCOME_ACCOUNT, newIncome)
        .putString(PREF_QUICK_ADD_TRANSFER_FROM, newFrom)
        .putString(PREF_QUICK_ADD_TRANSFER_TO, newTo)
        .apply()
    }
    return QuickAddDefaults(newExpense, newIncome, newFrom, newTo) to assignedAccount
  }

  fun isEnabled(context: Context): Boolean {
    return try {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(PREF_QUICK_ADD_NOTIFICATION_ENABLED, false)
    } catch (_: Throwable) {
      false
    }
  }

  /**
   * Diagnostica el motivo exacto si el sistema o usuario impiden publicar la notificación rápida.
   * Devuelve `null` cuando sí es posible publicarla.
   */
  fun diagnoseUnavailableReason(context: Context): String? {
    val appContext = context.applicationContext
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted = ContextCompat.checkSelfPermission(
        appContext,
        Manifest.permission.POST_NOTIFICATIONS
      ) == PackageManager.PERMISSION_GRANTED
      if (!granted) {
        return "Activa el permiso de notificaciones para mostrar el acceso rápido en la barra."
      }
    }
    val notificationsEnabled = try {
      NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    } catch (_: Exception) {
      true
    }
    if (!notificationsEnabled) {
      return "Las notificaciones de FlujoControl Pro están desactivadas en el sistema. Actívalas en los ajustes del teléfono."
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      val existingChannel = manager.getNotificationChannel(CHANNEL_ID)
      if (existingChannel != null && existingChannel.importance == NotificationManager.IMPORTANCE_NONE) {
        return "El canal de notificación 'Acceso rápido de registro' está bloqueado en los ajustes del sistema."
      }
    }
    return null
  }

  private fun reportBlockedAndNotifyUser(context: Context, reason: String, showToastToUser: Boolean = true) {
    lastBlockedReasonForTests = reason
    AppLogger.w("QuickAddNotif", "No se pudo publicar notificación de acceso rápido: $reason")
    if (!showToastToUser) return
    val appContext = context.applicationContext
    val notifyBlock = {
      try {
        Toast.makeText(appContext, reason, Toast.LENGTH_LONG).show()
      } catch (_: Throwable) {
      }
    }
    if (Looper.myLooper() == Looper.getMainLooper()) {
      notifyBlock()
    } else {
      Handler(Looper.getMainLooper()).post(notifyBlock)
    }
  }

  fun ensureChannelExists(context: Context): Boolean {
    val appContext = context.applicationContext
    val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val existing = manager.getNotificationChannel(CHANNEL_ID)
      if (existing == null) {
        val channel = NotificationChannel(
          CHANNEL_ID,
          "Acceso rápido de registro",
          NotificationManager.IMPORTANCE_LOW
        ).apply {
          description = "Barra silenciosa con saldo, respuesta rápida en línea y formulario flotante"
          setSound(null, null)
          enableVibration(false)
          setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
      } else if (existing.importance == NotificationManager.IMPORTANCE_NONE) {
        return false
      }
    }
    return true
  }

  fun buildLightForegroundNotification(context: Context): Notification {
    val appContext = context.applicationContext
    val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val openAppPi = PendingIntent.getActivity(
      appContext,
      REQ_OPEN_APP,
      openAppIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    return NotificationCompat.Builder(appContext, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle("FlujoControl Pro • Acceso rápido")
      .setContentText("Acceso rápido activo")
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setSilent(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setCategory(NotificationCompat.CATEGORY_STATUS)
      .setContentIntent(openAppPi)
      .build()
  }

  fun setEnabled(context: Context, enabled: Boolean, showBlockedToast: Boolean = true): Boolean {
    val appContext = context.applicationContext
    appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean(PREF_QUICK_ADD_NOTIFICATION_ENABLED, enabled)
      .commit()
    if (enabled) {
      val blockedReason = diagnoseUnavailableReason(appContext)
      if (blockedReason != null) {
        reportBlockedAndNotifyUser(appContext, blockedReason, showToastToUser = showBlockedToast)
        QuickAddForegroundService.stop(appContext)
        return false
      }
      lastBlockedReasonForTests = null
      QuickAddForegroundService.startOrRefresh(appContext)
      pendingPublishJob?.cancel()
      val seq = publishSeq.incrementAndGet()
      pendingPublishJob = ioScope.launch { buildAndPublishWithSeq(appContext, statusFeedback = null, expectedSeq = seq) }
      return true
    } else {
      lastBlockedReasonForTests = null
      pendingPublishJob?.cancel()
      publishSeq.incrementAndGet()
      QuickAddForegroundService.stop(appContext)
      cancelNotification(appContext)
      return true
    }
  }

  fun refreshIfEnabled(context: Context, allowStartService: Boolean = true) {
    val appContext = context.applicationContext
    if (!isEnabled(appContext)) {
      pendingPublishJob?.cancel()
      publishSeq.incrementAndGet()
      QuickAddForegroundService.stop(appContext)
      cancelNotification(appContext)
      return
    }
    val blockedReason = diagnoseUnavailableReason(appContext)
    if (blockedReason != null) {
      reportBlockedAndNotifyUser(appContext, blockedReason, showToastToUser = false)
      return
    }
    if (allowStartService) {
      QuickAddForegroundService.startOrRefresh(appContext)
    }
    pendingPublishJob?.cancel()
    val seq = publishSeq.incrementAndGet()
    pendingPublishJob = ioScope.launch {
      buildAndPublishWithSeq(appContext, statusFeedback = null, expectedSeq = seq)
    }
  }

  fun cancelNotification(context: Context) {
    try {
      val manager = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      manager.cancel(QUICK_ADD_NOTIFICATION_ID)
    } catch (e: Throwable) {
      AppLogger.w("QuickAddNotif", "No se pudo cancelar notificación de acceso rápido", e)
    }
  }

  internal fun createQuickMovementPendingIntent(
    appContext: Context,
    movementType: String,
    requestCode: Int
  ): PendingIntent {
    val intent = Intent(appContext, QuickMovementWidgetActivity::class.java).apply {
      putExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE, movementType)
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    }
    return PendingIntent.getActivity(
      appContext,
      requestCode,
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
  }

  private fun createInlineReplyPendingIntent(
    appContext: Context,
    movementType: String,
    requestCode: Int
  ): PendingIntent {
    val intent = Intent(appContext, NotificationActionReceiver::class.java).apply {
      action = NotificationActionReceiver.ACTION_QUICK_ADD_REPLY
      putExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE, movementType)
    }
    // Android 12+ (API 31) exige FLAG_MUTABLE en PendingIntent con RemoteInput para inyectar el texto del usuario.
    val mutabilityFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      PendingIntent.FLAG_MUTABLE
    } else {
      0
    }
    return PendingIntent.getBroadcast(
      appContext,
      requestCode,
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or mutabilityFlag
    )
  }

  suspend fun buildAndPublish(
    context: Context,
    statusFeedback: String? = null
  ): Notification? {
    pendingPublishJob?.cancel()
    val seq = publishSeq.incrementAndGet()
    return buildAndPublishWithSeq(context, statusFeedback = statusFeedback, expectedSeq = seq)
  }

  private suspend fun buildAndPublishWithSeq(
    context: Context,
    statusFeedback: String?,
    expectedSeq: Long
  ): Notification? {
    val appContext = context.applicationContext
    if (!isEnabled(appContext)) {
      cancelNotification(appContext)
      return null
    }
    val blockedReason = diagnoseUnavailableReason(appContext)
    if (blockedReason != null) {
      reportBlockedAndNotifyUser(appContext, blockedReason, showToastToUser = false)
      return null
    }

    val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (!ensureChannelExists(appContext)) {
      val channelBlockedMsg =
        "El canal de notificación 'Acceso rápido de registro' está desactivado en los ajustes del sistema."
      reportBlockedAndNotifyUser(appContext, channelBlockedMsg, showToastToUser = false)
      return null
    }

    val biometricEnabled = try {
      AiCredentialsRepository(appContext).isBiometricLockEnabled()
    } catch (_: Throwable) {
      false
    }
    val hideAmounts = ReminderNotificationWorker.isHideNotificationAmountsEnabled(appContext)

    var accounts: List<AccountEntity> = emptyList()
    var balanceCents = 0L
    val dbReadable = try {
      val dao = FlujoControlDatabase.getDatabase(appContext).dao()
      accounts = dao.getAllAccountsList()
      balanceCents = dao.getLiquidBalanceSumCents()
      true
    } catch (e: Throwable) {
      AppLogger.w("QuickAddNotif", "No se pudo leer saldo líquido para acceso rápido", e)
      false
    }

    val balanceText = when {
      !dbReadable -> "Toca un botón para registrar"
      accounts.isEmpty() -> "Crea una cuenta para registrar"
      hideAmounts -> "Disponible: ••••"
      else -> "Disponible: ${balanceCents.formatMxn0()}"
    }

    val defaults = getDefaults(appContext)
    val liquidAccounts = activeLiquidAccounts(accounts)
    val hasValidTransferPair = defaults.transferFromAccountId.isNotBlank() &&
      defaults.transferToAccountId.isNotBlank() &&
      defaults.transferFromAccountId != defaults.transferToAccountId &&
      liquidAccounts.any { it.id == defaults.transferFromAccountId } &&
      liquidAccounts.any { it.id == defaults.transferToAccountId }

    val cleanFeedback = statusFeedback?.trim()?.takeIf { it.isNotEmpty() }
    val collapsedPrimaryText = cleanFeedback ?: if (biometricEnabled) {
      "Bloqueo biométrico activo • $balanceText"
    } else {
      balanceText
    }
    val expandedTitleText = if (biometricEnabled) {
      "FlujoControl Pro • Bloqueo biométrico"
    } else {
      "FlujoControl Pro • Acceso rápido"
    }
    val expandedStatusText = cleanFeedback ?: if (biometricEnabled) {
      "Bloqueo biométrico activo: requiere autenticación para registrar."
    } else {
      "Despliega acciones nativas para responder el monto aquí o usa los botones flotantes."
    }
    val builderContentText = cleanFeedback ?: if (biometricEnabled) {
      "Bloqueo biométrico activo: toca un botón para autenticarte ($balanceText)"
    } else {
      balanceText
    }

    val openAppIntent = Intent(appContext, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val openAppPi = PendingIntent.getActivity(
      appContext,
      REQ_OPEN_APP,
      openAppIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val incomeDialogPi = createQuickMovementPendingIntent(appContext, "INCOME", REQ_INCOME)
    val expenseDialogPi = createQuickMovementPendingIntent(appContext, "EXPENSE", REQ_EXPENSE)
    val transferDialogPi = createQuickMovementPendingIntent(appContext, "TRANSFER", REQ_TRANSFER)

    // Vista colapsada: saldo (o confirmación/aviso) + 2 botones visibles que abren el diálogo flotante transparente
    val collapsedViews = RemoteViews(appContext.packageName, R.layout.notification_quick_add_collapsed).apply {
      setTextViewText(R.id.notif_quick_title, "FlujoControl Pro")
      setTextViewText(R.id.notif_quick_balance, collapsedPrimaryText)
      setOnClickPendingIntent(R.id.notif_open_app_area, openAppPi)
      setOnClickPendingIntent(R.id.notif_btn_expense, expenseDialogPi)
      setOnClickPendingIntent(R.id.notif_btn_transfer, transferDialogPi)
    }

    // Vista desplegada: título + saldo + estado + los 3 botones flotantes
    val expandedViews = RemoteViews(appContext.packageName, R.layout.notification_quick_add_expanded).apply {
      setTextViewText(R.id.notif_quick_title_expanded, expandedTitleText)
      setTextViewText(R.id.notif_quick_balance_expanded, balanceText)
      setTextViewText(R.id.notif_quick_status_expanded, expandedStatusText)
      setOnClickPendingIntent(R.id.notif_open_app_expanded, openAppPi)
      setOnClickPendingIntent(R.id.notif_btn_income_exp, incomeDialogPi)
      setOnClickPendingIntent(R.id.notif_btn_expense_exp, expenseDialogPi)
      setOnClickPendingIntent(R.id.notif_btn_transfer_exp, transferDialogPi)
    }

    val remoteInput = RemoteInput.Builder(KEY_AMOUNT)
      .setLabel("Monto")
      .setAllowFreeFormInput(true)
      .build()

    val incomeAction = if (biometricEnabled) {
      NotificationCompat.Action.Builder(0, "＋ Ingreso", incomeDialogPi).build()
    } else {
      NotificationCompat.Action.Builder(
        0,
        "＋ Ingreso",
        createInlineReplyPendingIntent(appContext, "INCOME", REQ_INLINE_INCOME)
      )
        .addRemoteInput(remoteInput)
        .setAllowGeneratedReplies(false)
        .build()
    }

    val expenseAction = if (biometricEnabled) {
      NotificationCompat.Action.Builder(0, "＋ Gasto", expenseDialogPi).build()
    } else {
      NotificationCompat.Action.Builder(
        0,
        "＋ Gasto",
        createInlineReplyPendingIntent(appContext, "EXPENSE", REQ_INLINE_EXPENSE)
      )
        .addRemoteInput(remoteInput)
        .setAllowGeneratedReplies(false)
        .build()
    }

    val transferAction = if (biometricEnabled || !hasValidTransferPair) {
      NotificationCompat.Action.Builder(0, "⇄ Transferir", transferDialogPi).build()
    } else {
      NotificationCompat.Action.Builder(
        0,
        "⇄ Transferir",
        createInlineReplyPendingIntent(appContext, "TRANSFER", REQ_INLINE_TRANSFER)
      )
        .addRemoteInput(remoteInput)
        .setAllowGeneratedReplies(false)
        .build()
    }

    val visibility = if (hideAmounts || biometricEnabled) {
      NotificationCompat.VISIBILITY_SECRET
    } else {
      NotificationCompat.VISIBILITY_PRIVATE
    }

    val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle(expandedTitleText)
      .setContentText(builderContentText)
      .setStyle(NotificationCompat.DecoratedCustomViewStyle())
      .setCustomContentView(collapsedViews)
      .setCustomBigContentView(expandedViews)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setSilent(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setCategory(NotificationCompat.CATEGORY_STATUS)
      .setVisibility(visibility)
      .setContentIntent(openAppPi)
      .addAction(incomeAction)
      .addAction(expenseAction)
      .addAction(transferAction)
      .build()

    if (publishSeq.get() != expectedSeq) {
      return null
    }
    manager.notify(QUICK_ADD_NOTIFICATION_ID, notification)
    lastBlockedReasonForTests = null
    return notification
  }
}
