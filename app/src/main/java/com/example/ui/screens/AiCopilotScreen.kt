package com.example.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.CopilotSessionEntity
import com.example.domain.BackupAndAiHelper
import com.example.domain.CopilotAttachmentHelper
import com.example.ui.components.CopilotMarkdownParser
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.viewmodel.CopilotChatMessage
import com.example.viewmodel.FlujoUiState
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class PendingCopilotPrompt(
  val prompt: String,
  val imageUri: Uri?,
  val attachmentFileName: String?,
  val attachmentTextContent: String?
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiCopilotScreen(
  state: FlujoUiState,
  aiContextPreview: String,
  onSendMessage: (String, Uri?) -> Unit,
  onClearChat: () -> Unit,
  onNavigateToSettings: () -> Unit,
  onToggleLocalOnlyMode: (Boolean) -> Unit = {},
  onAcceptProviderConsent: (String) -> Unit = {},
  onSelectTokenMode: (String) -> Unit = {},
  onCreateNewSession: () -> Unit = {},
  onSelectSession: (String) -> Unit = {},
  onRenameSession: (String, String) -> Unit = { _, _ -> },
  onDeleteSession: (String) -> Unit = {},
  onSendMessageWithAttachment: ((String, Uri?, String?, String?) -> Unit)? = null,
  onExportSessionSave: ((String) -> Unit)? = null,
  onExportSessionShare: ((String) -> Unit)? = null,
  onExportSessionHtmlSave: ((String) -> Unit)? = null,
  onExportSessionHtmlShare: ((String) -> Unit)? = null
) {
  var inputText by rememberSaveable { mutableStateOf("") }
  var attachedImageUri by remember { mutableStateOf<Uri?>(null) }
  var attachedImageName by remember { mutableStateOf<String?>(null) }
  var attachedTextName by remember { mutableStateOf<String?>(null) }
  var attachedTextContent by remember { mutableStateOf<String?>(null) }
  var attachmentErrorText by remember { mutableStateOf<String?>(null) }
  var showContextPreview by rememberSaveable { mutableStateOf(false) }
  var headerExpanded by rememberSaveable { mutableStateOf(false) }
  var showSessionsDialog by rememberSaveable { mutableStateOf(false) }
  var showTokenModeMenu by remember { mutableStateOf(false) }
  var showActiveExportMenu by remember { mutableStateOf(false) }
  var renamingSession by remember { mutableStateOf<CopilotSessionEntity?>(null) }
  var renameDraft by remember { mutableStateOf("") }
  var pendingConsentPrompt by remember { mutableStateOf<PendingCopilotPrompt?>(null) }

  val listState = rememberLazyListState()
  val context = LocalContext.current
  val clipboardManager = LocalClipboardManager.current
  val coroutineScope = rememberCoroutineScope()

  val providerCode = state.aiConfig.provider
  val providerName = state.aiConfig.providerDisplayName()
  val hasKey = state.aiConfig.hasKeyForProvider(providerCode)
  val hasConsent = state.aiConfig.hasConsentForProvider(providerCode)
  val localOnlyMode = state.aiConfig.localOnlyMode
  val tokenMode = remember(state.aiConfig.tokenSavingMode) {
    BackupAndAiHelper.AiTokenMode.fromKey(state.aiConfig.tokenSavingMode)
  }
  val contextModeEnum = remember(state.aiConfig.contextMode) {
    BackupAndAiHelper.AiContextMode.fromKey(state.aiConfig.contextMode)
  }

  val activeSessionTitle = remember(state.copilotSessions, state.activeCopilotSessionId) {
    state.copilotSessions.find { it.id == state.activeCopilotSessionId }?.title ?: "Copiloto Financiero IA"
  }

  // Selector general de documentos e imágenes sin permisos de almacenamiento (SAF OpenDocument)
  val documentAttachmentLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    headerExpanded = false
    coroutineScope.launch {
      val mimeType = context.contentResolver.getType(uri)
      val displayName = withContext(Dispatchers.IO) {
        var resolvedName: String? = null
        runCatching {
          context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
              val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
              if (idx >= 0) resolvedName = cursor.getString(idx)
            }
          }
        }
        resolvedName?.takeIf { it.isNotBlank() }
          ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
          ?: "archivo"
      }

      when (CopilotAttachmentHelper.classifyAttachment(mimeType, displayName)) {
        CopilotAttachmentHelper.AttachmentKind.IMAGE -> {
          attachedImageUri = uri
          attachedImageName = displayName
          attachedTextName = null
          attachedTextContent = null
          attachmentErrorText = null
        }
        CopilotAttachmentHelper.AttachmentKind.TEXT -> {
          val parseResult = withContext(Dispatchers.IO) {
            try {
              context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                val hardCap = CopilotAttachmentHelper.MAX_TEXT_FILE_BYTES + 1
                while (true) {
                  val read = input.read(buf)
                  if (read == -1) break
                  total += read
                  if (total > hardCap) {
                    return@use CopilotAttachmentHelper.AttachmentParseResult.Error(
                      CopilotAttachmentHelper.FILE_TOO_LARGE_MESSAGE
                    )
                  }
                  out.write(buf, 0, read)
                }
                CopilotAttachmentHelper.parseTextAttachmentBytes(displayName, out.toByteArray(), mimeType)
              } ?: CopilotAttachmentHelper.AttachmentParseResult.Error("No se pudo abrir el archivo seleccionado.")
            } catch (_: Exception) {
              CopilotAttachmentHelper.AttachmentParseResult.Error("No se pudo leer el archivo seleccionado.")
            }
          }
          when (parseResult) {
            is CopilotAttachmentHelper.AttachmentParseResult.TextFile -> {
              attachedImageUri = null
              attachedImageName = null
              attachedTextName = parseResult.fileName
              attachedTextContent = parseResult.content
              attachmentErrorText = null
            }
            is CopilotAttachmentHelper.AttachmentParseResult.Error -> {
              attachedImageUri = null
              attachedImageName = null
              attachedTextName = null
              attachedTextContent = null
              attachmentErrorText = parseResult.message
            }
            is CopilotAttachmentHelper.AttachmentParseResult.Image -> {
              attachedImageUri = uri
              attachedImageName = parseResult.fileName
              attachedTextName = null
              attachedTextContent = null
              attachmentErrorText = null
            }
          }
        }
        CopilotAttachmentHelper.AttachmentKind.UNSUPPORTED -> {
          attachedImageUri = null
          attachedImageName = null
          attachedTextName = null
          attachedTextContent = null
          attachmentErrorText = CopilotAttachmentHelper.UNSUPPORTED_FORMAT_MESSAGE
        }
      }
    }
  }

  // Miniatura en memoria de la imagen adjunta antes de enviar
  val attachedPreviewBitmap by produceState<ImageBitmap?>(initialValue = null, attachedImageUri) {
    val targetUri = attachedImageUri
    value = if (targetUri == null) {
      null
    } else {
      withContext(Dispatchers.IO) {
        try {
          val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
          context.contentResolver.openInputStream(targetUri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)?.asImageBitmap()
          }
        } catch (_: Exception) {
          null
        }
      }
    }
  }

  // Ronda 5C / 6.2.5: Detectar visibilidad real del teclado para colapsar la cabecera a altura 0
  val density = LocalDensity.current
  val imeInsets = WindowInsets.ime
  val imeHasHeight by remember(imeInsets, density) {
    derivedStateOf { imeInsets.getBottom(density) > 0 }
  }
  val isImeVisible = WindowInsets.isImeVisible && imeHasHeight
  LaunchedEffect(isImeVisible) {
    if (isImeVisible) {
      headerExpanded = false
      showTokenModeMenu = false
    }
  }

  // Auto-colapsar cabecera al desplazarse por el chat para maximizar el área de lectura
  val isScrolledDown by remember {
    derivedStateOf { listState.firstVisibleItemIndex > 0 }
  }
  LaunchedEffect(isScrolledDown) {
    if (isScrolledDown && headerExpanded) {
      headerExpanded = false
    }
  }

  LaunchedEffect(state.copilotMessages.size) {
    if (state.copilotMessages.isNotEmpty()) {
      listState.animateScrollToItem(state.copilotMessages.size - 1)
    }
  }

  val hasAnyAttachment = attachedImageUri != null || (!attachedTextName.isNullOrBlank() && !attachedTextContent.isNullOrBlank())

  val liveEstimatedTokens = remember(inputText, attachedImageUri, attachedTextContent, tokenMode) {
    val combinedText = buildString {
      if (inputText.isNotBlank()) append(inputText.trim())
      if (!attachedTextContent.isNullOrBlank()) {
        if (isNotEmpty()) append("\n")
        append(attachedTextContent)
      }
    }
    BackupAndAiHelper.estimateTokens(
      text = combinedText,
      hasImage = attachedImageUri != null,
      mode = tokenMode
    )
  }

  val dispatchSend: (String, Uri?, String?, String?) -> Unit = { prompt, imgUri, fileName, textContent ->
    val withAttachment = onSendMessageWithAttachment
    if (withAttachment != null) {
      withAttachment(prompt, imgUri, fileName, textContent)
    } else {
      onSendMessage(prompt, imgUri)
    }
  }

  val handleSendAttempt: (String, Uri?, String?, String?) -> Unit = { rawText, imgUri, fileName, textContent ->
    val clean = rawText.trim()
    val hasAttachment = imgUri != null || (!fileName.isNullOrBlank() && !textContent.isNullOrBlank())
    if ((clean.isNotBlank() || hasAttachment) && !state.isCopilotLoading) {
      headerExpanded = false
      if (!localOnlyMode && hasKey && !hasConsent) {
        pendingConsentPrompt = PendingCopilotPrompt(clean, imgUri, fileName, textContent)
      } else {
        dispatchSend(clean, imgUri, fileName, textContent)
      }
    }
  }

  val quickPrompts = listOf(
    "¿Cómo puedo bajar mis deudas más rápido?",
    "Analiza mi uso real de tarjetas y MSI",
    "¿Puedo hacer una compra de $3,500 hoy?",
    "¿Qué gastos debo recortar este mes?"
  )

  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 12.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(if (isImeVisible) 4.dp else 8.dp)
  ) {
    // 1. CABECERA COLAPSABLE / ALTURA 0 CUANDO EL TECLADO ESTÁ VISIBLE (Ronda 5C / 6.2.5)
    AnimatedVisibility(
      visible = !isImeVisible,
      enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
      exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()
    ) {
      FlujoAmoledCard(
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        modifier = Modifier.testTag("copilot_collapsible_header")
      ) {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Fila superior con título, estado, modo de tokens y expandir/contraer
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(
            modifier = Modifier
              .weight(1f)
              .clickable { headerExpanded = !headerExpanded }
          ) {
            Text(
              text = activeSessionTitle,
              fontSize = 14.sp,
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = if (localOnlyMode) {
                "Modo Local • Sin envío de datos"
              } else {
                "$providerName • ${state.aiConfig.model} • ${contextModeEnum.label}"
              },
              fontSize = 10.sp,
              color = if (localOnlyMode || hasKey) EmeraldAccent else AmberAccent,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }

          // Selector rápido de modo de ahorro de tokens (Ahorro / Normal / Detallado)
          Box {
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
              modifier = Modifier
                .clickable { showTokenModeMenu = true }
                .testTag("copilot_token_mode_chip")
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                  text = tokenMode.shortLabel,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.primary
                )
              }
            }

            DropdownMenu(
              expanded = showTokenModeMenu,
              onDismissRequest = { showTokenModeMenu = false }
            ) {
              BackupAndAiHelper.AiTokenMode.entries.forEach { mode ->
                DropdownMenuItem(
                  text = {
                    Column {
                      Text(
                        text = mode.label,
                        fontWeight = if (mode == tokenMode) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontSize = 12.sp
                      )
                      Text(
                        text = mode.description,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                      )
                    }
                  },
                  leadingIcon = {
                    if (mode == tokenMode) {
                      Icon(Icons.Filled.Check, contentDescription = null, tint = EmeraldAccent, modifier = Modifier.size(16.dp))
                    }
                  },
                  onClick = {
                    showTokenModeMenu = false
                    onSelectTokenMode(mode.key)
                  }
                )
              }
            }
          }

          IconButton(
            onClick = { headerExpanded = !headerExpanded },
            modifier = Modifier
              .size(40.dp)
              .testTag("copilot_header_toggle_button")
          ) {
            Icon(
              imageVector = if (headerExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
              contentDescription = if (headerExpanded) "Contraer cabecera" else "Expandir opciones",
              tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }

        // Barra visible de acceso directo a Chats guardados, Nuevo chat y Ver contexto
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          OutlinedButton(
            onClick = { showSessionsDialog = true },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier
              .heightIn(min = 38.dp)
              .testTag("copilot_sessions_button")
          ) {
            Icon(
              Icons.Filled.Forum,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
              text = if (state.copilotSessions.isNotEmpty()) {
                "Chats guardados (${state.copilotSessions.size})"
              } else {
                "Chats guardados"
              },
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold
            )
          }

          OutlinedButton(
            onClick = {
              onCreateNewSession()
              headerExpanded = false
            },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.heightIn(min = 38.dp)
          ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Nuevo chat", fontSize = 11.sp)
          }

          OutlinedButton(
            onClick = { showContextPreview = true },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier
              .heightIn(min = 38.dp)
              .testTag("copilot_view_context_button")
          ) {
            Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Ver contexto", fontSize = 11.sp)
          }

          Box {
            val activeSessionIdForExport = state.activeCopilotSessionId.orEmpty()
            OutlinedButton(
              onClick = { showActiveExportMenu = true },
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
              modifier = Modifier
                .heightIn(min = 38.dp)
                .testTag("copilot_active_export_button")
            ) {
              Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(14.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Exportar", fontSize = 11.sp)
            }
            DropdownMenu(
              expanded = showActiveExportMenu,
              onDismissRequest = { showActiveExportMenu = false }
            ) {
              DropdownMenuItem(
                text = { Text("Exportar como HTML", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                leadingIcon = {
                  Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                },
                onClick = {
                  showActiveExportMenu = false
                  onExportSessionHtmlSave?.invoke(activeSessionIdForExport)
                },
                modifier = Modifier.testTag("copilot_active_export_html_save")
              )
              DropdownMenuItem(
                text = { Text("Compartir HTML", fontSize = 12.sp) },
                leadingIcon = {
                  Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                },
                onClick = {
                  showActiveExportMenu = false
                  onExportSessionHtmlShare?.invoke(activeSessionIdForExport)
                },
                modifier = Modifier.testTag("copilot_active_export_html_share")
              )
              DropdownMenuItem(
                text = { Text("Exportar como texto", fontSize = 12.sp) },
                leadingIcon = {
                  Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                onClick = {
                  showActiveExportMenu = false
                  onExportSessionSave?.invoke(activeSessionIdForExport)
                },
                modifier = Modifier.testTag("copilot_active_export_text_save")
              )
              DropdownMenuItem(
                text = { Text("Compartir texto", fontSize = 12.sp) },
                leadingIcon = {
                  Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                onClick = {
                  showActiveExportMenu = false
                  onExportSessionShare?.invoke(activeSessionIdForExport)
                },
                modifier = Modifier.testTag("copilot_active_export_text_share")
              )
            }
          }
        }

        // Panel expandible bajo demanda (se oculta al escribir o scrollear)
        AnimatedVisibility(visible = headerExpanded) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Controles secundarios: Reiniciar y Ajustes IA
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              OutlinedButton(
                onClick = onClearChat,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
              ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Reiniciar", fontSize = 11.sp)
              }
              OutlinedButton(
                onClick = onNavigateToSettings,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
              ) {
                Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Ajustes IA", fontSize = 11.sp)
              }
            }

            // Switch de Modo Solo Local
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = (if (localOnlyMode) EmeraldAccent else CyanAccent).copy(alpha = 0.12f),
              border = BorderStroke(1.dp, (if (localOnlyMode) EmeraldAccent else CyanAccent).copy(alpha = 0.35f))
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  modifier = Modifier.weight(1f)
                ) {
                  Icon(
                    Icons.Filled.Lock,
                    contentDescription = null,
                    tint = if (localOnlyMode) EmeraldAccent else CyanAccent,
                    modifier = Modifier.size(16.dp)
                  )
                  Column {
                    Text(
                      text = "Modo Local (Sin enviar datos externos)",
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold
                    )
                    Text(
                      text = "Prioridad: ${state.aiConfig.priority}",
                      fontSize = 10.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis
                    )
                  }
                }
                Switch(
                  checked = localOnlyMode,
                  onCheckedChange = onToggleLocalOnlyMode
                )
              }
            }

            if (!localOnlyMode && !hasKey) {
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = AmberAccent.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.5f))
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                  ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = AmberAccent, modifier = Modifier.size(16.dp))
                    Text(
                      text = "Sin API Key para $providerName. Puedes usar Modo Local o configurarla en Ajustes.",
                      fontSize = 11.sp,
                      color = AmberAccent
                    )
                  }
                  TextButton(onClick = onNavigateToSettings) {
                    Text("Configurar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                  }
                }
              }
            }
          }
        }
      }
      }
    }

    // Sugerencias rápidas solo cuando el chat apenas inicia (<= 1 mensaje) y sin teclado visible
    AnimatedVisibility(visible = state.copilotMessages.size <= 1 && !headerExpanded && !isImeVisible) {
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
      ) {
        quickPrompts.forEach { q ->
          FilterChip(
            selected = false,
            onClick = { handleSendAttempt(q, null, null, null) },
            label = { Text(q, fontSize = 11.sp) }
          )
        }
      }
    }

    // 2. HISTORIAL DE MENSAJES (Markdown enriquecido + Selección + Botón Copiar)
    LazyColumn(
      state = listState,
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth()
        .testTag("copilot_messages_list"),
      verticalArrangement = Arrangement.spacedBy(10.dp),
      contentPadding = PaddingValues(vertical = 4.dp)
    ) {
      items(state.copilotMessages, key = { it.id }) { msg ->
        CopilotMessageBubble(
          msg = msg,
          onCopyText = { raw ->
            clipboardManager.setText(AnnotatedString(raw))
          }
        )
      }

      if (state.isCopilotLoading) {
        item {
          Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(
              text = "Consultando $providerName (${tokenMode.shortLabel})...",
              fontSize = 12.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }
    }

    // 3 y 4. CONTENEDOR INFERIOR UNIFICADO CON IME + NAVIGATION BARS
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      attachmentErrorText?.let { errMsg ->
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = RoseAccent.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, RoseAccent.copy(alpha = 0.55f))
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(
              modifier = Modifier.weight(1f),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Icon(Icons.Filled.Warning, contentDescription = null, tint = RoseAccent, modifier = Modifier.size(16.dp))
              Text(
                text = errMsg,
                fontSize = 11.5.sp,
                color = RoseAccent
              )
            }
            IconButton(
              onClick = { attachmentErrorText = null },
              modifier = Modifier.size(28.dp)
            ) {
              Icon(Icons.Filled.Close, contentDescription = "Cerrar aviso", tint = RoseAccent, modifier = Modifier.size(16.dp))
            }
          }
        }
      }

      AnimatedVisibility(visible = hasAnyAttachment || inputText.isNotBlank()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          if (hasAnyAttachment) {
            val chipName = attachedTextName ?: attachedImageName ?: "Imagen lista"
            val chipSubtitle = if (!attachedTextContent.isNullOrBlank()) {
              "Texto UTF-8 (${attachedTextContent!!.length} chars)"
            } else {
              "Imagen • ${tokenMode.maxImageDimPx}px"
            }
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
              modifier = Modifier.weight(1f, fill = false)
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                if (attachedImageUri != null && attachedPreviewBitmap != null) {
                  Image(
                    bitmap = attachedPreviewBitmap!!,
                    contentDescription = "Imagen adjunta",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                      .size(34.dp)
                      .clip(RoundedCornerShape(8.dp))
                  )
                } else if (attachedImageUri != null) {
                  Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                } else {
                  Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(22.dp), tint = EmeraldAccent)
                }
                Column(modifier = Modifier.weight(1f, fill = false)) {
                  Text(
                    text = chipName,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                  Text(
                    text = chipSubtitle,
                    fontSize = 9.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                }
                IconButton(
                  onClick = {
                    attachedImageUri = null
                    attachedImageName = null
                    attachedTextName = null
                    attachedTextContent = null
                  },
                  modifier = Modifier
                    .size(28.dp)
                    .testTag("copilot_remove_attachment_button")
                ) {
                  Icon(Icons.Filled.Close, contentDescription = "Quitar adjunto", modifier = Modifier.size(16.dp))
                }
              }
            }
            Spacer(modifier = Modifier.width(6.dp))
          } else {
            Spacer(modifier = Modifier.width(1.dp))
          }

          Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
          ) {
            Text(
              text = "~$liveEstimatedTokens tokens • ${tokenMode.shortLabel} (máx ${tokenMode.maxOutputTokens})",
              fontSize = 10.sp,
              fontWeight = FontWeight.Medium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
          }
        }
      }

      // COMPOSITOR MULTILÍNEA (2..6 líneas) CON BOTONES ESTABLES >= 48dp
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom
      ) {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
          IconButton(
            onClick = {
              documentAttachmentLauncher.launch(
                arrayOf("image/*", "text/*", "application/pdf", "application/json", "text/csv")
              )
            },
            enabled = !state.isCopilotLoading,
            modifier = Modifier
              .size(48.dp)
              .testTag("copilot_attach_image_button")
          ) {
            Icon(
              imageVector = Icons.Filled.AttachFile,
              contentDescription = "Adjuntar archivo o imagen",
              tint = if (hasAnyAttachment) EmeraldAccent else MaterialTheme.colorScheme.primary
            )
          }
        }

        OutlinedTextField(
          value = inputText,
          onValueChange = { inputText = it },
          placeholder = {
            Text(
              text = "Escribe tu pregunta financiera...",
              fontSize = 13.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          },
          singleLine = false,
          minLines = 2,
          maxLines = 6,
          shape = RoundedCornerShape(16.dp),
          modifier = Modifier
            .weight(1f)
            .heightIn(min = 56.dp, max = 168.dp)
            .onFocusChanged { focus ->
              if (focus.isFocused && headerExpanded) {
                headerExpanded = false
              }
            }
            .testTag("copilot_input_field")
        )

        val canSend = (inputText.isNotBlank() || hasAnyAttachment) && !state.isCopilotLoading
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
        ) {
          IconButton(
            onClick = {
              val txt = inputText
              val img = attachedImageUri
              val fileName = attachedTextName ?: attachedImageName
              val textContent = attachedTextContent
              inputText = ""
              attachedImageUri = null
              attachedImageName = null
              attachedTextName = null
              attachedTextContent = null
              attachmentErrorText = null
              handleSendAttempt(txt, img, fileName, textContent)
            },
            enabled = canSend,
            modifier = Modifier
              .size(48.dp)
              .testTag("copilot_send_button")
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.Send,
              contentDescription = "Enviar mensaje",
              tint = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }
    }
  }

  // Diálogo de vista previa del contexto real enviado a la IA (13.sp + scroll)
  if (showContextPreview) {
    val previewTokens = remember(aiContextPreview) {
      BackupAndAiHelper.estimateTokens(aiContextPreview)
    }
    AlertDialog(
      onDismissRequest = { showContextPreview = false },
      title = {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "Contexto (${contextModeEnum.label} • ${tokenMode.shortLabel})",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 15.sp
          )
          Text(
            text = "~$previewTokens tokens estimados",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold
          )
        }
      },
      text = {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .verticalScroll(rememberScrollState())
            .testTag("copilot_context_dialog_body")
        ) {
          Text(
            text = aiContextPreview.ifBlank { "Sin contexto disponible." },
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            clipboardManager.setText(AnnotatedString(aiContextPreview))
            Toast.makeText(context, "Contexto copiado", Toast.LENGTH_SHORT).show()
          }
        ) {
          Text("Copiar")
        }
      },
      confirmButton = {
        TextButton(onClick = { showContextPreview = false }) {
          Text("Cerrar")
        }
      }
    )
  }

  // Modal de Chats Guardados / Historial de Sesiones
  if (showSessionsDialog) {
    CopilotSessionsDialog(
      sessions = state.copilotSessions,
      activeSessionId = state.activeCopilotSessionId,
      messageCounts = state.copilotSessionMessageCounts,
      onDismiss = { showSessionsDialog = false },
      onNewSession = {
        onCreateNewSession()
        showSessionsDialog = false
      },
      onSelectSession = { sid ->
        onSelectSession(sid)
        showSessionsDialog = false
      },
      onRequestRename = { session ->
        renamingSession = session
        renameDraft = session.title
      },
      onDeleteSession = { sid ->
        onDeleteSession(sid)
      },
      onExportSessionSave = { sid ->
        onExportSessionSave?.invoke(sid)
      },
      onExportSessionShare = { sid ->
        onExportSessionShare?.invoke(sid)
      },
      onExportSessionHtmlSave = { sid ->
        onExportSessionHtmlSave?.invoke(sid)
      },
      onExportSessionHtmlShare = { sid ->
        onExportSessionHtmlShare?.invoke(sid)
      }
    )
  }

  // Modal para renombrar una conversación
  renamingSession?.let { target ->
    AlertDialog(
      onDismissRequest = { renamingSession = null },
      title = { Text("Renombrar conversación", fontWeight = FontWeight.ExtraBold) },
      text = {
        OutlinedTextField(
          value = renameDraft,
          onValueChange = { renameDraft = it.take(60) },
          label = { Text("Nombre del chat") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onRenameSession(target.id, renameDraft)
            renamingSession = null
          },
          enabled = renameDraft.isNotBlank()
        ) {
          Text("Guardar")
        }
      },
      dismissButton = {
        TextButton(onClick = { renamingSession = null }) {
          Text("Cancelar")
        }
      }
    )
  }

  // Diálogo de consentimiento explícito del proveedor IA
  pendingConsentPrompt?.let { pending ->
    AlertDialog(
      onDismissRequest = { pendingConsentPrompt = null },
      title = {
        Text("Consentimiento de envío a $providerName", fontWeight = FontWeight.ExtraBold)
      },
      text = {
        Text(
          "Para responder tu consulta con $providerName, FlujoControl Pro enviará el contexto configurado (${contextModeEnum.label}) y el archivo o imagen adjunta si elegiste alguno. ¿Autorizas el envío a este proveedor?"
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onAcceptProviderConsent(providerCode)
            pendingConsentPrompt = null
            dispatchSend(pending.prompt, pending.imageUri, pending.attachmentFileName, pending.attachmentTextContent)
          }
        ) {
          Text("Autorizar y enviar")
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            onToggleLocalOnlyMode(true)
            pendingConsentPrompt = null
            dispatchSend(pending.prompt, pending.imageUri, pending.attachmentFileName, pending.attachmentTextContent)
          }
        ) {
          Text("Usar Modo Local")
        }
      }
    )
  }
}

