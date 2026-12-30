package com.example

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.data.security.EncryptedBackupCodec
import com.example.data.security.EncryptedDatabasePortableManager
import com.example.data.security.ExportShareHelper
import com.example.data.security.NotificationIdGenerator
import com.example.data.security.SecurityAuditLogger
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import com.example.domain.AppScreen
import com.example.domain.Cents
import com.example.domain.FinancialEngine
import com.example.domain.HomePrivacyAndSummaryFormatter
import com.example.domain.toCents
import com.example.ui.components.AccountFormDialog
import com.example.ui.components.AdjustBalanceDialog
import com.example.ui.components.ConfirmDbChangeDialog
import com.example.ui.components.ConfirmObligationDialog
import com.example.ui.components.CurrencyTickerStrip
import com.example.ui.components.DbChangeConfirmFactory
import com.example.ui.components.DbChangeConfirmSpec
import com.example.ui.components.DepositGoalDialog
import com.example.ui.components.GoalFormDialog
import com.example.ui.components.MovementFormDialog
import com.example.ui.components.ObligationFormDialog
import com.example.ui.components.PayCardDialog
import com.example.ui.components.TelemetryStrip
import com.example.ui.components.WishlistLinkImportDialog
import com.example.ui.components.rememberActivityImporterSafeInsets
import com.example.domain.WishlistExcelExporter
import com.example.domain.WishlistStoreAutocomplete
import com.example.ui.screens.AccountsScreen
import com.example.ui.screens.AiCopilotScreen
import com.example.ui.screens.BudgetScreen
import com.example.ui.screens.CalendarScreen
import com.example.ui.screens.CategoryManagerScreen
import com.example.ui.screens.ChartsScreen
import com.example.ui.screens.CoachScreen
import com.example.ui.screens.CurrencyMarketScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DataScreen
import com.example.ui.screens.GoalsScreen
import com.example.ui.screens.MovementsScreen
import com.example.ui.screens.NotificationsScreen
import com.example.ui.screens.ObligationsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WishlistScreen
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.RoseAccent
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import com.example.viewmodel.MainViewModelFactory
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {

  private var pendingFileContent: String? = null
  private var pendingBinaryFileContent: ByteArray? = null
  private var pendingTempFileToExport: File? = null
  private var pendingExportFileName: String? = null
  private var pendingExportMimeType: String? = null
  internal var onBackupFilePicked: ((String) -> Unit)? = null
  internal var onEncryptedDbFilePicked: ((File) -> Unit)? = null
  private var pendingImportCandidateFile: File? = null
  private var pendingImportPasswordChars: CharArray? = null
  internal var restoreInitiatedFromErrorScreen: Boolean = false

  internal var customResolveExportActivityForTests: ((Intent) -> ComponentName?)? = null
  internal var customLaunchExportForTests: ((String, String) -> Unit)? = null
  internal var customLaunchRestoreForTests: ((Array<String>) -> Unit)? = null
  internal var lastExportFeedbackForTests: String? = null
  internal var lastSharedIntentForTests: Intent? = null

  private fun cleanupPendingEncryptedDbImport() {
    pendingImportPasswordChars?.fill('\u0000')
    pendingImportPasswordChars = null
    pendingImportCandidateFile?.let { f ->
      runCatching { f.delete() }
    }
    pendingImportCandidateFile = null
  }

  private fun resolveSavedDocumentLocationDescription(uri: Uri, fallbackFileName: String): String {
    val displayName = runCatching {
      contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
      }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    val segment = uri.lastPathSegment?.trim()?.takeIf { it.isNotBlank() }
    val normalizedPath = segment
      ?.removePrefix("primary:")
      ?.takeIf { it.isNotBlank() }

    return when {
      !normalizedPath.isNullOrBlank() && normalizedPath.contains("/") -> normalizedPath
      !displayName.isNullOrBlank() && !normalizedPath.isNullOrBlank() && normalizedPath != displayName ->
        "$normalizedPath ($displayName)"
      !displayName.isNullOrBlank() -> displayName
      !normalizedPath.isNullOrBlank() -> normalizedPath
      else -> fallbackFileName
    }
  }

  private fun handleCreateDocumentUriResult(uri: Uri?, explicitResultCode: Int? = null) {
    val binaryToWrite = pendingBinaryFileContent
    val contentToWrite = pendingFileContent
    val tempFileToExport = pendingTempFileToExport
    val fileName = pendingExportFileName ?: "documento"
    val mimeType = pendingExportMimeType ?: "application/octet-stream"
    pendingBinaryFileContent = null
    pendingFileContent = null
    pendingTempFileToExport = null
    pendingExportFileName = null
    pendingExportMimeType = null

    if (explicitResultCode != null && explicitResultCode != Activity.RESULT_OK) {
      tempFileToExport?.let { runCatching { it.delete() } }
      AppLogger.i("ExportDoc", "Selector de exportación cancelado por el usuario (resultCode=$explicitResultCode) para $fileName")
      return
    }
    if (uri == null || (binaryToWrite == null && contentToWrite == null && tempFileToExport == null)) {
      tempFileToExport?.let { runCatching { it.delete() } }
      AppLogger.i("ExportDoc", "Selector de exportación cancelado o sin URI de destino para $fileName")
      return
    }

    lifecycleScope.launch(Dispatchers.IO) {
      try {
        val output = contentResolver.openOutputStream(uri)
          ?: throw IOException("contentResolver.openOutputStream devolvió null para $uri")
        output.use { os ->
          when {
            tempFileToExport != null -> {
              FileInputStream(tempFileToExport).use { input ->
                input.copyTo(os, bufferSize = 16 * 1024)
              }
            }
            binaryToWrite != null -> os.write(binaryToWrite)
            else -> os.write(contentToWrite!!.toByteArray(Charsets.UTF_8))
          }
          os.flush()
        }
        val locationLabel = resolveSavedDocumentLocationDescription(uri, fileName)
        val successMsg = when {
          fileName.endsWith(EncryptedDatabasePortableManager.FILE_EXTENSION, ignoreCase = true) ->
            "Base de datos cifrada guardada en: $locationLabel"
          mimeType == WishlistExcelExporter.XLSX_MIME_TYPE ->
            "Excel guardado en: $locationLabel"
          else ->
            "Archivo guardado en: $locationLabel"
        }
        AppLogger.i("ExportDoc", "Exportación completada con éxito: $fileName ($mimeType)")
        withContext(Dispatchers.Main) {
          lastExportFeedbackForTests = successMsg
          Toast.makeText(this@MainActivity, successMsg, Toast.LENGTH_LONG).show()
        }
      } catch (e: Exception) {
        AppLogger.e("ExportDoc", "Error al escribir documento exportado ($fileName): ${e.javaClass.simpleName}", e)
        SecurityAuditLogger.record(
          "DOC_WRITE_ERR",
          "Error de escritura en documento externo ($fileName): ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
        )
        withContext(Dispatchers.Main) {
          val msg = "No se pudo guardar el archivo ($fileName): ${e.localizedMessage ?: "error de almacenamiento"}"
          lastExportFeedbackForTests = msg
          Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
        }
      } finally {
        tempFileToExport?.let { runCatching { it.delete() } }
      }
    }
  }

  private val createJsonDocumentLauncher =
    registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
      handleCreateDocumentUriResult(uri)
    }

  private val createFlujoDocumentLauncher =
    registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
      handleCreateDocumentUriResult(uri)
    }

  private val createCsvDocumentLauncher =
    registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
      handleCreateDocumentUriResult(uri)
    }

  private val createHtmlDocumentLauncher =
    registerForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
      handleCreateDocumentUriResult(uri)
    }

  private val createTextDocumentLauncher =
    registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
      handleCreateDocumentUriResult(uri)
    }

  private val createXlsxDocumentLauncher =
    registerForActivityResult(ActivityResultContracts.CreateDocument(WishlistExcelExporter.XLSX_MIME_TYPE)) { uri ->
      handleCreateDocumentUriResult(uri)
    }

  private val createFallbackDocumentLauncher =
    registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
      handleCreateDocumentUriResult(result.data?.data, explicitResultCode = result.resultCode)
    }

  private var onAutoBackupFolderPicked: ((Uri) -> Unit)? = null

  private val openAutoBackupFolderLauncher =
    registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
      if (uri == null) return@registerForActivityResult
      runCatching {
        contentResolver.takePersistableUriPermission(
          uri,
          Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
      }.onFailure { err ->
        AppLogger.w("AutoBackup", "No se pudo fijar permiso persistente de carpeta SAF", err)
      }
      onAutoBackupFolderPicked?.invoke(uri)
    }

  private val openJsonDocumentLauncher =
    registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri == null) {
        AppLogger.i("RestoreDoc", "Selector de restauración cancelado por el usuario")
        return@registerForActivityResult
      }
      lifecycleScope.launch(Dispatchers.IO) {
        try {
          val maxBytes = 5 * 1024 * 1024 // Límite estricto de 5 MB contra OOM
          val text = contentResolver.openInputStream(uri)?.use { input ->
            val bytes = readStreamWithLimit(input, maxBytes)
            String(bytes, Charsets.UTF_8)
          }
          withContext(Dispatchers.Main) {
            if (!text.isNullOrBlank()) {
              AppLogger.i("RestoreDoc", "Archivo de respaldo leído correctamente (${text.length} chars)")
              onBackupFilePicked?.invoke(text)
            } else {
              AppLogger.w("RestoreDoc", "Archivo seleccionado para restaurar está vacío ($uri)")
              Toast.makeText(this@MainActivity, "El archivo seleccionado está vacío", Toast.LENGTH_SHORT).show()
            }
          }
        } catch (e: IllegalArgumentException) {
          AppLogger.e("RestoreDoc", "Archivo de respaldo rechazado por tamaño (${e.javaClass.simpleName})", e)
          SecurityAuditLogger.record("DOC_READ_SIZE_LIMIT", "Archivo rechazado por exceder 5 MB: ${e.message ?: "sin detalle"}")
          withContext(Dispatchers.Main) {
            Toast.makeText(
              this@MainActivity,
              e.message ?: "El archivo excede el tamaño máximo permitido (5 MB)",
              Toast.LENGTH_LONG
            ).show()
          }
        } catch (e: Exception) {
          AppLogger.e("RestoreDoc", "Error al leer archivo de respaldo (${e.javaClass.simpleName})", e)
          SecurityAuditLogger.record(
            "DOC_READ_ERR",
            "Error al leer archivo de respaldo: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
          )
          withContext(Dispatchers.Main) {
            Toast.makeText(
              this@MainActivity,
              "No se pudo leer el archivo seleccionado",
              Toast.LENGTH_LONG
            ).show()
          }
        }
      }
    }

  private val openEncryptedDbDocumentLauncher =
    registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri == null) {
        AppLogger.i("EncryptedDbImport", "Selector de .flujodb cancelado por el usuario")
        return@registerForActivityResult
      }
      lifecycleScope.launch(Dispatchers.IO) {
        val destFile = File(cacheDir, "import_candidate_${System.nanoTime()}${EncryptedDatabasePortableManager.FILE_EXTENSION}")
        try {
          val maxBytes = 100L * 1024L * 1024L
          var totalRead = 0L
          val input = contentResolver.openInputStream(uri)
            ?: throw IOException("No se pudo abrir el archivo seleccionado.")
          input.use { ins ->
            FileOutputStream(destFile).use { outs ->
              val buffer = ByteArray(16 * 1024)
              while (true) {
                val read = ins.read(buffer)
                if (read == -1) break
                totalRead += read
                if (totalRead > maxBytes) {
                  throw IllegalArgumentException("El archivo excede el tamaño máximo permitido (100 MB).")
                }
                outs.write(buffer, 0, read)
              }
              outs.flush()
            }
          }
          if (totalRead <= 0L) {
            throw IllegalArgumentException("El archivo seleccionado está vacío.")
          }
          withContext(Dispatchers.Main) {
            cleanupPendingEncryptedDbImport()
            pendingImportCandidateFile = destFile
            onEncryptedDbFilePicked?.invoke(destFile)
          }
        } catch (e: Exception) {
          runCatching { destFile.delete() }
          AppLogger.e("EncryptedDbImport", "Error al leer .flujodb (${e.javaClass.simpleName})", e)
          withContext(Dispatchers.Main) {
            Toast.makeText(
              this@MainActivity,
              e.message ?: "No se pudo leer el archivo .flujodb seleccionado.",
              Toast.LENGTH_LONG
            ).show()
          }
        }
      }
    }

  private fun readStreamWithLimit(input: InputStream, maxBytes: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var totalRead = 0
    while (true) {
      val read = input.read(buffer)
      if (read == -1) break
      totalRead += read
      if (totalRead > maxBytes) {
        throw IllegalArgumentException("Archivo demasiado grande (máximo 5 MB)")
      }
      output.write(buffer, 0, read)
    }
    return output.toByteArray()
  }

  private var pendingNotificationAction: (() -> Unit)? = null
  private var requireGrantForPendingAction: Boolean = false
  private val incomingIntentFlow = MutableStateFlow<Intent?>(null)

  private val notificationPermissionLauncher =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
      val action = pendingNotificationAction
      val requireGranted = requireGrantForPendingAction
      pendingNotificationAction = null
      requireGrantForPendingAction = false
      if (isGranted) {
        Toast.makeText(this, "Permiso de notificaciones activado", Toast.LENGTH_SHORT).show()
        action?.invoke()
      } else if (requireGranted) {
        AppLogger.w("QuickAddNotif", "Permiso POST_NOTIFICATIONS denegado al activar acceso rápido en notificaciones")
        Toast.makeText(
          this,
          "Activa el permiso de notificaciones para habilitar el acceso rápido en la barra.",
          Toast.LENGTH_LONG
        ).show()
      } else {
        // Fase 3 (Sección 5.2.2): No perder el recordatorio si se deniega el permiso;
        // ejecutar la programación en segundo plano y avisar cómo activarlo en Ajustes.
        action?.invoke()
        Toast.makeText(
          this,
          "Recordatorio guardado. Activa las notificaciones en Ajustes para recibir avisos.",
          Toast.LENGTH_LONG
        ).show()
      }
    }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    incomingIntentFlow.value = intent
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    AppLogger.initialize(applicationContext)
    AppLogger.installUncaughtExceptionHandler(applicationContext)
    AppLogger.logAppAndDeviceStartup(
      context = applicationContext,
      versionName = BuildConfig.VERSION_NAME,
      versionCode = BuildConfig.VERSION_CODE
    )
    AppLogger.startNetworkMonitor(applicationContext)
    incomingIntentFlow.value = intent
    enableEdgeToEdge()
    setupNotificationChannel()

    setContent {
      var dbRetryKey by remember { mutableIntStateOf(0) }
      var errorScreenStatusMessage by remember { mutableStateOf<String?>(null) }
      var errorScreenEncryptedPayload by remember { mutableStateOf<String?>(null) }
      var errorScreenPasswordInput by remember { mutableStateOf("") }

      val dbInitResult = remember(dbRetryKey) {
        runCatching { FlujoControlDatabase.getDatabase(applicationContext) }.onFailure { err ->
          AppLogger.e("DbInit", "No se pudo abrir FlujoControlDatabase", err)
        }
      }
      val database = dbInitResult.getOrNull()

      val restoreRawJsonInErrorState: (String) -> Unit = { rawJson ->
        restoreInitiatedFromErrorScreen = true
        SecurityAuditLogger.record("DB_ERROR_RESTORE_STARTED", "Restauración iniciada desde pantalla de error de BD")
        AppLogger.i("DbErrorRestore", "Iniciando restauración desde pantalla de error de BD")
        errorScreenStatusMessage = "Restaurando y promoviendo respaldo a base de datos primaria..."
        lifecycleScope.launch(Dispatchers.IO) {
          try {
            val parsed = com.example.domain.BackupAndAiHelper.parseBackupJson(rawJson, strictValidation = true)
            // 1. Restaurar en BD de recuperación
            FlujoControlDatabase.restoreIntoRecoveryDatabase(applicationContext, parsed)
            // 2. Promover BD de recuperación a primaria conservando original corrupto como .corrupto (Punto 0a/0b/0c)
            val promoResult = FlujoControlDatabase.promoteRecoveryDatabaseToPrimary(
              context = applicationContext,
              backupJsonToSave = rawJson
            )
            withContext(Dispatchers.Main) {
              when (promoResult) {
                is FlujoControlDatabase.PromotionResult.Success -> {
                  errorScreenStatusMessage = "Respaldo restaurado y promovido a base de datos primaria"
                  Toast.makeText(
                    this@MainActivity,
                    "Respaldo restaurado (${parsed.accounts.size} cuentas, ${parsed.movements.size} movimientos)",
                    Toast.LENGTH_LONG
                  ).show()
                  dbRetryKey += 1
                }
                is FlujoControlDatabase.PromotionResult.RecoveredOnly -> {
                  errorScreenStatusMessage = promoResult.reason
                  AppLogger.w("DbPromotion", "Solo recuperación: ${promoResult.reason}")
                  Toast.makeText(
                    this@MainActivity,
                    promoResult.reason,
                    Toast.LENGTH_LONG
                  ).show()
                  dbRetryKey += 1
                }
                is FlujoControlDatabase.PromotionResult.Failed -> {
                  errorScreenStatusMessage = promoResult.reason
                  AppLogger.e("DbPromotion", "Promoción fallida: ${promoResult.reason}", promoResult.cause)
                  Toast.makeText(
                    this@MainActivity,
                    promoResult.reason,
                    Toast.LENGTH_LONG
                  ).show()
                }
              }
            }
          } catch (e: Exception) {
            AppLogger.e("DbErrorRestore", "Error al restaurar respaldo desde pantalla de error", e)
            withContext(Dispatchers.Main) {
              errorScreenStatusMessage = e.message ?: "No se pudo restaurar el respaldo seleccionado."
              Toast.makeText(
                this@MainActivity,
                errorScreenStatusMessage,
                Toast.LENGTH_LONG
              ).show()
            }
          }
        }
      }

      // Asignado ANTES de la rama de error para que elegir un archivo funcione también en estado de error
      onBackupFilePicked = { rawContent ->
        restoreInitiatedFromErrorScreen = true
        if (EncryptedBackupCodec.isEncryptedContainer(rawContent)) {
          errorScreenEncryptedPayload = rawContent
          errorScreenPasswordInput = ""
          errorScreenStatusMessage = "Ingresa la contraseña para descifrar el respaldo .flujo"
        } else {
          restoreRawJsonInErrorState(rawContent)
        }
      }

      if (database == null) {
        val errorCause = dbInitResult.exceptionOrNull()
        val displayMessage = errorCause?.message
          ?: "No se pudo abrir tu base de datos. Tus datos están intactos."
        val latestPreMigration = remember(dbRetryKey) {
          com.example.data.local.PreMigrationBackupManager.getLatestPreMigrationBackup(applicationContext)
        }
        MyApplicationTheme(darkTheme = true) {
          Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
          ) {
            Column(
              modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
              verticalArrangement = Arrangement.Center,
              horizontalAlignment = Alignment.CenterHorizontally
            ) {
              Icon(
                imageVector = Icons.Filled.Storage,
                contentDescription = "Error de base de datos",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(48.dp)
              )
              Spacer(modifier = Modifier.height(16.dp))
              Text(
                text = "No se pudo abrir tu base de datos",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
              )
              Spacer(modifier = Modifier.height(8.dp))
              Text(
                text = displayMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
              )
              if (latestPreMigration != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                  text = "Respaldo pre-migración disponible: ${latestPreMigration.name}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.primary,
                  textAlign = TextAlign.Center
                )
              }
              errorScreenStatusMessage?.let { statusMsg ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                  text = statusMsg,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.secondary,
                  textAlign = TextAlign.Center,
                  modifier = Modifier.testTag("db_error_restore_status")
                )
              }
              Spacer(modifier = Modifier.height(24.dp))
              Button(
                onClick = { dbRetryKey += 1 },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(48.dp)
                  .testTag("db_error_retry_button")
              ) {
                Text("Reintentar")
              }
              Spacer(modifier = Modifier.height(12.dp))
              OutlinedButton(
                onClick = {
                  restoreInitiatedFromErrorScreen = true
                  SecurityAuditLogger.record("DB_ERROR_RESTORE_STARTED", "Usuario pulsó Restaurar respaldo en pantalla de error")
                  val preMigrationJson = com.example.data.local.PreMigrationBackupManager
                    .readLatestPreMigrationBackupJson(applicationContext)
                  if (!preMigrationJson.isNullOrBlank()) {
                    onBackupFilePicked?.invoke(preMigrationJson)
                  } else {
                    errorScreenStatusMessage = "Selecciona un archivo de respaldo (.flujo o .json)"
                    launchRestoreDocumentPicker()
                  }
                },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(48.dp)
                  .testTag("db_error_restore_button")
              ) {
                Text("Restaurar respaldo")
              }
              if (latestPreMigration != null) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                  onClick = {
                    restoreInitiatedFromErrorScreen = true
                    errorScreenStatusMessage = "Selecciona un archivo de respaldo (.flujo o .json)"
                    launchRestoreDocumentPicker()
                  },
                  modifier = Modifier.testTag("db_error_pick_external_button")
                ) {
                  Text("Elegir otro archivo (.flujo / .json)")
                }
              }
            }

            errorScreenEncryptedPayload?.let { encryptedContainer ->
              AlertDialog(
                onDismissRequest = {
                  errorScreenEncryptedPayload = null
                  errorScreenPasswordInput = ""
                },
                title = {
                  Text("Desbloquear respaldo cifrado (.flujo)", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                },
                text = {
                  OutlinedTextField(
                    value = errorScreenPasswordInput,
                    onValueChange = { errorScreenPasswordInput = it },
                    label = { Text("Contraseña del respaldo") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("db_error_decrypt_password_input")
                  )
                },
                confirmButton = {
                  Button(
                    onClick = {
                      val passChars = errorScreenPasswordInput.toCharArray()
                      errorScreenPasswordInput = ""
                      errorScreenEncryptedPayload = null
                      try {
                        val decrypted = EncryptedBackupCodec.decryptBackupFromFlujoFormat(encryptedContainer, passChars)
                        restoreRawJsonInErrorState(decrypted)
                      } catch (_: Exception) {
                        errorScreenStatusMessage = "Contraseña incorrecta o archivo .flujo inválido."
                      }
                    },
                    enabled = errorScreenPasswordInput.isNotEmpty()
                  ) {
                    Text("Verificar y restaurar")
                  }
                },
                dismissButton = {
                  OutlinedButton(
                    onClick = {
                      errorScreenEncryptedPayload = null
                      errorScreenPasswordInput = ""
                    }
                  ) {
                    Text("Cancelar")
                  }
                }
              )
            }
          }
        }
        return@setContent
      }

      key(dbRetryKey) {
      val factory = remember(database) { MainViewModelFactory(database.dao(), applicationContext) }
      val vm: MainViewModel = viewModel(key = "flujo_main_vm_$dbRetryKey", factory = factory)
      val state by vm.uiState.collectAsStateWithLifecycle()

      var pendingEncryptedBackupPayload by remember { mutableStateOf<String?>(null) }
      var decryptPasswordInput by remember { mutableStateOf("") }
      var pendingEncryptedDbFile by remember { mutableStateOf<File?>(null) }
      var encryptedDbImportPasswordInput by remember { mutableStateOf("") }
      var encryptedDbImportPreview by remember { mutableStateOf<EncryptedDatabasePortableManager.EncryptedDbImportPreview?>(null) }
      var isProcessingEncryptedDb by remember { mutableStateOf(false) }

      DisposableEffect(Unit) {
        onEncryptedDbFilePicked = { pickedFile ->
          encryptedDbImportPasswordInput = ""
          encryptedDbImportPreview = null
          pendingEncryptedDbFile = pickedFile
        }
        onDispose {
          onEncryptedDbFilePicked = null
        }
      }

      // Biometric lock state
      val biometricEnabled = state.securitySettings.biometricLockEnabled
      var isUnlocked by remember(biometricEnabled) { mutableStateOf(!biometricEnabled) }
      var cancelCount by remember { mutableIntStateOf(0) }
      var lastStoppedElapsedMs by remember { mutableLongStateOf(0L) }

      // Apply FLAG_SECURE dynamically
      LaunchedEffect(state.securitySettings.hideInRecentsEnabled, state.securitySettings.biometricLockEnabled) {
        val shouldSecure = state.securitySettings.hideInRecentsEnabled || state.securitySettings.biometricLockEnabled
        if (shouldSecure) {
          window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
          )
        } else {
          window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
      }

      val triggerBiometricPrompt = remember(biometricEnabled) {
        {
          if (!biometricEnabled) {
            isUnlocked = true
          } else {
            val biometricManager = BiometricManager.from(this@MainActivity)
            val authenticators =
              BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            val canAuth = biometricManager.canAuthenticate(authenticators)
            if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
              // Device has no biometric/PIN enrolled; do NOT silently unlock: notify and disable lock
              Toast.makeText(
                this@MainActivity,
                "No tienes biometría ni PIN configurados. Configúralos para activar el bloqueo.",
                Toast.LENGTH_LONG
              ).show()
              vm.setBiometricLockEnabled(false)
              isUnlocked = true
            } else {
              val executor = ContextCompat.getMainExecutor(this@MainActivity)
              val prompt = BiometricPrompt(
                this@MainActivity,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                  override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    cancelCount = 0
                    isUnlocked = true
                  }

                  override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    if (errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                      errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                      errorCode == BiometricPrompt.ERROR_CANCELED
                    ) {
                      cancelCount += 1
                      if (cancelCount >= 3) {
                        SecurityAuditLogger.record("BIOMETRIC_ABORT", "3 cancelaciones consecutivas de biometría")
                        finishAffinity()
                      }
                    }
                  }
                }
              )
              val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Desbloquear FlujoControl Pro")
                .setSubtitle("Confirma tu identidad para ver tu información financiera")
                .setAllowedAuthenticators(authenticators)
                .build()
              prompt.authenticate(promptInfo)
            }
          }
        }
      }

      val lifecycleOwner = LocalLifecycleOwner.current
      DisposableEffect(lifecycleOwner, biometricEnabled, state.securitySettings.biometricTimeoutMinutes) {
        val observer = LifecycleEventObserver { _, event ->
          when (event) {
            Lifecycle.Event.ON_STOP -> {
              lastStoppedElapsedMs = android.os.SystemClock.elapsedRealtime()
              if (biometricEnabled && state.securitySettings.biometricTimeoutMinutes <= 0) {
                isUnlocked = false
              }
            }
            Lifecycle.Event.ON_START -> {
              if (biometricEnabled) {
                val timeoutMs = state.securitySettings.biometricTimeoutMinutes * 60_000L
                val elapsed = if (lastStoppedElapsedMs > 0L) {
                  android.os.SystemClock.elapsedRealtime() - lastStoppedElapsedMs
                } else {
                  Long.MAX_VALUE
                }
                if (!isUnlocked || elapsed >= timeoutMs) {
                  isUnlocked = false
                  triggerBiometricPrompt()
                }
              }
            }
            else -> Unit
          }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
          lifecycleOwner.lifecycle.removeObserver(observer)
        }
      }

      val pendingIncomingIntent by incomingIntentFlow.collectAsStateWithLifecycle()
      LaunchedEffect(pendingIncomingIntent) {
        val currentIntent = pendingIncomingIntent ?: return@LaunchedEffect
        val logId = currentIntent.getStringExtra(ReminderNotificationWorker.EXTRA_NOTIFICATION_LOG_ID)
        if (!logId.isNullOrBlank()) {
          vm.markNotificationRead(logId)
          currentIntent.removeExtra(ReminderNotificationWorker.EXTRA_NOTIFICATION_LOG_ID)
        }
        val screenRoute = currentIntent.getStringExtra(ReminderNotificationWorker.EXTRA_OPEN_SCREEN)
        if (!screenRoute.isNullOrBlank()) {
          val targetScreen = AppScreen.entries.firstOrNull { it.route == screenRoute || it.name == screenRoute }
          if (targetScreen != null) {
            vm.navigateTo(targetScreen)
          }
          currentIntent.removeExtra(ReminderNotificationWorker.EXTRA_OPEN_SCREEN)
        }
        if (currentIntent.action == Intent.ACTION_SEND &&
          (currentIntent.type == null || currentIntent.type?.startsWith("text/", ignoreCase = true) == true)
        ) {
          lastSharedIntentForTests = Intent(currentIntent)
          val sharedText = currentIntent.getStringExtra(Intent.EXTRA_TEXT)
            ?: currentIntent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
          currentIntent.action = null
          currentIntent.removeExtra(Intent.EXTRA_TEXT)
          vm.openWishlistLinkImporterFromSharedText(sharedText)
        }
        incomingIntentFlow.value = null
      }

      LaunchedEffect(Unit) {
        onAutoBackupFolderPicked = { treeUri ->
          vm.setAutoBackupFolderTreeUri(treeUri)
        }
        onBackupFilePicked = { rawContent ->
          if (EncryptedBackupCodec.isEncryptedContainer(rawContent)) {
            pendingEncryptedBackupPayload = rawContent
            decryptPasswordInput = ""
          } else {
            vm.prepareRestoreFromJson(rawContent)
          }
        }
      }

      LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { msg ->
          Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
          vm.clearToast()
        }
      }

      // Fase 3 (Sección 5.2.3): Sincronización en hilo de fondo (Dispatchers.IO) con diff incremental por obligación
      LaunchedEffect(state.obligations, state.accounts, state.requireBatteryNotLowForNotifications) {
        withContext(Dispatchers.IO) {
          NotificationReceiver.syncAllObligationAlarms(
            context = this@MainActivity,
            obligations = state.obligations,
            requiresBatteryNotLow = state.requireBatteryNotLowForNotifications,
            accounts = state.accounts
          )
        }
      }

      MyApplicationTheme(
        darkTheme = state.isDarkTheme,
        themeColor = state.themeColor,
        themeMode = state.themeMode,
        customThemeColorHex = state.customThemeColorHex
      ) {
        if (biometricEnabled && !isUnlocked) {
          BiometricLockOverlay(
            cancelCount = cancelCount,
            onUnlockClick = { triggerBiometricPrompt() }
          )
        } else {
          FlujoControlNativeApp(
            vm = vm,
            state = state,
            onSaveDocumentFile = { fileName, content, mimeType ->
              saveDocumentFile(fileName, content, mimeType)
            },
            onSaveBinaryDocumentFile = { fileName, content, mimeType ->
              saveBinaryDocumentFile(fileName, content, mimeType)
            },
            onShareDocumentFile = { fileName, content, mimeType ->
              shareDocumentFile(fileName, content, mimeType)
            },
            onPickBackupJsonFile = {
              launchRestoreDocumentPicker()
            },
            onTestNotification = {
              ensureNotificationPermissionAndRun {
                val hideAmounts = AiCredentialsRepository.isHideNotificationAmountsEnabled(this@MainActivity)
                val body = if (hideAmounts) {
                  "Notificación activa • Abre FlujoControl Pro para consultar tu liquidez y salud financiera."
                } else {
                  "Liquidez hoy: ${FinancialEngine.money(state.metrics.liquid)} • Salud financiera: ${state.metrics.score}/100"
                }
                showImmediateNotification("FlujoControl Pro", body)
              }
            },
            onAlertUpcoming7Days = {
              ensureNotificationPermissionAndRun {
                val next7 = state.metrics.next14.filter { it.days <= 7 }
                val hideAmounts = AiCredentialsRepository.isHideNotificationAmountsEnabled(this@MainActivity)
                val msg = if (next7.isEmpty()) {
                  if (hideAmounts) {
                    "No tienes pagos urgentes en los próximos 7 días."
                  } else {
                    "No tienes pagos urgentes en los próximos 7 días. Liquidez disponible: ${FinancialEngine.money(state.metrics.liquid)}"
                  }
                } else if (hideAmounts) {
                  "Tienes ${next7.size} compromiso(s) programado(s) en los próximos 7 días. Toca para revisar."
                } else {
                  val sum = next7.sumOf { it.obligation.amount }
                  val names = next7.take(3).joinToString(", ") { "${it.obligation.title} (${it.due})" }
                  "Tienes ${next7.size} compromiso(s) próximos por ${FinancialEngine.money(sum)}: $names"
                }
                showImmediateNotification("Compromisos próximos (7 días)", msg)
              }
            },
            onScheduleNotification = { title, message, delaySeconds ->
              ensureNotificationPermissionAndRun {
                scheduleNotification(title, message, delaySeconds)
                Toast.makeText(
                  this@MainActivity,
                  "Recordatorio programado en ${delaySeconds}s (activo en segundo plano)",
                  Toast.LENGTH_SHORT
                ).show()
              }
            },
            onSyncObligationReminders = { obligations ->
              ensureNotificationPermissionAndRun {
                lifecycleScope.launch(Dispatchers.IO) {
                  val scheduledCount = NotificationReceiver.syncAllObligationAlarms(
                    context = this@MainActivity,
                    obligations = obligations,
                    requiresBatteryNotLow = state.requireBatteryNotLowForNotifications,
                    forceAll = true,
                    accounts = state.accounts
                  )
                  withContext(Dispatchers.Main) {
                    Toast.makeText(
                      this@MainActivity,
                      "Sincronizados $scheduledCount recordatorio(s) en segundo plano",
                      Toast.LENGTH_SHORT
                    ).show()
                  }
                }
              }
            },
            onToggleQuickAddNotification = { enabled ->
              if (enabled) {
                ensureNotificationPermissionAndRun(requireGranted = true) {
                  vm.setQuickAddNotificationEnabled(true)
                }
              } else {
                vm.setQuickAddNotificationEnabled(false)
              }
            },
            onPickAutoBackupFolder = {
              runCatching { openAutoBackupFolderLauncher.launch(null) }
                .onFailure { err ->
                  AppLogger.w("AutoBackup", "No se pudo abrir selector de carpeta SAF", err)
                  Toast.makeText(
                    this@MainActivity,
                    "No se encontró selector de carpetas; se usará Descargas/FlujoControl.",
                    Toast.LENGTH_LONG
                  ).show()
                }
            },
            onExportEncryptedDatabase = { passwordChars ->
              if (isProcessingEncryptedDb) {
                passwordChars.fill('\u0000')
              } else {
                isProcessingEncryptedDb = true
                lifecycleScope.launch {
                  try {
                    val result = EncryptedDatabasePortableManager.exportEncryptedDatabaseToTempFile(
                      context = applicationContext,
                      password = passwordChars
                    )
                    saveTempBinaryFile(
                      fileName = result.suggestedFileName,
                      tempFile = result.tempFile,
                      mimeType = EncryptedDatabasePortableManager.MIME_TYPE
                    )
                  } catch (e: Throwable) {
                    AppLogger.e("EncryptedDbExport", "Fallo al exportar BD cifrada (${e.javaClass.simpleName})", e)
                    Toast.makeText(
                      this@MainActivity,
                      e.message ?: "No se pudo exportar la base de datos cifrada.",
                      Toast.LENGTH_LONG
                    ).show()
                  } finally {
                    passwordChars.fill('\u0000')
                    isProcessingEncryptedDb = false
                  }
                }
              }
            },
            onImportEncryptedDatabase = {
              launchEncryptedDbDocumentPicker()
            }
          )

          pendingEncryptedBackupPayload?.let { encryptedContainer ->
            AlertDialog(
              onDismissRequest = {
                pendingEncryptedBackupPayload = null
                decryptPasswordInput = ""
              },
              title = {
                Text("Desbloquear respaldo cifrado (.flujo)", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
              },
              text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  Text(
                    "Ingresa la contraseña con la que se cifró este archivo para verificar su firma HMAC-SHA256 y previsualizar su contenido:",
                    fontSize = 12.sp
                  )
                  OutlinedTextField(
                    value = decryptPasswordInput,
                    onValueChange = { decryptPasswordInput = it },
                    label = { Text("Contraseña del respaldo") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("decrypt_backup_password_input")
                  )
                }
              },
              confirmButton = {
                Button(
                  onClick = {
                    val passChars = decryptPasswordInput.toCharArray()
                    decryptPasswordInput = ""
                    pendingEncryptedBackupPayload = null
                    vm.prepareRestoreFromEncryptedFlujo(encryptedContainer, passChars)
                  },
                  enabled = decryptPasswordInput.isNotEmpty(),
                  modifier = Modifier.testTag("confirm_decrypt_backup_btn")
                ) {
                  Text("Verificar y continuar", fontWeight = FontWeight.Bold)
                }
              },
              dismissButton = {
                OutlinedButton(
                  onClick = {
                    pendingEncryptedBackupPayload = null
                    decryptPasswordInput = ""
                  }
                ) {
                  Text("Cancelar")
                }
              }
            )
          }

          pendingEncryptedDbFile?.let { candidateFile ->
            if (encryptedDbImportPreview == null) {
              AlertDialog(
                onDismissRequest = {
                  if (!isProcessingEncryptedDb) {
                    encryptedDbImportPasswordInput = ""
                    pendingEncryptedDbFile = null
                    cleanupPendingEncryptedDbImport()
                  }
                },
                title = {
                  Text("Desbloquear base de datos cifrada (.flujodb)", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                },
                text = {
                  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                      "Ingresa la contraseña con la que se exportó este archivo. Se verificará integridad, versión de esquema y tablas antes de tocar tu base de datos actual.",
                      fontSize = 12.sp
                    )
                    OutlinedTextField(
                      value = encryptedDbImportPasswordInput,
                      onValueChange = { encryptedDbImportPasswordInput = it },
                      label = { Text("Contraseña del archivo .flujodb") },
                      visualTransformation = PasswordVisualTransformation(),
                      singleLine = true,
                      enabled = !isProcessingEncryptedDb,
                      modifier = Modifier.fillMaxWidth().testTag("import_encrypted_db_password_input")
                    )
                    if (isProcessingEncryptedDb) {
                      Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                      ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Validando integridad y esquema...", fontSize = 11.sp)
                      }
                    }
                  }
                },
                confirmButton = {
                  Button(
                    enabled = encryptedDbImportPasswordInput.isNotEmpty() && !isProcessingEncryptedDb,
                    modifier = Modifier.testTag("confirm_inspect_encrypted_db_btn"),
                    onClick = {
                      val passChars = encryptedDbImportPasswordInput.toCharArray()
                      encryptedDbImportPasswordInput = ""
                      val passRetained = passChars.clone()
                      isProcessingEncryptedDb = true
                      lifecycleScope.launch {
                        try {
                          val preview = EncryptedDatabasePortableManager.inspectEncryptedDatabaseFile(
                            context = applicationContext,
                            candidateFile = candidateFile,
                            password = passChars
                          )
                          pendingImportPasswordChars?.fill('\u0000')
                          pendingImportPasswordChars = passRetained
                          encryptedDbImportPreview = preview
                        } catch (e: Throwable) {
                          passRetained.fill('\u0000')
                          AppLogger.w("EncryptedDbImport", "Validación rechazada (${e.javaClass.simpleName})", e)
                          Toast.makeText(
                            this@MainActivity,
                            e.message ?: "No se pudo validar el archivo .flujodb. Tu base de datos actual no se modificó.",
                            Toast.LENGTH_LONG
                          ).show()
                        } finally {
                          passChars.fill('\u0000')
                          isProcessingEncryptedDb = false
                        }
                      }
                    }
                  ) {
                    Text("Verificar archivo", fontWeight = FontWeight.Bold)
                  }
                },
                dismissButton = {
                  TextButton(
                    enabled = !isProcessingEncryptedDb,
                    onClick = {
                      encryptedDbImportPasswordInput = ""
                      pendingEncryptedDbFile = null
                      cleanupPendingEncryptedDbImport()
                    }
                  ) {
                    Text("Cancelar")
                  }
                }
              )
            }
          }

          encryptedDbImportPreview?.let { preview ->
            val candidateFile = pendingEncryptedDbFile
            val dateRangeLabel = when {
              preview.minDate != null && preview.maxDate != null -> "${preview.minDate} a ${preview.maxDate}"
              preview.minDate != null -> preview.minDate
              else -> "Sin movimientos"
            }
            AlertDialog(
              onDismissRequest = {
                if (!isProcessingEncryptedDb) {
                  encryptedDbImportPreview = null
                  pendingEncryptedDbFile = null
                  cleanupPendingEncryptedDbImport()
                }
              },
              title = {
                Text("Confirmar importación de base de datos", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
              },
              text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  Text(
                    text = "Archivo verificado con éxito (integridad OK):",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                  )
                  Text(
                    text = "• Esquema: v${preview.schemaVersion}" +
                      (if (preview.schemaVersion < FlujoControlDatabase.CURRENT_VERSION) " (se migrará a v${FlujoControlDatabase.CURRENT_VERSION} en recuperación)" else "") + "\n" +
                      "• Cuentas: ${preview.accountsCount}\n" +
                      "• Movimientos: ${preview.movementsCount}\n" +
                      "• Obligaciones / Metas / Deseos: ${preview.obligationsCount} / ${preview.goalsCount} / ${preview.wishlistCount}\n" +
                      "• Rango de fechas: $dateRangeLabel\n" +
                      "• Disponible hoy: ${FinancialEngine.money(preview.liquidBalanceCents / 100.0)}\n" +
                      "• Deuda total: ${FinancialEngine.money(preview.debtBalanceCents / 100.0)}",
                    fontSize = 12.sp
                  )
                  Text(
                    text = "Al confirmar, se creará primero un respaldo automático de tu BD actual, se importará en recuperación y se promoverá conservando tu archivo anterior renombrado.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                  if (isProcessingEncryptedDb) {
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                      CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                      Text("Respaldando, importando y verificando...", fontSize = 11.sp)
                    }
                  }
                }
              },
              confirmButton = {
                Button(
                  enabled = !isProcessingEncryptedDb && candidateFile != null,
                  modifier = Modifier.testTag("confirm_import_encrypted_db_btn"),
                  onClick = {
                    val fileToImport = candidateFile ?: return@Button
                    val retainedPwd = pendingImportPasswordChars?.clone()
                    if (retainedPwd == null) {
                      Toast.makeText(
                        this@MainActivity,
                        "La sesión de contraseña expiró. Selecciona el archivo nuevamente.",
                        Toast.LENGTH_LONG
                      ).show()
                      encryptedDbImportPreview = null
                      pendingEncryptedDbFile = null
                      cleanupPendingEncryptedDbImport()
                      return@Button
                    }
                    isProcessingEncryptedDb = true
                    lifecycleScope.launch {
                      try {
                        val importRes = EncryptedDatabasePortableManager.importEncryptedDatabaseAndPromote(
                          context = applicationContext,
                          candidateFile = fileToImport,
                          password = retainedPwd,
                          expectedPreview = preview
                        )
                        when (importRes) {
                          is EncryptedDatabasePortableManager.EncryptedDbImportResult.Success -> {
                            encryptedDbImportPreview = null
                            pendingEncryptedDbFile = null
                            cleanupPendingEncryptedDbImport()
                            val msg = "Base de datos importada (${importRes.accountsCount} cuentas, ${importRes.movementsCount} movimientos)." +
                              (importRes.previousPrimaryBackupName?.let { " Copia anterior: $it." } ?: "")
                            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                            dbRetryKey += 1
                          }
                          is EncryptedDatabasePortableManager.EncryptedDbImportResult.SuccessWithWarning -> {
                            encryptedDbImportPreview = null
                            pendingEncryptedDbFile = null
                            cleanupPendingEncryptedDbImport()
                            val msg = "La base de datos SÍ se importó (${importRes.accountsCount} cuentas, ${importRes.movementsCount} movimientos). " +
                              "Aviso: ${importRes.warning}" +
                              (importRes.previousPrimaryBackupName?.let { " Copia anterior: $it." } ?: "")
                            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                            dbRetryKey += 1
                          }
                          is EncryptedDatabasePortableManager.EncryptedDbImportResult.Failed -> {
                            Toast.makeText(this@MainActivity, importRes.reason, Toast.LENGTH_LONG).show()
                          }
                        }
                      } finally {
                        retainedPwd.fill('\u0000')
                        isProcessingEncryptedDb = false
                      }
                    }
                  }
                ) {
                  Text("Reemplazar base de datos", fontWeight = FontWeight.Bold)
                }
              },
              dismissButton = {
                TextButton(
                  enabled = !isProcessingEncryptedDb,
                  onClick = {
                    encryptedDbImportPreview = null
                    pendingEncryptedDbFile = null
                    cleanupPendingEncryptedDbImport()
                  }
                ) {
                  Text("Cancelar")
                }
              }
            )
          }
        }
      }
      }
    }
  }

  override fun onStart() {
    super.onStart()
    AppLogger.markSessionForeground(applicationContext)
  }

  override fun onStop() {
    super.onStop()
    AppLogger.markCleanBackground(applicationContext)
  }

  override fun onDestroy() {
    cleanupPendingEncryptedDbImport()
    pendingTempFileToExport?.let { runCatching { it.delete() } }
    pendingTempFileToExport = null
    AppLogger.stopNetworkMonitor()
    super.onDestroy()
  }

  private fun ensureNotificationPermissionAndRun(
    requireGranted: Boolean = false,
    action: () -> Unit
  ) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
      pendingNotificationAction = action
      requireGrantForPendingAction = requireGranted
      if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
        Toast.makeText(
          this,
          "Te avisaremos antes de que venza cada pago",
          Toast.LENGTH_LONG
        ).show()
      }
      notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      action()
    }
  }

  internal fun launchRestoreDocumentPicker() {
    val mimeTypes = arrayOf("application/json", "application/octet-stream", "text/plain", "*/*")
    AppLogger.i("RestoreDoc", "Abriendo selector de respaldo SAF")
    val checkIntent = ActivityResultContracts.OpenDocument().createIntent(this, mimeTypes)
    val testResolver = customResolveExportActivityForTests
    if (testResolver != null) {
      val testResolved = try {
        testResolver.invoke(checkIntent)
      } catch (_: Exception) {
        null
      }
      if (testResolved == null) {
        AppLogger.w("RestoreDoc", "resolveActivity nulo al intentar abrir selector SAF para restaurar")
        SecurityAuditLogger.record("DOC_RESTORE_NO_FILE_MANAGER", "Sin gestor de archivos SAF al restaurar respaldo")
        Toast.makeText(
          this,
          "Tu teléfono no tiene un gestor de archivos disponible para seleccionar el respaldo.",
          Toast.LENGTH_LONG
        ).show()
        return
      }
    } else {
      val resolved = try {
        checkIntent.resolveActivity(packageManager)
      } catch (e: Exception) {
        AppLogger.w("RestoreDoc", "Excepción al consultar resolveActivity para restaurar", e)
        null
      }
      if (resolved == null) {
        // En Android 11+ (visibilidad de paquetes) o capas OEM, resolveActivity puede devolver null
        // aunque DocumentsUI / Files sí esté instalado; intentar abrir directamente el selector SAF.
        AppLogger.w("RestoreDoc", "resolveActivity nulo al consultar OPEN_DOCUMENT; intentando abrir selector SAF directamente")
      }
    }
    try {
      val launchOverride = customLaunchRestoreForTests
      if (launchOverride != null) {
        launchOverride.invoke(mimeTypes)
      } else {
        openJsonDocumentLauncher.launch(mimeTypes)
      }
    } catch (e: ActivityNotFoundException) {
      AppLogger.w("RestoreDoc", "No existe actividad para abrir selector de archivos SAF (${e.javaClass.simpleName})", e)
      SecurityAuditLogger.record("DOC_RESTORE_NO_FILE_MANAGER", "Sin gestor de archivos SAF al restaurar respaldo")
      Toast.makeText(
        this,
        "Tu teléfono no tiene un gestor de archivos disponible para seleccionar el respaldo.",
        Toast.LENGTH_LONG
      ).show()
    } catch (e: Exception) {
      AppLogger.e("RestoreDoc", "Fallo al abrir selector de restauración (${e.javaClass.simpleName})", e)
      SecurityAuditLogger.record(
        "DOC_RESTORE_PICKER_ERR",
        "Error al abrir selector de restauración: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
      )
      Toast.makeText(this, "No se pudo abrir el selector de archivos", Toast.LENGTH_SHORT).show()
    }
  }

  internal fun saveDocumentFile(fileName: String, content: String, mimeType: String) {
    AppLogger.i("ExportDoc", "Iniciando exportación SAF de $fileName ($mimeType, ${content.length} chars)")
    val checkIntent = ActivityResultContracts.CreateDocument(mimeType).createIntent(this, fileName)
    val testResolver = customResolveExportActivityForTests
    if (testResolver != null) {
      val testResolved = try {
        testResolver.invoke(checkIntent)
      } catch (_: Exception) {
        null
      }
      if (testResolved == null) {
        pendingFileContent = null
        pendingExportFileName = null
        pendingExportMimeType = null
        AppLogger.w("ExportDoc", "resolveActivity nulo para $fileName ($mimeType): no hay gestor de archivos SAF disponible")
        SecurityAuditLogger.record("DOC_EXPORT_NO_FILE_MANAGER", "Gestor de archivos SAF no disponible para $fileName")
        val noManagerMsg =
          "Tu teléfono no tiene un gestor de archivos disponible para elegir dónde guardar. Prueba con la opción Compartir respaldo."
        lastExportFeedbackForTests = noManagerMsg
        Toast.makeText(this, noManagerMsg, Toast.LENGTH_LONG).show()
        return
      }
    } else {
      val resolved = try {
        checkIntent.resolveActivity(packageManager)
      } catch (e: Exception) {
        AppLogger.w("ExportDoc", "Excepción al consultar resolveActivity para $fileName", e)
        null
      }
      if (resolved == null) {
        // En Android 11+ (visibilidad de paquetes) o capas OEM, resolveActivity puede devolver null
        // aunque DocumentsUI / Files sí esté instalado; intentar igualmente lanzar CreateDocument.
        AppLogger.w("ExportDoc", "resolveActivity nulo para $fileName ($mimeType); intentando abrir selector SAF directamente")
      }
    }

    pendingBinaryFileContent = null
    pendingFileContent = content
    pendingExportFileName = fileName
    pendingExportMimeType = mimeType
    try {
      val override = customLaunchExportForTests
      if (override != null) {
        override.invoke(fileName, mimeType)
      } else {
        when (mimeType) {
          "application/json" -> createJsonDocumentLauncher.launch(fileName)
          "application/octet-stream" -> createFlujoDocumentLauncher.launch(fileName)
          "text/csv" -> createCsvDocumentLauncher.launch(fileName)
          "text/html" -> createHtmlDocumentLauncher.launch(fileName)
          "text/plain" -> createTextDocumentLauncher.launch(fileName)
          else -> {
            val fallbackIntent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
              addCategory(Intent.CATEGORY_OPENABLE)
              type = mimeType
              putExtra(Intent.EXTRA_TITLE, fileName)
            }
            createFallbackDocumentLauncher.launch(fallbackIntent)
          }
        }
      }
    } catch (e: ActivityNotFoundException) {
      pendingBinaryFileContent = null
      pendingFileContent = null
      pendingExportFileName = null
      pendingExportMimeType = null
      AppLogger.e("ExportDoc", "Sin gestor de archivos SAF disponible al lanzar exportación ($fileName): ${e.javaClass.simpleName}", e)
      SecurityAuditLogger.record("DOC_EXPORT_NO_FILE_MANAGER", "Gestor de archivos SAF no disponible para $fileName")
      val noManagerMsg =
        "Tu teléfono no tiene un gestor de archivos disponible para elegir dónde guardar. Prueba con la opción Compartir respaldo."
      lastExportFeedbackForTests = noManagerMsg
      Toast.makeText(this, noManagerMsg, Toast.LENGTH_LONG).show()
    } catch (e: Exception) {
      pendingBinaryFileContent = null
      pendingFileContent = null
      pendingExportFileName = null
      pendingExportMimeType = null
      AppLogger.e("ExportDoc", "Fallo al lanzar selector de exportación (${e.javaClass.simpleName}) para $fileName", e)
      SecurityAuditLogger.record(
        "DOC_EXPORT_PICKER_ERR",
        "Fallo al abrir selector para $fileName: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
      )
      val errMsg = "No se pudo abrir el selector de archivos. Prueba con la opción Compartir respaldo."
      lastExportFeedbackForTests = errMsg
      Toast.makeText(this, errMsg, Toast.LENGTH_LONG).show()
    }
  }

  internal fun saveBinaryDocumentFile(fileName: String, content: ByteArray, mimeType: String) {
    AppLogger.i("ExportDoc", "Iniciando exportación SAF binaria de $fileName ($mimeType, ${content.size} bytes)")
    val checkIntent = ActivityResultContracts.CreateDocument(mimeType).createIntent(this, fileName)
    val testResolver = customResolveExportActivityForTests
    if (testResolver != null) {
      val testResolved = try {
        testResolver.invoke(checkIntent)
      } catch (_: Exception) {
        null
      }
      if (testResolved == null) {
        pendingBinaryFileContent = null
        pendingFileContent = null
        pendingExportFileName = null
        pendingExportMimeType = null
        val noManagerMsg = "Tu teléfono no tiene un gestor de archivos disponible para guardar $fileName."
        lastExportFeedbackForTests = noManagerMsg
        Toast.makeText(this, noManagerMsg, Toast.LENGTH_LONG).show()
        return
      }
    } else {
      val resolved = try {
        checkIntent.resolveActivity(packageManager)
      } catch (e: Exception) {
        AppLogger.w("ExportDoc", "Excepción al consultar resolveActivity para $fileName", e)
        null
      }
      if (resolved == null) {
        AppLogger.w("ExportDoc", "resolveActivity nulo para $fileName ($mimeType); intentando abrir selector SAF directamente")
      }
    }

    pendingFileContent = null
    pendingBinaryFileContent = content
    pendingExportFileName = fileName
    pendingExportMimeType = mimeType
    try {
      val override = customLaunchExportForTests
      if (override != null) {
        override.invoke(fileName, mimeType)
      } else {
        when (mimeType) {
          WishlistExcelExporter.XLSX_MIME_TYPE -> createXlsxDocumentLauncher.launch(fileName)
          else -> {
            val fallbackIntent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
              addCategory(Intent.CATEGORY_OPENABLE)
              type = mimeType
              putExtra(Intent.EXTRA_TITLE, fileName)
            }
            createFallbackDocumentLauncher.launch(fallbackIntent)
          }
        }
      }
    } catch (e: ActivityNotFoundException) {
      pendingBinaryFileContent = null
      pendingFileContent = null
      pendingExportFileName = null
      pendingExportMimeType = null
      val noManagerMsg = "No se encontró un gestor de archivos disponible para guardar el archivo Excel."
      lastExportFeedbackForTests = noManagerMsg
      Toast.makeText(this, noManagerMsg, Toast.LENGTH_LONG).show()
    } catch (e: Exception) {
      pendingBinaryFileContent = null
      pendingFileContent = null
      pendingExportFileName = null
      pendingExportMimeType = null
      val errMsg = "No se pudo abrir el selector de archivos para Excel: ${e.localizedMessage ?: "error inesperado"}"
      lastExportFeedbackForTests = errMsg
      Toast.makeText(this, errMsg, Toast.LENGTH_LONG).show()
    }
  }

  internal fun saveTempBinaryFile(
    fileName: String,
    tempFile: File,
    mimeType: String = EncryptedDatabasePortableManager.MIME_TYPE
  ) {
    if (!tempFile.exists() || tempFile.length() == 0L) {
      runCatching { tempFile.delete() }
      Toast.makeText(this, "El archivo temporal para exportar está vacío.", Toast.LENGTH_LONG).show()
      return
    }
    pendingFileContent = null
    pendingBinaryFileContent = null
    pendingTempFileToExport?.let { runCatching { it.delete() } }
    pendingTempFileToExport = tempFile
    pendingExportFileName = fileName
    pendingExportMimeType = mimeType
    try {
      val override = customLaunchExportForTests
      if (override != null) {
        override.invoke(fileName, mimeType)
      } else {
        createFlujoDocumentLauncher.launch(fileName)
      }
    } catch (e: ActivityNotFoundException) {
      pendingTempFileToExport = null
      pendingExportFileName = null
      pendingExportMimeType = null
      runCatching { tempFile.delete() }
      val noManagerMsg = "Tu teléfono no tiene un gestor de archivos disponible para guardar $fileName."
      lastExportFeedbackForTests = noManagerMsg
      Toast.makeText(this, noManagerMsg, Toast.LENGTH_LONG).show()
    } catch (e: Exception) {
      pendingTempFileToExport = null
      pendingExportFileName = null
      pendingExportMimeType = null
      runCatching { tempFile.delete() }
      val errMsg = "No se pudo abrir el selector de archivos: ${e.localizedMessage ?: "error inesperado"}"
      lastExportFeedbackForTests = errMsg
      Toast.makeText(this, errMsg, Toast.LENGTH_LONG).show()
    }
  }

  internal fun launchEncryptedDbDocumentPicker() {
    val mimeTypes = arrayOf("application/octet-stream", "*/*")
    try {
      openEncryptedDbDocumentLauncher.launch(mimeTypes)
    } catch (e: ActivityNotFoundException) {
      Toast.makeText(
        this,
        "Tu teléfono no tiene un gestor de archivos disponible para seleccionar el archivo .flujodb.",
        Toast.LENGTH_LONG
      ).show()
    } catch (e: Exception) {
      AppLogger.e("EncryptedDbImport", "Fallo al abrir selector .flujodb (${e.javaClass.simpleName})", e)
      Toast.makeText(this, "No se pudo abrir el selector de archivos.", Toast.LENGTH_SHORT).show()
    }
  }

  internal fun shareDocumentFile(fileName: String, content: String, mimeType: String) {
    AppLogger.i("ShareExport", "Preparando compartición directa para $fileName ($mimeType)")
    lifecycleScope.launch(Dispatchers.IO) {
      val shareIntent = ExportShareHelper.createShareDocumentIntent(
        context = applicationContext,
        fileName = fileName,
        content = content,
        mimeType = mimeType
      )
      withContext(Dispatchers.Main) {
        if (shareIntent == null) {
          Toast.makeText(
            this@MainActivity,
            "No se pudo preparar el archivo temporal para compartir.",
            Toast.LENGTH_LONG
          ).show()
          return@withContext
        }
        lastSharedIntentForTests = shareIntent
        ExportShareHelper.launchShareChooser(
          context = this@MainActivity,
          shareIntent = shareIntent,
          chooserTitle = "Compartir $fileName"
        )
      }
    }
  }

  private fun setupNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      val channel = NotificationChannel(
        NotificationReceiver.CHANNEL_ID,
        "Recordatorios de FlujoControl Pro",
        NotificationManager.IMPORTANCE_HIGH
      ).apply {
        description = "Avisos de pagos próximos, vencimientos, fechas de corte y recordatorios financieros"
        enableVibration(true)
        lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
      }
      notificationManager.createNotificationChannel(channel)
    }
  }

  fun showImmediateNotification(title: String, message: String) {
    if (!ReminderNotificationWorker.hasNotificationPermission(this)) {
      Toast.makeText(
        this,
        "Notificaciones desactivadas — actívalas en Ajustes para recibir avisos",
        Toast.LENGTH_LONG
      ).show()
      return
    }
    val hideAmounts = AiCredentialsRepository.isHideNotificationAmountsEnabled(this)
    val notificationId = NotificationIdGenerator.nextId(this)
    lifecycleScope.launch(Dispatchers.IO) {
      val logId = NotificationLogTracker.recordSent(
        context = applicationContext,
        obligationId = null,
        title = title,
        body = message,
        kind = "REMINDER"
      )
      ReminderNotificationWorker.postHighPriorityNotification(
        context = applicationContext,
        title = title,
        message = message,
        notificationId = notificationId,
        hideAmounts = hideAmounts,
        obligationId = null,
        logId = logId,
        isCutoffNotice = false
      )
      withContext(Dispatchers.Main) {
        Toast.makeText(this@MainActivity, "Notificación enviada", Toast.LENGTH_SHORT).show()
      }
    }
  }

  fun scheduleNotification(
    title: String,
    message: String,
    delaySeconds: Long,
    requestCode: Int = NotificationIdGenerator.nextId(this)
  ) {
    NotificationReceiver.scheduleAlarm(
      context = this,
      title = title,
      message = message,
      delaySeconds = delaySeconds,
      requestCode = requestCode
    )
  }
}

