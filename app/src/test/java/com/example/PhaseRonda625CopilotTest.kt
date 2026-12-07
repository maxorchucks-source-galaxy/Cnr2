package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.CopilotMessageEntity
import com.example.data.local.CopilotSessionEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.data.security.SecurityAuditLogger
import com.example.domain.BackupAndAiHelper
import com.example.domain.CopilotAttachmentHelper
import com.example.domain.FinancialEngine
import com.example.domain.FinancialEnums
import com.example.domain.FinancialMetrics
import com.example.domain.ObligationWithDue
import com.example.ui.screens.AiCopilotScreen
import com.example.ui.screens.SettingsScreen
import com.example.viewmodel.MainViewModel
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Ronda 6.2.5 — Copiloto: Modelos Gemini vigentes (dic 2026), contexto configurable,
 * archivos adjuntos generales, fix de teclado, restauración/listado/exportación de historial de chats.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhaseRonda625CopilotTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
    context.getSharedPreferences(ReminderNotificationWorker.PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
    AiCredentialsRepository(context).clearAllApiKeys()
    FlujoControlDatabase.resetInstanceForTests()
    AppLogger.initialize(context)
    AppLogger.clearLogs(context)
    AppLogger.flushForTests()
    SecurityAuditLogger.clearEvents()
    db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
  }

  private val activeCollectorJobs = mutableListOf<Job>()

  @After
  fun tearDown() {
    activeCollectorJobs.forEach { it.cancel() }
    activeCollectorJobs.clear()
    db.close()
    FlujoControlDatabase.resetInstanceForTests()
  }

  private fun activateUiState(vm: MainViewModel) {
    val job = CoroutineScope(Dispatchers.Main.immediate).launch {
      vm.uiState.collect {}
    }
    activeCollectorJobs += job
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

  // =========================================================================
  // 1. Catálogo de modelos Gemini vigentes (dic 2026), migración y fallback
  // =========================================================================

  @Test
  fun test1_geminiCatalog_migratesRetiredModels_andFallbackSkips404WhileStoppingOn401() {
    val geminiAllowed = FinancialEnums.ALLOWED_AI_MODELS.filter { it.startsWith("gemini-") }.toSet()
    assertEquals(
      setOf(
        "gemini-3.8-flash",
        "gemini-3.6-flash",
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite"
      ),
      geminiAllowed
    )
    val retired = listOf(
      "gemini-3-flash-preview",
      "gemini-2.5-flash",
      "gemini-2.5-pro",
      "gemini-2.0-flash",
      "gemini-1.5-flash",
      "gemini-3.1-pro-preview"
    )
    retired.forEach { oldModel ->
      assertFalse("No debe permitirse modelo retirado $oldModel", FinancialEnums.isAllowedAiModel("GEMINI", oldModel))
      assertEquals(
        "Modelo retirado $oldModel debe migrar a gemini-3.8-flash",
        "gemini-3.8-flash",
        FinancialEnums.sanitizeAiModel("GEMINI", oldModel)
      )
    }

    // Al guardar/cargar un modelo retirado en el repositorio, el ViewModel lo corrige a gemini-3.8-flash
    val repo = AiCredentialsRepository(context)
    repo.saveProfileMetadata(
      userName = "Tester",
      model = "gemini-2.5-pro",
      priority = BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
      personalContext = "",
      provider = "GEMINI"
    )
    val vm = MainViewModel(db.dao(), context)
    assertEquals("gemini-3.8-flash", vm.uiState.value.aiConfig.model)

    // Fallback: si gemini-3.8-flash responde 404 y gemini-3.6-flash responde 200 -> éxito con respaldo
    val attemptedUrls = mutableListOf<String>()
    vm.httpClientForTests = OkHttpClient.Builder()
      .addInterceptor { chain ->
        val url = chain.request().url.toString()
        attemptedUrls += url
        if (url.contains("gemini-3.8-flash")) {
          Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(404)
            .message("Not Found")
            .body("""{"error":{"code":404,"message":"models/gemini-3.8-flash not found"}}""".toResponseBody("application/json".toMediaType()))
            .build()
        } else {
          Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("""{"candidates":[{"content":{"parts":[{"text":"OK desde respaldo 3.5 lite"}]}}]}""".toResponseBody("application/json".toMediaType()))
            .build()
        }
      }
      .build()

    var fallbackOk: Boolean? = null
    var fallbackReply = ""
    vm.testGeminiConnection("AIzaFakeValidKey123456", "gemini-3.8-flash", "GEMINI") { ok, msg ->
      fallbackOk = ok
      fallbackReply = msg
    }
    assertTrue(awaitCondition { fallbackOk != null })
    assertEquals(true, fallbackOk)
    assertTrue("Debe intentar primero gemini-3.8-flash: $attemptedUrls", attemptedUrls.firstOrNull()?.contains("gemini-3.8-flash") == true)
    assertTrue("Debe usar respaldo gemini-3.5-flash-lite: $attemptedUrls", attemptedUrls.any { it.contains("gemini-3.5-flash-lite") })
    assertTrue(fallbackReply.contains("OK desde respaldo 3.5 lite"))

    // Si todos devuelven 404 -> mensaje claro en español indicando cambiar modelo en Ajustes
    vm.httpClientForTests = OkHttpClient.Builder()
      .addInterceptor { chain ->
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(404)
          .message("Not Found")
          .body("""{"error":{"code":404}}""".toResponseBody("application/json".toMediaType()))
          .build()
      }
      .build()

    var all404Ok: Boolean? = null
    var all404Msg = ""
    vm.testGeminiConnection("AIzaFakeValidKey123456", "gemini-3.8-flash", "GEMINI") { ok, msg ->
      all404Ok = ok
      all404Msg = msg
    }
    assertTrue(awaitCondition { all404Ok != null })
    assertEquals(false, all404Ok)
    assertEquals(
      "El modelo seleccionado ya no existe o no está disponible para tu clave. Cambia de modelo en Ajustes → Configuración de IA.",
      all404Msg
    )

    // Si el primario devuelve 401 -> aborta de inmediato sin intentar otros modelos
    val authAttempts = mutableListOf<String>()
    vm.httpClientForTests = OkHttpClient.Builder()
      .addInterceptor { chain ->
        authAttempts += chain.request().url.toString()
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(401)
          .message("Unauthorized")
          .body("""{"error":{"message":"API_KEY_INVALID"}}""".toResponseBody("application/json".toMediaType()))
          .build()
      }
      .build()

    var authOk: Boolean? = null
    vm.testGeminiConnection("AIzaBadKey", "gemini-3.8-flash", "GEMINI") { ok, _ ->
      authOk = ok
    }
    assertTrue(awaitCondition { authOk != null })
    assertEquals(false, authOk)
    assertEquals("401 debe detener fallback en 1 intento", 1, authAttempts.size)
  }

  // =========================================================================
  // 2. Modos de contexto, toggles granulares y recorte por presupuesto
  // =========================================================================

  @Test
  fun test2_buildCopilotContext_allFourModes_customToggles_andBudgetTrimming() {
    val accounts = listOf(
      AccountEntity(id = "acc_bbva", name = "BBVA Nómina", type = "DEBIT", balanceCents = 1_500_000L),
      AccountEntity(id = "acc_nu", name = "Nu Moradita", type = "CREDIT", balanceCents = 320_000L, creditLimitCents = 1_000_000L)
    )
    val obligations = listOf(
      ObligationEntity(
        id = "ob_internet",
        title = "Internet Fibra",
        type = "EXPENSE",
        category = "Servicios",
        amountCents = 65_000L,
        frequency = "MONTHLY",
        dayOfMonth = 15
      )
    )
    val goals = listOf(
      GoalEntity(
        id = "goal_emer",
        name = "Fondo de Emergencia",
        targetCents = 5_000_000L,
        savedCents = 1_500_000L,
        deadline = "2027-06-01"
      )
    )
    val movements = (1..30).map { idx ->
      val day = idx.toString().padStart(2, '0')
      MovementEntity(
        id = "mov_$idx",
        date = "2026-12-$day",
        type = "EXPENSE",
        amountCents = (idx * 10_000L),
        accountId = "acc_bbva",
        title = "Compra comercio #$idx con descripción larga para probar límite de tokens",
        category = "Supermercado"
      )
    }
    val metrics = FinancialMetrics(
      liquid = 15_000.0,
      debt = 3_200.0,
      debtCards = 3_200.0,
      debtCardsRevolving = 3_200.0,
      incM = 28_000.0,
      expM = 11_000.0,
      score = 84,
      next14 = listOf(ObligationWithDue(obligation = obligations.first(), due = "2026-12-15", days = 3, paid = false))
    )

    // Modo ANONIMIZADO: igual a buildMinimalAiContext + nota adicional libre
    val minimal = BackupAndAiHelper.buildMinimalAiContext(
      question = "¿Cómo voy este mes?",
      priority = BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
      metrics = metrics,
      tokenMode = BackupAndAiHelper.AiTokenMode.NORMAL
    )
    val anon = BackupAndAiHelper.buildCopilotContext(
      question = "¿Cómo voy este mes?",
      priority = BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
      metrics = metrics,
      tokenMode = BackupAndAiHelper.AiTokenMode.NORMAL,
      contextMode = BackupAndAiHelper.AiContextMode.ANONYMIZED,
      freeContextText = "Prefiero pagar antes del viernes.",
      accounts = accounts,
      movements = movements,
      obligations = obligations,
      goals = goals
    )
    assertTrue(anon.startsWith(minimal))
    assertTrue(anon.contains("Prefiero pagar antes del viernes."))
    assertFalse("Anonimizado no debe exponer BBVA Nómina", anon.contains("BBVA Nómina"))
    assertFalse("Anonimizado no debe exponer movimientos individuales", anon.contains("Compra comercio"))

    // Modo COMPLETO (DETALLADO): incluye cuentas, movimientos, compromisos y metas
    val full = BackupAndAiHelper.buildCopilotContext(
      question = "Analiza mis finanzas",
      priority = BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
      metrics = metrics,
      tokenMode = BackupAndAiHelper.AiTokenMode.DETAILED,
      contextMode = BackupAndAiHelper.AiContextMode.FULL,
      freeContextText = "Quiero liquidar Nu primero.",
      accounts = accounts,
      movements = movements,
      obligations = obligations,
      goals = goals
    )
    assertTrue(full.contains("BBVA Nómina"))
    assertTrue(full.contains("Nu Moradita"))
    assertTrue(full.contains("Internet Fibra"))
    assertTrue(full.contains("Fondo de Emergencia"))
    assertTrue(full.contains("Compra comercio #30"))
    assertTrue(full.contains("Quiero liquidar Nu primero."))

    // Modo PERSONALIZADO: nombres=false, balances=true, movements=true (límite 10), goals=false, obligations=true
    val custom = BackupAndAiHelper.buildCopilotContext(
      question = "Revisa gastos",
      priority = BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
      metrics = metrics,
      tokenMode = BackupAndAiHelper.AiTokenMode.DETAILED,
      contextMode = BackupAndAiHelper.AiContextMode.CUSTOM,
      accounts = accounts,
      movements = movements,
      obligations = obligations,
      goals = goals,
      ctxIncludeAccountNames = false,
      ctxIncludeBalances = true,
      ctxIncludeMovements = true,
      ctxMovementsLimit = 10,
      ctxIncludeObligations = true,
      ctxIncludeGoals = false
    )
    assertFalse("Sin nombres de cuenta debe ocultar BBVA Nómina", custom.contains("BBVA Nómina"))
    assertTrue("Debe usar etiqueta anónima Cuenta #1", custom.contains("Cuenta #1"))
    assertTrue("Debe incluir últimos 10 (#30)", custom.contains("Compra comercio #30"))
    assertFalse("No debe incluir #15 con límite 10", custom.contains("Compra comercio #15"))
    assertTrue(custom.contains("Internet Fibra"))
    assertFalse("Metas desactivadas no deben aparecer", custom.contains("Fondo de Emergencia"))

    // Modo LIBRE: sin datos financieros agregados ni cuentas ni movimientos
    val free = BackupAndAiHelper.buildCopilotContext(
      question = "¿Qué es el interés compuesto?",
      priority = BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
      metrics = metrics,
      tokenMode = BackupAndAiHelper.AiTokenMode.NORMAL,
      contextMode = BackupAndAiHelper.AiContextMode.FREE,
      freeContextText = "Explícalo con ejemplos sencillos.",
      accounts = accounts,
      movements = movements,
      obligations = obligations,
      goals = goals
    )
    assertTrue(free.contains("Explícalo con ejemplos sencillos."))
    assertTrue(free.contains("¿Qué es el interés compuesto?"))
    assertFalse(free.contains("BBVA Nómina"))
    assertFalse(free.contains("Liquidez disponible"))
    assertFalse(free.contains("Internet Fibra"))

    // Presupuesto ECONOMY (650 tokens): recorta movimientos antiguos primero y conserva agregados y nota libre
    val trimmed = BackupAndAiHelper.buildCopilotContext(
      question = "Resumen rápido",
      priority = BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
      metrics = metrics,
      tokenMode = BackupAndAiHelper.AiTokenMode.ECONOMY,
      contextMode = BackupAndAiHelper.AiContextMode.FULL,
      freeContextText = "NOTA_LIBRE_CRITICA",
      accounts = accounts,
      movements = movements,
      obligations = obligations,
      goals = goals,
      ctxMovementsLimit = 50
    )
    assertTrue("Conserva resumen financiero agregado", trimmed.contains("Resumen financiero agregado"))
    assertTrue("Conserva nota libre del usuario", trimmed.contains("NOTA_LIBRE_CRITICA"))
    assertTrue("Debe mantenerse acotado cerca del presupuesto ECONOMY", BackupAndAiHelper.estimateTokens(trimmed) <= 680)
  }

  // =========================================================================
  // 3. Restauración automática de sesión activa, fallback y conteo de mensajes
  // =========================================================================

  @Test
  fun test3_activeSession_persistsAndRestoresAcrossViewModels_withFallbackToMostRecent() {
    val vm1 = MainViewModel(db.dao(), context)
    activateUiState(vm1)
    vm1.setLocalOnlyMode(true)
    vm1.sendCopilotMessage("Primer mensaje guardado")
    assertTrue(
      awaitCondition {
        vm1.uiState.value.activeCopilotSessionId != null &&
          vm1.uiState.value.copilotSessions.isNotEmpty()
      }
    )
    val savedSessionId = vm1.uiState.value.activeCopilotSessionId!!
    assertTrue(
      awaitCondition {
        (vm1.uiState.value.copilotSessionMessageCounts[savedSessionId] ?: 0) >= 2
      }
    )

    // Nueva instancia de MainViewModel restaura la misma sesión y sus mensajes
    val vm2 = MainViewModel(db.dao(), context)
    activateUiState(vm2)
    assertTrue(
      awaitCondition {
        vm2.uiState.value.activeCopilotSessionId == savedSessionId &&
          vm2.uiState.value.copilotMessages.any { it.text.contains("Primer mensaje guardado") }
      }
    )

    // Nuevo mensaje se agrega a la sesión restaurada
    vm2.sendCopilotMessage("Segundo mensaje en la misma sesión")
    assertTrue(
      awaitCondition {
        (vm2.uiState.value.copilotSessionMessageCounts[savedSessionId] ?: 0) >= 4
      }
    )

    // Si la sesión guardada en prefs ya no existe, cae a la sesión más reciente (ORDER BY updatedAt DESC)
    runBlocking {
      val older = CopilotSessionEntity(id = "s_old", title = "Vieja", createdAt = 1000L, updatedAt = 1000L)
      val newer = CopilotSessionEntity(id = "s_new", title = "Más reciente", createdAt = 2000L, updatedAt = 9_999_999_999_999L)
      db.dao().upsertCopilotSession(older)
      db.dao().upsertCopilotSession(newer)
      db.dao().insertCopilotMessage(
        CopilotMessageEntity(
          id = "m_new_1",
          sessionId = "s_new",
          role = "user",
          text = "Mensaje de sesión más reciente",
          timestamp = "12:00",
          createdAt = 5000L
        )
      )
    }
    context.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)
      .edit()
      .putString(MainViewModel.PREF_ACTIVE_COPILOT_SESSION_ID, "id_inexistente")
      .commit()

    val vm3 = MainViewModel(db.dao(), context)
    activateUiState(vm3)
    assertTrue(
      awaitCondition {
        vm3.uiState.value.activeCopilotSessionId == "s_new" &&
          vm3.uiState.value.copilotMessages.any { it.text == "Mensaje de sesión más reciente" }
      }
    )
  }

  // =========================================================================
  // 4. Adjuntos generales (.txt/.csv/.json, truncado, rechazo PDF/binario, BD)
  // =========================================================================

  @Test
  fun test4_attachments_parseText_truncateLarge_rejectPdfAndBinary_andPersistMarkerOnly() {
    // 1) Archivo CSV / JSON válido
    val csvBytes = "fecha,concepto,monto\n2026-12-01,Café,-85.00".toByteArray(StandardCharsets.UTF_8)
    val csvResult = CopilotAttachmentHelper.parseTextAttachmentBytes("gastos.csv", csvBytes, "text/csv")
    assertTrue(csvResult is CopilotAttachmentHelper.AttachmentParseResult.TextFile)
    val csvParsed = csvResult as CopilotAttachmentHelper.AttachmentParseResult.TextFile
    assertEquals("gastos.csv", csvParsed.fileName)
    assertFalse(csvParsed.wasTruncated)

    // 2) Archivo > 12,000 caracteres se trunca limpiamente
    val longBody = "a".repeat(15_000).toByteArray(StandardCharsets.UTF_8)
    val longResult = CopilotAttachmentHelper.parseTextAttachmentBytes("notas.txt", longBody, "text/plain")
    assertTrue(longResult is CopilotAttachmentHelper.AttachmentParseResult.TextFile)
    val longParsed = longResult as CopilotAttachmentHelper.AttachmentParseResult.TextFile
    assertTrue(longParsed.wasTruncated)
    assertTrue(longParsed.content.contains("[... contenido truncado]"))

    // 3) PDF rechazado con mensaje claro
    assertEquals(
      CopilotAttachmentHelper.AttachmentKind.UNSUPPORTED,
      CopilotAttachmentHelper.classifyAttachment("application/pdf", "estado.pdf")
    )
    val pdfSpoof = CopilotAttachmentHelper.parseTextAttachmentBytes(
      "falso.txt",
      "%PDF-1.4\n1 0 obj".toByteArray(StandardCharsets.UTF_8),
      "text/plain"
    )
    assertTrue(pdfSpoof is CopilotAttachmentHelper.AttachmentParseResult.Error)
    assertEquals(
      CopilotAttachmentHelper.UNSUPPORTED_FORMAT_MESSAGE,
      (pdfSpoof as CopilotAttachmentHelper.AttachmentParseResult.Error).message
    )

    // 4) Binario con bytes nulos rechazado
    val binaryResult = CopilotAttachmentHelper.parseTextAttachmentBytes(
      "binario.log",
      byteArrayOf(0x41, 0x00, 0x42, 0x43),
      "text/plain"
    )
    assertTrue(binaryResult is CopilotAttachmentHelper.AttachmentParseResult.Error)
    assertEquals(
      CopilotAttachmentHelper.UNSUPPORTED_FORMAT_MESSAGE,
      (binaryResult as CopilotAttachmentHelper.AttachmentParseResult.Error).message
    )

    // 5) Archivo > 200 KB rechazado
    val tooBig = ByteArray(CopilotAttachmentHelper.MAX_TEXT_FILE_BYTES + 10) { 'x'.code.toByte() }
    val tooBigResult = CopilotAttachmentHelper.parseTextAttachmentBytes("grande.txt", tooBig, "text/plain")
    assertEquals(
      CopilotAttachmentHelper.AttachmentParseResult.Error(CopilotAttachmentHelper.FILE_TOO_LARGE_MESSAGE),
      tooBigResult
    )

    // 6) Al enviar a proveedor IA: el HTTP body sí recibe el contenido del archivo, pero la BD solo guarda marcador
    val repo = AiCredentialsRepository(context)
    repo.saveProfileMetadata("Tester", "gemini-3.8-flash", BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL, "", "GEMINI")
    repo.saveApiKey("GEMINI", "AIzaMockAttachmentKey99")
    repo.setProviderConsent("GEMINI", true)

    val vm = MainViewModel(db.dao(), context)
    activateUiState(vm)
    vm.setLocalOnlyMode(false)

    var capturedHttpBody = ""
    vm.httpClientForTests = OkHttpClient.Builder()
      .addInterceptor { chain ->
        val buf = Buffer()
        chain.request().body?.writeTo(buf)
        capturedHttpBody = buf.readUtf8()
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(200)
          .message("OK")
          .body("""{"candidates":[{"content":{"parts":[{"text":"Resumen de tu CSV listo."}]}}]}""".toResponseBody("application/json".toMediaType()))
          .build()
      }
      .build()

    vm.sendCopilotMessage(
      prompt = "Analiza mi archivo",
      imageUri = null,
      attachmentFileName = "estado_dic.csv",
      attachmentTextContent = "SECRETO_CONTENIDO_CSV_LINEA_1"
    )

    assertTrue(
      awaitCondition {
        !vm.uiState.value.isCopilotLoading &&
          capturedHttpBody.isNotBlank() &&
          vm.uiState.value.activeCopilotSessionId != null
      }
    )
    assertTrue("La petición HTTP debe incluir el archivo", capturedHttpBody.contains("SECRETO_CONTENIDO_CSV_LINEA_1"))

    val sid = vm.uiState.value.activeCopilotSessionId!!
    assertTrue(
      awaitCondition {
        runBlocking {
          db.dao().getCopilotMessagesForSessionList(sid).any { it.role == "user" }
        }
      }
    )
    val dbUserMsg = runBlocking { db.dao().getCopilotMessagesForSessionList(sid) }
      .first { it.role == "user" }
    assertTrue(dbUserMsg.text.contains("Analiza mi archivo"))
    assertTrue(dbUserMsg.text.contains("[Archivo adjunto: estado_dic.csv]"))
    assertFalse("La BD no debe duplicar el contenido bruto del archivo", dbUserMsg.text.contains("SECRETO_CONTENIDO_CSV_LINEA_1"))
  }

  // =========================================================================
  // 5. Exportación de chat .txt, versión 6.2.5 / code 15 y BD v8
  // =========================================================================

  @Test
  fun test5_exportChat_andVersion625_andUiSmoke() {
    assertEquals(15, BuildConfig.VERSION_CODE)
    assertEquals("6.2.5", BuildConfig.VERSION_NAME)
    assertEquals(8, FlujoControlDatabase.CURRENT_VERSION)

    val formatted = BackupAndAiHelper.formatCopilotSessionAsPlainText(
      title = "Plan de liquidación",
      exportedAtMillis = 1_765_000_000_000L,
      messages = listOf(
        BackupAndAiHelper.CopilotExportMessage("user", "10:15", "¿Cuánto abono este mes?"),
        BackupAndAiHelper.CopilotExportMessage("assistant", "10:16", "Abona $2,000 a capital.")
      )
    )
    assertTrue(formatted.contains("Plan de liquidación"))
    assertTrue(formatted.contains("Mensajes: 2"))
    assertTrue(formatted.contains("[Tú • 10:15]"))
    assertTrue(formatted.contains("¿Cuánto abono este mes?"))
    assertTrue(formatted.contains("[Copiloto IA • 10:16]"))
    assertTrue(formatted.contains("Abona \$2,000 a capital."))

    val vm = MainViewModel(db.dao(), context)
    activateUiState(vm)
    vm.setLocalOnlyMode(true)
    vm.sendCopilotMessage("Pregunta exportable")
    assertTrue(awaitCondition { vm.uiState.value.activeCopilotSessionId != null })
    val sid = vm.uiState.value.activeCopilotSessionId!!
    assertTrue(awaitCondition { (vm.uiState.value.copilotSessionMessageCounts[sid] ?: 0) >= 2 })

    var exportName = ""
    var exportBody = ""
    vm.exportCopilotSessionText(sid) { name, body ->
      exportName = name
      exportBody = body
    }
    assertTrue(awaitCondition { exportName.isNotBlank() && exportBody.isNotBlank() })
    assertTrue("El archivo debe tener patrón chat_copilot_YYYY-MM-DD.txt: $exportName", exportName.startsWith("chat_copilot_") && exportName.endsWith(".txt"))
    assertTrue(exportBody.contains("Pregunta exportable"))

    // UI Smoke Check en AiCopilotScreen: Chats guardados + Ver contexto abren correctamente
    composeRule.setContent {
      val uiState by vm.uiState.collectAsState()
      MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
          AiCopilotScreen(
            state = uiState,
            aiContextPreview = "Contexto de prueba 13sp",
            onSendMessage = { _, _ -> },
            onClearChat = {},
            onNavigateToSettings = {}
          )
        }
      }
    }
    composeRule.mainClock.advanceTimeBy(500L)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("copilot_sessions_button").assertIsDisplayed()
    composeRule.onNodeWithTag("copilot_view_context_button").assertIsDisplayed().performClick()
    composeRule.mainClock.advanceTimeBy(500L)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("copilot_context_dialog_body").assertIsDisplayed()
    composeRule.onNodeWithText("Contexto de prueba 13sp").assertIsDisplayed()
  }

  @Test
  fun test6_settingsUi_showsContextModesAndLatestGeminiModelsOnly() {
    val vm = MainViewModel(db.dao(), context)
    composeRule.setContent {
      val uiState by vm.uiState.collectAsState()
      MaterialTheme {
        SettingsScreen(
          state = uiState,
          onToggleTheme = {},
          onSaveAiConfig = { _, _, _, _, _, _ -> },
          onTestGeminiConnection = { _, _, _, _ -> },
          onOpenCategoryManager = {},
          onTestImmediateNotification = {},
          onAlertUpcoming7Days = {},
          onScheduleNotification = { _, _, _ -> },
          onSaveAiConfigWithContext = { u, k, m, p, c, prov, cm, names, bal, mov, lim, ob, g ->
            vm.saveAiConfig(u, k, m, p, c, prov, cm, names, bal, mov, lim, ob, g)
          }
        )
      }
    }
    composeRule.waitForIdle()
    val scroller = composeRule.onAllNodes(hasScrollAction()).onFirst()
    scroller.performScrollToNode(hasText("gemini-3.8-flash"))
    composeRule.onNodeWithText("gemini-3.8-flash").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("gemini-2.5-flash").assertDoesNotExist()
    composeRule.onNodeWithText("gemini-3-flash-preview").assertDoesNotExist()

    scroller.performScrollToNode(hasTestTag("settings_ctx_mode_anonymized"))
    composeRule.onNodeWithTag("settings_ctx_mode_anonymized").performScrollTo().assertIsDisplayed()
    scroller.performScrollToNode(hasTestTag("settings_ctx_mode_custom"))
    composeRule.onNodeWithTag("settings_ctx_mode_custom").performScrollTo().performClick()
    scroller.performScrollToNode(hasTestTag("settings_ctx_toggle_names"))
    composeRule.onNodeWithTag("settings_ctx_toggle_names").performScrollTo().assertIsDisplayed()
    assertNotNull(vm.uiState.value.aiConfig)
  }
}
