package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AccountCategoryEntity
import com.example.data.local.AccountEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.CreditCardStatementSummary
import com.example.domain.FinancialEngine
import com.example.ui.components.AccountMovementHistorySection
import com.example.ui.components.AccountSectionHeader
import com.example.ui.components.CarouselDotIndicators
import com.example.ui.components.CreditCardVisual
import com.example.ui.components.DebitCashCardVisual
import com.example.ui.components.DepartmentalStoreCardVisual
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.components.FlujoProgressBar
import com.example.ui.components.IconMapper
import com.example.ui.components.LoanCardVisual
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.ui.theme.VioletAccent
import com.example.viewmodel.FlujoUiState
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountsScreen(
  state: FlujoUiState,
  onNewAccount: () -> Unit,
  onEditAccount: (AccountEntity) -> Unit,
  onPayDebt: (AccountEntity) -> Unit,
  onAdjustBalance: (AccountEntity) -> Unit,
  onToggleStatus: (AccountEntity) -> Unit,
  onDeleteAccount: (String) -> Unit,
  onConfirmObligation: (ObligationEntity) -> Unit,
  onActiveAccountChanged: (String?) -> Unit = {},
  loadAccountMovements: suspend (String) -> List<MovementEntity> = { accountId ->
    state.movements
      .filter { it.accountId == accountId || it.toAccountId == accountId }
      .sortedByDescending { it.date }
  }
) {
  val m = state.metrics

  // Ronda 5C (4a): Agrupación en 5 pestañas limpias (4 activas + Canceladas)
  val debitAndCashAccounts = remember(m.activeAccounts) {
    m.activeAccounts.filter { it.type == "DEBIT" || it.type == "CASH" }
  }
  val creditAccounts = remember(m.activeAccounts) {
    m.activeAccounts.filter { it.type == "CREDIT" }
  }
  val departmentalAccounts = remember(m.activeAccounts) {
    m.activeAccounts.filter { it.isDepartmentalCredit }
  }
  val loanAccounts = remember(m.activeAccounts) {
    m.activeAccounts.filter { it.type == "LOAN" }
  }

  // Ronda 5C (4a): Pestaña activa persistida al navegar y regresar
  var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }

  // Ronda 5A/5C: Selección persistente de cuenta dentro de cada pestaña
  var selectedDebitId by rememberSaveable { mutableStateOf<String?>(null) }
  var selectedCreditId by rememberSaveable { mutableStateOf<String?>(null) }
  var selectedDeptId by rememberSaveable { mutableStateOf<String?>(null) }
  var selectedLoanId by rememberSaveable { mutableStateOf<String?>(null) }

  // Clave ligera para refrescar historial cuando cambian los movimientos
  val movementsRevisionKey = remember(state.movements) {
    state.movements.hashCode()
  }

  val cancelledAccent = MaterialTheme.colorScheme.onSurfaceVariant
  val tabs = remember(
    debitAndCashAccounts.size,
    creditAccounts.size,
    departmentalAccounts.size,
    loanAccounts.size,
    m.cancelledAccounts.size,
    cancelledAccent
  ) {
    listOf(
      AccountTabItem(
        key = "debit_cash",
        label = "Débito y efectivo",
        count = debitAndCashAccounts.size,
        accentColor = EmeraldAccent,
        icon = Icons.Default.AccountBalanceWallet
      ),
      AccountTabItem(
        key = "credit",
        label = "Crédito",
        count = creditAccounts.size,
        accentColor = RoseAccent,
        icon = Icons.Default.CreditCard
      ),
      AccountTabItem(
        key = "departmental",
        label = "Departamental",
        count = departmentalAccounts.size,
        accentColor = VioletAccent,
        icon = Icons.Default.Storefront
      ),
      AccountTabItem(
        key = "loans",
        label = "Préstamos",
        count = loanAccounts.size,
        accentColor = AmberAccent,
        icon = Icons.Default.Payments
      ),
      AccountTabItem(
        key = "cancelled",
        label = "Canceladas",
        count = m.cancelledAccounts.size,
        accentColor = cancelledAccent,
        icon = Icons.Default.Archive
      )
    )
  }

  val safeTabIndex = selectedTabIndex.coerceIn(0, tabs.lastIndex)
  val activeTab = tabs[safeTabIndex]

  val activeVisibleAccountId = when (safeTabIndex) {
    0 -> selectedDebitId ?: debitAndCashAccounts.firstOrNull()?.id
    1 -> selectedCreditId ?: creditAccounts.firstOrNull()?.id
    2 -> selectedDeptId ?: departmentalAccounts.firstOrNull()?.id
    3 -> selectedLoanId ?: loanAccounts.firstOrNull()?.id
    else -> null
  }

  LaunchedEffect(activeVisibleAccountId) {
    onActiveAccountChanged(activeVisibleAccountId)
  }

  Column(modifier = Modifier.fillMaxSize()) {
    // Cabecera superior limpia + botón Nueva cuenta (sin fila duplicada de resumen)
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
        Text(
          text = "Cuentas y préstamos",
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
        Text(
          text = "Liquidez, crédito, departamentales y préstamos",
          fontSize = 12.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
      }
      Button(
        onClick = onNewAccount,
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("add_account_button")
      ) {
        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Nueva", fontSize = 12.sp)
      }
    }

    // Ronda 5C (4a/4b): Barra de 5 pestañas sin solapamiento de etiquetas
    ScrollableTabRow(
      selectedTabIndex = safeTabIndex,
      edgePadding = 12.dp,
      containerColor = MaterialTheme.colorScheme.surface,
      contentColor = activeTab.accentColor,
      indicator = { tabPositions ->
        if (safeTabIndex in tabPositions.indices) {
          TabRowDefaults.SecondaryIndicator(
            modifier = Modifier.tabIndicatorOffset(tabPositions[safeTabIndex]),
            height = 3.dp,
            color = activeTab.accentColor
          )
        }
      },
      divider = {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
      },
      modifier = Modifier
        .fillMaxWidth()
        .testTag("accounts_tab_row")
    ) {
      tabs.forEachIndexed { idx, tab ->
        val selected = idx == safeTabIndex
        Tab(
          selected = selected,
          onClick = { selectedTabIndex = idx },
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("accounts_tab_${tab.key}"),
          selectedContentColor = tab.accentColor,
          unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Icon(
              imageVector = tab.icon,
              contentDescription = null,
              modifier = Modifier.size(16.dp)
            )
            Text(
              text = tab.label,
              fontSize = 13.sp,
              fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
              maxLines = 1,
              softWrap = false
            )
            if (tab.count > 0) {
              Surface(
                shape = RoundedCornerShape(50),
                color = if (selected) {
                  tab.accentColor.copy(alpha = 0.18f)
                } else {
                  MaterialTheme.colorScheme.surfaceVariant
                }
              ) {
                Text(
                  text = "${tab.count}",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  softWrap = false,
                  color = if (selected) tab.accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                )
              }
            }
          }
        }
      }
    }

    // Contenido de la pestaña seleccionada
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = 16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
      item { Spacer(modifier = Modifier.height(6.dp)) }

      when (safeTabIndex) {
        // 0. Pestaña: Débito y efectivo (DEBIT, CASH)
        0 -> {
          item(key = "tab_debit_cash") {
            val sectionTotalPesos = debitAndCashAccounts.sumOf { it.balanceCents } / 100.0
            if (debitAndCashAccounts.isEmpty()) {
              AccountTabEmptyState(
                sectionKey = "debit_cash",
                title = "Débito y efectivo",
                totalAmountText = FinancialEngine.money(0.0),
                accentColor = EmeraldAccent,
                icon = Icons.Default.AccountBalanceWallet,
                emptyTitle = "Sin cuentas de débito o efectivo",
                emptySubtitle = "Agrega tu nómina, cuentas de débito o efectivo en mano para controlar tu liquidez disponible.",
                onNewAccount = onNewAccount
              )
            } else {
              key("debit_cash") {
                AccountCarouselSection(
                  sectionKey = "debit_cash",
                  title = "Débito y efectivo",
                  totalAmountText = FinancialEngine.money(sectionTotalPesos),
                  accentColor = EmeraldAccent,
                  accounts = debitAndCashAccounts,
                  selectedAccountId = selectedDebitId,
                  onSelectAccountId = { selectedDebitId = it },
                  state = state,
                  movementsRevisionKey = movementsRevisionKey,
                  loadAccountMovements = loadAccountMovements,
                  onEditAccount = onEditAccount,
                  onPayDebt = onPayDebt,
                  onAdjustBalance = onAdjustBalance,
                  onToggleStatus = onToggleStatus,
                  onDeleteAccount = onDeleteAccount,
                  onConfirmObligation = onConfirmObligation
                ) { acc ->
                  DebitCashCardVisual(account = acc)
                }
              }
            }
          }
        }

        // 1. Pestaña: Crédito (CREDIT)
        1 -> {
          item(key = "tab_credit") {
            val sectionTotalCents = creditAccounts.sumOf { acc ->
              state.metrics.creditCardStatements[acc.id]?.totalDebtCents
                ?: FinancialEngine.computeCreditCardStatementSummary(
                  account = acc,
                  movements = state.movements,
                  obligations = state.obligations
                ).totalDebtCents
            }
            if (creditAccounts.isEmpty()) {
              AccountTabEmptyState(
                sectionKey = "credit",
                title = "Crédito",
                totalAmountText = FinancialEngine.money(0.0),
                accentColor = RoseAccent,
                icon = Icons.Default.CreditCard,
                emptyTitle = "Sin tarjetas de crédito registradas",
                emptySubtitle = "Registra tus tarjetas bancarias con límite, día de corte y compras a MSI para ver tu uso real de línea.",
                onNewAccount = onNewAccount
              )
            } else {
              key("credit") {
                AccountCarouselSection(
                  sectionKey = "credit",
                  title = "Crédito",
                  totalAmountText = FinancialEngine.money(sectionTotalCents / 100.0),
                  accentColor = RoseAccent,
                  accounts = creditAccounts,
                  selectedAccountId = selectedCreditId,
                  onSelectAccountId = { selectedCreditId = it },
                  state = state,
                  movementsRevisionKey = movementsRevisionKey,
                  loadAccountMovements = loadAccountMovements,
                  onEditAccount = onEditAccount,
                  onPayDebt = onPayDebt,
                  onAdjustBalance = onAdjustBalance,
                  onToggleStatus = onToggleStatus,
                  onDeleteAccount = onDeleteAccount,
                  onConfirmObligation = onConfirmObligation
                ) { acc ->
                  CreditCardVisual(
                    account = acc,
                    allObligations = state.obligations,
                    allMovements = state.movements,
                    statementSummary = state.metrics.creditCardStatements[acc.id]
                  )
                }
              }
            }
          }
        }

        // 2. Pestaña: Departamental (DEPARTMENTAL_CREDIT, CREDIT_DEPT)
        2 -> {
          item(key = "tab_departmental") {
            val sectionTotalCents = departmentalAccounts.sumOf {
              FinancialEngine.creditOccupiedCents(it, state.obligations)
            }
            if (departmentalAccounts.isEmpty()) {
              AccountTabEmptyState(
                sectionKey = "departmental",
                title = "Departamental",
                totalAmountText = FinancialEngine.money(0.0),
                accentColor = VioletAccent,
                icon = Icons.Default.Storefront,
                emptyTitle = "Sin créditos departamentales",
                emptySubtitle = "Agrega tarjetas o líneas de tiendas como Liverpool, Coppel o Palacio de Hierro para seguir tus abonos y MSI.",
                onNewAccount = onNewAccount
              )
            } else {
              key("departmental") {
                AccountCarouselSection(
                  sectionKey = "departmental",
                  title = "Departamental",
                  totalAmountText = FinancialEngine.money(sectionTotalCents / 100.0),
                  accentColor = VioletAccent,
                  accounts = departmentalAccounts,
                  selectedAccountId = selectedDeptId,
                  onSelectAccountId = { selectedDeptId = it },
                  state = state,
                  movementsRevisionKey = movementsRevisionKey,
                  loadAccountMovements = loadAccountMovements,
                  onEditAccount = onEditAccount,
                  onPayDebt = onPayDebt,
                  onAdjustBalance = onAdjustBalance,
                  onToggleStatus = onToggleStatus,
                  onDeleteAccount = onDeleteAccount,
                  onConfirmObligation = onConfirmObligation
                ) { acc ->
                  val linkedObs = state.obligations.filter { it.linkedAccountId == acc.id && !it.done }
                  DepartmentalStoreCardVisual(
                    account = acc,
                    activeMsiObligations = linkedObs
                  )
                }
              }
            }
          }
        }

        // 3. Pestaña: Préstamos (LOAN)
        3 -> {
          item(key = "tab_loans") {
            val sectionTotalCents = loanAccounts.sumOf {
              FinancialEngine.creditOccupiedCents(it, state.obligations)
            }
            if (loanAccounts.isEmpty()) {
              AccountTabEmptyState(
                sectionKey = "loans",
                title = "Préstamos",
                totalAmountText = FinancialEngine.money(0.0),
                accentColor = AmberAccent,
                icon = Icons.Default.Payments,
                emptyTitle = "Sin préstamos activos",
                emptySubtitle = "Registra préstamos personales, automotrices o hipotecarios para llevar el control de tu avance de liquidación.",
                onNewAccount = onNewAccount
              )
            } else {
              key("loans") {
                AccountCarouselSection(
                  sectionKey = "loans",
                  title = "Préstamos",
                  totalAmountText = FinancialEngine.money(sectionTotalCents / 100.0),
                  accentColor = AmberAccent,
                  accounts = loanAccounts,
                  selectedAccountId = selectedLoanId,
                  onSelectAccountId = { selectedLoanId = it },
                  state = state,
                  movementsRevisionKey = movementsRevisionKey,
                  loadAccountMovements = loadAccountMovements,
                  onEditAccount = onEditAccount,
                  onPayDebt = onPayDebt,
                  onAdjustBalance = onAdjustBalance,
                  onToggleStatus = onToggleStatus,
                  onDeleteAccount = onDeleteAccount,
                  onConfirmObligation = onConfirmObligation
                ) { acc ->
                  LoanCardVisual(account = acc)
                }
              }
            }
          }
        }

        // 4. Pestaña: Canceladas / Archivadas
        else -> {
          item(key = "tab_cancelled_header") {
            AccountSectionHeader(
              title = "Cuentas canceladas",
              count = m.cancelledAccounts.size,
              totalAmountText = if (m.cancelledAccounts.size == 1) "1 archivada" else "${m.cancelledAccounts.size} archivadas",
              accentColor = cancelledAccent,
              sectionKey = "cancelled"
            )
          }
          if (m.cancelledAccounts.isEmpty()) {
            item(key = "tab_cancelled_empty") {
              FlujoAmoledCard(
                modifier = Modifier.testTag("accounts_empty_cancelled"),
                contentPadding = PaddingValues(24.dp)
              ) {
                Column(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                  Icon(
                    imageVector = Icons.Default.Archive,
                    contentDescription = null,
                    tint = cancelledAccent,
                    modifier = Modifier.size(34.dp)
                  )
                  Text(
                    text = "Sin cuentas canceladas o archivadas",
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                  )
                  Text(
                    text = "Cuando canceles o archives una cuenta aparecerá aquí para que puedas consultarla o reactivarla cuando quieras.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                  )
                }
              }
            }
          } else {
            items(m.cancelledAccounts, key = { it.id }) { acc ->
              AccountCardItem(
                account = acc,
                allObligations = state.obligations,
                allMovements = state.movements,
                precomputedStatement = state.metrics.creditCardStatements[acc.id],
                categories = state.accountCategories.filter { it.accountId == acc.id },
                linkedObligations = state.obligations.filter { it.linkedAccountId == acc.id && !it.done },
                onEdit = { onEditAccount(acc) },
                onPayDebt = { onPayDebt(acc) },
                onAdjustBalance = { onAdjustBalance(acc) },
                onToggleStatus = { onToggleStatus(acc) },
                onDelete = { onDeleteAccount(acc.id) },
                onConfirmObligation = onConfirmObligation
              )
            }
          }
        }
      }

      item { Spacer(modifier = Modifier.height(72.dp)) }
    }
  }
}

