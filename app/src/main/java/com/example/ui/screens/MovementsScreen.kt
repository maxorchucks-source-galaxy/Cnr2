package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.MovementEntity
import com.example.domain.FinancialEngine
import com.example.ui.components.FlujoAccountDropdownSelector
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.components.FlujoOptionDropdownSelector
import com.example.ui.components.IconMapper
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.viewmodel.FlujoUiState

/**
 * Fase 3 (Secciones 5.3.1, 5.3.2 y 5.5):
 * - Paginación SQL con páginas de 50 movimientos (`PAGE_SIZE = 50`) y búsqueda/filtrado en SQLite
 *   mediante `onQueryMovementsSql` (`dao.getMovementsFilteredPaged` + `dao.countMovementsFiltered`).
 * - Conserva todos los filtros al rotar la pantalla mediante `rememberSaveable`.
 * - Muestra estado de carga (`CircularProgressIndicator`) mientras `state.isDbLoading` sea `true`.
 */
@Composable
fun MovementsScreen(
  state: FlujoUiState,
  onNewMovement: () -> Unit,
  onEditMovement: (MovementEntity) -> Unit,
  onDeleteMovement: (String) -> Unit,
  onExportCsv: () -> Unit,
  onShareCsv: () -> Unit = {},
  onQueryMovementsSql: (suspend (
    searchQuery: String,
    typeFilter: String,
    accountFilter: String,
    categoryFilter: String,
    limit: Int,
    offset: Int
  ) -> Pair<List<MovementEntity>, Int>)? = null,
  onAccountFilterChanged: (String) -> Unit = {}
) {
  val pageSize = 50
  var searchQuery by rememberSaveable { mutableStateOf("") }
  var typeFilter by rememberSaveable { mutableStateOf("ALL") }
  var accountFilter by rememberSaveable { mutableStateOf("ALL") }
  var categoryFilter by rememberSaveable { mutableStateOf("ALL") }
  var currentLimit by rememberSaveable { mutableIntStateOf(pageSize) }

  LaunchedEffect(accountFilter) {
    onAccountFilterChanged(accountFilter)
  }

  val accMap = remember(state.accounts) { state.accounts.associateBy { it.id } }

  val availableCategories = remember(state.movements, state.accountCategories, accountFilter) {
    val fromAcc = if (accountFilter == "ALL") {
      state.accountCategories.map { it.name }
    } else {
      state.accountCategories.filter { it.accountId == accountFilter }.map { it.name }
    }
    val fromMovs = state.movements.map { it.category.trim().ifBlank { "Sin categoría" } }
    (fromAcc + fromMovs + listOf("Sin categoría")).distinct()
  }

  // Fallback en memoria paginado a `currentLimit` y sincronizado con consulta SQL paginada
  val fallbackFilteredAll = remember(state.movements, searchQuery, typeFilter, accountFilter, categoryFilter) {
    state.movements.filter { mov ->
      val normalizedCat = mov.category.trim().ifBlank { "Sin categoría" }
      val matchesSearch = searchQuery.isBlank() ||
        mov.title.contains(searchQuery, ignoreCase = true) ||
        normalizedCat.contains(searchQuery, ignoreCase = true)
      val matchesType = typeFilter == "ALL" || mov.type == typeFilter
      val matchesAcc = accountFilter == "ALL" || mov.accountId == accountFilter || mov.toAccountId == accountFilter
      val matchesCat = categoryFilter == "ALL" || normalizedCat.equals(categoryFilter, ignoreCase = true)
      matchesSearch && matchesType && matchesAcc && matchesCat
    }
  }

  var sqlPagedItems by remember { mutableStateOf<List<MovementEntity>?>(null) }
  var sqlTotalCount by remember { mutableIntStateOf(0) }

  LaunchedEffect(state.movements, searchQuery, typeFilter, accountFilter, categoryFilter, currentLimit, onQueryMovementsSql) {
    if (onQueryMovementsSql != null) {
      val (items, total) = onQueryMovementsSql(
        searchQuery,
        typeFilter,
        accountFilter,
        categoryFilter,
        currentLimit,
        0
      )
      sqlPagedItems = items
      sqlTotalCount = total
    } else {
      sqlPagedItems = null
    }
  }

  val displayedMovements = sqlPagedItems ?: fallbackFilteredAll.take(currentLimit)
  val totalMatchingCount = if (sqlPagedItems != null) sqlTotalCount else fallbackFilteredAll.size

  if (state.isDbLoading) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .testTag("movements_db_loading"),
      contentAlignment = Alignment.Center
    ) {
      CircularProgressIndicator()
    }
    return
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.movements_history_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
          )
          Text(
            text = stringResource(R.string.movements_showing_count, displayedMovements.size, totalMatchingCount),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          OutlinedButton(
            onClick = onExportCsv,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
          ) {
            Icon(Icons.Default.FileDownload, contentDescription = "Exportar CSV", modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("CSV", fontSize = 12.sp)
          }
          OutlinedButton(
            onClick = onShareCsv,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.testTag("share_csv_movements_btn")
          ) {
            Icon(Icons.Default.Share, contentDescription = "Compartir CSV", modifier = Modifier.size(16.dp))
          }
          Button(
            onClick = onNewMovement,
            modifier = Modifier.testTag("add_movement_screen_btn")
          ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Nuevo", fontSize = 12.sp)
          }
        }
      }
    }

    // Search + Encased Compact Dropdown Filters
    item {
      FlujoAmoledCard(
        contentPadding = PaddingValues(14.dp)
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = searchQuery,
            onValueChange = {
              searchQuery = it
              currentLimit = pageSize
            },
            label = { Text("Buscar por concepto o categoría…") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            modifier = Modifier
              .fillMaxWidth()
              .testTag("movements_search_input"),
            singleLine = true
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            FlujoAccountDropdownSelector(
              label = "Filtrar por cuenta",
              accounts = state.accounts,
              selectedAccountId = accountFilter,
              onSelectAccount = {
                accountFilter = it
                currentLimit = pageSize
              },
              includeAllOption = true,
              allOptionLabel = "Todas las cuentas",
              modifier = Modifier.weight(1.2f)
            )

            FlujoOptionDropdownSelector(
              label = "Tipo de movimiento",
              options = listOf(
                "ALL" to "Todos",
                "EXPENSE" to "Gastos",
                "INCOME" to "Ingresos",
                "CREDIT_PAYMENT" to "Abonos deuda",
                "TRANSFER" to "Transferencias",
                "SAVING" to "Ahorro",
                "ADJUST" to "Ajustes"
              ),
              selectedKey = typeFilter,
              onSelectOption = {
                typeFilter = it
                currentLimit = pageSize
              },
              modifier = Modifier.weight(0.95f)
            )
          }

          FlujoOptionDropdownSelector(
            label = "Categoría vinculada",
            options = listOf("ALL" to "Todas las categorías (${availableCategories.size})") +
              availableCategories.map { it to it },
            selectedKey = categoryFilter,
            onSelectOption = {
              categoryFilter = it
              currentLimit = pageSize
            },
            modifier = Modifier.fillMaxWidth()
          )
        }
      }
    }

    if (displayedMovements.isEmpty()) {
      item {
        FlujoAmoledCard(
          contentPadding = PaddingValues(24.dp)
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Text("No se encontraron movimientos", fontWeight = FontWeight.Bold)
            Text(
              "Registra un ingreso, gasto o transferencia con el botón '+ Movimiento'.",
              fontSize = 12.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }
    }

    items(displayedMovements, key = { it.id }) { mov ->
      val isPositive = mov.type == "INCOME" || (mov.type == "ADJUST" && mov.amount >= 0)
      val isTransfer = mov.type in listOf("TRANSFER", "CREDIT_PAYMENT", "SAVING")
      val fromAcc = accMap[mov.accountId]?.name ?: "Cuenta"
      val toAcc = mov.toAccountId?.let { accMap[it]?.name }
      val catDisplay = mov.category.trim().ifBlank { "Sin categoría" }
      val customCatIconName = state.accountCategories.firstOrNull {
        it.name == catDisplay && (it.accountId == mov.accountId || it.accountId == mov.toAccountId)
      }?.icon ?: state.accountCategories.firstOrNull { it.name == catDisplay }?.icon
      val catIconVec = customCatIconName?.let { IconMapper.getIcon(it) }
        ?: IconMapper.getCategoryDefaultIcon(catDisplay)

      FlujoAmoledCard(
        modifier = Modifier
          .fillMaxWidth()
          .clickable { onEditMovement(mov) }
          .testTag("movement_item_${mov.id}"),
        contentPadding = PaddingValues(14.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
          ) {
            Row(
              verticalAlignment = Alignment.Top,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              modifier = Modifier.weight(1f)
            ) {
              val badgeColor = when {
                isPositive -> EmeraldAccent
                isTransfer -> BluePrimaryDark
                else -> RoseAccent
              }
              Box(
                modifier = Modifier
                  .size(40.dp)
                  .clip(CircleShape)
                  .background(badgeColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
              ) {
                Icon(
                  imageVector = when {
                    isPositive -> Icons.Default.ArrowDownward
                    isTransfer -> Icons.Default.SwapHoriz
                    else -> Icons.Default.ArrowUpward
                  },
                  contentDescription = IconMapper.movementTypeContentDescription(mov.type),
                  tint = badgeColor,
                  modifier = Modifier.size(20.dp)
                )
              }
              Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
              ) {
                Text(
                  text = mov.title,
                  fontWeight = FontWeight.Bold,
                  fontSize = 14.sp,
                  lineHeight = 19.sp
                )
                val accRoute = if (toAcc != null) "$fromAcc → $toAcc" else fromAcc
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                  Icon(
                    imageVector = catIconVec,
                    contentDescription = IconMapper.categoryContentDescription(catDisplay),
                    tint = badgeColor,
                    modifier = Modifier.size(14.dp)
                  )
                  Text(
                    text = "$catDisplay • $accRoute",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                Text(
                  text = "${com.example.domain.MovementTimeFormatter.formatDateAndTime(mov.date, mov.time)} • ${FinancialEngine.movementTypeLabel(mov.type)}",
                  fontSize = 12.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(
              horizontalAlignment = Alignment.End,
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isPositive) EmeraldAccent.copy(alpha = 0.22f) else RoseAccent.copy(alpha = 0.14f)
              ) {
                Text(
                  text = (if (isPositive) "+" else "-") + FinancialEngine.money(kotlin.math.abs(mov.amount)),
                  fontWeight = FontWeight.ExtraBold,
                  fontSize = 13.sp,
                  color = if (isPositive) EmeraldAccent else MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
              }
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                IconButton(
                  onClick = { onEditMovement(mov) },
                  modifier = Modifier.size(48.dp).testTag("edit_movement_${mov.id}")
                ) {
                  Icon(
                    Icons.Default.Edit,
                    contentDescription = "Editar movimiento ${mov.title}",
                    tint = BluePrimaryDark,
                    modifier = Modifier.size(18.dp)
                  )
                }
                IconButton(
                  onClick = { onDeleteMovement(mov.id) },
                  modifier = Modifier.size(48.dp).testTag("delete_movement_${mov.id}")
                ) {
                  Icon(
                    Icons.Default.Delete,
                    contentDescription = "Eliminar movimiento ${mov.title}",
                    tint = RoseAccent,
                    modifier = Modifier.size(18.dp)
                  )
                }
              }
            }
          }
        }
      }
    }

    if (displayedMovements.size < totalMatchingCount) {
      item {
        OutlinedButton(
          onClick = { currentLimit += pageSize },
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("load_more_movements_btn")
        ) {
          Text(
            text = "Cargar 50 movimientos más (${displayedMovements.size} / $totalMatchingCount)",
            fontWeight = FontWeight.Bold
          )
        }
      }
    }

    item { Spacer(modifier = Modifier.height(72.dp)) }
  }
}
