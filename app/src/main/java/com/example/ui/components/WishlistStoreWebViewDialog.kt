package com.example.ui.components

import android.annotation.SuppressLint
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.StoreWebViewPolicy
import com.example.domain.WishlistLinkImporter
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import okhttp3.Cookie
import org.json.JSONTokener

internal fun decodeEvaluateJavascriptHtml(rawJsResult: String?): String? {
  val trimmed = rawJsResult?.trim().orEmpty()
  if (trimmed.isEmpty() || trimmed == "null") return null
  val decoded = runCatching {
    when (val parsed = JSONTokener(trimmed).nextValue()) {
      is String -> parsed
      else -> null
    }
  }.getOrNull() ?: return null
  if (decoded.isBlank()) return null
  return if (decoded.length > WishlistLinkImporter.MAX_HTML_BYTES) {
    decoded.substring(0, WishlistLinkImporter.MAX_HTML_BYTES)
  } else {
    decoded
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WishlistStoreWebViewDialog(
  initialUrl: String,
  draftTitle: String,
  initialCurrencyCookies: List<Cookie> = emptyList(),
  testHtmlProvider: (() -> Triple<String, String, String?>)? = null,
  onDismiss: () -> Unit,
  onUsePageHtml: (finalUrl: String, html: String, cookieHeader: String?) -> Unit
) {
  val normalizedRootUrl = remember(initialUrl) {
    StoreWebViewPolicy.normalizeInitialWebViewUrl(initialUrl)
  }
  var currentUrl by remember(normalizedRootUrl) {
    mutableStateOf(normalizedRootUrl ?: initialUrl)
  }
  var pageProgress by remember { mutableIntStateOf(0) }
  var isPageLoading by remember { mutableStateOf(normalizedRootUrl != null && testHtmlProvider == null) }
  var isExtractingHtml by remember { mutableStateOf(false) }
  var navNotice by remember { mutableStateOf<String?>(null) }
  var webViewRef by remember { mutableStateOf<WebView?>(null) }

  DisposableEffect(Unit) {
    onDispose {
      runCatching {
        webViewRef?.apply {
          stopLoading()
          loadUrl("about:blank")
          clearHistory()
          destroy()
        }
      }
      webViewRef = null
    }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(
      usePlatformDefaultWidth = false,
      decorFitsSystemWindows = false,
      dismissOnBackPress = true,
      dismissOnClickOutside = false
    )
  ) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .systemBarsPadding()
        .padding(horizontal = 8.dp, vertical = 10.dp),
      contentAlignment = Alignment.Center
    ) {
      Surface(
        modifier = Modifier
          .fillMaxWidth()
          .widthIn(max = 760.dp)
          .fillMaxHeight(0.96f),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 6.dp
      ) {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          // Header
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Icon(
              imageVector = Icons.Default.Lock,
              contentDescription = "Conexión segura HTTPS",
              tint = EmeraldAccent,
              modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = draftTitle.ifBlank { "Vista de tienda" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = currentUrl,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            IconButton(
              onClick = { webViewRef?.reload() },
              enabled = webViewRef != null && normalizedRootUrl != null,
              modifier = Modifier
                .size(48.dp)
                .testTag("store_webview_reload_button")
            ) {
              Icon(Icons.Default.Refresh, contentDescription = "Recargar página")
            }
            IconButton(
              onClick = onDismiss,
              modifier = Modifier
                .size(48.dp)
                .testTag("store_webview_close_button")
            ) {
              Icon(Icons.Default.Close, contentDescription = "Cerrar navegador de tienda")
            }
          }

          // Security Warning Banner
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("store_webview_security_warning"),
            shape = RoundedCornerShape(12.dp),
            color = AmberAccent.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.5f))
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Icon(
                imageVector = Icons.Default.Shield,
                contentDescription = "Aviso de seguridad",
                tint = AmberAccent,
                modifier = Modifier.size(18.dp)
              )
              Text(
                text = "Solo fija la moneda o la variante; no inicies sesión ni pagues aquí",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
              )
            }
          }

          if (navNotice != null) {
            Text(
              text = navNotice.orEmpty(),
              fontSize = 11.sp,
              fontWeight = FontWeight.SemiBold,
              color = RoseAccent,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("store_webview_notice")
            )
          }

          if (isPageLoading) {
            LinearProgressIndicator(
              progress = { (pageProgress / 100f).coerceIn(0.05f, 1f) },
              modifier = Modifier.fillMaxWidth()
            )
          }

          // WebView surface
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            when {
              normalizedRootUrl == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                  Text(
                    text = "Por seguridad solo se permiten páginas HTTPS válidas.",
                    color = RoseAccent,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(16.dp)
                  )
                }
              }
              testHtmlProvider != null -> {
                Box(
                  modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                  contentAlignment = Alignment.Center
                ) {
                  Text(
                    text = "Vista de tienda lista (${normalizedRootUrl}). Toca \"Usar esta página\" para actualizar el borrador.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }
              else -> {
                AndroidView(
                  modifier = Modifier
                    .fillMaxSize()
                    .testTag("store_webview_android_view"),
                  factory = { ctx ->
                    WebView(ctx).apply {
                      setLayerType(View.LAYER_TYPE_HARDWARE, null)
                      overScrollMode = View.OVER_SCROLL_NEVER

                      runCatching {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, false)
                        initialCurrencyCookies.forEach { cookie ->
                          val attr = "${cookie.name}=${cookie.value}; Path=${cookie.path}; Secure"
                          cm.setCookie(normalizedRootUrl, attr)
                        }
                        cm.flush()
                      }

                      settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        @Suppress("DEPRECATION")
                        allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        allowUniversalAccessFromFileURLs = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        setSupportMultipleWindows(false)
                        javaScriptCanOpenWindowsAutomatically = false
                        saveFormData = false
                        @Suppress("DEPRECATION")
                        savePassword = false
                        loadWithOverviewMode = true
                        useWideViewPort = true
                      }

                      webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                          pageProgress = newProgress
                          if (newProgress >= 100) {
                            isPageLoading = false
                          }
                        }
                      }

                      webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                          view: WebView?,
                          request: WebResourceRequest?
                        ): Boolean {
                          val candidate = request?.url?.toString().orEmpty()
                          val allowed = StoreWebViewPolicy.isSameRegistrableDomainHttps(
                            candidateUrl = candidate,
                            rootUrl = normalizedRootUrl
                          )
                          return if (allowed) {
                            navNotice = null
                            false
                          } else {
                            navNotice = "Navegación bloqueada fuera del dominio de la tienda."
                            true
                          }
                        }

                        override fun onPageStarted(
                          view: WebView?,
                          url: String?,
                          favicon: android.graphics.Bitmap?
                        ) {
                          isPageLoading = true
                          if (!url.isNullOrBlank()) {
                            currentUrl = url
                          }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                          isPageLoading = false
                          if (!url.isNullOrBlank()) {
                            currentUrl = url
                          }
                        }
                      }

                      webViewRef = this
                      loadUrl(normalizedRootUrl)
                    }
                  }
                )
              }
            }
          }

          HorizontalDivider()

          // Footer Actions
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            OutlinedButton(
              onClick = onDismiss,
              enabled = !isExtractingHtml,
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("store_webview_cancel_button")
            ) {
              Text("Cancelar", fontWeight = FontWeight.SemiBold)
            }

            Button(
              onClick = {
                if (testHtmlProvider != null) {
                  val (finalUrl, html, cookieHeader) = testHtmlProvider.invoke()
                  onUsePageHtml(finalUrl, html, cookieHeader)
                  return@Button
                }
                val view = webViewRef ?: return@Button
                val rootUrl = normalizedRootUrl ?: return@Button
                isExtractingHtml = true
                navNotice = null
                view.evaluateJavascript(
                  "(function(){return document.documentElement?document.documentElement.outerHTML:'';})();"
                ) { rawResult ->
                  isExtractingHtml = false
                  val activeUrl = view.url?.takeIf {
                    StoreWebViewPolicy.isSameRegistrableDomainHttps(it, rootUrl)
                  } ?: currentUrl
                  val decodedHtml = decodeEvaluateJavascriptHtml(rawResult)
                  if (decodedHtml == null) {
                    navNotice = "Espera a que cargue la página antes de leerla."
                  } else {
                    val cookieHeader = runCatching {
                      CookieManager.getInstance().getCookie(activeUrl)
                    }.getOrNull()
                    onUsePageHtml(activeUrl, decodedHtml, cookieHeader)
                  }
                }
              },
              enabled = normalizedRootUrl != null && !isExtractingHtml,
              colors = ButtonDefaults.buttonColors(
                containerColor = EmeraldAccent,
                contentColor = Color.White
              ),
              modifier = Modifier
                .weight(1.3f)
                .heightIn(min = 48.dp)
                .testTag("store_webview_use_page_button")
            ) {
              if (isExtractingHtml) {
                CircularProgressIndicator(
                  modifier = Modifier.size(18.dp),
                  strokeWidth = 2.dp,
                  color = Color.White
                )
                Spacer(modifier = Modifier.size(8.dp))
              }
              Text("Usar esta página", fontWeight = FontWeight.ExtraBold)
            }
          }
        }
      }
    }
  }
}
