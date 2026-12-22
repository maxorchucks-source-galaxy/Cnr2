package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.data.security.AppLogger
import com.example.domain.DirectFetchFallbackMode
import com.example.domain.DuplicateResolution
import com.example.domain.ImportDraftStatus
import com.example.domain.ImportedWishlistDraft
import com.example.domain.JpySwitchActionResult
import com.example.domain.StoreWebViewMode
import com.example.domain.StoreWebViewPolicy
import com.example.domain.WebViewExtractedSnapshot
import com.example.domain.WebViewPageProbeResult
import com.example.domain.WishlistCurrency
import com.example.domain.WishlistLinkImporter
import com.example.domain.WishlistStoreAutocomplete
import com.example.domain.WishlistThumbnailCache
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.viewmodel.WishlistLinkImportUiState
import java.util.Locale
import okhttp3.Cookie

@Composable
fun WishlistThumbnail(
  imageUrl: String?,
  contentDescription: String?,
  modifier: Modifier = Modifier,
  size: Dp = 60.dp
) {
  val context = LocalContext.current
  val invalidationRev by WishlistThumbnailCache.cacheInvalidationRevision.collectAsState()
  val memoryCached = remember(imageUrl, invalidationRev) {
    WishlistThumbnailCache.peekMemoryCache(imageUrl)
  }
  val bitmap by produceState<ImageBitmap?>(
    initialValue = memoryCached,
    key1 = imageUrl,
    key2 = invalidationRev
  ) {
    value = if (!imageUrl.isNullOrBlank()) {
      runCatching { WishlistThumbnailCache.loadThumbnail(context, imageUrl) }.getOrNull()
    } else {
      null
    }
  }

  val cornerRadius = (size * 0.2f).coerceIn(2.dp, 14.dp)
  val shape = RoundedCornerShape(cornerRadius)
  Box(
    modifier = modifier
      .size(size)
      .clip(shape)
      .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
      .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    contentAlignment = Alignment.Center
  ) {
    val bmp = bitmap
    if (bmp != null) {
      Image(
        bitmap = bmp,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize()
      )
    } else {
      Icon(
        imageVector = Icons.Default.ShoppingBag,
        contentDescription = contentDescription,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(size * 0.45f)
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WishlistLinkImportDialog(
  state: WishlistLinkImportUiState,
  existingStores: List<String>,
  onConvertToMxn: (Double, String) -> Double,
  onDismiss: () -> Unit,
  onInputChanged: (String) -> Unit,
  onTypeChanged: (String) -> Unit,
  onPreorderDateChanged: (String) -> Unit,
  onStartFetch: () -> Unit,
  onCancelFetch: () -> Unit,
  onUpdateDraft: (String, (ImportedWishlistDraft) -> ImportedWishlistDraft) -> Unit,
  onRemoveDraft: (String) -> Unit,
  onConfirmSave: () -> Unit,
  onOpenDraftWebView: (String) -> Unit = {},
  onCloseDraftWebView: () -> Unit = {},
  onUseWebViewPageHtml: (draftId: String, pageUrl: String, html: String, cookieHeader: String?) -> Unit = { _, _, _, _ -> },
  onUseWebViewPageData: (
    draftId: String,
    pageUrl: String,
    html: String,
    cookieHeader: String?,
    extractedSnapshot: WebViewExtractedSnapshot?
  ) -> Unit = { draftId, pageUrl, html, cookieHeader, _ ->
    onUseWebViewPageHtml(draftId, pageUrl, html, cookieHeader)
  },
  getStoreCurrencyCookiesForUrl: (String) -> List<Cookie> = { emptyList() },
  onForgetStoreCurrency: (pageUrl: String) -> Unit = {},
  resolveStoreWebViewMode: (pageUrl: String, draftCurrency: String?) -> StoreWebViewMode = { url, curr ->
    StoreWebViewPolicy.resolveDefaultViewMode(url, curr, null)
  },
  onSaveStoreWebViewMode: (pageUrl: String, mode: StoreWebViewMode) -> Unit = { _, _ -> },
  onFallbackModeChanged: (DirectFetchFallbackMode) -> Unit = {},
  onAutoCaptureChanged: (Boolean) -> Unit = {},
  onStartBrowserQueue: () -> Unit = {},
  onOpenNextQueuedDraft: () -> Unit = {},
  onSkipQueuedDraft: (String?) -> Unit = {},
  onCancelBrowserQueue: () -> Unit = {},
  onSyncCurrencyCookies: (pageUrl: String, cookieHeader: String?) -> Unit = { _, _ -> },
  bottomSystemInset: Dp? = null,
  topSystemInset: Dp? = null,
  startSystemInset: Dp? = null,
  endSystemInset: Dp? = null,
  webViewTestHtmlProvider: ((ImportedWishlistDraft) -> Triple<String, String, String?>)? = null,
  webViewTestJpySwitchExecutor: ((ImportedWishlistDraft, StoreWebViewMode) -> JpySwitchActionResult)? = null,
  webViewTestPageProbeOverride: ((ImportedWishlistDraft) -> WebViewPageProbeResult)? = null,
  webViewTestSnapshotProvider: ((ImportedWishlistDraft) -> Pair<WebViewExtractedSnapshot?, String>)? = null
) {
  val dismissAllowed = !state.isFetching
  val validSaveCount = remember(state.drafts) { state.drafts.count { it.isValidToSave } }
  val activeWebViewDraft = remember(state.activeWebViewDraftId, state.drafts) {
    state.activeWebViewDraftId?.let { id -> state.drafts.firstOrNull { it.draftId == id } }
  }

  val safeInsets = rememberActivityImporterSafeInsets(
    explicitBottomSystemInset = bottomSystemInset,
    explicitTopSystemInset = topSystemInset,
    explicitStartSystemInset = startSystemInset,
    explicitEndSystemInset = endSystemInset,
    viaLabel = "A_ACTIVITY_OVERLAY"
  )
  val safeStart = safeInsets.start
  val safeEnd = safeInsets.end
  val safeTop = safeInsets.top
  val footerBottomPadding = safeInsets.footerBottomPadding

  val stepLogName = if (state.hasParsedBatch) "IMPORT_STEP_B" else "IMPORT_STEP_A"
  LaunchedEffect(stepLogName, safeInsets.footerBottomPadding.value.toInt(), safeInsets.source) {
    AppLogger.i(
      "ImportInsets",
      "screen=$stepLogName via=A_ACTIVITY_OVERLAY insetSource=${safeInsets.source} measuredBottomDp=${safeInsets.measuredBottom.value.toInt()} fallbackResDp=${safeInsets.fallbackBottom.value.toInt()} appliedBottomDp=${safeInsets.footerBottomPadding.value.toInt()} topDp=${safeInsets.top.value.toInt()}"
    )
  }

  // Atrás cierra primero el navegador de tienda (su BackHandler se registra después) y luego el importador.
  BackHandler(enabled = activeWebViewDraft == null) {
    if (dismissAllowed) onDismiss()
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .zIndex(100f)
      .testTag("link_import_overlay_root")
  ) {
    // Scrim separado para consumir toques al fondo sin fusionar la semántica de los hijos.
    Box(
      modifier = Modifier
        .matchParentSize()
        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f))
        .pointerInput(Unit) { detectTapGestures {} }
    )
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val isCompactPhone = maxWidth < 840.dp

      Box(
        modifier = Modifier
          .fillMaxSize()
          .then(
            if (isCompactPhone) {
              Modifier
            } else {
              Modifier
                .padding(
                  start = safeStart,
                  top = safeTop,
                  end = safeEnd,
                  bottom = footerBottomPadding
                )
                .padding(horizontal = 16.dp, vertical = 14.dp)
            }
          ),
        contentAlignment = Alignment.Center
      ) {
        Surface(
          modifier = if (isCompactPhone) {
            Modifier.fillMaxSize()
          } else {
            Modifier
              .fillMaxWidth()
              .widthIn(max = 720.dp)
              .fillMaxHeight(0.94f)
          },
          shape = if (isCompactPhone) RoundedCornerShape(0.dp) else RoundedCornerShape(24.dp),
          color = MaterialTheme.colorScheme.surface,
          border = if (isCompactPhone) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          tonalElevation = if (isCompactPhone) 0.dp else 6.dp
        ) {
          Scaffold(
            modifier = Modifier
              .fillMaxSize()
              .testTag("link_import_dialog_scaffold"),
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .then(
                    if (isCompactPhone) {
                      Modifier.padding(start = safeStart, end = safeEnd, top = safeTop)
                    } else {
                      Modifier
                    }
                  )
                  .padding(start = 16.dp, end = 12.dp, top = 10.dp)
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = if (state.hasParsedBatch) {
                        "Revisar enlaces (${state.drafts.size})"
                      } else {
                        "Importar desde enlace"
                      },
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                      text = if (state.hasParsedBatch) {
                        "Edita cualquier dato antes de confirmar. Nada se guarda solo."
                      } else {
                        "Pega hasta 20 enlaces de tiendas. Todo pasará a vista previa editable."
                      },
                      fontSize = 11.5.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                  IconButton(
                    onClick = { if (dismissAllowed) onDismiss() },
                    enabled = dismissAllowed,
                    modifier = Modifier
                      .size(48.dp)
                      .testTag("close_link_importer_button")
                  ) {
                    Icon(Icons.Default.Close, contentDescription = "Cerrar importador")
                  }
                }
                HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
              }
            },
            bottomBar = {
              Surface(
                tonalElevation = 3.dp,
                shadowElevation = 6.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.testTag("link_import_bottom_bar")
              ) {
                Column(
                  modifier = Modifier
                    .fillMaxWidth()
                    .then(
                      if (isCompactPhone) {
                        Modifier.padding(
                          start = safeStart + 16.dp,
                          end = safeEnd + 16.dp,
                          top = 10.dp,
                          bottom = footerBottomPadding
                        )
                      } else {
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                      }
                    )
                ) {
                  HorizontalDivider(modifier = Modifier.padding(bottom = 10.dp))
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    TextButton(
                      onClick = onDismiss,
                      enabled = dismissAllowed,
                      modifier = Modifier
                        .heightIn(min = 52.dp)
                        .testTag("link_import_footer_close_button")
                    ) {
                      Text(
                        text = if (state.hasParsedBatch) "Cerrar" else "Cancelar",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                      )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (!state.hasParsedBatch) {
                      Button(
                        onClick = onStartFetch,
                        enabled = !state.isFetching && state.rawUrlsText.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                          containerColor = BluePrimaryDark,
                          contentColor = Color.White
                        ),
                        modifier = Modifier
                          .heightIn(min = 52.dp)
                          .testTag("start_link_fetch_button")
                      ) {
                        Text("Leer enlaces", fontWeight = FontWeight.Bold, maxLines = 1)
                      }
                    } else {
                      Button(
                        onClick = onConfirmSave,
                        enabled = validSaveCount > 0,
                        colors = ButtonDefaults.buttonColors(
                          containerColor = EmeraldAccent,
                          contentColor = Color.White
                        ),
                        modifier = Modifier
                          .heightIn(min = 52.dp)
                          .testTag("confirm_save_import_batch_button")
                      ) {
                        Text("Guardar $validSaveCount", fontWeight = FontWeight.ExtraBold, maxLines = 1)
                      }
                    }
                  }
                }
              }
            }
          ) { innerPadding ->
            Column(
              modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .then(
                  if (isCompactPhone) {
                    Modifier.padding(start = safeStart, end = safeEnd)
                  } else {
                    Modifier
                  }
                )
                .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
            if (!state.hasParsedBatch) {
              val detectedUrls = remember(state.rawUrlsText) {
                WishlistLinkImporter.extractUrlsFromText(
                  state.rawUrlsText,
                  maxUrls = WishlistLinkImporter.MAX_BATCH_URLS + 1
                )
              }
              Column(
                modifier = Modifier
                  .fillMaxSize()
                  .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
              ) {
              OutlinedTextField(
                value = state.rawUrlsText,
                onValueChange = onInputChanged,
                enabled = !state.isFetching,
                label = { Text("Enlaces de productos (1 por línea o texto)") },
                placeholder = {
                  Text("https://www.nin-nin-game.com/...\nhttps://www.amiami.com/...")
                },
                leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                trailingIcon = {
                  if (state.rawUrlsText.isNotEmpty() && !state.isFetching) {
                    IconButton(onClick = { onInputChanged("") }) {
                      Icon(Icons.Default.Close, contentDescription = "Limpiar enlaces")
                    }
                  }
                },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("link_import_urls_input")
              )

              val countOverLimit = detectedUrls.size > WishlistLinkImporter.MAX_BATCH_URLS
              Text(
                text = if (countOverLimit) {
                  "Detectados más de ${WishlistLinkImporter.MAX_BATCH_URLS} enlaces (máximo ${WishlistLinkImporter.MAX_BATCH_URLS} por lote)."
                } else {
                  "Enlaces detectados: ${detectedUrls.size} / ${WishlistLinkImporter.MAX_BATCH_URLS}"
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (countOverLimit) RoseAccent else MaterialTheme.colorScheme.onSurfaceVariant
              )

              Text(
                text = "Guardar lote inicialmente en:",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                  selected = state.targetType == "PREORDER",
                  onClick = { if (!state.isFetching) onTypeChanged("PREORDER") },
                  label = { Text("Preorden / Preventa", fontSize = 12.sp) },
                  modifier = Modifier.testTag("link_import_type_preorder")
                )
                FilterChip(
                  selected = state.targetType == "WISHLIST",
                  onClick = { if (!state.isFetching) onTypeChanged("WISHLIST") },
                  label = { Text("Lista de Deseos", fontSize = 12.sp) },
                  modifier = Modifier.testTag("link_import_type_wishlist")
                )
              }

              FlujoDatePickerField(
                value = state.defaultPreorderDate,
                label = "Fecha de pre-orden (tu registro, hoy por defecto)",
                onDateSelectedIso = { if (!state.isFetching) onPreorderDateChanged(it) },
                fieldTestTag = "link_import_preorder_date",
                allowClear = true
              )
              Text(
                text = "Indica cuándo registras tu pre-orden (no es la fecha de apertura de tienda ni la de lanzamiento).",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )

              Text(
                text = "Si no puede leer la tienda:",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                FilterChip(
                  selected = state.fallbackMode == DirectFetchFallbackMode.ASK_ME,
                  onClick = { if (!state.isFetching) onFallbackModeChanged(DirectFetchFallbackMode.ASK_ME) },
                  label = { Text("Preguntarme", fontSize = 12.sp) },
                  modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("fallback_mode_ask_me")
                )
                FilterChip(
                  selected = state.fallbackMode == DirectFetchFallbackMode.AUTO_BROWSER,
                  onClick = { if (!state.isFetching) onFallbackModeChanged(DirectFetchFallbackMode.AUTO_BROWSER) },
                  label = { Text("Abrir navegador automáticamente", fontSize = 12.sp) },
                  modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("fallback_mode_auto_browser")
                )
                FilterChip(
                  selected = state.fallbackMode == DirectFetchFallbackMode.DIRECT_ONLY,
                  onClick = { if (!state.isFetching) onFallbackModeChanged(DirectFetchFallbackMode.DIRECT_ONLY) },
                  label = { Text("Solo lectura directa", fontSize = 12.sp) },
                  modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("fallback_mode_direct_only")
                )
              }

              Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier
                  .fillMaxWidth()
                  .minimumInteractiveComponentSize()
                  .clickable(enabled = !state.isFetching) {
                    onAutoCaptureChanged(!state.autoCaptureOnDetect)
                  }
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "Capturar automáticamente al detectar",
                      fontSize = 12.5.sp,
                      fontWeight = FontWeight.Bold,
                      color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                      text = "Al detectar título, precio y moneda estables, captura solo y vuelve al formulario.",
                      fontSize = 11.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                  Switch(
                    checked = state.autoCaptureOnDetect,
                    onCheckedChange = { if (!state.isFetching) onAutoCaptureChanged(it) },
                    enabled = !state.isFetching,
                    modifier = Modifier.testTag("auto_capture_on_detect_switch")
                  )
                }
              }

              state.inputValidationError?.let { errMsg ->
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  color = RoseAccent.copy(alpha = 0.14f),
                  border = BorderStroke(1.dp, RoseAccent.copy(alpha = 0.45f)),
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("link_import_validation_error")
                ) {
                  Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = RoseAccent, modifier = Modifier.size(18.dp))
                    Text(text = errMsg, fontSize = 12.sp, color = RoseAccent, fontWeight = FontWeight.SemiBold)
                  }
                }
              }

              if (state.isFetching) {
                Surface(
                  shape = RoundedCornerShape(14.dp),
                  color = BluePrimaryDark.copy(alpha = 0.12f),
                  border = BorderStroke(1.dp, BluePrimaryDark.copy(alpha = 0.45f)),
                  modifier = Modifier.fillMaxWidth()
                ) {
                  Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                  ) {
                    val progress = if (state.progressTotal > 0) {
                      (state.progressCurrent.toFloat() / state.progressTotal.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    Text(
                      text = "Leyendo ${state.progressCurrent} de ${state.progressTotal}…",
                      fontSize = 13.sp,
                      fontWeight = FontWeight.ExtraBold,
                      color = BluePrimaryDark,
                      modifier = Modifier.testTag("link_import_progress_text")
                    )
                    LinearProgressIndicator(
                      progress = { progress },
                      modifier = Modifier.fillMaxWidth()
                    )
                    if (state.currentProcessingUrl.isNotBlank()) {
                      Text(
                        text = state.currentProcessingUrl,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                      )
                    }
                    OutlinedButton(
                      onClick = onCancelFetch,
                      modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("cancel_link_fetch_button")
                    ) {
                      Text("Cancelar lectura", fontWeight = FontWeight.Bold)
                    }
                  }
                }
              }
            }
          } else {
            // Step B: Editable batch preview
            val readyCount = state.drafts.count { it.status == ImportDraftStatus.READY && !it.isDuplicate }
            val captureCount = state.drafts.count { it.status == ImportDraftStatus.NEEDS_BROWSER_CAPTURE }
            val reviewCount = state.drafts.count {
              it.status == ImportDraftStatus.NEEDS_REVIEW || (
                !it.hasSupportedCurrency &&
                  it.status != ImportDraftStatus.FAILED &&
                  it.status != ImportDraftStatus.NEEDS_BROWSER_CAPTURE
                )
            }
            val dupCount = state.drafts.count { it.isDuplicate }
            val failedCount = state.drafts.count { it.status == ImportDraftStatus.FAILED }
            val nextQueuedDraft = state.nextQueuedDraftPromptId?.let { nextId ->
              state.drafts.firstOrNull { it.draftId == nextId }
            }

            Column(
              modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
              verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                BatchSummaryBadge("Listos: $readyCount", EmeraldAccent)
                if (captureCount > 0) BatchSummaryBadge("Por capturar: $captureCount", BluePrimaryDark)
                if (reviewCount > 0) BatchSummaryBadge("Por revisar: $reviewCount", AmberAccent)
                if (dupCount > 0) BatchSummaryBadge("Duplicados: $dupCount", BluePrimaryDark)
                if (failedCount > 0) BatchSummaryBadge("Fallidos: $failedCount", RoseAccent)
              }

              if (nextQueuedDraft != null) {
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  color = BluePrimaryDark.copy(alpha = 0.12f),
                  border = BorderStroke(1.dp, BluePrimaryDark.copy(alpha = 0.45f)),
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("browser_capture_queue_banner")
                ) {
                  Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                  ) {
                    Text(
                      text = "Siguiente enlace en cola (${state.pendingBrowserQueueDraftIds.size} por capturar)",
                      fontSize = 12.sp,
                      fontWeight = FontWeight.ExtraBold,
                      color = BluePrimaryDark
                    )
                    Text(
                      text = nextQueuedDraft.finalUrl.ifBlank { nextQueuedDraft.originalUrl },
                      fontSize = 11.sp,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                      verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                      Button(
                        onClick = onOpenNextQueuedDraft,
                        colors = ButtonDefaults.buttonColors(containerColor = BluePrimaryDark, contentColor = Color.White),
                        modifier = Modifier
                          .heightIn(min = 48.dp)
                          .testTag("queue_open_next_button")
                      ) {
                        Text("Capturar siguiente", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                      }
                      OutlinedButton(
                        onClick = { onSkipQueuedDraft(nextQueuedDraft.draftId) },
                        modifier = Modifier
                          .heightIn(min = 48.dp)
                          .testTag("queue_skip_next_button")
                      ) {
                        Text("Saltar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                      }
                      TextButton(
                        onClick = onCancelBrowserQueue,
                        modifier = Modifier
                          .heightIn(min = 48.dp)
                          .testTag("queue_cancel_button")
                      ) {
                        Text("Cancelar cola", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RoseAccent)
                      }
                    }
                  }
                }
              } else if (captureCount > 1) {
                OutlinedButton(
                  onClick = onStartBrowserQueue,
                  modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("start_browser_queue_button")
                ) {
                  Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Capturar pendientes en cola ($captureCount)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
              }

              if (state.drafts.isEmpty()) {
                Box(
                  modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                  contentAlignment = Alignment.Center
                ) {
                  Text(
                    text = "No quedan elementos en la vista previa.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              } else {
                LazyColumn(
                  modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("link_import_drafts_list"),
                  verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                  itemsIndexed(state.drafts, key = { _, d -> d.draftId }) { idx, draft ->
                    ImportedWishlistDraftCard(
                      index = idx,
                      draft = draft,
                      existingStores = existingStores,
                      onConvertToMxn = onConvertToMxn,
                      onUpdate = { transform -> onUpdateDraft(draft.draftId, transform) },
                      onRemove = { onRemoveDraft(draft.draftId) },
                      onOpenStoreWebView = { onOpenDraftWebView(draft.draftId) }
                    )
                  }
                }
              }
            }
          }
          }
        }
      }
      }
    }
  }

  if (activeWebViewDraft != null) {
    val targetUrl = activeWebViewDraft.finalUrl.ifBlank { activeWebViewDraft.originalUrl }
    val resolvedInitialMode = remember(activeWebViewDraft.draftId, targetUrl, activeWebViewDraft.currency) {
      resolveStoreWebViewMode(targetUrl, activeWebViewDraft.currency)
    }
    val queueIdx = state.pendingBrowserQueueDraftIds.indexOf(activeWebViewDraft.draftId)
    val inQueue = queueIdx >= 0 && state.pendingBrowserQueueDraftIds.size > 1
    WishlistStoreWebViewDialog(
      initialUrl = targetUrl,
      draftTitle = activeWebViewDraft.title.ifBlank { activeWebViewDraft.store },
      draftId = activeWebViewDraft.draftId,
      draftCurrency = activeWebViewDraft.currency,
      draftType = activeWebViewDraft.type,
      directFetchPhaseCode = activeWebViewDraft.directFetchPhaseCode,
      autoCaptureOnDetect = state.autoCaptureOnDetect,
      queuePosition = if (inQueue) queueIdx + 1 else 0,
      queueTotal = if (inQueue) state.pendingBrowserQueueDraftIds.size else 0,
      onSkipQueueItem = if (inQueue) { { onSkipQueuedDraft(activeWebViewDraft.draftId) } } else null,
      onCancelQueue = if (inQueue) onCancelBrowserQueue else null,
      onSyncCurrencyCookies = onSyncCurrencyCookies,
      initialViewMode = resolvedInitialMode,
      onViewModeChanged = onSaveStoreWebViewMode,
      onForgetStoreCurrency = onForgetStoreCurrency,
      initialCurrencyCookies = remember(targetUrl) { getStoreCurrencyCookiesForUrl(targetUrl) },
      bottomSystemInset = bottomSystemInset,
      topSystemInset = topSystemInset,
      startSystemInset = startSystemInset,
      endSystemInset = endSystemInset,
      testHtmlProvider = webViewTestHtmlProvider?.let { provider ->
        { provider(activeWebViewDraft) }
      },
      testJpySwitchExecutor = webViewTestJpySwitchExecutor?.let { exec ->
        { mode -> exec(activeWebViewDraft, mode) }
      },
      testPageProbeOverride = webViewTestPageProbeOverride?.let { probe ->
        { probe(activeWebViewDraft) }
      },
      testSnapshotProvider = webViewTestSnapshotProvider?.let { sp ->
        { sp(activeWebViewDraft) }
      },
      onDismiss = onCloseDraftWebView,
      onUsePageData = { finalUrl, html, cookieHeader, snapshot ->
        onUseWebViewPageData(activeWebViewDraft.draftId, finalUrl, html, cookieHeader, snapshot)
      }
    )
  }
}