private data class AccountTabItem(
  val key: String,
  val label: String,
  val count: Int,
  val accentColor: Color,
  val icon: ImageVector
)

@Composable
private fun AccountTabEmptyState(
  sectionKey: String,
  title: String,
  totalAmountText: String,
  accentColor: Color,
  icon: ImageVector,
  emptyTitle: String,
  emptySubtitle: String,
  onNewAccount: () -> Unit
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("accounts_empty_$sectionKey"),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    AccountSectionHeader(
      title = title,
      count = 0,
      totalAmountText = totalAmountText,
      accentColor = accentColor,
      sectionKey = sectionKey
    )
    FlujoAmoledCard(
      contentPadding = PaddingValues(24.dp),
      borderColor = accentColor.copy(alpha = 0.35f)
    ) {
      Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = accentColor,
          modifier = Modifier.size(36.dp)
        )
        Text(
          text = emptyTitle,
          fontWeight = FontWeight.Bold,
          textAlign = TextAlign.Center
        )
        Text(
          text = emptySubtitle,
          fontSize = 12.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center
        )
        Button(
          onClick = onNewAccount,
          modifier = Modifier.heightIn(min = 48.dp)
        ) {
          Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Agregar cuenta")
        }
      }
    }
  }
}

/**
 * Ronda 5A — Sección completa con Cabecera + Carrusel horizontal (HorizontalPager) +
 * Indicador de puntos + Panel de detalle de la cuenta seleccionada (acciones, MSI/obligaciones,
 * categorías e historial de movimientos por periodo).
 */
