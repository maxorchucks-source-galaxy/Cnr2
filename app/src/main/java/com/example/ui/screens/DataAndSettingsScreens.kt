package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent
import android.widget.Toast
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import com.example.QuickAddNotificationManager
import com.example.ReminderNotificationWorker
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.data.local.AccountCategoryEntity
import com.example.data.local.AccountEntity
import com.example.data.local.ObligationEntity
import com.example.data.security.AppLogger
import com.example.data.security.EncryptedBackupCodec
import com.example.domain.FinancialEngine
import com.example.domain.FinancialEnums
import com.example.domain.HomePrivacyAndSummaryFormatter
import com.example.ui.components.FlujoAccountDropdownSelector
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.components.FlujoOptionDropdownSelector
import com.example.ui.components.FlujoSafeModalDialog
import com.example.ui.components.IconMapper
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.HueSpectrumColors
import com.example.ui.theme.M3ThemePalettes
import com.example.ui.theme.RoseAccent
import com.example.ui.theme.VioletAccent
import com.example.ui.theme.buildFlujoM3ColorScheme
import com.example.viewmodel.FlujoUiState
import com.example.widget.WidgetCustomThemeColors
import com.example.widget.WidgetPreferences
import com.example.widget.WidgetSkin
import com.example.widget.WidgetThemePart
import kotlin.math.roundToInt

