package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.*
import com.example.domain.FinancialEngine
import com.example.viewmodel.ExchangeRatesState
import com.example.viewmodel.MainViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3ReliabilityTest {

    private lateinit var context: Context
    private lateinit var db: FlujoControlDatabase
    private lateinit var dao: FlujoControlDao

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.dao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun section5_1_widgetAndAppConcurrency_noLostBalanceUpdates() = runBlocking {
        dao.upsertAccount(
            AccountEntity(
                id = "acc_concurrent",
                name = "Cuenta Concurrente",
                type = "DEBIT",
                balance = 1000.0
            )
        )

        // 10 movements on the same account using the exact transactional path used by Widget & App
        val jobs = (1..10).map { idx ->
            async {
                val mov = MovementEntity(
                    id = FinancialEngine.uid(),
                    date = "2026-03-10",
                    type = "EXPENSE",
                    amount = 25.50,
                    accountId = "acc_concurrent",
                    title = "Gasto #$idx",
                    category = "Comida"
                )
                dao.addMovementTransaction(mov, allowOverdraft = false)
            }
        }
        jobs.awaitAll()

        val updatedAcc = dao.getAccountById("acc_concurrent")!!
        // 1000.00 - (10 * 25.50) = 745.00 -> 74500 cents
        assertEquals(74500L, updatedAcc.balanceCents)
        assertEquals(745.0, updatedAcc.balance, 0.0)
        assertEquals(10, dao.getAllMovementsList().size)
        assertEquals(74500L, dao.getLiquidBalanceSumCents())
    }

    @Test
    fun section5_2_reminderSingleNotificationPerPeriod_andDiffSync() {
        val prefs = context.getSharedPreferences("flujo_notified_periods", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val ob = ObligationEntity(
            id = "ob_internet",
            title = "Internet Fibra",
            type = "EXPENSE",
            category = "Servicios",
            amount = 599.0,
            frequency = "MONTHLY",
            dayOfMonth = 15,
            done = false
        )

        // First trigger in period must return true
        val firstTrigger = ReminderNotificationWorker.markAndCheckShouldNotifyThisPeriod(context, ob)
        assertTrue("First trigger in period should notify", firstTrigger)

        // Second trigger in same period (e.g. if AlarmManager backup also fires) must return false
        val secondTrigger = ReminderNotificationWorker.markAndCheckShouldNotifyThisPeriod(context, ob)
        assertFalse("Second trigger in same period must be deduplicated", secondTrigger)
    }

    @Test
    fun section5_3_decoupledExchangeRates_doesNotRecomputeDashboardMetrics() = runBlocking {
        val vm = MainViewModel(dao, context)
        val collectorJob = async {
            vm.uiState.collect { }
        }

        // Wait briefly for initial DB collector to settle
        delay(250)
        val countBefore = vm.metricsComputationCount.get()
        assertTrue("Initial metrics computation should have occurred at least once", countBefore >= 1)

        // Emit 3 exchange rate updates while uiState is actively collected
        vm.updateExchangeRatesForTesting(ExchangeRatesState(usdToMxn = 19.85, eurToMxn = 21.40, isLive = true))
        vm.updateExchangeRatesForTesting(ExchangeRatesState(usdToMxn = 19.90, eurToMxn = 21.45, isLive = true))
        vm.updateExchangeRatesForTesting(ExchangeRatesState(usdToMxn = 20.05, eurToMxn = 21.60, isLive = true))
        delay(200)

        val countAfter = vm.metricsComputationCount.get()
        assertEquals(
            "Updating exchange rates must not trigger FinancialEngine.computeMetrics()",
            countBefore,
            countAfter
        )
        assertEquals(20.05, vm.uiState.value.exchangeRates.usdToMxn, 0.001)
        collectorJob.cancel()
    }

    @Test
    fun section5_3_sqlMovementsPagination_returns50PerPage() = runBlocking {
        dao.upsertAccount(
            AccountEntity(
                id = "acc_paged",
                name = "Cuenta Paginada",
                type = "DEBIT",
                balance = 5000.0
            )
        )

        val movements = (1..120).map { i ->
            MovementEntity(
                id = "mov_$i",
                date = "2026-03-${(i % 28 + 1).toString().padStart(2, '0')}",
                type = if (i % 2 == 0) "EXPENSE" else "INCOME",
                amount = 10.0,
                accountId = "acc_paged",
                title = "Movimiento prueba $i",
                category = "Comida"
            )
        }
        dao.insertMovements(movements)

        val totalCount = dao.countMovementsFiltered(
            searchQuery = "",
            typeFilter = "ALL",
            accountFilter = "ALL",
            categoryFilter = "ALL"
        )
        assertEquals(120, totalCount)

        val firstPage = dao.getMovementsFilteredPaged(
            searchQuery = "",
            typeFilter = "ALL",
            accountFilter = "ALL",
            categoryFilter = "ALL",
            limit = 50,
            offset = 0
        )
        assertEquals(50, firstPage.size)

        val lastPage = dao.getMovementsFilteredPaged(
            searchQuery = "",
            typeFilter = "ALL",
            accountFilter = "ALL",
            categoryFilter = "ALL",
            limit = 50,
            offset = 100
        )
        assertEquals(20, lastPage.size)
    }
}