@Composable
private fun AccountCarouselSection(
  sectionKey: String,
  title: String,
  totalAmountText: String,
  accentColor: Color,
  accounts: List<AccountEntity>,
  selectedAccountId: String?,
  onSelectAccountId: (String?) -> Unit,
  state: FlujoUiState,
  movementsRevisionKey: Int,
  loadAccountMovements: suspend (String) -> List<MovementEntity>,
  onEditAccount: (AccountEntity) -> Unit,
  onPayDebt: (AccountEntity) -> Unit,
  onAdjustBalance: (AccountEntity) -> Unit,
  onToggleStatus: (AccountEntity) -> Unit,
  onDeleteAccount: (String) -> Unit,
  onConfirmObligation: (ObligationEntity) -> Unit,
  cardContent: @Composable (AccountEntity) -> Unit
) {
  if (accounts.isEmpty()) return

  val resolvedIndex = accounts.indexOfFirst { it.id == selectedAccountId }.takeIf { it >= 0 } ?: 0
  val pagerState = rememberPagerState(
    initialPage = resolvedIndex,
    pageCount = { accounts.size }
  )
  val coroutineScope = rememberCoroutineScope()
  val accountIdsKey = remember(accounts) { accounts.map { it.id } }

  // Si la cuenta seleccionada se eliminó o cambió la lista, seleccionar la primera restante y alinear pager
  LaunchedEffect(accountIdsKey) {
    val existingIdx = accounts.indexOfFirst { it.id == selectedAccountId }
    val targetIdx = if (existingIdx >= 0) existingIdx else 0
    val targetId = accounts.getOrNull(targetIdx)?.id
    if (selectedAccountId != targetId) {
      onSelectAccountId(targetId)
    }
    if (pagerState.currentPage != targetIdx && targetIdx in accounts.indices) {
      pagerState.scrollToPage(targetIdx)
    }
  }

  // Al deslizar el carrusel, actualizar el ID seleccionado persistido con rememberSaveable
  LaunchedEffect(pagerState.currentPage, accountIdsKey) {
    val safePage = pagerState.currentPage.coerceIn(0, accounts.lastIndex)
    val currentId = accounts[safePage].id
    if (selectedAccountId != currentId) {
      onSelectAccountId(currentId)
    }
  }

  val activeIndex = pagerState.currentPage.coerceIn(0, accounts.lastIndex)
  val selectedAccount = accounts[activeIndex]

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("accounts_section_$sectionKey"),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    AccountSectionHeader(
      title = title,
      count = accounts.size,
      totalAmountText = totalAmountText,
      accentColor = accentColor,
      sectionKey = sectionKey
    )

    HorizontalPager(
      state = pagerState,
      pageSpacing = 12.dp,
      contentPadding = PaddingValues(end = if (accounts.size > 1) 18.dp else 0.dp),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("accounts_carousel_$sectionKey")
    ) { page ->
      val acc = accounts[page]
      cardContent(acc)
    }

    CarouselDotIndicators(
      count = accounts.size,
      currentIndex = activeIndex,
      activeColor = accentColor,
      sectionKey = sectionKey,
      onSelectIndex = { idx ->
        coroutineScope.launch {
          pagerState.animateScrollToPage(idx)
        }
      }
    )

    // Panel de detalle debajo del carrusel para la cuenta actualmente seleccionada
    SelectedAccountDetailPanel(
      account = selectedAccount,
      allObligations = state.obligations,
      allMovements = state.movements,
      precomputedStatement = state.metrics.creditCardStatements[selectedAccount.id],
      categories = state.accountCategories.filter { it.accountId == selectedAccount.id },
      linkedObligations = state.obligations.filter { it.linkedAccountId == selectedAccount.id && !it.done },
      movementsRevisionKey = movementsRevisionKey,
      loadAccountMovements = loadAccountMovements,
      onEdit = { onEditAccount(selectedAccount) },
      onPayDebt = { onPayDebt(selectedAccount) },
      onAdjustBalance = { onAdjustBalance(selectedAccount) },
      onToggleStatus = { onToggleStatus(selectedAccount) },
      onDelete = { onDeleteAccount(selectedAccount.id) },
      onConfirmObligation = onConfirmObligation
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedAccountDetailPanel(
  account: AccountEntity,
  allObligations: List<ObligationEntity>,
  allMovements: List<MovementEntity> = emptyList(),
  precomputedStatement: CreditCardStatementSummary? = null,
  categories: List<AccountCategoryEntity>,
  linkedObligations: List<ObligationEntity>,
  movementsRevisionKey: Int,
  loadAccountMovements: suspend (String) -> List<MovementEntity>,
  onEdit: () -> Unit,
  onPayDebt: () -> Unit,
  onAdjustBalance: () -> Unit,
  onToggleStatus: () -> Unit,
  onDelete: () -> Unit,
  onConfirmObligation: (ObligationEntity) -> Unit
) {
  val brandColor = FinancialEngine.parseHexColor(account.color)
  val isCancelled = account.status == "CANCELLED"
  val headerColor = if (isCancelled) Color.Gray else brandColor
  val readableBrandColor = FinancialEngine.readableAccentColor(headerColor, false)
  val resolvedCreditStatement = if (account.type == "CREDIT") {
    precomputedStatement ?: run {
      val accountMovements = remember(account.id, allMovements) {
        allMovements.filter { it.accountId == account.id }
      }
      val accountObligations = remember(account.id, allObligations) {
        allObligations.filter { it.linkedAccountId == account.id }
      }
      remember(account, accountMovements, accountObligations) {
        FinancialEngine.computeCreditCardStatementSummary(
          account = account,
          movements = accountMovements,
          obligations = accountObligations
        )
      }
    }
  } else null

  FlujoAmoledCard(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("selected_account_detail_${account.id}"),
    cornerRadius = 16.dp,
    borderColor = readableBrandColor.copy(alpha = 0.40f),
    contentPadding = PaddingValues(14.dp)
  ) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      // Acciones existentes preservadas (todas con área táctil accesible)
      AccountActionsBar(
        account = account,
        allObligations = allObligations,
        precomputedStatement = resolvedCreditStatement,
        isCancelled = isCancelled,
        onPayDebt = onPayDebt,
        onAdjustBalance = onAdjustBalance,
        onEdit = onEdit,
        onToggleStatus = onToggleStatus,
        onDelete = onDelete
      )

      // Desglose de MSI y obligaciones vinculadas
      if (linkedObligations.isNotEmpty()) {
        LinkedObligationsBreakdownBox(
          account = account,
          allObligations = allObligations,
          allMovements = allMovements,
          precomputedStatement = resolvedCreditStatement,
          linkedObligations = linkedObligations,
          brandColor = brandColor,
          readableBrandColor = readableBrandColor,
          onConfirmObligation = onConfirmObligation
        )
      }

      // Chips de categorías de la cuenta
      if (categories.isNotEmpty()) {
        AccountCategoriesPreviewRow(categories = categories)
      }

      // Historial de movimientos de ESTA cuenta con filtro "Todo" + ‹ mes › + año
      AccountMovementHistorySection(
        account = account,
        movementsRevisionKey = movementsRevisionKey,
        loadAccountMovements = loadAccountMovements
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountActionsBar(
  account: AccountEntity,
  allObligations: List<ObligationEntity> = emptyList(),
  precomputedStatement: CreditCardStatementSummary? = null,
  isCancelled: Boolean,
  onPayDebt: () -> Unit,
  onAdjustBalance: () -> Unit,
  onEdit: () -> Unit,
  onToggleStatus: () -> Unit,
  onDelete: () -> Unit
) {
  val isCreditCard = account.type == "CREDIT"
  val resolvedStatement = if (isCreditCard) {
    precomputedStatement ?: run {
      val accountObligations = remember(account.id, allObligations) {
        allObligations.filter { it.linkedAccountId == account.id }
      }
      remember(account, accountObligations) {
        FinancialEngine.computeCreditCardStatementSummary(
          account = account,
          movements = emptyList(),
          obligations = accountObligations
        )
      }
    }
  } else null
  val totalCreditDebtCents = resolvedStatement?.totalDebtCents ?: account.balanceCents
  val showPayAction = !isCancelled && account.isDebtType && (
    if (isCreditCard) totalCreditDebtCents > 0L else account.balance > 0.0
  )

  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
      modifier = Modifier.weight(1f)
    ) {
      if (showPayAction) {
        Button(
          onClick = onPayDebt,
          colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(if (isCreditCard) "pay_card_button_${account.id}" else "pay_debt_button_${account.id}")
        ) {
          Text(
            text = if (isCreditCard) "Pagar tarjeta" else "Abonar deuda",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
          )
        }
      }
      OutlinedButton(
        onClick = onAdjustBalance,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        modifier = Modifier
          .heightIn(min = 40.dp)
          .testTag("adjust_balance_button_${account.id}")
      ) {
        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(14.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text("Conciliar", fontSize = 11.5.sp)
      }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
      IconButton(
        onClick = onEdit,
        modifier = Modifier.testTag("edit_account_button_${account.id}")
      ) {
        Icon(Icons.Default.Edit, contentDescription = "Editar cuenta", modifier = Modifier.size(19.dp))
      }
      IconButton(
        onClick = onToggleStatus,
        modifier = Modifier.testTag("toggle_status_button_${account.id}")
      ) {
        Icon(
          imageVector = if (isCancelled) Icons.Default.Restore else Icons.Default.Block,
          contentDescription = if (isCancelled) "Reactivar cuenta" else "Cancelar cuenta",
          modifier = Modifier.size(19.dp),
          tint = AmberAccent
        )
      }
      IconButton(
        onClick = onDelete,
        modifier = Modifier.testTag("delete_account_button_${account.id}")
      ) {
        Icon(
          Icons.Default.Delete,
          contentDescription = "Eliminar cuenta",
          modifier = Modifier.size(19.dp),
          tint = RoseAccent
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LinkedObligationsBreakdownBox(
  account: AccountEntity,
  allObligations: List<ObligationEntity>,
  allMovements: List<MovementEntity> = emptyList(),
  precomputedStatement: CreditCardStatementSummary? = null,
  linkedObligations: List<ObligationEntity>,
  brandColor: Color,
  readableBrandColor: Color,
  onConfirmObligation: (ObligationEntity) -> Unit
) {
  val creditStatement = if (account.type == "CREDIT") {
    precomputedStatement ?: run {
      val accountMovements = remember(account.id, allMovements) {
        allMovements.filter { it.accountId == account.id }
      }
      val accountObligations = remember(account.id, allObligations) {
        allObligations.filter { it.linkedAccountId == account.id }
      }
      remember(account, accountMovements, accountObligations) {
        FinancialEngine.computeCreditCardStatementSummary(
          account = account,
          movements = accountMovements,
          obligations = accountObligations
        )
      }
    }
  } else null
  val monthlyCommittedCharges = if (account.type == "CREDIT") {
    0.0
  } else {
    linkedObligations
      .filter { it.type != "INCOME" && !it.isCutoffNotice }
      .sumOf { FinancialEngine.monthlyWeightedAmount(it) }
  }
  val monthlyCommittedIncomes = linkedObligations
    .filter { it.type == "INCOME" && !it.isCutoffNotice }
    .sumOf { FinancialEngine.monthlyWeightedAmount(it) }

  // Ronda 5A / Bloque 3.2: para CREDIT usa la fuente única `creditStatement`
  val totalRemainingMsi = if (account.type == "CREDIT" && creditStatement != null) {
    creditStatement.msiRemainingPrincipal
  } else {
    linkedObligations
      .filter { !it.isCutoffNotice && (it.totalInstallments ?: 0) > 0 }
      .sumOf { ob ->
        if (account.isDebtType && account.balance > 0.0) {
          FinancialEngine.remainingInstallments(
            totalOriginal = account.totalOriginal ?: account.balance,
            currentBalance = account.balance,
            monthlyPayment = ob.amount
          ).remainingBalance
        } else {
          max(0, (ob.totalInstallments ?: 0) - max(0, ob.paidInstallments ?: 0)) * ob.amount
        }
      }
  }

  val periodChargeLabel: String
  val periodChargeAmount: Double
  if (account.type == "CREDIT" && creditStatement != null) {
    if (creditStatement.msiPeriodChargeCents > 0L) {
      periodChargeLabel = "Meses este corte"
      periodChargeAmount = creditStatement.msiPeriodCharge
    } else if (creditStatement.nextCycleMsiChargeCents > 0L) {
      periodChargeLabel = "Meses próx. corte"
      periodChargeAmount = creditStatement.nextCycleMsiCharge
    } else {
      periodChargeLabel = "Meses este corte"
      periodChargeAmount = 0.0
    }
  } else {
    periodChargeLabel = "Pagos mensuales prog."
    periodChargeAmount = monthlyCommittedCharges
  }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    border = BorderStroke(1.dp, readableBrandColor.copy(alpha = 0.45f))
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          text = if (account.isDebtType) "Desglose de MSI y cargos programados (${linkedObligations.size})"
          else "Cargos e ingresos domiciliados (${linkedObligations.size})",
          fontSize = 11.sp,
          fontWeight = FontWeight.Bold,
          color = readableBrandColor
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        if (periodChargeAmount > 0.0) {
          Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(8.dp),
            color = RoseAccent.copy(alpha = 0.12f)
          ) {
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
              Text(periodChargeLabel, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text(
                FinancialEngine.money(periodChargeAmount),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = RoseAccent
              )
            }
          }
        }
        if (totalRemainingMsi > 0.0) {
          Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(8.dp),
            color = AmberAccent.copy(alpha = 0.12f)
          ) {
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
              Text("Saldo MSI restante", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text(
                FinancialEngine.money(totalRemainingMsi),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = AmberAccent
              )
            }
          }
        }
        if (monthlyCommittedIncomes > 0.0) {
          Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(8.dp),
            color = EmeraldAccent.copy(alpha = 0.12f)
          ) {
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
              Text("Ingresos prog.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text(
                FinancialEngine.money(monthlyCommittedIncomes),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = EmeraldAccent
              )
            }
          }
        }
      }

      linkedObligations.forEachIndexed { idx, ob ->
        if (idx > 0) {
          HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        }
        val isPaid = FinancialEngine.isObligationPaidThisPeriod(ob, linkedAccount = account)
        val nextDue = FinancialEngine.nextUnpaidDueDateIso(ob, cardAccount = account)
        val daysLeft = FinancialEngine.daysUntil(nextDue)
        val isCreditMsi = account.type == "CREDIT" && ob.totalInstallments != null
        val isOverdue = !isPaid && !ob.isCutoffNotice && !isCreditMsi && daysLeft < 0
        val totalInst = ob.totalInstallments ?: 0
        val paidInst = max(0, ob.paidInstallments ?: 0)

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(
              modifier = Modifier
                .weight(1f)
                .padding(end = 6.dp)
            ) {
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
              ) {
                Text(ob.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Surface(
                  shape = RoundedCornerShape(4.dp),
                  color = when {
                    ob.isCutoffNotice -> AmberAccent.copy(alpha = 0.16f)
                    isPaid -> EmeraldAccent.copy(alpha = 0.16f)
                    isOverdue -> RoseAccent.copy(alpha = 0.16f)
                    account.type == "CREDIT" && totalInst > 0 -> BluePrimaryDark.copy(alpha = 0.14f)
                    account.type == "CREDIT" -> AmberAccent.copy(alpha = 0.16f)
                    else -> AmberAccent.copy(alpha = 0.16f)
                  }
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                  ) {
                    if (!ob.isCutoffNotice && isPaid) {
                      Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = EmeraldAccent,
                        modifier = Modifier.size(12.dp)
                      )
                    }
                    Text(
                      text = when {
                        ob.isCutoffNotice -> "Informativo"
                        isPaid -> "Cubierto"
                        isOverdue -> "Atrasado"
                        account.type == "CREDIT" && totalInst > 0 -> "MSI informativo"
                        account.type == "CREDIT" -> "Recordatorio"
                        else -> "Pendiente"
                      },
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold,
                      maxLines = 1,
                      softWrap = false,
                      color = when {
                        !ob.isCutoffNotice && isPaid -> EmeraldAccent
                        isOverdue -> RoseAccent
                        account.type == "CREDIT" && totalInst > 0 -> BluePrimaryDark
                        else -> AmberAccent
                      }
                    )
                  }
                }
              }
              val msiInfo = if (!ob.isCutoffNotice && totalInst > 0) {
                val remainingForItem = if (account.type == "CREDIT") {
                  (max(0, totalInst - paidInst).toLong() * max(0L, ob.amountCents)) / 100.0
                } else if (account.isDebtType && account.balance > 0.0) {
                  FinancialEngine.remainingInstallments(
                    totalOriginal = account.totalOriginal ?: (totalInst * ob.amount),
                    currentBalance = account.balance,
                    monthlyPayment = ob.amount
                  ).remainingBalance
                } else {
                  max(0, totalInst - paidInst) * ob.amount
                }
                " • MSI $paidInst/$totalInst (Resta ${FinancialEngine.money0(remainingForItem)})"
              } else ""
              val shortDue = FinancialEngine.formatShortDayMonth(nextDue).ifBlank { nextDue }
              Text(
                text = if (isOverdue) {
                  "${FinancialEngine.frequencyLabel(ob.frequency)} • Vencido el $shortDue ($nextDue)$msiInfo"
                } else {
                  "${FinancialEngine.frequencyLabel(ob.frequency)} • Próx: $nextDue$msiInfo"
                },
                fontSize = 11.sp,
                fontWeight = if (isOverdue) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isOverdue) RoseAccent else MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              if (!ob.isCutoffNotice) {
                Text(
                  text = (if (ob.type == "INCOME") "+" else "-") + FinancialEngine.money(ob.amount),
                  fontSize = 12.sp,
                  fontWeight = FontWeight.Bold,
                  color = if (ob.type == "INCOME") EmeraldAccent else MaterialTheme.colorScheme.onSurface
                )
              }
              // Ronda 6 / 6.2.3: En CREDIT no existe confirmar por obligación. En LOAN / DEPARTMENTAL_CREDIT
              // solo se muestra botón "Confirmar" explícito mientras esté pendiente (!isPaid).
              if (!isPaid && !ob.isCutoffNotice && account.type != "CREDIT") {
                OutlinedButton(
                  onClick = { onConfirmObligation(ob) },
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                  modifier = Modifier
                    .height(34.dp)
                    .testTag("confirm_account_obligation_${ob.id}")
                ) {
                  Text(
                    text = "Confirmar",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = EmeraldAccent,
                    maxLines = 1,
                    softWrap = false
                  )
                }
              }
            }
          }

          if (!ob.isCutoffNotice && totalInst > 0) {
            val msiPct = min(1f, max(0f, paidInst.toFloat() / totalInst.toFloat()))
            FlujoProgressBar(
              progress = msiPct,
              color = brandColor,
              height = 6.dp
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountCategoriesPreviewRow(
  categories: List<AccountCategoryEntity>
) {
  FlowRow(
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp)
  ) {
    categories.take(6).forEach { cat ->
      Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          Icon(
            imageVector = IconMapper.getIcon(cat.icon),
            contentDescription = null,
            modifier = Modifier.size(11.dp),
            tint = if (cat.type == "INCOME") EmeraldAccent else BluePrimaryDark
          )
          Text(cat.name, fontSize = 11.sp)
        }
      }
    }
    if (categories.size > 6) {
      Text("+${categories.size - 6} más", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

/**
 * Conservado para cuentas canceladas/archivadas y compatibilidad con otros usos,
 * ahora alineado a `creditOccupiedCents`, `creditAvailableCents` y desglose "Saldo $X + MSI $Y".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountCardItem(
  account: AccountEntity,
  allObligations: List<ObligationEntity> = emptyList(),
  allMovements: List<MovementEntity> = emptyList(),
  precomputedStatement: CreditCardStatementSummary? = null,
  categories: List<AccountCategoryEntity>,
  linkedObligations: List<ObligationEntity>,
  onEdit: () -> Unit,
  onPayDebt: () -> Unit,
  onAdjustBalance: () -> Unit,
  onToggleStatus: () -> Unit,
  onDelete: () -> Unit,
  onConfirmObligation: (ObligationEntity) -> Unit
) {
  val brandColor = FinancialEngine.parseHexColor(account.color)
  val isCancelled = account.status == "CANCELLED"
  val headerColor = if (isCancelled) Color.Gray else brandColor
  val onHeaderColor = FinancialEngine.contentColorForBackground(headerColor)
  val readableBrandColor = FinancialEngine.readableAccentColor(headerColor, false)
  val cleanBankName = account.bankName.trim()

  val sourceObligations = if (allObligations.isNotEmpty()) allObligations else linkedObligations
  val creditStatement = if (account.type == "CREDIT") {
    precomputedStatement ?: run {
      val accountMovements = remember(account.id, allMovements) {
        allMovements.filter { it.accountId == account.id }
      }
      val accountObligations = remember(account.id, sourceObligations) {
        sourceObligations.filter { it.linkedAccountId == account.id }
      }
      remember(account, accountMovements, accountObligations) {
        FinancialEngine.computeCreditCardStatementSummary(
          account = account,
          movements = accountMovements,
          obligations = accountObligations
        )
      }
    }
  } else null
  val occupiedCents = creditStatement?.totalDebtCents ?: account.balanceCents
  val msiCents = creditStatement?.msiRemainingPrincipalCents ?: 0L
  val displayedAmountPesos = if (account.type == "CREDIT") occupiedCents / 100.0 else account.balance

  FlujoAmoledCard(
    cornerRadius = 18.dp,
    borderColor = readableBrandColor.copy(alpha = 0.55f),
    contentPadding = PaddingValues(0.dp)
  ) {
    Column {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .background(headerColor.copy(alpha = 0.22f))
          .padding(horizontal = 16.dp, vertical = 14.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(
            modifier = Modifier
              .weight(1f)
              .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Box(
              modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(headerColor),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Default.CreditCard,
                contentDescription = null,
                tint = onHeaderColor,
                modifier = Modifier.size(20.dp)
              )
            }
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                Text(
                  text = account.name,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.ExtraBold
                )
                if (cleanBankName.isNotEmpty()) {
                  Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = headerColor
                  ) {
                    Text(
                      text = cleanBankName,
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold,
                      color = onHeaderColor,
                      maxLines = 1,
                      softWrap = false,
                      modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                  }
                }
              }
              Text(
                text = FinancialEngine.accountTypeLabel(account.type) +
                  if (account.isDepartmentalCredit) " • Solo abonos/MSI" else "",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          Column(horizontalAlignment = Alignment.End) {
            Text(
              text = if (account.isDebtType) "Deuda actual" else "Disponible",
              fontSize = 11.sp,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = if (account.isDebtType) {
                if (displayedAmountPesos > 0) RoseAccent.copy(alpha = 0.20f) else EmeraldAccent.copy(alpha = 0.20f)
              } else {
                EmeraldAccent.copy(alpha = 0.22f)
              }
            ) {
              Text(
                text = FinancialEngine.money(displayedAmountPesos),
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (account.isDebtType) {
                  if (displayedAmountPesos > 0) RoseAccent else EmeraldAccent
                } else {
                  EmeraldAccent
                },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
              )
            }
          }
        }
      }

      Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        if (account.type == "CREDIT" && creditStatement != null && creditStatement.creditLimitCents > 0L) {
          val limit = creditStatement.creditLimitCents / 100.0
          val usedPct = creditStatement.displayUtilizationPct
          val avail = creditStatement.availableCredit
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text(
                text = "Uso de línea: ${usedPct.roundToInt()}% • Disponible: ${FinancialEngine.money(avail)}",
                fontSize = 11.sp,
                color = if (usedPct > 30) AmberAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = "Límite: ${FinancialEngine.money0(limit)}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            if (msiCents > 0L) {
              Text(
                text = "Saldo ${FinancialEngine.money(creditStatement.revolvingTotal)} + Meses ${FinancialEngine.money(creditStatement.msiRemainingPrincipal)}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Text(
              text = if (creditStatement.paymentNoInterestCents > 0L) {
                "Pago s/int: ${FinancialEngine.money(creditStatement.paymentNoInterest)} • Próx. corte: ${FinancialEngine.money(creditStatement.nextStatementEstimate)}"
              } else {
                "Corte al corriente ($0.00) • Próx. estado de cuenta: ${FinancialEngine.money(creditStatement.nextStatementEstimate)}"
              },
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlujoProgressBar(
              progress = (usedPct / 100.0).toFloat(),
              color = when {
                usedPct > 60 -> RoseAccent
                usedPct > 30 -> AmberAccent
                else -> EmeraldAccent
              },
              height = 10.dp
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text(
                text = "Día de corte: ${account.cutoffDay ?: "--"} • Pago: ${FinancialEngine.creditDueRuleSummaryLabel(account)}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              if ((account.apr ?: 0.0) > 0.0) {
                Text(
                  text = "CAT ${account.apr}%",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
          }
        }

        if ((account.type == "LOAN" || account.isDepartmentalCredit) && (account.totalOriginal ?: 0.0) > 0.0) {
          val orig = account.totalOriginal ?: 1.0
          val paidAmt = max(0.0, orig - account.balance)
          val paidPct = min(100.0, max(0.0, (paidAmt / orig) * 100.0))
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text(
                text = "Liquidado: ${paidPct.roundToInt()}% (${FinancialEngine.money0(paidAmt)} pagado)",
                fontSize = 11.sp,
                color = EmeraldAccent
              )
              Text(
                text = "Original: ${FinancialEngine.money0(orig)}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            FlujoProgressBar(
              progress = (paidPct / 100.0).toFloat(),
              color = EmeraldAccent,
              height = 10.dp
            )
          }
        }

        if (linkedObligations.isNotEmpty()) {
          LinkedObligationsBreakdownBox(
            account = account,
            allObligations = sourceObligations,
            allMovements = allMovements,
            precomputedStatement = creditStatement,
            linkedObligations = linkedObligations,
            brandColor = brandColor,
            readableBrandColor = readableBrandColor,
            onConfirmObligation = onConfirmObligation
          )
        }

        if (categories.isNotEmpty()) {
          AccountCategoriesPreviewRow(categories = categories)
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

        AccountActionsBar(
          account = account,
          allObligations = sourceObligations,
          precomputedStatement = creditStatement,
          isCancelled = isCancelled,
          onPayDebt = onPayDebt,
          onAdjustBalance = onAdjustBalance,
          onEdit = onEdit,
          onToggleStatus = onToggleStatus,
          onDelete = onDelete
        )
      }
    }
  }
}
