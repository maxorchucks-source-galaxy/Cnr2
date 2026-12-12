package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CopilotMessageEntity
import com.example.data.local.CopilotSessionEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AppLogger
import com.example.domain.BackupAndAiHelper
import com.example.ui.screens.AiCopilotScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.CopilotChatMessage
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Ronda 5 (v6.2.12 / versionCode 22, BD v8):
 * Verifica la exportación de chats del Copiloto IA en HTML con aspecto de chat real,
 * escape seguro contra XSS (<script>), nota para chats vacíos, preservación de
 * exportación en texto plano, y disponibilidad en chat abierto y lista de chats guardados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseRonda632CopilotHtmlTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    AppLogger.initialize(context)
    db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun ronda5_01_htmlContainsTitleExportDateAndMultilineMessages() {
    val exportedAt = 1797091200000L // Timestamp determinista
    val expectedDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(exportedAt))
    val title = "Estrategia de tarjetas 2027"
    val messages = listOf(
      BackupAndAiHelper.CopilotExportMessage(
        role = "user",
        timestamp = "10:15",
        text = "Línea 1: ¿Pago primero BBVA?\nLínea 2: Tengo $4,500 libres."
      ),
      BackupAndAiHelper.CopilotExportMessage(
        role = "assistant",
        timestamp = "10:16",
        text = "Conviene liquidar la de mayor CAT primero."
      )
    )

    val html = BackupAndAiHelper.formatCopilotSessionAsHtml(
      title = title,
      exportedAtMillis = exportedAt,
      messages = messages
    )

    assertTrue(html.startsWith("<!DOCTYPE html>"))
    assertTrue(html.contains(title))
    assertTrue(html.contains(expectedDate))
    assertTrue(html.contains("2 mensajes"))
    assertTrue(html.contains("white-space: pre-wrap"))
    assertTrue(html.contains("Línea 1: ¿Pago primero BBVA?\nLínea 2: Tengo $4,500 libres."))
  }

  @Test
  fun ronda5_02_userAndCopilotHaveDistinctBubbleStylesAndTimestamps() {
    val html = BackupAndAiHelper.formatCopilotSessionAsHtml(
      title = "Revisión mensual",
      exportedAtMillis = System.currentTimeMillis(),
      messages = listOf(
        BackupAndAiHelper.CopilotExportMessage("user", "09:41", "Hola Copiloto"),
        BackupAndAiHelper.CopilotExportMessage("assistant", "09:42", "Hola, aquí tienes tu resumen.")
      )
    )

    assertTrue(html.contains(".user-row {"))
    assertTrue(html.contains("justify-content: flex-end;"))
    assertTrue(html.contains(".assistant-row {"))
    assertTrue(html.contains("justify-content: flex-start;"))
    assertTrue(html.contains("class=\"msg-row user-row\""))
    assertTrue(html.contains("class=\"bubble user-bubble\""))
    assertTrue(html.contains("class=\"msg-row assistant-row\""))
    assertTrue(html.contains("class=\"bubble assistant-bubble\""))
    assertTrue(html.contains("<span class=\"role-label\">Tú</span>"))
    assertTrue(html.contains("<time class=\"msg-time\">09:41</time>"))
    assertTrue(html.contains("<span class=\"role-label\">Copiloto</span>"))
    assertTrue(html.contains("<time class=\"msg-time\">09:42</time>"))
  }

  @Test
  fun ronda5_03_scriptTagsAndHtmlInjectionAreEscapedSafely() {
    val xssPayload = "<script>alert(1)</script><img src=x onerror=\"alert('xss')\"> & <b>hola</b>"
    val html = BackupAndAiHelper.formatCopilotSessionAsHtml(
      title = "Chat <script>bad()</script>",
      exportedAtMillis = System.currentTimeMillis(),
      messages = listOf(
        BackupAndAiHelper.CopilotExportMessage("user", "11:05", xssPayload)
      )
    )

    assertFalse(
      "El HTML exportado nunca debe contener etiquetas <script> ejecutables",
      html.contains("<script", ignoreCase = true)
    )
    assertFalse(
      "El HTML exportado nunca debe contener etiquetas <img> inyectadas",
      html.contains("<img", ignoreCase = true)
    )
    assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
    assertTrue(html.contains("&lt;script&gt;bad()&lt;/script&gt;"))
    assertTrue(html.contains("default-src 'none'"))
  }

  @Test
  fun ronda5_04_emptyChatProducesValidHtmlWithSinMensajesNote() {
    val exportedAt = 1797091200000L
    val expectedDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(exportedAt))
    val html = BackupAndAiHelper.formatCopilotSessionAsHtml(
      title = "Chat nuevo",
      exportedAtMillis = exportedAt,
      messages = emptyList()
    )

    assertTrue(html.contains("<!DOCTYPE html>"))
    assertTrue(html.contains("</html>"))
    assertTrue(html.contains("Chat nuevo"))
    assertTrue(html.contains(expectedDate))
    assertTrue(html.contains("Sin mensajes"))
    assertTrue(html.contains("0 mensajes"))
  }

  @Test
  fun ronda5_05_viewModelExportCopilotSessionHtml_andTextExportBothWork(): Unit = runBlocking {
    val dao = db.dao()
    val now = 1797091200000L
    dao.upsertCopilotSession(
      CopilotSessionEntity(
        id = "sess_html_1",
        title = "Meta vacaciones",
        tokenMode = "NORMAL",
        createdAt = now,
        updatedAt = now
      )
    )
    dao.insertCopilotMessage(
      CopilotMessageEntity(
        id = "m_1",
        sessionId = "sess_html_1",
        role = "user",
        text = "¿Cuánto ahorro al mes?",
        timestamp = "14:20",
        createdAt = now
      )
    )
    dao.insertCopilotMessage(
      CopilotMessageEntity(
        id = "m_2",
        sessionId = "sess_html_1",
        role = "assistant",
        text = "Puedes apartar $3,000 mensuales.",
        timestamp = "14:21",
        createdAt = now + 1000L
      )
    )

    val vm = MainViewModel(dao, context)
    var htmlFileName = ""
    var htmlContent = ""
    vm.exportCopilotSessionHtml("sess_html_1") { name, content ->
      htmlFileName = name
      htmlContent = content
    }
    for (i in 0 until 60) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      if (htmlFileName.isNotEmpty()) break
      delay(50)
    }
    assertTrue("exportCopilotSessionHtml debe responder con archivo HTML", htmlFileName.isNotEmpty())
    assertTrue(htmlFileName.matches(Regex("^chat_copilot_\\d{4}-\\d{2}-\\d{2}\\.html$")))
    assertTrue(htmlContent.contains("Meta vacaciones"))
    assertTrue(htmlContent.contains("¿Cuánto ahorro al mes?"))
    assertTrue(htmlContent.contains("Puedes apartar \$3,000 mensuales."))
    assertTrue(htmlContent.contains("14:20"))

    var txtFileName = ""
    var txtContent = ""
    vm.exportCopilotSessionText("sess_html_1") { name, content ->
      txtFileName = name
      txtContent = content
    }
    for (i in 0 until 60) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      if (txtFileName.isNotEmpty()) break
      delay(50)
    }
    assertTrue("exportCopilotSessionText debe responder con archivo TXT", txtFileName.isNotEmpty())
    assertTrue(txtFileName.matches(Regex("^chat_copilot_\\d{4}-\\d{2}-\\d{2}\\.txt$")))
    assertTrue(txtContent.contains("Meta vacaciones"))
  }

  @Test
  fun ronda5_06_uiExposesHtmlAlongsideTextInOpenChatAndSavedSessions_andVersionIs22Db8() {
    val session = CopilotSessionEntity(
      id = "sess_ui_1",
      title = "Consulta presupuesto",
      tokenMode = "ECONOMY",
      createdAt = 1000L,
      updatedAt = 2000L
    )
    val uiState = FlujoUiState(
      copilotSessions = listOf(session),
      activeCopilotSessionId = session.id,
      copilotSessionMessageCounts = mapOf(session.id to 2),
      copilotMessages = listOf(
        CopilotChatMessage(id = "u1", role = "user", text = "Hola", timestamp = "08:00"),
        CopilotChatMessage(id = "a1", role = "assistant", text = "Buen día", timestamp = "08:01")
      )
    )

    var htmlClicks = 0
    var textClicks = 0

    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        AiCopilotScreen(
          state = uiState,
          aiContextPreview = "Resumen",
          onSendMessage = { _, _ -> },
          onClearChat = {},
          onNavigateToSettings = {},
          onExportSessionSave = { sid -> if (sid == session.id) textClicks++ },
          onExportSessionHtmlSave = { sid -> if (sid == session.id) htmlClicks++ },
          onExportSessionShare = {},
          onExportSessionHtmlShare = {}
        )
      }
    }
    composeRule.waitForIdle()

    // 1. Exportar desde el chat abierto
    composeRule.onNodeWithTag("copilot_active_export_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Exportar como HTML").assertIsDisplayed()
    composeRule.onNodeWithText("Exportar como texto").assertIsDisplayed()
    composeRule.onNodeWithTag("copilot_active_export_html_save").performClick()
    composeRule.waitForIdle()
    assertEquals(1, htmlClicks)

    composeRule.onNodeWithTag("copilot_active_export_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("copilot_active_export_text_save").performClick()
    composeRule.waitForIdle()
    assertEquals(1, textClicks)

    // 2. Exportar desde la lista de chats guardados
    composeRule.onNodeWithTag("copilot_sessions_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("export_session_${session.id}").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Exportar como HTML").assertIsDisplayed()
    composeRule.onNodeWithText("Exportar como texto").assertIsDisplayed()
    composeRule.onNodeWithTag("export_session_html_save_${session.id}").performClick()
    composeRule.waitForIdle()
    assertEquals(2, htmlClicks)

    composeRule.onNodeWithTag("export_session_${session.id}").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("export_session_text_save_${session.id}").performClick()
    composeRule.waitForIdle()
    assertEquals(2, textClicks)

    assertEquals(22, BuildConfig.VERSION_CODE)
    assertEquals("6.2.12", BuildConfig.VERSION_NAME)
    assertEquals(8, FlujoControlDatabase.CURRENT_VERSION)
  }
}