@Composable
fun DataScreen(
  state: FlujoUiState,
  onDownloadBackupJson: () -> Unit,
  onShareBackupJson: () -> Unit = {},
  onDownloadEncryptedBackup: (password: String) -> Unit = {},
  onShareEncryptedBackup: (password: String) -> Unit = {},
  onRestoreBackupJson: () -> Unit,
  onConfirmPendingRestore: () -> Unit = {},
  onDismissPendingRestore: () -> Unit = {},
  onUndoLastRestore: () -> Unit = {},
  onExportCsv: () -> Unit,
  onShareCsv: () -> Unit = {},
  onLoadDemo: () -> Unit,
  onResetAll: () -> Unit,
  onExportEncryptedDatabase: ((CharArray) -> Unit)? = null,
  onImportEncryptedDatabase: (() -> Unit)? = null
) {
  var showResetConfirm by remember { mutableStateOf(false) }
  var showPlaintextWarningDialog by remember { mutableStateOf(false) }
  var plaintextShareMode by remember { mutableStateOf(false) }
  var showEncryptedExportDialog by remember { mutableStateOf(false) }
  var encryptedShareMode by remember { mutableStateOf(false) }
  var exportPassword by remember { mutableStateOf("") }
  var exportPasswordConfirm by remember { mutableStateOf("") }
  var showExportPassword by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    // 1. HEADER & SQLITE TABLE STATS
    item {
      FlujoAmoledCard(
        borderColor = EmeraldAccent.copy(alpha = 0.55f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Box(
              modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(EmeraldAccent.copy(alpha = 0.16f)),
              contentAlignment = Alignment.Center
            ) {
              Icon(Icons.Default.Storage, contentDescription = null, tint = EmeraldAccent)
            }
            Column {
              Text(
                text = "Respaldo Cifrado (.flujo) y Base de Datos SQLCipher",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
              )
              Text(
                text = "7 tablas relacionales cifradas con AES-256 • Compatible con formato v3",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            DbStatChip("Cuentas", state.accounts.size, BluePrimaryDark)
            DbStatChip("Categorías", state.accountCategories.size, VioletAccent)
            DbStatChip("Movimientos", state.movements.size, EmeraldAccent)
            DbStatChip("Pagos prog.", state.obligations.size, AmberAccent)
            DbStatChip("Presupuestos", state.budgets.size, BluePrimaryDark)
            DbStatChip("Metas", state.goals.size, EmeraldAccent)
            DbStatChip("Preventas/Deseos", state.wishlist.size, AmberAccent)
          }
        }
      }
    }

    // 2. ENCRYPTED (.FLUJO) & JSON V3 BACKUP & RESTORE CARD
    item {
      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Text(
            text = "Copia de Seguridad Cifrada (.flujo) y Restauración",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 15.sp
          )
          Text(
            text = "Se recomienda exportar en formato cifrado .flujo (AES-256-GCM + PBKDF2-HMAC-SHA256 + HMAC de integridad) protegido con contraseña.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Button(
              onClick = {
                exportPassword = ""
                exportPasswordConfirm = ""
                encryptedShareMode = false
                showEncryptedExportDialog = true
              },
              colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("download_encrypted_backup_button")
            ) {
              Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Exportar .flujo", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }

            OutlinedButton(
              onClick = {
                exportPassword = ""
                exportPasswordConfirm = ""
                encryptedShareMode = true
                showEncryptedExportDialog = true
              },
              modifier = Modifier
                .height(48.dp)
                .testTag("share_encrypted_backup_button")
            ) {
              Icon(Icons.Default.Share, contentDescription = "Compartir respaldo cifrado (.flujo)", modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Compartir", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedButton(
              onClick = {
                plaintextShareMode = false
                showPlaintextWarningDialog = true
              },
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("download_backup_json_button")
            ) {
              Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Exportar JSON", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }

            OutlinedButton(
              onClick = {
                plaintextShareMode = true
                showPlaintextWarningDialog = true
              },
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("share_backup_button")
            ) {
              Icon(Icons.Default.Share, contentDescription = "Compartir respaldo sin selector", modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Compartir respaldo", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
          }

          OutlinedButton(
            onClick = onRestoreBackupJson,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("restore_backup_json_button")
          ) {
            Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Restaurar respaldo (.flujo o .json)", fontWeight = FontWeight.Bold)
          }

          if (state.securitySettings.canUndoLastRestore) {
            OutlinedButton(
              onClick = onUndoLastRestore,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("undo_last_restore_button")
            ) {
              Icon(Icons.Default.Undo, contentDescription = null, tint = AmberAccent, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("Deshacer última restauración", fontWeight = FontWeight.Bold, color = AmberAccent)
            }
          }
        }
      }
    }

    if (onExportEncryptedDatabase != null || onImportEncryptedDatabase != null) {
      item {
        PortableEncryptedDatabaseCard(
          onExportEncryptedDatabase = onExportEncryptedDatabase,
          onImportEncryptedDatabase = onImportEncryptedDatabase
        )
      }
    }

    // 3. CSV EXPORT, DEMO DATA & RESET
    item {
      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Text(
            text = "Exportación CSV Segura y Herramientas de Datos",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 15.sp
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedButton(
              onClick = onExportCsv,
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("export_csv_data_button")
            ) {
              Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Exportar CSV", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
              onClick = onShareCsv,
              modifier = Modifier
                .height(48.dp)
                .testTag("share_csv_data_button")
            ) {
              Icon(Icons.Default.Share, contentDescription = "Compartir CSV", modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Compartir", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
          }

          OutlinedButton(
            onClick = onLoadDemo,
            modifier = Modifier.fillMaxWidth()
          ) {
            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Cargar Datos Demo de ejemplo")
          }

          HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

          Button(
            onClick = { showResetConfirm = true },
            colors = ButtonDefaults.buttonColors(containerColor = RoseAccent, contentColor = Color.White),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("reset_database_button")
          ) {
            Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Reiniciar base de datos en cero", fontWeight = FontWeight.Bold)
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(72.dp)) }
  }

  if (showEncryptedExportDialog) {
    val strength = EncryptedBackupCodec.evaluatePasswordStrength(exportPassword)
    val passwordsMatch = exportPassword.length >= 8 && exportPassword == exportPasswordConfirm
    val strengthColor = when (strength) {
      EncryptedBackupCodec.PasswordStrength.STRONG,
      EncryptedBackupCodec.PasswordStrength.VERY_STRONG -> EmeraldAccent
      EncryptedBackupCodec.PasswordStrength.MEDIUM -> AmberAccent
      else -> RoseAccent
    }

    AlertDialog(
      onDismissRequest = { showEncryptedExportDialog = false },
      title = { Text("Cifrar respaldo (.flujo)", fontWeight = FontWeight.ExtraBold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            "Ingresa una contraseña de al menos 8 caracteres para cifrar tu copia de seguridad con AES-256-GCM.",
            fontSize = 12.sp
          )
          OutlinedTextField(
            value = exportPassword,
            onValueChange = { exportPassword = it },
            label = { Text("Contraseña (mín. 8 caracteres)") },
            visualTransformation = if (showExportPassword) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
          )
          OutlinedTextField(
            value = exportPasswordConfirm,
            onValueChange = { exportPasswordConfirm = it },
            label = { Text("Confirmar contraseña") },
            visualTransformation = if (showExportPassword) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = "Fortaleza: ${strength.label}",
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = strengthColor
            )
            TextButton(onClick = { showExportPassword = !showExportPassword }) {
              Text(if (showExportPassword) "Ocultar" else "Mostrar", fontSize = 11.sp)
            }
          }
        }
      },
      confirmButton = {
        Button(
          enabled = passwordsMatch,
          onClick = {
            val pwd = exportPassword
            showEncryptedExportDialog = false
            if (encryptedShareMode) {
              onShareEncryptedBackup(pwd)
            } else {
              onDownloadEncryptedBackup(pwd)
            }
          }
        ) {
          Text(if (encryptedShareMode) "Compartir .flujo" else "Exportar .flujo")
        }
      },
      dismissButton = {
        TextButton(onClick = { showEncryptedExportDialog = false }) {
          Text("Cancelar")
        }
      }
    )
  }

  if (showPlaintextWarningDialog) {
    AlertDialog(
      onDismissRequest = { showPlaintextWarningDialog = false },
      title = { Text("Advertencia: Respaldo sin cifrar", fontWeight = FontWeight.ExtraBold) },
      text = {
        Text(
          "Este archivo .json no está cifrado y contiene tus saldos, cuentas y movimientos en texto plano. Cualquier aplicación con acceso al archivo podrá leerlo. ¿Deseas ${if (plaintextShareMode) "compartirlo" else "exportarlo"} sin cifrar de todos modos?"
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showPlaintextWarningDialog = false
            if (plaintextShareMode) {
              onShareBackupJson()
            } else {
              onDownloadBackupJson()
            }
          },
          colors = ButtonDefaults.buttonColors(containerColor = AmberAccent, contentColor = Color.Black)
        ) {
          Text(
            if (plaintextShareMode) "Compartir JSON sin cifrar" else "Exportar JSON sin cifrar",
            fontWeight = FontWeight.Bold
          )
        }
      },
      dismissButton = {
        TextButton(onClick = { showPlaintextWarningDialog = false }) {
          Text("Cancelar")
        }
      }
    )
  }

  state.pendingBackupPreview?.let { preview ->
    AlertDialog(
      onDismissRequest = onDismissPendingRestore,
      title = { Text("Confirmar restauración de respaldo", fontWeight = FontWeight.ExtraBold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Origen: ${preview.sourceLabel}", fontWeight = FontWeight.Bold, fontSize = 12.sp)
          Text("Titular: ${preview.userName}", fontSize = 12.sp)
          Text(
            "Resumen validado:\n" +
              "• Cuentas: ${preview.accountsCount}\n" +
              "• Categorías: ${preview.categoriesCount}\n" +
              "• Movimientos: ${preview.movementsCount}\n" +
              "• Pagos programados: ${preview.obligationsCount}\n" +
              "• Presupuestos: ${preview.budgetsCount}\n" +
              "• Metas: ${preview.goalsCount}\n" +
              "• Preventas / Deseos: ${preview.wishlistCount}",
            fontSize = 12.sp
          )
          Text(
            "Esta acción reemplazará los datos actuales. Se guardará automáticamente un respaldo interno para que puedas usar «Deshacer última restauración» si lo necesitas.",
            fontSize = 11.sp,
            color = AmberAccent
          )
        }
      },
      confirmButton = {
        Button(
          onClick = onConfirmPendingRestore,
          colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White)
        ) {
          Text("Confirmar y restaurar", fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        TextButton(onClick = onDismissPendingRestore) {
          Text("Cancelar")
        }
      }
    )
  }

  if (showResetConfirm) {
    AlertDialog(
      onDismissRequest = { showResetConfirm = false },
      title = { Text("¿Reiniciar toda la base de datos?", fontWeight = FontWeight.Bold) },
      text = {
        Text("Esta acción eliminará todas las cuentas, movimientos, pagos programados, metas y preventas actuales. Se recomienda descargar primero un respaldo cifrado (.flujo).")
      },
      confirmButton = {
        Button(
          onClick = {
            showResetConfirm = false
            onResetAll()
          },
          colors = ButtonDefaults.buttonColors(containerColor = RoseAccent, contentColor = Color.White)
        ) {
          Text("Sí, borrar todo")
        }
      },
      dismissButton = {
        TextButton(onClick = { showResetConfirm = false }) {
          Text("Cancelar")
        }
      }
    )
  }
}

@Composable
private fun DbStatChip(label: String, count: Int, color: Color) {
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = color.copy(alpha = 0.16f),
    border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      Text(count.toString(), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = color)
      Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun PortableEncryptedDatabaseCard(
  onExportEncryptedDatabase: ((CharArray) -> Unit)? = null,
  onImportEncryptedDatabase: (() -> Unit)? = null
) {
  var showExportDialog by remember { mutableStateOf(false) }
  var password by remember { mutableStateOf("") }
  var passwordConfirm by remember { mutableStateOf("") }
  var showPassword by remember { mutableStateOf(false) }

  FlujoAmoledCard(
    borderColor = BluePrimaryDark.copy(alpha = 0.55f),
    cornerRadius = 18.dp,
    contentPadding = PaddingValues(16.dp),
    modifier = Modifier.testTag("settings_encrypted_db_card")
  ) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Icon(Icons.Default.Lock, contentDescription = null, tint = BluePrimaryDark)
        Column {
          Text(
            text = "Base de datos cifrada portable (.flujodb)",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 15.sp
          )
          Text(
            text = "Opción avanzada — copia completa cifrada con tu contraseña",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }

      Text(
        text = "Este archivo lleva todas las tablas de la app cifradas con la contraseña que elijas; " +
          "sin esa contraseña no se puede abrir ni recuperar. No incluye claves API ni preferencias " +
          "(tema de widgets, etc.), que no viven en la base de datos. La clave interna de Android Keystore jamás se exporta.",
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )

      if (onExportEncryptedDatabase != null) {
        Button(
          onClick = {
            password = ""
            passwordConfirm = ""
            showPassword = false
            showExportDialog = true
          },
          colors = ButtonDefaults.buttonColors(containerColor = BluePrimaryDark, contentColor = Color.White),
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("export_encrypted_db_button")
        ) {
          Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Exportar base de datos cifrada", fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
      }

      if (onImportEncryptedDatabase != null) {
        OutlinedButton(
          onClick = onImportEncryptedDatabase,
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("import_encrypted_db_button")
        ) {
          Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Importar base de datos cifrada", fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
      }
    }
  }

  if (showExportDialog && onExportEncryptedDatabase != null) {
    val strength = EncryptedBackupCodec.evaluatePasswordStrength(password)
    val passwordsMatch = password.length >= 8 && password == passwordConfirm
    val strengthColor = when (strength) {
      EncryptedBackupCodec.PasswordStrength.STRONG,
      EncryptedBackupCodec.PasswordStrength.VERY_STRONG -> EmeraldAccent
      EncryptedBackupCodec.PasswordStrength.MEDIUM -> AmberAccent
      else -> RoseAccent
    }

    AlertDialog(
      onDismissRequest = {
        showExportDialog = false
        password = ""
        passwordConfirm = ""
      },
      title = { Text("Exportar base de datos cifrada", fontWeight = FontWeight.ExtraBold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            "Elige una contraseña de al menos 8 caracteres. Tu base de datos se exportará " +
              "cifrada con ella usando SQLCipher (sqlcipher_export). Sin esta contraseña no " +
              "podrás abrir ni recuperar el archivo .flujodb.",
            fontSize = 12.sp
          )
          OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Contraseña (mín. 8 caracteres)") },
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("export_encrypted_db_password_input")
          )
          OutlinedTextField(
            value = passwordConfirm,
            onValueChange = { passwordConfirm = it },
            label = { Text("Confirmar contraseña") },
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("export_encrypted_db_password_confirm_input")
          )
          if (passwordConfirm.isNotEmpty() && password != passwordConfirm) {
            Text(
              text = "Las contraseñas no coinciden.",
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = RoseAccent
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = "Fortaleza: ${strength.label}",
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = strengthColor
            )
            TextButton(onClick = { showPassword = !showPassword }) {
              Text(if (showPassword) "Ocultar" else "Mostrar", fontSize = 11.sp)
            }
          }
        }
      },
      confirmButton = {
        Button(
          enabled = passwordsMatch,
          modifier = Modifier.testTag("confirm_export_encrypted_db_btn"),
          onClick = {
            val pwdChars = password.toCharArray()
            password = ""
            passwordConfirm = ""
            showExportDialog = false
            onExportEncryptedDatabase(pwdChars)
          }
        ) {
          Text("Generar y guardar .flujodb", fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            showExportDialog = false
            password = ""
            passwordConfirm = ""
          }
        ) {
          Text("Cancelar")
        }
      }
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
  state: FlujoUiState,
  onToggleTheme: () -> Unit,
  onSelectThemeColor: (String) -> Unit = {},
  onSelectCustomThemeColor: (String) -> Unit = {},
  onSelectThemeMode: (String) -> Unit = {},
  onToggleTelemetryBar: () -> Unit = {},
  onToggleCurrencyBar: () -> Unit = {},
  onToggleBannerCurrency: (String) -> Unit = {},
  onSaveAiConfig: (userName: String, apiKey: String, model: String, priority: String, personalContext: String, provider: String) -> Unit,
  onSelectTokenSavingMode: (String) -> Unit = {},
  onDeleteProviderKey: (String) -> Unit = {},
  onClearAllAiKeys: () -> Unit = {},
  onTestGeminiConnection: (apiKey: String, model: String, provider: String, onResult: (Boolean, String) -> Unit) -> Unit,
  onOpenCategoryManager: () -> Unit,
  onTestImmediateNotification: () -> Unit,
  onAlertUpcoming7Days: () -> Unit,
  onScheduleNotification: (title: String, message: String, delaySeconds: Long) -> Unit,
  onUpdateDefaultReminderConfig: (daysBefore: Int, hour: Int, applyToAll: Boolean) -> Unit = { _, _, _ -> },
  onToggleObligationReminder: (ObligationEntity) -> Unit = {},
  onSyncAllObligationReminders: () -> Unit = {},
  onToggleRequireBatteryNotLow: (Boolean) -> Unit = {},
  onToggleHideNotificationAmounts: (Boolean) -> Unit = {},
  onToggleBiometricLock: (Boolean) -> Unit = {},
  onSelectBiometricTimeout: (Int) -> Unit = {},
  onToggleHideInRecents: (Boolean) -> Unit = {},
  onDismissEnvironmentWarning: () -> Unit = {},
  onToggleQuickAddNotification: (Boolean) -> Unit = {},
  onSelectQuickAddExpenseAccount: (String) -> Unit = {},
  onSelectQuickAddIncomeAccount: (String) -> Unit = {},
  onSelectQuickAddTransferPair: (String, String) -> Unit = { _, _ -> },
  onSelectWidgetSkin: (WidgetSkin) -> Unit = {},
  onUpdateCustomWidgetThemePart: (WidgetThemePart, String) -> Unit = { _, _ -> },
  onResetCustomWidgetTheme: () -> Unit = {},
  onToggleAppLogDebug: (Boolean) -> Unit = {},
  onToggleHideAmountsOnHome: (Boolean) -> Unit = {},
  onToggleAutoBackup: (Boolean) -> Unit = {},
  onSelectAutoBackupFrequency: (com.example.AutoBackupFrequency) -> Unit = {},
  onPickAutoBackupFolder: () -> Unit = {},
  onClearAutoBackupFolder: () -> Unit = {},
  onSaveAiConfigWithContext: ((userName: String, apiKey: String, model: String, priority: String, personalContext: String, provider: String, contextMode: String, ctxIncludeAccountNames: Boolean, ctxIncludeBalances: Boolean, ctxIncludeMovements: Boolean, ctxMovementsLimit: Int, ctxIncludeObligations: Boolean, ctxIncludeGoals: Boolean) -> Unit)? = null,
  initialSection: SettingsSection? = null,
  onExportAiContext: ((fileName: String, content: String) -> Unit)? = null,
  onOpenDataScreen: (() -> Unit)? = null,
  onManualBackupJson: (() -> Unit)? = null,
  onRestoreBackupFile: (() -> Unit)? = null,
  onExportCsv: (() -> Unit)? = null,
  onExportEncryptedDatabase: ((CharArray) -> Unit)? = null,
  onImportEncryptedDatabase: (() -> Unit)? = null
) {
  val context = LocalContext.current
  val clipboardManager = LocalClipboardManager.current
  val hubListState = rememberLazyListState()
  val sectionListState = rememberLazyListState()
  var activeSectionKey by rememberSaveable(initialSection) {
    mutableStateOf(initialSection?.key)
  }
  val activeSection = remember(activeSectionKey) {
    activeSectionKey?.let { key -> SettingsSection.entries.find { it.key == key } }
  }
  LaunchedEffect(activeSectionKey) {
    if (activeSectionKey != null) {
      sectionListState.scrollToItem(0)
    }
  }
  var showUnsavedDialog by remember { mutableStateOf(false) }
  val batteryStatusSummary = remember(state.requireBatteryNotLowForNotifications, state.obligations.size) {
    ReminderNotificationWorker.getDeviceBatteryStatusSummary(context)
  }
  var userName by remember(state.aiConfig.userName) { mutableStateOf(state.aiConfig.userName) }
  var selectedProvider by remember(state.aiConfig.provider) { mutableStateOf(state.aiConfig.provider) }
  // Fase 1 (Sección 3.1.1): Nunca pre-llenar el campo de texto con la clave completa.
  var apiKey by remember(selectedProvider) { mutableStateOf("") }
  var showApiKey by remember { mutableStateOf(false) }
  var selectedModel by remember(state.aiConfig.model, selectedProvider) {
    val defaultModelForProvider = when (selectedProvider) {
      "DEEPSEEK" -> "deepseek-chat"
      "CLAUDE" -> "claude-3-7-sonnet-latest"
      "OPENAI" -> "gpt-4o-mini"
      else -> "gemini-3.8-flash"
    }
    val current = state.aiConfig.model
    val validForProvider = when (selectedProvider) {
      "DEEPSEEK" -> current.startsWith("deepseek")
      "CLAUDE" -> current.startsWith("claude")
      "OPENAI" -> current.startsWith("gpt") || current.startsWith("o3")
      else -> current.startsWith("gemini")
    }
    mutableStateOf(if (validForProvider) current else defaultModelForProvider)
  }
  var selectedPriority by remember(state.aiConfig.priority) { mutableStateOf(state.aiConfig.priority) }
  var personalContext by remember(state.aiConfig.freeContextText) { mutableStateOf(state.aiConfig.freeContextText) }
  var selectedContextMode by remember(state.aiConfig.contextMode) { mutableStateOf(state.aiConfig.contextMode) }
  var ctxIncludeAccountNames by remember(state.aiConfig.ctxIncludeAccountNames) { mutableStateOf(state.aiConfig.ctxIncludeAccountNames) }
  var ctxIncludeBalances by remember(state.aiConfig.ctxIncludeBalances) { mutableStateOf(state.aiConfig.ctxIncludeBalances) }
  var ctxIncludeMovements by remember(state.aiConfig.ctxIncludeMovements) { mutableStateOf(state.aiConfig.ctxIncludeMovements) }
  var ctxMovementsLimit by remember(state.aiConfig.ctxMovementsLimit) { mutableIntStateOf(state.aiConfig.ctxMovementsLimit) }
  var ctxIncludeObligations by remember(state.aiConfig.ctxIncludeObligations) { mutableStateOf(state.aiConfig.ctxIncludeObligations) }
  var ctxIncludeGoals by remember(state.aiConfig.ctxIncludeGoals) { mutableStateOf(state.aiConfig.ctxIncludeGoals) }

  var testStatusText by remember { mutableStateOf<String?>(null) }
  var testStatusSuccess by remember { mutableStateOf(false) }
  var isTestingConnection by remember { mutableStateOf(false) }

  var reminderTitle by remember { mutableStateOf("Recordatorio FlujoControl Pro") }
  var reminderMessage by remember { mutableStateOf("Revisa tus pagos programados y corte de tarjeta") }
  var customMinutes by remember { mutableStateOf("5") }
  var defaultDaysBefore by remember(state.defaultReminderDaysBefore) {
    mutableStateOf(state.defaultReminderDaysBefore)
  }
  var defaultHour by remember(state.defaultReminderHour) {
    mutableStateOf(state.defaultReminderHour)
  }

  val providerOptions = listOf(
    "GEMINI" to "Google Gemini (con Gemini 3.8 Flash y fallback)",
    "DEEPSEEK" to "DeepSeek API (deepseek-chat / reasoner)",
    "CLAUDE" to "Claude Anthropic API (Sonnet / Haiku)",
    "OPENAI" to "OpenAI ChatGPT API (GPT-4o / o3-mini)"
  )

  val availableModels = when (selectedProvider) {
    "DEEPSEEK" -> listOf("deepseek-chat", "deepseek-reasoner")
    "CLAUDE" -> listOf("claude-3-7-sonnet-latest", "claude-3-5-sonnet-latest", "claude-3-5-haiku-latest")
    "OPENAI" -> listOf("gpt-4o-mini", "gpt-4o", "o3-mini")
    else -> listOf(
      "gemini-3.8-flash",
      "gemini-3.6-flash",
      "gemini-3.5-flash-lite",
      "gemini-3.1-flash-lite"
    )
  }

  val providerKeyStatus = state.aiConfig.statusForProvider(selectedProvider)

  val apiKeyPlaceholder = when {
    providerKeyStatus.hasKey -> "Nueva clave para rotar (actual: ••••${providerKeyStatus.last4})"
    selectedProvider == "DEEPSEEK" -> "DeepSeek API Key (sk-...)"
    selectedProvider == "CLAUDE" -> "Anthropic Claude API Key (sk-ant-...)"
    selectedProvider == "OPENAI" -> "OpenAI API Key (sk-...)"
    else -> "Gemini API Key (AIza...)"
  }

  val priorityOptions = listOf(
    com.example.domain.BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
    "Equilibrado (Regla 50/30/20)",
    "Salir de deudas (Método Avalancha)",
    "Maximizar ahorro e inversión",
    "Control estricto de gastos"
  )

  var selectedTokenMode by remember(state.aiConfig.tokenSavingMode) {
    mutableStateOf(state.aiConfig.tokenSavingMode)
  }

  val currentPalette = remember(state.themeColor, state.customThemeColorHex) {
    M3ThemePalettes.resolveSeed(state.themeColor, state.customThemeColorHex)
  }
  var showCustomColorDialog by remember { mutableStateOf(false) }

  val modeLabel = when (state.themeMode) {
    "light" -> "Claro Suave (Blanco con Gris No Quemado)"
    "dark" -> "Negro Puro AMOLED (#000000)"
    else -> "Oscuro Tonal M3 (Gris Suave #151821)"
  }

  val hasUnsavedAiChanges = remember(
    userName,
    apiKey,
    selectedProvider,
    selectedModel,
    selectedPriority,
    personalContext,
    selectedContextMode,
    ctxIncludeAccountNames,
    ctxIncludeBalances,
    ctxIncludeMovements,
    ctxMovementsLimit,
    ctxIncludeObligations,
    ctxIncludeGoals,
    state.aiConfig
  ) {
    apiKey.isNotBlank() ||
      userName != state.aiConfig.userName ||
      selectedProvider != state.aiConfig.provider ||
      selectedModel != state.aiConfig.model ||
      selectedPriority != state.aiConfig.priority ||
      personalContext != state.aiConfig.freeContextText ||
      selectedContextMode != state.aiConfig.contextMode ||
      ctxIncludeAccountNames != state.aiConfig.ctxIncludeAccountNames ||
      ctxIncludeBalances != state.aiConfig.ctxIncludeBalances ||
      ctxIncludeMovements != state.aiConfig.ctxIncludeMovements ||
      ctxMovementsLimit != state.aiConfig.ctxMovementsLimit ||
      ctxIncludeObligations != state.aiConfig.ctxIncludeObligations ||
      ctxIncludeGoals != state.aiConfig.ctxIncludeGoals
  }

  val hasUnsavedReminderChanges = remember(
    defaultDaysBefore,
    defaultHour,
    state.defaultReminderDaysBefore,
    state.defaultReminderHour
  ) {
    defaultDaysBefore != state.defaultReminderDaysBefore ||
      defaultHour != state.defaultReminderHour
  }

  val currentSectionDirty = when (activeSection) {
    SettingsSection.AI_COPILOT -> hasUnsavedAiChanges
    SettingsSection.NOTIFICATIONS -> hasUnsavedReminderChanges
    else -> false
  }

  val performSaveAiConfig: () -> Unit = {
    val saveWithCtx = onSaveAiConfigWithContext
    if (saveWithCtx != null) {
      saveWithCtx(
        userName,
        apiKey,
        selectedModel,
        selectedPriority,
        personalContext,
        selectedProvider,
        selectedContextMode,
        ctxIncludeAccountNames,
        ctxIncludeBalances,
        ctxIncludeMovements,
        ctxMovementsLimit,
        ctxIncludeObligations,
        ctxIncludeGoals
      )
    } else {
      onSaveAiConfig(userName, apiKey, selectedModel, selectedPriority, personalContext, selectedProvider)
    }
    apiKey = ""
  }

  val discardSectionDrafts: (SettingsSection?) -> Unit = { section ->
    when (section) {
      SettingsSection.AI_COPILOT -> {
        userName = state.aiConfig.userName
        selectedProvider = state.aiConfig.provider
        apiKey = ""
        selectedModel = state.aiConfig.model
        selectedPriority = state.aiConfig.priority
        personalContext = state.aiConfig.freeContextText
        selectedContextMode = state.aiConfig.contextMode
        ctxIncludeAccountNames = state.aiConfig.ctxIncludeAccountNames
        ctxIncludeBalances = state.aiConfig.ctxIncludeBalances
        ctxIncludeMovements = state.aiConfig.ctxIncludeMovements
        ctxMovementsLimit = state.aiConfig.ctxMovementsLimit
        ctxIncludeObligations = state.aiConfig.ctxIncludeObligations
        ctxIncludeGoals = state.aiConfig.ctxIncludeGoals
      }
      SettingsSection.NOTIFICATIONS -> {
        defaultDaysBefore = state.defaultReminderDaysBefore
        defaultHour = state.defaultReminderHour
      }
      else -> Unit
    }
  }

  val requestBackToHub: () -> Unit = {
    if (currentSectionDirty) {
      showUnsavedDialog = true
    } else {
      activeSectionKey = null
    }
  }

  BackHandler(enabled = activeSection != null) {
    requestBackToHub()
  }

  Column(modifier = Modifier.fillMaxSize()) {
    val currentSection = activeSection
    if (currentSection != null) {
      SettingsSectionTopBar(
        section = currentSection,
        hasUnsavedChanges = currentSectionDirty,
        onBack = requestBackToHub
      )
    }

    LazyColumn(
      state = if (currentSection == null) hubListState else sectionListState,
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = 16.dp)
        .testTag(if (currentSection == null) "settings_hub_list" else "settings_section_list_${currentSection.key}"),
      verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
      item { Spacer(modifier = Modifier.height(4.dp)) }

      if (currentSection == null) {
        // Environment warning banner on top of Settings hub if active
        state.securitySettings.environmentWarning?.let { warningText ->
          item {
            FlujoAmoledCard(
              borderColor = AmberAccent,
              cornerRadius = 18.dp,
              contentPadding = PaddingValues(14.dp)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                  modifier = Modifier.weight(1f)
                ) {
                  Icon(Icons.Default.Warning, contentDescription = null, tint = AmberAccent)
                  Text(
                    text = warningText,
                    fontSize = 12.sp,
                    color = AmberAccent,
                    fontWeight = FontWeight.SemiBold
                  )
                }
                TextButton(onClick = onDismissEnvironmentWarning) {
                  Text("Entendido", fontWeight = FontWeight.Bold)
                }
              }
            }
          }
        }

        item {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = 2.dp, bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
          ) {
            Text(
              text = "Ajustes",
              fontSize = 20.sp,
              fontWeight = FontWeight.ExtraBold,
              color = MaterialTheme.colorScheme.onSurface
            )
            Text(
              text = "Elige un apartado para editar tus preferencias en pantalla completa.",
              fontSize = 12.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }

        SettingsSection.entries.forEach { section ->
          item(key = "hub_${section.key}") {
            SettingsSectionMenuCard(
              section = section,
              summaryBadge = section.dynamicSummary(state),
              onClick = { activeSectionKey = section.key }
            )
          }
        }
      }

    // 0. ENVIRONMENT WARNING BANNER (ROOT / DEBUGGER - Sección 3.6.3)
    if (currentSection == SettingsSection.SECURITY) {
      state.securitySettings.environmentWarning?.let { warningText ->
        item {
          FlujoAmoledCard(
            borderColor = AmberAccent,
            cornerRadius = 18.dp,
            contentPadding = PaddingValues(14.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
              ) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = AmberAccent)
                Text(
                  text = warningText,
                  fontSize = 12.sp,
                  color = AmberAccent,
                  fontWeight = FontWeight.SemiBold
                )
              }
              TextButton(onClick = onDismissEnvironmentWarning) {
                Text("Entendido", fontWeight = FontWeight.Bold)
              }
            }
          }
        }
      }
    }

    // 1. APPEARANCE & MATERIAL DESIGN 3 ENGINE CARD (10+1 COLORS + 3 MODES)
    if (currentSection == SettingsSection.APPEARANCE) item {
      FlujoAmoledCard(
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
        cornerRadius = 24.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Box(
              modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                Icons.Default.Palette,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(22.dp)
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text("Apariencia y Motor Material Design 3", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
              Text(
                text = "Color activo: ${currentPalette.label} • Modo: $modeLabel",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          Text(
            text = "1. Modo de iluminación y fondo (3 estilos):",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurface
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            val modeOptions = listOf(
              Triple("m3dark", "Gris Suave M3", "Oscuro no quemado"),
              Triple("light", "Blanco Suave", "Claro con gris suave"),
              Triple("dark", "AMOLED Puro", "Negro #000000")
            )
            modeOptions.forEach { (modeKey, title, subtitle) ->
              val isSelected = state.themeMode == modeKey
              Surface(
                modifier = Modifier
                  .weight(1f)
                  .clip(RoundedCornerShape(16.dp))
                  .clickable { onSelectThemeMode(modeKey) }
                  .testTag("theme_mode_$modeKey"),
                shape = RoundedCornerShape(16.dp),
                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(
                  width = if (isSelected) 2.dp else 1.dp,
                  color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                )
              ) {
                Column(
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                  ) {
                    if (isSelected) {
                      Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(14.dp)
                      )
                    }
                    Text(
                      text = title,
                      fontSize = 11.5.sp,
                      fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Bold,
                      color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                      maxLines = 1
                    )
                  }
                  Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                  )
                }
              }
            }
          }

          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

          Text(
            text = "2. Paleta de color Material Design 3 (Blanco Neutro + 10 colores):",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurface
          )

          val whiteMonoSeed = M3ThemePalettes.findByKey("PURE_WHITE_MONO")
          val isWhiteMonoSelected = state.themeColor == whiteMonoSeed.key
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(18.dp))
              .clickable { onSelectThemeColor(whiteMonoSeed.key) }
              .testTag("theme_color_PURE_WHITE_MONO"),
            shape = RoundedCornerShape(18.dp),
            color = if (isWhiteMonoSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(
              width = if (isWhiteMonoSelected) 2.dp else 1.dp,
              color = if (isWhiteMonoSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            )
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
              ) {
                Box(
                  modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(com.example.ui.theme.LightBackgroundBase),
                  contentAlignment = Alignment.Center
                ) {
                  Box(
                    modifier = Modifier
                      .size(14.dp)
                      .clip(CircleShape)
                      .background(com.example.ui.theme.LightTextSecondary)
                  )
                }
                Column {
                  Text(
                    text = "Blanco con Gris Suave (Neutro / Sin color)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isWhiteMonoSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                  )
                  Text(
                    text = "Predeterminado • Ideal si prefieres acentos limpios en blanco y gris sin tintes de color",
                    fontSize = 11.sp,
                    color = if (isWhiteMonoSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }
              if (isWhiteMonoSelected) {
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.primary
                ) {
                  Icon(
                    Icons.Default.Check,
                    contentDescription = "Activo",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                      .padding(4.dp)
                      .size(14.dp)
                  )
                }
              }
            }
          }

          val vibrantThemes = remember {
            M3ThemePalettes.ALL_THEMES.filter { it.key != "PURE_WHITE_MONO" }
          }
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            vibrantThemes.chunked(2).forEach { pair ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                pair.forEach { seed ->
                  val isSelected = state.themeColor == seed.key
                  val swatchColor = if (state.isDarkTheme) seed.primaryDark else seed.primaryLight
                  Surface(
                    modifier = Modifier
                      .weight(1f)
                      .clip(CircleShape)
                      .clickable { onSelectThemeColor(seed.key) }
                      .testTag("theme_color_${seed.key}"),
                    shape = CircleShape,
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    border = BorderStroke(
                      width = if (isSelected) 2.dp else 1.dp,
                      color = if (isSelected) swatchColor else MaterialTheme.colorScheme.outlineVariant
                    )
                  ) {
                    Row(
                      modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                      Box(
                        modifier = Modifier
                          .size(20.dp)
                          .clip(CircleShape)
                          .background(swatchColor),
                        contentAlignment = Alignment.Center
                      ) {
                        if (isSelected) {
                          Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            tint = seed.onPrimaryDark,
                            modifier = Modifier.size(13.dp)
                          )
                        }
                      }
                      Text(
                        text = seed.label,
                        fontSize = 11.5.sp,
                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                      )
                    }
                  }
                }
              }
            }

            // Ronda 6.2.4: Opción "Personalizado" (abre selector Hue + Tonos + Hex con vista previa)
            val isCustomSelected = state.themeColor == M3ThemePalettes.CUSTOM_THEME_COLOR_KEY &&
              !state.customThemeColorHex.isNullOrBlank()
            val customPreviewSeed = remember(state.customThemeColorHex) {
              M3ThemePalettes.buildCustomSeedFromHex(state.customThemeColorHex)
            }
            val customSwatchColor = when {
              customPreviewSeed != null && state.isDarkTheme -> customPreviewSeed.primaryDark
              customPreviewSeed != null -> customPreviewSeed.primaryLight
              else -> MaterialTheme.colorScheme.primary
            }
            Surface(
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(18.dp))
                .clickable { showCustomColorDialog = true }
                .testTag("theme_color_CUSTOM"),
              shape = RoundedCornerShape(18.dp),
              color = if (isCustomSelected) {
                MaterialTheme.colorScheme.primaryContainer
              } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
              },
              border = BorderStroke(
                width = if (isCustomSelected) 2.dp else 1.dp,
                color = if (isCustomSelected) customSwatchColor else MaterialTheme.colorScheme.outlineVariant
              )
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                  modifier = Modifier.weight(1f)
                ) {
                  Box(
                    modifier = Modifier
                      .size(28.dp)
                      .clip(CircleShape)
                      .background(
                        brush = Brush.sweepGradient(HueSpectrumColors)
                      )
                      .padding(5.dp)
                      .clip(CircleShape)
                      .background(customSwatchColor),
                    contentAlignment = Alignment.Center
                  ) {
                    if (isCustomSelected && customPreviewSeed != null) {
                      Icon(
                        Icons.Default.Check,
                        contentDescription = "Color personalizado activo",
                        tint = if (state.isDarkTheme) customPreviewSeed.onPrimaryDark else customPreviewSeed.onPrimaryLight,
                        modifier = Modifier.size(12.dp)
                      )
                    }
                  }
                  Column {
                    Text(
                      text = "Personalizado",
                      fontSize = 13.sp,
                      fontWeight = FontWeight.ExtraBold,
                      color = if (isCustomSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                      } else {
                        MaterialTheme.colorScheme.onSurface
                      }
                    )
                    Text(
                      text = state.customThemeColorHex?.let {
                        if (isCustomSelected) "Activo: $it • Toca para cambiar tono"
                        else "Último guardado: $it • Espectro + Hex #RRGGBB"
                      } ?: "Elige cualquier tono con espectro de color o código #RRGGBB",
                      fontSize = 11.sp,
                      color = if (isCustomSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                      } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                      }
                    )
                  }
                }
                Surface(
                  shape = RoundedCornerShape(10.dp),
                  color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
                ) {
                  Text(
                    text = if (isCustomSelected) "Editar" else "Elegir",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                  )
                }
              }
            }
          }

        }
      }
    }

    // 1.2 TOP BAR SECTION (Telemetry + Currency Banner)
    if (currentSection == SettingsSection.TOP_BAR) item {
      FlujoAmoledCard(
        borderColor = EmeraldAccent.copy(alpha = 0.55f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text(
                text = "Mostrar monitor de CPU, RAM y Temperatura en barra superior",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
              )
              Text(
                text = "Visualizador aislado en tiempo real (muestreo cada 3s solo con pantalla activa)",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Switch(
              checked = state.showTelemetryBar,
              onCheckedChange = { onToggleTelemetryBar() },
              modifier = Modifier.testTag("toggle_telemetry_switch")
            )
          }

          HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text(
                text = "Mostrar banner delgado de divisas (USD, JPY, EUR, HKD) en barra superior",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
              )
              Text(
                text = "Muestra tipos de cambio en tiempo real debajo del monitor de consumo con acceso directo al historial",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Switch(
              checked = state.showCurrencyBar,
              onCheckedChange = { onToggleCurrencyBar() },
              modifier = Modifier.testTag("toggle_currency_bar_switch")
            )
          }

          HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = "Divisas visibles en el banner",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
              )
              Text(
                text = "Referencia base: MXN (pesos mexicanos). Elige qué divisas ver en la barra superior; al menos una permanece activa y el historial siempre muestra todas.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }

            val bannerOptions = listOf(
              Triple("USD", "USD — Dólar estadounidense", "1 USD → MXN"),
              Triple("JPY", "JPY (100¥) — Yen japonés", "100¥ → MXN"),
              Triple("EUR", "EUR — Euro", "1 EUR → MXN"),
              Triple("HKD", "HKD (HK\$) — Dólar de Hong Kong", "1 HK\$ → MXN")
            )
            bannerOptions.forEach { (code, titleLabel, subtitleLabel) ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                  Text(
                    text = titleLabel,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp
                  )
                  Text(
                    text = subtitleLabel,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                Switch(
                  checked = code in state.visibleBannerCurrencies,
                  onCheckedChange = { onToggleBannerCurrency(code) },
                  modifier = Modifier.testTag("toggle_banner_currency_$code")
                )
              }
            }
          }
        }
      }
    }

    // 1.5 BIOMETRIC LOCK & SCREEN PRIVACY CARD (Secciones 3.6.1 y 3.6.2)
    if (currentSection == SettingsSection.SECURITY) item {
      FlujoAmoledCard(
        borderColor = EmeraldAccent.copy(alpha = 0.55f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Icon(Icons.Default.Security, contentDescription = null, tint = EmeraldAccent)
            Column {
              Text(
                text = "Seguridad Biométrica y Privacidad de Pantalla",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
              )
              Text(
                text = "Protege tus cuentas con huella/rostro (BiometricPrompt) y oculta saldos en multitarea (FLAG_SECURE)",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text(
                text = "Bloqueo biométrico al abrir la aplicación",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
              )
              Text(
                text = "Solicita huella, rostro o PIN del dispositivo al iniciar o volver del fondo",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Switch(
              checked = state.securitySettings.biometricLockEnabled,
              onCheckedChange = onToggleBiometricLock,
              modifier = Modifier.testTag("biometric_lock_switch")
            )
          }

          if (state.securitySettings.biometricLockEnabled) {
            Text(
              text = "Tiempo de gracia tras salir al fondo:",
              fontSize = 12.sp,
              fontWeight = FontWeight.SemiBold
            )
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              listOf(
                0 to "Inmediato",
                1 to "1 min",
                5 to "5 min",
                15 to "15 min"
              ).forEach { (mins, label) ->
                FilterChip(
                  selected = state.securitySettings.biometricTimeoutMinutes == mins,
                  onClick = { onSelectBiometricTimeout(mins) },
                  label = { Text(label, fontSize = 11.sp) }
                )
              }
            }
          }

          HorizontalDivider()

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text(
                text = "Ocultar pantalla en recientes y bloquear capturas (FLAG_SECURE)",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
              )
              Text(
                text = "Evita que tus saldos aparezcan en miniaturas de multitarea o grabaciones de pantalla",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Switch(
              checked = state.securitySettings.hideInRecentsEnabled,
              enabled = !state.securitySettings.biometricLockEnabled,
              onCheckedChange = onToggleHideInRecents,
              modifier = Modifier.testTag("hide_in_recents_switch")
            )
          }

          HorizontalDivider()

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text(
                text = "Ocultar cantidades en Inicio",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
              )
              Text(
                text = "Oculta los montos de liquidez, deudas y flujo en la pantalla de inicio",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Switch(
              checked = state.hideAmountsOnHome,
              onCheckedChange = onToggleHideAmountsOnHome,
              modifier = Modifier.testTag("hide_amounts_on_home_switch")
            )
          }
        }
      }
    }

    // 1.7 AUTOMATIC PERIODIC BACKUP (Ronda 2 - v6.2.6)
    if (currentSection == SettingsSection.BACKUP_DATA) item {
      FlujoAmoledCard(
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp),
        modifier = Modifier.testTag("auto_backup_card")
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
              Icon(Icons.Default.Backup, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Column {
                Text(
                  text = "Respaldo automático",
                  fontWeight = FontWeight.ExtraBold,
                  fontSize = 15.sp
                )
                Text(
                  text = if (state.autoBackupEnabled) {
                    "Activo • Frecuencia: ${state.autoBackupFrequency.label} (cada ${state.autoBackupFrequency.intervalDays} día${if (state.autoBackupFrequency.intervalDays == 1L) "" else "s"})"
                  } else {
                    "Desactivado • Actívalo para programar copias automáticas JSON"
                  },
                  fontSize = 11.sp,
                  color = if (state.autoBackupEnabled) EmeraldAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                  fontWeight = if (state.autoBackupEnabled) FontWeight.SemiBold else FontWeight.Normal
                )
              }
            }
            Switch(
              checked = state.autoBackupEnabled,
              onCheckedChange = onToggleAutoBackup,
              modifier = Modifier.testTag("auto_backup_switch")
            )
          }

          Text(
            text = "Frecuencia del respaldo:",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
          )

          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            com.example.AutoBackupFrequency.selectableFrequencies.forEach { freq ->
              val isSelected = state.autoBackupEnabled && state.autoBackupFrequency == freq
              FilterChip(
                selected = isSelected,
                onClick = { onSelectAutoBackupFrequency(freq) },
                label = {
                  Text(
                    text = freq.label,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium
                  )
                },
                modifier = Modifier
                  .heightIn(min = 48.dp)
                  .testTag("auto_backup_freq_${freq.key}")
              )
            }
          }

          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                  Text(
                    text = "Destino: ${state.autoBackupDestinationLabel}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                  )
                  Text(
                    text = "Mismo formato BackupBundleV3 del respaldo manual (archivo flujocontrol_respaldo_auto_YYYY-MM-DD_HHmm.json). Se conservan los últimos 5 respaldos.",
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                OutlinedButton(
                  onClick = onPickAutoBackupFolder,
                  modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("auto_backup_pick_folder_btn")
                ) {
                  Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    text = if (state.autoBackupHasCustomFolder) "Cambiar carpeta" else "Elegir carpeta",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                  )
                }
                if (state.autoBackupHasCustomFolder) {
                  OutlinedButton(
                    onClick = onClearAutoBackupFolder,
                    modifier = Modifier
                      .heightIn(min = 48.dp)
                      .testTag("auto_backup_reset_folder_btn")
                  ) {
                    Text("Usar Descargas", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                  }
                }
              }

              state.autoBackupLastStatus?.let { statusMsg ->
                Text(
                  text = statusMsg,
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.SemiBold,
                  modifier = Modifier.testTag("auto_backup_last_status")
                )
              }
            }
          }
        }
      }
    }

    // 1.8 MANUAL BACKUP, RESTORE & EXPORT SHORTCUTS (6.2.29)
    if (currentSection == SettingsSection.BACKUP_DATA &&
      (onOpenDataScreen != null || onManualBackupJson != null || onRestoreBackupFile != null || onExportCsv != null)
    ) {
      item {
        FlujoAmoledCard(
          borderColor = EmeraldAccent.copy(alpha = 0.55f),
          cornerRadius = 18.dp,
          contentPadding = PaddingValues(16.dp),
          modifier = Modifier.testTag("settings_manual_backup_card")
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              Icon(Icons.Default.Storage, contentDescription = null, tint = EmeraldAccent)
              Column {
                Text(
                  text = "Respaldo manual, restauración y exportación",
                  fontWeight = FontWeight.ExtraBold,
                  fontSize = 15.sp
                )
                Text(
                  text = "Descarga copias JSON/.flujo, restaura un respaldo previo o exporta tus movimientos a CSV.",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }

            if (onManualBackupJson != null || onRestoreBackupFile != null) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                onManualBackupJson?.let { action ->
                  Button(
                    onClick = action,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
                    modifier = Modifier
                      .weight(1f)
                      .heightIn(min = 48.dp)
                      .testTag("settings_manual_backup_btn")
                  ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Respaldo JSON", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                  }
                }
                onRestoreBackupFile?.let { action ->
                  OutlinedButton(
                    onClick = action,
                    modifier = Modifier
                      .weight(1f)
                      .heightIn(min = 48.dp)
                      .testTag("settings_restore_backup_btn")
                  ) {
                    Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Restaurar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                  }
                }
              }
            }

            if (onExportCsv != null || onOpenDataScreen != null) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                onExportCsv?.let { action ->
                  OutlinedButton(
                    onClick = action,
                    modifier = Modifier
                      .weight(1f)
                      .heightIn(min = 48.dp)
                      .testTag("settings_export_csv_btn")
                  ) {
                    Text("Exportar CSV", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                  }
                }
                onOpenDataScreen?.let { action ->
                  OutlinedButton(
                    onClick = action,
                    modifier = Modifier
                      .weight(1f)
                      .heightIn(min = 48.dp)
                      .testTag("settings_open_data_screen_btn")
                  ) {
                    Text("Respaldo cifrado (.flujo)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                  }
                }
              }
            }
          }
        }
      }
    }

    // 1.9 PORTABLE ENCRYPTED DATABASE EXPORT / IMPORT (.flujodb, 6.2.32)
    if (currentSection == SettingsSection.BACKUP_DATA &&
      (onExportEncryptedDatabase != null || onImportEncryptedDatabase != null)
    ) {
      item {
        PortableEncryptedDatabaseCard(
          onExportEncryptedDatabase = onExportEncryptedDatabase,
          onImportEncryptedDatabase = onImportEncryptedDatabase
        )
      }
    }

    // 2. PER-ACCOUNT CATEGORY MANAGER LAUNCHER CARD
    if (currentSection == SettingsSection.BACKUP_DATA) item {
      FlujoAmoledCard(
        borderColor = VioletAccent.copy(alpha = 0.55f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Icon(Icons.Default.Category, contentDescription = null, tint = VioletAccent)
            Column {
              Text(
                text = "Gestor de Categorías por Cuenta",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
              )
              Text(
                text = "Administra las columnas de Ingresos y Gastos de cada cuenta, cambia iconos, renombra, mueve o copia categorías.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          Button(
            onClick = onOpenCategoryManager,
            colors = ButtonDefaults.buttonColors(containerColor = VioletAccent, contentColor = Color.White),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("open_category_manager_button")
          ) {
            Icon(Icons.Default.Category, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Abrir Gestor de Categorías (${state.accountCategories.size})", fontWeight = FontWeight.Bold, fontSize = 13.sp)
          }
        }
      }
    }

    // 3. MULTI-PROVIDER AI COPILOT CONFIGURATION CARD (ENCRYPTED KEY VAULT - Sección 3.1.1)
    if (currentSection == SettingsSection.AI_COPILOT) item {
      FlujoAmoledCard(
        borderColor = BluePrimaryDark.copy(alpha = 0.55f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = BluePrimaryDark)
            Column {
              Text(
                text = "Bóveda Cifrada Multi-Agente IA (AES-256-GCM)",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
              )
              Text(
                text = "Claves protegidas con EncryptedSharedPreferences y AndroidKeyStore • Cero exposición en texto plano",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          OutlinedTextField(
            value = userName,
            onValueChange = { userName = it },
            label = { Text("Tu nombre (para reportes locales)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
          )

          FlujoOptionDropdownSelector(
            label = "Proveedor de Inteligencia Artificial:",
            options = providerOptions,
            selectedKey = selectedProvider,
            onSelectOption = { newProvider ->
              selectedProvider = newProvider
              apiKey = ""
              selectedModel = when (newProvider) {
                "DEEPSEEK" -> "deepseek-chat"
                "CLAUDE" -> "claude-3-7-sonnet-latest"
                "OPENAI" -> "gpt-4o-mini"
                else -> "gemini-3.8-flash"
              }
              testStatusText = null
            }
          )

          if (providerKeyStatus.hasKey) {
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = (if (providerKeyStatus.isOlderThan180Days) AmberAccent else EmeraldAccent).copy(alpha = 0.14f),
              border = BorderStroke(
                1.dp,
                (if (providerKeyStatus.isOlderThan180Days) AmberAccent else EmeraldAccent).copy(alpha = 0.45f)
              )
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                  ) {
                    Icon(
                      Icons.Default.Key,
                      contentDescription = null,
                      tint = if (providerKeyStatus.isOlderThan180Days) AmberAccent else EmeraldAccent,
                      modifier = Modifier.size(16.dp)
                    )
                    Text(
                      text = "Clave configurada: ••••${providerKeyStatus.last4} (guardada el ${providerKeyStatus.savedAtDate})",
                      fontSize = 11.5.sp,
                      fontWeight = FontWeight.Bold,
                      color = if (providerKeyStatus.isOlderThan180Days) AmberAccent else EmeraldAccent
                    )
                  }
                  TextButton(
                    onClick = { onDeleteProviderKey(selectedProvider) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                  ) {
                    Text("Eliminar clave", fontSize = 11.sp, color = RoseAccent, fontWeight = FontWeight.Bold)
                  }
                }
                if (providerKeyStatus.isOlderThan180Days) {
                  Text(
                    text = "⚠️ La clave tiene más de 180 días de antigüedad; se recomienda rotarla ingresando una nueva abajo.",
                    fontSize = 11.sp,
                    color = AmberAccent
                  )
                }
              }
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedTextField(
              value = apiKey,
              onValueChange = { apiKey = it },
              label = { Text(apiKeyPlaceholder) },
              visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
              modifier = Modifier
                .weight(1f)
                .testTag("settings_api_key_input"),
              singleLine = true
            )
            OutlinedButton(
              onClick = { showApiKey = !showApiKey },
              modifier = Modifier.height(52.dp)
            ) {
              Text(if (showApiKey) "Ocultar" else "Ver", fontSize = 11.sp)
            }
          }

          Text("Modelo permitido (${selectedProvider}):", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            availableModels.forEach { mName ->
              FilterChip(
                selected = selectedModel == mName,
                onClick = { selectedModel = mName },
                label = { Text(mName, fontSize = 11.sp) }
              )
            }
          }

          FlujoOptionDropdownSelector(
            label = "Prioridad financiera:",
            options = priorityOptions.map { it to it },
            selectedKey = selectedPriority,
            onSelectOption = { selectedPriority = it }
          )

          Text("Nivel de ahorro de tokens:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            com.example.domain.BackupAndAiHelper.AiTokenMode.entries.forEach { mode ->
              FilterChip(
                selected = selectedTokenMode == mode.key,
                onClick = {
                  selectedTokenMode = mode.key
                  onSelectTokenSavingMode(mode.key)
                },
                label = { Text(mode.shortLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                modifier = Modifier.testTag("settings_token_mode_${mode.key.lowercase()}")
              )
            }
          }
          Text(
            text = com.example.domain.BackupAndAiHelper.AiTokenMode.fromKey(selectedTokenMode).description,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )

          val draftContextModeEnum = remember(selectedContextMode) {
            com.example.domain.BackupAndAiHelper.AiContextMode.fromKey(selectedContextMode)
          }
          val draftTokenModeEnum = remember(selectedTokenMode) {
            com.example.domain.BackupAndAiHelper.AiTokenMode.fromKey(selectedTokenMode)
          }
          val liveContextDateIso = FinancialEngine.todayISO()
          val liveContextPreview = remember(
            selectedPriority,
            selectedTokenMode,
            selectedContextMode,
            personalContext,
            ctxIncludeAccountNames,
            ctxIncludeBalances,
            ctxIncludeMovements,
            ctxMovementsLimit,
            ctxIncludeObligations,
            ctxIncludeGoals,
            state.metrics,
            state.accounts,
            state.movements,
            state.obligations,
            state.goals,
            state.wishlist,
            liveContextDateIso
          ) {
            com.example.domain.BackupAndAiHelper.buildCopilotContext(
              question = "(tu pregunta aquí)",
              priority = selectedPriority,
              metrics = state.metrics,
              tokenMode = draftTokenModeEnum,
              contextMode = draftContextModeEnum,
              freeContextText = personalContext,
              accounts = state.accounts,
              movements = state.movements,
              obligations = state.obligations,
              goals = state.goals,
              ctxIncludeAccountNames = ctxIncludeAccountNames,
              ctxIncludeBalances = ctxIncludeBalances,
              ctxIncludeMovements = ctxIncludeMovements,
              ctxMovementsLimit = ctxMovementsLimit,
              ctxIncludeObligations = ctxIncludeObligations,
              ctxIncludeGoals = ctxIncludeGoals,
              wishlist = state.wishlist,
              generatedDateIso = liveContextDateIso,
              includeMetadataHeader = true
            )
          }
          val livePreviewTokens = remember(liveContextPreview) {
            com.example.domain.BackupAndAiHelper.estimateTokens(liveContextPreview)
          }

          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

          Text("Contexto para la IA:", fontSize = 13.sp, fontWeight = FontWeight.Bold)
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            com.example.domain.BackupAndAiHelper.AiContextMode.entries.forEach { mode ->
              FilterChip(
                selected = draftContextModeEnum == mode,
                onClick = { selectedContextMode = mode.key },
                label = { Text(mode.label, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                modifier = Modifier.testTag("settings_ctx_mode_${mode.key.lowercase()}")
              )
            }
          }
          Text(
            text = draftContextModeEnum.description,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )

          if (draftContextModeEnum == com.example.domain.BackupAndAiHelper.AiContextMode.FULL ||
            draftContextModeEnum == com.example.domain.BackupAndAiHelper.AiContextMode.CUSTOM
          ) {
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = AmberAccent.copy(alpha = 0.14f),
              border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.5f))
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = AmberAccent, modifier = Modifier.size(16.dp))
                Text(
                  text = "Estos modos envían nombres y cantidades al proveedor de IA.",
                  fontSize = 11.5.sp,
                  fontWeight = FontWeight.SemiBold,
                  color = AmberAccent
                )
              }
            }
          }

          if (draftContextModeEnum == com.example.domain.BackupAndAiHelper.AiContextMode.CUSTOM) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                SettingsContextToggleRow(
                  label = "Nombres de cuentas",
                  checked = ctxIncludeAccountNames,
                  onCheckedChange = { ctxIncludeAccountNames = it },
                  testTag = "settings_ctx_toggle_names"
                )
                SettingsContextToggleRow(
                  label = "Saldos / deuda",
                  checked = ctxIncludeBalances,
                  onCheckedChange = { ctxIncludeBalances = it },
                  testTag = "settings_ctx_toggle_balances"
                )
                SettingsContextToggleRow(
                  label = "Movimientos recientes",
                  checked = ctxIncludeMovements,
                  onCheckedChange = { ctxIncludeMovements = it },
                  testTag = "settings_ctx_toggle_movements"
                )
                if (ctxIncludeMovements) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(start = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                  ) {
                    Text(
                      text = "Cantidad:",
                      fontSize = 11.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    listOf(10, 20, 50).forEach { limit ->
                      FilterChip(
                        selected = ctxMovementsLimit == limit,
                        onClick = { ctxMovementsLimit = limit },
                        label = { Text("$limit", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.testTag("settings_ctx_mov_limit_$limit")
                      )
                    }
                  }
                }
                SettingsContextToggleRow(
                  label = "Compromisos próximos 14 días",
                  checked = ctxIncludeObligations,
                  onCheckedChange = { ctxIncludeObligations = it },
                  testTag = "settings_ctx_toggle_obligations"
                )
                SettingsContextToggleRow(
                  label = "Metas",
                  checked = ctxIncludeGoals,
                  onCheckedChange = { ctxIncludeGoals = it },
                  testTag = "settings_ctx_toggle_goals"
                )
              }
            }
          }

          OutlinedTextField(
            value = personalContext,
            onValueChange = { personalContext = it.take(2000) },
            label = { Text("Contexto libre (se envía a la IA)") },
            supportingText = {
              Text(
                text = "Describe tu situación, metas o reglas personales (${personalContext.length}/2000)",
                fontSize = 10.sp
              )
            },
            singleLine = false,
            minLines = 4,
            maxLines = 8,
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 120.dp, max = 220.dp)
              .testTag("settings_free_context_input")
          )

          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  text = "Vista previa (${draftContextModeEnum.label})",
                  fontSize = 12.sp,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.primary
                )
                Text(
                  text = "~$livePreviewTokens tokens estimados",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .heightIn(max = 200.dp)
                  .verticalScroll(rememberScrollState())
              ) {
                Text(
                  text = liveContextPreview,
                  fontSize = 13.sp,
                  lineHeight = 18.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.testTag("settings_ai_context_preview_text")
                )
              }
              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                OutlinedButton(
                  onClick = {
                    clipboardManager.setText(AnnotatedString(liveContextPreview))
                    Toast.makeText(context, "Contexto copiado", Toast.LENGTH_SHORT).show()
                  },
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                  modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("copy_ai_context_button")
                ) {
                  Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    text = "Copiar contexto",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                }
                OutlinedButton(
                  onClick = {
                    val fileName = com.example.domain.BackupAndAiHelper.suggestedContextFileName(liveContextDateIso)
                    val exporter = onExportAiContext
                    if (exporter != null) {
                      exporter(fileName, liveContextPreview)
                    } else {
                      val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, fileName)
                        putExtra(Intent.EXTRA_TEXT, liveContextPreview)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                      }
                      runCatching {
                        context.startActivity(Intent.createChooser(shareIntent, "Exportar contexto (.txt)"))
                      }.onFailure {
                        Toast.makeText(context, "No hay selector disponible para exportar.", Toast.LENGTH_SHORT).show()
                      }
                    }
                  },
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                  modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("export_ai_context_button")
                ) {
                  Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    text = "Exportar contexto",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                }
              }
            }
          }

          testStatusText?.let { msg ->
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = (if (testStatusSuccess) EmeraldAccent else RoseAccent).copy(alpha = 0.16f),
              border = BorderStroke(1.dp, if (testStatusSuccess) EmeraldAccent else RoseAccent)
            ) {
              Text(
                text = msg,
                fontSize = 12.sp,
                color = if (testStatusSuccess) EmeraldAccent else RoseAccent,
                modifier = Modifier.padding(10.dp)
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedButton(
              enabled = !isTestingConnection,
              onClick = {
                isTestingConnection = true
                testStatusText = "Probando conexión segura con $selectedModel ($selectedProvider)..."
                onTestGeminiConnection(apiKey, selectedModel, selectedProvider) { ok, reply ->
                  isTestingConnection = false
                  testStatusSuccess = ok
                  testStatusText = reply
                }
              },
              modifier = Modifier
                .weight(1f)
                .testTag("test_gemini_connection_button")
            ) {
              Text("Probar conexión", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }

            Button(
              onClick = performSaveAiConfig,
              colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
              modifier = Modifier
                .weight(1f)
                .testTag("save_ai_config_button")
            ) {
              Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(if (providerKeyStatus.hasKey && apiKey.isNotBlank()) "Rotar y guardar" else "Guardar IA", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
          }

          OutlinedButton(
            onClick = {
              apiKey = ""
              onClearAllAiKeys()
            },
            modifier = Modifier
              .fillMaxWidth()
              .testTag("clear_all_ai_keys_button")
          ) {
            Icon(Icons.Default.DeleteForever, contentDescription = null, tint = RoseAccent, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Borrar todas las claves de IA", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RoseAccent)
          }
        }
      }
    }

    // 4. SYSTEM PUSH NOTIFICATIONS MODULE
    if (currentSection == SettingsSection.NOTIFICATIONS) item {
      val notificationsPermitted = remember(context, state.obligations.size) {
        ReminderNotificationWorker.hasNotificationPermission(context)
      }
      FlujoAmoledCard(
        borderColor = AmberAccent.copy(alpha = 0.55f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = AmberAccent)
            Column {
              Text(
                text = "Notificaciones Push en Segundo Plano",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
              )
              Text(
                text = "WorkManager (vía principal + Periodic 24h) + AlarmManager exacto • Estado: $batteryStatusSummary",
                fontSize = 12.sp,
                color = EmeraldAccent,
                fontWeight = FontWeight.SemiBold
              )
            }
          }

          if (!notificationsPermitted) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = RoseAccent.copy(alpha = 0.14f),
              border = BorderStroke(1.dp, RoseAccent)
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                Text(
                  text = "Notificaciones desactivadas — actívalas para recibir avisos de pago",
                  fontSize = 13.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = RoseAccent
                )
                Text(
                  text = "Tus recordatorios siguen guardados y programados en segundo plano, pero el sistema requiere permiso para mostrarlos.",
                  fontSize = 12.sp,
                  color = MaterialTheme.colorScheme.onSurface
                )
                Button(
                  onClick = {
                    try {
                      val settingsIntent = android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                      }
                      context.startActivity(settingsIntent)
                    } catch (_: Exception) {
                    }
                  },
                  colors = ButtonDefaults.buttonColors(containerColor = RoseAccent, contentColor = Color.White),
                  modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("open_system_notification_settings_btn")
                ) {
                  Text("Activar notificaciones en el sistema", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
              }
            }
          }

          // PRIVACY IN NOTIFICATIONS SWITCH (Sección 3.3.2)
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text(
                text = "Ocultar montos en notificaciones",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
              )
              Text(
                text = "Omite cantidades en pesos ($) incluso con la pantalla desbloqueada y aplica VISIBILITY_SECRET en pantalla de bloqueo",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Switch(
              checked = state.securitySettings.hideNotificationAmounts,
              onCheckedChange = onToggleHideNotificationAmounts,
              modifier = Modifier.testTag("hide_notification_amounts_switch")
            )
          }

          HorizontalDivider()

          // ONGOING QUICK-ADD SILENT NOTIFICATION (Ronda 4 Punto 2 + v6.1.3 Respuesta Rápida)
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text(
                text = "Acceso rápido en notificaciones",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
              )
              Text(
                text = "Desde la notificación puedes escribir el monto sin abrir la app. Se usará tu cuenta predeterminada; para elegir otra cuenta usa el formulario.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Switch(
              checked = state.quickAddNotificationEnabled,
              onCheckedChange = onToggleQuickAddNotification,
              modifier = Modifier.testTag("quick_add_notification_switch")
            )
          }

          val quickLiquidAccounts = remember(state.accounts) {
            QuickAddNotificationManager.activeLiquidAccounts(state.accounts)
          }
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("quick_add_defaults_section"),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              Text(
                text = "Cuentas predeterminadas para respuesta en línea",
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold
              )
              if (quickLiquidAccounts.isEmpty()) {
                Text(
                  text = "Crea al menos una cuenta líquida activa (Débito o Efectivo) para registrar montos directamente desde la notificación.",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              } else {
                val resolvedExpenseId = state.quickAddDefaults.expenseAccountId
                  .takeIf { id -> quickLiquidAccounts.any { it.id == id } }
                  ?: quickLiquidAccounts.first().id
                val resolvedIncomeId = state.quickAddDefaults.incomeAccountId
                  .takeIf { id -> quickLiquidAccounts.any { it.id == id } }
                  ?: quickLiquidAccounts.first().id

                FlujoAccountDropdownSelector(
                  label = "Cuenta predeterminada para gastos",
                  accounts = quickLiquidAccounts,
                  selectedAccountId = resolvedExpenseId,
                  onSelectAccount = onSelectQuickAddExpenseAccount,
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quick_add_expense_account_selector")
                )

                FlujoAccountDropdownSelector(
                  label = "Cuenta predeterminada para ingresos",
                  accounts = quickLiquidAccounts,
                  selectedAccountId = resolvedIncomeId,
                  onSelectAccount = onSelectQuickAddIncomeAccount,
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quick_add_income_account_selector")
                )

                Text(
                  text = "Par predeterminado para transferencias (origen → destino):",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val selectedFromId = state.quickAddDefaults.transferFromAccountId
                  .takeIf { id -> quickLiquidAccounts.any { it.id == id } }
                  .orEmpty()
                val destCandidates = quickLiquidAccounts.filter { it.id != selectedFromId }
                val selectedToId = state.quickAddDefaults.transferToAccountId
                  .takeIf { id -> id.isNotBlank() && destCandidates.any { it.id == id } }
                  .orEmpty()

                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  FlujoAccountDropdownSelector(
                    label = "Origen",
                    accounts = quickLiquidAccounts,
                    selectedAccountId = selectedFromId,
                    includeUnlinkedOption = true,
                    unlinkedOptionLabel = "Sin par (abrir formulario)",
                    onSelectAccount = { newFrom ->
                      val nextTo = if (newFrom.isBlank() || newFrom == selectedToId) {
                        destCandidates.firstOrNull { it.id != newFrom }?.id.orEmpty()
                      } else {
                        selectedToId
                      }
                      onSelectQuickAddTransferPair(newFrom, if (newFrom.isBlank()) "" else nextTo)
                    },
                    modifier = Modifier
                      .weight(1f)
                      .testTag("quick_add_transfer_from_selector")
                  )
                  FlujoAccountDropdownSelector(
                    label = "Destino",
                    accounts = destCandidates,
                    selectedAccountId = selectedToId,
                    includeUnlinkedOption = true,
                    unlinkedOptionLabel = "Sin par (abrir formulario)",
                    onSelectAccount = { newTo ->
                      onSelectQuickAddTransferPair(selectedFromId, newTo)
                    },
                    modifier = Modifier
                      .weight(1f)
                      .testTag("quick_add_transfer_to_selector")
                  )
                }
              }
            }
          }

          Surface(
            shape = RoundedCornerShape(12.dp),
            color = EmeraldAccent.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, EmeraldAccent.copy(alpha = 0.4f))
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Protección de batería en WorkManager (setRequiresBatteryNotLow)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = EmeraldAccent
                  )
                  Text(
                    text = "Verifica el estado de batería antes de ejecutar recordatorios puntuales y la revisión periódica diaria en segundo plano.",
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                  checked = state.requireBatteryNotLowForNotifications,
                  onCheckedChange = { onToggleRequireBatteryNotLow(it) },
                  modifier = Modifier.testTag("workmanager_battery_not_low_switch")
                )
              }

              Text(
                text = if (state.requireBatteryNotLowForNotifications) {
                  "Restricción activa: Constraints.Builder().setRequiresBatteryNotLow(true) + verificación BatteryManager ($batteryStatusSummary). Si la batería está baja, WorkManager pospone tareas pesadas sin drenar energía."
                } else {
                  "Restricción desactivada: WorkManager ejecutará las tareas en segundo plano sin importar el nivel de batería ($batteryStatusSummary)."
                },
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurface
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Button(
              onClick = onTestImmediateNotification,
              colors = ButtonDefaults.buttonColors(containerColor = BluePrimaryDark, contentColor = Color.White),
              modifier = Modifier.weight(1f)
            ) {
              Icon(Icons.Default.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Probar ahora", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
              onClick = onAlertUpcoming7Days,
              modifier = Modifier.weight(1f)
            ) {
              Text("Alertar pagos (7 días)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
          }

          HorizontalDivider()

          Text(
            text = "Preconfiguración de Avisos en Pagos e Ingresos Programados:",
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            color = AmberAccent
          )
          Text(
            text = "Define cuándo recibir notificación antes de cada salario, ingreso recurrente, renta o mensualidad MSI. Se sincroniza con la sección de Pagos Programados.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            FlujoOptionDropdownSelector(
              label = "Anticipación por defecto:",
              options = listOf(
                "1" to "1 día antes (Preconfigurado)",
                "0" to "El mismo día",
                "2" to "2 días antes",
                "3" to "3 días antes",
                "7" to "7 días antes"
              ),
              selectedKey = defaultDaysBefore.toString(),
              onSelectOption = { defaultDaysBefore = it.toIntOrNull() ?: 1 },
              modifier = Modifier.weight(1.2f)
            )

            FlujoOptionDropdownSelector(
              label = "Hora del aviso:",
              options = listOf(
                "8" to "08:00 AM",
                "9" to "09:00 AM",
                "12" to "12:00 PM",
                "18" to "06:00 PM",
                "20" to "08:00 PM"
              ),
              selectedKey = defaultHour.toString(),
              onSelectOption = { defaultHour = it.toIntOrNull() ?: 9 },
              modifier = Modifier.weight(0.9f)
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedButton(
              onClick = { onUpdateDefaultReminderConfig(defaultDaysBefore, defaultHour, false) },
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("save_default_reminder_btn")
            ) {
              Text("Guardar", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
            Button(
              onClick = {
                onUpdateDefaultReminderConfig(defaultDaysBefore, defaultHour, true)
                onSyncAllObligationReminders()
              },
              colors = ButtonDefaults.buttonColors(containerColor = AmberAccent, contentColor = Color.Black),
              modifier = Modifier
                .weight(1f)
                .testTag("apply_default_reminder_to_all_btn")
            ) {
              Text("Aplicar a todos y sincronizar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
          }

          val activeObligations = remember(state.obligations) {
            state.obligations.filter { !it.done }
          }
          if (activeObligations.isNotEmpty()) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Text(
                    text = "Registros sincronizados (${activeObligations.count { it.reminderEnabled }}/${activeObligations.size} con aviso)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                  )
                  TextButton(
                    onClick = onSyncAllObligationReminders,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                  ) {
                    Text("Sincronizar alarmas", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = EmeraldAccent)
                  }
                }

                activeObligations.forEach { ob ->
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                      Text(
                        text = "${ob.title} (${if (ob.type == "INCOME") "Ingreso/Salario" else "Pago"} • ${FinancialEngine.money0(ob.amount)})",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                      )
                      Text(
                        text = if (ob.reminderEnabled) {
                          "Próximo aviso: ${FinancialEngine.nextReminderDateTimeLabel(ob)} (${FinancialEngine.reminderBadgeLabel(ob)})"
                        } else {
                          "Aviso desactivado"
                        },
                        fontSize = 11.sp,
                        color = if (ob.reminderEnabled) AmberAccent else MaterialTheme.colorScheme.onSurfaceVariant
                      )
                    }
                    Switch(
                      checked = ob.reminderEnabled,
                      onCheckedChange = { onToggleObligationReminder(ob) }
                    )
                  }
                }
              }
            }
          }

          HorizontalDivider()
          Text("Programar recordatorio personalizado:", fontSize = 12.sp, fontWeight = FontWeight.Bold)

          OutlinedTextField(
            value = reminderTitle,
            onValueChange = { reminderTitle = it },
            label = { Text("Título de la notificación") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
          )

          OutlinedTextField(
            value = reminderMessage,
            onValueChange = { reminderMessage = it },
            label = { Text("Mensaje del recordatorio") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
          )

          Text("Botones rápidos de programación:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            listOf(
              "En 10 seg" to 10L,
              "En 1 min" to 60L,
              "En 1 hora" to 3600L,
              "En 24 horas" to 86400L
            ).forEach { (label, secs) ->
              OutlinedButton(
                onClick = { onScheduleNotification(reminderTitle, reminderMessage, secs) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(32.dp)
              ) {
                Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold)
              }
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedTextField(
              value = customMinutes,
              onValueChange = { customMinutes = it },
              label = { Text("Minutos personalizados") },
              modifier = Modifier.weight(1f),
              singleLine = true
            )
            Button(
              onClick = {
                val mins = (customMinutes.toLongOrNull() ?: 5L).coerceAtLeast(1L)
                onScheduleNotification(reminderTitle, reminderMessage, mins * 60L)
              },
              colors = ButtonDefaults.buttonColors(containerColor = AmberAccent, contentColor = Color.Black)
            ) {
              Text("Programar", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
          }
        }
      }
    }

    // 5. WIDGET SKIN & CUSTOM 11-PART THEME EDITOR (Ronda 4 Punto 3 / v6.2.31 §5)
    if (currentSection == SettingsSection.APPEARANCE) item {
      var editingWidgetPart by remember { mutableStateOf<WidgetThemePart?>(null) }
      val activePreviewColors = remember(state.widgetSkin, state.customWidgetTheme) {
        if (state.widgetSkin == WidgetSkin.CUSTOM) {
          state.customWidgetTheme
        } else {
          WidgetPreferences.presetToCustomColors(state.widgetSkin)
        }
      }
      val lowContrastWarnings = remember(state.widgetSkin, state.customWidgetTheme) {
        if (state.widgetSkin == WidgetSkin.CUSTOM) {
          WidgetPreferences.evaluateLowContrastWarnings(state.customWidgetTheme, minRatio = 3.0)
        } else {
          emptyList()
        }
      }

      FlujoAmoledCard(
        borderColor = BluePrimaryDark.copy(alpha = 0.55f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Default.Widgets, contentDescription = null, tint = BluePrimaryDark)
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Estilo (Skin) de Widgets",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
              )
              Text(
                text = "Aplica a los 4 widgets (Compacto, Rápido, Resumen e Insights/Gráfica) respetando esquinas redondeadas.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          // Selector de preset (Oscuro AMOLED, Claro M3, Acento Zafiro, Personalizado)
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            WidgetSkin.entries.forEach { skin ->
              FilterChip(
                selected = state.widgetSkin == skin,
                onClick = { onSelectWidgetSkin(skin) },
                label = {
                  Text(
                    text = skin.displayName,
                    fontSize = 12.sp,
                    fontWeight = if (state.widgetSkin == skin) FontWeight.ExtraBold else FontWeight.SemiBold
                  )
                },
                modifier = Modifier.testTag("widget_skin_${skin.key}")
              )
            }
          }

          // Vista previa en vivo del widget efectivo
          WidgetThemeLivePreviewCard(
            colors = activePreviewColors,
            hideAmounts = state.hideAmountsOnHome
          )

          // Aviso suave (no bloqueante) cuando algún texto tiene contraste muy bajo
          if (lowContrastWarnings.isNotEmpty()) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = AmberAccent.copy(alpha = 0.14f),
              border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.55f)),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("widget_theme_low_contrast_warning")
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                Icon(
                  imageVector = Icons.Default.Warning,
                  contentDescription = null,
                  tint = AmberAccent,
                  modifier = Modifier.size(18.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(
                    text = "Aviso de contraste bajo",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                  )
                  Text(
                    text = lowContrastWarnings.joinToString(" • ") { w ->
                      "${w.pairLabel} (${String.format(java.util.Locale.US, "%.1f", w.ratio)}:1)"
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }
            }
          }

          HorizontalDivider()

          // Encabezado de colores personalizables por parte + botón Restablecer
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
              Text(
                text = "Colores por parte (Personalizado)",
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold
              )
              Text(
                text = "Editar cualquier parte cambia a Personalizado. Volver a un preset conserva tus colores guardados.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            OutlinedButton(
              onClick = onResetCustomWidgetTheme,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("widget_theme_reset_btn")
            ) {
              Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Restablecer", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
          }

          // Lista de las 11 partes editables
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WidgetThemePart.entries.forEach { part ->
              val currentHex = state.customWidgetTheme.hexFor(part)
              val swatchColor = FinancialEngine.parseHexColor(currentHex)
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                  .fillMaxWidth()
                  .heightIn(min = 48.dp)
                  .clip(RoundedCornerShape(12.dp))
                  .clickable { editingWidgetPart = part }
                  .testTag("widget_theme_part_${part.key}")
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                  Box(
                    modifier = Modifier
                      .size(28.dp)
                      .clip(CircleShape)
                      .background(swatchColor)
                      .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = part.displayName,
                      fontSize = 12.5.sp,
                      fontWeight = FontWeight.Bold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis
                    )
                    Text(
                      text = part.description,
                      fontSize = 11.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis
                    )
                  }
                  Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                  ) {
                    Text(
                      text = currentHex.uppercase(),
                      fontSize = 11.sp,
                      fontWeight = FontWeight.ExtraBold,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                  }
                }
              }
            }
          }
        }
      }

      editingWidgetPart?.let { part ->
        WidgetPartColorPickerDialog(
          part = part,
          initialHex = state.customWidgetTheme.hexFor(part),
          onDismiss = { editingWidgetPart = null },
          onApply = { cleanHex ->
            onUpdateCustomWidgetThemePart(part, cleanHex)
            editingWidgetPart = null
          }
        )
      }
    }

    // 6. PERSISTENT APP LOGGER VIEWER & EXPORT (Rondas 4 y 4.1)
    if (currentSection == SettingsSection.LOGS) item {
      var logRefreshTick by remember { mutableIntStateOf(0) }
      var showClearLogConfirm by remember { mutableStateOf(false) }
      var logLines by remember { mutableStateOf<List<String>>(emptyList()) }
      val settingsScope = rememberCoroutineScope()

      LaunchedEffect(logRefreshTick, state.appLogDebugEnabled, state.currentScreen) {
        logLines = withContext(Dispatchers.IO) {
          AppLogger.readRecentLines(context, limit = 150)
        }
      }

      FlujoAmoledCard(
        borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Default.BugReport, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Registro de errores y eventos (Logdebug)",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
              )
              Text(
                text = "Registra datos técnicos de dispositivo, red/VPN/DNS, fases del importador y navegador, navegación y errores (máx. 2 × 2 MB). Nunca guarda contraseñas, cookies, tokens, nombres de cuenta ni montos.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text(
                text = "Registro detallado (DEBUG)",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
              )
              Text(
                text = "Añade trazas de progreso del navegador, navegación de pantallas y sincronización. INFO, WARN y ERROR siempre se registran.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Switch(
              checked = state.appLogDebugEnabled,
              onCheckedChange = {
                onToggleAppLogDebug(it)
                logRefreshTick++
              },
              modifier = Modifier.testTag("log_debug_switch")
            )
          }

          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 120.dp, max = 240.dp)
              .testTag("app_logs_viewer"),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              if (logLines.isEmpty()) {
                Text(
                  text = "Sin eventos recientes registrados.",
                  fontSize = 11.5.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              } else {
                logLines.take(150).forEach { line ->
                  Text(
                    text = line,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface
                  )
                }
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Button(
              onClick = {
                settingsScope.launch {
                  val shareIntent = withContext(Dispatchers.IO) {
                    AppLogger.createShareLogIntent(context)
                  }
                  if (shareIntent != null) {
                    try {
                      context.startActivity(Intent.createChooser(shareIntent, "Exportar registro (.txt)"))
                    } catch (e: Exception) {
                      AppLogger.w("SettingsLogs", "No se pudo lanzar selector para compartir log", e)
                      Toast.makeText(context, "No hay aplicación disponible para compartir el log.", Toast.LENGTH_SHORT).show()
                    }
                  } else {
                    Toast.makeText(context, "No se pudo preparar el archivo de log.", Toast.LENGTH_SHORT).show()
                  }
                }
              },
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("export_log_btn")
            ) {
              Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Exportar log", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
              onClick = { showClearLogConfirm = true },
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("clear_log_btn")
            ) {
              Icon(Icons.Default.Delete, contentDescription = null, tint = RoseAccent, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Limpiar log", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RoseAccent)
            }
          }
        }
      }

      if (showClearLogConfirm) {
        AlertDialog(
          onDismissRequest = { showClearLogConfirm = false },
          title = { Text("¿Limpiar registro de eventos?", fontWeight = FontWeight.Bold) },
          text = { Text("Se borrarán los archivos app_log.txt y app_log.1.txt actuales. Tus cuentas y respaldos no se verán afectados.") },
          confirmButton = {
            Button(
              onClick = {
                AppLogger.clearLogs(context)
                logRefreshTick++
                showClearLogConfirm = false
                Toast.makeText(context, "Registro de eventos limpiado", Toast.LENGTH_SHORT).show()
              },
              colors = ButtonDefaults.buttonColors(containerColor = RoseAccent, contentColor = Color.White),
              modifier = Modifier.testTag("confirm_clear_log_btn")
            ) {
              Text("Limpiar", fontWeight = FontWeight.Bold)
            }
          },
          dismissButton = {
            OutlinedButton(onClick = { showClearLogConfirm = false }) {
              Text("Cancelar")
            }
          }
        )
      }
    }

    // 7. ABOUT SECTION (6.2.29)
    if (currentSection == SettingsSection.ABOUT) {
      item {
        SettingsAboutSectionContent(state = state)
      }
    }

    item { Spacer(modifier = Modifier.height(72.dp)) }
    }
  }

  if (showUnsavedDialog && activeSection != null) {
    SettingsUnsavedChangesDialog(
      sectionTitle = activeSection.title,
      onKeepEditing = { showUnsavedDialog = false },
      onDiscardAndExit = {
        showUnsavedDialog = false
        discardSectionDrafts(activeSection)
        activeSectionKey = null
      },
      onSaveAndExit = when (activeSection) {
        SettingsSection.AI_COPILOT -> {
          {
            showUnsavedDialog = false
            performSaveAiConfig()
            activeSectionKey = null
          }
        }
        SettingsSection.NOTIFICATIONS -> {
          {
            showUnsavedDialog = false
            onUpdateDefaultReminderConfig(defaultDaysBefore, defaultHour, false)
            activeSectionKey = null
          }
        }
        else -> null
      }
    )
  }

  if (showCustomColorDialog) {
    CustomThemeColorPickerDialog(
      initialHex = state.customThemeColorHex ?: currentPalette.hex,
      themeMode = state.themeMode,
      isDarkTheme = state.isDarkTheme,
      onDismiss = { showCustomColorDialog = false },
      onApply = { chosenHex ->
        showCustomColorDialog = false
        onSelectCustomThemeColor(chosenHex)
      }
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryManagerScreen(
  accounts: List<AccountEntity>,
  categories: List<AccountCategoryEntity>,
  onBackToSettings: () -> Unit,
  onAddCategory: (accountId: String, name: String, type: String, icon: String) -> Unit,
  onUpdateCategory: (AccountCategoryEntity, String, String, String) -> Unit,
  onDeleteCategory: (String) -> Unit,
  onMoveCategory: (AccountCategoryEntity, String) -> Unit,
  onCopyCategory: (AccountCategoryEntity, String) -> Unit,
  onResetDefaults: (AccountEntity) -> Unit
) {
  BackHandler { onBackToSettings() }

  var selectedAccountId by remember(accounts) {
    mutableStateOf(accounts.firstOrNull()?.id ?: "")
  }
  val selectedAccount = accounts.find { it.id == selectedAccountId }

  var newCatName by remember { mutableStateOf("") }
  var newCatType by remember { mutableStateOf("EXPENSE") }
  var newCatIcon by remember { mutableStateOf("Utensils") }

  var editingCat by remember { mutableStateOf<AccountCategoryEntity?>(null) }

  val accountCats = remember(categories, selectedAccountId) {
    categories.filter { it.accountId == selectedAccountId }
  }
  val incomeCats = remember(accountCats) { accountCats.filter { it.type == "INCOME" } }
  val expenseCats = remember(accountCats) { accountCats.filter { it.type == "EXPENSE" } }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    // 1. HEADER & BACK NAVIGATION BAR
    item {
      FlujoAmoledCard(
        borderColor = VioletAccent.copy(alpha = 0.6f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              modifier = Modifier.weight(1f)
            ) {
              Box(
                modifier = Modifier
                  .size(42.dp)
                  .clip(RoundedCornerShape(12.dp))
                  .background(VioletAccent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
              ) {
                Icon(
                  Icons.Default.Category,
                  contentDescription = null,
                  tint = VioletAccent,
                  modifier = Modifier.size(24.dp)
                )
              }
              Column {
                Text(
                  text = "Gestor de Categorías por Cuenta",
                  fontWeight = FontWeight.ExtraBold,
                  fontSize = 16.sp
                )
                Text(
                  text = "Pantalla dedicada • Catálogo grande de iconos y botones ergonómicos",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }

            OutlinedButton(
              onClick = onBackToSettings,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
              modifier = Modifier.height(40.dp)
            ) {
              Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Ajustes", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
          }

          if (accounts.isEmpty()) {
            Text(
              text = "Primero crea al menos una cuenta o tarjeta en Cuentas y préstamos para gestionar sus categorías.",
              color = AmberAccent,
              fontSize = 13.sp
            )
          } else {
            FlujoAccountDropdownSelector(
              label = "Cuenta o tarjeta seleccionada:",
              accounts = accounts,
              selectedAccountId = selectedAccountId,
              includeAllOption = false,
              onSelectAccount = { id -> if (id.isNotBlank()) selectedAccountId = id }
            )
          }
        }
      }
    }

    if (accounts.isNotEmpty()) {
      // 2. NEW CATEGORY CREATOR WITH LARGE ICON GRID BOX
      item {
        FlujoAmoledCard(
          cornerRadius = 18.dp,
          contentPadding = PaddingValues(16.dp)
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            Text(
              text = "Crear nueva categoría en ${selectedAccount?.name ?: "esta cuenta"}",
              fontSize = 14.sp,
              fontWeight = FontWeight.ExtraBold
            )

            OutlinedTextField(
              value = newCatName,
              onValueChange = { newCatName = it },
              label = { Text("Nombre de la nueva categoría") },
              placeholder = { Text("Ej. Supermercado, Gasolina, Farmacia, Bono...") },
              modifier = Modifier.fillMaxWidth(),
              singleLine = true
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text(
                text = "Tipo de columna:",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              FilterChip(
                selected = newCatType == "EXPENSE",
                onClick = { newCatType = "EXPENSE" },
                label = {
                  Text(
                    "Gasto",
                    fontSize = 13.sp,
                    fontWeight = if (newCatType == "EXPENSE") FontWeight.ExtraBold else FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                  )
                }
              )
              FilterChip(
                selected = newCatType == "INCOME",
                onClick = { newCatType = "INCOME" },
                label = {
                  Text(
                    "Ingreso",
                    fontSize = 13.sp,
                    fontWeight = if (newCatType == "INCOME") FontWeight.ExtraBold else FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                  )
                }
              )
            }

            // Large Icon Picker Box
            CategoryIconGridBox(
              selectedIconKey = newCatIcon,
              accentColor = if (newCatType == "INCOME") EmeraldAccent else BluePrimaryDark,
              onSelectIcon = { newCatIcon = it }
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              if (selectedAccount != null) {
                OutlinedButton(
                  onClick = { onResetDefaults(selectedAccount) },
                  modifier = Modifier.height(44.dp)
                ) {
                  Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Restaurar por defecto", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
              }
              Button(
                enabled = newCatName.isNotBlank() && selectedAccountId.isNotBlank(),
                onClick = {
                  onAddCategory(selectedAccountId, newCatName, newCatType, newCatIcon)
                  newCatName = ""
                },
                colors = ButtonDefaults.buttonColors(
                  containerColor = if (newCatType == "INCOME") EmeraldAccent else BluePrimaryDark,
                  contentColor = Color.White
                ),
                modifier = Modifier.height(44.dp)
              ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Agregar categoría", fontSize = 13.sp, fontWeight = FontWeight.Bold)
              }
            }
          }
        }
      }

      // 3. TWO IMPROVED COLUMNS: INGRESOS & GASTOS WITH LARGE ERGONOMIC ACTION BUTTONS
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.Top
        ) {
          // Column 1: INGRESOS
          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = EmeraldAccent.copy(alpha = 0.22f),
              border = BorderStroke(1.5.dp, EmeraldAccent.copy(alpha = 0.6f))
            ) {
              Text(
                text = "INGRESOS (${incomeCats.size})",
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                color = EmeraldAccent,
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 12.dp, vertical = 10.dp)
              )
            }
            incomeCats.forEach { cat ->
              CategoryItemCard(
                cat = cat,
                otherAccounts = accounts.filter { it.id != selectedAccountId },
                accent = EmeraldAccent,
                onEdit = { editingCat = cat },
                onDelete = { onDeleteCategory(cat.id) },
                onMoveTo = { targetAccId -> onMoveCategory(cat, targetAccId) },
                onCopyTo = { targetAccId -> onCopyCategory(cat, targetAccId) }
              )
            }
          }

          // Column 2: GASTOS
          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = RoseAccent.copy(alpha = 0.22f),
              border = BorderStroke(1.5.dp, RoseAccent.copy(alpha = 0.6f))
            ) {
              Text(
                text = "GASTOS (${expenseCats.size})",
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                color = RoseAccent,
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 12.dp, vertical = 10.dp)
              )
            }
            expenseCats.forEach { cat ->
              CategoryItemCard(
                cat = cat,
                otherAccounts = accounts.filter { it.id != selectedAccountId },
                accent = RoseAccent,
                onEdit = { editingCat = cat },
                onDelete = { onDeleteCategory(cat.id) },
                onMoveTo = { targetAccId -> onMoveCategory(cat, targetAccId) },
                onCopyTo = { targetAccId -> onCopyCategory(cat, targetAccId) }
              )
            }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(72.dp)) }
  }

  editingCat?.let { target ->
    EditCategoryModal(
      category = target,
      onDismiss = { editingCat = null },
      onSave = { newName, newIcon, newType ->
        onUpdateCategory(target, newName, newIcon, newType)
        editingCat = null
      }
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryIconGridBox(
  selectedIconKey: String,
  accentColor: Color,
  onSelectIcon: (String) -> Unit
) {
  var iconSearch by remember { mutableStateOf("") }
  val filteredIcons = remember(iconSearch) {
    if (iconSearch.isBlank()) {
      IconMapper.AVAILABLE_ICONS
    } else {
      IconMapper.AVAILABLE_ICONS.filter { (key, label) ->
        label.contains(iconSearch, ignoreCase = true) || key.contains(iconSearch, ignoreCase = true)
      }
    }
  }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Text(
        text = "Selecciona un icono (${IconMapper.AVAILABLE_ICONS.size} disponibles):",
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
      val currentLabel = IconMapper.AVAILABLE_ICONS.find { it.first == selectedIconKey }?.second ?: selectedIconKey
      Surface(
        shape = RoundedCornerShape(8.dp),
        color = accentColor.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accentColor)
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          Icon(
            imageVector = IconMapper.getIcon(selectedIconKey),
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(16.dp)
          )
          Text(
            text = currentLabel,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = accentColor
          )
        }
      }
    }

    OutlinedTextField(
      value = iconSearch,
      onValueChange = { iconSearch = it },
      label = { Text("Buscar icono (ej. comida, auto, luz, salud, ahorro...)") },
      leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
      trailingIcon = {
        if (iconSearch.isNotBlank()) {
          IconButton(onClick = { iconSearch = "" }) {
            Icon(Icons.Default.Close, contentDescription = "Limpiar búsqueda", modifier = Modifier.size(18.dp))
          }
        }
      },
      modifier = Modifier.fillMaxWidth(),
      singleLine = true
    )

    // Large Scrollable Multi-Row Icon Grid Box
    Surface(
      shape = RoundedCornerShape(14.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 190.dp, max = 310.dp)
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(12.dp)
      ) {
        FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          filteredIcons.forEach { (iconKey, iconLabel) ->
            val selected = selectedIconKey == iconKey
            Surface(
              modifier = Modifier
                .widthIn(min = 92.dp)
                .clickable { onSelectIcon(iconKey) },
              shape = RoundedCornerShape(12.dp),
              color = if (selected) accentColor.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
              border = BorderStroke(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) accentColor else MaterialTheme.colorScheme.outline
              )
            ) {
              Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                Icon(
                  imageVector = IconMapper.getIcon(iconKey),
                  contentDescription = iconLabel,
                  tint = if (selected) accentColor else MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.size(26.dp)
                )
                Text(
                  text = iconLabel,
                  fontSize = 11.sp,
                  fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                  color = if (selected) accentColor else MaterialTheme.colorScheme.onSurface
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CategoryItemCard(
  cat: AccountCategoryEntity,
  otherAccounts: List<AccountEntity>,
  accent: Color,
  onEdit: () -> Unit,
  onDelete: () -> Unit,
  onMoveTo: (String) -> Unit,
  onCopyTo: (String) -> Unit
) {
  var showMoveMenu by remember { mutableStateOf(false) }
  var showCopyMenu by remember { mutableStateOf(false) }

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      // Top section: Large Icon Badge + Full Category Name
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
          .fillMaxWidth()
          .clickable { onEdit() }
      ) {
        Box(
          modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(accent.copy(alpha = 0.18f)),
          contentAlignment = Alignment.Center
        ) {
          Icon(
            imageVector = IconMapper.getIcon(cat.icon),
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(22.dp)
          )
        }
        Text(
          text = cat.name,
          fontSize = 13.sp,
          fontWeight = FontWeight.Bold,
          lineHeight = 17.sp,
          modifier = Modifier.weight(1f)
        )
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

      // Bottom section: Ergonomic, well-spaced large action buttons
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
      ) {
        // 1. Edit Button
        Surface(
          modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onEdit() },
          shape = RoundedCornerShape(10.dp),
          color = BluePrimaryDark.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, BluePrimaryDark.copy(alpha = 0.45f))
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              Icons.Default.Edit,
              contentDescription = "Editar categoría",
              tint = BluePrimaryDark,
              modifier = Modifier.size(20.dp)
            )
          }
        }

        if (otherAccounts.isNotEmpty()) {
          // 2. Move Button
          Box {
            Surface(
              modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { showMoveMenu = true },
              shape = RoundedCornerShape(10.dp),
              color = VioletAccent.copy(alpha = 0.14f),
              border = BorderStroke(1.dp, VioletAccent.copy(alpha = 0.45f))
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  Icons.Default.DriveFileMove,
                  contentDescription = "Mover a otra cuenta",
                  tint = VioletAccent,
                  modifier = Modifier.size(20.dp)
                )
              }
            }
            DropdownMenu(expanded = showMoveMenu, onDismissRequest = { showMoveMenu = false }) {
              otherAccounts.forEach { acc ->
                DropdownMenuItem(
                  text = { Text("Mover a ${acc.name}", fontSize = 13.sp, fontWeight = FontWeight.Medium) },
                  onClick = {
                    showMoveMenu = false
                    onMoveTo(acc.id)
                  }
                )
              }
            }
          }

          // 3. Copy Button
          Box {
            Surface(
              modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { showCopyMenu = true },
              shape = RoundedCornerShape(10.dp),
              color = EmeraldAccent.copy(alpha = 0.14f),
              border = BorderStroke(1.dp, EmeraldAccent.copy(alpha = 0.45f))
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  Icons.Default.ContentCopy,
                  contentDescription = "Copiar a otra cuenta",
                  tint = EmeraldAccent,
                  modifier = Modifier.size(19.dp)
                )
              }
            }
            DropdownMenu(expanded = showCopyMenu, onDismissRequest = { showCopyMenu = false }) {
              otherAccounts.forEach { acc ->
                DropdownMenuItem(
                  text = { Text("Copiar a ${acc.name}", fontSize = 13.sp, fontWeight = FontWeight.Medium) },
                  onClick = {
                    showCopyMenu = false
                    onCopyTo(acc.id)
                  }
                )
              }
            }
          }
        }

        // 4. Delete Button
        Surface(
          modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onDelete() },
          shape = RoundedCornerShape(10.dp),
          color = RoseAccent.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, RoseAccent.copy(alpha = 0.45f))
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              Icons.Default.Delete,
              contentDescription = "Eliminar categoría",
              tint = RoseAccent,
              modifier = Modifier.size(20.dp)
            )
          }
        }
      }
    }
  }
}

