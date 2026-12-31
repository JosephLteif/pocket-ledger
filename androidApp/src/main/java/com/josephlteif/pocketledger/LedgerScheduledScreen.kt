package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.LedgerCategories
import com.josephlteif.pocketledger.shared.RecurrenceFrequency
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

private val ScheduleDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

internal fun LedgerScheduleEntity.nextRunInstant(): java.time.Instant =
    LocalDate.of(nextYear, nextMonth, nextDay).atTime(minuteOfDay / 60, minuteOfDay % 60)
        .atZone(java.time.ZoneId.systemDefault()).toInstant()

internal fun backfillScheduleTimes(db: androidx.sqlite.db.SupportSQLiteDatabase) {
    val json = db.query("SELECT json FROM LedgerArchiveEntity LIMIT 1").use {
        if (!it.moveToFirst()) return
        it.getString(0)
    }
    val rows = runCatching { org.json.JSONObject(json).optJSONArray("scheduledTransactions") }.getOrNull() ?: return
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val date = try {
            java.time.Instant.parse(row.optString("nextRunDate")).atZone(java.time.ZoneId.systemDefault())
        } catch (_: java.time.DateTimeException) { continue }
        val timing = if (row.isNull("reminderTiming")) null else row.optString("reminderTiming")
        db.execSQL("UPDATE LedgerScheduleEntity SET minuteOfDay = ?, reminderTiming = ? WHERE id = ?",
            arrayOf(date.hour * 60 + date.minute, timing, row.optString("id")))
    }
}

internal fun LedgerScheduleEntity.payments(): List<DraftMovement> {
    val extra = movementsJson.extraMovements()
    return listOf(DraftMovement(accountId, amountMinor, isExpense, categoryId, extra.firstOrNull()?.transfer == true)) + extra
}

internal data class ScheduleRecord(val before: LedgerScheduleEntity, val after: LedgerScheduleEntity, val entries: List<LedgerEntry>) {
    val entry get() = entries.first()
}

internal fun LedgerScheduleEntity.recordOccurrence(at: Long): ScheduleRecord {
    val entry = LedgerEntry(
        UUID.randomUUID().toString(), accountId, amountMinor, isExpense,
        note.ifBlank { "Scheduled" }, at, categoryId = categoryId,
    )
    var after = copy(lastRunDate = at, lastSkippedDate = null)
    do {
        val next = after.nextOccurrence()
        after = if (next == null) after.copy(isEnabled = false)
        else after.copy(nextYear = next.year, nextMonth = next.month, nextDay = next.day)
    } while (after.isOccurrenceDue(at / 1000.0))
    return ScheduleRecord(this, after, entry.withDraftMovements(movementsJson))
}

internal fun dueScheduleRecords(schedules: List<LedgerScheduleEntity>, now: Long): List<ScheduleRecord> = buildList {
    for (schedule in schedules) {
        var current = schedule
        while (current.isOccurrenceDue(now / 1000.0)) {
            val due = current.nextRunInstant().toEpochMilli()
            val record = current.recordOccurrence(due)
            add(record)
            // The next snapshot triggers another pass for very long backlogs.
            if (size >= 256) return@buildList
            current = record.after
        }
    }
}

