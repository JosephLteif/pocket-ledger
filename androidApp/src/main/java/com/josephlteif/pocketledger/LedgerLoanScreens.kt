package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.LedgerTotals
import java.time.LocalDate
import kotlin.math.abs

@Composable
fun LoansMainScreen(
    reminderId: String?,
    onReminderHandled: () -> Unit,
    snapshot: LedgerSnapshot,
    balancesHidden: Boolean,
    onOpenAddLoan: () -> Unit,
    onEditLoan: (LedgerLoanEntity) -> Unit,
    onAddPerson: (String) -> Unit,
    onRenamePerson: (LoanPersonEntry, String) -> Unit,
    onMergePerson: (LoanPersonEntry, LoanPersonEntry) -> Unit,
    onDeletePerson: (LoanPersonEntry) -> Unit,
    onRecordPayment: (LedgerLoanEntity, Long, Long, String, Long) -> Unit,
    onRemovePayment: (LedgerLoanEntity, LedgerLoanPaymentEntity) -> Unit,
    onSettlePerson: (LoanPersonGroup, String, String, Long) -> Unit,
    onUndoSettlement: (String) -> Unit,
    onResolveLoan: (LedgerLoanEntity) -> Unit,
    onResolvePersonAll: (LoanPersonGroup, String) -> Unit,
    onDeleteLoan: (LedgerLoanEntity) -> Unit,
) {
    val today = remember { LocalDate.now() }
    val loanPeople = remember(snapshot.loanContacts, snapshot.loans) {
        buildLoanPeople(snapshot.loanContacts, snapshot.loans)
    }
    var activeFilter by rememberSaveable { mutableStateOf(LoanFilter.ALL) }
    var selectedPersonKey by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedLoanId by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(reminderId) {
        if (reminderId != null) {
            selectedPersonKey = null
            selectedLoanId = reminderId
            onReminderHandled()
        }
    }
    var showManagePeople by rememberSaveable { mutableStateOf(false) }

    val selectedLoan = selectedLoanId?.let { id -> snapshot.loans.firstOrNull { it.id == id } }
    val allGroups = remember(snapshot.loans, snapshot.loanContacts) {
        groupLoansByPerson(snapshot.loans, snapshot.loanContacts)
    }
    val selectedPersonGroup = selectedPersonKey?.let { key -> allGroups.firstOrNull { it.key == key } }
    androidx.activity.compose.BackHandler(enabled = selectedLoan != null || selectedPersonGroup != null) {
        when {
            selectedLoan != null -> selectedLoanId = null
            selectedPersonGroup != null -> selectedPersonKey = null
        }
    }

    when {
        selectedLoan != null -> {
            LoanDetailScreen(
                loan = selectedLoan,
                payments = snapshot.loanPayments.filter { it.loanId == selectedLoan.id },
                accounts = snapshot.accounts,
                exchangeRates = snapshot.exchangeRates,
                balancesHidden = balancesHidden,
                onBack = { selectedLoanId = null },
                onEdit = { onEditLoan(selectedLoan) },
                onRecordPayment = { loanMinor, acctMinor, acctId, date ->
                    onRecordPayment(selectedLoan, loanMinor, acctMinor, acctId, date)
                },
                onRemovePayment = { payment -> onRemovePayment(selectedLoan, payment) },
                onUndoSettlement = onUndoSettlement,
                onResolve = { onResolveLoan(selectedLoan) },
                onDelete = {
                    onDeleteLoan(selectedLoan)
                    selectedLoanId = null
                },
            )
        }
        selectedPersonGroup != null -> {
            LoanPersonDetailScreen(
                group = selectedPersonGroup,
                accounts = snapshot.accounts,
                exchangeRates = snapshot.exchangeRates,
                balancesHidden = balancesHidden,
                onBack = { selectedPersonKey = null },
                onSelectLoan = { selectedLoanId = it.id },
                onSettleCurrency = { currency, acctId, date ->
                    onSettlePerson(selectedPersonGroup, currency, acctId, date)
                },
                onResolveAllCurrency = { currency ->
                    onResolvePersonAll(selectedPersonGroup, currency)
                },
            )
        }
        else -> {
            val filteredLoans = remember(snapshot.loans, activeFilter, today) {
                snapshot.loans.filter { it.matchesFilter(activeFilter, today) }
            }
            val filteredGroups = remember(filteredLoans, snapshot.loanContacts) {
                groupLoansByPerson(filteredLoans, snapshot.loanContacts)
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                PlanningHeaderRow(
                    title = "Loans",
                    subtitle = "Track money lent and borrowed",
                    actionLabel = "Add",
                    onAction = onOpenAddLoan,
                )
                if (snapshot.loans.isNotEmpty()) {
                    LoanOverviewCard(loans = snapshot.loans, balancesHidden = balancesHidden, today = today)
                }
                ManagePeopleEntryCard(
                    count = loanPeople.size,
                    onClick = { showManagePeople = true },
                )
                LoanFilterRow(active = activeFilter, onSelect = { activeFilter = it })
                if (filteredGroups.isEmpty()) {
                    LedgerEmptyState(
                        icon = Icons.Filled.List,
                        title = if (snapshot.loans.isEmpty()) "No loans recorded" else "No matching loans",
                        body = if (snapshot.loans.isEmpty()) {
                            "Track personal loans, due dates, and partial or person-level settlements."
                        } else {
                            "No loans match the ${activeFilter.label.lowercase()} filter."
                        },
                        actionLabel = if (snapshot.loans.isEmpty()) "Add a loan" else null,
                        onAction = if (snapshot.loans.isEmpty()) onOpenAddLoan else null,
                    )
                } else {
                    LedgerSectionHeader("By person", "${filteredGroups.size}")
                    filteredGroups.forEach { group ->
                        LoanPersonGroupCard(
                            group = group,
                            balancesHidden = balancesHidden,
                            onClick = { selectedPersonKey = group.key },
                        )
                    }
                }
            }
        }
    }

    if (showManagePeople) {
        ManageLoanPeopleSheet(
            people = loanPeople,
            onDismiss = { showManagePeople = false },
            onAddPerson = onAddPerson,
            onRenamePerson = onRenamePerson,
            onMergePerson = onMergePerson,
            onDeletePerson = onDeletePerson,
        )
    }
}

