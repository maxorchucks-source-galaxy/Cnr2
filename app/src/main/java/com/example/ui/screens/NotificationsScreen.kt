package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AccountEntity
import com.example.data.local.NotificationLogEntity
import com.example.data.local.ObligationEntity
import com.example.domain.FinancialEngine
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SPANISH_MX_LOCALE = Locale("es", "MX")

@Immutable
data class GroupedNotifications(
  val activas: List<NotificationLogEntity>,
  val pasadas: List<NotificationLogEntity>,
  val perdidas: List<NotificationLogEntity>
)

@Immutable
data class NotificationDayGroup(
  val header: String,
  val items: List<NotificationLogEntity>
)

fun notificationTimestampEpochMs(log: NotificationLogEntity): Long {
  return log.sentAt ?: log.scheduledAt ?: log.createdAt
}

fun sortNotificationsDescending(logs: List<NotificationLogEntity>): List<NotificationLogEntity> {
  return logs.sortedWith(
    compareByDescending<NotificationLogEntity> { notificationTimestampEpochMs(it) }
      .thenByDescending { it.createdAt }
      .thenByDescending { it.id }
  )
}

fun isNotificationUnread(log: NotificationLogEntity): Boolean {
  return log.status == "SENT" || log.status == "MISSED"
}

fun formatNotificationDayHeader(
  epochMs: Long,
  nowMs: Long = System.currentTimeMillis(),
  zoneId: ZoneId = ZoneId.systemDefault()
): String {
  val itemDate = Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate()
  val todayDate = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
  return when (itemDate) {
    todayDate -> "Hoy"
    todayDate.minusDays(1) -> "Ayer"
    else -> {
      val pattern = if (itemDate.year == todayDate.year) "d 'de' MMMM" else "d 'de' MMMM 'de' yyyy"
      itemDate.format(DateTimeFormatter.ofPattern(pattern, SPANISH_MX_LOCALE))
    }
  }
}

fun formatRelativeNotificationTime(
  epochMs: Long,
  nowMs: Long = System.currentTimeMillis(),
  zoneId: ZoneId = ZoneId.systemDefault()
): String {
  val diffMs = nowMs - epochMs
  val itemZoned = Instant.ofEpochMilli(epochMs).atZone(zoneId)
  val itemDate = itemZoned.toLocalDate()
  val todayDate = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()

  return when {
    diffMs in 0L..59_999L -> "ahora"
    diffMs in 60_000L..3_599_999L -> "hace ${diffMs / 60_000L} min"
    itemDate == todayDate && diffMs >= 3_600_000L -> "hace ${diffMs / 3_600_000L} h"
    itemDate == todayDate && diffMs < 0L -> itemZoned.format(DateTimeFormatter.ofPattern("HH:mm", SPANISH_MX_LOCALE))
    itemDate == todayDate.minusDays(1) -> "ayer"
    else -> itemDate.format(DateTimeFormatter.ofPattern("d MMM", SPANISH_MX_LOCALE)).replace(".", "").trim()
  }
}

fun groupNotificationsByDay(
  logs: List<NotificationLogEntity>,
  nowMs: Long = System.currentTimeMillis(),
  zoneId: ZoneId = ZoneId.systemDefault()
): List<NotificationDayGroup> {
  val sorted = sortNotificationsDescending(logs)
  if (sorted.isEmpty()) return emptyList()

  val groupedMap = linkedMapOf<LocalDate, MutableList<NotificationLogEntity>>()
  sorted.forEach { log ->
    val day = Instant.ofEpochMilli(notificationTimestampEpochMs(log)).atZone(zoneId).toLocalDate()
    groupedMap.getOrPut(day) { mutableListOf() }.add(log)
  }

  return groupedMap.values.map { dayLogs ->
    val representativeEpoch = notificationTimestampEpochMs(dayLogs.first())
    NotificationDayGroup(
      header = formatNotificationDayHeader(representativeEpoch, nowMs = nowMs, zoneId = zoneId),
      items = dayLogs
    )
  }
}

fun groupNotificationLogs(logs: List<NotificationLogEntity>): GroupedNotifications {
  val sorted = sortNotificationsDescending(logs)
  val activas = sorted.filter { it.status == "SCHEDULED" || it.status == "SENT" }
  val pasadas = sorted.filter { it.status == "READ" }
  val perdidas = sorted.filter { it.status == "DISMISSED" || it.status == "MISSED" }
  return GroupedNotifications(
    activas = activas,
    pasadas = pasadas,
    perdidas = perdidas
  )
}

