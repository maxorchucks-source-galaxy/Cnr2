package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AppLogger
import com.example.ui.components.MovementFormDialog
import com.example.ui.theme.MyApplicationTheme
import com.example.widget.QuickMovementWidgetActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
 * Corrección v6.2.10 / versionCode 20 (BD v8):
 * Verifica que guardar un movimiento rápido desde el widget:
 * 1. No se aborte con LeftCompositionCancellationException ni pierda el registro
 *    si el alcance llamador se cancela durante la transacción (NonCancellable + lifecycleScope).
 * 2. No guarde nada y devuelva InvalidInput ante datos inválidos.
 * 3. Deshabilite Cancelar/Cerrar, muestre "Guardando..." y no cierre el diálogo
 *    prematuramente cuando dismissOnSave = false o isSaving = true.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseCorreccionWidget630Test {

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
  fun widget_01_cancelledCallerScope_stillPersistsMovementInRoomAndReturnsSuccess(): Unit = runBlocking {
    val dao = db.dao()
    dao.upsertAccount(
      AccountEntity(
        id = "acc_widget_1",
        name = "Débito Principal",
        type = "DEBIT",
        balanceCents = 2000_00L
      )
    )

    val enteredHook = CompletableDeferred<Unit>()
    val releaseHook = CompletableDeferred<Unit>()
    val refreshCalled = AtomicBoolean(false)
    val finishedLatch = CountDownLatch(1)
    var capturedResult: QuickMovementWidgetActivity.QuickSaveResult? = null

    val callerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    callerScope.launch {
      try {
        capturedResult = QuickMovementWidgetActivity.saveQuickMovementFromWidget(
          appContext = context,
          dao = dao,
          allowOverdraft = false,
          date = "2026-12-07",
          type = "EXPENSE",
          amount = 350.0,
          accountId = "acc_widget_1",
          toAccountId = null,
          title = "Café widget",
          category = "Alimentos",
          onBeforeTransactionForTest = {
            enteredHook.complete(Unit)
            releaseHook.await()
          },
          refreshAfterSave = { refreshCalled.set(true) }
        )
      } finally {
        finishedLatch.countDown()
      }
    }

    enteredHook.await()
    // Cancelamos el scope llamador justo mientras la corrutina espera antes de la transacción.
    callerScope.cancel("Simulación de LeftCompositionCancellationException")
    releaseHook.complete(Unit)

    assertTrue(
      "La transacción NonCancellable debe finalizar incluso tras cancelar el scope llamador",
      finishedLatch.await(5, TimeUnit.SECONDS)
    )

    val persistedMovements = dao.getAllMovementsList()
    assertEquals("Debe haberse guardado exactamente 1 movimiento", 1, persistedMovements.size)
    assertEquals("Café widget", persistedMovements.first().title)
    assertEquals(350_00L, persistedMovements.first().amountCents)
    assertEquals(1650_00L, dao.getAccountById("acc_widget_1")?.balanceCents)
    assertTrue("Debe refrescar widget/notificación tras guardar", refreshCalled.get())

    // También comprobamos retorno Success limpio en ejecución normal (sin cancelación previa)
    val directResult = QuickMovementWidgetActivity.saveQuickMovementFromWidget(
      appContext = context,
      dao = dao,
      allowOverdraft = false,
      date = "2026-12-07",
      type = "INCOME",
      amount = 150.0,
      accountId = "acc_widget_1",
      toAccountId = null,
      title = "Reembolso",
      category = "Otros ingresos",
      refreshAfterSave = {}
    )
    assertTrue(
      "En flujo normal lifecycleScope debe devolver QuickSaveResult.Success (actual=$directResult)",
      directResult is QuickMovementWidgetActivity.QuickSaveResult.Success
    )
    assertEquals(1800_00L, dao.getAccountById("acc_widget_1")?.balanceCents)
    assertEquals(2, dao.getAllMovementsList().size)
    // capturedResult puede quedar nulo sólo si el Job padre fue cancelado al reanudar post-withContext,
    // pero la persistencia en BD ya se garantizó; si no se canceló antes de retornar, también es Success.
    if (capturedResult != null) {
      assertTrue(capturedResult is QuickMovementWidgetActivity.QuickSaveResult.Success)
    }
  }

  @Test
  fun widget_02_invalidInputs_doNotSaveToDbAndReturnInvalidInput(): Unit = runBlocking {
    val dao = db.dao()
    dao.upsertAccount(
      AccountEntity(
        id = "acc_widget_val",
        name = "Cuenta Prueba",
        type = "DEBIT",
        balanceCents = 1000_00L
      )
    )

    val cases = listOf(
      QuickMovementWidgetActivity.saveQuickMovementFromWidget(
        appContext = context,
        dao = dao,
        allowOverdraft = false,
        date = "2026-12-07",
        type = "EXPENSE",
        amount = 0.0,
        accountId = "acc_widget_val",
        toAccountId = null,
        title = "Monto cero",
        category = "Otros gastos",
        refreshAfterSave = {}
      ),
      QuickMovementWidgetActivity.saveQuickMovementFromWidget(
        appContext = context,
        dao = dao,
        allowOverdraft = false,
        date = "2026-12-07",
        type = "EXPENSE",
        amount = -100.0,
        accountId = "acc_widget_val",
        toAccountId = null,
        title = "Monto negativo",
        category = "Otros gastos",
        refreshAfterSave = {}
      ),
      QuickMovementWidgetActivity.saveQuickMovementFromWidget(
        appContext = context,
        dao = dao,
        allowOverdraft = false,
        date = "07/12/2026",
        type = "EXPENSE",
        amount = 50.0,
        accountId = "acc_widget_val",
        toAccountId = null,
        title = "Fecha inválida",
        category = "Otros gastos",
        refreshAfterSave = {}
      ),
      QuickMovementWidgetActivity.saveQuickMovementFromWidget(
        appContext = context,
        dao = dao,
        allowOverdraft = false,
        date = "2026-12-07",
        type = "EXPENSE",
        amount = 50.0,
        accountId = "",
        toAccountId = null,
        title = "Sin cuenta",
        category = "Otros gastos",
        refreshAfterSave = {}
      ),
      QuickMovementWidgetActivity.saveQuickMovementFromWidget(
        appContext = context,
        dao = dao,
        allowOverdraft = false,
        date = "2026-12-07",
        type = "INVALID_TYPE",
        amount = 50.0,
        accountId = "acc_widget_val",
        toAccountId = null,
        title = "Tipo inválido",
        category = "Otros gastos",
        refreshAfterSave = {}
      )
    )

    assertTrue(cases.all { it is QuickMovementWidgetActivity.QuickSaveResult.InvalidInput })
    assertEquals(0, dao.getAllMovementsList().size)
    assertEquals(1000_00L, dao.getAccountById("acc_widget_val")?.balanceCents)
  }

  @Test
  fun widget_03_isSavingUiState_showsGuardandoBlocksDismissAndHonorsDismissOnSaveFalse() {
    val account = AccountEntity(
      id = "acc_ui_save",
      name = "Débito UI",
      type = "DEBIT",
      balanceCents = 5000_00L
    )
    var dismissed = false
    var saveInvoked = false
    var isSavingState by androidx.compose.runtime.mutableStateOf(false)

    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        MovementFormDialog(
          accounts = listOf(account),
          accountCategories = emptyList(),
          onDismiss = { dismissed = true },
          initialType = "EXPENSE",
          dimAmount = 0f,
          isSaving = isSavingState,
          dismissOnSave = false,
          onSaveMovement = { _, _, _, _, _, _, _ ->
            saveInvoked = true
            isSavingState = true
          }
        )
      }
    }

    composeRule.onNodeWithTag("movement_amount_input").performTextInput("120")
    composeRule.onNodeWithTag("save_movement_button").performClick()

    assertTrue("Al pulsar Guardar movimiento debe dispararse onSaveMovement", saveInvoked)
    assertFalse("Con dismissOnSave=false no debe cerrar el diálogo de forma síncrona", dismissed)

    composeRule.onNodeWithText("Guardando...").assertIsDisplayed()
    composeRule.onNodeWithTag("save_movement_button").assertIsNotEnabled()
    composeRule.onNodeWithTag("cancel_movement_button").assertIsNotEnabled()
    composeRule.onNodeWithContentDescription("Cerrar").assertIsNotEnabled()
    composeRule.onNodeWithTag("cancel_movement_button").performClick()
    assertFalse("Con isSaving=true el botón Cancelar no debe cerrar el diálogo", dismissed)
  }

  @Test
  fun widget_04_versionMetadataAndDbVersionRemainCompliant() {
    assertEquals(20, BuildConfig.VERSION_CODE)
    assertEquals("6.2.10", BuildConfig.VERSION_NAME)
    assertEquals(8, FlujoControlDatabase.CURRENT_VERSION)
  }

  @Test
  fun widget_05_accountingValidationError_returnsValidationErrorWithoutThrowing(): Unit = runBlocking {
    val dao = db.dao()
    dao.upsertAccount(
      AccountEntity(
        id = "acc_widget_od",
        name = "Débito Sin Sobregiro",
        type = "DEBIT",
        balanceCents = 100_00L
      )
    )

    val result = QuickMovementWidgetActivity.saveQuickMovementFromWidget(
      appContext = context,
      dao = dao,
      allowOverdraft = false,
      date = "2026-12-07",
      type = "EXPENSE",
      amount = 500.0,
      accountId = "acc_widget_od",
      toAccountId = null,
      title = "Excede saldo",
      category = "Otros gastos",
      refreshAfterSave = {}
    )

    assertTrue(
      "Debe devolver ValidationError cuando el gasto supera el saldo sin sobregiro (actual=$result)",
      result is QuickMovementWidgetActivity.QuickSaveResult.ValidationError
    )
    assertEquals(0, dao.getAllMovementsList().size)
    assertEquals(100_00L, dao.getAccountById("acc_widget_od")?.balanceCents)
  }
}
