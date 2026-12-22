package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.local.FlujoControlDatabase
import com.example.domain.BackupAndAiHelper
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.M3ThemePalettes
import com.example.ui.theme.RoseAccent
import com.example.ui.theme.VioletAccent
import com.example.viewmodel.FlujoUiState

/**
 * Apartados independientes de Ajustes (6.2.29).
 * Cada entrada abre una pantalla completa dentro de la app y regresa a la lista
 * conservando la posición de scroll y todas las preferencias previas.
 */
enum class SettingsSection(
  val key: String,
  val title: String,
  val shortDescription: String,
  val icon: ImageVector,
  val accentColor: Color
) {
  APPEARANCE(
    key = "appearance",
    title = "Tema y apariencia",
    shortDescription = "Color, tono personalizado, modo oscuro y widgets",
    icon = Icons.Default.Palette,
    accentColor = VioletAccent
  ),
  AI_COPILOT(
    key = "ai_copilot",
    title = "Copiloto IA",
    shortDescription = "Modelo, API Key, modo de contexto, vista previa y exportar",
    icon = Icons.Default.AutoAwesome,
    accentColor = BluePrimaryDark
  ),
  TOP_BAR(
    key = "top_bar",
    title = "Barra superior",
    shortDescription = "Monitor CPU/RAM/temperatura y banner de divisas",
    icon = Icons.Default.Speed,
    accentColor = EmeraldAccent
  ),
  SECURITY(
    key = "security",
    title = "Seguridad y privacidad",
    shortDescription = "Bloqueo biométrico, capturas y ocultar saldos",
    icon = Icons.Default.Security,
    accentColor = EmeraldAccent
  ),
  BACKUP_DATA(
    key = "backup_data",
    title = "Respaldo y datos",
    shortDescription = "Respaldo manual/automático, restaurar, exportar y categorías",
    icon = Icons.Default.Backup,
    accentColor = BluePrimaryDark
  ),
  NOTIFICATIONS(
    key = "notifications",
    title = "Notificaciones y recordatorios",
    shortDescription = "Alertas push, acceso rápido, batería y avisos",
    icon = Icons.Default.NotificationsActive,
    accentColor = AmberAccent
  ),
  LOGS(
    key = "logs",
    title = "Registro y diagnóstico (Log)",
    shortDescription = "Ver, detallar (DEBUG), limpiar y exportar Logdebug",
    icon = Icons.Default.BugReport,
    accentColor = AmberAccent
  ),
  ABOUT(
    key = "about",
    title = "Acerca de",
    shortDescription = "Versión, cifrado local e información de la app",
    icon = Icons.Default.Info,
    accentColor = VioletAccent
  );

  fun dynamicSummary(state: FlujoUiState): String = when (this) {
    APPEARANCE -> {
      val palette = M3ThemePalettes.resolveSeed(state.themeColor, state.customThemeColorHex)
      val mode = when (state.themeMode) {
        "light" -> "Claro"
        "dark" -> "AMOLED"
        else -> "Gris Suave"
      }
      "${palette.label} • $mode"
    }
    AI_COPILOT -> {
      val ctxMode = BackupAndAiHelper.AiContextMode.fromKey(state.aiConfig.contextMode).label
      "${state.aiConfig.model} • Contexto $ctxMode"
    }
    TOP_BAR -> {
      val parts = buildList {
        if (state.showTelemetryBar) add("Monitor activo")
        if (state.showCurrencyBar) {
          val active = com.example.domain.ExchangeRateRepository.BANNER_SUPPORTED_CURRENCIES
            .filter { it in state.visibleBannerCurrencies }
          if (active.isNotEmpty()) add("Divisas (${active.joinToString("/")})")
        }
      }
      if (parts.isEmpty()) "Ambas barras ocultas" else parts.joinToString(" • ")
    }
    SECURITY -> {
      val bio = if (state.securitySettings.biometricLockEnabled) "Biometría activa" else "Sin biometría"
      val hide = if (state.hideAmountsOnHome) "Montos ocultos" else "Montos visibles"
      "$bio • $hide"
    }
    BACKUP_DATA -> {
      if (state.autoBackupEnabled) "Automático (${state.autoBackupFrequency.label})"
      else "Automático desactivado • ${state.accountCategories.size} categorías"
    }
    NOTIFICATIONS -> {
      val activeCount = state.obligations.count { !it.done && it.reminderEnabled }
      "$activeCount aviso${if (activeCount == 1) "" else "s"} activo${if (activeCount == 1) "" else "s"} • ${state.defaultReminderDaysBefore} día${if (state.defaultReminderDaysBefore == 1) "" else "s"} antes"
    }
    LOGS -> if (state.appLogDebugEnabled) "DEBUG activo" else "INFO / WARN / ERROR"
    ABOUT -> "v${BuildConfig.VERSION_NAME} (código ${BuildConfig.VERSION_CODE}) • BD v${FlujoControlDatabase.CURRENT_VERSION}"
  }
}