@Composable
fun ScheduledMainScreen(
    reminderId: String?,
    onReminderHandled: () -> Unit,
    snapshot: LedgerSnapshot,
    accountsById: Map<String, LedgerAccount>,
    categoryNodes: Map<String, CategoryNode>,
    balancesHidden: Boolean,
    onSave: (LedgerScheduleEntity) -> Unit,
    onToggle: (LedgerScheduleEntity) -> Unit,
    onRunNow: (LedgerScheduleEntity) -> Unit,
    onSkipNext: (LedgerScheduleEntity) -> Unit,
    onDelete: (LedgerScheduleEntity) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var editing by remember { mutableStateOf<LedgerScheduleEntity?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(reminderId) {
        if (reminderId != null) {
            editing = snapshot.schedules.firstOrNull { it.id == reminderId }
            showCreate = editing != null
            onReminderHandled()
        }
    }
    androidx.compose.runtime.LaunchedEffect(snapshot.schedules) {
        if (editing?.let { it !in snapshot.schedules } == true) {
            showCreate = false
            editing = null
        }
    }
    var deleteTarget by remember { mutableStateOf<LedgerScheduleEntity?>(null) }
    var overdueResumeTarget by remember { mutableStateOf<LedgerScheduleEntity?>(null) }
    var recurringPeriodMonthly by rememberSaveable { mutableStateOf(true) }

    val sorted = remember(snapshot.schedules) {
        snapshot.schedules.sortedWith(
            compareByDescending<LedgerScheduleEntity> { it.isEnabled }
                .thenBy { it.nextRunInstant() },
        )
    }
    val upcoming = remember(sorted) { sorted.filter { it.isEnabled } }
    val paused = remember(sorted) { sorted.filter { !it.isEnabled } }
    val activeAccounts = remember(snapshot.accounts) { snapshot.accounts.filter { !it.isArchived } }

    // Recurring expenses annual totals by currency
    val recurringAnnualByCurrency = remember(upcoming, accountsById) {
        val totals = linkedMapOf<String, Long>()
        upcoming.filter { it.isExpense && it.frequency != RecurrenceFrequency.ONCE.name }.forEach { s ->
            val mult = when (s.frequency) {
                "DAILY" -> 365L
                "WEEKLY" -> 52L
                "MONTHLY" -> 12L
                "YEARLY" -> 1L
                else -> 0L
            }
            for (leg in s.payments()) {
                if (leg.transfer || mult == 0L) continue
                val cur = accountsById[leg.accountId]?.currency ?: continue
                totals[cur] = (totals[cur] ?: 0L) + (if (leg.isExpense) leg.amountMinor else -leg.amountMinor) * mult
            }
        }
        totals
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PlanningHeaderRow(
            title = "Scheduled",
            subtitle = "${upcoming.size} enabled ${if (upcoming.size == 1) "schedule" else "schedules"}",
            actionLabel = "Add",
            onAction = { editing = null; showCreate = true },
        )
        ReminderSettings()

        if (recurringAnnualByCurrency.isNotEmpty()) {
            LedgerCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Recurring expenses", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    TextButton(
                        onClick = { recurringPeriodMonthly = !recurringPeriodMonthly },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text(if (recurringPeriodMonthly) "Monthly" else "Yearly", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(6.dp))
                recurringAnnualByCurrency.entries.forEachIndexed { idx, (cur, annual) ->
                    if (idx > 0) HorizontalDivider(color = colors.divider)
                    val shown = if (recurringPeriodMonthly) {
                        BigDecimal(annual).divide(BigDecimal(12), 0, RoundingMode.HALF_UP).longValueExact()
                    } else annual
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(cur, color = colors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        TabularAmountText(formatCurrencyAmount(shown, cur, balancesHidden), colors.textPrimary, fontSize = 14.sp)
                    }
                }
                Text("Estimated from active schedules.", color = colors.textSecondary, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }

        if (sorted.isEmpty()) {
            LedgerEmptyState(
                icon = Icons.Filled.DateRange,
                title = "Nothing scheduled yet",
                body = "Due transactions are recorded automatically while Pocket Ledger is open.",
                actionLabel = "Create schedule",
                onAction = { editing = null; showCreate = true },
            )
        } else {
            if (upcoming.isNotEmpty()) {
                LedgerSectionHeader("Upcoming", "${upcoming.size}")
                upcoming.forEach { schedule ->
                    IosScheduleCard(
                        schedule = schedule,
                        account = accountsById[schedule.accountId],
                        categoryPath = schedule.categoryId?.let { LedgerCategories.path(it, categoryNodes) },
                        balancesHidden = balancesHidden,
                        onRecordNow = { onRunNow(schedule) },
                        onResume = { onToggle(schedule) },
                        onPause = { onToggle(schedule) },
                        onSkipNext = { onSkipNext(schedule) },
                        onEdit = { editing = schedule; showCreate = true },
                        onDelete = { deleteTarget = schedule },
                    )
                }
            }
            if (paused.isNotEmpty()) {
                LedgerSectionHeader("Paused and completed", "${paused.size}")
                paused.forEach { schedule ->
                    IosScheduleCard(
                        schedule = schedule,
                        account = accountsById[schedule.accountId],
                        categoryPath = schedule.categoryId?.let { LedgerCategories.path(it, categoryNodes) },
                        balancesHidden = balancesHidden,
                        onRecordNow = { onRunNow(schedule) },
                        onResume = {
                            if (!schedule.nextRunInstant().isAfter(java.time.Instant.now())) overdueResumeTarget = schedule
                            else onToggle(schedule)
                        },
                        onPause = { onToggle(schedule) },
                        onSkipNext = { onSkipNext(schedule) },
                        onEdit = { editing = schedule; showCreate = true },
                        onDelete = { deleteTarget = schedule },
                    )
                }
            }
        }
    }

    if (showCreate) {
        ScheduleEditorSheet(
            existing = editing,
            accounts = activeAccounts.ifEmpty { snapshot.accounts },
            categories = snapshot.categories,
            onDismiss = { showCreate = false; editing = null },
            onSave = { next ->
                onSave(next)
                showCreate = false
                editing = null
            },
        )
    }
    deleteTarget?.let { target ->
        LedgerConfirmDialog(
            title = "Delete scheduled transaction?",
            body = "This scheduled transaction will be removed.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { onDelete(target); deleteTarget = null },
            onDismiss = { deleteTarget = null },
        )
    }
    overdueResumeTarget?.let { target ->
        LedgerConfirmDialog(
            title = "Resume overdue schedule?",
            body = "All missed entries since ${LocalDate.of(target.nextYear, target.nextMonth, target.nextDay).format(ScheduleDateFmt)} will be recorded on their due dates.",
            confirmLabel = "Record & resume",
            onConfirm = {
                onToggle(target)
                overdueResumeTarget = null
            },
            onDismiss = {
                overdueResumeTarget = null
            },
        )
    }
}

@Composable
private fun IosScheduleCard(
    schedule: LedgerScheduleEntity,
    account: LedgerAccount?,
    categoryPath: String?,
    balancesHidden: Boolean,
    onRecordNow: () -> Unit,
    onResume: () -> Unit,
    onPause: () -> Unit,
    onSkipNext: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val currency = account?.currency ?: "USD"
    val nextDate = LocalDate.of(schedule.nextYear, schedule.nextMonth, schedule.nextDay)
    val isCompletedOneTime = !schedule.isEnabled && schedule.frequency == RecurrenceFrequency.ONCE.name && schedule.lastRunDate != null
    val isDue = schedule.isEnabled && !schedule.nextRunInstant().isAfter(java.time.Instant.now())
    val nextLabel = "${capitalizeDateText(nextDate.format(ScheduleDateFmt))} · ${java.time.LocalTime.of(schedule.minuteOfDay / 60, schedule.minuteOfDay % 60)}"
    val freqLabel = schedule.frequency.lowercase().replaceFirstChar { it.uppercase() }
    val timingText = when {
        schedule.lastSkippedDate != null && (schedule.lastRunDate == null || schedule.lastSkippedDate > schedule.lastRunDate) ->
            if (schedule.frequency == "ONCE") "Skipped ${formatEpochDate(schedule.lastSkippedDate)}"
            else "Skipped ${formatEpochDate(schedule.lastSkippedDate)} · Next $nextLabel"
        schedule.isEnabled -> when {
            schedule.frequency == "ONCE" -> "Runs on $nextLabel"
            schedule.frequency == "MONTHLY" && schedule.monthlyRule == "lastDayOfMonth" ->
                "Next $nextLabel · Last day of each month"
            else -> "Next $nextLabel · $freqLabel"
        }
        isCompletedOneTime -> "Completed ${formatEpochDate(schedule.lastRunDate!!)}"
        else -> "Paused · Next $nextLabel"
    }
    var menuOpen by remember { mutableStateOf(false) }
    var showCostDetails by remember { mutableStateOf(false) }

    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    schedule.note.ifBlank { if (schedule.isExpense) "Expense" else "Income" },
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    timingText,
                    color = when {
                        isDue -> colors.warning
                        schedule.isEnabled -> colors.accent
                        else -> colors.textSecondary
                    },
                    fontSize = 12.sp,
                    fontWeight = if (isDue) FontWeight.SemiBold else FontWeight.Medium,
                )
                Text(
                    "${schedule.movementsJson.draftLabel(schedule.isExpense)} · ${account?.name ?: "Account unavailable"}",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
                if (schedule.isExpense && !categoryPath.isNullOrBlank()) {
                    Text(categoryPath, color = colors.textSecondary, fontSize = 12.sp)
                }
            }
            TabularAmountText(
                (if (schedule.isExpense) "−" else "+") + formatCurrencyAmount(schedule.amountMinor, currency, balancesHidden),
                if (schedule.isExpense) colors.expense else colors.income,
                fontSize = 15.sp,
            )
        }
        if (schedule.isEnabled && schedule.isExpense && schedule.frequency != "ONCE" && schedule.movementsJson == null) {
            TextButton(
                onClick = { showCostDetails = !showCostDetails },
                contentPadding = PaddingValues(0.dp),
            ) {
                Text(if (showCostDetails) "Hide cost details" else "Cost details", color = colors.textSecondary, fontSize = 12.sp)
            }
            if (showCostDetails) {
                val annualMult = when (schedule.frequency) {
                    "DAILY" -> 365L; "WEEKLY" -> 52L; "MONTHLY" -> 12L; "YEARLY" -> 1L; else -> 0L
                }
                val yearly = schedule.amountMinor * annualMult
                val monthly = BigDecimal(yearly).divide(BigDecimal(12), 0, RoundingMode.HALF_UP).longValueExact()
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Estimated monthly · ${formatCurrencyAmount(monthly, currency, balancesHidden)}", color = colors.textSecondary, fontSize = 11.sp)
                    Text("Yearly · ${formatCurrencyAmount(yearly, currency, balancesHidden)}", color = colors.textSecondary, fontSize = 11.sp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (schedule.isEnabled) {
                OutlinedButton(
                    onClick = onRecordNow,
                    border = BorderStroke(1.dp, colors.divider),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) { Text("Record now", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            } else if (!isCompletedOneTime) {
                OutlinedButton(
                    onClick = onResume,
                    border = BorderStroke(1.dp, colors.divider),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) { Text("Resume", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            } else {
                Spacer(Modifier.size(1.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onEdit) { Text("Edit", color = colors.accent, fontSize = 12.sp) }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More actions", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (schedule.isEnabled) {
                            DropdownMenuItem(text = { Text("Pause schedule") }, onClick = { menuOpen = false; onPause() })
                            DropdownMenuItem(text = { Text("Skip next") }, onClick = { menuOpen = false; onSkipNext() })
                        }
                        DropdownMenuItem(
                            text = { Text("Delete schedule", color = colors.expense) },
                            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = colors.expense, modifier = Modifier.size(18.dp)) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleEditorSheet(
    existing: LedgerScheduleEntity?,
    accounts: List<LedgerAccount>,
    categories: List<LedgerCategoryEntity>,
    onDismiss: () -> Unit,
    onSave: (LedgerScheduleEntity) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sep = DecimalFormatSymbols.getInstance().decimalSeparator
    var isExpense by rememberSaveable(existing?.id) { mutableStateOf(existing?.isExpense ?: true) }
    var accountId by rememberSaveable(existing?.id) { mutableStateOf(existing?.accountId ?: accounts.firstOrNull()?.id.orEmpty()) }
    var categoryId by rememberSaveable(existing?.id) { mutableStateOf(existing?.categoryId) }
    val selectedAccount = accounts.firstOrNull { it.id == accountId } ?: accounts.firstOrNull()
    val currency = selectedAccount?.currency ?: "USD"
    var amountText by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.let { formatAmount(it.amountMinor, currency).replace(",", "") }.orEmpty())
    }
    var note by rememberSaveable(existing?.id) { mutableStateOf(existing?.note.orEmpty()) }
    var minuteOfDay by rememberSaveable(existing?.id) { mutableStateOf(existing?.minuteOfDay ?: 540) }
    var timing by rememberSaveable(existing?.id) { mutableStateOf(existing?.reminderTiming) }
    var nextDate by remember(existing?.id) {
        mutableStateOf(existing?.let { LocalDate.of(it.nextYear, it.nextMonth, it.nextDay) } ?: LocalDate.now().plusMonths(1))
    }
    var frequency by rememberSaveable(existing?.id) { mutableStateOf(existing?.frequency ?: RecurrenceFrequency.MONTHLY.name) }
    var lastDayRule by rememberSaveable(existing?.id) { mutableStateOf(existing?.monthlyRule == "lastDayOfMonth") }
    var isEnabled by rememberSaveable(existing?.id) { mutableStateOf(existing?.isEnabled ?: true) }

    val parsedAmount = parseLocalizedMinor(amountText, currency, sep)
    var extra by remember(existing?.id) { mutableStateOf<List<DraftMovement>?>(null) }
    val canSave = selectedAccount != null && parsedAmount != null && parsedAmount > 0L && extra != null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberExpandedSheetState(),
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = colors.textSecondary) }
                Text(
                    if (existing != null) "Edit schedule" else "Schedule transaction",
                    color = colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    enabled = canSave,
                    onClick = {
                        onSave(
                            LedgerScheduleEntity(
                                id = existing?.id ?: UUID.randomUUID().toString(),
                                accountId = selectedAccount!!.id,
                                amountMinor = parsedAmount!!,
                                isExpense = isExpense,
                                movementsJson = extra?.encodeMovements(),
                                note = note.trim(),
                                frequency = frequency,
                                nextYear = nextDate.year,
                                nextMonth = nextDate.monthValue,
                                nextDay = nextDate.dayOfMonth,
                                minuteOfDay = minuteOfDay,
                                reminderTiming = timing,
                                isEnabled = isEnabled,
                                categoryId = if (isExpense) categoryId else null,
                                monthlyDay = nextDate.dayOfMonth,
                                monthlyRule = if (frequency == "MONTHLY" && lastDayRule) "lastDayOfMonth" else "dayOfMonth",
                                lastRunDate = existing?.lastRunDate,
                                lastSkippedDate = existing?.lastSkippedDate,
                            ),
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary),
                ) { Text(if (existing != null) "Update" else "Schedule", fontWeight = FontWeight.SemiBold) }
            }

            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(true to "Expense", false to "Income").forEachIndexed { idx, (exp, label) ->
                    SegmentedButton(
                        selected = isExpense == exp,
                        onClick = { isExpense = exp },
                        shape = SegmentedButtonDefaults.itemShape(idx, 2),
                        label = { Text(label) },
                    )
                }
            }

            val payments = DraftMovementFields(existing?.movementsJson, accounts, selectedAccount, parsedAmount, isExpense, categories)
            androidx.compose.runtime.SideEffect { extra = payments }
            LedgerCard {
                Text("Amount ($currency)", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    prefix = { Text("$currency ", color = colors.textSecondary) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                var accExpanded by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = accExpanded, onExpandedChange = { accExpanded = it }) {
                    OutlinedTextField(
                        value = selectedAccount?.let { "${it.name} (${it.currency})" } ?: "Select account",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Account") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = accExpanded) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(expanded = accExpanded, onDismissRequest = { accExpanded = false }) {
                        accounts.forEach { acc ->
                            DropdownMenuItem(text = { Text("${acc.name} (${acc.currency})") }, onClick = { accountId = acc.id; accExpanded = false })
                        }
                    }
                }
                if (isExpense) {
                    Spacer(Modifier.height(10.dp))
                    CategoryBreadcrumbPickerField(
                        label = "Category",
                        categories = categories,
                        selectedCategoryId = categoryId,
                        allowNone = true,
                        onSelect = { categoryId = it },
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("What was this for?") },
                    minLines = 1,
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            LedgerCard {
                Text("Timing", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                LedgerDatePickerRow(
                    label = if (existing != null) "Next run" else "First run",
                    date = nextDate,
                    onDateSelected = { nextDate = it },
                )
                ScheduleTimeFields(minuteOfDay, { minuteOfDay = it }, timing) { timing = it }
                Spacer(Modifier.height(10.dp))
                Text("Repeats", color = colors.textSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RecurrenceFrequency.entries.forEach { freq ->
                        FilterChip(
                            selected = frequency == freq.name,
                            onClick = { frequency = freq.name },
                            label = { Text(freq.name.lowercase().replaceFirstChar { it.uppercase() }, fontSize = 11.sp) },
                        )
                    }
                }
                if (frequency == RecurrenceFrequency.MONTHLY.name) {
                    Spacer(Modifier.height(8.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(false to "Same day", true to "Last day").forEachIndexed { idx, (last, label) ->
                            SegmentedButton(
                                selected = lastDayRule == last,
                                onClick = { lastDayRule = last },
                                shape = SegmentedButtonDefaults.itemShape(idx, 2),
                                label = { Text(label, fontSize = 12.sp) },
                            )
                        }
                    }
                    Text(
                        if (lastDayRule) "This runs on the last calendar day of each month."
                        else "This keeps day ${nextDate.dayOfMonth} when the month has that day.",
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Enabled", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Switch(checked = isEnabled, onCheckedChange = { isEnabled = it })
                }
            }
        }
    }
}
