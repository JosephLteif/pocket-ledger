package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.AvailableBalanceAccount
import java.time.YearMonth
import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.LedgerCategories
import com.josephlteif.pocketledger.shared.LedgerLoans
import com.josephlteif.pocketledger.shared.LedgerTotals
import com.josephlteif.pocketledger.shared.LoanDirection
import com.josephlteif.pocketledger.shared.LoanRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val AllCurrencies = listOf("USD", "LBP", "EUR")

private enum class LedgerTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    TRANSACTIONS("Transactions", Icons.AutoMirrored.Filled.List),
    ACCOUNTS("Accounts", Icons.Filled.AccountBox),
    MORE("More", Icons.Filled.MoreVert),
    SEARCH("Search", Icons.Filled.Search),
}

private enum class MoreDestination(val title: String) {
    SAVINGS_GOALS("Savings goals"),
    LOANS("Loans"),
    BUDGETS("Budgets"),
    SCHEDULED("Scheduled & subscriptions"),
    METRICS("Metrics"),
    TEMPLATES("Templates"),
    CATEGORIES("Categories"),
    EXCHANGE_RATES("Exchange rates"),
    IMPORT_BACKUP("Import & Backup"),
    SETTINGS("Settings"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(
    snapshot: LedgerSnapshot,
    balances: Map<String, Long>,
    balancesHidden: Boolean,
    appearanceMode: AppearanceMode,
    appLockEnabled: Boolean,
    enabledHomeWidgets: List<HomeWidget>,
    deletedForUndo: LedgerEntry?,
    onTogglePrivacy: () -> Unit,
    onSetAppearance: (AppearanceMode) -> Unit,
    onSetAppLockPin: (String?, Boolean) -> Unit,
    onVerifyCurrentPin: (String) -> Boolean = { true },
    onUpdateHomeWidgets: (List<HomeWidget>) -> Unit,
    loanActions: LoanActions,
    onImportBackupJson: suspend (String) -> String,
    onMergeBackupJson: suspend (String) -> String = onImportBackupJson,
    onEraseLedger: () -> Unit,
    onUndoDelete: () -> Unit,
    onDismissUndo: () -> Unit,
    onOpenEditor: (Editor) -> Unit,
    onAdjustBalance: (LedgerAccount, Long, Boolean, String) -> Unit,
    onAssetTrade: (AssetTradeRequest) -> Unit,
    assetActions: AssetActions,
    onToggleAccountInclude: (LedgerAccount) -> Unit,
    onAddCategory: (String, String?, Boolean) -> Unit,
    onSaveCategory: (String?, String, String?, Boolean, String) -> Unit,
    onSetCategoryArchived: (LedgerCategoryEntity, Boolean) -> Unit,
    onToggleCategoryInclude: (CategoryUiItem) -> Unit,
    onDeleteCategory: (CategoryUiItem) -> Unit,
    onAddBudget: (String, String, Long, Int, Boolean) -> Unit,
    onDeleteBudget: (BudgetUiItem) -> Unit,
    onSaveExchangeRate: (String, String, String) -> Unit,
    onDeleteExchangeRate: (ExchangeRateUiItem) -> Unit,
    onAddSavingsGoal: (String?, String, String, Long, Long?) -> Unit,
    onContributeSavingsGoal: (SavingsGoalUiItem, Long, String?) -> Unit,
    onDeleteSavingsGoal: (SavingsGoalUiItem) -> Unit,
    onAddSchedule: (LedgerScheduleEntity) -> Unit,
    onToggleSchedule: (LedgerScheduleEntity) -> Unit,
    onRunScheduleNow: (LedgerScheduleEntity) -> Unit,
    onSkipScheduleNext: (LedgerScheduleEntity) -> Unit,
    onDeleteSchedule: (LedgerScheduleEntity) -> Unit,
    onAddTemplate: (LedgerTemplateEntity) -> Unit,
    onUseTemplate: (TemplateUiItem) -> Unit,
    onDeleteTemplate: (TemplateUiItem) -> Unit,
    onBulkDeleteEntries: (Set<String>) -> Unit = {},
    onBulkSetCategory: (Set<String>, String?) -> Unit = { _, _ -> },
) {
    val accounts = snapshot.accounts
    val entries = snapshot.entries
    val colors = LocalLedgerColors.current
    var selectedTab by rememberSaveable { mutableStateOf(LedgerTab.HOME) }
    var detailAccountId by rememberSaveable { mutableStateOf<String?>(null) }
    var moreDestination by rememberSaveable { mutableStateOf<MoreDestination?>(null) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showAppLockDialog by remember { mutableStateOf(false) }
    var showCustomizeHome by remember { mutableStateOf(false) }

    val accountsById = remember(accounts) { accounts.associateBy { it.id } }
    val activeAccounts = remember(accounts) { accounts.filter { !it.isArchived } }
    val detailAccount = detailAccountId?.let { accountsById[it] }
    val inSubscreen = detailAccount != null || moreDestination != null
    val hasTransferPair = remember(activeAccounts) { activeAccounts.size >= 2 }

    Scaffold(
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
                navigationIcon = {
                    if (inSubscreen) {
                        IconButton(onClick = { detailAccountId = null; moreDestination = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.accent)
                        }
                    }
                },
                title = {
                    Column {
                        Text(
                            detailAccount?.name ?: moreDestination?.title ?: selectedTab.label,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = if (inSubscreen) 20.sp else 24.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!inSubscreen && selectedTab == LedgerTab.HOME) {
                            val today = remember { SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()).format(Date()) }
                            Text(today, color = colors.textSecondary, fontSize = 13.sp)
                        }
                    }
                },
                actions = {
                    if (!inSubscreen && selectedTab == LedgerTab.HOME) {
                        IconButton(onClick = { showCustomizeHome = true }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Customize Home", tint = colors.textSecondary)
                        }
                    }
                    IconButton(onClick = onTogglePrivacy) {
                        Icon(
                            Icons.Filled.Lock,
                            contentDescription = if (balancesHidden) "Show balances" else "Hide balances",
                            tint = if (balancesHidden) colors.warning else colors.textSecondary,
                        )
                    }
                    if (!inSubscreen && selectedTab == LedgerTab.ACCOUNTS) {
                        TextButton(onClick = { onOpenEditor(Editor(EditorMode.ACCOUNT)) }) {
                            Icon(Icons.Filled.Add, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Account", color = colors.accent, fontWeight = FontWeight.SemiBold)
                        }
                    } else if (!inSubscreen) {
                        Box {
                            IconButton(onClick = { showAddMenu = true }) {
                                Icon(Icons.Filled.Add, contentDescription = "Add", tint = colors.accent)
                            }
                            AddActionMenu(
                                expanded = showAddMenu,
                                hasAccounts = activeAccounts.isNotEmpty(),
                                hasTransferPair = hasTransferPair,
                                onDismiss = { showAddMenu = false },
                                onAction = { mode ->
                                    showAddMenu = false
                                    onOpenEditor(Editor(mode, activeAccounts.firstOrNull()))
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column {
                if (deletedForUndo != null) {
                    UndoDeleteBanner(deletedForUndo, onUndo = onUndoDelete, onDismiss = onDismissUndo)
                }
                NavigationBar(containerColor = colors.surface) {
                    for (tab in LedgerTab.entries) {
                        NavigationBarItem(
                            selected = !inSubscreen && selectedTab == tab,
                            onClick = {
                                detailAccountId = null
                                moreDestination = null
                                selectedTab = tab
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = colors.accent,
                                selectedTextColor = colors.accent,
                                indicatorColor = colors.surfaceElevated,
                                unselectedIconColor = colors.textSecondary,
                                unselectedTextColor = colors.textSecondary,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when {
                detailAccount != null -> {
                    val hasPeer = activeAccounts.any { it.id != detailAccount.id }
                    AccountDetailContent(
                        account = detailAccount,
                        balance = balances[detailAccount.id] ?: detailAccount.openingMinor,
                        entries = entries,
                        snapshot = snapshot,
                        assetActions = assetActions,
                        hasSameCurrencyPeer = hasPeer,
                        balancesHidden = balancesHidden,
                        onOpenEditor = onOpenEditor,
                        onAdjustBalance = onAdjustBalance,
                        onToggleIncludeInTotals = onToggleAccountInclude,
                    )
                }
                moreDestination != null -> MoreSubscreen(
                    destination = moreDestination!!,
                    snapshot = snapshot,
                    balances = balances,
                    accountsById = accountsById,
                    balancesHidden = balancesHidden,
                    appearanceMode = appearanceMode,
                    appLockEnabled = appLockEnabled,
                    onSetAppearance = onSetAppearance,
                    onOpenAppLock = { showAppLockDialog = true },
                    onImportBackupJson = onImportBackupJson,
                    onMergeBackupJson = onMergeBackupJson,
                    onEraseLedger = onEraseLedger,
                    onAddCategory = onAddCategory,
                    onSaveCategory = onSaveCategory,
                    onSetCategoryArchived = onSetCategoryArchived,
                    onToggleCategoryInclude = onToggleCategoryInclude,
                    onDeleteCategory = onDeleteCategory,
                    onAddBudget = onAddBudget,
                    onDeleteBudget = onDeleteBudget,
                    loanActions = loanActions,
                    onSaveExchangeRate = onSaveExchangeRate,
                    onDeleteExchangeRate = onDeleteExchangeRate,
                    onAddSavingsGoal = onAddSavingsGoal,
                    onContributeSavingsGoal = onContributeSavingsGoal,
                    onDeleteSavingsGoal = onDeleteSavingsGoal,
                    onAddSchedule = onAddSchedule,
                    onToggleSchedule = onToggleSchedule,
                    onRunScheduleNow = onRunScheduleNow,
                    onSkipScheduleNext = onSkipScheduleNext,
                    onDeleteSchedule = onDeleteSchedule,
                    onAddTemplate = onAddTemplate,
                    onUseTemplate = onUseTemplate,
                    onDeleteTemplate = onDeleteTemplate,
                )
                else -> when (selectedTab) {
                    LedgerTab.HOME -> HomeTab(
                        snapshot = snapshot,
                        activeAccounts = activeAccounts,
                        balances = balances,
                        accountsById = accountsById,
                        enabledWidgets = enabledHomeWidgets,
                        balancesHidden = balancesHidden,
                        onOpenEditor = onOpenEditor,
                        onOpenAccount = { detailAccountId = it.id },
                        onSeeAllTransactions = { selectedTab = LedgerTab.TRANSACTIONS },
                        onSeeAccounts = { selectedTab = LedgerTab.ACCOUNTS },
                        onSeeLoans = { selectedTab = LedgerTab.MORE; moreDestination = MoreDestination.LOANS },
                        onSeeBudgets = { selectedTab = LedgerTab.MORE; moreDestination = MoreDestination.BUDGETS },
                        onSeeScheduled = { selectedTab = LedgerTab.MORE; moreDestination = MoreDestination.SCHEDULED },
                        onCustomizeHome = { showCustomizeHome = true },
                    )
                    LedgerTab.TRANSACTIONS -> TransactionsTab(
                        accounts = accounts,
                        activeAccounts = activeAccounts,
                        categories = snapshot.categories,
                        entries = entries,
                        receipts = snapshot.receipts,
                        accountsById = accountsById,
                        balancesHidden = balancesHidden,
                        onOpenEditor = onOpenEditor,
                        onBulkDeleteEntries = onBulkDeleteEntries,
                        onBulkSetCategory = onBulkSetCategory,
                    )
                    LedgerTab.ACCOUNTS -> AccountsTab(
                        snapshot = snapshot,
                        accounts = accounts,
                        activeAccounts = activeAccounts,
                        balances = balances,
                        balancesHidden = balancesHidden,
                        onOpenAccount = { detailAccountId = it.id },
                        onOpenEditor = onOpenEditor,
                    )
                    LedgerTab.MORE -> MoreTab(
                        appearanceMode = appearanceMode,
                        appLockEnabled = appLockEnabled,
                        onSetAppearance = onSetAppearance,
                        onOpenAppLock = { showAppLockDialog = true },
                        onOpenDestination = { moreDestination = it },
                    )
                    LedgerTab.SEARCH -> GlobalSearchTab(
                        snapshot = snapshot,
                        balances = balances,
                        balancesHidden = balancesHidden,
                        onOpenAccount = { detailAccountId = it.id },
                        onOpenEntry = { entry -> onOpenEditor(Editor(EditorMode.EDIT_ENTRY, accountsById[entry.accountId], entry)) },
                    )
                }
            }
        }
    }
    if (showCustomizeHome) {
        DashboardCustomizeSheet(
            enabledWidgets = enabledHomeWidgets,
            dismiss = { showCustomizeHome = false },
            onUpdate = onUpdateHomeWidgets,
        )
    }
    if (showAppLockDialog) {
        AppLockSettingsDialog(
            isEnabled = appLockEnabled,
            dismiss = { showAppLockDialog = false },
            verifyCurrentPin = onVerifyCurrentPin,
            onSetPin = { pin, biometric ->
                onSetAppLockPin(pin, biometric)
                showAppLockDialog = false
            },
        )
    }
}

@Composable
private fun AddActionMenu(
    expanded: Boolean,
    hasAccounts: Boolean,
    hasTransferPair: Boolean,
    onDismiss: () -> Unit,
    onAction: (EditorMode) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = LocalLedgerColors.current.surface) {
        if (hasAccounts) {
            DropdownMenuItem(text = { Text("Add expense") }, onClick = { onAction(EditorMode.EXPENSE) })
            DropdownMenuItem(text = { Text("Add income") }, onClick = { onAction(EditorMode.INCOME) })
        }
        if (hasTransferPair) {
            DropdownMenuItem(text = { Text("Add transfer") }, onClick = { onAction(EditorMode.TRANSFER) })
        }
        DropdownMenuItem(text = { Text("Add loan") }, onClick = { onAction(EditorMode.LOAN) })
        DropdownMenuItem(text = { Text("Add physical asset") }, onClick = { onAction(EditorMode.PHYSICAL_ASSET) })
        DropdownMenuItem(text = { Text("Add account") }, onClick = { onAction(EditorMode.ACCOUNT) })
    }
}

@Composable
private fun HomeTab(
    snapshot: LedgerSnapshot,
    activeAccounts: List<LedgerAccount>,
    balances: Map<String, Long>,
    accountsById: Map<String, LedgerAccount>,
    enabledWidgets: List<HomeWidget>,
    balancesHidden: Boolean,
    onOpenEditor: (Editor) -> Unit,
    onOpenAccount: (LedgerAccount) -> Unit,
    onSeeAllTransactions: () -> Unit,
    onSeeAccounts: () -> Unit,
    onSeeLoans: () -> Unit,
    onSeeBudgets: () -> Unit,
    onSeeScheduled: () -> Unit,
    onCustomizeHome: () -> Unit,
) {
    val accounts = snapshot.accounts
    val entries = snapshot.entries
    if (accounts.isEmpty()) {
        EmptyLedgerCard(onAddAccount = { onOpenEditor(Editor(EditorMode.ACCOUNT)) })
        return
    }
    if (enabledWidgets.isEmpty()) {
        LedgerCard {
            Text("Your dashboard is empty", color = LocalLedgerColors.current.textPrimary, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onCustomizeHome) { Text("Choose widgets", color = LocalLedgerColors.current.accent) }
        }
        return
    }
    val today = remember { java.time.LocalDate.now() }
    if (entries.isEmpty() || snapshot.budgets.isEmpty()) {
        val hasAccount = accounts.isNotEmpty()
        val hasEntry = entries.isNotEmpty()
        val hasBudget = snapshot.budgets.isNotEmpty()
        LedgerCard {
            Text("First-week checklist", color = LocalLedgerColors.current.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            ChecklistRow("1. Create your first account", hasAccount) { onOpenEditor(Editor(EditorMode.ACCOUNT)) }
            ChecklistRow("2. Record your first transaction", hasEntry) {
                activeAccounts.firstOrNull()?.let { onOpenEditor(Editor(EditorMode.EXPENSE, it)) }
            }
            ChecklistRow("3. Set a monthly budget", hasBudget, onSeeBudgets)
        }
    }
    val uncategorizedCount = remember(entries) { entries.count { !it.isTransfer && it.loanId == null && it.categoryId == null } }
    val dueSchedulesCount = remember(snapshot.schedules, today) { snapshot.schedules.count { it.isDue(today) } }
    val attentionLoansCount = remember(snapshot.loans, today) {
        snapshot.loans.count { val st = it.loanStatus(today); st == LoanStatus.OVERDUE || st == LoanStatus.DUE_SOON }
    }
    val totalAttention = (if (uncategorizedCount > 0) 1 else 0) + (if (dueSchedulesCount > 0) 1 else 0) + (if (attentionLoansCount > 0) 1 else 0)
    if (totalAttention > 0) {
        LedgerCard {
            Text("Needs attention", color = LocalLedgerColors.current.warning, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            if (dueSchedulesCount > 0) {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onSeeScheduled).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("$dueSchedulesCount scheduled ${if (dueSchedulesCount == 1) "item" else "items"} due", color = LocalLedgerColors.current.textPrimary, fontSize = 13.sp)
                    Text("Review", color = LocalLedgerColors.current.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (attentionLoansCount > 0) {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onSeeLoans).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("$attentionLoansCount ${if (attentionLoansCount == 1) "loan" else "loans"} due soon or overdue", color = LocalLedgerColors.current.textPrimary, fontSize = 13.sp)
                    Text("Review", color = LocalLedgerColors.current.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (uncategorizedCount > 0) {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onSeeAllTransactions).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("$uncategorizedCount uncategorized ${if (uncategorizedCount == 1) "transaction" else "transactions"}", color = LocalLedgerColors.current.textPrimary, fontSize = 13.sp)
                    Text("View", color = LocalLedgerColors.current.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    for (widget in enabledWidgets) {
        when (widget) {
            HomeWidget.BALANCE -> IncludedBalancesCard(snapshot = snapshot, accounts = accounts, balances = balances, balancesHidden = balancesHidden)
            HomeWidget.MONTH_SUMMARY -> ThisMonthSummaryCard(
                entries = remember(entries, snapshot.categories) {
                    val nodes = snapshot.categories.associate {
                        it.id to CategoryNode(it.id, it.name, it.parentId, it.includeInTotals, it.isArchived)
                    }
                    entries.filter { LedgerCategories.isIncludedInTotals(it.categoryId, nodes) }
                },
                accountsById = accountsById,
                balancesHidden = balancesHidden,
                onSeeTransactions = onSeeAllTransactions,
            )
            HomeWidget.BUDGET_PULSE -> BudgetPulseHomeCard(
                snapshot = snapshot,
                accountsById = accountsById,
                balancesHidden = balancesHidden,
                onSeeBudgets = onSeeBudgets,
            )
            HomeWidget.UPCOMING -> UpcomingSchedulesHomeCard(
                schedules = snapshot.schedules,
                accountsById = accountsById,
                balancesHidden = balancesHidden,
                onSeeScheduled = onSeeScheduled,
            )
            HomeWidget.RECENT_ACTIVITY -> RecentActivityCard(
                entries = entries.take(5),
                accountsById = accountsById,
                balancesHidden = balancesHidden,
                onEntryClick = { entry -> onOpenEditor(Editor(EditorMode.EDIT_ENTRY, accountsById[entry.accountId], entry)) },
                onSeeAll = onSeeAllTransactions,
            )
            HomeWidget.PHYSICAL_ASSETS -> PhysicalAssetGainCard(
                accounts = activeAccounts,
                balances = balances,
                balancesHidden = balancesHidden,
                onOpenAccount = onOpenAccount,
            )
            HomeWidget.ACCOUNTS -> AccountsSummaryCard(
                accounts = activeAccounts.ifEmpty { accounts },
                balances = balances,
                balancesHidden = balancesHidden,
                onSeeAll = onSeeAccounts,
                onAccountClick = onOpenAccount,
            )
            HomeWidget.LOANS -> LoansHomeCard(
                loans = snapshot.loans,
                balancesHidden = balancesHidden,
                onSeeAll = onSeeLoans,
            )
            HomeWidget.CASH_FLOW -> ProjectedCashFlowHomeCard(
                schedules = snapshot.schedules,
                accountsById = accountsById,
                balancesHidden = balancesHidden,
                onSeeScheduled = onSeeScheduled,
            )
            HomeWidget.STORAGE_STATUS -> StorageStatusHomeCard()
        }
    }
}

@Composable
private fun ThisMonthSummaryCard(
    entries: List<LedgerEntry>,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
    onSeeTransactions: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val monthEntries = remember(entries, accountsById) {
        filterLedgerEntries(entries, TxFilterState(period = TxPeriodPreset.THIS_MONTH), accountsById, emptyMap())
    }
    val flows = remember(monthEntries, accountsById) {
        val movements = monthEntries.mapNotNull { entry ->
            val account = accountsById[entry.accountId] ?: return@mapNotNull null
            com.josephlteif.pocketledger.shared.CashFlowMovement(
                account.currency, entry.amountMinor, entry.isExpense, entry.isTransfer,
                includeInTotals = account.includeInTotals && !account.isArchived,
            )
        }
        com.josephlteif.pocketledger.shared.LedgerSummary.cashFlowByCurrency(movements)
    }
    LedgerCard {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onSeeTransactions),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("This month", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("${monthEntries.size} ${if (monthEntries.size == 1) "transaction" else "transactions"}", color = colors.textSecondary, fontSize = 12.sp)
            }
            Text("Details", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        if (flows.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("No income or expenses recorded this month.", color = colors.textSecondary, fontSize = 13.sp)
        } else {
            Spacer(Modifier.height(8.dp))
            flows.entries.forEachIndexed { index, (currency, flow) ->
                if (index > 0) HorizontalDivider(color = colors.divider)
                if (flow != null) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(currency, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("Income", color = colors.textSecondary, fontSize = 11.sp)
                                Text(formatCurrencyAmount(flow.incomeMinorUnits, currency, balancesHidden), color = colors.income, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Expenses", color = colors.textSecondary, fontSize = 11.sp)
                                Text(formatCurrencyAmount(flow.expenseMinorUnits, currency, balancesHidden), color = colors.expense, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Net", color = colors.textSecondary, fontSize = 11.sp)
                                Text(
                                    formatCurrencyAmount(flow.netMinorUnits, currency, balancesHidden),
                                    color = if (flow.netMinorUnits >= 0) colors.positive else colors.expense,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BudgetPulseHomeCard(
    snapshot: LedgerSnapshot,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
    onSeeBudgets: () -> Unit,
) {
    if (snapshot.budgets.isEmpty()) return
    val colors = LocalLedgerColors.current
    val categoryNodes = remember(snapshot.categories) {
        snapshot.categories.associate { it.id to CategoryNode(it.id, it.name, it.parentId, it.includeInTotals, it.isArchived) }
    }
    val month = currentMonthKey()
    val items = remember(snapshot, month) { snapshot.monthlyBudgets(month, accountsById, categoryNodes) }
    if (items.isEmpty()) return
    LedgerCard {
        Row(Modifier.fillMaxWidth().clickable(onClick = onSeeBudgets), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Budget pulse", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("This month", color = colors.textSecondary, fontSize = 12.sp)
            }
            Text("Manage", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        items.take(3).forEachIndexed { index, budget ->
            if (index > 0) Spacer(Modifier.height(10.dp))
            if (budget.monthlyLimit == null) {
                Text("${budget.categoryName} · Amount out of range", color = colors.expense)
                return@forEachIndexed
            }
            val spent = budget.spentMinor
            val ratio = if (budget.limitMinor > 0L) (spent.toFloat() / budget.limitMinor.toFloat()).coerceIn(0f, 1f) else 0f
            val over = spent > budget.limitMinor
            val todayDate = java.time.LocalDate.now()
            val daysElapsed = todayDate.dayOfMonth.coerceAtLeast(1)
            val daysInMonth = todayDate.lengthOfMonth()
            val projected = (spent * daysInMonth) / daysElapsed
            val projectedOver = !over && projected > budget.limitMinor
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(LedgerCategories.path(budget.categoryId, categoryNodes), color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    TabularAmountText(
                        "${formatCurrencyAmount(spent, budget.currency, balancesHidden)} / ${formatCurrencyAmount(budget.limitMinor, budget.currency, balancesHidden)}",
                        if (over) colors.expense else colors.textSecondary,
                        fontSize = 12.sp,
                    )
                }
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = when {
                        over -> colors.expense
                        projectedOver -> colors.warning
                        else -> colors.accent
                    },
                    trackColor = colors.surfaceElevated,
                )
                if (projectedOver) {
                    Text(
                        "Projected ${formatCurrencyAmount(projected, budget.currency, balancesHidden)} · ${daysInMonth - daysElapsed}d left",
                        color = colors.warning,
                        fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun UpcomingSchedulesHomeCard(
    schedules: List<LedgerScheduleEntity>,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
    onSeeScheduled: () -> Unit,
) {
    val active = remember(schedules) { schedules.filter { it.isEnabled }.take(3) }
    if (active.isEmpty()) return
    val colors = LocalLedgerColors.current
    LedgerCard {
        Row(Modifier.fillMaxWidth().clickable(onClick = onSeeScheduled), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Upcoming", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("Bills and recurring entries", color = colors.textSecondary, fontSize = 12.sp)
            }
            Text("Manage", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        val today = remember { java.time.LocalDate.now() }
        active.forEachIndexed { index, item ->
            if (index > 0) HorizontalDivider(color = colors.divider)
            val acc = accountsById[item.accountId]
            val code = acc?.currency ?: "USD"
            val itemDate = java.time.LocalDate.of(item.nextYear, item.nextMonth, item.nextDay)
            val days = java.time.temporal.ChronoUnit.DAYS.between(today, itemDate)
            val dueBadge = when {
                days < 0 -> "Overdue"
                days == 0L -> "Today"
                days == 1L -> "Tomorrow"
                days <= 7L -> "In ${days}d"
                else -> itemDate.format(java.time.format.DateTimeFormatter.ofPattern("MMM d"))
            }
            val badgeTint = if (days <= 0L) colors.warning else colors.textSecondary
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.note.ifBlank { if (item.isExpense) "Scheduled expense" else "Scheduled income" }, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(dueBadge, color = badgeTint, fontSize = 12.sp, fontWeight = if (days <= 0L) FontWeight.SemiBold else FontWeight.Normal)
                        Text("· ${acc?.name ?: code}", color = colors.textSecondary, fontSize = 12.sp)
                    }
                }
                TabularAmountText(
                    (if (item.isExpense) "−" else "+") + formatCurrencyAmount(item.amountMinor, code, balancesHidden),
                    if (item.isExpense) colors.expense else colors.income,
                    fontSize = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun ProjectedCashFlowHomeCard(
    schedules: List<LedgerScheduleEntity>,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
    onSeeScheduled: () -> Unit,
) {
    val active = remember(schedules) { schedules.filter { it.isEnabled } }
    if (active.isEmpty()) return
    val colors = LocalLedgerColors.current
    val flows = remember(active, accountsById) {
        val movements = active.mapNotNull { item ->
            val acc = accountsById[item.accountId] ?: return@mapNotNull null
            com.josephlteif.pocketledger.shared.CashFlowMovement(acc.currency, item.amountMinor, item.isExpense, false, true)
        }
        com.josephlteif.pocketledger.shared.LedgerSummary.cashFlowByCurrency(movements)
    }
    LedgerCard {
        Row(Modifier.fillMaxWidth().clickable(onClick = onSeeScheduled), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("Projected cash flow", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("Active recurring entries", color = colors.textSecondary, fontSize = 12.sp)
            }
            Text("Scheduled", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        flows.forEach { (currency, flow) ->
            if (flow != null) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(currency, color = colors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        formatCurrencyAmount(flow.netMinorUnits, currency, balancesHidden),
                        color = if (flow.netMinorUnits >= 0) colors.positive else colors.expense,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageStatusHomeCard() {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Storage status", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text("Offline Room v8 healthy", color = colors.positive, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PhysicalAssetGainCard(
    accounts: List<LedgerAccount>,
    balances: Map<String, Long>,
    balancesHidden: Boolean,
    onOpenAccount: (LedgerAccount) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val assets = remember(accounts) { accounts.filter { it.type == "physicalAsset" } }
    if (assets.isEmpty()) return
    LedgerCard {
        Text("Physical asset gains", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text("Gold and silver valuation vs cost basis", color = colors.textSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        assets.forEachIndexed { index, account ->
            if (index > 0) HorizontalDivider(color = colors.divider)
            val recorded = balances[account.id] ?: account.openingMinor
            val valued = physicalAssetValuationMinor(account, recorded)
            val gain = valued - recorded
            val metalLabel = listOfNotNull(
                account.metalType?.replaceFirstChar { it.uppercase() },
                account.metalQuantity?.let { q -> "$q ${if (account.metalUnit == "ounce") "oz" else "g"}" },
            ).joinToString(" · ")
            Row(
                Modifier.fillMaxWidth().clickable { onOpenAccount(account) }.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(account.name, color = colors.textPrimary, fontWeight = FontWeight.Medium)
                    Text(metalLabel.ifBlank { "Physical asset" }, color = colors.textSecondary, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(formatCurrencyAmount(valued, account.currency, balancesHidden), color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
                    val gainPrefix = if (gain >= 0) "+" else ""
                    val gainColor = if (gain >= 0) colors.positive else colors.expense
                    Text(
                        if (balancesHidden) "••••" else "$gainPrefix${formatCurrencyAmount(gain, account.currency)}",
                        color = gainColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun LoansHomeCard(
    loans: List<LedgerLoanEntity>,
    balancesHidden: Boolean,
    onSeeAll: () -> Unit,
) {
    if (loans.isEmpty()) return
    val colors = LocalLedgerColors.current
    val records = remember(loans) {
        loans.map {
            LoanRecord(it.id, it.currency, if (it.isLent) LoanDirection.LENT else LoanDirection.BORROWED, it.principalMinor, it.settledMinor)
        }
    }
    val lent = remember(records) { LedgerLoans.totalsByCurrency(records, LoanDirection.LENT) }
    val borrowed = remember(records) { LedgerLoans.totalsByCurrency(records, LoanDirection.BORROWED) }
    val currencies = remember(lent, borrowed) { (lent.keys + borrowed.keys).toList() }
    val today = remember { java.time.LocalDate.now() }
    val dueSoonCount = remember(loans, today) { loans.count { it.loanStatus(today) == LoanStatus.DUE_SOON } }
    val overdueCount = remember(loans, today) { loans.count { it.loanStatus(today) == LoanStatus.OVERDUE } }
    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Loans", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = onSeeAll, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                Text("Manage", color = colors.accent, fontSize = 13.sp)
            }
        }
        currencies.forEachIndexed { index, code ->
            if (index > 0) HorizontalDivider(color = colors.divider)
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(code, color = colors.textSecondary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    lent[code]?.let { Text("Lent ${formatCurrencyAmount(it, code, balancesHidden)}", color = colors.positive, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                    borrowed[code]?.let { Text("Owed ${formatCurrencyAmount(it, code, balancesHidden)}", color = colors.expense, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                }
            }
        }
        if (dueSoonCount > 0 || overdueCount > 0) {
            HorizontalDivider(color = colors.divider)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (dueSoonCount > 0) Text("Due soon: $dueSoonCount", color = colors.warning, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (overdueCount > 0) Text("Overdue: $overdueCount", color = colors.expense, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun IncludedBalancesCard(
    snapshot: LedgerSnapshot,
    accounts: List<LedgerAccount>,
    balances: Map<String, Long>,
    balancesHidden: Boolean,
) {
    val colors = LocalLedgerColors.current
    var showAllCurrencies by rememberSaveable { mutableStateOf(false) }
    var showIncludedInfo by rememberSaveable { mutableStateOf(false) }
    val sharedAccounts = remember(accounts, balances, snapshot) {
        accounts.map {
            val recorded = balances[it.id] ?: it.openingMinor
            AvailableBalanceAccount(
                currency = it.currency,
                balanceMinorUnits = accountEstimatedValueMinor(it, recorded, snapshot),
                isLoan = it.type == "loan",
                includeInTotals = it.includeInTotals,
                isArchived = it.isArchived,
            )
        }
    }
    val assetGainsByCurrency = remember(accounts, balances, snapshot) {
        accounts.filter { !it.isArchived && it.includeInTotals && (it.type == "physicalAsset" || it.type == "investment") }
            .groupBy { it.currency }
            .mapValues { (_, list) ->
                list.sumOf { acc ->
                    val rec = balances[acc.id] ?: acc.openingMinor
                    accountEstimatedValueMinor(acc, rec, snapshot) - rec
                }
            }
    }
    val usedCurrencies = remember(accounts) {
        accounts.filter { !it.isArchived && it.includeInTotals && it.type != "loan" }.map { it.currency }.toSet()
    }
    val currencies = if (showAllCurrencies || usedCurrencies.isEmpty()) AllCurrencies
        else AllCurrencies.filter { it in usedCurrencies }

    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Included balances", color = colors.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = { showIncludedInfo = !showIncludedInfo },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                ) {
                    Text(if (showIncludedInfo) "Hide info" else "What's included?", color = colors.textSecondary, fontSize = 11.sp)
                }
                if (usedCurrencies.isNotEmpty() && usedCurrencies.size < AllCurrencies.size) {
                    TextButton(
                        onClick = { showAllCurrencies = !showAllCurrencies },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    ) {
                        Text(if (showAllCurrencies) "Show used" else "Show all", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (showIncludedInfo) {
            Text(
                "Sums active included cash, bank, investment, and valued physical-asset accounts per currency. Loans are tracked separately.",
                color = colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        currencies.forEachIndexed { index, code ->
            if (index > 0) HorizontalDivider(color = colors.divider)
            val total = LedgerTotals.availableBalance(sharedAccounts, code)
            val gain = assetGainsByCurrency[code]
            Row(
                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(code, color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(currencyName(code), color = colors.textSecondary, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    TabularAmountText(
                        total?.let { formatCurrencyAmount(it, code, balancesHidden) } ?: "Unavailable",
                        colors.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (gain != null && gain != 0L) {
                        val prefix = if (gain > 0L) "+" else ""
                        Text(
                            if (balancesHidden) "Gain/loss ••••" else "Gain/loss $prefix${formatCurrencyAmount(gain, code)}",
                            color = if (gain >= 0L) colors.positive else colors.expense,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionsRow(
    primaryAccount: LedgerAccount,
    hasTransferPair: Boolean,
    onOpenEditor: (Editor) -> Unit,
) {
    val colors = LocalLedgerColors.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { onOpenEditor(Editor(EditorMode.EXPENSE, primaryAccount)) },
            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = Color.White),
            contentPadding = PaddingValues(horizontal = 10.dp),
        ) { Text("Expense", maxLines = 1) }
        OutlinedButton(
            onClick = { onOpenEditor(Editor(EditorMode.INCOME, primaryAccount)) },
            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, colors.divider),
            contentPadding = PaddingValues(horizontal = 10.dp),
        ) { Text("Income", color = colors.accent, maxLines = 1) }
        if (hasTransferPair) {
            OutlinedButton(
                onClick = { onOpenEditor(Editor(EditorMode.TRANSFER, primaryAccount)) },
                modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.divider),
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) { Text("Transfer", color = colors.accent, maxLines = 1) }
        }
    }
}

@Composable
private fun AccountsSummaryCard(
    accounts: List<LedgerAccount>,
    balances: Map<String, Long>,
    balancesHidden: Boolean,
    onSeeAll: () -> Unit,
    onAccountClick: (LedgerAccount) -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Accounts", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = onSeeAll, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                Text("Manage", color = colors.accent, fontSize = 13.sp)
            }
        }
        accounts.forEachIndexed { index, account ->
            if (index > 0) HorizontalDivider(color = colors.divider)
            Row(
                Modifier.fillMaxWidth().clickable { onAccountClick(account) }.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(account.name, color = colors.textPrimary, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${account.currency} · ${accountTypeLabel(account.type)}", color = colors.textSecondary, fontSize = 12.sp)
                }
                Text(
                    formatCurrencyAmount(balances[account.id] ?: account.openingMinor, account.currency, balancesHidden),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun RecentActivityCard(
    entries: List<LedgerEntry>,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
    onEntryClick: (LedgerEntry) -> Unit,
    onSeeAll: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Recent activity", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (entries.isNotEmpty()) {
                TextButton(onClick = onSeeAll, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                    Text("See all", color = colors.accent, fontSize = 13.sp)
                }
            }
        }
        if (entries.isEmpty()) {
            Text(
                "Add an expense, income, or transfer to build your ledger history.",
                color = colors.textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        } else {
            entries.forEachIndexed { index, entry ->
                if (index > 0) HorizontalDivider(color = colors.divider)
                EntryRow(entry, accountsById[entry.accountId], balancesHidden) { onEntryClick(entry) }
            }
        }
    }
}

@Composable
private fun TransactionsTab(
    accounts: List<LedgerAccount>,
    activeAccounts: List<LedgerAccount>,
    categories: List<LedgerCategoryEntity>,
    entries: List<LedgerEntry>,
    receipts: List<LedgerReceiptEntity>,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
    onOpenEditor: (Editor) -> Unit,
    onBulkDeleteEntries: (Set<String>) -> Unit,
    onBulkSetCategory: (Set<String>, String?) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var filterState by remember { mutableStateOf(TxFilterState()) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBulkCategoryDialog by remember { mutableStateOf(false) }
    var confirmBulkDelete by remember { mutableStateOf(false) }
    val categoryNamesById = remember(categories) { categories.associate { it.id to it.name } }
    val receiptEntryIds = remember(receipts) { receipts.map { it.entryId }.toSet() }
    val filtered = remember(entries, filterState, accountsById, categoryNamesById, receiptEntryIds) {
        filterLedgerEntries(entries, filterState, accountsById, categoryNamesById, receiptEntryIds)
    }
    val activeFilterCount = listOfNotNull(
        filterState.type.takeIf { it != TxTypeFilter.ALL },
        filterState.period.takeIf { it != TxPeriodPreset.THIS_MONTH },
        filterState.accountId,
        filterState.categoryId,
        Unit.takeIf { filterState.needsReceiptOnly },
    ).size

    OutlinedTextField(
        value = filterState.query,
        onValueChange = { filterState = filterState.copy(query = it) },
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Search transactions") },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (filterState.query.isNotEmpty()) {
                IconButton(onClick = { filterState = filterState.copy(query = "") }) {
                    Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
    )
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { showFilterSheet = true },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (activeFilterCount > 0) colors.accent else colors.divider),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    if (activeFilterCount > 0) "Filters ($activeFilterCount) · ${filterState.period.label}"
                    else "Filters · ${filterState.period.label}",
                    color = colors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (filtered.isNotEmpty()) {
                TextButton(onClick = {
                    selectionMode = !selectionMode
                    if (!selectionMode) selectedIds = emptySet()
                }) {
                    Text(if (selectionMode) "Done" else "Select", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (activeFilterCount > 0 || filterState.query.isNotBlank()) {
            TextButton(onClick = { filterState = TxFilterState() }) {
                Text("Clear", color = colors.textSecondary, fontSize = 13.sp)
            }
        }
    }
    if (selectionMode) {
        LedgerCard {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${selectedIds.size} selected", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = selectedIds.isNotEmpty(), onClick = { showBulkCategoryDialog = true }) {
                        Text("Set category", color = colors.accent, fontSize = 13.sp)
                    }
                    TextButton(enabled = selectedIds.isNotEmpty(), onClick = { confirmBulkDelete = true }) {
                        Text("Delete", color = colors.expense, fontSize = 13.sp)
                    }
                }
            }
        }
    }
    if (filtered.isEmpty()) {
        LedgerCard {
            Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (entries.isEmpty()) "No transactions yet" else "No matching transactions",
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (entries.isEmpty()) "Use + to record an expense, income, or transfer."
                    else "Try changing your filters or search.",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
                if (entries.isEmpty() && activeAccounts.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { onOpenEditor(Editor(EditorMode.EXPENSE, activeAccounts.first())) },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                    ) { Text("Add expense") }
                }
            }
        }
    } else {
        TransactionsSummaryCard(
            entries = filtered,
            accountsById = accountsById,
            balancesHidden = balancesHidden,
            typeFilter = filterState.type,
        )
        val categoryNodes = remember(categories) {
            categories.associate {
                it.id to CategoryNode(it.id, it.name, it.parentId, it.includeInTotals, it.isArchived)
            }
        }
        val dayFormat = remember { SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()) }
        val grouped = remember(filtered) {
            filtered.groupBy { dayFormat.format(Date(it.createdAt)) }
        }
        for ((dayLabel, dayEntries) in grouped) {
            val dayNetByCurrency = remember(dayEntries, accountsById) {
                dayEntries.filter { !it.isTransfer }.groupBy { accountsById[it.accountId]?.currency ?: "USD" }
                    .mapValues { (_, list) -> list.sumOf { if (it.isExpense) -it.amountMinor else it.amountMinor } }
            }
            LedgerCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("$dayLabel · ${dayEntries.size}", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    if (dayNetByCurrency.size == 1) {
                        val (cur, net) = dayNetByCurrency.entries.single()
                        val sign = if (net > 0L) "+" else ""
                        TabularAmountText(
                            if (balancesHidden) "••••" else "$sign${formatCurrencyAmount(net, cur)}",
                            if (net >= 0L) colors.positive else colors.expense,
                            fontSize = 12.sp,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                dayEntries.forEachIndexed { index, entry ->
                    if (index > 0) HorizontalDivider(color = colors.divider)
                    val path = entry.categoryId?.let { LedgerCategories.path(it, categoryNodes) }
                    if (selectionMode) {
                        val isChecked = entry.id in selectedIds
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                selectedIds = if (isChecked) selectedIds - entry.id else selectedIds + entry.id
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.Checkbox(
                                checked = isChecked,
                                onCheckedChange = { checked ->
                                    selectedIds = if (checked) selectedIds + entry.id else selectedIds - entry.id
                                },
                            )
                            Box(Modifier.weight(1f)) {
                                EntryRow(entry, accountsById[entry.accountId], balancesHidden, categoryPath = path) {
                                    selectedIds = if (isChecked) selectedIds - entry.id else selectedIds + entry.id
                                }
                            }
                        }
                    } else {
                        EntryRow(entry, accountsById[entry.accountId], balancesHidden, categoryPath = path) {
                            onOpenEditor(Editor(EditorMode.EDIT_ENTRY, accountsById[entry.accountId], entry))
                        }
                    }
                }
            }
        }
    }
    if (showBulkCategoryDialog) {
        var pickedCategoryId by remember { mutableStateOf<String?>(null) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showBulkCategoryDialog = false },
            title = { Text("Set category for ${selectedIds.size} entries") },
            text = {
                CategoryBreadcrumbPickerField(
                    label = "Category",
                    categories = categories,
                    selectedCategoryId = pickedCategoryId,
                    allowNone = true,
                    onSelect = { pickedCategoryId = it },
                )
            },
            confirmButton = {
                Button(onClick = {
                    onBulkSetCategory(selectedIds, pickedCategoryId)
                    showBulkCategoryDialog = false
                    selectionMode = false
                    selectedIds = emptySet()
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { showBulkCategoryDialog = false }) { Text("Cancel") } },
        )
    }
    if (confirmBulkDelete) {
        LedgerConfirmDialog(
            title = "Delete ${selectedIds.size} transactions?",
            body = "Linked loan, savings, and asset trade entries will be skipped.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = {
                onBulkDeleteEntries(selectedIds)
                confirmBulkDelete = false
                selectionMode = false
                selectedIds = emptySet()
            },
            onDismiss = { confirmBulkDelete = false },
        )
    }
    if (showFilterSheet) {
        TransactionFilterSheet(
            state = filterState,
            accounts = accounts,
            categories = categories,
            dismiss = { showFilterSheet = false },
            onApply = { updated ->
                filterState = updated
                showFilterSheet = false
            },
        )
    }
}

@Composable
private fun AccountsTab(
    snapshot: LedgerSnapshot,
    accounts: List<LedgerAccount>,
    activeAccounts: List<LedgerAccount>,
    balances: Map<String, Long>,
    balancesHidden: Boolean,
    onOpenAccount: (LedgerAccount) -> Unit,
    onOpenEditor: (Editor) -> Unit,
) {
    val colors = LocalLedgerColors.current
    if (accounts.isEmpty()) {
        EmptyLedgerCard(onAddAccount = { onOpenEditor(Editor(EditorMode.ACCOUNT)) })
        return
    }
    var overviewExpanded by rememberSaveable { mutableStateOf(true) }
    var archivedExpanded by rememberSaveable { mutableStateOf(false) }
    val archivedAccounts = remember(accounts) { accounts.filter { it.isArchived } }
    val typeOrder = listOf("cash", "bankAccount", "physicalAsset", "investment", "loan")

    // Collapsible Account Overview (matching iOS AccountsView)
    LedgerCard {
        Row(
            Modifier.fillMaxWidth().clickable { overviewExpanded = !overviewExpanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("Account overview", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("${activeAccounts.size} active · ${archivedAccounts.size} archived", color = colors.textSecondary, fontSize = 12.sp)
            }
            Text(if (overviewExpanded) "Hide" else "Show", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        if (overviewExpanded) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = colors.divider)
            Spacer(Modifier.height(10.dp))
            Text("By type", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            for (type in typeOrder) {
                val ofType = activeAccounts.filter { it.type == type }
                if (ofType.isEmpty()) continue
                val byCurrency = ofType.groupBy { it.currency }.mapNotNull { (code, list) ->
                    val sum = LedgerTotals.sumMinorUnits(list.map { acc ->
                        accountEstimatedValueMinor(acc, balances[acc.id] ?: acc.openingMinor, snapshot)
                    }) ?: return@mapNotNull null
                    formatCurrencyAmount(sum, code, balancesHidden)
                }.joinToString(" · ")
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${accountTypeLabel(type)} (${ofType.size})", color = colors.textPrimary, fontSize = 13.sp)
                    Text(byCurrency, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    IncludedBalancesCard(snapshot = snapshot, accounts = accounts, balances = balances, balancesHidden = balancesHidden)

    // Net worth by currency (Assets / Liabilities / Net worth)
    val netWorthByCurrency = remember(activeAccounts, balances, snapshot) {
        activeAccounts.groupBy { it.currency }.mapValues { (_, list) ->
            var assets = 0L
            var liabilities = 0L
            list.forEach { acc ->
                val v = accountEstimatedValueMinor(acc, balances[acc.id] ?: acc.openingMinor, snapshot)
                if (v >= 0L) assets += v else liabilities += -v
            }
            Triple(assets, liabilities, assets - liabilities)
        }
    }
    if (netWorthByCurrency.isNotEmpty()) {
        LedgerCard {
            Text("Net worth by currency", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            netWorthByCurrency.entries.forEachIndexed { index, (cur, triple) ->
                if (index > 0) HorizontalDivider(color = colors.divider)
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(cur, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MetricColumn("Assets", formatCurrencyAmount(triple.first, cur, balancesHidden), colors.positive)
                        MetricColumn("Liabilities", formatCurrencyAmount(triple.second, cur, balancesHidden), colors.expense, Alignment.CenterHorizontally)
                        MetricColumn("Net worth", formatCurrencyAmount(triple.third, cur, balancesHidden), if (triple.third >= 0L) colors.textPrimary else colors.expense, Alignment.End)
                    }
                }
            }
        }
    }

    // Grouped by Account Type (matching iOS AccountsView)
    for (type in typeOrder) {
        val grouped = activeAccounts.filter { it.type == type }
        if (grouped.isEmpty()) continue
        LedgerCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(accountTypeLabel(type), color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("${grouped.size}", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(4.dp))
            grouped.forEachIndexed { index, account ->
                if (index > 0) HorizontalDivider(color = colors.divider)
                val recorded = balances[account.id] ?: account.openingMinor
                val valued = accountEstimatedValueMinor(account, recorded, snapshot)
                val gain = accountTotalGainLossMinor(account, recorded, snapshot)
                val meta = buildList {
                    add(account.currency)
                    if (account.type == "physicalAsset") {
                        add(account.effectivePhysicalSubtype(snapshot).replaceFirstChar { it.uppercase() })
                    }
                    if (!account.includeInTotals) add("Excluded")
                }.joinToString(" · ")
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenAccount(account) }.padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(account.name, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(meta, color = colors.textSecondary, fontSize = 12.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        TabularAmountText(
                            formatCurrencyAmount(valued, account.currency, balancesHidden),
                            colors.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (gain != null && (account.type == "physicalAsset" || account.type == "investment")) {
                            val sign = if (gain > 0L) "+" else ""
                            Text(
                                if (balancesHidden) "••••" else "$sign${formatCurrencyAmount(gain, account.currency)}",
                                color = if (gain >= 0L) colors.positive else colors.expense,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }

    if (archivedAccounts.isNotEmpty()) {
        LedgerCard {
            Row(
                Modifier.fillMaxWidth().clickable { archivedExpanded = !archivedExpanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Archived accounts (${archivedAccounts.size})", color = colors.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(if (archivedExpanded) "Hide" else "Show", color = colors.accent, fontSize = 13.sp)
            }
            if (archivedExpanded) {
                Spacer(Modifier.height(6.dp))
                archivedAccounts.forEachIndexed { index, account ->
                    if (index > 0) HorizontalDivider(color = colors.divider)
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenAccount(account) }.padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(account.name, color = colors.textSecondary, fontSize = 14.sp)
                        Text(
                            formatCurrencyAmount(balances[account.id] ?: account.openingMinor, account.currency, balancesHidden),
                            color = colors.textSecondary,
                            fontSize = 14.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreSubscreen(
    destination: MoreDestination,
    snapshot: LedgerSnapshot,
    balances: Map<String, Long>,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
    appearanceMode: AppearanceMode,
    appLockEnabled: Boolean,
    onSetAppearance: (AppearanceMode) -> Unit,
    onOpenAppLock: () -> Unit,
    onImportBackupJson: suspend (String) -> String,
    onMergeBackupJson: suspend (String) -> String = onImportBackupJson,
    onEraseLedger: () -> Unit,
    onAddCategory: (String, String?, Boolean) -> Unit,
    onSaveCategory: (String?, String, String?, Boolean, String) -> Unit,
    onSetCategoryArchived: (LedgerCategoryEntity, Boolean) -> Unit,
    onToggleCategoryInclude: (CategoryUiItem) -> Unit,
    onDeleteCategory: (CategoryUiItem) -> Unit,
    onAddBudget: (String, String, Long, Int, Boolean) -> Unit,
    onDeleteBudget: (BudgetUiItem) -> Unit,
    loanActions: LoanActions,
    onSaveExchangeRate: (String, String, String) -> Unit,
    onDeleteExchangeRate: (ExchangeRateUiItem) -> Unit,
    onAddSavingsGoal: (String?, String, String, Long, Long?) -> Unit,
    onContributeSavingsGoal: (SavingsGoalUiItem, Long, String?) -> Unit,
    onDeleteSavingsGoal: (SavingsGoalUiItem) -> Unit,
    onAddSchedule: (LedgerScheduleEntity) -> Unit,
    onToggleSchedule: (LedgerScheduleEntity) -> Unit,
    onRunScheduleNow: (LedgerScheduleEntity) -> Unit,
    onSkipScheduleNext: (LedgerScheduleEntity) -> Unit,
    onDeleteSchedule: (LedgerScheduleEntity) -> Unit,
    onAddTemplate: (LedgerTemplateEntity) -> Unit,
    onUseTemplate: (TemplateUiItem) -> Unit,
    onDeleteTemplate: (TemplateUiItem) -> Unit,
    onBulkDeleteEntries: (Set<String>) -> Unit = {},
    onBulkSetCategory: (Set<String>, String?) -> Unit = { _, _ -> },
) {
    val categoryNodes = remember(snapshot.categories) {
        snapshot.categories.associate {
            it.id to CategoryNode(it.id, it.name, it.parentId, it.includeInTotals, it.isArchived)
        }
    }
    val categoryItems = remember(snapshot.categories, categoryNodes) {
        snapshot.categories.map {
            CategoryUiItem(it.id, it.name, LedgerCategories.path(it.id, categoryNodes), it.includeInTotals, it.isArchived)
        }
    }
    when (destination) {
        MoreDestination.SAVINGS_GOALS -> {
            val goalItems = remember(snapshot.savingsGoals) {
                snapshot.savingsGoals.map { SavingsGoalUiItem(it.id, it.name, it.currency, it.targetMinor, it.savedMinor, it.targetDate) }
            }
            SavingsGoalsScreen(goalItems, snapshot, balancesHidden, onAddSavingsGoal, onContributeSavingsGoal, onDeleteSavingsGoal)
        }
        MoreDestination.SCHEDULED -> {
            ScheduledMainScreen(
                snapshot = snapshot,
                accountsById = accountsById,
                categoryNodes = categoryNodes,
                balancesHidden = balancesHidden,
                onSave = onAddSchedule,
                onToggle = onToggleSchedule,
                onRunNow = onRunScheduleNow,
                onSkipNext = onSkipScheduleNext,
                onDelete = onDeleteSchedule,
            )
        }
        MoreDestination.TEMPLATES -> {
            val templateItems = remember(snapshot.templates, accountsById, categoryNodes) {
                snapshot.templates.map { t ->
                    val acc = accountsById[t.accountId]
                    TemplateUiItem(
                        id = t.id,
                        name = t.name,
                        accountId = t.accountId,
                        accountName = acc?.name ?: "Account",
                        currency = acc?.currency ?: "USD",
                        amountMinor = t.amountMinor,
                        isExpense = t.isExpense,
                        note = t.note,
                        categoryId = t.categoryId,
                        categoryPath = t.categoryId?.let { LedgerCategories.path(it, categoryNodes) },
                    )
                }
            }
            TemplatesScreen(
                items = templateItems,
                accounts = snapshot.accounts.filter { !it.isArchived },
                categories = snapshot.categories,
                balancesHidden = balancesHidden,
                onAdd = onAddTemplate,
                onUse = onUseTemplate,
                onDelete = onDeleteTemplate,
            )
        }
        MoreDestination.IMPORT_BACKUP -> {
            ImportBackupScreen(snapshot, onImportBackupJson, onMergeBackupJson, onEraseLedger)
        }
        MoreDestination.CATEGORIES -> CategoriesMainScreen(
            categories = snapshot.categories,
            categoryNodes = categoryNodes,
            onSaveCategory = onSaveCategory,
            onSetArchived = onSetCategoryArchived,
            onDeleteCategory = onDeleteCategory,
        )
        MoreDestination.BUDGETS -> {
            var selected by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
            val month = YearMonth.parse(selected)
            val earliestMonth = remember(snapshot.budgets, snapshot.budgetHistory) {
                val keys = buildList {
                    snapshot.budgets.filter { it.startMonth > 0 }.forEach { add(it.startMonth) }
                    snapshot.budgetHistory.forEach { add(it.month) }
                }
                val minKey = keys.minOrNull()
                if (minKey != null && minKey > 190000) YearMonth.of(minKey / 100, (minKey % 100).coerceIn(1, 12)) else YearMonth.now()
            }
            val items = remember(snapshot, month) { snapshot.monthlyBudgets(month.monthKey(), accountsById, categoryNodes) }
            BudgetsScreen(
                items = items,
                categories = categoryItems,
                balancesHidden = balancesHidden,
                month = month,
                earliestMonth = earliestMonth,
                onMonth = { selected = it.toString() },
                onAdd = onAddBudget,
                onDelete = onDeleteBudget,
            )
        }
        MoreDestination.LOANS -> {
            LoansMainScreen(
                snapshot = snapshot,
                balancesHidden = balancesHidden,
                onOpenAddLoan = loanActions.onOpenAddLoan,
                onEditLoan = loanActions.onEditLoan,
                onAddPerson = loanActions.onAddPerson,
                onRenamePerson = loanActions.onRenamePerson,
                onMergePerson = loanActions.onMergePerson,
                onDeletePerson = loanActions.onDeletePerson,
                onRecordPayment = loanActions.onRecordPayment,
                onRemovePayment = loanActions.onRemovePayment,
                onSettlePerson = loanActions.onSettlePerson,
                onUndoSettlement = loanActions.onUndoSettlement,
                onResolveLoan = loanActions.onResolveLoan,
                onResolvePersonAll = loanActions.onResolvePersonAll,
                onDeleteLoan = loanActions.onDeleteLoan,
            )
        }
        MoreDestination.EXCHANGE_RATES -> {
            val rateItems = remember(snapshot.exchangeRates) {
                snapshot.exchangeRates.map { ExchangeRateUiItem(it.id, it.baseCurrency, it.quoteCurrency, it.rateText) }
            }
            ExchangeRatesMainScreen(rateItems, onSaveExchangeRate, onDeleteExchangeRate)
        }
        MoreDestination.METRICS -> {
            MetricsScreen(snapshot.accounts, snapshot.entries, balances, categoryNodes, balancesHidden, snapshot.exchangeRates)
        }
        MoreDestination.SETTINGS -> {
            SettingsScreen(
                appearanceMode = appearanceMode,
                appLockEnabled = appLockEnabled,
                onSetAppearance = onSetAppearance,
                onOpenAppLock = onOpenAppLock,
            )
        }
    }
}

@Composable
private fun MoreTab(
    appearanceMode: AppearanceMode,
    appLockEnabled: Boolean,
    onSetAppearance: (AppearanceMode) -> Unit,
    onOpenAppLock: () -> Unit,
    onOpenDestination: (MoreDestination) -> Unit,
) {
    MoreInteractiveSection(
        "Planning",
        listOf(
            "Savings goals" to MoreDestination.SAVINGS_GOALS,
            "Loans" to MoreDestination.LOANS,
            "Budgets" to MoreDestination.BUDGETS,
            "Scheduled & subscriptions" to MoreDestination.SCHEDULED,
        ),
        onOpenDestination,
    )
    MoreInteractiveSection("Insights", listOf("Metrics" to MoreDestination.METRICS), onOpenDestination)
    MoreInteractiveSection(
        "Management",
        listOf(
            "Templates" to MoreDestination.TEMPLATES,
            "Categories" to MoreDestination.CATEGORIES,
            "Exchange rates" to MoreDestination.EXCHANGE_RATES,
            "Import & Backup" to MoreDestination.IMPORT_BACKUP,
        ),
        onOpenDestination,
    )
    MoreInteractiveSection(
        "Preferences",
        listOf(
            "Settings (${appearanceMode.label} · Lock ${if (appLockEnabled) "On" else "Off"})" to MoreDestination.SETTINGS,
        ),
        onOpenDestination,
    )
}

@Composable
private fun MoreInteractiveSection(
    title: String,
    items: List<Pair<String, MoreDestination?>>,
    onOpen: (MoreDestination) -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text(title, color = colors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        items.forEachIndexed { index, (label, destination) ->
            if (index > 0) HorizontalDivider(color = colors.divider)
            val rowModifier = if (destination != null) {
                Modifier.fillMaxWidth().clickable { onOpen(destination) }.padding(vertical = 10.dp)
            } else {
                Modifier.fillMaxWidth().padding(vertical = 10.dp)
            }
            Row(rowModifier, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                if (destination != null) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = colors.textSecondary,
                    )
                } else {
                    Text("Planned", color = colors.textSecondary, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun ChecklistRow(label: String, done: Boolean, onClick: () -> Unit) {
    val colors = LocalLedgerColors.current
    Row(
        modifier = Modifier.fillMaxWidth().clickable(enabled = !done, onClick = onClick).padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (done) colors.textSecondary else colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = if (done) FontWeight.Normal else FontWeight.Medium,
        )
        Text(
            text = if (done) "Done" else "Start",
            color = if (done) colors.positive else colors.accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun EmptyLedgerCard(onAddAccount: () -> Unit) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Start with your first account", color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                "Add a cash or bank account in USD, EUR, or LBP to track balances offline.",
                color = colors.textSecondary,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onAddAccount,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = Color.White),
            ) { Text("Add your first account") }
        }
    }
}

private fun currencyName(code: String): String = when (code) {
    "USD" -> "US Dollar"
    "EUR" -> "Euro"
    "LBP" -> "Lebanese Pound"
    else -> code
}