@Composable
private fun CopilotMessageBubble(
  msg: CopilotChatMessage,
  onCopyText: (String) -> Unit
) {
  val isUser = msg.role == "user"
  var copiedRecently by remember(msg.id) { mutableStateOf(false) }

  LaunchedEffect(copiedRecently) {
    if (copiedRecently) {
      delay(1800)
      copiedRecently = false
    }
  }

  val accentColor = if (isUser) {
    MaterialTheme.colorScheme.onPrimary
  } else {
    MaterialTheme.colorScheme.primary
  }
  val codeBg = if (isUser) {
    Color.White.copy(alpha = 0.18f)
  } else {
    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
  }

  val styledMarkdown = remember(msg.text, accentColor, codeBg) {
    CopilotMarkdownParser.parse(
      markdown = msg.text,
      accentColor = accentColor,
      codeBackground = codeBg
    )
  }

  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
  ) {
    Surface(
      shape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (isUser) 18.dp else 4.dp,
        bottomEnd = if (isUser) 4.dp else 18.dp
      ),
      color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
      border = if (isUser) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      modifier = Modifier
        .widthIn(max = 330.dp)
        .testTag("copilot_msg_${msg.id}")
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        // Cabecera pequeña con indicador de rol + botón copiar directo
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            if (!isUser) {
              Icon(
                Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
              )
            }
            Text(
              text = if (isUser) "Tú • ${msg.timestamp}" else "Copiloto IA • ${msg.timestamp}",
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold,
              color = if (isUser) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
            )
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
              .clip(RoundedCornerShape(8.dp))
              .clickable {
                onCopyText(msg.text)
                copiedRecently = true
              }
              .padding(horizontal = 6.dp, vertical = 2.dp)
              .testTag("copy_msg_${msg.id}")
          ) {
            Icon(
              imageVector = if (copiedRecently) Icons.Filled.Check else Icons.Filled.ContentCopy,
              contentDescription = "Copiar mensaje",
              tint = if (copiedRecently) EmeraldAccent else if (isUser) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
              text = if (copiedRecently) "Copiado" else "Copiar",
              fontSize = 10.sp,
              fontWeight = FontWeight.SemiBold,
              color = if (copiedRecently) EmeraldAccent else if (isUser) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }

        // Insignia si el mensaje incluyó imagen
        if (msg.hasImage) {
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (isUser) Color.White.copy(alpha = 0.16f) else CyanAccent.copy(alpha = 0.14f)
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
              Icon(
                Icons.Filled.Image,
                contentDescription = null,
                tint = if (isUser) MaterialTheme.colorScheme.onPrimary else CyanAccent,
                modifier = Modifier.size(14.dp)
              )
              Text(
                text = msg.imageCaption ?: "Imagen adjunta",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isUser) MaterialTheme.colorScheme.onPrimary else CyanAccent
              )
            }
          }
        }

        // Texto seleccionable con formato Markdown nativo (negritas, cursivas, tachado, listas, código)
        SelectionContainer {
          Text(
            text = styledMarkdown,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
          )
        }

        if (msg.estimatedTokens > 0) {
          Text(
            text = "~${msg.estimatedTokens} tokens",
            fontSize = 9.sp,
            color = if (isUser) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.65f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.align(Alignment.End)
          )
        }
      }
    }
  }
}