@Composable
private fun BatchSummaryBadge(text: String, color: Color) {
  Surface(
    shape = RoundedCornerShape(50),
    color = color.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
  ) {
    Text(
      text = text,
      fontSize = 11.sp,
      fontWeight = FontWeight.Bold,
      color = color,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportedWishlistDraftCard(
  index: Int,
  draft: ImportedWishlistDraft,
  existingStores: List<String>,
  onConvertToMxn: (Double, String) -> Double,
  onUpdate: ((ImportedWishlistDraft) -> ImportedWishlistDraft) -> Unit,
  onRemove: () -> Unit,
  onOpenStoreWebView: () -> Unit = {}
) {
  val clipboardManager = LocalClipboardManager.current
  var showStoreSuggestions by remember { mutableStateOf(false) }
  val storeSuggestions = remember(draft.store, existingStores) {
    WishlistStoreAutocomplete.filterSuggestions(draft.store, existingStores)
  }

  val isFailed = draft.status == ImportDraftStatus.FAILED
  val isNeedsBrowserCapture = draft.status == ImportDraftStatus.NEEDS_BROWSER_CAPTURE
  val needsAttention = !isFailed && !isNeedsBrowserCapture && (draft.hasReviewAlert || !draft.hasSupportedCurrency)
  val canOpenStoreWebView = remember(draft.finalUrl, draft.originalUrl) {
    StoreWebViewPolicy.normalizeInitialWebViewUrl(draft.finalUrl.ifBlank { draft.originalUrl }) != null
  }
  val cardBorderColor = when {
    isFailed -> RoseAccent.copy(alpha = 0.55f)
    isNeedsBrowserCapture -> BluePrimaryDark.copy(alpha = 0.6f)
    needsAttention -> AmberAccent.copy(alpha = 0.65f)
    draft.isDuplicate -> BluePrimaryDark.copy(alpha = 0.5f)
    else -> MaterialTheme.colorScheme.outlineVariant
  }

  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("import_draft_card_$index"),
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    border = BorderStroke(1.dp, cardBorderColor)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      // Top bar: Thumbnail + Status + Quitar
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        if (!isFailed) {
          WishlistThumbnail(
            imageUrl = draft.imageUrl,
            contentDescription = draft.title.ifBlank { "Miniatura del producto" },
            size = 56.dp
          )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          val (statusLabel, statusColor) = when {
            isFailed -> "No se pudo leer" to RoseAccent
            isNeedsBrowserCapture -> "Capturar desde navegador" to BluePrimaryDark
            needsAttention -> "Revisa este dato" to AmberAccent
            else -> "Leído" to EmeraldAccent
          }
          Surface(
            shape = RoundedCornerShape(50),
            color = statusColor.copy(alpha = 0.16f),
            modifier = Modifier.testTag("import_draft_status_badge_$index")
          ) {
            Text(
              text = statusLabel,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = statusColor,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
          }
          Text(
            text = draft.finalUrl.ifBlank { draft.originalUrl },
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }

        TextButton(
          onClick = onRemove,
          colors = ButtonDefaults.textButtonColors(contentColor = RoseAccent),
          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("remove_import_draft_$index")
        ) {
          Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("Quitar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
      }

      // Brief capture summary (e.g. "Capturado: Strong Body 1/12 · ¥7,608 JPY · 2027/06/30 · imagen ✓")
      val captureSummaryText = draft.lastCaptureSummary
      if (!captureSummaryText.isNullOrBlank()) {
        Surface(
          modifier = Modifier
            .fillMaxWidth()
            .testTag("import_draft_capture_summary_$index"),
          shape = RoundedCornerShape(8.dp),
          color = EmeraldAccent.copy(alpha = 0.13f),
          border = BorderStroke(1.dp, EmeraldAccent.copy(alpha = 0.45f))
        ) {
          Text(
            text = captureSummaryText,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = EmeraldAccent,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
          )
        }
      }

      // Phase diagnostic strip (copiable, free of cookies/tokens/query params)
      val diagText = draft.lastCapturePhaseDiagnostic
      if (!diagText.isNullOrBlank()) {
        Surface(
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable {
              clipboardManager.setText(AnnotatedString(diagText))
            }
            .testTag("import_draft_phase_diagnostic_$index"),
          shape = RoundedCornerShape(8.dp),
          color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = diagText,
              fontSize = 10.5.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.weight(1f)
            )
            Icon(
              imageVector = Icons.Default.ContentCopy,
              contentDescription = "Copiar diagnóstico",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(13.dp)
            )
          }
        }
      }

      // Badges row: Duplicate, Review alert, Estimated date, Store status
      if (draft.isDuplicate || needsAttention || draft.releaseDateEstimated || !draft.storeStatus.isNullOrBlank()) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          if (draft.isDuplicate) {
            Surface(
              shape = RoundedCornerShape(50),
              color = BluePrimaryDark.copy(alpha = 0.18f),
              modifier = Modifier.testTag("import_draft_duplicate_badge_$index")
            ) {
              Text(
                text = "Ya existe (${draft.duplicateMatchSource ?: "registro previo"})",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = BluePrimaryDark,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
              )
            }
          }
          if (needsAttention) {
            Surface(
              shape = RoundedCornerShape(50),
              color = AmberAccent.copy(alpha = 0.2f),
              modifier = Modifier.testTag("import_draft_review_badge_$index")
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(Icons.Default.WarningAmber, contentDescription = null, tint = AmberAccent, modifier = Modifier.size(12.dp))
                Text("Revisa este dato", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AmberAccent)
              }
            }
          }
          if (draft.releaseDateEstimated) {
            Surface(
              shape = RoundedCornerShape(50),
              color = MaterialTheme.colorScheme.secondaryContainer,
              modifier = Modifier.testTag("import_draft_estimated_date_badge_$index")
            ) {
              val labelSuffix = draft.releaseOriginalLabel?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
              Text(
                text = "fecha estimada$labelSuffix",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
              )
            }
          }
          if (!draft.storeStatus.isNullOrBlank()) {
            Surface(
              shape = RoundedCornerShape(50),
              color = MaterialTheme.colorScheme.tertiaryContainer,
              modifier = Modifier.testTag("import_draft_store_status_$index")
            ) {
              Text(
                text = "Tienda: ${draft.storeStatus}",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
              )
            }
          }
        }
      }

      // Duplicate resolution toggle
      if (draft.isDuplicate && !isFailed) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip(
            selected = draft.duplicateResolution == DuplicateResolution.SKIP,
            onClick = { onUpdate { it.copy(duplicateResolution = DuplicateResolution.SKIP) } },
            label = { Text("Omitir", fontSize = 12.sp) },
            modifier = Modifier.testTag("import_draft_dup_skip_$index")
          )
          FilterChip(
            selected = draft.duplicateResolution == DuplicateResolution.UPDATE_EXISTING,
            onClick = { onUpdate { it.copy(duplicateResolution = DuplicateResolution.UPDATE_EXISTING) } },
            label = {
              Text(
                text = if (draft.duplicateExistingId != null) "Actualizar datos" else "Incluir de todos modos",
                fontSize = 12.sp
              )
            },
            modifier = Modifier.testTag("import_draft_dup_update_$index")
          )
        }
      }

      if (isFailed) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = RoseAccent.copy(alpha = 0.12f),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("import_draft_error_$index")
        ) {
          Text(
            text = draft.errorMessage ?: "No se pudo leer este enlace",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = RoseAccent,
            modifier = Modifier.padding(10.dp)
          )
        }
        return@Column
      }

      if (isNeedsBrowserCapture && canOpenStoreWebView) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = BluePrimaryDark.copy(alpha = 0.10f),
          border = BorderStroke(1.dp, BluePrimaryDark.copy(alpha = 0.4f)),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("import_draft_browser_capture_box_$index")
        ) {
          Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Text(
              text = draft.errorMessage ?: "La tienda no respondió a la lectura directa.",
              fontSize = 11.5.sp,
              fontWeight = FontWeight.Bold,
              color = BluePrimaryDark
            )
            Text(
              text = "Abre la tienda en el navegador integrado, verifica moneda/datos y toca \"Capturar datos de esta página\".",
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
              onClick = onOpenStoreWebView,
              colors = ButtonDefaults.buttonColors(
                containerColor = BluePrimaryDark,
                contentColor = Color.White
              ),
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("import_draft_open_store_webview_$index")
            ) {
              Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Abrir tienda y capturar", fontWeight = FontWeight.ExtraBold)
            }
          }
        }
      } else if ((draft.status == ImportDraftStatus.NEEDS_REVIEW || needsAttention) && canOpenStoreWebView) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = AmberAccent.copy(alpha = 0.10f),
          border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.35f)),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            if (!draft.reviewReason.isNullOrBlank()) {
              Text(
                text = draft.reviewReason,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = AmberAccent,
                modifier = Modifier.testTag("import_draft_review_reason_$index")
              )
            }
            Text(
              text = "Si la tienda mostró otra moneda o bloqueó la lectura, ábrela aquí para fijar moneda o variante y luego toca \"Capturar datos de esta página\".",
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
              onClick = onOpenStoreWebView,
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("import_draft_open_store_webview_$index")
            ) {
              Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Abrir tienda", fontWeight = FontWeight.Bold)
            }
          }
        }
      } else if (!draft.reviewReason.isNullOrBlank() && needsAttention) {
        Text(
          text = draft.reviewReason,
          fontSize = 11.5.sp,
          fontWeight = FontWeight.Bold,
          color = AmberAccent,
          modifier = Modifier.testTag("import_draft_review_reason_$index")
        )
      }

      // Type chips per card
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
          selected = draft.type == "PREORDER",
          onClick = { onUpdate { it.copy(type = "PREORDER") } },
          label = { Text("Preorden", fontSize = 11.5.sp) }
        )
        FilterChip(
          selected = draft.type == "WISHLIST",
          onClick = { onUpdate { it.copy(type = "WISHLIST") } },
          label = { Text("Deseo", fontSize = 11.5.sp) }
        )
      }

      // Title
      OutlinedTextField(
        value = draft.title,
        onValueChange = { newVal ->
          onUpdate {
            val nextEdited = if (newVal.isNotBlank()) it.userEditedFields + "title" else it.userEditedFields - "title"
            it.copy(title = newVal, reviewTitle = newVal.isBlank(), userEditedFields = nextEdited)
          }
        },
        label = { Text("Artículo / Producto") },
        isError = draft.reviewTitle || draft.title.isBlank(),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("import_draft_title_$index")
      )

      // Store with autocomplete
      Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
          value = draft.store,
          onValueChange = { raw ->
            showStoreSuggestions = raw.isNotBlank()
            onUpdate {
              val nextEdited = if (raw.isNotBlank()) it.userEditedFields + "store" else it.userEditedFields - "store"
              it.copy(store = raw, userEditedFields = nextEdited)
            }
          },
          label = { Text("Tienda / Vendedor") },
          singleLine = true,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("import_draft_store_$index")
        )
        if (showStoreSuggestions && storeSuggestions.isNotEmpty()) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            Column(modifier = Modifier.fillMaxWidth()) {
              storeSuggestions.take(5).forEach { suggestion ->
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable {
                      showStoreSuggestions = false
                      onUpdate {
                        it.copy(store = suggestion, userEditedFields = it.userEditedFields + "store")
                      }
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Text(suggestion, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
              }
            }
          }
        }
      }

      // Price & Currency
      OutlinedTextField(
        value = draft.priceText,
        onValueChange = { raw ->
          onUpdate { current ->
            val targetCurrency = if (current.isJpyLockedStore) "JPY" else current.currency
            val parsed = WishlistLinkImporter.parseLocalizedPrice(
              raw = raw,
              expectedCurrency = targetCurrency.ifBlank { null }
            )
            val validPositive = parsed != null && parsed > 0.0
            val nextEdited = if (raw.isNotBlank()) current.userEditedFields + "price" else current.userEditedFields - "price"
            current.copy(
              currency = if (current.isJpyLockedStore) "JPY" else current.currency,
              priceText = raw,
              reviewPrice = !validPositive,
              reviewCurrency = if (current.isJpyLockedStore) !validPositive else current.reviewCurrency,
              userEditedFields = nextEdited
            )
          }
        },
        label = {
          Text(
            if (draft.isJpyLockedStore) "Precio en yenes (JPY)"
            else "Precio en moneda origen (${draft.currency.ifBlank { "por definir" }})"
          )
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        isError = draft.reviewPrice || (draft.parsedPrice ?: 0.0) <= 0.0,
        singleLine = true,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("import_draft_price_$index")
      )

      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = if (draft.isJpyLockedStore) "Moneda fija (tienda japonesa)" else "Moneda de origen",
          fontSize = 11.5.sp,
          fontWeight = FontWeight.SemiBold,
          color = if (!draft.hasSupportedCurrency || draft.reviewCurrency) AmberAccent else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (draft.isJpyLockedStore) {
          Surface(
            shape = RoundedCornerShape(50),
            color = BluePrimaryDark.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, BluePrimaryDark.copy(alpha = 0.45f)),
            modifier = Modifier.testTag("import_draft_currency_jpy_locked_$index")
          ) {
            Text(
              text = "JPY (fija)",
              fontWeight = FontWeight.ExtraBold,
              fontSize = 11.5.sp,
              color = BluePrimaryDark,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
          }
          if (draft.reviewCurrency || (draft.parsedPrice ?: 0.0) <= 0.0) {
            Text(
              text = "Tienda en yenes — captura el precio en JPY (no se convierte desde otra moneda).",
              fontSize = 11.sp,
              color = AmberAccent,
              fontWeight = FontWeight.Medium,
              modifier = Modifier.testTag("import_draft_currency_warning_$index")
            )
          }
        } else {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WishlistCurrency.entries.forEach { currEnum ->
              val curr = currEnum.name
              FilterChip(
                selected = draft.currency.equals(curr, ignoreCase = true),
                onClick = {
                  onUpdate {
                    it.copy(
                      currency = curr,
                      reviewCurrency = false,
                      userEditedFields = it.userEditedFields + "currency"
                    )
                  }
                },
                label = { Text(curr, fontWeight = FontWeight.Bold, fontSize = 11.5.sp) },
                modifier = Modifier.testTag("import_draft_currency_${curr}_$index")
              )
            }
          }
          if (!draft.hasSupportedCurrency) {
            Text(
              text = if (draft.currency.isBlank()) {
                "Moneda ambigua ($) — elige MXN, USD, JPY, EUR o HKD."
              } else {
                "Moneda detectada (${draft.currency}) no soportada directamente — elige MXN, USD, JPY, EUR o HKD."
              },
              fontSize = 11.sp,
              color = AmberAccent,
              fontWeight = FontWeight.Medium,
              modifier = Modifier.testTag("import_draft_currency_warning_$index")
            )
          }
        }
      }

      // Optional MXN Estimate (does NOT replace original foreign price)
      if (!draft.currency.equals("MXN", ignoreCase = true)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          OutlinedTextField(
            value = draft.estimatedMxnText,
            onValueChange = { raw -> onUpdate { it.copy(estimatedMxnText = raw) } },
            label = { Text("Estimado en MXN (opcional)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier
              .weight(1f)
              .testTag("import_draft_estimated_mxn_$index")
          )
          val rawPrice = draft.parsedPrice
          TextButton(
            enabled = rawPrice != null && rawPrice > 0.0 && draft.hasSupportedCurrency,
            onClick = {
              if (rawPrice != null && draft.hasSupportedCurrency) {
                val mxn = runCatching { onConvertToMxn(rawPrice, draft.currency) }.getOrNull()
                if (mxn != null && mxn > 0.0) {
                  onUpdate { it.copy(estimatedMxnText = "%.2f".format(Locale.US, mxn)) }
                }
              }
            },
            modifier = Modifier.heightIn(min = 48.dp)
          ) {
            Text("Estimar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
          }
        }
      }

      // Dates
      FlujoDatePickerField(
        value = draft.releaseDate,
        label = "Fecha de lanzamiento (YYYY-MM-DD, opcional)",
        onDateSelectedIso = { newIso ->
          onUpdate {
            val nextEdited = if (newIso.isNotBlank()) it.userEditedFields + "releaseDate" else it.userEditedFields - "releaseDate"
            it.copy(
              releaseDate = newIso,
              releaseDateEstimated = false,
              releaseOriginalLabel = null,
              reviewDate = false,
              userEditedFields = nextEdited
            )
          }
        },
        fieldTestTag = "import_draft_release_date_$index",
        allowClear = true
      )

      FlujoDatePickerField(
        value = draft.preorderDate,
        label = "Fecha de pre-orden (tu registro)",
        onDateSelectedIso = { newIso ->
          onUpdate {
            val nextEdited = if (newIso.isNotBlank()) it.userEditedFields + "preorderDate" else it.userEditedFields - "preorderDate"
            it.copy(preorderDate = newIso, userEditedFields = nextEdited)
          }
        },
        fieldTestTag = "import_draft_preorder_date_$index",
        allowClear = true
      )
      Text(
        text = "Fecha en que tú registras el pedido (distinta a la fecha de lanzamiento).",
        fontSize = 10.5.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )

      OutlinedTextField(
        value = draft.finalUrl,
        onValueChange = { raw ->
          onUpdate {
            val nextEdited = if (raw.isNotBlank()) it.userEditedFields + "url" else it.userEditedFields - "url"
            it.copy(finalUrl = raw, userEditedFields = nextEdited)
          }
        },
        label = { Text("Enlace del producto") },
        singleLine = true,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("import_draft_url_$index")
      )

      OutlinedTextField(
        value = draft.imageUrl.orEmpty(),
        onValueChange = { raw ->
          onUpdate {
            val nextEdited = if (raw.isNotBlank()) it.userEditedFields + "imageUrl" else it.userEditedFields - "imageUrl"
            it.copy(imageUrl = raw.ifBlank { null }, userEditedFields = nextEdited)
          }
        },
        label = { Text("URL de imagen (opcional)") },
        singleLine = true,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("import_draft_image_url_$index")
      )

      OutlinedTextField(
        value = draft.notes,
        onValueChange = { raw ->
          onUpdate {
            val nextEdited = if (raw.isNotBlank()) it.userEditedFields + "notes" else it.userEditedFields - "notes"
            it.copy(notes = raw, userEditedFields = nextEdited)
          }
        },
        label = { Text("Notas") },
        modifier = Modifier
          .fillMaxWidth()
          .testTag("import_draft_notes_$index")
      )

      // Optional launch obligation checkbox (default OFF)
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 48.dp)
          .clickable(enabled = draft.canScheduleLaunchObligation) {
            onUpdate { it.copy(createScheduledObligation = !it.createScheduledObligation) }
          }
          .testTag("import_draft_create_obligation_$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Checkbox(
          checked = draft.createScheduledObligation && draft.canScheduleLaunchObligation,
          enabled = draft.canScheduleLaunchObligation,
          onCheckedChange = { checked ->
            onUpdate { it.copy(createScheduledObligation = checked) }
          }
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Crear pago programado en la fecha de lanzamiento",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (draft.canScheduleLaunchObligation) {
              MaterialTheme.colorScheme.onSurface
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            }
          )
          Text(
            text = if (draft.canScheduleLaunchObligation) {
              "Programará un gasto único el ${draft.releaseDate} sin tocar saldos actuales."
            } else {
              "Requiere fecha de lanzamiento válida y monto en MXN (o Estimado en MXN)."
            },
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
    }
  }
}