@Composable
fun SettingsSectionMenuCard(
  section: SettingsSection,
  summaryBadge: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  Surface(
    modifier = modifier
      .fillMaxWidth()
      .heightIn(min = 72.dp)
      .clip(RoundedCornerShape(20.dp))
      .clickable(onClick = onClick)
      .testTag("settings_section_${section.key}"),
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
    tonalElevation = 1.dp
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
      Box(
        modifier = Modifier
          .size(44.dp)
          .clip(RoundedCornerShape(14.dp))
          .background(section.accentColor.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
      ) {
        Icon(
          imageVector = section.icon,
          contentDescription = null,
          tint = section.accentColor,
          modifier = Modifier.size(22.dp)
        )
      }
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(2.dp)
      ) {
        Text(
          text = section.title,
          fontSize = 15.sp,
          fontWeight = FontWeight.ExtraBold,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
        Text(
          text = section.shortDescription,
          fontSize = 12.sp,
          lineHeight = 16.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis
        )
        Text(
          text = summaryBadge,
          fontSize = 11.sp,
          fontWeight = FontWeight.SemiBold,
          color = section.accentColor,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
      }
      Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = "Abrir ${section.title}",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(22.dp)
      )
    }
  }
}

@Composable
fun SettingsSectionTopBar(
  section: SettingsSection,
  hasUnsavedChanges: Boolean,
  onBack: () -> Unit
) {
  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("settings_section_header_${section.key}"),
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 2.dp
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        IconButton(
          onClick = onBack,
          modifier = Modifier.testTag("settings_section_back_button")
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Volver a Ajustes"
          )
        }
        Box(
          modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(section.accentColor.copy(alpha = 0.14f)),
          contentAlignment = Alignment.Center
        ) {
          Icon(
            imageVector = section.icon,
            contentDescription = null,
            tint = section.accentColor,
            modifier = Modifier.size(18.dp)
          )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = section.title,
            fontSize = 16.sp,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = if (hasUnsavedChanges) "Cambios sin guardar" else section.shortDescription,
            fontSize = 11.5.sp,
            color = if (hasUnsavedChanges) AmberAccent else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (hasUnsavedChanges) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }
      }
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    }
  }
}

@Composable
fun SettingsUnsavedChangesDialog(
  sectionTitle: String,
  onKeepEditing: () -> Unit,
  onDiscardAndExit: () -> Unit,
  onSaveAndExit: (() -> Unit)? = null
) {
  AlertDialog(
    onDismissRequest = onKeepEditing,
    title = {
      Text(
        text = "¿Salir sin guardar?",
        fontWeight = FontWeight.ExtraBold
      )
    },
    text = {
      Text(
        text = "Tienes cambios sin guardar en $sectionTitle. Si regresas ahora se descartarán.",
        fontSize = 13.sp
      )
    },
    confirmButton = {
      if (onSaveAndExit != null) {
        Button(
          onClick = onSaveAndExit,
          colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
          modifier = Modifier.testTag("settings_unsaved_save_exit_btn")
        ) {
          Text("Guardar y salir", fontWeight = FontWeight.Bold)
        }
      } else {
        Button(
          onClick = onDiscardAndExit,
          colors = ButtonDefaults.buttonColors(containerColor = RoseAccent, contentColor = Color.White),
          modifier = Modifier.testTag("settings_unsaved_discard_btn")
        ) {
          Text("Descartar y salir", fontWeight = FontWeight.Bold)
        }
      }
    },
    dismissButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (onSaveAndExit != null) {
          TextButton(
            onClick = onDiscardAndExit,
            modifier = Modifier.testTag("settings_unsaved_discard_btn")
          ) {
            Text("Descartar", color = RoseAccent, fontWeight = FontWeight.Bold)
          }
        }
        OutlinedButton(
          onClick = onKeepEditing,
          modifier = Modifier.testTag("settings_unsaved_keep_editing_btn")
        ) {
          Text("Seguir editando", fontWeight = FontWeight.SemiBold)
        }
      }
    }
  )
}

@Composable
fun SettingsAboutSectionContent(state: FlujoUiState) {
  FlujoAmoledCard(
    borderColor = VioletAccent.copy(alpha = 0.55f),
    cornerRadius = 20.dp,
    contentPadding = PaddingValues(18.dp),
    modifier = Modifier.testTag("settings_about_card")
  ) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        Box(
          modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(VioletAccent.copy(alpha = 0.16f)),
          contentAlignment = Alignment.Center
        ) {
          Icon(
            imageVector = Icons.Default.Info,
            contentDescription = null,
            tint = VioletAccent,
            modifier = Modifier.size(26.dp)
          )
        }
        Column {
          Text(
            text = "FlujoControl Pro",
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold
          )
          Text(
            text = "Versión ${BuildConfig.VERSION_NAME} (código ${BuildConfig.VERSION_CODE})",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.testTag("settings_about_version_text")
          )
        }
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

      AboutInfoRow("Base de datos local", "Room v${FlujoControlDatabase.CURRENT_VERSION} • SQLCipher AES-256")
      AboutInfoRow("Bóveda de credenciales IA", "EncryptedSharedPreferences • AndroidKeyStore")
      AboutInfoRow("Respaldos", "BackupBundleV3 (.json y .flujo cifrado)")
      AboutInfoRow("Registros actuales", "${state.accounts.size} cuentas • ${state.movements.size} movimientos • ${state.wishlist.size} preventas/deseos")
      AboutInfoRow("Privacidad", "Tus finanzas se guardan solo en tu dispositivo; la IA únicamente recibe el contexto que elijas enviar.")
    }
  }
}

@Composable
private fun AboutInfoRow(label: String, value: String) {
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(
      text = label,
      fontSize = 11.5.sp,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Text(
      text = value,
      fontSize = 13.sp,
      color = MaterialTheme.colorScheme.onSurface
    )
  }
}