@Composable
private fun CopilotSessionsDialog(
  sessions: List<CopilotSessionEntity>,
  activeSessionId: String?,
  messageCounts: Map<String, Int>,
  onDismiss: () -> Unit,
  onNewSession: () -> Unit,
  onSelectSession: (String) -> Unit,
  onRequestRename: (CopilotSessionEntity) -> Unit,
  onDeleteSession: (String) -> Unit,
  onExportSessionSave: (String) -> Unit,
  onExportSessionShare: (String) -> Unit,
  onExportSessionHtmlSave: (String) -> Unit = {},
  onExportSessionHtmlShare: (String) -> Unit = {}
) {
  val dateFmt = remember { SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text("Chats guardados (${sessions.size})", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        OutlinedButton(
          onClick = onNewSession,
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
          modifier = Modifier.testTag("copilot_dialog_new_chat_button")
        ) {
          Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(14.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("Nueva conversación", fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
      }
    },
    text = {
      if (sessions.isEmpty()) {
        Text("Aún no hay conversaciones guardadas.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
      } else {
        LazyColumn(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          items(sessions, key = { it.id }) { session ->
            val isActive = session.id == activeSessionId
            val count = messageCounts[session.id] ?: 0
            val countLabel = if (count == 1) "1 mensaje" else "$count mensajes"
            var showExportMenu by remember(session.id) { mutableStateOf(false) }

            Surface(
              shape = RoundedCornerShape(12.dp),
              color = if (isActive) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
              } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
              },
              border = BorderStroke(
                1.dp,
                if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
              ),
              modifier = Modifier
                .fillMaxWidth()
                .clickable { onSelectSession(session.id) }
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = session.title,
                    fontSize = 13.sp,
                    fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                  Text(
                    text = "${dateFmt.format(Date(session.updatedAt))} • $countLabel",
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Box {
                    IconButton(
                      onClick = { showExportMenu = true },
                      modifier = Modifier
                        .size(34.dp)
                        .testTag("export_session_${session.id}")
                    ) {
                      Icon(
                        Icons.Filled.Share,
                        contentDescription = "Exportar chat",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                      )
                    }
                    DropdownMenu(
                      expanded = showExportMenu,
                      onDismissRequest = { showExportMenu = false }
                    ) {
                      DropdownMenuItem(
                        text = { Text("Exportar como HTML", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                        leadingIcon = {
                          Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        },
                        onClick = {
                          showExportMenu = false
                          onExportSessionHtmlSave(session.id)
                        },
                        modifier = Modifier.testTag("export_session_html_save_${session.id}")
                      )
                      DropdownMenuItem(
                        text = { Text("Compartir HTML", fontSize = 12.sp) },
                        leadingIcon = {
                          Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        },
                        onClick = {
                          showExportMenu = false
                          onExportSessionHtmlShare(session.id)
                        },
                        modifier = Modifier.testTag("export_session_html_share_${session.id}")
                      )
                      DropdownMenuItem(
                        text = { Text("Exportar como texto", fontSize = 12.sp) },
                        leadingIcon = {
                          Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        onClick = {
                          showExportMenu = false
                          onExportSessionSave(session.id)
                        },
                        modifier = Modifier.testTag("export_session_text_save_${session.id}")
                      )
                      DropdownMenuItem(
                        text = { Text("Compartir texto", fontSize = 12.sp) },
                        leadingIcon = {
                          Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        onClick = {
                          showExportMenu = false
                          onExportSessionShare(session.id)
                        },
                        modifier = Modifier.testTag("export_session_text_share_${session.id}")
                      )
                    }
                  }
                  IconButton(
                    onClick = { onRequestRename(session) },
                    modifier = Modifier.size(34.dp)
                  ) {
                    Icon(Icons.Filled.Edit, contentDescription = "Renombrar chat", modifier = Modifier.size(16.dp))
                  }
                  IconButton(
                    onClick = { onDeleteSession(session.id) },
                    modifier = Modifier.size(34.dp)
                  ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Eliminar chat", tint = RoseAccent, modifier = Modifier.size(16.dp))
                  }
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text("Cerrar")
      }
    }
  )
}
