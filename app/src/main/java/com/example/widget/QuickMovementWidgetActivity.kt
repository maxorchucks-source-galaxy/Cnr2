package com.example.widget

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.example.MainActivity
import com.example.data.local.AccountCategoryEntity
import com.example.data.local.AccountEntity
import com.example.data.local.AccountingValidationException
import com.example.data.local.FlujoControlDao
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.data.security.SecurityAuditLogger
import com.example.domain.FinancialEngine
import com.example.domain.FinancialValidation
import com.example.domain.MovementType
import com.example.ui.components.MovementFormDialog
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Fase 3 (Sección 5.1.1 — E-01):
 * - Ejecuta exactamente la misma transacción contable atómica (`dao.addMovementTransaction(mov, allowOverdraft)`)
 *   que `MainViewModel.addMovement()`, eliminando cualquier divergencia de saldos entre el widget y la app.
 * - Genera IDs únicos libres de colisión mediante `FinancialEngine.uid()`.
 * - Si no existen cuentas creadas (`accounts.isEmpty()`), muestra "Crea primero una cuenta" con botón para abrir `MainActivity` y cerrar.
 * - Refresca todos los widgets tras guardar el movimiento (`FlujoQuickWidgetProvider.refreshAllWidgets`).
 */
class QuickMovementWidgetActivity : FragmentActivity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    AppLogger.initialize(applicationContext)
    enableEdgeToEdge()
    window.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
    window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    window.setDimAmount(0f)
    window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    setFinishOnTouchOutside(true)

    val credentialsRepo = AiCredentialsRepository(applicationContext)
    val biometricEnabled = credentialsRepo.isBiometricLockEnabled()
    val hideInRecents = credentialsRepo.isHideInRecentsEnabled()
    if (biometricEnabled || hideInRecents) {
      window.setFlags(
        WindowManager.LayoutParams.FLAG_SECURE,
        WindowManager.LayoutParams.FLAG_SECURE
      )
    }

    val rawType = intent?.getStringExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE) ?: "EXPENSE"
    val initialType = MovementType.fromRaw(rawType)?.name ?: "EXPENSE"
    val prefs = applicationContext.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)

    setContent {
      var retryCount by remember { mutableIntStateOf(0) }
      val dbResult = remember(retryCount) {
        runCatching { FlujoControlDatabase.getDatabase(applicationContext) }.onFailure { err ->
          AppLogger.e("QuickWidgetActivity", "Error al abrir BD en acceso rápido", err)
        }
      }
      val database = dbResult.getOrNull()
      val dao = database?.dao()

      var accounts by remember { mutableStateOf<List<AccountEntity>>(emptyList()) }
      var categories by remember { mutableStateOf<List<AccountCategoryEntity>>(emptyList()) }
      var isLoadingDb by remember { mutableStateOf(true) }
      var isSaving by remember { mutableStateOf(false) }
      var isUnlocked by remember { mutableStateOf(!biometricEnabled) }
      var cancelCount by remember { mutableIntStateOf(0) }

      LaunchedEffect(isSaving) {
        setFinishOnTouchOutside(!isSaving)
      }
      BackHandler(enabled = isSaving) {}

      LaunchedEffect(dao) {
        if (dao != null) {
          withContext(Dispatchers.IO) {
            accounts = dao.getAllAccountsList()
            categories = dao.getAllCategoriesList()
          }
        }
        isLoadingDb = false
      }

      LaunchedEffect(biometricEnabled) {
        if (biometricEnabled && !isUnlocked) {
          val biometricManager = BiometricManager.from(this@QuickMovementWidgetActivity)
          val authenticators =
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
          if (biometricManager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            isUnlocked = true
          } else {
            val executor = ContextCompat.getMainExecutor(this@QuickMovementWidgetActivity)
            val prompt = BiometricPrompt(
              this@QuickMovementWidgetActivity,
              executor,
              object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                  super.onAuthenticationSucceeded(result)
                  isUnlocked = true
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                  super.onAuthenticationError(errorCode, errString)
                  cancelCount += 1
                  if (cancelCount >= 3 ||
                    errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                  ) {
                    SecurityAuditLogger.record("WIDGET_BIOMETRIC_CANCEL", "Widget cerrado sin autenticación")
                    finish()
                  }
                }
              }
            )
            val promptInfo = BiometricPrompt.PromptInfo.Builder()
              .setTitle("Movimiento rápido protegido")
              .setSubtitle("Verifica tu identidad para registrar un movimiento")
              .setAllowedAuthenticators(authenticators)
              .build()
            prompt.authenticate(promptInfo)
          }
        }
      }

      MyApplicationTheme(darkTheme = true) {
        val outerTapDismissEnabled = !isSaving && isUnlocked && (dao == null || accounts.isEmpty())
        Box(
          modifier = Modifier
            .fillMaxSize()
            .pointerInput(outerTapDismissEnabled) {
              if (outerTapDismissEnabled) {
                detectTapGestures(onTap = { finish() })
              }
            },
          contentAlignment = Alignment.Center
        ) {
          when {
            !isUnlocked || isLoadingDb -> {
              CircularProgressIndicator()
            }

            dao == null -> {
              Surface(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(24.dp)
                  .pointerInput(Unit) {
                    detectTapGestures(onTap = {})
                  }
                  .testTag("widget_db_error_card"),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp
              ) {
                Column(
                  modifier = Modifier.padding(24.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                  Text(
                    text = "No se pudo abrir tu base de datos",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                  )
                  Text(
                    text = dbResult.exceptionOrNull()?.message
                      ?: "No se pudo abrir tu base de datos. Tus datos están intactos.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                  )
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                  ) {
                    OutlinedButton(
                      onClick = { finish() },
                      modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                      Text("Cerrar")
                    }
                    Button(
                      onClick = { retryCount += 1 },
                      modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                      Text("Reintentar", fontWeight = FontWeight.Bold)
                    }
                  }
                }
              }
            }

            accounts.isEmpty() -> {
              Surface(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(24.dp)
                  .pointerInput(Unit) {
                    detectTapGestures(onTap = {})
                  }
                  .testTag("widget_empty_accounts_card"),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp
              ) {
                Column(
                  modifier = Modifier.padding(24.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                  Text(
                    text = "Crea primero una cuenta",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                  )
                  Text(
                    text = "Para registrar ingresos, gastos o transferencias desde el widget rápido, primero configura al menos una cuenta en FlujoControl Pro.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                  )
                  Spacer(modifier = Modifier.height(4.dp))
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                  ) {
                    OutlinedButton(
                      onClick = { finish() },
                      modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                      Text("Cancelar")
                    }
                    Button(
                      onClick = {
                        val openIntent = Intent(this@QuickMovementWidgetActivity, MainActivity::class.java).apply {
                          flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                        startActivity(openIntent)
                        finish()
                      },
                      modifier = Modifier.weight(1f).height(48.dp).testTag("widget_open_main_app_btn")
                    ) {
                      Text("Abrir App", fontWeight = FontWeight.Bold)
                    }
                  }
                }
              }
            }

            else -> {
              MovementFormDialog(
                accounts = accounts,
                accountCategories = categories,
                initialType = initialType,
                dimAmount = 0f,
                isSaving = isSaving,
                dismissOnSave = false,
                onDismiss = { if (!isSaving) finish() },
                onSaveMovementWithTime = { date, time, type, amount, accountId, toAccountId, title, category ->
                  if (isSaving) return@MovementFormDialog
                  val validType = MovementType.fromRaw(type)
                  if (validType == null ||
                    !FinancialValidation.isValidIsoDate(date) ||
                    !FinancialValidation.isValidAmount(amount, allowZero = false) ||
                    accountId.isBlank()
                  ) {
                    Toast.makeText(
                      applicationContext,
                      "Datos del movimiento inválidos",
                      Toast.LENGTH_SHORT
                    ).show()
                    return@MovementFormDialog
                  }

                  isSaving = true
                  this@QuickMovementWidgetActivity.lifecycleScope.launch {
                    val result = saveQuickMovementFromWidget(
                      appContext = applicationContext,
                      dao = dao,
                      allowOverdraft = prefs.getBoolean("allow_overdraft", false),
                      date = date,
                      type = type,
                      amount = amount,
                      accountId = accountId,
                      toAccountId = toAccountId,
                      title = title,
                      category = category,
                      time = time
                    )
                    isSaving = false
                    when (result) {
                      is QuickSaveResult.Success -> {
                        Toast.makeText(
                          applicationContext,
                          "Movimiento guardado en FlujoControl Pro",
                          Toast.LENGTH_SHORT
                        ).show()
                        finish()
                      }
                      is QuickSaveResult.InvalidInput -> {
                        Toast.makeText(
                          applicationContext,
                          result.message,
                          Toast.LENGTH_SHORT
                        ).show()
                      }
                      is QuickSaveResult.ValidationError -> {
                        Toast.makeText(
                          applicationContext,
                          result.message,
                          Toast.LENGTH_LONG
                        ).show()
                      }
                      is QuickSaveResult.UnexpectedError -> {
                        Toast.makeText(
                          applicationContext,
                          result.message,
                          Toast.LENGTH_LONG
                        ).show()
                      }
                    }
                  }
                }
              )
            }
          }
        }
      }
    }
  }

  internal sealed class QuickSaveResult {
    data object Success : QuickSaveResult()
    data class InvalidInput(val message: String) : QuickSaveResult()
    data class ValidationError(val message: String) : QuickSaveResult()
    data class UnexpectedError(val message: String, val error: Throwable) : QuickSaveResult()
  }

  companion object {
    internal suspend fun saveQuickMovementFromWidget(
      appContext: Context,
      dao: FlujoControlDao,
      allowOverdraft: Boolean,
      date: String,
      type: String,
      amount: Double,
      accountId: String,
      toAccountId: String?,
      title: String,
      category: String,
      time: String? = com.example.domain.MovementTimeFormatter.nowHHmm(),
      onBeforeTransactionForTest: (suspend () -> Unit)? = null,
      refreshAfterSave: suspend (Context) -> Unit = { ctx ->
        FlujoQuickWidgetProvider.refreshAllWidgets(ctx)
        if (com.example.QuickAddNotificationManager.isEnabled(ctx)) {
          com.example.QuickAddNotificationManager.buildAndPublish(ctx)
        }
      }
    ): QuickSaveResult {
      val validType = MovementType.fromRaw(type)
      if (validType == null ||
        !FinancialValidation.isValidIsoDate(date) ||
        !FinancialValidation.isValidAmount(amount, allowZero = false) ||
        accountId.isBlank()
      ) {
        return QuickSaveResult.InvalidInput("Datos del movimiento inválidos")
      }

      return withContext(Dispatchers.IO + NonCancellable) {
        try {
          onBeforeTransactionForTest?.invoke()
          val resolvedTime = com.example.domain.MovementTimeFormatter.sanitizeTimeOrNull(time)
            ?: com.example.domain.MovementTimeFormatter.nowHHmm()
          val mov = MovementEntity(
            id = FinancialEngine.uid(),
            date = date.ifBlank { FinancialEngine.todayISO() },
            type = validType.name,
            amount = amount,
            accountId = accountId,
            toAccountId = toAccountId?.takeIf { it.isNotBlank() },
            title = FinancialValidation.sanitizeText(title, 120)
              .ifBlank { FinancialEngine.movementTypeLabel(validType.name) },
            category = FinancialValidation.sanitizeText(category, 60)
              .ifBlank { "Otros gastos" },
            time = resolvedTime
          )
          dao.addMovementTransaction(mov, allowOverdraft = allowOverdraft)
          runCatching {
            refreshAfterSave(appContext)
          }.onFailure { err ->
            AppLogger.w("QuickWidgetActivity", "Error al refrescar widgets/notificación tras guardar", err)
          }
          QuickSaveResult.Success
        } catch (e: AccountingValidationException) {
          AppLogger.w("QuickWidgetActivity", "Validación contable al guardar desde widget", e)
          QuickSaveResult.ValidationError(
            e.message ?: "No se pudo registrar el movimiento por validación contable."
          )
        } catch (e: Exception) {
          AppLogger.e("QuickWidgetActivity", "Error inesperado al guardar movimiento rápido", e)
          QuickSaveResult.UnexpectedError(
            e.message ?: "Error al guardar el movimiento.",
            e
          )
        }
      }
    }
  }
}