@Composable
private fun BiometricLockOverlay(
  cancelCount: Int,
  onUnlockClick: () -> Unit
) {
  Surface(
    modifier = Modifier
      .fillMaxSize()
      .testTag("biometric_lock_overlay"),
    color = MaterialTheme.colorScheme.background
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(32.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center
    ) {
      Box(
        modifier = Modifier
          .size(72.dp)
          .clip(RoundedCornerShape(22.dp))
          .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
      ) {
        Icon(
          Icons.Default.Lock,
          contentDescription = "Aplicación bloqueada",
          tint = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.size(36.dp)
        )
      }
      Spacer(modifier = Modifier.height(16.dp))
      Text(
        "FlujoControl Pro Protegido",
        fontSize = 20.sp,
        fontWeight = FontWeight.ExtraBold,
        textAlign = TextAlign.Center
      )
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        "Tus saldos, cuentas y movimientos están ocultos y cifrados con AES-256. Desbloquea con tu huella, rostro o PIN del dispositivo.",
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
      )
      if (cancelCount > 0) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          "Intentos cancelados: $cancelCount / 3",
          fontSize = 11.sp,
          color = RoseAccent,
          fontWeight = FontWeight.Bold
        )
      }
      Spacer(modifier = Modifier.height(24.dp))
      Button(
        onClick = onUnlockClick,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.height(48.dp).testTag("biometric_unlock_button")
      ) {
        Icon(Icons.Default.Fingerprint, contentDescription = "Huella dactilar para desbloquear")
        Spacer(modifier = Modifier.width(8.dp))
        Text("Desbloquear", fontWeight = FontWeight.ExtraBold)
      }
    }
  }
}