@Composable
fun NotificationsScreen(
  notificationLogs: List<NotificationLogEntity>,
  obligations: List<ObligationEntity>,
  onConfirmObligation: (ObligationEntity) -> Unit,
  onMarkRead: (String) -> Unit,
  onMarkAllRead: () -> Unit,
  onOpenObligations: () -> Unit = {},
  accounts: List<AccountEntity> = emptyList(),
  onPayDebtAccount: (AccountEntity) -> Unit = {}
) {
  val nowMs = remember(notificationLogs) { System.currentTimeMillis() }
  val dayGroups = remember(notificationLogs, nowMs) {
    groupNotificationsByDay(notificationLogs, nowMs = nowMs)
  }
  val obligationsById = remember(obligations) { obligations.associateBy { it.id } }
  val accountsById = remember(accounts) { accounts.associateBy { it.id } }
  val unreadCount = remember(notificationLogs) { notificationLogs.count { isNotificationUnread(it) } }
  val hasUnread = unreadCount > 0
  var selectedLog by remember { mutableStateOf<NotificationLogEntity?>(null) }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
    contentPadding = PaddingValues(top = 12.dp, bottom = 84.dp)
  ) {
    // Encabezado superior + acción "Marcar todas como leídas"
    item {
      FlujoAmoledCard(
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(14.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Notificaciones",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold
              )
              Text(
                text = when {
                  notificationLogs.isEmpty() -> "Sin avisos registrados"
                  hasUnread -> "$unreadCount sin leer • ${notificationLogs.size} en total"
                  else -> "Todas leídas • ${notificationLogs.size} en total"
                },
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            if (notificationLogs.isNotEmpty()) {
              TextButton(
                onClick = onMarkAllRead,
                enabled = hasUnread,
                modifier = Modifier
                  .height(48.dp)
                  .testTag("notif_mark_all_read_btn")
              ) {
                Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                  text = "Marcar todas como leídas",
                  fontSize = 11.5.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }
          }

          if (notificationLogs.isEmpty()) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                Text(
                  text = "Sin notificaciones registradas todavía",
                  fontWeight = FontWeight.Bold,
                  fontSize = 13.sp
                )
                Text(
                  text = "Cuando programes pagos, ingresos o cortes de tarjeta, aparecerán aquí ordenadas de la más reciente a la más antigua.",
                  fontSize = 12.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                  onClick = onOpenObligations,
                  modifier = Modifier.height(48.dp)
                ) {
                  Text("Ir a Pagos Programados", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
              }
            }
          }
        }
      }
    }

    dayGroups.forEach { group ->
      item(key = "day_header_${group.header}") {
        DaySectionHeader(
          title = group.header,
          count = group.items.size
        )
      }

      items(group.items, key = { it.id }) { log ->
        val relativeTime = remember(log, nowMs) {
          formatRelativeNotificationTime(notificationTimestampEpochMs(log), nowMs = nowMs)
        }
        CompactNotificationRow(
          log = log,
          relativeTime = relativeTime,
          onClick = {
            if (isNotificationUnread(log) || log.status == "SCHEDULED") {
              onMarkRead(log.id)
            }
            selectedLog = log
          }
        )
      }
    }
  }

  val activeLog = selectedLog
  if (activeLog != null) {
    val linkedOb = activeLog.obligationId?.let { obligationsById[it] }
    val linkedAcc = linkedOb?.linkedAccountId?.let { accountsById[it] }
    NotificationDetailDialog(
      log = activeLog,
      linkedObligation = linkedOb,
      linkedAccount = linkedAcc,
      onDismiss = { selectedLog = null },
      onConfirmObligation = { ob ->
        selectedLog = null
        onConfirmObligation(ob)
      },
      onPayDebtAccount = { acc ->
        selectedLog = null
        onPayDebtAccount(acc)
      }
    )
  }
}

@Composable
private fun DaySectionHeader(
  title: String,
  count: Int
) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(top = 6.dp, bottom = 2.dp)
      .testTag("notif_day_header_$title"),
    verticalArrangement = Arrangement.spacedBy(4.dp)
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Text(
        text = title,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.primary
      )
      Text(
        text = if (count == 1) "1 aviso" else "$count avisos",
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
  }
}

