package com.kannu.paymentsoundbox.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kannu.paymentsoundbox.R
import com.kannu.paymentsoundbox.domain.formatter.AmountFormatter
import com.kannu.paymentsoundbox.domain.model.PaymentRecord
import com.kannu.paymentsoundbox.ui.SoundboxUiState
import com.kannu.paymentsoundbox.ui.components.ClearHistoryConfirmDialog
import com.kannu.paymentsoundbox.ui.components.WhiteCard
import com.kannu.paymentsoundbox.ui.theme.EmeraldContainer
import com.kannu.paymentsoundbox.ui.theme.EmeraldOnContainer
import com.kannu.paymentsoundbox.ui.theme.EmeraldPrimary
import com.kannu.paymentsoundbox.ui.theme.EmeraldPrimaryDeep
import com.kannu.paymentsoundbox.ui.theme.PureWhite
import com.kannu.paymentsoundbox.ui.theme.SurfaceBorder
import com.kannu.paymentsoundbox.ui.theme.SurfaceMuted
import com.kannu.paymentsoundbox.ui.theme.TextSecondary
import com.kannu.paymentsoundbox.ui.theme.TextTertiary
import java.math.BigDecimal

private val AMOUNT_INPUT_REGEX = Regex("""^\d{0,7}(?:\.\d{0,2})?$""")
private val AMOUNT_VALID_REGEX = Regex("""^\d+(?:\.\d{1,2})?$""")
private const val MAX_MANUAL_AMOUNT_PAISE = 999_999_999L
private const val MAX_PAYER_NAME_LENGTH = 60

