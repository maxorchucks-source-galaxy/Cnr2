package com.example

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AppLogger
import com.example.data.security.HardenedNetworkClient
import com.example.data.security.SecurityAuditLogger
import com.example.viewmodel.MainViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLPeerUnverifiedException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseRonda42Test {

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    FlujoControlDatabase.resetInstanceForTests()
    AppLogger.initialize(context)
    AppLogger.clearLogs(context)
    AppLogger.flushForTests()
    SecurityAuditLogger.clearEvents()
  }

  @After
  fun tearDown() {
    FlujoControlDatabase.resetInstanceForTests()
  }

  private fun newTestViewModel(): MainViewModel {
    val db = FlujoControlDatabase.getDatabase(context)
    return MainViewModel(db.dao(), context)
  }

  private fun awaitCondition(timeoutMs: Long = 5000L, predicate: () -> Boolean): Boolean {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      if (predicate()) return true
      Thread.sleep(25L)
    }
    shadowOf(Looper.getMainLooper()).idle()
    return predicate()
  }

  // ==========================================================
  // PUNTO 1 & 2 — CertificatePinner en vivo para los 4 proveedores
  // ==========================================================

  @Test
  fun r42_certificatePinner_containsAmazonPinsForDeepSeek_andUpdatedGtsPinsForOpenAiClaudeGemini() {
    val pins = HardenedNetworkClient.certificatePinner.pins

    val deepSeekPins = pins.filter { it.pattern == "api.deepseek.com" }.map { it.toString() }
    assertTrue(
      "DeepSeek debe fijar Amazon RSA 2048 S24 intermedia: $deepSeekPins",
      deepSeekPins.any { it.contains("v9ynqV4bb3tgtzvRDPip5WM67mIqDACOWO+xCSIrJL4=") }
    )
    assertTrue(
      "DeepSeek debe fijar Amazon Root CA 1 raíz: $deepSeekPins",
      deepSeekPins.any { it.contains("++MBgDH5WGvL9Bcn5Be30cRcL0f5O+NyoXuWtQdX1aI=") }
    )
    assertFalse(
      "NO debe fijar el pin de la hoja *.deepseek.com (rota cada 60-90 días)",
      deepSeekPins.any { it.contains("oZ5/lkiQN2drjggEEnNXCIk0xiU/nJEx/+WKUJsllwI=") }
    )

    val openAiPins = pins.filter { it.pattern == "api.openai.com" }.map { it.toString() }
    assertTrue(
      "OpenAI debe fijar WE1 intermedia verificada en vivo: $openAiPins",
      openAiPins.any { it.contains("kIdp6NNEd8wsugYyyIYFsi1ylMCED3hZbSR8ZFsa/A4=") }
    )
    assertTrue(
      "OpenAI debe fijar GTS Root R4 raíz verificada en vivo: $openAiPins",
      openAiPins.any { it.contains("mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=") }
    )

    val claudePins = pins.filter { it.pattern == "api.anthropic.com" }.map { it.toString() }
    assertTrue(
      "Claude debe fijar WE1 intermedia verificada en vivo: $claudePins",
      claudePins.any { it.contains("kIdp6NNEd8wsugYyyIYFsi1ylMCED3hZbSR8ZFsa/A4=") }
    )
    assertTrue(
      "Claude debe fijar GTS Root R4 raíz verificada en vivo: $claudePins",
      claudePins.any { it.contains("mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=") }
    )

    val geminiPins = pins.filter { it.pattern == "generativelanguage.googleapis.com" }.map { it.toString() }
    assertTrue(
      "Gemini debe incluir WE2 intermedia verificada en vivo: $geminiPins",
      geminiPins.any { it.contains("vh78KSg1Ry4NaqGDV10w/cTb9VH3BQUZoCWNa93W/EY=") }
    )
    assertTrue(
      "Gemini debe incluir GTS Root R4 raíz verificada en vivo: $geminiPins",
      geminiPins.any { it.contains("mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=") }
    )
  }

  // ==========================================================
  // PUNTO 3 — Mensajes honestos en Probar Conexión y Copiloto
  // ==========================================================

  @Test
  fun r42_testConnection_sslPeerUnverified_showsCertificateMessageAndNeverInternetMessage() {
    val vm = newTestViewModel()
    vm.httpClientForTests = OkHttpClient.Builder()
      .addInterceptor {
        throw SSLPeerUnverifiedException("Certificate pinning failure! Peer certificate chain not verified.")
      }
      .build()

    var gotOk: Boolean? = null
    var gotMsg = ""
    vm.testGeminiConnection("sk-deepseek-fake-1234", "deepseek-chat", "DEEPSEEK") { ok, msg ->
      gotOk = ok
      gotMsg = msg
    }

    assertTrue("Debe recibir respuesta de testGeminiConnection", awaitCondition { gotOk != null })
    assertEquals(false, gotOk)
    assertTrue(
      "El mensaje debe mencionar el certificado desactualizado: $gotMsg",
      gotMsg.contains("certificado", ignoreCase = true) &&
        gotMsg.contains("desactualizados", ignoreCase = true)
    )
    assertFalse(
      "NO debe culpar falsamente a la conexión a internet: $gotMsg",
      gotMsg.contains("conexión a internet", ignoreCase = true)
    )

    AppLogger.flushForTests(3000)
    val logText = AppLogger.readRecentLines(context, 40).joinToString("\n")
    assertTrue("AppLogger debe guardar la excepción de pinning: $logText", logText.contains("SSLPeerUnverifiedException"))
  }

  @Test
  fun r42_testConnection_http401_showsInvalidOrExpiredKeyMessage() {
    val vm = newTestViewModel()
    vm.httpClientForTests = OkHttpClient.Builder()
      .addInterceptor { chain ->
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(401)
          .message("Unauthorized")
          .body("""{"error":{"message":"Authentication Fails"}}""".toResponseBody("application/json".toMediaType()))
          .build()
      }
      .build()

    var gotOk: Boolean? = null
    var gotMsg = ""
    vm.testGeminiConnection("sk-invalid-9999", "deepseek-chat", "DEEPSEEK") { ok, msg ->
      gotOk = ok
      gotMsg = msg
    }

    assertTrue(awaitCondition { gotOk != null })
    assertEquals(false, gotOk)
    assertTrue(
      "Debe mencionar explícitamente la API Key inválida o vencida: $gotMsg",
      gotMsg.contains("API Key", ignoreCase = true) &&
        gotMsg.contains("no es válida o está vencida", ignoreCase = true)
    )
    assertFalse(gotMsg.contains("conexión a internet", ignoreCase = true))
  }

  @Test
  fun r42_testConnection_http402_429_timeout_andUnknown_distinguishEachCause() {
    val vm = newTestViewModel()

    // 402 -> sin saldo
    vm.httpClientForTests = OkHttpClient.Builder()
      .addInterceptor { chain ->
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(402)
          .message("Payment Required")
          .body("""{"error":"Insufficient Balance"}""".toResponseBody("application/json".toMediaType()))
          .build()
      }
      .build()
    var msg402 = ""
    vm.testGeminiConnection("sk-key-402", "deepseek-chat", "DEEPSEEK") { _, m -> msg402 = m }
    assertTrue(awaitCondition { msg402.isNotEmpty() })
    assertTrue("402 debe indicar sin saldo/créditos: $msg402", msg402.contains("saldo/créditos", ignoreCase = true))

    // 429 -> límite de peticiones
    vm.httpClientForTests = OkHttpClient.Builder()
      .addInterceptor { chain ->
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(429)
          .message("Too Many Requests")
          .body("""{"error":"Rate limit"}""".toResponseBody("application/json".toMediaType()))
          .build()
      }
      .build()
    var msg429 = ""
    vm.testGeminiConnection("sk-key-429", "deepseek-chat", "DEEPSEEK") { _, m -> msg429 = m }
    assertTrue(awaitCondition { msg429.isNotEmpty() })
    assertTrue("429 debe indicar límite de peticiones: $msg429", msg429.contains("limitando las peticiones", ignoreCase = true))

    // SocketTimeoutException -> internet
    vm.httpClientForTests = OkHttpClient.Builder()
      .addInterceptor { throw SocketTimeoutException("connect timed out") }
      .build()
    var msgTimeout = ""
    vm.testGeminiConnection("sk-key-to", "deepseek-chat", "DEEPSEEK") { _, m -> msgTimeout = m }
    assertTrue(awaitCondition { msgTimeout.isNotEmpty() })
    assertTrue("Timeout debe mencionar conexión a internet: $msgTimeout", msgTimeout.contains("conexión a internet", ignoreCase = true))

    // 500 -> tipo/código + log en Ajustes
    vm.httpClientForTests = OkHttpClient.Builder()
      .addInterceptor { chain ->
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(503)
          .message("Service Unavailable")
          .body("{}".toResponseBody("application/json".toMediaType()))
          .build()
      }
      .build()
    var msg503 = ""
    vm.testGeminiConnection("sk-key-503", "deepseek-chat", "DEEPSEEK") { _, m -> msg503 = m }
    assertTrue(awaitCondition { msg503.isNotEmpty() })
    assertTrue(
      "Otros errores deben mencionar detalle y log en Ajustes: $msg503",
      msg503.contains("HTTP 503") && msg503.contains("log en Ajustes", ignoreCase = true)
    )
  }

  @Test
  fun r42_copilotNormalChat_sslPinningAndHttp401_showSpecificDiagnostic() {
    val vm = newTestViewModel()
    val collectJob: Job = CoroutineScope(Dispatchers.Unconfined).launch {
      vm.uiState.collect {}
    }
    try {
      vm.saveAiConfig(
        userName = "Max",
        apiKey = "sk-deepseek-copilot-key",
        model = "deepseek-chat",
        priority = "Equilibrado (Regla 50/30/20)",
        personalContext = "",
        provider = "DEEPSEEK"
      )
      vm.setProviderConsent("DEEPSEEK", true)
      vm.setLocalOnlyMode(false)

      // 1. Certificado desactualizado en uso normal del Copiloto
      vm.httpClientForTests = OkHttpClient.Builder()
        .addInterceptor { throw SSLPeerUnverifiedException("Certificate pinning failure!") }
        .build()
      val countBeforePin = vm.uiState.value.copilotMessages.size
      vm.sendCopilotMessage("¿Cómo va mi saldo?")
      assertTrue(
        awaitCondition {
          vm.uiState.value.copilotMessages.size >= countBeforePin + 2 && !vm.uiState.value.isCopilotLoading
        }
      )
      val pinReply = vm.uiState.value.copilotMessages.last().text
      assertTrue("Copiloto debe mostrar error de certificado: $pinReply", pinReply.contains("certificado", ignoreCase = true))
      assertFalse("No debe decir conexión a internet en pinning: $pinReply", pinReply.contains("conexión a internet", ignoreCase = true))

      // 2. HTTP 401 en uso normal del Copiloto
      vm.httpClientForTests = OkHttpClient.Builder()
        .addInterceptor { chain ->
          Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("Unauthorized")
            .body("{}".toResponseBody("application/json".toMediaType()))
            .build()
        }
        .build()
      val countBefore401 = vm.uiState.value.copilotMessages.size
      vm.sendCopilotMessage("Analiza mis deudas")
      assertTrue(
        awaitCondition {
          vm.uiState.value.copilotMessages.size >= countBefore401 + 2 && !vm.uiState.value.isCopilotLoading
        }
      )
      val reply401 = vm.uiState.value.copilotMessages.last().text
      assertTrue("Copiloto debe mostrar error de API Key inválida: $reply401", reply401.contains("no es válida o está vencida", ignoreCase = true))
    } finally {
      collectJob.cancel()
    }
  }

  @Test
  fun r42_version612_andSchema5JsonPersistedOver1000Bytes() {
    assertTrue("VERSION_CODE debe ser >= 10 (actual: ${BuildConfig.VERSION_CODE})", BuildConfig.VERSION_CODE >= 10)
    val versionParts = BuildConfig.VERSION_NAME.split(".").mapNotNull { it.toIntOrNull() }
    val major = versionParts.getOrElse(0) { 0 }
    val minor = versionParts.getOrElse(1) { 0 }
    val patch = versionParts.getOrElse(2) { 0 }
    val isAtLeast620 = (major > 6) || (major == 6 && minor > 2) || (major == 6 && minor == 2 && patch >= 0)
    assertTrue(
      "VERSION_NAME debe ser 6.2.0 o superior (actual: ${BuildConfig.VERSION_NAME})",
      isAtLeast620
    )

    val schema5 = File("schemas/com.example.data.local.FlujoControlDatabase/5.json")
      .takeIf { it.exists() }
      ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/5.json")
    assertTrue("5.json debe existir y estar persistido", schema5.exists())
    assertTrue("5.json debe superar 1000 bytes", schema5.length() > 1000L)
    val content = schema5.readText(Charsets.UTF_8)
    assertTrue(content.contains("\"version\": 5"))
    assertTrue(content.contains("\"identityHash\": \"b26511cb2bd693cfc6a7c7cf685f4dcb\""))
  }
}