@Composable
private fun CompactNotificationRow(
  log: NotificationLogEntity,
  relativeTime: String,
  onClick: () -> Unit
) {
  val unread = isNotificationUnread(log)
  val dotColor = when {
    log.status == "MISSED" -> AmberAccent
    unread -> MaterialTheme.colorScheme.primary
    else -> Color.Transparent
  }

  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(14.dp))
      .clickable(onClick = onClick)
      .testTag("notif_item_${log.id}"),
    shape = RoundedCornerShape(14.dp),
    color = if (unread) {
      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
    } else {
      MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    },
    border = BorderStroke(
      width = if (unread) 1.dp else 0.75.dp,
      color = if (unread) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
      } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
      }
    )
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 11.dp),
      verticalAlignment = Alignment.Top,
      horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Box(
        modifier = Modifier
          .padding(top = 6.dp)
          .size(8.dp)
          .clip(CircleShape)
          .background(dotColor)
      )

      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(3.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text(
            text = log.title,
            fontSize = 13.5.sp,
            fontWeight = if (unread) FontWeight.ExtraBold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
              .weight(1f)
              .padding(end = 8.dp)
          )
          Text(
            text = relativeTime,
            fontSize = 11.sp,
            fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
            color = if (unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.testTag("notif_time_${log.id}")
          )
        }

        Text(
          text = log.body,
          fontSize = 12.sp,
          lineHeight = 16.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis
        )
      }
    }
  }
}

@Composable
private fun NotificationDetailDialog(
  log: NotificationLogEntity,
  linkedObligation: ObligationEntity?,
  linkedAccount: AccountEntity?,
  onDismiss: () -> Unit,
  onConfirmObligation: (ObligationEntity) -> Unit,
  onPayDebtAccount: (AccountEntity) -> Unit
) {
  val isCutoff = log.kind == "CUTOFF" || linkedObligation?.isCutoffNotice == true
  val isPendingPayment = !isCutoff &&
    linkedObligation != null &&
    !linkedObligation.done &&
    !FinancialEngine.isObligationPaidThisPeriod(linkedObligation, linkedAccount = linkedAccount)

  val timestampText = remember(log) {
    val epoch = notificationTimestampEpochMs(log)
    val zoned = Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault())
    val fmt = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", SPANISH_MX_LOCALE)
    val prefix = if (log.status == "SCHEDULED" && log.sentAt == null) "Programada: " else "Aviso: "
    prefix + zoned.format(fmt)
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = log.title,
          fontWeight = FontWeight.ExtraBold,
          fontSize = 16.sp
        )
        Text(
          text = timestampText,
          fontSize = 11.5.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (isCutoff) {
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = AmberAccent.copy(alpha = 0.16f),
            border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.55f))
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Icon(
                imageVector = Icons.Default.ContentCut,
                contentDescription = null,
                tint = AmberAccent,
                modifier = Modifier.size(13.dp)
              )
              Text(
                text = "Aviso de corte",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = AmberAccent
              )
            }
          }
        }
        Text(
          text = log.body,
          fontSize = 13.5.sp,
          lineHeight = 19.sp,
          color = MaterialTheme.colorScheme.onSurface
        )
      }
    },
    confirmButton = {
      if (isPendingPayment && linkedObligation != null) {
        if (linkedAccount?.type == "CREDIT") {
          Button(
            onClick = { onPayDebtAccount(linkedAccount) },
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
            modifier = Modifier
              .height(48.dp)
              .testTag("notif_pay_card_${linkedObligation.id}")
          ) {
            Icon(Icons.Default.CreditCard, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Pagar tarjeta", fontWeight = FontWeight.Bold)
          }
        } else {
          Button(
            onClick = { onConfirmObligation(linkedObligation) },
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
            modifier = Modifier
              .height(48.dp)
              .testTag("notif_confirm_obligation_${linkedObligation.id}")
          ) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Confirmar pago", fontWeight = FontWeight.Bold)
          }
        }
      } else {
        TextButton(
          onClick = onDismiss,
          modifier = Modifier.testTag("notif_detail_close_btn")
        ) {
          Text("Cerrar", fontWeight = FontWeight.Bold)
        }
      }
    },
    dismissButton = if (isPendingPayment && linkedObligation != null) {
      {
        TextButton(
          onClick = onDismiss,
          modifier = Modifier.testTag("notif_detail_close_btn")
        ) {
          Text("Cerrar")
        }
      }
    } else null
  )
}