@Composable
fun HistoryScreen(
    state: SoundboxUiState,
    onReplayPayment: (PaymentRecord) -> Unit,
    onAddManualPayment: (amountPaise: Long, payerName: String?, announceNow: Boolean) -> Unit,
    onDeletePayment: (Long) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showClearDialog by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var paymentPendingDelete by remember { mutableStateOf<PaymentRecord?>(null) }

    val grouped = remember(state.payments) {
        state.payments.groupBy { payment ->
            AmountFormatter.formatDateGroupLabel(payment.timestamp)
        }
    }

    if (showClearDialog) {
        ClearHistoryConfirmDialog(
            onConfirm = {
                onClearHistory()
                showClearDialog = false
            },
            onDismiss = { showClearDialog = false },
        )
    }

    if (showAddDialog) {
        AddManualPaymentDialog(
            onSave = { amountPaise, payerName, announceNow ->
                onAddManualPayment(amountPaise, payerName, announceNow)
                showAddDialog = false
            },
            onDismiss = { showAddDialog = false },
        )
    }

    val pendingDelete = paymentPendingDelete
    if (pendingDelete != null) {
        DeletePaymentConfirmDialog(
            payment = pendingDelete,
            onConfirm = {
                onDeletePayment(pendingDelete.id)
                paymentPendingDelete = null
            },
            onDismiss = { paymentPendingDelete = null },
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.history_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { showAddDialog = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = EmeraldContainer,
                                contentColor = EmeraldOnContainer,
                            ),
                            modifier = Modifier
                                .height(36.dp)
                                .testTag("history_add_manual_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Add",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                            )
                        }

                        if (state.payments.isNotEmpty()) {
                            IconButton(
                                onClick = { showClearDialog = true },
                                modifier = Modifier.testTag("history_clear_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = stringResource(R.string.cd_clear_history),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            item {
                HistorySummaryCard(
                    todayTotalPaise = state.stats.todayTotalPaise,
                    todayCount = state.stats.todayCount,
                    totalCount = state.stats.totalStoredCount,
                )
            }

            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SurfaceMuted.copy(alpha = 0.75f),
                    border = BorderStroke(1.dp, SurfaceBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = EmeraldPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.history_privacy_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            }

            if (state.payments.isEmpty()) {
                item {
                    EmptyHistoryCard()
                }
            } else {
                grouped.forEach { (dateLabel, itemsForDay) ->
                    item(key = "header_$dateLabel") {
                        val dayTotalPaise = itemsForDay.sumOf { it.amountPaise }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = dateLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = TextSecondary,
                            )
                            Text(
                                text = AmountFormatter.formatRupees(dayTotalPaise),
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldPrimary,
                            )
                        }
                    }

                    items(
                        items = itemsForDay,
                        key = { it.id },
                    ) { payment ->
                        PaymentHistoryRowCard(
                            payment = payment,
                            onReplay = { onReplayPayment(payment) },
                            onDeleteClick = { paymentPendingDelete = payment },
                        )
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun AddManualPaymentDialog(
    onSave: (amountPaise: Long, payerName: String?, announceNow: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var amountInput by remember { mutableStateOf("") }
    var payerInput by remember { mutableStateOf("") }
    var announceNow by remember { mutableStateOf(false) }
    var amountError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PureWhite,
        title = {
            Text(
                text = "Add Manual Payment",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { input ->
                        if (AMOUNT_INPUT_REGEX.matches(input)) {
                            amountInput = input
                            amountError = null
                        }
                    },
                    label = { Text("Amount (₹)") },
                    prefix = { Text("₹ ") },
                    placeholder = { Text("e.g. 50 or 125.50") },
                    singleLine = true,
                    isError = amountError != null,
                    supportingText = amountError?.let { errorMsg ->
                        { Text(text = errorMsg) }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_amount_input"),
                )

                OutlinedTextField(
                    value = payerInput,
                    onValueChange = { input ->
                        if (input.length <= MAX_PAYER_NAME_LENGTH) {
                            payerInput = input
                        }
                    },
                    label = { Text("Payer name / note (optional)") },
                    placeholder = { Text("e.g. Cash, Ramesh") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_payer_input"),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .toggleable(
                            value = announceNow,
                            role = Role.Checkbox,
                            onValueChange = { announceNow = it },
                        )
                        .padding(vertical = 4.dp)
                        .testTag("manual_announce_checkbox"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(
                        checked = announceNow,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = EmeraldPrimary,
                            checkmarkColor = PureWhite,
                        ),
                    )
                    Text(
                        text = "Announce this payment now",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val paise = parseRupeesToPaise(amountInput)
                    if (paise == null) {
                        amountError = "Enter a valid amount greater than ₹0"
                    } else {
                        val cleanPayer = payerInput.trim().takeIf { it.isNotEmpty() }
                        onSave(paise, cleanPayer, announceNow)
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldPrimary,
                    contentColor = PureWhite,
                ),
                modifier = Modifier.testTag("manual_save_button"),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun DeletePaymentConfirmDialog(
    payment: PaymentRecord,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val label = payment.payerName?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.label_payment_received)
    val amountText = AmountFormatter.formatRupees(payment.amountPaise)
    val dateText = AmountFormatter.formatDateGroupLabel(payment.timestamp)
    val timeText = AmountFormatter.formatTime(payment.timestamp)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PureWhite,
        title = {
            Text(
                text = "Delete entry?",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Text(
                text = "$amountText from $label ($dateText, $timeText) will be removed from this device.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

private fun parseRupeesToPaise(raw: String): Long? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val normalized = if (trimmed.startsWith(".")) "0$trimmed" else trimmed
    if (!AMOUNT_VALID_REGEX.matches(normalized)) return null
    return try {
        val paise = BigDecimal(normalized)
            .movePointRight(2)
            .longValueExact()
        if (paise in 1L..MAX_MANUAL_AMOUNT_PAISE) paise else null
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun HistorySummaryCard(
    todayTotalPaise: Long,
    todayCount: Int,
    totalCount: Int,
) {
    WhiteCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1.3f)) {
                Text(
                    text = stringResource(R.string.history_today_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = AmountFormatter.formatRupees(todayTotalPaise),
                    style = MaterialTheme.typography.displaySmall,
                    color = EmeraldPrimaryDeep,
                )
                Text(
                    text = "$todayCount payment${if (todayCount == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                )
            }
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(52.dp)
                    .background(SurfaceBorder),
            )
            Column(
                modifier = Modifier
                    .weight(0.9f)
                    .padding(start = 16.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                Text(
                    text = stringResource(R.string.history_total_records),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = totalCount.toString(),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "on device",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                )
            }
        }
    }
}

@Composable
private fun PaymentHistoryRowCard(
    payment: PaymentRecord,
    onReplay: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val displayTitle = payment.payerName?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.label_payment_received)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = PureWhite,
        border = BorderStroke(1.dp, SurfaceBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(EmeraldContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = null,
                    tint = EmeraldPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = AmountFormatter.formatTime(payment.timestamp),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = AmountFormatter.formatRupees(payment.amountPaise, showPlus = true),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = EmeraldPrimaryDeep,
                maxLines = 1,
                softWrap = false,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onReplay,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("replay_history_${payment.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay,
                        contentDescription = "Replay announcement",
                        tint = EmeraldPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("delete_history_${payment.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete entry",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyHistoryCard() {
    WhiteCard(
        modifier = Modifier.padding(top = 8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp, horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(CircleShape)
                    .background(EmeraldContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.History,
                    contentDescription = null,
                    tint = EmeraldPrimary,
                    modifier = Modifier.size(28.dp),
                )
            }
            Text(
                text = stringResource(R.string.history_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.history_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}