@Composable
fun FlujoControlNativeApp(
  vm: MainViewModel,
  state: FlujoUiState,
  onSaveDocumentFile: (fileName: String, content: String, mimeType: String) -> Unit,
  onSaveBinaryDocumentFile: (fileName: String, content: ByteArray, mimeType: String) -> Unit = { _, _, _ -> },
  onShareDocumentFile: (fileName: String, content: String, mimeType: String) -> Unit = { _, _, _ -> },
  onPickBackupJsonFile: () -> Unit,
  onTestNotification: () -> Unit,
  onAlertUpcoming7Days: () -> Unit,
  onScheduleNotification: (title: String, message: String, delaySeconds: Long) -> Unit,
  onSyncObligationReminders: (List<ObligationEntity>) -> Unit = {},
  onToggleQuickAddNotification: (Boolean) -> Unit = { vm.setQuickAddNotificationEnabled(it) },
  onPickAutoBackupFolder: () -> Unit = {},
  onExportEncryptedDatabase: ((CharArray) -> Unit)? = null,
  onImportEncryptedDatabase: (() -> Unit)? = null
) {
  val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(state.errorMessage) {
    val err = state.errorMessage
    if (!err.isNullOrBlank()) {
      val result = snackbarHostState.showSnackbar(
        message = err,
        actionLabel = "Reintentar",
        withDismissAction = true,
        duration = SnackbarDuration.Short
      )
      if (result == SnackbarResult.ActionPerformed) {
        vm.retryLastFailedWrite()
      } else {
        vm.clearError()
      }
    }
  }

  val groupedScreens = remember { AppScreen.entries.groupBy { it.group } }
  val liquidAccounts = remember(state.metrics.activeAccounts) {
    state.metrics.activeAccounts.filter { !it.isDebtType }
  }

  // Active Dialog States (rememberSaveable where applicable so rotation preserves dialog visibility)
  var showAccountDialog by rememberSaveable { mutableStateOf(false) }
  var editingAccount by remember { mutableStateOf<AccountEntity?>(null) }
  var payDebtTarget by remember { mutableStateOf<AccountEntity?>(null) }
  var adjustBalanceTarget by remember { mutableStateOf<AccountEntity?>(null) }

  var showObligationDialog by rememberSaveable { mutableStateOf(false) }
  var editingObligation by remember { mutableStateOf<ObligationEntity?>(null) }
  var obligationInitialDate by rememberSaveable { mutableStateOf<String?>(null) }
  var confirmingObligation by remember { mutableStateOf<ObligationEntity?>(null) }

  var showMovementDialog by rememberSaveable { mutableStateOf(false) }
  var editingMovement by remember { mutableStateOf<MovementEntity?>(null) }
  var movementsAccountFilterId by rememberSaveable { mutableStateOf("ALL") }
  var accountsSelectedAccountId by rememberSaveable { mutableStateOf<String?>(null) }
  val activeContextAccountFilterId = when (state.currentScreen) {
    AppScreen.MOVEMENTS -> movementsAccountFilterId.takeIf { it != "ALL" && it.isNotBlank() }
    AppScreen.ACCOUNTS -> accountsSelectedAccountId?.takeIf { it.isNotBlank() }
    else -> null
  }

  var showGoalDialog by rememberSaveable { mutableStateOf(false) }
  var editingGoal by remember { mutableStateOf<GoalEntity?>(null) }
  var depositGoalTarget by remember { mutableStateOf<GoalEntity?>(null) }
  var pendingDbConfirm by remember { mutableStateOf<DbChangeConfirmSpec?>(null) }

  val navController = rememberNavController()
  LaunchedEffect(state.currentScreen) {
    val currentRoute = navController.currentDestination?.route
    if (currentRoute != null && currentRoute != state.currentScreen.name) {
      runCatching {
        navController.navigate(state.currentScreen.name) {
          launchSingleTop = true
          restoreState = true
        }
      }
    }
  }

  // Native Back navigation handling
  BackHandler(enabled = drawerState.isOpen || state.currentScreen != AppScreen.DASHBOARD) {
    if (drawerState.isOpen) {
      scope.launch { drawerState.close() }
    } else if (navController.previousBackStackEntry != null) {
      val popped = runCatching { navController.popBackStack() }.getOrDefault(false)
      val prevRoute = navController.currentDestination?.route
      val targetScreen = if (popped && prevRoute != null) {
        AppScreen.entries.find { it.name == prevRoute } ?: AppScreen.DASHBOARD
      } else {
        AppScreen.DASHBOARD
      }
      vm.navigateTo(targetScreen)
    } else if (state.currentScreen != AppScreen.DASHBOARD) {
      vm.navigateTo(AppScreen.DASHBOARD)
    }
  }

  val importUiState by vm.wishlistLinkImportState.collectAsStateWithLifecycle()
  val importerSafeInsets = rememberActivityImporterSafeInsets(viaLabel = "A_ACTIVITY_OVERLAY")
  val availableWishlistStores = remember(state.wishlistStores, state.wishlist) {
    WishlistStoreAutocomplete.canonicalDistinctStores(
      state.wishlistStores + state.wishlist.map { it.store }
    )
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val isExpandedScreen = maxWidth >= 840.dp

    ModalNavigationDrawer(
      drawerState = drawerState,
      gesturesEnabled = !isExpandedScreen && !importUiState.isOpen,
      drawerContent = {
        ModalDrawerSheet(
          modifier = Modifier
            .width(300.dp)
            .fillMaxHeight()
            .systemBarsPadding(),
          drawerContainerColor = MaterialTheme.colorScheme.surface
        ) {
          Column(
            modifier = Modifier
              .fillMaxSize()
              .verticalScroll(rememberScrollState())
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            // Brand Header
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              modifier = Modifier.padding(vertical = 8.dp)
            ) {
              Box(
                modifier = Modifier
                  .size(38.dp)
                  .clip(RoundedCornerShape(12.dp))
                  .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
              ) {
                Icon(
                  Icons.Default.AccountBalanceWallet,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
              }
              Column {
                Text(stringResource(R.string.app_name), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                Text("Material Design 3 • SQLCipher AES-256", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
              }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

            groupedScreens.forEach { (groupName, screens) ->
              Text(
                text = groupName,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp)
              )
              screens.forEach { screen ->
                val selected = state.currentScreen == screen
                NavigationDrawerItem(
                  icon = {
                    Icon(
                      imageVector = screenIcon(screen),
                      contentDescription = screen.title,
                      modifier = Modifier.size(20.dp)
                    )
                  },
                  label = {
                    Text(
                      text = screen.title,
                      fontSize = 13.sp,
                      fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                    )
                  },
                  badge = {
                    if (screen == AppScreen.OBLIGATIONS && state.metrics.overdue.isNotEmpty()) {
                      Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.error
                      ) {
                        Text(
                          text = "${state.metrics.overdue.size} venc.",
                          color = MaterialTheme.colorScheme.onError,
                          fontSize = 11.sp,
                          fontWeight = FontWeight.Bold,
                          modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                      }
                    }
                  },
                  selected = selected,
                  onClick = {
                    vm.navigateTo(screen)
                    scope.launch { drawerState.close() }
                  },
                  shape = CircleShape,
                  colors = NavigationDrawerItemDefaults.colors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer
                  ),
                  modifier = Modifier.height(48.dp)
                )
              }
            }
          }
        }
      }
    ) {
      Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = if (state.currentScreen == AppScreen.AICOPILOT) {
          WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
        } else {
          WindowInsets.safeDrawing
        },
        snackbarHost = {
          SnackbarHost(hostState = snackbarHostState)
        },
        floatingActionButton = {
          if (state.currentScreen in setOf(
              AppScreen.DASHBOARD,
              AppScreen.MOVEMENTS,
              AppScreen.ACCOUNTS,
              AppScreen.CHARTS,
              AppScreen.OBLIGATIONS,
              AppScreen.BUDGET,
              AppScreen.GOALS,
              AppScreen.CALENDAR
            )
          ) {
            FloatingActionButton(
              onClick = {
                editingMovement = null
                showMovementDialog = true
              },
              shape = RoundedCornerShape(16.dp),
              containerColor = MaterialTheme.colorScheme.primaryContainer,
              contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.testTag("m3_fab_new_movement")
            ) {
              Icon(Icons.Default.Add, contentDescription = stringResource(R.string.cd_new_movement))
            }
          }
        },
        topBar = {
          NativeTopBar(
            liquid = state.metrics.liquid,
            debt = state.metrics.debt,
            liquidCents = state.metrics.liquidCents,
            debtCents = state.metrics.debtCents,
            hideAmounts = state.hideAmountsOnHome,
            isDarkTheme = state.isDarkTheme,
            showTelemetryBar = state.showTelemetryBar,
            showCurrencyBar = state.showCurrencyBar,
            visibleBannerCurrencies = state.visibleBannerCurrencies,
            exchangeRates = state.exchangeRates,
            unreadNotificationsCount = state.unreadNotificationsCount,
            onRefreshRates = { vm.refreshExchangeRates(silent = false) },
            onOpenCurrencyHistory = { vm.navigateTo(AppScreen.CURRENCY_HISTORY) },
            onOpenDrawer = { scope.launch { drawerState.open() } },
            onOpenCopilot = { vm.navigateTo(AppScreen.AICOPILOT) },
            onOpenNotifications = { vm.navigateTo(AppScreen.NOTIFICATIONS) },
            onToggleTheme = { vm.toggleTheme() },
            onNewMovement = {
              editingMovement = null
              showMovementDialog = true
            }
          )
        }
      ) { innerPadding ->
        Row(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .background(MaterialTheme.colorScheme.background)
        ) {
          if (isExpandedScreen) {
            NavigationRail(
              containerColor = MaterialTheme.colorScheme.surface,
              modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
            ) {
              AppScreen.entries.forEach { screen ->
                val selected = state.currentScreen == screen
                NavigationRailItem(
                  selected = selected,
                  onClick = { vm.navigateTo(screen) },
                  icon = {
                    Icon(
                      imageVector = screenIcon(screen),
                      contentDescription = screen.title
                    )
                  },
                  label = {
                    Text(
                      text = screen.title.take(10),
                      fontSize = 11.sp,
                      maxLines = 1
                    )
                  }
                )
              }
            }
          }

          Box(
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight()
          ) {
            NavHost(
              navController = navController,
              startDestination = AppScreen.DASHBOARD.name,
              modifier = Modifier.fillMaxSize()
            ) {
              AppScreen.entries.forEach { screenDestination ->
                composable(route = screenDestination.name) {
                  when (screenDestination) {
                    AppScreen.DASHBOARD -> DashboardScreen(
                      state = state,
                      onNavigate = { vm.navigateTo(it) },
                      onOpenNewAccount = {
                        editingAccount = null
                        showAccountDialog = true
                      },
                      onOpenNewMovement = {
                        editingMovement = null
                        showMovementDialog = true
                      },
                      onEditMovement = { mov ->
                        editingMovement = mov
                        showMovementDialog = true
                      },
                      onLoadDemo = { vm.loadDemo() },
                      onConfirmObligation = { confirmingObligation = it },
                      onPayDebtAccount = { payDebtTarget = it },
                      onToggleHideAmountsOnHome = { vm.toggleHideAmountsOnHome() }
                    )

          AppScreen.AICOPILOT -> {
            AiCopilotScreen(
              state = state,
              aiContextPreview = state.aiContextPreview,
              onSendMessage = { prompt, imageUri -> vm.sendCopilotMessage(prompt, imageUri) },
              onClearChat = { vm.clearCopilotChat() },
              onNavigateToSettings = { vm.navigateTo(AppScreen.SETTINGS) },
              onToggleLocalOnlyMode = { vm.setLocalOnlyMode(it) },
              onAcceptProviderConsent = { provider -> vm.setProviderConsent(provider, true) },
              onSelectTokenMode = { mode -> vm.setTokenSavingMode(mode) },
              onCreateNewSession = { vm.createNewCopilotSession() },
              onSelectSession = { sessionId -> vm.selectCopilotSession(sessionId) },
              onRenameSession = { sessionId, newTitle -> vm.renameCopilotSession(sessionId, newTitle) },
              onDeleteSession = { sessionId ->
                val target = state.copilotSessions.firstOrNull { it.id == sessionId }
                if (target != null) {
                  pendingDbConfirm = DbChangeConfirmFactory.deleteCopilotSession(target) {
                    vm.deleteCopilotSession(sessionId)
                  }
                } else {
                  vm.deleteCopilotSession(sessionId)
                }
              },
              onSendMessageWithAttachment = { prompt, imageUri, attachmentFileName, attachmentTextContent ->
                vm.sendCopilotMessage(prompt, imageUri, attachmentFileName, attachmentTextContent)
              },
              onExportSessionSave = { sessionId ->
                vm.exportCopilotSessionText(sessionId) { fileName, content ->
                  onSaveDocumentFile(fileName, content, "text/plain")
                }
              },
              onExportSessionShare = { sessionId ->
                vm.exportCopilotSessionText(sessionId) { fileName, content ->
                  onShareDocumentFile(fileName, content, "text/plain")
                }
              },
              onExportSessionHtmlSave = { sessionId ->
                vm.exportCopilotSessionHtml(sessionId) { fileName, content ->
                  onSaveDocumentFile(fileName, content, "text/html")
                }
              },
              onExportSessionHtmlShare = { sessionId ->
                vm.exportCopilotSessionHtml(sessionId) { fileName, content ->
                  onShareDocumentFile(fileName, content, "text/html")
                }
              }
            )
          }

          AppScreen.ACCOUNTS -> AccountsScreen(
            state = state,
            onNewAccount = {
              editingAccount = null
              showAccountDialog = true
            },
            onEditAccount = {
              editingAccount = it
              showAccountDialog = true
            },
            onPayDebt = { payDebtTarget = it },
            onAdjustBalance = { adjustBalanceTarget = it },
            onToggleStatus = { vm.toggleAccountStatus(it) },
            onDeleteAccount = { accId ->
              val target = state.accounts.firstOrNull { it.id == accId }
              if (target != null) {
                pendingDbConfirm = DbChangeConfirmFactory.deleteAccount(
                  account = target,
                  hideAmounts = state.hideAmountsOnHome
                ) {
                  vm.deleteAccount(accId)
                }
              }
            },
            onConfirmObligation = { confirmingObligation = it },
            onActiveAccountChanged = { accountsSelectedAccountId = it },
            loadAccountMovements = { accountId -> vm.getMovementsForAccount(accountId) }
          )

          AppScreen.OBLIGATIONS -> ObligationsScreen(
            state = state,
            onNewObligation = {
              editingObligation = null
              obligationInitialDate = null
              showObligationDialog = true
            },
            onEditObligation = {
              editingObligation = it
              obligationInitialDate = null
              showObligationDialog = true
            },
            onDeleteObligation = { obId ->
              val target = state.obligations.firstOrNull { it.id == obId }
              if (target != null) {
                pendingDbConfirm = DbChangeConfirmFactory.deleteObligation(
                  obligation = target,
                  hideAmounts = state.hideAmountsOnHome
                ) {
                  vm.deleteObligation(obId)
                }
              }
            },
            onConfirmObligation = { confirmingObligation = it },
            onToggleReminder = { vm.toggleObligationReminder(it) },
            onOpenSettingsNotifications = { vm.navigateTo(AppScreen.SETTINGS) },
            onOpenAccounts = { vm.navigateTo(AppScreen.ACCOUNTS) },
            onPayDebtAccount = { payDebtTarget = it }
          )

          AppScreen.NOTIFICATIONS -> NotificationsScreen(
            notificationLogs = state.notificationLogs,
            obligations = state.obligations,
            onConfirmObligation = { ob -> confirmingObligation = ob },
            onMarkRead = { logId -> vm.markNotificationRead(logId) },
            onMarkAllRead = { vm.markAllSentNotificationsRead() },
            onOpenObligations = { vm.navigateTo(AppScreen.OBLIGATIONS) },
            accounts = state.accounts,
            onPayDebtAccount = { payDebtTarget = it }
          )

          AppScreen.MOVEMENTS -> MovementsScreen(
            state = state,
            onNewMovement = {
              editingMovement = null
              showMovementDialog = true
            },
            onEditMovement = { mov ->
              editingMovement = mov
              showMovementDialog = true
            },
            onDeleteMovement = { movId ->
              val target = state.movements.firstOrNull { it.id == movId }
              if (target != null) {
                pendingDbConfirm = DbChangeConfirmFactory.deleteMovement(
                  movement = target,
                  accounts = state.accounts,
                  hideAmounts = state.hideAmountsOnHome
                ) {
                  vm.deleteMovement(movId)
                }
              }
            },
            onExportCsv = {
              vm.exportCsvAsync { csv ->
                onSaveDocumentFile("flujocontrol_movimientos_${FinancialEngine.todayISO()}.csv", csv, "text/csv")
              }
            },
            onShareCsv = {
              vm.exportCsvAsync { csv ->
                onShareDocumentFile("flujocontrol_movimientos_${FinancialEngine.todayISO()}.csv", csv, "text/csv")
              }
            },
            onQueryMovementsSql = { q, type, acc, cat, limit, offset ->
              vm.queryMovementsPageSql(q, type, acc, cat, limit, offset)
            },
            onAccountFilterChanged = { movementsAccountFilterId = it }
          )

          AppScreen.CHARTS -> ChartsScreen(
            state = state,
            onExportHtmlReport = { periodLabel, startDate, endDate, accountId ->
              vm.exportHtmlReportAsync(periodLabel, startDate, endDate, accountId) { html ->
                onSaveDocumentFile(
                  "Reporte_Ejecutivo_FlujoControl_${FinancialEngine.todayISO()}.html",
                  html,
                  "text/html"
                )
              }
            },
            onShareHtmlReport = { periodLabel, startDate, endDate, accountId ->
              vm.exportHtmlReportAsync(periodLabel, startDate, endDate, accountId) { html ->
                onShareDocumentFile(
                  "Reporte_Ejecutivo_FlujoControl_${FinancialEngine.todayISO()}.html",
                  html,
                  "text/html"
                )
              }
            },
            onExportHtmlWithHorizon = { periodLabel, startDate, endDate, accountId, customHorizonMonths ->
              vm.exportHtmlReportAsync(
                periodLabel = periodLabel,
                startDate = startDate,
                endDate = endDate,
                selectedAccountId = accountId,
                customHorizonMonths = customHorizonMonths
              ) { html ->
                onSaveDocumentFile(
                  "Reporte_Ejecutivo_FlujoControl_${FinancialEngine.todayISO()}.html",
                  html,
                  "text/html"
                )
              }
            },
            onShareHtmlWithHorizon = { periodLabel, startDate, endDate, accountId, customHorizonMonths ->
              vm.exportHtmlReportAsync(
                periodLabel = periodLabel,
                startDate = startDate,
                endDate = endDate,
                selectedAccountId = accountId,
                customHorizonMonths = customHorizonMonths
              ) { html ->
                onShareDocumentFile(
                  "Reporte_Ejecutivo_FlujoControl_${FinancialEngine.todayISO()}.html",
                  html,
                  "text/html"
                )
              }
            },
            onExportCsvReport = { filteredMovs ->
              vm.exportCsvAsync(filteredMovs) { csv ->
                onSaveDocumentFile(
                  "FlujoControl_Rango_${FinancialEngine.todayISO()}.csv",
                  csv,
                  "text/csv"
                )
              }
            },
            onShareCsvReport = { filteredMovs ->
              vm.exportCsvAsync(filteredMovs) { csv ->
                onShareDocumentFile(
                  "FlujoControl_Rango_${FinancialEngine.todayISO()}.csv",
                  csv,
                  "text/csv"
                )
              }
            },
            onEditMovement = { mov ->
              editingMovement = mov
              showMovementDialog = true
            }
          )

          AppScreen.BUDGET -> BudgetScreen(
            state = state,
            onSaveBudget = { cat, limit ->
              val existing = state.budgets.firstOrNull { it.category.equals(cat, ignoreCase = true) }
              if (existing != null) {
                val spec = DbChangeConfirmFactory.editBudget(
                  category = cat,
                  beforeLimitMxn = existing.monthlyLimitCents / 100.0,
                  afterLimitMxn = limit,
                  hideAmounts = state.hideAmountsOnHome
                ) {
                  vm.saveBudget(cat, limit)
                }
                if (spec != null) pendingDbConfirm = spec
              } else {
                vm.saveBudget(cat, limit)
              }
            },
            onSuggestBudgets = { vm.suggestBudgets() }
          )

          AppScreen.GOALS -> GoalsScreen(
            state = state,
            onNewGoal = {
              editingGoal = null
              showGoalDialog = true
            },
            onEditGoal = {
              editingGoal = it
              showGoalDialog = true
            },
            onDeleteGoal = { goalId ->
              val target = state.goals.firstOrNull { it.id == goalId }
              if (target != null) {
                pendingDbConfirm = DbChangeConfirmFactory.deleteGoal(
                  goal = target,
                  hideAmounts = state.hideAmountsOnHome
                ) {
                  vm.deleteGoal(goalId)
                }
              }
            },
            onDepositGoal = { depositGoalTarget = it },
            onCreateEmergencyFund = { vm.createEmergencyGoal(it) }
          )

          AppScreen.WISHLIST -> {
            val wishlistCtx = androidx.compose.ui.platform.LocalContext.current
            WishlistScreen(
              state = state,
              onRefreshRates = { vm.refreshExchangeRates(silent = false) },
              onOpenCurrencyHistory = { vm.navigateTo(AppScreen.CURRENCY_HISTORY) },
              onConvertToMxn = { amt, curr -> vm.convertToMxn(amt, curr) },
              onSaveItem = { saved ->
                val existing = state.wishlist.firstOrNull { it.id == saved.id }
                val applySave = {
                  val oldUrl = existing?.imageUrl?.trim()
                  val newUrl = saved.imageUrl?.trim()
                  if (!oldUrl.isNullOrBlank() && oldUrl != newUrl) {
                    val usedElsewhere = state.wishlist.any { it.id != saved.id && it.imageUrl?.trim() == oldUrl }
                    if (!usedElsewhere) {
                      com.example.domain.WishlistThumbnailCache.invalidateUrl(wishlistCtx, oldUrl)
                    }
                  }
                  vm.saveWishlistItem(saved)
                }
                if (existing != null) {
                  val spec = DbChangeConfirmFactory.editWishlistItem(
                    before = existing,
                    after = saved,
                    hideAmounts = state.hideAmountsOnHome,
                    onConfirm = applySave
                  )
                  if (spec != null) pendingDbConfirm = spec
                } else {
                  applySave()
                }
              },
              onDeleteItem = { itemId ->
                val target = state.wishlist.firstOrNull { it.id == itemId }
                if (target != null) {
                  pendingDbConfirm = DbChangeConfirmFactory.deleteWishlistItem(
                    item = target,
                    hideAmounts = state.hideAmountsOnHome
                  ) {
                    vm.deleteWishlistItem(itemId)
                  }
                }
              },
              onAcquireItem = { item, accId, mxnAmt -> vm.acquireWishlistItem(item, accId, mxnAmt) },
              onReopenItem = { vm.reopenWishlistItem(it) },
              onExportExcel = {
                vm.exportWishlistExcelAsync { fileName, bytes ->
                  onSaveBinaryDocumentFile(fileName, bytes, WishlistExcelExporter.XLSX_MIME_TYPE)
                }
              },
              linkImportState = importUiState,
              onOpenLinkImporter = { defaultType -> vm.openWishlistLinkImporter(defaultType = defaultType) },
              onCloseLinkImporter = { vm.closeWishlistLinkImporter() },
              onLinkImportInputChanged = { vm.updateWishlistImportInputText(it) },
              onLinkImportTypeChanged = { vm.updateWishlistImportTargetType(it) },
              onLinkImportPreorderDateChanged = { vm.updateWishlistImportPreorderDate(it) },
              onStartLinkFetch = { vm.startWishlistLinkFetch() },
              onCancelLinkFetch = { vm.cancelWishlistLinkFetch() },
              onUpdateImportDraft = { draftId, transform -> vm.updateWishlistImportDraft(draftId, transform) },
              onRemoveImportDraft = { vm.removeWishlistImportDraft(it) },
              onConfirmSaveImportBatch = { vm.confirmSaveWishlistImportBatch() },
              onOpenDraftWebView = { vm.openWishlistDraftWebView(it) },
              onCloseDraftWebView = { vm.closeWishlistDraftWebView() },
              onUseWebViewPageData = { draftId, pageUrl, html, cookieHeader, snapshot ->
                vm.applyWebViewPageToDraft(draftId, pageUrl, html, cookieHeader, snapshot)
              },
              getStoreCurrencyCookiesForUrl = { vm.getStoreCurrencyCookiesForUrl(it) },
              onForgetStoreCurrency = { vm.forgetStoreCurrencyForUrl(it) },
              resolveStoreWebViewMode = { pageUrl, draftCurrency ->
                vm.resolveWebViewModeForDraft(pageUrl, draftCurrency)
              },
              onSaveStoreWebViewMode = { pageUrl, mode ->
                vm.saveWebViewModeForUrl(pageUrl, mode)
              },
              onLinkImportFallbackModeChanged = { vm.updateWishlistImportFallbackMode(it) },
              onLinkImportAutoCaptureChanged = { vm.updateWishlistImportAutoCapture(it) },
              onStartBrowserQueue = { vm.startPendingBrowserCaptureQueue() },
              onOpenNextQueuedDraft = { vm.openNextQueuedBrowserDraft() },
              onSkipQueuedDraft = { vm.skipQueuedBrowserDraft(it) },
              onCancelBrowserQueue = { vm.cancelBrowserCaptureQueue() },
              onSyncCurrencyCookies = { pageUrl, cookieHeader ->
                vm.syncWebViewCurrencyCookies(pageUrl, cookieHeader)
              },
              renderLinkImportOverlayInline = false
            )
          }

          AppScreen.CURRENCY_HISTORY -> CurrencyMarketScreen(
            state = state,
            onBack = { vm.navigateTo(AppScreen.WISHLIST) },
            onRefreshLiveRates = { vm.refreshExchangeRates(silent = false) },
            onFetchHistory = { curr, period -> vm.fetchCurrencyHistory(curr, period) }
          )

          AppScreen.CALENDAR -> CalendarScreen(
            state = state,
            onConfirmObligation = { confirmingObligation = it },
            onEditObligation = {
              editingObligation = it
              obligationInitialDate = null
              showObligationDialog = true
            },
            onPayDebtAccount = { payDebtTarget = it },
            onNewObligationOnDate = { dateIso ->
              editingObligation = null
              obligationInitialDate = dateIso
              showObligationDialog = true
            },
            onOpenAccounts = { vm.navigateTo(AppScreen.ACCOUNTS) }
          )

          AppScreen.COACH -> CoachScreen(
            state = state,
            onNavigate = { vm.navigateTo(it) }
          )

          AppScreen.DATA -> DataScreen(
            state = state,
            onDownloadBackupJson = {
              vm.exportBackupJsonAsync { json ->
                onSaveDocumentFile(
                  "flujocontrol_respaldo_v3_${FinancialEngine.todayISO()}.json",
                  json,
                  "application/json"
                )
              }
            },
            onShareBackupJson = {
              vm.exportBackupJsonAsync { json ->
                onShareDocumentFile(
                  "flujocontrol_respaldo_v3_${FinancialEngine.todayISO()}.json",
                  json,
                  "application/json"
                )
              }
            },
            onDownloadEncryptedBackup = { passwordChars ->
              vm.exportEncryptedBackupAsync(passwordChars) { encryptedFlujo ->
                onSaveDocumentFile(
                  "flujocontrol_respaldo_v3_${FinancialEngine.todayISO()}.flujo",
                  encryptedFlujo,
                  "application/octet-stream"
                )
              }
            },
            onShareEncryptedBackup = { passwordChars ->
              vm.exportEncryptedBackupAsync(passwordChars) { encryptedFlujo ->
                onShareDocumentFile(
                  "flujocontrol_respaldo_v3_${FinancialEngine.todayISO()}.flujo",
                  encryptedFlujo,
                  "application/octet-stream"
                )
              }
            },
            onRestoreBackupJson = onPickBackupJsonFile,
            onConfirmPendingRestore = { vm.confirmPendingRestore() },
            onDismissPendingRestore = { vm.dismissPendingRestore() },
            onUndoLastRestore = { vm.undoLastRestore() },
            onExportCsv = {
              vm.exportCsvAsync { csv ->
                onSaveDocumentFile("flujocontrol_movimientos_${FinancialEngine.todayISO()}.csv", csv, "text/csv")
              }
            },
            onShareCsv = {
              vm.exportCsvAsync { csv ->
                onShareDocumentFile("flujocontrol_movimientos_${FinancialEngine.todayISO()}.csv", csv, "text/csv")
              }
            },
            onLoadDemo = { vm.loadDemo() },
            onResetAll = { vm.resetAll() },
            onExportEncryptedDatabase = onExportEncryptedDatabase,
            onImportEncryptedDatabase = onImportEncryptedDatabase
          )

          AppScreen.CATEGORY_MANAGER -> CategoryManagerScreen(
            accounts = state.accounts,
            categories = state.accountCategories,
            onBackToSettings = { vm.navigateTo(AppScreen.SETTINGS) },
            onAddCategory = { accId, name, type, icon -> vm.addAccountCategory(accId, name, type, icon) },
            onUpdateCategory = { cat, newName, newIcon, newType ->
              val spec = DbChangeConfirmFactory.editCategory(
                before = cat,
                newName = newName,
                newIcon = newIcon,
                newType = newType,
                accounts = state.accounts
              ) {
                vm.updateAccountCategory(cat, newName, newIcon, newType)
              }
              if (spec != null) pendingDbConfirm = spec
            },
            onDeleteCategory = { catId ->
              val target = state.accountCategories.firstOrNull { it.id == catId }
              if (target != null) {
                pendingDbConfirm = DbChangeConfirmFactory.deleteCategory(
                  category = target,
                  accounts = state.accounts
                ) {
                  vm.deleteAccountCategory(catId)
                }
              }
            },
            onMoveCategory = { cat, targetAccId -> vm.moveCategoryToAccount(cat, targetAccId) },
            onCopyCategory = { cat, targetAccId -> vm.copyCategoryToAccount(cat, targetAccId) },
            onResetDefaults = { acc -> vm.resetAccountCategoriesToDefault(acc) }
          )

          AppScreen.SETTINGS -> SettingsScreen(
            state = state,
            onToggleTheme = { vm.toggleTheme() },
            onSelectThemeColor = { vm.setThemeColor(it) },
            onSelectCustomThemeColor = { vm.setCustomThemeColor(it) },
            onSelectThemeMode = { vm.setThemeMode(it) },
            onToggleTelemetryBar = { vm.toggleTelemetryBar() },
            onToggleCurrencyBar = { vm.toggleCurrencyBar() },
            onToggleBannerCurrency = { vm.toggleBannerCurrency(it) },
            onSaveAiConfig = { userName, apiKey, model, priority, personalContext, provider ->
              vm.saveAiConfig(userName, apiKey, model, priority, personalContext, provider)
            },
            onSelectTokenSavingMode = { mode -> vm.setTokenSavingMode(mode) },
            onTestGeminiConnection = { apiKey, model, provider, cb ->
              vm.testGeminiConnection(apiKey, model, provider, cb)
            },
            onDeleteProviderKey = { vm.deleteAiProviderKey(it) },
            onClearAllAiKeys = { vm.clearAllAiKeys() },
            onToggleHideNotificationAmounts = { vm.setHideNotificationAmounts(it) },
            onToggleBiometricLock = { vm.setBiometricLockEnabled(it) },
            onSelectBiometricTimeout = { vm.setBiometricTimeoutMinutes(it) },
            onToggleHideInRecents = { vm.setHideInRecentsEnabled(it) },
            onToggleHideAmountsOnHome = { vm.setHideAmountsOnHome(it) },
            onToggleAutoBackup = { vm.setAutoBackupEnabled(it) },
            onSelectAutoBackupFrequency = { vm.setAutoBackupFrequency(it) },
            onPickAutoBackupFolder = onPickAutoBackupFolder,
            onClearAutoBackupFolder = { vm.setAutoBackupFolderTreeUri(null) },
            onDismissEnvironmentWarning = { vm.dismissEnvironmentWarning() },
            onOpenCategoryManager = { vm.navigateTo(AppScreen.CATEGORY_MANAGER) },
            onTestImmediateNotification = onTestNotification,
            onAlertUpcoming7Days = onAlertUpcoming7Days,
            onScheduleNotification = onScheduleNotification,
            onUpdateDefaultReminderConfig = { days, hour, applyAll ->
              vm.updateDefaultReminderConfig(days, hour, applyAll)
            },
            onToggleObligationReminder = { ob -> vm.toggleObligationReminder(ob) },
            onSyncAllObligationReminders = { onSyncObligationReminders(state.obligations) },
            onToggleRequireBatteryNotLow = { vm.setRequireBatteryNotLow(it) },
            onToggleQuickAddNotification = { enabled ->
              onToggleQuickAddNotification(enabled)
            },
            onSelectQuickAddExpenseAccount = { vm.setQuickAddExpenseAccount(it) },
            onSelectQuickAddIncomeAccount = { vm.setQuickAddIncomeAccount(it) },
            onSelectQuickAddTransferPair = { fromId, toId -> vm.setQuickAddTransferPair(fromId, toId) },
            onSelectWidgetSkin = { skin -> vm.setWidgetSkin(skin) },
            onUpdateCustomWidgetThemePart = { part, hex -> vm.setCustomWidgetThemePart(part, hex) },
            onResetCustomWidgetTheme = { vm.resetCustomWidgetTheme() },
            onToggleAppLogDebug = { debugEnabled -> vm.setAppLogDebugEnabled(debugEnabled) },
            onSaveAiConfigWithContext = { userName, apiKey, model, priority, personalContext, provider, contextMode, ctxIncludeAccountNames, ctxIncludeBalances, ctxIncludeMovements, ctxMovementsLimit, ctxIncludeObligations, ctxIncludeGoals ->
              vm.saveAiConfig(
                userName = userName,
                apiKey = apiKey,
                model = model,
                priority = priority,
                personalContext = personalContext,
                provider = provider,
                contextMode = contextMode,
                ctxIncludeAccountNames = ctxIncludeAccountNames,
                ctxIncludeBalances = ctxIncludeBalances,
                ctxIncludeMovements = ctxIncludeMovements,
                ctxMovementsLimit = ctxMovementsLimit,
                ctxIncludeObligations = ctxIncludeObligations,
                ctxIncludeGoals = ctxIncludeGoals
              )
            },
            onExportAiContext = { fileName, content ->
              onSaveDocumentFile(fileName, content, "text/plain")
            },
            onOpenDataScreen = { vm.navigateTo(AppScreen.DATA) },
            onManualBackupJson = {
              vm.exportBackupJsonAsync { json ->
                onSaveDocumentFile(
                  "flujocontrol_respaldo_v3_${FinancialEngine.todayISO()}.json",
                  json,
                  "application/json"
                )
              }
            },
            onRestoreBackupFile = onPickBackupJsonFile,
            onExportCsv = {
              vm.exportCsvAsync { csv ->
                onSaveDocumentFile("flujocontrol_movimientos_${FinancialEngine.todayISO()}.csv", csv, "text/csv")
              }
            },
            onExportEncryptedDatabase = onExportEncryptedDatabase,
            onImportEncryptedDatabase = onImportEncryptedDatabase
          )
                  }
                }
              }
            }
          }
        }
      }
    }

    // Vía A: Importador y navegador de tienda como overlay a pantalla completa dentro de la Activity
    // (sin ventana Dialog separada), con los insets reales sin consumir por el Scaffold interior.
    AnimatedVisibility(
      visible = importUiState.isOpen,
      enter = fadeIn(),
      exit = fadeOut()
    ) {
      WishlistLinkImportDialog(
        state = importUiState,
        existingStores = availableWishlistStores,
        onConvertToMxn = { amt, curr -> vm.convertToMxn(amt, curr) },
        onDismiss = { vm.closeWishlistLinkImporter() },
        onInputChanged = { vm.updateWishlistImportInputText(it) },
        onTypeChanged = { vm.updateWishlistImportTargetType(it) },
        onPreorderDateChanged = { vm.updateWishlistImportPreorderDate(it) },
        onStartFetch = { vm.startWishlistLinkFetch() },
        onCancelFetch = { vm.cancelWishlistLinkFetch() },
        onUpdateDraft = { draftId, transform -> vm.updateWishlistImportDraft(draftId, transform) },
        onRemoveDraft = { vm.removeWishlistImportDraft(it) },
        onConfirmSave = { vm.confirmSaveWishlistImportBatch() },
        onOpenDraftWebView = { vm.openWishlistDraftWebView(it) },
        onCloseDraftWebView = { vm.closeWishlistDraftWebView() },
        onUseWebViewPageData = { draftId, pageUrl, html, cookieHeader, snapshot ->
          vm.applyWebViewPageToDraft(draftId, pageUrl, html, cookieHeader, snapshot)
        },
        getStoreCurrencyCookiesForUrl = { vm.getStoreCurrencyCookiesForUrl(it) },
        onForgetStoreCurrency = { vm.forgetStoreCurrencyForUrl(it) },
        resolveStoreWebViewMode = { pageUrl, draftCurrency ->
          vm.resolveWebViewModeForDraft(pageUrl, draftCurrency)
        },
        onSaveStoreWebViewMode = { pageUrl, mode ->
          vm.saveWebViewModeForUrl(pageUrl, mode)
        },
        onFallbackModeChanged = { vm.updateWishlistImportFallbackMode(it) },
        onAutoCaptureChanged = { vm.updateWishlistImportAutoCapture(it) },
        onStartBrowserQueue = { vm.startPendingBrowserCaptureQueue() },
        onOpenNextQueuedDraft = { vm.openNextQueuedBrowserDraft() },
        onSkipQueuedDraft = { vm.skipQueuedBrowserDraft(it) },
        onCancelBrowserQueue = { vm.cancelBrowserCaptureQueue() },
        onSyncCurrencyCookies = { pageUrl, cookieHeader ->
          vm.syncWebViewCurrencyCookies(pageUrl, cookieHeader)
        },
        bottomSystemInset = importerSafeInsets.measuredBottom,
        topSystemInset = importerSafeInsets.top,
        startSystemInset = importerSafeInsets.start,
        endSystemInset = importerSafeInsets.end
      )
    }
  }

  // --- DIALOGS ---

  if (showAccountDialog) {
    AccountFormDialog(
      initialAccount = editingAccount,
      accountCategories = state.accountCategories,
      onDismiss = { showAccountDialog = false },
      onSave = { acc, isNew, autoSync, syncCat, syncCutoff ->
        val existing = if (!isNew) editingAccount ?: state.accounts.firstOrNull { it.id == acc.id } else null
        if (existing != null) {
          val spec = DbChangeConfirmFactory.editAccount(
            before = existing,
            after = acc,
            hideAmounts = state.hideAmountsOnHome
          ) {
            vm.saveAccount(acc, isNew, autoSync, syncCat, syncCutoff)
          }
          if (spec != null) pendingDbConfirm = spec
        } else {
          vm.saveAccount(acc, isNew, autoSync, syncCat, syncCutoff)
        }
      },
      onAddCategory = { accId, name, type, icon -> vm.addAccountCategory(accId, name, type, icon) },
      onDeleteCategory = { catId ->
        val target = state.accountCategories.firstOrNull { it.id == catId }
        if (target != null) {
          pendingDbConfirm = DbChangeConfirmFactory.deleteCategory(
            category = target,
            accounts = state.accounts
          ) {
            vm.deleteAccountCategory(catId)
          }
        }
      }
    )
  }

  payDebtTarget?.let { debtAcc ->
    PayCardDialog(
      debtAccount = debtAcc,
      liquidAccounts = liquidAccounts,
      accountCategories = state.accountCategories,
      obligations = state.obligations,
      onDismiss = { payDebtTarget = null },
      onPay = { fromId, toId, amt, date, cat -> vm.payCard(fromId, toId, amt, date, cat) }
    )
  }

  adjustBalanceTarget?.let { acc ->
    AdjustBalanceDialog(
      account = acc,
      onDismiss = { adjustBalanceTarget = null },
      onAdjust = { targetAcc, realBal ->
        val spec = DbChangeConfirmFactory.adjustAccountBalance(
          account = targetAcc,
          newBalanceMxn = realBal,
          hideAmounts = state.hideAmountsOnHome
        ) {
          vm.adjustAccountBalance(targetAcc, realBal)
        }
        if (spec != null) pendingDbConfirm = spec
      }
    )
  }

  if (showObligationDialog) {
    ObligationFormDialog(
      initialObligation = editingObligation,
      accounts = state.accounts,
      accountCategories = state.accountCategories,
      initialDate = obligationInitialDate,
      defaultReminderDaysBefore = state.defaultReminderDaysBefore,
      defaultReminderHour = state.defaultReminderHour,
      onAddCategory = { accId, name, type, icon -> vm.addAccountCategory(accId, name, type, icon) },
      onDismiss = {
        showObligationDialog = false
        obligationInitialDate = null
      },
      onSave = { savedOb ->
        val existing = editingObligation ?: state.obligations.firstOrNull { it.id == savedOb.id }
        if (existing != null) {
          val spec = DbChangeConfirmFactory.editObligation(
            before = existing,
            after = savedOb,
            accounts = state.accounts,
            hideAmounts = state.hideAmountsOnHome
          ) {
            vm.saveObligation(savedOb)
            if (savedOb.reminderEnabled) {
              onSyncObligationReminders(listOf(savedOb))
            }
          }
          if (spec != null) pendingDbConfirm = spec
        } else {
          vm.saveObligation(savedOb)
          if (savedOb.reminderEnabled) {
            onSyncObligationReminders(listOf(savedOb))
          }
        }
      }
    )
  }

  confirmingObligation?.let { ob ->
    ConfirmObligationDialog(
      obligation = ob,
      accounts = state.accounts,
      accountCategories = state.accountCategories,
      onDismiss = { confirmingObligation = null },
      onConfirm = { targetOb, accId, chosenCat, editedAmt ->
        vm.confirmObligation(targetOb, accId, chosenCat, amountOverride = editedAmt)
      }
    )
  }

  if (showMovementDialog) {
    MovementFormDialog(
      accounts = state.accounts,
      accountCategories = state.accountCategories,
      initialMovement = editingMovement,
      activeAccountFilterId = activeContextAccountFilterId,
      lastUsedAccountId = state.lastMovementAccountId,
      onDismiss = {
        showMovementDialog = false
        editingMovement = null
      },
      onDeleteMovement = { movId ->
        val target = editingMovement ?: state.movements.firstOrNull { it.id == movId }
        if (target != null) {
          pendingDbConfirm = DbChangeConfirmFactory.deleteMovement(
            movement = target,
            accounts = state.accounts,
            hideAmounts = state.hideAmountsOnHome
          ) {
            vm.deleteMovement(movId)
          }
        }
      },
      onSaveMovementWithTime = { date, time, type, amount, accountId, toAccountId, title, category ->
        val currentEditing = editingMovement
        if (currentEditing != null) {
          val spec = DbChangeConfirmFactory.editMovement(
            before = currentEditing,
            newDate = date,
            newTime = time,
            newType = type,
            newAmountMxn = amount,
            newAccountId = accountId,
            newToAccountId = toAccountId,
            newTitle = title,
            newCategory = category,
            accounts = state.accounts,
            hideAmounts = state.hideAmountsOnHome
          ) {
            vm.updateMovement(
              movementId = currentEditing.id,
              date = date,
              type = type,
              amount = amount,
              accountId = accountId,
              toAccountId = toAccountId,
              title = title,
              category = category,
              time = time,
              updateTimeExplicitly = true
            )
          }
          if (spec != null) pendingDbConfirm = spec
        } else {
          vm.addMovement(
            date = date,
            type = type,
            amount = amount,
            accountId = accountId,
            toAccountId = toAccountId,
            title = title,
            category = category,
            time = time
          )
        }
      }
    )
  }

  if (showGoalDialog) {
    GoalFormDialog(
      initialGoal = editingGoal,
      liquidAccounts = liquidAccounts,
      onDismiss = { showGoalDialog = false },
      onSave = { goal, sourceAccountId ->
        val existing = editingGoal ?: state.goals.firstOrNull { it.id == goal.id }
        if (existing != null) {
          val spec = DbChangeConfirmFactory.editGoal(
            before = existing,
            after = goal,
            hideAmounts = state.hideAmountsOnHome
          ) {
            vm.saveGoal(goal, sourceAccountId)
          }
          if (spec != null) pendingDbConfirm = spec
        } else {
          vm.saveGoal(goal, sourceAccountId)
        }
      }
    )
  }

  depositGoalTarget?.let { goal ->
    DepositGoalDialog(
      goal = goal,
      liquidAccounts = liquidAccounts,
      onDismiss = { depositGoalTarget = null },
      onDeposit = { targetGoal, fromAccId, amt -> vm.depositToGoal(targetGoal, fromAccId, amt) }
    )
  }

  pendingDbConfirm?.let { spec ->
    ConfirmDbChangeDialog(
      spec = spec,
      onDismiss = { pendingDbConfirm = null }
    )
  }
}