@Composable
private fun EditCategoryModal(
  category: AccountCategoryEntity,
  onDismiss: () -> Unit,
  onSave: (String, String, String) -> Unit
) {
  var name by remember { mutableStateOf(category.name) }
  var icon by remember { mutableStateOf(category.icon) }
  var type by remember { mutableStateOf(category.type) }

  FlujoSafeModalDialog(
    title = "Editar categoría",
    subtitle = "Cambia el nombre, tipo de columna o elige un icono grande del catálogo",
    onDismiss = onDismiss,
    footer = {
      TextButton(onClick = onDismiss) {
        Text("Cancelar")
      }
      Spacer(modifier = Modifier.width(8.dp))
      Button(
        enabled = name.isNotBlank(),
        onClick = { onSave(name, icon, type) },
        colors = ButtonDefaults.buttonColors(
          containerColor = if (type == "INCOME") EmeraldAccent else BluePrimaryDark,
          contentColor = Color.White
        )
      ) {
        Text("Guardar cambios", fontWeight = FontWeight.Bold)
      }
    }
  ) {
    OutlinedTextField(
      value = name,
      onValueChange = { name = it },
      label = { Text("Nombre de la categoría") },
      modifier = Modifier.fillMaxWidth(),
      singleLine = true
    )

    Row(
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Text("Tipo:", fontSize = 12.sp, fontWeight = FontWeight.Bold)
      FilterChip(
        selected = type == "EXPENSE",
        onClick = { type = "EXPENSE" },
        label = { Text("Gasto", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
      )
      FilterChip(
        selected = type == "INCOME",
        onClick = { type = "INCOME" },
        label = { Text("Ingreso", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
      )
    }

    CategoryIconGridBox(
      selectedIconKey = icon,
      accentColor = if (type == "INCOME") EmeraldAccent else BluePrimaryDark,
      onSelectIcon = { icon = it }
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomThemeColorPickerDialog(
  initialHex: String?,
  themeMode: String,
  isDarkTheme: Boolean,
  onDismiss: () -> Unit,
  onApply: (String) -> Unit
) {
  val startingHex = remember(initialHex) {
    FinancialEnums.sanitizeCustomThemeHex(initialHex) ?: "#2563EB"
  }
  var hexInput by remember { mutableStateOf(startingHex) }
  var selectedHue by remember {
    mutableFloatStateOf(
      FinancialEngine.colorToHsv(FinancialEngine.parseHexColor(startingHex))[0]
    )
  }

  val validHex = FinancialEnums.sanitizeCustomThemeHex(hexInput)
  val previewHex = validHex ?: "#2563EB"
  val previewScheme = remember(previewHex, themeMode, isDarkTheme) {
    buildFlujoM3ColorScheme(
      themeColorKey = M3ThemePalettes.CUSTOM_THEME_COLOR_KEY,
      themeMode = themeMode,
      systemInDarkTheme = isDarkTheme,
      customThemeColorHex = previewHex
    )
  }
  val primaryContrast = remember(previewScheme) {
    M3ThemePalettes.wcagContrastRatio(previewScheme.onPrimary, previewScheme.primary)
  }
  val hueShades = remember(selectedHue.roundToInt()) {
    FinancialEngine.generateShadesForHue(selectedHue)
  }

  FlujoSafeModalDialog(
    onDismiss = onDismiss,
    title = "Color personalizado Material 3",
    subtitle = "Elige matiz, tono o escribe #RRGGBB y revisa la vista previa",
    footer = {
      OutlinedButton(
        onClick = onDismiss,
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("custom_theme_cancel_button")
      ) {
        Text("Cancelar", fontWeight = FontWeight.SemiBold)
      }
      Spacer(modifier = Modifier.width(8.dp))
      Button(
        enabled = validHex != null,
        onClick = { validHex?.let(onApply) },
        colors = ButtonDefaults.buttonColors(
          containerColor = previewScheme.primary,
          contentColor = previewScheme.onPrimary
        ),
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("custom_theme_apply_button")
      ) {
        Text("Aplicar", fontWeight = FontWeight.Bold)
      }
    }
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      // 1. Espectro de tono (Hue)
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text(
            text = "1. Espectro de tono",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
          )
          Text(
            text = "Matiz ${selectedHue.roundToInt()}°",
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = previewScheme.primary
          )
        }
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(HueSpectrumColors))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(50)),
          contentAlignment = Alignment.Center
        ) {
          Slider(
            value = selectedHue,
            onValueChange = { newHue ->
              selectedHue = newHue
              hexInput = FinancialEngine.hsvToHex(newHue, 0.85f, 0.92f)
            },
            valueRange = 0f..360f,
            colors = SliderDefaults.colors(
              thumbColor = Color.White,
              activeTrackColor = Color.Transparent,
              inactiveTrackColor = Color.Transparent
            ),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("custom_theme_hue_slider")
          )
        }
      }

      // 2. Paleta de tonos para el matiz seleccionado
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = "2. Paleta de tonos",
          fontSize = 12.sp,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurface
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          hueShades.forEachIndexed { idx, shadeHex ->
            val shadeColor = FinancialEngine.parseHexColor(shadeHex)
            val onShade = M3ThemePalettes.pickBestOnColor(shadeColor, Color.White, Color.Black)
            val isShadeSelected = hexInput.equals(shadeHex, ignoreCase = true)
            Surface(
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(40.dp)
                .clip(CircleShape)
                .clickable { hexInput = shadeHex.uppercase() }
                .testTag("custom_theme_shade_$idx"),
              shape = CircleShape,
              color = shadeColor,
              border = BorderStroke(
                width = if (isShadeSelected) 3.dp else 1.dp,
                color = if (isShadeSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant
              )
            ) {
              Box(contentAlignment = Alignment.Center) {
                if (isShadeSelected) {
                  Icon(
                    Icons.Default.Check,
                    contentDescription = "Tono $shadeHex seleccionado",
                    tint = onShade,
                    modifier = Modifier.size(16.dp)
                  )
                }
              }
            }
          }
        }
      }

      // 3. Campo Hex (#RRGGBB)
      val hexError = hexInput.isNotBlank() && validHex == null
      OutlinedTextField(
        value = hexInput,
        onValueChange = { raw ->
          val cleaned = raw.trim().take(7)
          hexInput = if (cleaned.isNotEmpty() && !cleaned.startsWith("#")) "#$cleaned".take(7) else cleaned
          FinancialEnums.sanitizeCustomThemeHex(hexInput)?.let { valid ->
            selectedHue = FinancialEngine.colorToHsv(FinancialEngine.parseHexColor(valid))[0]
          }
        },
        label = { Text("Código Hex (#RRGGBB)") },
        placeholder = { Text("#2563EB") },
        isError = hexError,
        supportingText = {
          Text(
            text = if (hexError) "Usa exactamente formato #RRGGBB (ej. #2563EB)"
            else "Formato válido: 6 dígitos hexadecimales",
            fontSize = 11.sp
          )
        },
        leadingIcon = {
          Box(
            modifier = Modifier
              .size(22.dp)
              .clip(CircleShape)
              .background(if (validHex != null) FinancialEngine.parseHexColor(validHex) else MaterialTheme.colorScheme.surfaceVariant)
              .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
          )
        },
        singleLine = true,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("custom_theme_hex_input")
      )

      // 4. Vista previa en vivo con botón de ejemplo y contenedor M3
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = previewScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, previewScheme.outlineVariant)
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = "Vista previa en vivo",
              fontSize = 12.sp,
              fontWeight = FontWeight.ExtraBold,
              color = MaterialTheme.colorScheme.onSurface
            )
            Text(
              text = "Contraste ${"%.1f".format(primaryContrast)}:1 • AA ✓",
              fontSize = 11.sp,
              fontWeight = FontWeight.SemiBold,
              color = previewScheme.primary
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Button(
              onClick = {},
              colors = ButtonDefaults.buttonColors(
                containerColor = previewScheme.primary,
                contentColor = previewScheme.onPrimary
              ),
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("custom_theme_preview_button")
            ) {
              Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Botón de ejemplo", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }

            Surface(
              shape = RoundedCornerShape(12.dp),
              color = previewScheme.primaryContainer
            ) {
              Text(
                text = "Contenedor M3",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = previewScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SettingsContextToggleRow(
  label: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 48.dp)
      .clickable { onCheckedChange(!checked) }
      .padding(vertical = 2.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(
      text = label,
      fontSize = 12.sp,
      fontWeight = FontWeight.Medium,
      modifier = Modifier.weight(1f)
    )
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = Modifier.testTag(testTag)
    )
  }
}

@Composable
private fun WidgetThemeLivePreviewCard(
  colors: WidgetCustomThemeColors,
  hideAmounts: Boolean
) {
  val bgColor = FinancialEngine.parseHexColor(colors.backgroundHex)
  val surfaceColor = FinancialEngine.parseHexColor(colors.cardSurfaceHex)
  val primaryTextColor = FinancialEngine.parseHexColor(colors.primaryTextHex)
  val secondaryTextColor = FinancialEngine.parseHexColor(colors.secondaryTextHex)
  val positiveColor = FinancialEngine.parseHexColor(colors.positiveTextHex)
  val negativeColor = FinancialEngine.parseHexColor(colors.negativeTextHex)
  val accentColor = FinancialEngine.parseHexColor(colors.accentTextHex)
  val btnBgColor = FinancialEngine.parseHexColor(colors.buttonBackgroundHex)
  val btnContentColor = FinancialEngine.parseHexColor(colors.buttonContentHex)
  val borderColor = FinancialEngine.parseHexColor(colors.borderHex)
  val chartBarColor = FinancialEngine.parseHexColor(colors.chartBarHex)

  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(
      text = "Vista previa en vivo",
      fontSize = 11.sp,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = bgColor,
      border = BorderStroke(1.5.dp, borderColor),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("widget_theme_live_preview")
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text(
            text = "FlujoControl • Vista previa",
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            color = accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = "Hoy",
            fontSize = 10.sp,
            color = secondaryTextColor
          )
        }

        Surface(
          shape = RoundedCornerShape(12.dp),
          color = surfaceColor,
          border = BorderStroke(1.dp, borderColor.copy(alpha = 0.65f)),
          modifier = Modifier.fillMaxWidth()
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text("Disponible", fontSize = 10.sp, color = secondaryTextColor)
              Text(
                text = if (hideAmounts) HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT else "+$12,450.50",
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = positiveColor
              )
              Text(
                text = if (hideAmounts) "Gastos: ${HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT}" else "Deuda: -$3,210.00",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = negativeColor
              )
            }
            Column(
              horizontalAlignment = Alignment.End,
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Text("Gastos 7d", fontSize = 10.sp, color = primaryTextColor, fontWeight = FontWeight.Bold)
              Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.height(26.dp)
              ) {
                listOf(0.45f, 0.85f, 0.30f, 1f, 0.60f).forEach { frac ->
                  Box(
                    modifier = Modifier
                      .width(8.dp)
                      .height((24f * frac).dp)
                      .clip(RoundedCornerShape(3.dp))
                      .background(chartBarColor)
                  )
                }
              }
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text(
            text = "Próx: Renta (01-05)",
            fontSize = 11.sp,
            color = primaryTextColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
          )
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = btnBgColor,
            border = BorderStroke(1.dp, borderColor.copy(alpha = 0.6f))
          ) {
            Text(
              text = "+ Movimiento",
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = btnContentColor,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WidgetPartColorPickerDialog(
  part: WidgetThemePart,
  initialHex: String,
  onDismiss: () -> Unit,
  onApply: (String) -> Unit
) {
  val startingHex = remember(initialHex) {
    WidgetPreferences.sanitizeHexOrNull(initialHex) ?: "#2563EB"
  }
  var hexInput by remember(startingHex) { mutableStateOf(startingHex) }
  var selectedHue by remember(startingHex) {
    mutableFloatStateOf(
      FinancialEngine.colorToHsv(FinancialEngine.parseHexColor(startingHex))[0]
    )
  }

  val validHex = WidgetPreferences.sanitizeHexOrNull(hexInput)
  val previewColor = FinancialEngine.parseHexColor(validHex ?: startingHex)
  val onPreview = M3ThemePalettes.pickBestOnColor(previewColor, Color.White, Color.Black)
  val hueShades = remember(selectedHue.roundToInt()) {
    FinancialEngine.generateShadesForHue(selectedHue)
  }
  val quickSwatches = remember {
    listOf(
      "#0F172A", "#1E293B", "#334155", "#64748B", "#CBD5E1", "#F8FAFC", "#FFFFFF",
      "#10B981", "#34D399", "#047857", "#EF4444", "#F87171", "#B91C1C",
      "#2563EB", "#60A5FA", "#38BDF8", "#FBBF24", "#A855F7"
    )
  }

  FlujoSafeModalDialog(
    onDismiss = onDismiss,
    title = part.displayName,
    subtitle = part.description,
    footer = {
      OutlinedButton(
        onClick = onDismiss,
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("widget_part_picker_cancel")
      ) {
        Text("Cancelar", fontWeight = FontWeight.SemiBold)
      }
      Spacer(modifier = Modifier.width(8.dp))
      Button(
        enabled = validHex != null,
        onClick = { validHex?.let(onApply) },
        colors = ButtonDefaults.buttonColors(
          containerColor = previewColor,
          contentColor = onPreview
        ),
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("widget_part_picker_apply")
      ) {
        Text("Aplicar", fontWeight = FontWeight.Bold)
      }
    }
  ) {
    // Plain Column (NO LazyColumn): FlujoSafeModalDialog already wraps content in verticalScroll.
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = previewColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
      ) {
        Box(contentAlignment = Alignment.Center) {
          Text(
            text = "${part.displayName}: ${validHex ?: "Hex inválido"}",
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = onPreview,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }
      }

      // Espectro de matiz
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = "Espectro de tono (${selectedHue.roundToInt()}°)",
          fontSize = 12.sp,
          fontWeight = FontWeight.Bold
        )
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(HueSpectrumColors))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(50)),
          contentAlignment = Alignment.Center
        ) {
          Slider(
            value = selectedHue,
            onValueChange = { newHue ->
              selectedHue = newHue
              hexInput = FinancialEngine.hsvToHex(newHue, 0.85f, 0.90f)
            },
            valueRange = 0f..360f,
            colors = SliderDefaults.colors(
              thumbColor = Color.White,
              activeTrackColor = Color.Transparent,
              inactiveTrackColor = Color.Transparent
            ),
            modifier = Modifier.fillMaxWidth()
          )
        }
      }

      // Tonos del matiz seleccionado
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        hueShades.forEach { shadeHex ->
          val shadeColor = FinancialEngine.parseHexColor(shadeHex)
          val onShade = M3ThemePalettes.pickBestOnColor(shadeColor, Color.White, Color.Black)
          val isSel = validHex.equals(shadeHex, ignoreCase = true)
          Surface(
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .size(36.dp)
              .clip(CircleShape)
              .clickable { hexInput = shadeHex.uppercase() },
            shape = CircleShape,
            color = shadeColor,
            border = BorderStroke(
              width = if (isSel) 2.5.dp else 1.dp,
              color = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant
            )
          ) {
            if (isSel) {
              Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, contentDescription = null, tint = onShade, modifier = Modifier.size(16.dp))
              }
            }
          }
        }
      }

      // Paleta rápida neutros y semánticos
      Text(
        text = "Paleta rápida",
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold
      )
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        quickSwatches.forEach { swatchHex ->
          val color = FinancialEngine.parseHexColor(swatchHex)
          val onColor = M3ThemePalettes.pickBestOnColor(color, Color.White, Color.Black)
          val isSel = validHex.equals(swatchHex, ignoreCase = true)
          Surface(
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .size(34.dp)
              .clip(CircleShape)
              .clickable {
                hexInput = swatchHex
                selectedHue = FinancialEngine.colorToHsv(color)[0]
              },
            shape = CircleShape,
            color = color,
            border = BorderStroke(
              width = if (isSel) 2.5.dp else 1.dp,
              color = if (isSel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant
            )
          ) {
            if (isSel) {
              Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, contentDescription = null, tint = onColor, modifier = Modifier.size(15.dp))
              }
            }
          }
        }
      }

      // Entrada hexadecimal validada
      OutlinedTextField(
        value = hexInput,
        onValueChange = { raw ->
          hexInput = raw.trim().uppercase().take(7)
          WidgetPreferences.sanitizeHexOrNull(hexInput)?.let { clean ->
            selectedHue = FinancialEngine.colorToHsv(FinancialEngine.parseHexColor(clean))[0]
          }
        },
        label = { Text("Código hexadecimal (#RRGGBB)") },
        placeholder = { Text("#0F172A") },
        singleLine = true,
        isError = validHex == null,
        supportingText = {
          Text(
            text = if (validHex == null) {
              "Usa un formato válido de 6 dígitos, por ejemplo #1E293B."
            } else {
              "Al aplicar se activará Personalizado y se actualizarán los 4 widgets."
            }
          )
        },
        modifier = Modifier
          .fillMaxWidth()
          .testTag("widget_part_hex_input")
      )
    }
  }
}


