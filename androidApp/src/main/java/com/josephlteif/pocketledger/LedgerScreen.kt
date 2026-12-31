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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import com.josephlteif.pocketledger.shared.AnalyticsMovement
import com.josephlteif.pocketledger.shared.BudgetSummaryMetrics
import java.time.YearMonth
import java.time.LocalDate
import java.time.ZoneId
import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.LedgerCategories
import com.josephlteif.pocketledger.shared.LedgerLoans
import com.josephlteif.pocketledger.shared.LedgerPresentation
import com.josephlteif.pocketledger.shared.LedgerSnapshotsEngine
import com.josephlteif.pocketledger.shared.LedgerTotals
import com.josephlteif.pocketledger.shared.LoanDirection
import com.josephlteif.pocketledger.shared.LoanRecord
import com.josephlteif.pocketledger.shared.LedgerTransactionKind
import com.josephlteif.pocketledger.shared.ScheduledProjectionChange
import com.josephlteif.pocketledger.shared.ScheduledProjectionResult
import com.josephlteif.pocketledger.shared.ScheduledCurrencyShortfall
import com.josephlteif.pocketledger.shared.SnapshotAttentionCounts
import com.josephlteif.pocketledger.shared.SnapshotCurrencyTotal
import com.josephlteif.pocketledger.shared.SnapshotScheduleStatus
import com.josephlteif.pocketledger.shared.SnapshotTransaction
import com.josephlteif.pocketledger.shared.TransactionFilterCandidate
import com.josephlteif.pocketledger.shared.TransactionFilterCriteria
import com.josephlteif.pocketledger.shared.TransactionFilterKind
import com.josephlteif.pocketledger.shared.TransactionQuickFilterKind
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
    reminderTarget: String?,
    onReminderHandled: () -> Unit,
    receiptInput: ReceiptInput,
    command: String?,
    onCommandHandled: () -> Unit,
    onVoice: () -> Unit,
    snapshot: LedgerSnapshot,
    balances: Map<String, Long>,
    balancesHidden: Boolean,
    appearanceMode: AppearanceMode,
    appLockEnabled: Boolean,
    enabledHomeWidgets: List<HomeWidget>,
    deletedForUndo: String?,
    onTogglePrivacy: () -> Unit,
    onSetAppearance: (AppearanceMode) -> Unit,
    onSetAppLockPin: (String?, Boolean) -> Unit,
    onVerifyCurrentPin: (String) -> Boolean = { true },
    onUpdateHomeWidgets: (List<HomeWidget>) -> Unit,
    loanActions: LoanActions,
    hasRecovery: Boolean,
    onBackup: suspend (BackupAction) -> String,
    onImportStatementRows: suspend (List<PreparedImportRow>, Boolean) -> String = { _, _ -> "Statement import unavailable." },
    onSaveScannedBill: (LedgerAccount, Long, String, String?, LedgerReceiptEntity?) -> Unit,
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
    onAddSavingsGoal: (String?, String, String, Long, Long?, Long) -> Unit,
    onContributeSavingsGoal: (SavingsGoalUiItem, Long, String?) -> Unit,
    onDeleteSavingsGoal: (SavingsGoalUiItem) -> Unit,
    onAddSchedule: (LedgerScheduleEntity) -> Unit,
    onToggleSchedule: (LedgerScheduleEntity) -> Unit,
    onRunScheduleNow: (LedgerScheduleEntity) -> Unit,
    canUndoSchedule: Boolean = false,
    onUndoSchedule: () -> Unit = {},
    onDismissScheduleUndo: () -> Unit = {},
    onSkipScheduleNext: (LedgerScheduleEntity) -> Unit,
    onDeleteSchedule: (LedgerScheduleEntity) -> Unit,
    onAddTemplate: (LedgerTemplateEntity) -> Unit,
    onUseTemplate: (TemplateUiItem) -> Unit,
    onDeleteTemplate: (TemplateUiItem) -> Unit,
    onBulkDeleteEntries: (Set<String>) -> Unit = {},
    onBulkSetCategory: (Set<String>, String?) -> Unit = { _, _ -> },
    onBulkSetAccount: (Set<String>, String, (Set<String>) -> Unit) -> Unit,
    onOpenSetupGuide: () -> Unit = {},
    pro: ProEntitlementManager? = null,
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
    var showBillScanner by remember { mutableStateOf(false) }
    var pendingTxCategoryId by rememberSaveable { mutableStateOf<String?>(null) }

    val accountsById = remember(accounts) { accounts.associateBy { it.id } }
    val activeAccounts = remember(accounts) { accounts.filter { !it.isArchived } }
    val detailAccount = detailAccountId?.let { accountsById[it] }
    val inSubscreen = detailAccount != null || moreDestination != null
    val hasTransferPair = remember(activeAccounts) { activeAccounts.size >= 2 }
    androidx.activity.compose.BackHandler(enabled = inSubscreen || selectedTab != LedgerTab.HOME) {
        when {
            detailAccountId != null -> detailAccountId = null
            moreDestination != null -> moreDestination = null
            selectedTab != LedgerTab.HOME -> selectedTab = LedgerTab.HOME
        }
    }
    androidx.compose.runtime.LaunchedEffect(reminderTarget) {
        val target = reminderTarget ?: return@LaunchedEffect
        detailAccountId = null
        when {
            target.startsWith("loan:") -> moreDestination = MoreDestination.LOANS
            target.startsWith("schedule:") -> moreDestination = MoreDestination.SCHEDULED
            else -> {
                moreDestination = null
                selectedTab = LedgerTab.TRANSACTIONS
                onReminderHandled()
            }
        }
    }
    var searchTerm by rememberSaveable { mutableStateOf("") }
    var answer by remember { mutableStateOf<LedgerAnswer?>(null) }
    answer?.let { result ->
        QueryResultDialog(result, balancesHidden) { answer = null }
    }
    androidx.compose.runtime.LaunchedEffect(command) {
        val phrase = command?.trim()?.lowercase() ?: return@LaunchedEffect
        onCommandHandled()
        val words = phrase.split(Regex("\\s+"))
        when {
            phrase.startsWith("search") -> {
                searchTerm = phrase.removePrefix("search").trim()
                selectedTab = LedgerTab.SEARCH
            }
            ("expense" in words || "income" in words || "transfer" in words) &&
                ("add" in words || "record" in words || "log" in words || words.first() in listOf("expense", "income", "transfer")) -> {
                val mode = when {
                    "transfer" in words -> EditorMode.TRANSFER
                    "income" in words -> EditorMode.INCOME
                    else -> EditorMode.EXPENSE
                }
                val amount = Regex("""\d+(?:[.,]\d+)*""").find(phrase)?.value.orEmpty()
                val account = activeAccounts.filter { " ${it.name.lowercase()} " in " $phrase " }
                    .maxByOrNull { it.name.length } ?: activeAccounts.firstOrNull()
                onOpenEditor(if (account == null) Editor() else Editor(mode, account, draftAmount = amount))
            }
            "metrics" in phrase -> moreDestination = MoreDestination.METRICS
            phrase.startsWith("open ") -> when {
                "budget" in phrase -> moreDestination = MoreDestination.BUDGETS
                "loan" in phrase -> moreDestination = MoreDestination.LOANS
                "saving" in phrase || "goal" in phrase -> moreDestination = MoreDestination.SAVINGS_GOALS
                "upcoming" in phrase || "schedule" in phrase -> moreDestination = MoreDestination.SCHEDULED
                "categor" in phrase -> moreDestination = MoreDestination.CATEGORIES
                "spending" in phrase -> moreDestination = MoreDestination.METRICS
                "transaction" in phrase || "history" in phrase -> selectedTab = LedgerTab.TRANSACTIONS
                else -> selectedTab = LedgerTab.ACCOUNTS
            }
            else -> {
                answer = snapshot.answerQuery(phrase, balances)
                if (answer == null) {
                    searchTerm = phrase
                    selectedTab = LedgerTab.SEARCH
                }
            }
        }
    }

    Scaffold(
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
                navigationIcon = {
                    if (inSubscreen) {
                        IconButton(onClick = { detailAccountId = null; moreDestination = null }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = colors.textPrimary,
                            )
                        }
                    }
                },
                title = {
                    Column {
                        Text(
                            detailAccount?.name ?: moreDestination?.title
                                ?: if (selectedTab == LedgerTab.HOME) "Pocket Ledger" else selectedTab.label,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (inSubscreen) 20.sp else 24.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!inSubscreen && selectedTab == LedgerTab.HOME) {
                            val today = remember { capitalizeDateText(SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(Date())) }
                            Text(today, color = colors.textSecondary, fontSize = 13.sp)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onTogglePrivacy) {
                        Icon(
                            if (balancesHidden) LedgerIcons.Eye else LedgerIcons.EyeOff,
                            contentDescription = if (balancesHidden) "Show balances" else "Hide balances",
                            tint = colors.accent,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    if (!inSubscreen && selectedTab == LedgerTab.HOME) {
                        IconButton(onClick = { showCustomizeHome = true }) {
                            Icon(
                                LedgerIcons.Sliders,
                                contentDescription = "Customize Home",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    }
                    if (detailAccount != null) {
                        IconButton(onClick = { onOpenEditor(Editor(EditorMode.EDIT_ACCOUNT, detailAccount)) }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit account", tint = colors.textPrimary)
                        }
                    } else if (!inSubscreen && selectedTab == LedgerTab.ACCOUNTS) {
                        IconButton(onClick = { onOpenEditor(Editor(EditorMode.ACCOUNT)) }) {
                            Icon(Icons.Filled.Add, contentDescription = "Add account", tint = colors.accent)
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
                                onScanBill = {
                                    showAddMenu = false
                                    showBillScanner = true
                                },
                                onOpenScheduled = {
                                    showAddMenu = false
                                    moreDestination = MoreDestination.SCHEDULED
                                },
                                onOpenTemplates = {
                                    showAddMenu = false
                                    moreDestination = MoreDestination.TEMPLATES
                                },
                                recentTemplates = snapshot.templates.take(3),
                                onUseRecentTemplate = { template ->
                                    showAddMenu = false
                                    val acc = accountsById[template.accountId]
                                    onUseTemplate(
                                        TemplateUiItem(
                                            id = template.id,
                                            name = template.name,
                                            movementsJson = template.movementsJson,
                                            accountId = template.accountId,
                                            accountName = acc?.name ?: "Account",
                                            currency = acc?.currency ?: "USD",
                                            amountMinor = template.amountMinor,
                                            isExpense = template.isExpense,
                                            note = template.note,
                                            categoryId = template.categoryId,
                                        ),
                                    )
                                },
                                onVoice = {
                                    showAddMenu = false
                                    onVoice()
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column {
                if (canUndoSchedule) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Scheduled entry recorded", Modifier.weight(1f).padding(start = 16.dp), color = colors.textPrimary)
                        androidx.compose.material3.TextButton(onClick = onUndoSchedule) { Text("Undo") }
                        androidx.compose.material3.TextButton(onClick = onDismissScheduleUndo) { Text("Dismiss") }
                    }
                }
                if (deletedForUndo != null) {
                    UndoDeleteBanner(deletedForUndo, onUndo = onUndoDelete, onDismiss = onDismissUndo)
                }
                HorizontalDivider(color = colors.divider)
                NavigationBar(
                    containerColor = colors.surface,
                    tonalElevation = 0.dp,
                ) {
                    for (tab in LedgerTab.entries) {
                        NavigationBarItem(
                            selected = !inSubscreen && selectedTab == tab,
                            onClick = {
                                detailAccountId = null
                                moreDestination = null
                                selectedTab = tab
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label, modifier = Modifier.size(22.dp)) },
                            label = { Text(tab.label, maxLines = 1, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = colors.accent,
                                selectedTextColor = colors.accent,
                                indicatorColor = colors.accent.copy(alpha = 0.16f),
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
                    reminderTarget = reminderTarget,
                    onReminderHandled = onReminderHandled,
                    destination = moreDestination!!,
                    snapshot = snapshot,
                    balances = balances,
                    accountsById = accountsById,
                    balancesHidden = balancesHidden,
                    appearanceMode = appearanceMode,
                    appLockEnabled = appLockEnabled,
                    onSetAppearance = onSetAppearance,
                    pro = pro,
                    onOpenAppLock = { showAppLockDialog = true },
                    hasRecovery = hasRecovery,
                    onBackup = onBackup,
                    onImportStatementRows = onImportStatementRows,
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
                    onViewCategoryTransactions = { catId ->
                        pendingTxCategoryId = catId
                        moreDestination = null
                        selectedTab = LedgerTab.TRANSACTIONS
                    },
                    onOpenDestination = { moreDestination = it },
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
                        initialCategoryId = pendingTxCategoryId,
                        onConsumeInitialCategory = { pendingTxCategoryId = null },
                        onOpenEditor = onOpenEditor,
                        onBulkDeleteEntries = onBulkDeleteEntries,
                        onBulkSetCategory = onBulkSetCategory,
                        onBulkSetAccount = onBulkSetAccount,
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
                        pro = pro,
                        onOpenAppLock = { showAppLockDialog = true },
                        onOpenDestination = { moreDestination = it },
                        onReviewAttention = { selectedTab = LedgerTab.HOME },
                        onOpenSetupGuide = onOpenSetupGuide,
                    )
                    LedgerTab.SEARCH -> GlobalSearchTab(
                        initialQuery = searchTerm,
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
    if (showBillScanner || receiptInput.image != null || receiptInput.error != null) {
        BillScannerSheet(
            input = receiptInput,
            accounts = accounts,
            categories = snapshot.categories,
            onDismiss = { showBillScanner = false; receiptInput.clear() },
            onSaveExpense = onSaveScannedBill,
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
    onScanBill: () -> Unit = {},
    onOpenScheduled: () -> Unit = {},
    onOpenTemplates: () -> Unit = {},
    recentTemplates: List<LedgerTemplateEntity> = emptyList(),
    onUseRecentTemplate: (LedgerTemplateEntity) -> Unit = {},
    onVoice: () -> Unit = {},
) {
    val colors = LocalLedgerColors.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = colors.surface) {
        if (hasAccounts) {
            Text(
                "Add transaction",
                color = colors.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
            DropdownMenuItem(
                leadingIcon = { Icon(LedgerIcons.Tag, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
                text = { Text("Expense") },
                onClick = { onAction(EditorMode.EXPENSE) },
            )
            DropdownMenuItem(
                leadingIcon = { Icon(LedgerIcons.ArrowDownLeft, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
                text = { Text("Income") },
                onClick = { onAction(EditorMode.INCOME) },
            )
            if (hasTransferPair) {
                DropdownMenuItem(
                    leadingIcon = { Icon(LedgerIcons.SwapHoriz, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
                    text = { Text("Transfer") },
                    onClick = { onAction(EditorMode.TRANSFER) },
                )
            }
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
                text = { Text("Scan bill") },
                onClick = onScanBill,
            )
            HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 4.dp))
        }
        Text(
            "More entries",
            color = colors.textSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
        DropdownMenuItem(
            leadingIcon = { Icon(LedgerIcons.Cash, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
            text = { Text("Loan") },
            onClick = { onAction(EditorMode.LOAN) },
        )
        DropdownMenuItem(
            leadingIcon = { Icon(LedgerIcons.Diamond, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
            text = { Text("Physical asset purchase") },
            onClick = { onAction(EditorMode.PHYSICAL_ASSET) },
        )
        DropdownMenuItem(
            leadingIcon = { Icon(LedgerIcons.TrendUp, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
            text = { Text("Investment purchase") },
            onClick = { onAction(EditorMode.INVESTMENT_PURCHASE) },
        )
        DropdownMenuItem(
            leadingIcon = { Icon(Icons.Filled.DateRange, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
            text = { Text("Scheduled") },
            onClick = onOpenScheduled,
        )
        DropdownMenuItem(
            leadingIcon = { Icon(Icons.Filled.AccountBox, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
            text = { Text("Templates") },
            onClick = onOpenTemplates,
        )
        if (recentTemplates.isNotEmpty()) {
            HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 4.dp))
            Text(
                "Recent templates",
                color = colors.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
            recentTemplates.forEach { template ->
                DropdownMenuItem(
                    leadingIcon = { Icon(LedgerIcons.Tag, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(16.dp)) },
                    text = { Text(template.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = { onUseRecentTemplate(template) },
                )
            }
        }
        HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 4.dp))
        DropdownMenuItem(
            leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
            text = { Text("New account") },
            onClick = { onAction(EditorMode.ACCOUNT) },
        )
        DropdownMenuItem(
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp)) },
            text = { Text("Ask Pocket Ledger") },
            onClick = onVoice,
        )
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
    val today = remember { LocalDate.now() }
    val nowEpochMillis = remember(today) { System.currentTimeMillis().toDouble() }
    val categoryNodes = remember(snapshot.categories) {
        snapshot.categories.associate { it.id to CategoryNode(it.id, it.name, it.parentId, it.includeInTotals, it.isArchived) }
    }
    val budgetMetrics = remember(snapshot, accountsById, categoryNodes, today) {
        snapshot.monthlyBudgets(currentMonthKey(), accountsById, categoryNodes).mapNotNull { item ->
            item.monthlyLimit?.let { budgetSummaryMetricsForAndroid(item, YearMonth.from(today), today) }
        }
    }
    val attention = remember(snapshot, accountsById, budgetMetrics, nowEpochMillis) {
        dashboardAttentionCountsForAndroid(
            entries, accounts, snapshot.schedules, budgetMetrics,
            nowEpochMillis, nowEpochMillis + 30.0 * 24 * 60 * 60 * 1000,
        )
    }
    val scheduledProjection = remember(snapshot, accountsById, today) {
        scheduledProjectionForAndroid(snapshot.schedules, accountsById, snapshot.balances.orEmpty(), today)
    }
    val attentionLoansCount = remember(snapshot.loans, today) {
        snapshot.loans.count { val st = it.loanStatus(today); st == LoanStatus.OVERDUE || st == LoanStatus.DUE_SOON }
    }

    if (enabledWidgets.isEmpty()) {
        LedgerCard {
            Text("Your dashboard is empty", color = LocalLedgerColors.current.textPrimary, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onCustomizeHome) { Text("Choose widgets", color = LocalLedgerColors.current.accent) }
        }
        return
    }
    if (entries.isEmpty() || snapshot.budgets.isEmpty()) {
        LedgerCard {
            Text("First-week checklist", color = LocalLedgerColors.current.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            ChecklistRow("1. Create your first account", true) { onOpenEditor(Editor(EditorMode.ACCOUNT)) }
            ChecklistRow("2. Record your first transaction", entries.isNotEmpty()) {
                activeAccounts.firstOrNull()?.let { onOpenEditor(Editor(EditorMode.EXPENSE, it)) }
            }
            ChecklistRow("3. Set a monthly budget", snapshot.budgets.isNotEmpty(), onSeeBudgets)
        }
    }
    for (widget in enabledWidgets) {
        when (widget) {
            HomeWidget.ATTENTION -> DashboardAttentionCard(
                attention, attentionLoansCount, scheduledProjection.firstProjectedShortfalls,
                onSeeAllTransactions, onSeeBudgets, onSeeLoans, onSeeScheduled,
            )
            HomeWidget.BALANCE -> IncludedBalancesCard(snapshot = snapshot, accounts = accounts, balances = balances, balancesHidden = balancesHidden)
            HomeWidget.MONTH_SUMMARY -> ThisMonthSummaryCard(
                entries = remember(entries, snapshot.categories) {
                    entries.filter { LedgerCategories.isIncludedInTotals(it.categoryId, categoryNodes) }
                },
                accountsById = accountsById,
                categoryNodes = categoryNodes,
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
                categoryNodes = categoryNodes,
                balancesHidden = balancesHidden,
                onEntryClick = { entry -> onOpenEditor(Editor(EditorMode.EDIT_ENTRY, accountsById[entry.accountId], entry)) },
                onSeeAll = onSeeAllTransactions,
            )
            HomeWidget.PHYSICAL_ASSETS -> PhysicalAssetGainCard(
                snapshot = snapshot,
                accounts = activeAccounts,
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
                onAddLoan = { onOpenEditor(Editor(EditorMode.LOAN)) },
            )
            HomeWidget.CASH_FLOW -> ProjectedCashFlowHomeCard(
                projection = scheduledProjection,
                enabledScheduleCount = snapshot.schedules.count { it.isEnabled },
                balancesHidden = balancesHidden,
                onSeeScheduled = onSeeScheduled,
            )
            HomeWidget.STORAGE_STATUS -> StorageStatusHomeCard()
        }
    }
}

private data class DashboardAttentionItem(val label: String, val action: String, val onClick: () -> Unit)

private fun attentionCountLabel(count: Long, singular: String, plural: String): String =
    "$count ${if (count == 1L) singular else plural}"

private fun dashboardAttentionItems(
    counts: SnapshotAttentionCounts,
    loanCount: Int,
    shortfalls: List<ScheduledCurrencyShortfall>,
    onSeeTransactions: () -> Unit,
    onSeeBudgets: () -> Unit,
    onSeeLoans: () -> Unit,
    onSeeScheduled: () -> Unit,
): List<DashboardAttentionItem> = buildList {
    if (counts.uncategorizedExpenses > 0) add(DashboardAttentionItem(attentionCountLabel(counts.uncategorizedExpenses, "uncategorized expense", "uncategorized expenses"), "View", onSeeTransactions))
    if (counts.transfersNeedingReview > 0) add(DashboardAttentionItem(attentionCountLabel(counts.transfersNeedingReview, "transfer needs review", "transfers need review"), "Review", onSeeTransactions))
    if (counts.overdueSchedules > 0) add(DashboardAttentionItem(attentionCountLabel(counts.overdueSchedules, "schedule overdue", "schedules overdue"), "Review", onSeeScheduled))
    if (counts.pausedOverdueSchedules > 0) add(DashboardAttentionItem(attentionCountLabel(counts.pausedOverdueSchedules, "overdue schedule paused", "overdue schedules paused"), "Review", onSeeScheduled))
    if (counts.dueSchedules > 0) add(DashboardAttentionItem(attentionCountLabel(counts.dueSchedules, "schedule due in 30 days", "schedules due in 30 days"), "Review", onSeeScheduled))
    if (counts.overLimitBudgets > 0) add(DashboardAttentionItem(attentionCountLabel(counts.overLimitBudgets, "budget over or projected over", "budgets over or projected over"), "Review", onSeeBudgets))
    if (counts.projectedOverLimitBudgets > 0) add(DashboardAttentionItem(attentionCountLabel(counts.projectedOverLimitBudgets, "budget projected over limit", "budgets projected over limit"), "Review", onSeeBudgets))
    if (counts.nearLimitBudgets > 0) add(DashboardAttentionItem(attentionCountLabel(counts.nearLimitBudgets, "budget near its limit", "budgets near their limit"), "Review", onSeeBudgets))
    if (loanCount > 0) add(DashboardAttentionItem(attentionCountLabel(loanCount.toLong(), "loan due soon or overdue", "loans due soon or overdue"), "Review", onSeeLoans))
    shortfalls.forEach { shortfall ->
        add(DashboardAttentionItem("Projected ${shortfall.currency} shortfall by ${formatDashboardDate(shortfall.dateEpochMillis)}", "Review", onSeeScheduled))
    }
}

@Composable
private fun DashboardAttentionCard(
    counts: SnapshotAttentionCounts,
    loanCount: Int,
    shortfalls: List<ScheduledCurrencyShortfall>,
    onSeeTransactions: () -> Unit,
    onSeeBudgets: () -> Unit,
    onSeeLoans: () -> Unit,
    onSeeScheduled: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val items = dashboardAttentionItems(counts, loanCount, shortfalls, onSeeTransactions, onSeeBudgets, onSeeLoans, onSeeScheduled)
    if (items.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    LedgerCard {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(shape = CircleShape, color = colors.warning.copy(alpha = 0.18f), modifier = Modifier.size(38.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = colors.warning, modifier = Modifier.size(20.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                Text("Needs attention", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${items.size} ${if (items.size == 1) "area" else "areas"} to review",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                )
            }
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.textSecondary,
            )
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = colors.divider)
            Spacer(Modifier.height(6.dp))
            items.forEach { item -> DashboardAttentionRow(item) }
        }
    }
}

@Composable
private fun DashboardAttentionRow(item: DashboardAttentionItem) {
    val colors = LocalLedgerColors.current
    Row(Modifier.fillMaxWidth().clickable(onClick = item.onClick).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(item.label, color = colors.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(item.action, color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun formatDashboardDate(epochMillis: Double): String =
    capitalizeDateText(SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(epochMillis.toLong())))

internal fun dashboardAttentionCountsForAndroid(
    entries: List<LedgerEntry>,
    accounts: List<LedgerAccount>,
    schedules: List<LedgerScheduleEntity>,
    budgets: List<BudgetSummaryMetrics>,
    nowEpochMillis: Double,
    dueThroughEpochMillis: Double,
): SnapshotAttentionCounts {
    val accountsById = accounts.associateBy { it.id }
    return LedgerSnapshotsEngine.computeAttentionCounts(
        snapshotTransactionsForAttention(entries, accountsById),
        schedules.map(::snapshotScheduleStatusForAndroid), budgets, nowEpochMillis, dueThroughEpochMillis,
    )
}

internal fun snapshotTransactionsForAttention(
    entries: List<LedgerEntry>,
    accountsById: Map<String, LedgerAccount>,
): List<SnapshotTransaction> = entries.groupBy { it.transactionId ?: it.id }.map { (id, group) ->
    val transfer = group.any { it.isTransfer }
    val kind = if (transfer) "transfer" else if (group.first().isExpense) "expense" else "income"
    SnapshotTransaction(
        id = id,
        kind = kind,
        dateEpochMillis = group.maxOf { it.createdAt }.toDouble(),
        categoryId = group.firstOrNull { !it.categoryId.isNullOrBlank() }?.categoryId,
        outflows = group.filter { it.isExpense }.map { it.toAnalyticsMovement(accountsById[it.accountId]) },
        inflows = group.filter { !it.isExpense }.map { it.toAnalyticsMovement(accountsById[it.accountId]) },
    )
}

private fun LedgerEntry.toAnalyticsMovement(account: LedgerAccount?) = AnalyticsMovement(
    accountId = accountId,
    currency = account?.currency ?: "USD",
    minorUnits = amountMinor,
    includeInTotals = account?.let { it.includeInTotals && !it.isArchived } ?: false,
    categoryId = categoryId,
)

private fun snapshotScheduleStatusForAndroid(schedule: LedgerScheduleEntity): SnapshotScheduleStatus {
    val nextDate = LocalDate.of(schedule.nextYear, schedule.nextMonth, schedule.nextDay)
    val skippedDate = schedule.lastSkippedDate?.let {
        LocalDate.ofInstant(java.time.Instant.ofEpochMilli(it), ZoneId.systemDefault())
    }
    return SnapshotScheduleStatus(
        schedule.nextRunInstant().toEpochMilli().toDouble(), schedule.isEnabled, schedule.frequency.lowercase(),
        schedule.lastRunDate != null, skippedDate == nextDate,
    )
}

internal fun scheduledProjectionForAndroid(
    schedules: List<LedgerScheduleEntity>,
    accountsById: Map<String, LedgerAccount>,
    balances: Map<String, Long>,
    today: LocalDate,
): ScheduledProjectionResult {
    val availableBalances = accountsById.values.filter {
        !it.isArchived && it.includeInTotals && it.type != "physicalAsset"
    }.groupBy { it.currency }.map { (currency, accounts) ->
        SnapshotCurrencyTotal(currency, accounts.sumOf { balances[it.id] ?: 0L })
    }
    return LedgerSnapshotsEngine.computeScheduledProjections(
        scheduledProjectionChanges(schedules, accountsById, today), availableBalances,
    )
}

private fun scheduledProjectionChanges(
    schedules: List<LedgerScheduleEntity>,
    accountsById: Map<String, LedgerAccount>,
    today: LocalDate,
): List<ScheduledProjectionChange> = buildList {
    schedules.forEach { schedule ->
        if (!schedule.isEnabled) return@forEach
        val totals = linkedMapOf<String, Long>()
        for (leg in schedule.payments()) {
            val account = accountsById[leg.accountId] ?: continue
            if (account.isArchived || !account.includeInTotals || account.type == "physicalAsset") continue
            val amount = if (leg.isExpense) -leg.amountMinor else leg.amountMinor
            totals[account.currency] = (totals[account.currency] ?: 0L) + amount
        }
        scheduleProjectionDates(schedule, today).forEach { date ->
            totals.forEach { (currency, amount) ->
                if (amount != 0L) add(ScheduledProjectionChange(localDateEpochMillis(date), currency, amount))
            }
        }
    }
}

private fun scheduleProjectionDates(schedule: LedgerScheduleEntity, today: LocalDate): List<LocalDate> {
    var date = LocalDate.of(schedule.nextYear, schedule.nextMonth, schedule.nextDay).coerceAtLeast(today)
    val through = today.plusDays(30)
    return buildList {
        while (!date.isAfter(through)) {
            add(date)
            if (schedule.frequency.equals("ONCE", ignoreCase = true)) break
            val next = nextProjectedDate(schedule, date)
            if (next == date) break
            date = next
        }
    }
}

private fun nextProjectedDate(schedule: LedgerScheduleEntity, date: LocalDate): LocalDate = when (schedule.frequency.uppercase()) {
    "DAILY" -> date.plusDays(1)
    "WEEKLY" -> date.plusWeeks(1)
    "MONTHLY" -> date.plusMonths(1).let { next ->
        if (schedule.monthlyRule == "lastDayOfMonth") next.withDayOfMonth(next.lengthOfMonth())
        else next.withDayOfMonth(minOf(schedule.monthlyDay ?: schedule.nextDay, next.lengthOfMonth()))
    }
    "YEARLY" -> date.plusYears(1)
    else -> date
}

private fun localDateEpochMillis(date: LocalDate): Double =
    date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli().toDouble()

@Composable
private fun ThisMonthSummaryCard(
    entries: List<LedgerEntry>,
    accountsById: Map<String, LedgerAccount>,
    categoryNodes: Map<String, CategoryNode>,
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
    val topExpenseCategory = remember(monthEntries, categoryNodes) {
        monthEntries.filter { it.isExpense && !it.isTransfer && !it.categoryId.isNullOrBlank() }
            .groupingBy { it.categoryId!! }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?.let { LedgerCategories.path(it, categoryNodes) }
    }
    val monthLabel = remember { capitalizeDateText(SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date())) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp).clickable(onClick = onSeeTransactions),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("This month", color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(monthLabel, color = colors.textSecondary, fontSize = 13.sp)
        }
        LedgerCard {
            if (flows.isEmpty()) {
                Text("No income or expenses recorded this month.", color = colors.textSecondary, fontSize = 13.sp)
            } else {
                flows.entries.forEachIndexed { index, (currency, flow) ->
                    if (index > 0) HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 8.dp))
                    if (flow != null) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Spent in $currency", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                TabularAmountText(formatCurrencyAmount(flow.expenseMinorUnits, currency, balancesHidden), colors.warning, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Income", color = colors.textPrimary, fontSize = 14.sp)
                                TabularAmountText(formatCurrencyAmount(flow.incomeMinorUnits, currency, balancesHidden), colors.income, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Net", color = colors.textPrimary, fontSize = 14.sp)
                                TabularAmountText(
                                    formatCurrencyAmount(flow.netMinorUnits, currency, balancesHidden),
                                    if (flow.netMinorUnits >= 0) colors.positive else colors.expense,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                modifier = Modifier.weight(1f).clickable(onClick = onSeeTransactions),
                shape = RoundedCornerShape(20.dp),
                color = colors.surface,
                border = BorderStroke(0.75.dp, colors.divider.copy(alpha = 0.7f)),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, tint = colors.income, modifier = Modifier.size(18.dp))
                    Text("${monthEntries.size}", color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("TRANSACTIONS", color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Surface(
                modifier = Modifier.weight(1f).clickable(onClick = onSeeTransactions),
                shape = RoundedCornerShape(20.dp),
                color = colors.surface,
                border = BorderStroke(0.75.dp, colors.divider.copy(alpha = 0.7f)),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(LedgerIcons.Tag, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                    Text(
                        topExpenseCategory ?: "None yet",
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("MOST USED EXPENSE CATEGORY", color = colors.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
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
    val month = YearMonth.now()
    val items = remember(snapshot, month) { snapshot.monthlyBudgets(month.monthKey(), accountsById, categoryNodes) }
    if (items.isEmpty()) return
    val primaryCurrency = items.first().currency
    val currencyItems = items.filter { it.currency == primaryCurrency }
    val totalSpent = currencyItems.sumOf { it.spentMinor }
    val totalLimit = currencyItems.sumOf { it.limitMinor }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp).clickable(onClick = onSeeBudgets),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Budget pulse", color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("This month", color = colors.textSecondary, fontSize = 13.sp)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
        LedgerCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Spent / budget · $primaryCurrency", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                TabularAmountText(
                    "${formatCurrencyAmount(totalSpent, primaryCurrency, balancesHidden)} / ${formatCurrencyAmount(totalLimit, primaryCurrency, balancesHidden)}",
                    colors.textPrimary,
                    fontSize = 13.sp,
                )
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = colors.divider)
            Spacer(Modifier.height(10.dp))
            items.take(3).forEachIndexed { index, budget ->
                if (index > 0) Spacer(Modifier.height(12.dp))
                if (budget.monthlyLimit == null) {
                    Text("${budget.categoryName} · Amount out of range", color = colors.expense)
                    return@forEachIndexed
                }
                val metrics = budgetSummaryMetricsForAndroid(budget, month)
                val spent = metrics.spentMinorUnits
                val ratio = metrics.ratio.toFloat().coerceIn(0f, 1f)
                val over = metrics.isOverBudget
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            LedgerCategories.path(budget.categoryId, categoryNodes),
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        TabularAmountText(
                            "${formatCurrencyAmount(spent, budget.currency, balancesHidden)} / ${formatCurrencyAmount(budget.limitMinor, budget.currency, balancesHidden)}",
                            if (over) colors.warning else colors.textPrimary,
                            fontSize = 12.sp,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = when {
                            over -> colors.warning
                            metrics.isProjectedOverBudget || metrics.isNearLimit -> colors.warning
                            else -> colors.accent
                        },
                        trackColor = colors.surfaceElevated,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            if (over) "Over by ${formatCurrencyAmount(kotlin.math.abs(metrics.remainingMinorUnits), budget.currency, balancesHidden)}"
                            else "Remaining ${formatCurrencyAmount(metrics.remainingMinorUnits, budget.currency, balancesHidden)}",
                            color = if (over) colors.warning else colors.positive,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text("${metrics.daysLeft}d left", color = colors.textSecondary, fontSize = 11.sp)
                    }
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
    val allActive = remember(schedules) { schedules.filter { it.isEnabled }.sortedBy { it.nextRunInstant() } }
    if (allActive.isEmpty()) return
    val active = allActive.take(3)
    val extraCount = (allActive.size - active.size).coerceAtLeast(0)
    val colors = LocalLedgerColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp).clickable(onClick = onSeeScheduled),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Upcoming", color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bills & recurring entries", color = colors.textSecondary, fontSize = 13.sp)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
        LedgerCard {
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
                    days <= 7L -> capitalizeDateText(itemDate.format(java.time.format.DateTimeFormatter.ofPattern("EEE")))
                    else -> capitalizeDateText(itemDate.format(java.time.format.DateTimeFormatter.ofPattern("d MMM")))
                }
                val dateDetail = capitalizeDateText(itemDate.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")))
                val timeDetail = java.time.LocalTime.of(item.minuteOfDay / 60, item.minuteOfDay % 60)
                    .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onSeeScheduled).padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(shape = CircleShape, color = colors.accent.copy(alpha = 0.16f), modifier = Modifier.size(36.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.DateRange, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.note.ifBlank { if (item.isExpense) "Scheduled expense" else "Scheduled income" }, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TabularAmountText(
                            (if (item.isExpense) "−" else "+") + formatCurrencyAmount(item.amountMinor, code, balancesHidden),
                            colors.textSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Normal,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(dueBadge, color = if (days < 0) colors.expense else colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("$dateDetail at $timeDetail", color = colors.textSecondary, fontSize = 11.sp)
                    }
                }
            }
        }
        if (extraCount > 0) {
            Text(
                "+$extraCount more scheduled ${if (extraCount == 1) "entry" else "entries"}",
                color = colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun ProjectedCashFlowHomeCard(
    projection: ScheduledProjectionResult,
    enabledScheduleCount: Int,
    balancesHidden: Boolean,
    onSeeScheduled: () -> Unit,
) {
    if (projection.totalsByCurrency.isEmpty()) return
    val colors = LocalLedgerColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp).clickable(onClick = onSeeScheduled),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Next 30 days", color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Projected cash flow", color = colors.textSecondary, fontSize = 13.sp)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
        Text(
            "Confirmed balances plus enabled recurring entries. Scheduled items are not included in the ledger until they run.",
            color = colors.textSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        LedgerCard {
            projection.totalsByCurrency.forEachIndexed { idx, total ->
                if (idx > 0) HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(total.currency, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "$enabledScheduleCount scheduled ${if (enabledScheduleCount == 1) "entry" else "entries"}",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Projected ending balance", color = colors.textSecondary, fontSize = 12.sp)
                        TabularAmountText(
                            formatCurrencyAmount(total.amountMinorUnits, total.currency, balancesHidden),
                            if (total.amountMinorUnits >= 0) colors.textPrimary else colors.expense,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            projection.firstProjectedShortfalls.forEach { shortfall ->
                Spacer(Modifier.height(6.dp))
                Text("${shortfall.currency} may fall short by ${formatDashboardDate(shortfall.dateEpochMillis)}", color = colors.warning, fontSize = 12.sp)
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
    snapshot: LedgerSnapshot,
    accounts: List<LedgerAccount>,
    balancesHidden: Boolean,
    onOpenAccount: (LedgerAccount) -> Unit,
) {
    val assets = remember(accounts) { accounts.filter { it.type == "physicalAsset" } }
    if (assets.isEmpty()) return
    var selectedAccountId by rememberSaveable(assets.map { it.id }) { mutableStateOf(assets.first().id) }
    val selectedAccount = assets.firstOrNull { it.id == selectedAccountId } ?: assets.first()

    if (assets.size > 1) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            assets.forEach { acc ->
                FilterChip(
                    selected = acc.id == selectedAccount.id,
                    onClick = { selectedAccountId = acc.id },
                    label = { Text(acc.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
    PhysicalAssetGainHistoryCard(
        account = selectedAccount,
        snapshot = snapshot,
        balancesHidden = balancesHidden,
        showAccountHeader = true,
        onOpenAccount = { onOpenAccount(selectedAccount) },
    )
}

@Composable
private fun LoansHomeCard(
    loans: List<LedgerLoanEntity>,
    balancesHidden: Boolean,
    onSeeAll: () -> Unit,
    onAddLoan: () -> Unit,
) {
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
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onSeeAll),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Loans", color = colors.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary)
        }
        if (currencies.isEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text("No active loans", color = colors.textSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onAddLoan).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(shape = CircleShape, color = colors.accent, modifier = Modifier.size(22.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = Color(0xFF1B1714), modifier = Modifier.size(15.dp))
                    }
                }
                Text("Add a loan", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Spacer(Modifier.height(4.dp))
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.AccountBox, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                Text("Included balances", color = colors.textSecondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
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
                    Text(
                        code,
                        color = if (index == 0) colors.income else colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                    Text(currencyName(code), color = colors.textSecondary, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    TabularAmountText(
                        total?.let { formatCurrencyAmount(it, code, balancesHidden) } ?: "Unavailable",
                        colors.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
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
        HorizontalDivider(color = colors.divider)
        Row(
            Modifier.fillMaxWidth().clickable { showIncludedInfo = !showIncludedInfo }.padding(top = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("What's included?", color = colors.textSecondary, fontSize = 13.sp)
            Icon(
                if (showIncludedInfo) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
        if (showIncludedInfo) {
            Text(
                "Sums active included cash, bank, investment, and valued physical-asset accounts per currency. Loans are tracked separately.",
                color = colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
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
    categoryNodes: Map<String, CategoryNode>,
    balancesHidden: Boolean,
    onEntryClick: (LedgerEntry) -> Unit,
    onSeeAll: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Recent activity", color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            if (entries.isNotEmpty()) {
                Text(
                    "See all",
                    color = colors.accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(onClick = onSeeAll),
                )
            }
        }
        LedgerCard {
            if (entries.isEmpty()) {
                Text(
                    "Add an expense, income, or transfer to build your ledger history.",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                )
            } else {
                entries.forEachIndexed { index, entry ->
                    if (index > 0) HorizontalDivider(color = colors.divider)
                    val path = entry.categoryId?.let { LedgerCategories.path(it, categoryNodes) }
                    EntryRow(entry, accountsById[entry.accountId], balancesHidden, categoryPath = path) { onEntryClick(entry) }
                }
            }
        }
    }
}

internal fun filterEntriesWithPresentation(
    entries: List<LedgerEntry>,
    state: TxFilterState,
    accountsById: Map<String, LedgerAccount>,
    categoriesById: Map<String, CategoryNode>,
    receiptEntryIds: Set<String> = emptySet(),
): List<LedgerEntry> {
    val names = categoriesById.mapValues { it.value.name }
    val periodState = state.copy(query = "", type = TxTypeFilter.ALL, accountId = null, categoryId = null, needsReceiptOnly = false)
    val periodIds = filterLedgerEntries(entries, periodState, accountsById, names).mapTo(mutableSetOf()) { it.id }
    val criteria = transactionFilterCriteria(state, categoriesById)
    return entries.filter { entry ->
        val candidate = transactionFilterCandidate(entry, accountsById, categoriesById, receiptEntryIds)
        entry.id in periodIds && (state.categoryId != UNCATEGORIZED_FILTER_ID || entry.categoryId.isNullOrBlank()) &&
            (state.type != TxTypeFilter.UNCATEGORIZED || entry.loanId == null) &&
            (!state.needsReceiptOnly || candidate.transactionKind == LedgerTransactionKind.EXPENSE) &&
            LedgerPresentation.matchesTransactionFilter(candidate, criteria)
    }
}

private fun transactionFilterCriteria(
    state: TxFilterState,
    categoriesById: Map<String, CategoryNode>,
): TransactionFilterCriteria = TransactionFilterCriteria(
    filterKind = when (state.type) {
        TxTypeFilter.ALL -> TransactionFilterKind.ALL
        TxTypeFilter.EXPENSE -> TransactionFilterKind.EXPENSE
        TxTypeFilter.INCOME -> TransactionFilterKind.INCOME
        TxTypeFilter.TRANSFER -> TransactionFilterKind.TRANSFER
        TxTypeFilter.UNCATEGORIZED -> TransactionFilterKind.UNCATEGORIZED
    },
    quickFilter = if (state.needsReceiptOnly) TransactionQuickFilterKind.NEEDS_RECEIPT else TransactionQuickFilterKind.NONE,
    accountId = state.accountId,
    categoryId = state.categoryId.takeUnless { it == UNCATEGORIZED_FILTER_ID },
    includesCategoryDescendants = false,
    categoriesById = categoriesById,
    query = state.query,
)

private fun transactionFilterCandidate(
    entry: LedgerEntry,
    accountsById: Map<String, LedgerAccount>,
    categoriesById: Map<String, CategoryNode>,
    receiptEntryIds: Set<String>,
): TransactionFilterCandidate {
    val account = accountsById[entry.accountId]
    return TransactionFilterCandidate(
        transactionKind = when {
            entry.isTransfer -> LedgerTransactionKind.TRANSFER
            entry.isExpense -> LedgerTransactionKind.EXPENSE
            else -> LedgerTransactionKind.INCOME
        },
        categoryIds = listOf(entry.categoryId?.takeUnless { it.isBlank() }),
        accountIds = listOf(entry.accountId),
        hasCashAccount = account?.type.equals("cash", ignoreCase = true),
        hasAttachments = entry.id in receiptEntryIds,
        searchableFields = listOf(entry.note, account?.name.orEmpty(), account?.currency.orEmpty(), categoriesById[entry.categoryId]?.name.orEmpty()),
    )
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
    initialCategoryId: String? = null,
    onConsumeInitialCategory: () -> Unit = {},
    onOpenEditor: (Editor) -> Unit,
    onBulkDeleteEntries: (Set<String>) -> Unit,
    onBulkSetCategory: (Set<String>, String?) -> Unit,
    onBulkSetAccount: (Set<String>, String, (Set<String>) -> Unit) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var filterState by remember { mutableStateOf(TxFilterState()) }
    androidx.compose.runtime.LaunchedEffect(initialCategoryId) {
        if (initialCategoryId != null) {
            filterState = filterState.copy(categoryId = initialCategoryId)
            onConsumeInitialCategory()
        }
    }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showPeriodMenu by remember { mutableStateOf(false) }
    var showTypeMenu by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBulkCategoryDialog by remember { mutableStateOf(false) }
    var showBulkAccountDialog by remember { mutableStateOf(false) }
    var reviewSelection by remember { mutableStateOf(false) }
    var confirmBulkDelete by remember { mutableStateOf(false) }
    val categoryNodes = remember(categories) {
        categories.associate { it.id to CategoryNode(it.id, it.name, it.parentId, it.includeInTotals, it.isArchived) }
    }
    val receiptEntryIds = remember(receipts) { receipts.map { it.entryId }.toSet() }
    val filtered = remember(entries, filterState, accountsById, categoryNodes, receiptEntryIds) {
        filterEntriesWithPresentation(entries, filterState, accountsById, categoryNodes, receiptEntryIds)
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
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = colors.textSecondary) },
        trailingIcon = {
            if (filterState.query.isNotEmpty()) {
                IconButton(onClick = { filterState = filterState.copy(query = "") }) {
                    Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
    )
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Row(
                    modifier = Modifier.clickable { showPeriodMenu = true }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Filled.DateRange, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                    Text(filterState.period.label, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = showPeriodMenu, onDismissRequest = { showPeriodMenu = false }, containerColor = colors.surface) {
                    TxPeriodPreset.entries.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.label, color = if (preset == filterState.period) colors.accent else colors.textPrimary) },
                            onClick = { filterState = filterState.copy(period = preset); showPeriodMenu = false },
                        )
                    }
                }
            }
            Box {
                Row(
                    modifier = Modifier.clickable { showTypeMenu = true }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        if (filterState.type == TxTypeFilter.ALL) "All types" else filterState.type.label,
                        color = if (filterState.type == TxTypeFilter.ALL) colors.textPrimary else colors.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                }
                DropdownMenu(expanded = showTypeMenu, onDismissRequest = { showTypeMenu = false }, containerColor = colors.surface) {
                    TxTypeFilter.entries.forEach { typeOption ->
                        DropdownMenuItem(
                            text = { Text(typeOption.label, color = if (typeOption == filterState.type) colors.accent else colors.textPrimary) },
                            onClick = { filterState = filterState.copy(type = typeOption); showTypeMenu = false },
                        )
                    }
                }
            }
            IconButton(onClick = { showFilterSheet = true }, modifier = Modifier.size(34.dp)) {
                Icon(
                    LedgerIcons.Sliders,
                    contentDescription = "More filters",
                    tint = if (filterState.accountId != null || filterState.categoryId != null || filterState.needsReceiptOnly) colors.accent else colors.textPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (activeFilterCount > 0 || filterState.query.isNotBlank()) {
                TextButton(onClick = { filterState = TxFilterState() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("Clear", color = colors.textSecondary, fontSize = 13.sp)
                }
            }
            if (selectionMode || filtered.isNotEmpty()) {
                TextButton(
                    onClick = {
                        selectionMode = !selectionMode
                        if (!selectionMode) selectedIds = emptySet()
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) {
                    Text(if (selectionMode) "Done" else "Select", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    if (selectionMode) {
        val hidden = remember(selectedIds, filtered) { selectedIds - filtered.map { it.id }.toSet() }
        LedgerCard {
            TextButton(enabled = selectedIds.isNotEmpty(), onClick = { reviewSelection = true }) {
                Text("Review ${selectedIds.size} selected" + if (hidden.isEmpty()) "" else " (${hidden.size} hidden)")
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(enabled = selectedIds.isNotEmpty(), onClick = { showBulkAccountDialog = true }) {
                    Text("Account", color = colors.accent, fontSize = 13.sp)
                }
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
        if (reviewSelection) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { reviewSelection = false },
                title = { Text("Review selection") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (hidden.isNotEmpty()) {
                            TextButton(onClick = { selectedIds = selectedIds - hidden }) {
                                Text("Deselect ${hidden.size} hidden by filters")
                            }
                        }
                        Text("Tap an entry to deselect it.")
                        entries.filter { it.id in selectedIds }.forEach { entry ->
                            if (entry.id in hidden) Text("Hidden by filters", color = colors.textSecondary)
                            EntryRow(entry, accountsById[entry.accountId], balancesHidden) {
                                selectedIds = selectedIds - entry.id
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { reviewSelection = false }) { Text("Done") } },
            )
        }
        if (showBulkAccountDialog) {
            val currencies = entries.filter { it.id in selectedIds }.map { accountsById[it.accountId]?.currency }.toSet()
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showBulkAccountDialog = false },
                title = { Text("Move ${selectedIds.size} entries to account") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text("Only unlinked, single-account entries in the chosen currency will move. Skipped entries stay selected.")
                        activeAccounts.filter { it.currency in currencies }.forEach { account ->
                            TextButton(onClick = {
                                showBulkAccountDialog = false
                                onBulkSetAccount(selectedIds, account.id) { updated ->
                                    selectedIds = selectedIds - updated
                                    selectionMode = selectedIds.isNotEmpty()
                                }
                            }) { Text("${account.name} · ${account.currency}") }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showBulkAccountDialog = false }) { Text("Cancel") } },
            )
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
        val dayFormat = remember { SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()) }
        val grouped = remember(filtered) {
            filtered.groupBy { capitalizeDateText(dayFormat.format(Date(it.createdAt))) }
        }
        for ((dayLabel, dayEntries) in grouped) {
            val dayNetByCurrency = remember(dayEntries, accountsById) {
                dayEntries.filter { !it.isTransfer }.groupBy { accountsById[it.accountId]?.currency ?: "USD" }
                    .mapValues { (_, list) -> list.sumOf { if (it.isExpense) -it.amountMinor else it.amountMinor } }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column {
                        Text(dayLabel, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${dayEntries.size} ${if (dayEntries.size == 1) "transaction" else "transactions"}",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    if (dayNetByCurrency.isNotEmpty()) {
                        Column(horizontalAlignment = Alignment.End) {
                            dayNetByCurrency.forEach { (cur, net) ->
                                val sign = if (net > 0L) "+" else ""
                                TabularAmountText(
                                    if (balancesHidden) "••••" else "$sign${formatCurrencyAmount(net, cur)}",
                                    if (net >= 0L) colors.positive else colors.textSecondary,
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    }
                }
                LedgerCard {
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
                                    EntryRow(entry, accountsById[entry.accountId], balancesHidden, categoryPath = path, showTimeOnly = true) {
                                        selectedIds = if (isChecked) selectedIds - entry.id else selectedIds + entry.id
                                    }
                                }
                            }
                        } else {
                            EntryRow(entry, accountsById[entry.accountId], balancesHidden, categoryPath = path, showTimeOnly = true) {
                                onOpenEditor(Editor(EditorMode.EDIT_ENTRY, accountsById[entry.accountId], entry))
                            }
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
    var overviewExpanded by rememberSaveable { mutableStateOf(false) }
    var archivedExpanded by rememberSaveable { mutableStateOf(false) }
    var selectedNetWorthCurrency by remember { mutableStateOf<String?>(null) }
    val archivedAccounts = remember(accounts) { accounts.filter { it.isArchived } }
    val typeOrder = listOf("cash", "bankAccount", "physicalAsset", "investment", "loan")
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

    // Collapsible Account Overview row (matching iOS AccountsView IMG_1703 & IMG_1704)
    Row(
        Modifier.fillMaxWidth().clickable { overviewExpanded = !overviewExpanded }.padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(LedgerIcons.TrendUp, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(20.dp))
            Text("Account overview", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Icon(
            if (overviewExpanded) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = if (overviewExpanded) "Collapse overview" else "Expand overview",
            tint = colors.textPrimary,
        )
    }

    if (overviewExpanded) {
        LedgerCard {
            Text("Account totals by type", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Included balances stay in their account currency", color = colors.textSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            for (type in typeOrder) {
                val ofType = activeAccounts.filter { it.type == type && it.includeInTotals }
                if (ofType.isEmpty()) continue
                val currencyTotals = ofType.groupBy { it.currency }.mapNotNull { (code, list) ->
                    val sum = LedgerTotals.sumMinorUnits(list.map { acc ->
                        accountEstimatedValueMinor(acc, balances[acc.id] ?: acc.openingMinor, snapshot)
                    }) ?: return@mapNotNull null
                    code to sum
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                        Icon(accountTypeIcon(type), contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        Text(accountTypeLabel(type), color = colors.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        currencyTotals.forEach { (code, sum) ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(code, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                TabularAmountText(formatCurrencyAmount(sum, code, balancesHidden), colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
        if (netWorthByCurrency.isNotEmpty()) {
            LedgerCard {
                Text("Net worth by currency", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Tap a currency to see assets and liabilities", color = colors.textSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                netWorthByCurrency.entries.forEachIndexed { index, (cur, triple) ->
                    if (index > 0) HorizontalDivider(color = colors.divider)
                    Row(
                        Modifier.fillMaxWidth().clickable { selectedNetWorthCurrency = cur }.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(cur, color = colors.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TabularAmountText(
                                formatCurrencyAmount(triple.third, cur, balancesHidden),
                                if (triple.third >= 0L) colors.textPrimary else colors.expense,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    // Grouped by Account Type with external headers & tinted icons (matching iOS IMG_1703 & IMG_1705)
    for (type in typeOrder) {
        val grouped = activeAccounts.filter { it.type == type }
        if (grouped.isEmpty()) continue
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(accountTypeIcon(type), contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                Text(accountTypeLabel(type), color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${grouped.size} ${if (grouped.size == 1) "account" else "accounts"}",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                )
            }
            LedgerCard {
                grouped.forEachIndexed { index, account ->
                    if (index > 0) HorizontalDivider(color = colors.divider)
                    val recorded = balances[account.id] ?: account.openingMinor
                    val valued = accountEstimatedValueMinor(account, recorded, snapshot)
                    val gain = accountTotalGainLossMinor(account, recorded, snapshot)
                    val subtitle = buildList {
                        add(accountTypeLabel(account.type))
                        if (!account.includeInTotals) add("Excluded")
                    }.joinToString(" · ")
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenAccount(account) }.padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AccountTypeBadgeIcon(type = account.type, tint = colors.income)
                        Column(Modifier.weight(1f)) {
                            Text(account.name, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(subtitle, color = colors.textSecondary, fontSize = 12.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            TabularAmountText(
                                formatCurrencyAmount(valued, account.currency, balancesHidden),
                                colors.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (gain != null && (account.type == "physicalAsset" || account.type == "investment")) {
                                val sign = if (gain > 0L) "+" else ""
                                Text(
                                    if (balancesHidden) "Gain/loss ••••" else "Gain/loss $sign${formatCurrencyAmount(gain, account.currency)}",
                                    color = if (gain >= 0L) colors.positive else colors.expense,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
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

    selectedNetWorthCurrency?.let { cur ->
        val triple = netWorthByCurrency[cur]
        if (triple != null) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { selectedNetWorthCurrency = null },
                containerColor = colors.surface,
                title = { Text("$cur net worth", color = colors.textPrimary, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Assets", color = colors.textSecondary)
                            TabularAmountText(formatCurrencyAmount(triple.first, cur, balancesHidden), colors.positive)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Liabilities", color = colors.textSecondary)
                            TabularAmountText(formatCurrencyAmount(triple.second, cur, balancesHidden), colors.expense)
                        }
                        HorizontalDivider(color = colors.divider)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Net worth", color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
                            TabularAmountText(formatCurrencyAmount(triple.third, cur, balancesHidden), colors.textPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { selectedNetWorthCurrency = null }) { Text("Done", color = colors.accent) } },
            )
        }
    }
}

@Composable
private fun MoreSubscreen(
    reminderTarget: String?,
    onReminderHandled: () -> Unit,
    destination: MoreDestination,
    snapshot: LedgerSnapshot,
    balances: Map<String, Long>,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
    appearanceMode: AppearanceMode,
    appLockEnabled: Boolean,
    onSetAppearance: (AppearanceMode) -> Unit,
    pro: ProEntitlementManager? = null,
    onOpenAppLock: () -> Unit,
    hasRecovery: Boolean,
    onBackup: suspend (BackupAction) -> String,
    onImportStatementRows: suspend (List<PreparedImportRow>, Boolean) -> String = { _, _ -> "Statement import unavailable." },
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
    onAddSavingsGoal: (String?, String, String, Long, Long?, Long) -> Unit,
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
    onViewCategoryTransactions: (String) -> Unit = {},
    onOpenDestination: ((MoreDestination) -> Unit)? = null,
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
                reminderId = reminderTarget?.takeIf { it.startsWith("schedule:") }?.substringAfter(':'),
                onReminderHandled = onReminderHandled,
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
                        movementsJson = t.movementsJson,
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
            ImportBackupScreen(snapshot, hasRecovery, onBackup, onImportStatementRows)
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
                onViewTransactions = onViewCategoryTransactions,
            )
        }
        MoreDestination.LOANS -> {
            LoansMainScreen(
                reminderId = reminderTarget?.takeIf { it.startsWith("loan:") }?.substringAfter(':'),
                onReminderHandled = onReminderHandled,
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
            MetricsScreen(
                accounts = snapshot.accounts,
                entries = snapshot.entries,
                balances = balances,
                categories = categoryNodes,
                balancesHidden = balancesHidden,
                exchangeRates = snapshot.exchangeRates,
                hasProAccess = pro?.hasProAccess ?: true,
                onRequestPro = { feature -> pro?.requestUpgrade(feature) },
            )
        }
        MoreDestination.SETTINGS -> {
            SettingsScreen(
                appearanceMode = appearanceMode,
                appLockEnabled = appLockEnabled,
                onSetAppearance = onSetAppearance,
                onOpenAppLock = onOpenAppLock,
                onOpenImportBackup = { onOpenDestination?.invoke(MoreDestination.IMPORT_BACKUP) },
                pro = pro,
            )
        }
    }
}

@Composable
private fun MoreTab(
    appearanceMode: AppearanceMode,
    appLockEnabled: Boolean,
    onSetAppearance: (AppearanceMode) -> Unit,
    pro: ProEntitlementManager? = null,
    onOpenAppLock: () -> Unit,
    onOpenDestination: (MoreDestination) -> Unit,
    onReviewAttention: () -> Unit = {},
    onOpenSetupGuide: () -> Unit = {},
) {
    val colors = LocalLedgerColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val versionInfo = remember(context) {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            (info.versionName ?: "1.0") to info.longVersionCode.toString()
        }.getOrDefault("1.0" to "1")
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        MoreIconSection(
            title = "Review",
            rows = listOf(
                Triple(Icons.Filled.Warning, "Needs attention", onReviewAttention),
            ),
            iconTint = colors.accent,
        )
        MoreIconSection(
            title = "Planning",
            rows = listOf(
                Triple(LedgerIcons.Tag, "Savings goals") { onOpenDestination(MoreDestination.SAVINGS_GOALS) },
                Triple(LedgerIcons.SwapHoriz, "Loans") { onOpenDestination(MoreDestination.LOANS) },
                Triple(Icons.AutoMirrored.Filled.List, "Budgets") { onOpenDestination(MoreDestination.BUDGETS) },
                Triple(Icons.Filled.DateRange, "Scheduled & subscriptions") { onOpenDestination(MoreDestination.SCHEDULED) },
            ),
        )
        MoreIconSection(
            title = "Insights",
            rows = listOf(
                Triple(LedgerIcons.TrendUp, "Metrics") { onOpenDestination(MoreDestination.METRICS) },
            ),
        )
        MoreIconSection(
            title = "Management",
            rows = listOf(
                Triple(Icons.Filled.AccountBox, "Templates") { onOpenDestination(MoreDestination.TEMPLATES) },
                Triple(LedgerIcons.Tag, "Categories") { onOpenDestination(MoreDestination.CATEGORIES) },
                Triple(LedgerIcons.SwapHoriz, "Exchange rates") { onOpenDestination(MoreDestination.EXCHANGE_RATES) },
                Triple(LedgerIcons.Bank, "Import & Backup") { onOpenDestination(MoreDestination.IMPORT_BACKUP) },
            ),
        )
        MoreIconSection(
            title = null,
            rows = listOf(
                Triple(LedgerIcons.Sliders, "Settings") { onOpenDestination(MoreDestination.SETTINGS) },
                Triple(LedgerIcons.Diamond, "Setup guide", onOpenSetupGuide),
            ),
        )
        pro?.let { manager ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pocket Ledger Pro", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
                LedgerCard {
                    Row(
                        Modifier.fillMaxWidth().clickable { manager.requestUpgrade(ProFeature.GENERAL) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(LedgerIcons.Diamond, contentDescription = null, tint = if (manager.hasProAccess) colors.positive else colors.accent, modifier = Modifier.size(18.dp))
                        Text(
                            if (manager.hasProAccess) "Pro is active" else "Explore Pocket Ledger Pro",
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary)
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("App version", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
            LedgerCard {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Version", color = colors.textPrimary, fontSize = 15.sp)
                    Text(versionInfo.first, color = colors.textSecondary, fontSize = 15.sp)
                }
                HorizontalDivider(color = colors.divider)
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Build", color = colors.textPrimary, fontSize = 15.sp)
                    Text(versionInfo.second, color = colors.textSecondary, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
private fun MoreIconSection(
    title: String?,
    rows: List<Triple<ImageVector, String, () -> Unit>>,
    iconTint: Color = LocalLedgerColors.current.textPrimary,
) {
    val colors = LocalLedgerColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Text(title, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
        }
        LedgerCard {
            rows.forEachIndexed { index, (icon, label, onClick) ->
                if (index > 0) HorizontalDivider(color = colors.divider)
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
                    Text(label, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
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