@Composable
internal fun NativeTopBar(
  liquid: Double,
  debt: Double,
  liquidCents: Cents? = null,
  debtCents: Cents? = null,
  hideAmounts: Boolean = false,
  isDarkTheme: Boolean,
  showTelemetryBar: Boolean,
  showCurrencyBar: Boolean,
  visibleBannerCurrencies: Set<String> = com.example.domain.ExchangeRateRepository.DEFAULT_BANNER_CURRENCIES,
  exchangeRates: com.example.viewmodel.ExchangeRatesState,
  unreadNotificationsCount: Int = 0,
  onRefreshRates: () -> Unit,
  onOpenCurrencyHistory: () -> Unit,
  onOpenDrawer: () -> Unit,
  onOpenCopilot: () -> Unit,
  onOpenNotifications: () -> Unit = {},
  onToggleTheme: () -> Unit,
  onNewMovement: () -> Unit
) {
  val density = LocalDensity.current
  val badgeText = HomePrivacyAndSummaryFormatter.formatUnreadBellBadge(unreadNotificationsCount)
  val effectiveLiquidCents = liquidCents ?: liquid.toCents()
  val effectiveDebtCents = debtCents ?: debt.toCents()
  val liquidPill = remember(effectiveLiquidCents, hideAmounts) {
    HomePrivacyAndSummaryFormatter.buildSummaryPillContent("DISPONIBLE HOY", effectiveLiquidCents, hideAmounts)
  }
  val debtPill = remember(effectiveDebtCents, hideAmounts) {
    HomePrivacyAndSummaryFormatter.buildSummaryPillContent("DEUDAS", effectiveDebtCents, hideAmounts)
  }

  Surface(
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
  ) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
      val isWideTopBar = maxWidth >= 520.dp
      val rightActionsWidthDp = if (isWideTopBar) 268f else 144f
      val availableTitleDp = (maxWidth.value - 16f - 48f - 4f - rightActionsWidthDp).coerceAtLeast(80f)
      val (brandTitle, brandFontSp) = HomePrivacyAndSummaryFormatter.resolveTopBarBrandTitle(
        availableWidthDp = availableTitleDp,
        fontScale = density.fontScale
      )
      val summaryPillWidthDp = ((maxWidth.value - 16f - 4f - 8f) / 2f).coerceAtLeast(80f)

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .statusBarsPadding()
          .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        // Row 1: Menu + Título completo + Acciones fijas con la Campana en la esquina superior derecha
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f)
          ) {
            IconButton(
              onClick = onOpenDrawer,
              modifier = Modifier
                .size(48.dp)
                .testTag("open_drawer_button")
            ) {
              Icon(Icons.Default.Menu, contentDescription = stringResource(R.string.cd_open_drawer))
            }
            Text(
              text = brandTitle,
              fontSize = brandFontSp.sp,
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1,
              softWrap = false,
              overflow = TextOverflow.Clip,
              modifier = Modifier
                .weight(1f)
                .testTag("topbar_brand_title")
            )
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(0.dp)
          ) {
            IconButton(
              onClick = onOpenCopilot,
              modifier = Modifier
                .size(48.dp)
                .testTag("topbar_copilot_btn")
            ) {
              Icon(
                Icons.Default.AutoAwesome,
                contentDescription = "Copiloto IA",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(19.dp)
              )
            }
            IconButton(
              onClick = onToggleTheme,
              modifier = Modifier
                .size(48.dp)
                .testTag("topbar_theme_toggle_btn")
            ) {
              Icon(
                imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                contentDescription = stringResource(R.string.cd_toggle_theme),
                modifier = Modifier.size(19.dp)
              )
            }
            IconButton(
              onClick = onOpenNotifications,
              modifier = Modifier
                .size(48.dp)
                .testTag("topbar_notifications_bell_btn")
            ) {
              BadgedBox(
                badge = {
                  if (badgeText != null) {
                    Badge(
                      containerColor = RoseAccent,
                      contentColor = Color.White,
                      modifier = Modifier.testTag("topbar_notifications_badge")
                    ) {
                      Text(
                        text = badgeText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                      )
                    }
                  }
                }
              ) {
                Icon(
                  Icons.Default.Notifications,
                  contentDescription = stringResource(R.string.cd_notifications_bell),
                  tint = if (unreadNotificationsCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(21.dp)
                )
              }
            }
            if (isWideTopBar) {
              Spacer(modifier = Modifier.width(4.dp))
              Button(
                onClick = onNewMovement,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                  containerColor = MaterialTheme.colorScheme.primary,
                  contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                  .height(48.dp)
                  .testTag("topbar_new_movement_btn")
              ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                  text = "Movimiento",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  softWrap = false
                )
              }
            }
          }
        }

        // Row 2: Píldoras de resumen en 2 líneas (etiqueta arriba, monto íntegro con centavos y dígitos tabulares abajo)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max)
            .padding(horizontal = 2.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          SummaryTopPill(
            pill = liquidPill,
            accentColor = EmeraldAccent,
            availableWidthDp = summaryPillWidthDp,
            testTag = "topbar_pill_liquid",
            amountTestTag = "topbar_pill_liquid_amount",
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight()
          )
          SummaryTopPill(
            pill = debtPill,
            accentColor = RoseAccent,
            availableWidthDp = summaryPillWidthDp,
            testTag = "topbar_pill_debt",
            amountTestTag = "topbar_pill_debt_amount",
            modifier = Modifier
              .weight(1f)
              .fillMaxHeight()
          )
        }

        // Row 3: Ultra-Compact Isolated Real-Time Telemetry Strip
        if (showTelemetryBar) {
          TelemetryStrip()
        }

        // Row 4: Slim Real-Time Currency Market Banner (USD, 100 JPY, EUR, HK$ -> MXN)
        if (showCurrencyBar && visibleBannerCurrencies.any { it in com.example.domain.ExchangeRateRepository.BANNER_SUPPORTED_CURRENCIES }) {
          CurrencyTickerStrip(
            rates = exchangeRates,
            visibleCurrencies = visibleBannerCurrencies,
            onRefresh = onRefreshRates,
            onOpenCurrencyHistory = onOpenCurrencyHistory
          )
        }
      }
    }
  }
}