@Composable
private fun LoanOverviewCard(
    loans: List<LedgerLoanEntity>,
    balancesHidden: Boolean,
    today: LocalDate,
) {
    val colors = LocalLedgerColors.current
    val activeByCurrency = remember(loans) {
        loans.groupBy { it.currency }.mapValues { (_, list) ->
            val lent = LedgerTotals.sumMinorUnits(list.filter { it.isLent }.map { it.outstandingMinor() }) ?: 0L
            val borrowed = LedgerTotals.sumMinorUnits(list.filter { !it.isLent }.map { it.outstandingMinor() }) ?: 0L
            lent to borrowed
        }.filterValues { it.first != 0L || it.second != 0L }
    }
    val dueSoon = remember(loans, today) { loans.count { it.loanStatus(today) == LoanStatus.DUE_SOON } }
    val overdue = remember(loans, today) { loans.count { it.loanStatus(today) == LoanStatus.OVERDUE } }
    val settled = remember(loans) { loans.count { it.isClosed() } }

    LedgerCard {
        Text("Loan overview", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        if (activeByCurrency.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            activeByCurrency.entries.forEachIndexed { idx, (currency, pair) ->
                if (idx > 0) HorizontalDivider(color = colors.divider)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(currency, color = colors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        MetricColumn("Lent", formatCurrencyAmount(pair.first, currency, balancesHidden), colors.positive, Alignment.End)
                        MetricColumn("Borrowed", formatCurrencyAmount(pair.second, currency, balancesHidden), colors.warning, Alignment.End)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LoanCountBadge("Due soon", dueSoon, colors.accent, Modifier.weight(1f))
            LoanCountBadge("Overdue", overdue, colors.expense, Modifier.weight(1f))
            LoanCountBadge("Settled", settled, colors.textSecondary, Modifier.weight(1f))
        }
    }
}

@Composable
private fun LoanCountBadge(label: String, count: Int, tint: Color, modifier: Modifier = Modifier) {
    val colors = LocalLedgerColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceElevated.copy(alpha = 0.8f),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TabularAmountText(count.toString(), colors.accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(label, color = colors.textSecondary, fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
private fun ManagePeopleEntryCard(count: Int, onClick: () -> Unit) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(shape = CircleShape, color = colors.accent.copy(alpha = 0.14f)) {
                Icon(Icons.Filled.Person, contentDescription = null, tint = colors.accent, modifier = Modifier.padding(8.dp).size(18.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("Manage people", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Add, rename, merge, or remove saved people", color = colors.textSecondary, fontSize = 12.sp)
            }
            Text("$count", color = colors.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary)
        }
    }
}

@Composable
private fun LoanFilterRow(active: LoanFilter, onSelect: (LoanFilter) -> Unit) {
    val colors = LocalLedgerColors.current
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LoanFilter.entries.forEach { filter ->
            FilterChip(
                selected = active == filter,
                onClick = { onSelect(filter) },
                shape = CircleShape,
                label = { Text(filter.label, fontSize = 13.sp, fontWeight = FontWeight.Medium) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.accent,
                    selectedLabelColor = Color.White,
                    containerColor = colors.surface,
                    labelColor = colors.textPrimary,
                ),
            )
        }
    }
}

@Composable
private fun LoanPersonGroupCard(
    group: LoanPersonGroup,
    balancesHidden: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(shape = CircleShape, color = colors.accent.copy(alpha = 0.12f)) {
                    Icon(Icons.Filled.Person, contentDescription = null, tint = colors.accent, modifier = Modifier.padding(8.dp).size(18.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(group.name, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${group.openCount} open · ${group.settledCount} settled", color = colors.textSecondary, fontSize = 12.sp)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary)
            }
            if (group.netByCurrency.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = colors.divider)
                group.netByCurrency.entries.forEach { (currency, net) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val label = when {
                            net > 0L -> "$currency · Net owed to you"
                            net < 0L -> "$currency · Net you owe"
                            else -> "$currency · No net balance"
                        }
                        Text(label, color = colors.textSecondary, fontSize = 12.sp)
                        TabularAmountText(
                            text = formatCurrencyAmount(abs(net), currency, balancesHidden),
                            color = when {
                                net > 0L -> colors.positive
                                net < 0L -> colors.expense
                                else -> colors.textSecondary
                            },
                            fontSize = 14.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoanPersonDetailScreen(
    group: LoanPersonGroup,
    accounts: List<LedgerAccount>,
    exchangeRates: List<LedgerExchangeRateEntity>,
    balancesHidden: Boolean,
    onBack: () -> Unit,
    onSelectLoan: (LedgerLoanEntity) -> Unit,
    onSettleCurrency: (currency: String, accountId: String, dateMillis: Long) -> Unit,
    onResolveAllCurrency: (currency: String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val today = remember { LocalDate.now() }
    var settleTarget by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var resolveAllCurrency by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.textPrimary)
            }
            Column(Modifier.weight(1f)) {
                Text(group.name, color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("${group.openCount} open · ${group.settledCount} settled", color = colors.textSecondary, fontSize = 12.sp)
            }
        }

        val openByCurrency = remember(group.loans) {
            group.loans.filter { !it.isClosed() }.groupBy { it.currency }
        }
        LedgerSectionHeader("Net balance")
        if (openByCurrency.isEmpty()) {
            LedgerCard {
                Text("No outstanding balance.", color = colors.textSecondary, fontSize = 14.sp)
            }
            Text(
                "Settle a nonzero balance across cash or bank accounts. Reciprocal loans are offset first; any remaining amount is applied to the oldest loans.",
                color = colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        } else {
            openByCurrency.forEach { (currency, list) ->
                val net = list.sumOf { if (it.isLent) it.outstandingMinor() else -it.outstandingMinor() }
                LedgerCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(
                                text = when {
                                    net > 0L -> "Net owed to you ($currency)"
                                    net < 0L -> "Net you owe ($currency)"
                                    else -> "Balanced ($currency)"
                                },
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                            )
                            TabularAmountText(
                                text = formatCurrencyAmount(abs(net), currency, balancesHidden),
                                color = if (net >= 0L) colors.positive else colors.expense,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { settleTarget = currency to net },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(if (net == 0L) "Close balanced loans" else "Settle with accounts", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = { resolveAllCurrency = currency },
                            border = BorderStroke(1.dp, colors.divider),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text("Resolve all", color = colors.textSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        LedgerSectionHeader("Loans", "${group.loans.size}")
        group.loans.forEach { loan ->
            LoanSummaryRowCard(loan = loan, today = today, balancesHidden = balancesHidden, onClick = { onSelectLoan(loan) })
        }
    }

    settleTarget?.let { (currency, net) ->
        LoanPersonSettlementSheet(
            personName = group.name,
            currency = currency,
            netMinor = net,
            accounts = accounts,
            exchangeRates = exchangeRates,
            onDismiss = { settleTarget = null },
            onConfirm = { acctId, date ->
                onSettleCurrency(currency, acctId, date)
                settleTarget = null
            },
        )
    }
    resolveAllCurrency?.let { currency ->
        LedgerConfirmDialog(
            title = "Resolve all open $currency loans?",
            body = "Marks all open $currency loans for ${group.name} as resolved without creating any account transactions.",
            confirmLabel = "Resolve all",
            onConfirm = {
                onResolveAllCurrency(currency)
                resolveAllCurrency = null
            },
            onDismiss = { resolveAllCurrency = null },
        )
    }
}

@Composable
private fun LoanSummaryRowCard(
    loan: LedgerLoanEntity,
    today: LocalDate,
    balancesHidden: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val status = loan.loanStatus(today)
    val outstanding = loan.outstandingMinor()
    val tint = if (loan.isLent) colors.positive else colors.expense
    val statusTint = when (status) {
        LoanStatus.OVERDUE -> colors.expense
        LoanStatus.DUE_SOON -> colors.warning
        LoanStatus.SETTLED, LoanStatus.RESOLVED -> colors.textSecondary
        else -> colors.accent
    }
    LedgerCard {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceElevated,
                border = BorderStroke(0.75.dp, colors.divider),
                modifier = Modifier.size(36.dp),
            ) {
                androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                    Icon(
                        if (loan.isLent) LedgerIcons.TrendUp else LedgerIcons.ArrowDownLeft,
                        contentDescription = null,
                        tint = if (loan.isClosed()) colors.textSecondary else tint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (loan.isLent) "Lent" else "Borrowed", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(status.label, color = statusTint, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                if (!loan.note.isNullOrBlank()) {
                    Text(loan.note, color = colors.textSecondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (loan.settledMinor > 0L) {
                    Text(
                        "Settled ${formatCurrencyAmount(loan.settledMinor, loan.currency, balancesHidden)} of ${formatCurrencyAmount(loan.principalMinor, loan.currency, balancesHidden)}",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                    )
                }
                val meta = buildList {
                    if (loan.startedAt > 0L) add("Started ${formatEpochDate(loan.startedAt)}")
                    if (loan.dueDate != null && !loan.isClosed()) add("Due ${formatEpochDate(loan.dueDate)}")
                }.joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, color = colors.textSecondary, fontSize = 11.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TabularAmountText(
                    formatCurrencyAmount(outstanding, loan.currency, balancesHidden),
                    if (loan.isClosed()) colors.textPrimary else tint,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun LoanDetailScreen(
    loan: LedgerLoanEntity,
    payments: List<LedgerLoanPaymentEntity>,
    accounts: List<LedgerAccount>,
    exchangeRates: List<LedgerExchangeRateEntity>,
    balancesHidden: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onRecordPayment: (Long, Long, String, Long) -> Unit,
    onRemovePayment: (LedgerLoanPaymentEntity) -> Unit,
    onUndoSettlement: (String) -> Unit,
    onResolve: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val today = remember { LocalDate.now() }
    val status = loan.loanStatus(today)
    val outstanding = loan.outstandingMinor()
    val progress = if (loan.principalMinor > 0L) (loan.settledMinor.toFloat() / loan.principalMinor.toFloat()).coerceIn(0f, 1f) else 1f
    val tint = if (loan.isLent) colors.positive else colors.expense
    val fundingAccount = loan.fundingAccountId?.let { id -> accounts.firstOrNull { it.id == id } }

    var showPaymentSheet by remember { mutableStateOf(false) }
    var showResolveConfirm by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var removePaymentTarget by remember { mutableStateOf<LedgerLoanPaymentEntity?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.textPrimary)
                }
                Column {
                    Text(loan.personName, color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("${if (loan.isLent) "Lent" else "Borrowed"} · ${loan.currency}", color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            Row {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit loan", tint = colors.accent)
                }
                if (payments.isEmpty() && loan.fundingTransactionId == null) {
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete loan", tint = colors.textSecondary)
                    }
                }
            }
        }

        LedgerCard {
            Text(status.label, color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            TabularAmountText(formatCurrencyAmount(outstanding, loan.currency, balancesHidden), tint, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = tint,
                trackColor = colors.surfaceElevated,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Settled ${formatCurrencyAmount(loan.settledMinor, loan.currency, balancesHidden)} of ${formatCurrencyAmount(loan.principalMinor, loan.currency, balancesHidden)}",
                color = colors.textSecondary,
                fontSize = 12.sp,
            )
            if (!loan.note.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(loan.note, color = colors.textPrimary, fontSize = 14.sp)
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = colors.divider)
            Spacer(Modifier.height(8.dp))
            if (loan.startedAt > 0L) DetailMetaRow("Started", formatEpochDate(loan.startedAt))
            if (loan.dueDate != null) DetailMetaRow("Due date", formatEpochDate(loan.dueDate))
            if (loan.resolvedAt != null) DetailMetaRow("Resolved", formatEpochDate(loan.resolvedAt))
            DetailMetaRow(
                "Funding",
                when (loan.fundingMode) {
                    "expensePaidForBorrower" -> "Expense paid for me"
                    "legacy" -> "Existing loan balance"
                    else -> fundingAccount?.let { "${it.name} (${it.currency})" } ?: "Cash movement"
                },
            )
            if (!loan.isClosed()) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { showPaymentSheet = true },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary),
                    ) {
                        Text(if (loan.isLent) "Record collection" else "Record repayment", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(onClick = { showResolveConfirm = true }, border = BorderStroke(1.dp, colors.divider)) {
                        Text("Resolve without payment", color = colors.textSecondary, fontSize = 12.sp)
                    }
                }
            }
        }

        LedgerSectionHeader("Payment history", "${payments.size}")
        if (payments.isEmpty()) {
            LedgerEmptyState(
                icon = Icons.Filled.List,
                title = "No payments yet",
                body = "Recorded collections, repayments, and person settlements will appear here.",
            )
        } else {
            LedgerCard {
                payments.forEachIndexed { idx, payment ->
                    if (idx > 0) HorizontalDivider(color = colors.divider)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (payment.transactionId == null) "Reciprocal settlement offset" else "Payment",
                                color = colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(formatEpochDate(payment.date), color = colors.textSecondary, fontSize = 12.sp)
                            if (payment.settlementId != null) {
                                TextButton(
                                    onClick = { onUndoSettlement(payment.settlementId) },
                                    contentPadding = PaddingValues(0.dp),
                                ) {
                                    Text("Undo person settlement", color = colors.expense, fontSize = 12.sp)
                                }
                            }
                        }
                        TabularAmountText(formatCurrencyAmount(payment.amountMinor, loan.currency, balancesHidden), colors.positive, fontSize = 14.sp)
                        if (payment.settlementId == null) {
                            IconButton(onClick = { removePaymentTarget = payment }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Remove payment", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPaymentSheet) {
        LoanPaymentSheet(
            loan = loan,
            accounts = accounts,
            exchangeRates = exchangeRates,
            onDismiss = { showPaymentSheet = false },
            onConfirm = { loanMinor, acctMinor, acctId, date ->
                onRecordPayment(loanMinor, acctMinor, acctId, date)
                showPaymentSheet = false
            },
        )
    }
    if (showResolveConfirm) {
        LedgerConfirmDialog(
            title = "Resolve without payment?",
            body = "Marks this loan as closed without recording any cash movement on your accounts.",
            confirmLabel = "Resolve",
            onConfirm = { onResolve(); showResolveConfirm = false },
            onDismiss = { showResolveConfirm = false },
        )
    }
    if (showDeleteConfirm) {
        LedgerConfirmDialog(
            title = "Delete loan?",
            body = "This removes the loan permanently.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { onDelete(); showDeleteConfirm = false },
            onDismiss = { showDeleteConfirm = false },
        )
    }
    removePaymentTarget?.let { payment ->
        LedgerConfirmDialog(
            title = "Remove payment?",
            body = "Removes this payment and its linked account transaction, restoring the loan balance.",
            confirmLabel = "Remove",
            destructive = true,
            onConfirm = { onRemovePayment(payment); removePaymentTarget = null },
            onDismiss = { removePaymentTarget = null },
        )
    }
}

@Composable
private fun DetailMetaRow(label: String, value: String) {
    val colors = LocalLedgerColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = colors.textSecondary, fontSize = 13.sp)
        Text(value, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
