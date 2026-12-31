package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.LedgerSearch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

// ============================================================================
// 1. Home Widget Customization
// ============================================================================

enum class HomeWidget(val title: String, val subtitle: String) {
    ATTENTION("Needs attention", "Items to review and projected shortfalls"),
    BALANCE("Included balances", "Balances across your currencies"),
    MONTH_SUMMARY("This month", "Current month spending and income"),
    BUDGET_PULSE("Budget pulse", "Progress against this month’s budgets"),
    UPCOMING("Upcoming", "Bills and recurring entries"),
    RECENT_ACTIVITY("Recent activity", "Your latest ledger entries"),
    PHYSICAL_ASSETS("Physical asset gains", "Gold and silver gains by account"),
    ACCOUNTS("Accounts", "A quick view of account balances"),
    LOANS("Loans", "Money lent and borrowed"),
    CASH_FLOW("Projected cash flow", "Scheduled entries for the next 30 days"),
    STORAGE_STATUS("Storage status", "Local offline storage health"),
}

val DefaultHomeWidgets: List<HomeWidget> = listOf(
    HomeWidget.ATTENTION,
    HomeWidget.BALANCE,
    HomeWidget.MONTH_SUMMARY,
    HomeWidget.BUDGET_PULSE,
    HomeWidget.UPCOMING,
    HomeWidget.RECENT_ACTIVITY,
    HomeWidget.PHYSICAL_ASSETS,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardCustomizeSheet(
    enabledWidgets: List<HomeWidget>,
    dismiss: () -> Unit,
    onUpdate: (List<HomeWidget>) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sheetState = rememberExpandedSheetState()
    val orderedEnabled = remember(enabledWidgets) { enabledWidgets.distinct() }
    val disabledWidgets = remember(orderedEnabled) { HomeWidget.entries.filterNot { it in orderedEnabled } }
    val displayWidgets = orderedEnabled + disabledWidgets

    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = sheetState,
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DashboardCustomizeHeader(
                onDone = dismiss,
                onReset = { onUpdate(DefaultHomeWidgets) },
            )
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                LedgerCard {
                    Text(
                        "Turn widgets on or off. Use the arrows to arrange them into your preferred order.",
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                    )
                }
                Text("Dashboard widgets", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
                LedgerCard {
                    displayWidgets.forEachIndexed { index, widget ->
                        if (index > 0) HorizontalDivider(color = colors.divider)
                        val enabledIndex = orderedEnabled.indexOf(widget)
                        HomeWidgetRow(
                            widget = widget,
                            enabled = enabledIndex >= 0,
                            canMoveUp = enabledIndex > 0,
                            canMoveDown = enabledIndex in 0 until orderedEnabled.lastIndex,
                            onMoveUp = { onUpdate(moveWidget(orderedEnabled, enabledIndex, enabledIndex - 1)) },
                            onMoveDown = { onUpdate(moveWidget(orderedEnabled, enabledIndex, enabledIndex + 1)) },
                            onToggle = { checked ->
                                val next = if (checked) orderedEnabled + widget else orderedEnabled - widget
                                onUpdate(next)
                            },
                        )
                    }
                }
                LedgerCard {
                    Row(
                        Modifier.fillMaxWidth().clickable { onUpdate(DefaultHomeWidgets) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Reset dashboard", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Text(
                    "Reset restores the default widgets and order.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DashboardCustomizeHeader(onDone: () -> Unit, onReset: () -> Unit) {
    val colors = LocalLedgerColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onDone) {
            Text("Done", color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
        }
        Text("Customize dashboard", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        TextButton(onClick = onReset) {
            Text("Reset", color = colors.accent, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun HomeWidgetRow(
    widget: HomeWidget,
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val colors = LocalLedgerColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(LedgerIcons.Sliders, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                widget.title,
                color = if (enabled) colors.textPrimary else colors.textSecondary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(widget.subtitle, color = colors.textSecondary, fontSize = 12.sp)
        }
        if (enabled) {
            IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up")
            }
            IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down")
            }
        }
        Switch(checked = enabled, onCheckedChange = onToggle)
    }
}

private fun moveWidget(list: List<HomeWidget>, from: Int, to: Int): List<HomeWidget> {
    if (from !in list.indices || to !in list.indices) return list
    val mutable = list.toMutableList()
    val item = mutable.removeAt(from)
    mutable.add(to, item)
    return mutable
}

// ============================================================================
// 2. iOS-Style Transaction Filters
// ============================================================================

const val UNCATEGORIZED_FILTER_ID = "__uncategorized__"

enum class TxPeriodPreset(val label: String) {
    THIS_MONTH("This month"),
    LAST_MONTH("Last month"),
    LAST_30_DAYS("Last 30 days"),
    THIS_YEAR("This year"),
    ALL_TIME("All time"),
    CUSTOM("Custom range"),
}

enum class TxTypeFilter(val label: String) {
    ALL("All"),
    EXPENSE("Expenses"),
    INCOME("Income"),
    TRANSFER("Transfers"),
    UNCATEGORIZED("Uncategorized"),
}

data class TxFilterState(
    val query: String = "",
    val type: TxTypeFilter = TxTypeFilter.ALL,
    val period: TxPeriodPreset = TxPeriodPreset.THIS_MONTH,
    val accountId: String? = null,
    val categoryId: String? = null,
    val needsReceiptOnly: Boolean = false,
    val customStartMillis: Long? = null,
    val customEndMillis: Long? = null,
)

fun filterLedgerEntries(
    entries: List<LedgerEntry>,
    state: TxFilterState,
    accountsById: Map<String, LedgerAccount>,
    categoryNamesById: Map<String, String>,
    receiptEntryIds: Set<String> = emptySet(),
): List<LedgerEntry> {
    val needle = state.query.trim()
    val bounds = if (state.period == TxPeriodPreset.CUSTOM) {
        val start = state.customStartMillis
        val end = state.customEndMillis?.let { it + 86_400_000L }
        start to end
    } else {
        periodBoundsMillis(state.period)
    }
    return entries.filter { entry ->
        matchesType(entry, state.type) &&
            matchesPeriod(entry.createdAt, bounds) &&
            (state.accountId == null || entry.accountId == state.accountId) &&
            matchesCategory(entry.categoryId, state.categoryId) &&
            (!state.needsReceiptOnly || (!entry.isTransfer && entry.isExpense && entry.id !in receiptEntryIds)) &&
            matchesEntryQuery(entry, needle, accountsById, categoryNamesById)
    }
}

private fun matchesType(entry: LedgerEntry, type: TxTypeFilter): Boolean = when (type) {
    TxTypeFilter.ALL -> true
    TxTypeFilter.EXPENSE -> !entry.isTransfer && entry.isExpense
    TxTypeFilter.INCOME -> !entry.isTransfer && !entry.isExpense
    TxTypeFilter.TRANSFER -> entry.isTransfer
    TxTypeFilter.UNCATEGORIZED -> !entry.isTransfer && entry.loanId == null && entry.categoryId.isNullOrBlank()
}

private fun matchesCategory(entryCategoryId: String?, filterCategoryId: String?): Boolean = when (filterCategoryId) {
    null -> true
    UNCATEGORIZED_FILTER_ID -> entryCategoryId.isNullOrBlank()
    else -> entryCategoryId == filterCategoryId
}

private fun matchesPeriod(createdAt: Long, bounds: Pair<Long?, Long?>): Boolean {
    val (startInclusive, endExclusive) = bounds
    if (startInclusive != null && createdAt < startInclusive) return false
    if (endExclusive != null && createdAt >= endExclusive) return false
    return true
}

private fun periodBoundsMillis(period: TxPeriodPreset): Pair<Long?, Long?> {
    if (period == TxPeriodPreset.ALL_TIME) return null to null
    val start = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return when (period) {
        TxPeriodPreset.THIS_MONTH -> {
            start.set(Calendar.DAY_OF_MONTH, 1)
            val end = (start.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
            start.timeInMillis to end.timeInMillis
        }
        TxPeriodPreset.LAST_MONTH -> {
            start.set(Calendar.DAY_OF_MONTH, 1)
            val end = start.timeInMillis
            start.add(Calendar.MONTH, -1)
            start.timeInMillis to end
        }
        TxPeriodPreset.LAST_30_DAYS -> {
            start.add(Calendar.DAY_OF_YEAR, -29)
            start.timeInMillis to null
        }
        TxPeriodPreset.THIS_YEAR -> {
            start.set(Calendar.MONTH, Calendar.JANUARY)
            start.set(Calendar.DAY_OF_MONTH, 1)
            val end = (start.clone() as Calendar).apply { add(Calendar.YEAR, 1) }
            start.timeInMillis to end.timeInMillis
        }
        TxPeriodPreset.ALL_TIME, TxPeriodPreset.CUSTOM -> null to null
    }
}

private fun matchesEntryQuery(
    entry: LedgerEntry,
    needle: String,
    accountsById: Map<String, LedgerAccount>,
    categoryNamesById: Map<String, String>,
): Boolean {
    val account = accountsById[entry.accountId]
    val categoryName = entry.categoryId?.let { categoryNamesById[it] }
    return LedgerSearch.matches(
        needle,
        listOf(entry.note, account?.name.orEmpty(), account?.currency.orEmpty(), categoryName.orEmpty()),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionFilterSheet(
    state: TxFilterState,
    accounts: List<LedgerAccount>,
    categories: List<LedgerCategoryEntity>,
    dismiss: () -> Unit,
    onApply: (TxFilterState) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sheetState = rememberExpandedSheetState()
    var draft by remember(state) { mutableStateOf(state) }

    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Filter transactions", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            FilterChipRow(
                label = "Type",
                options = TxTypeFilter.entries,
                selected = draft.type,
                optionLabel = { it.label },
                onSelect = { draft = draft.copy(type = it) },
            )
            FilterChipRow(
                label = "Period",
                options = TxPeriodPreset.entries,
                selected = draft.period,
                optionLabel = { it.label },
                onSelect = { next ->
                    val todayStart = localDateToEpochMillis(java.time.LocalDate.now())
                    draft = if (next == TxPeriodPreset.CUSTOM) {
                        draft.copy(
                            period = next,
                            customStartMillis = draft.customStartMillis ?: localDateToEpochMillis(java.time.LocalDate.now().withDayOfMonth(1)),
                            customEndMillis = draft.customEndMillis ?: todayStart,
                        )
                    } else {
                        draft.copy(period = next)
                    }
                },
            )
            if (draft.period == TxPeriodPreset.CUSTOM) {
                val fromDate = draft.customStartMillis?.let { epochMillisToLocalDate(it) } ?: java.time.LocalDate.now().withDayOfMonth(1)
                val toDate = draft.customEndMillis?.let { epochMillisToLocalDate(it) } ?: java.time.LocalDate.now()
                LedgerDatePickerRow(
                    label = "From",
                    date = fromDate,
                    onDateSelected = { picked ->
                        val startMillis = localDateToEpochMillis(picked)
                        val endMillis = draft.customEndMillis?.coerceAtLeast(startMillis) ?: startMillis
                        draft = draft.copy(customStartMillis = startMillis, customEndMillis = endMillis)
                    },
                )
                LedgerDatePickerRow(
                    label = "To",
                    date = toDate,
                    onDateSelected = { picked ->
                        val endMillis = localDateToEpochMillis(picked)
                        val startMillis = draft.customStartMillis?.coerceAtMost(endMillis) ?: endMillis
                        draft = draft.copy(customStartMillis = startMillis, customEndMillis = endMillis)
                    },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Needs receipt", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Expenses without an attached receipt", color = colors.textSecondary, fontSize = 12.sp)
                }
                Switch(checked = draft.needsReceiptOnly, onCheckedChange = { draft = draft.copy(needsReceiptOnly = it) })
            }
            AccountFilterDropdown(
                accounts = accounts,
                selectedAccountId = draft.accountId,
                onSelect = { draft = draft.copy(accountId = it) },
            )
            CategoryFilterDropdown(
                categories = categories,
                selectedCategoryId = draft.categoryId,
                onSelect = { draft = draft.copy(categoryId = it) },
            )
            FilterSheetActions(
                onReset = { draft = TxFilterState(query = state.query) },
                onApply = {
                    onApply(draft)
                    dismiss()
                },
            )
        }
    }
}

@Composable
private fun <T> FilterChipRow(
    label: String,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
) {
    val colors = LocalLedgerColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = colors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(options) { option ->
                val isSelected = option == selected
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(option) },
                    label = { Text(optionLabel(option)) },
                    leadingIcon = if (isSelected) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountFilterDropdown(
    accounts: List<LedgerAccount>,
    selectedAccountId: String?,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = accounts.firstOrNull { it.id == selectedAccountId }
        ?.let { "${it.name} (${it.currency})" }
        ?: "All accounts"

    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text("Account") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("All accounts") },
                onClick = {
                    onSelect(null)
                    expanded = false
                },
            )
            accounts.forEach { account ->
                DropdownMenuItem(
                    text = { Text("${account.name} (${account.currency})") },
                    onClick = {
                        onSelect(account.id)
                        expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryFilterDropdown(
    categories: List<LedgerCategoryEntity>,
    selectedCategoryId: String?,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = when (selectedCategoryId) {
        null -> "All categories"
        UNCATEGORIZED_FILTER_ID -> "Uncategorized"
        else -> categories.firstOrNull { it.id == selectedCategoryId }?.name ?: "All categories"
    }

    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text("Category") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("All categories") },
                onClick = {
                    onSelect(null)
                    expanded = false
                },
            )
            DropdownMenuItem(
                text = { Text("Uncategorized") },
                onClick = {
                    onSelect(UNCATEGORIZED_FILTER_ID)
                    expanded = false
                },
            )
            categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text(category.name) },
                    onClick = {
                        onSelect(category.id)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun FilterSheetActions(onReset: () -> Unit, onApply: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedButton(onClick = onReset, modifier = Modifier.weight(1f)) { Text("Reset") }
        Button(onClick = onApply, modifier = Modifier.weight(1f)) { Text("Apply") }
    }
}

// ============================================================================
// 3. Dedicated Global Search Tab
// ============================================================================

@Composable
fun GlobalSearchTab(
    initialQuery: String = "",
    snapshot: LedgerSnapshot,
    balances: Map<String, Long>,
    balancesHidden: Boolean,
    onOpenAccount: (LedgerAccount) -> Unit,
    onOpenEntry: (LedgerEntry) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("pocket_ledger_prefs", android.content.Context.MODE_PRIVATE) }
    var savedSearches by remember {
        val raw = prefs.getString("saved_searches_v1", "").orEmpty()
        mutableStateOf(raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.distinct())
    }
    fun persistSearches(list: List<String>) {
        savedSearches = list
        prefs.edit().putString("saved_searches_v1", list.joinToString("\n")).apply()
    }
    var query by rememberSaveable(initialQuery) { mutableStateOf(initialQuery) }
    val needle = query.trim()
    val hasQuery = LedgerSearch.tokens(needle).isNotEmpty()
    val accountsById = remember(snapshot.accounts) { snapshot.accounts.associateBy { it.id } }
    val categoryNamesById = remember(snapshot.categories) { snapshot.categories.associate { it.id to it.name } }

    val matchedAccounts = remember(snapshot.accounts, needle) {
        if (!hasQuery) emptyList()
        else snapshot.accounts.filter {
            LedgerSearch.matches(needle, listOf(it.name, it.currency, accountTypeLabel(it.type)))
        }
    }
    val matchedEntries = remember(snapshot.entries, needle, accountsById, categoryNamesById) {
        if (!hasQuery) emptyList()
        else snapshot.entries.filter { matchesEntryQuery(it, needle, accountsById, categoryNamesById) }
    }
    val matchedLoans = remember(snapshot.loans, needle) {
        if (!hasQuery) emptyList()
        else snapshot.loans.filter {
            val direction = if (it.isLent) "lent" else "borrowed"
            LedgerSearch.matches(needle, listOf(it.personName, it.currency, direction))
        }
    }
    val matchedCategories = remember(snapshot.categories, needle) {
        if (!hasQuery) emptyList()
        else snapshot.categories.filter { LedgerSearch.matches(needle, listOf(it.name)) }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlobalSearchField(query = query, onQueryChange = { query = it })
        if (hasQuery && savedSearches.none { it.equals(query.trim(), ignoreCase = true) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = {
                    val trimmed = query.trim()
                    if (trimmed.isNotEmpty()) {
                        persistSearches((listOf(trimmed) + savedSearches).distinct().take(8))
                    }
                }) {
                    Text("Save search", color = LocalLedgerColors.current.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (savedSearches.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(savedSearches, key = { it }) { saved ->
                    FilterChip(
                        selected = query.trim().equals(saved, ignoreCase = true),
                        onClick = { query = saved },
                        label = { Text(saved, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingIcon = {
                            IconButton(
                                onClick = { persistSearches(savedSearches.filterNot { it == saved }) },
                                modifier = Modifier.size(18.dp),
                            ) {
                                Icon(Icons.Filled.Clear, contentDescription = "Remove saved search", modifier = Modifier.size(14.dp))
                            }
                        },
                    )
                }
            }
        }
        if (!hasQuery) {
            SearchPromptCard()
        } else if (
            matchedAccounts.isEmpty() &&
            matchedEntries.isEmpty() &&
            matchedLoans.isEmpty() &&
            matchedCategories.isEmpty()
        ) {
            SearchEmptyCard(query = query.trim())
        } else {
            if (matchedAccounts.isNotEmpty()) {
                SearchAccountsCard(
                    accounts = matchedAccounts,
                    balances = balances,
                    balancesHidden = balancesHidden,
                    onOpenAccount = onOpenAccount,
                )
            }
            if (matchedEntries.isNotEmpty()) {
                SearchTransactionsCard(
                    entries = matchedEntries,
                    accountsById = accountsById,
                    balancesHidden = balancesHidden,
                    onOpenEntry = onOpenEntry,
                )
            }
            if (matchedLoans.isNotEmpty()) {
                SearchLoansCard(loans = matchedLoans, balancesHidden = balancesHidden)
            }
            if (matchedCategories.isNotEmpty()) {
                SearchCategoriesCard(categories = matchedCategories)
            }
        }
    }
}

@Composable
private fun GlobalSearchField(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        placeholder = { Text("Search accounts, transactions, loans, categories…") },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                }
            }
        } else null,
    )
}

@Composable
private fun SearchPromptCard() {
    val colors = LocalLedgerColors.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(44.dp))
        Text("Search your ledger", color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            "Find accounts, transactions, descriptions, categories, and currencies.",
            color = colors.textSecondary,
            fontSize = 14.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Enter a search, then tap Save search to reuse it later.",
            color = colors.textTertiary,
            fontSize = 12.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun SearchEmptyCard(query: String) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("No results", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            "No accounts, transactions, loans, or categories matched \"$query\".",
            color = colors.textSecondary,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun SearchAccountsCard(
    accounts: List<LedgerAccount>,
    balances: Map<String, Long>,
    balancesHidden: Boolean,
    onOpenAccount: (LedgerAccount) -> Unit,
) {
    val colors = LocalLedgerColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LedgerSectionHeader("Accounts", "${accounts.size}")
        LedgerCard {
            accounts.forEachIndexed { index, account ->
                if (index > 0) HorizontalDivider(color = colors.divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenAccount(account) }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AccountTypeBadgeIcon(type = account.type, tint = colors.accent)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            account.name,
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${accountTypeLabel(account.type)} · ${account.currency}",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    TabularAmountText(
                        formatCurrencyAmount(balances[account.id] ?: 0L, account.currency, balancesHidden),
                        colors.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchTransactionsCard(
    entries: List<LedgerEntry>,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
    onOpenEntry: (LedgerEntry) -> Unit,
) {
    val colors = LocalLedgerColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LedgerSectionHeader("Transactions", "${entries.size}")
        LedgerCard {
            entries.forEachIndexed { index, entry ->
                if (index > 0) HorizontalDivider(color = colors.divider)
                EntryRow(
                    entry = entry,
                    account = accountsById[entry.accountId],
                    balancesHidden = balancesHidden,
                    onClick = { onOpenEntry(entry) },
                )
            }
        }
    }
}

@Composable
private fun SearchLoansCard(loans: List<LedgerLoanEntity>, balancesHidden: Boolean) {
    val colors = LocalLedgerColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LedgerSectionHeader("Loans", "${loans.size}")
        LedgerCard {
            loans.forEachIndexed { index, loan ->
                if (index > 0) HorizontalDivider(color = colors.divider)
                val remaining = (loan.principalMinor - loan.settledMinor).coerceAtLeast(0L)
                val direction = if (loan.isLent) "Lent" else "Borrowed"
                val tint = if (loan.isLent) colors.positive else colors.expense
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(LedgerIcons.Cash, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(loan.personName, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("$direction · ${loan.currency}", color = colors.textSecondary, fontSize = 12.sp)
                    }
                    TabularAmountText(
                        formatCurrencyAmount(remaining, loan.currency, balancesHidden),
                        tint,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchCategoriesCard(categories: List<LedgerCategoryEntity>) {
    val colors = LocalLedgerColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LedgerSectionHeader("Categories", "${categories.size}")
        LedgerCard {
            categories.forEachIndexed { index, category ->
                if (index > 0) HorizontalDivider(color = colors.divider)
                val status = when {
                    category.isArchived -> "Archived"
                    category.includeInTotals -> "Included in totals"
                    else -> "Excluded from totals"
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(LedgerIcons.Tag, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(category.name, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(status, color = colors.textSecondary, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