@Composable
private fun SummaryTopPill(
  pill: HomePrivacyAndSummaryFormatter.SummaryPillContent,
  accentColor: Color,
  availableWidthDp: Float,
  testTag: String,
  amountTestTag: String,
  modifier: Modifier = Modifier
) {
  Surface(
    modifier = modifier.testTag(testTag),
    shape = RoundedCornerShape(10.dp),
    color = accentColor.copy(alpha = 0.12f),
    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .fillMaxHeight()
        .padding(horizontal = 10.dp, vertical = 6.dp),
      contentAlignment = Alignment.CenterStart
    ) {
      val initialSp = HomePrivacyAndSummaryFormatter.resolvePillAmountFontSizeSp(
        amountText = pill.amountText,
        availableWidthDp = availableWidthDp
      )
      var fittedFontSp by remember(pill.amountText, availableWidthDp) {
        mutableFloatStateOf(initialSp)
      }
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
      ) {
        Text(
          text = pill.label,
          fontSize = 10.sp,
          letterSpacing = 0.4.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          softWrap = false,
          overflow = TextOverflow.Clip
        )
        Text(
          text = pill.amountText,
          style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
          fontSize = fittedFontSp.sp,
          lineHeight = (fittedFontSp + 3f).sp,
          fontWeight = FontWeight.ExtraBold,
          color = accentColor,
          maxLines = 1,
          softWrap = false,
          overflow = TextOverflow.Clip,
          onTextLayout = { result ->
            if (result.didOverflowWidth && fittedFontSp > 9.5f) {
              fittedFontSp = (fittedFontSp - 0.5f).coerceAtLeast(9.5f)
            }
          },
          modifier = Modifier.testTag(amountTestTag)
        )
      }
    }
  }
}

private fun screenIcon(screen: AppScreen): ImageVector = when (screen) {
  AppScreen.DASHBOARD -> Icons.Default.Dashboard
  AppScreen.AICOPILOT -> Icons.Default.AutoAwesome
  AppScreen.ACCOUNTS -> Icons.Default.CreditCard
  AppScreen.OBLIGATIONS -> Icons.Default.EventRepeat
  AppScreen.NOTIFICATIONS -> Icons.Default.Notifications
  AppScreen.MOVEMENTS -> Icons.Default.ReceiptLong
  AppScreen.CHARTS -> Icons.Default.BarChart
  AppScreen.BUDGET -> Icons.Default.PieChart
  AppScreen.GOALS -> Icons.Default.Savings
  AppScreen.WISHLIST -> Icons.Default.ShoppingBag
  AppScreen.CURRENCY_HISTORY -> Icons.Default.CurrencyExchange
  AppScreen.CALENDAR -> Icons.Default.CalendarMonth
  AppScreen.COACH -> Icons.Default.Psychology
  AppScreen.CATEGORY_MANAGER -> Icons.Default.Category
  AppScreen.DATA -> Icons.Default.Storage
  AppScreen.SETTINGS -> Icons.Default.Settings
}
