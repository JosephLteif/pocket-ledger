package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.AnalyticsTransaction
import com.josephlteif.pocketledger.shared.AvailableBalanceAccount
import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.LedgerCategories
import com.josephlteif.pocketledger.shared.LedgerIntentQueries
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.WeekFields
import java.util.Locale

internal data class LedgerAnswer(val title: String, val details: String, val budget: Boolean = false)

internal fun LedgerSnapshot.answerQuery(
    phrase: String, balances: Map<String, Long>, today: LocalDate = LocalDate.now(),
): LedgerAnswer? {
    fun named(name: String) = name.isNotBlank() && " ${name.lowercase()} " in " ${phrase.trimEnd('?', '.', '!')} "
    fun money(value: Long?, currency: String) = value?.let { formatCurrencyAmount(it, currency) } ?: "Outside supported range"
    val account = accounts.filter { !it.isArchived && named(it.name) }.maxByOrNull { it.name.length }
    val category = categories.filter { named(it.name) }.maxByOrNull { it.name.length }
    val nodes = categories.associate { it.id to CategoryNode(it.id, it.name, it.parentId, it.includeInTotals, it.isArchived) }
    val month = today.withDayOfMonth(1)
    val week = today.with(WeekFields.of(Locale.getDefault()).dayOfWeek(), 1)
    val (start, end) = when {
        "yesterday" in phrase -> today.minusDays(1) to today
        "today" in phrase -> today to today.plusDays(1)
        "last 7 days" in phrase || "last seven days" in phrase -> today.minusDays(6) to today.plusDays(1)
        "last week" in phrase -> week.minusWeeks(1) to week
        "this week" in phrase -> week to week.plusWeeks(1)
        "last month" in phrase -> month.minusMonths(1) to month
        "this year" in phrase -> today.withDayOfYear(1) to today.withDayOfYear(1).plusYears(1)
        "all time" in phrase -> LocalDate.of(1, 1, 1) to LocalDate.of(9999, 12, 31)
        "upcoming" in phrase || "schedule" in phrase || "due" in phrase -> today to today.plusDays(31)
        else -> month to month.plusMonths(1)
    }
    fun answer(title: String, rows: List<String>, budget: Boolean = false) =
        LedgerAnswer(title, rows.joinToString("\n").ifEmpty { "No matching records." }, budget && rows.isNotEmpty())
    val byId = accounts.associateBy { it.id }
    when {
        "budget" in phrase -> {
            val period = YearMonth.from(if ("last month" in phrase) start else today)
            val rows = monthlyBudgets(period.monthKey(), byId, nodes).filter {
                LedgerCategories.matches(it.categoryId, category?.id, nodes)
            }.map { item ->
                val status = LedgerIntentQueries.budgetStatus(item.limitMinor, item.spentMinor)
                val left = money(status?.remainingMinorUnits, item.currency)
                "${item.categoryName} · ${money(item.spentMinor, item.currency)} of ${money(item.limitMinor, item.currency)} spent · $left remaining"
            }
            return answer("Budgets · $period", rows, true)
        }
        "saving" in phrase || "goal" in phrase -> {
            val goal = savingsGoals.filter { named(it.name) }.maxByOrNull { it.name.length }
            return answer("Savings progress", (goal?.let { listOf(it) } ?: savingsGoals).map {
                "${it.name} · ${money(it.savedMinor, it.currency)} of ${money(it.targetMinor, it.currency)}"
            })
        }
        "upcoming" in phrase || "schedule" in phrase || "due" in phrase || "commitment" in phrase -> {
            val dates = schedules.filter { it.isEnabled }.mapNotNull { schedule ->
                val extra = schedule.movementsJson.extraMovements()
                val isTransfer = extra.firstOrNull()?.transfer == true
                val allLegs = listOf(
                    DraftMovement(schedule.accountId, schedule.amountMinor, schedule.isExpense, schedule.categoryId, isTransfer),
                ) + extra
                if (account != null && allLegs.none { it.accountId == account.id }) return@mapNotNull null
                val legPairs = allLegs.mapNotNull { leg ->
                    val acc = byId[leg.accountId] ?: return@mapNotNull null
                    leg to acc
                }
                if (legPairs.isEmpty()) return@mapNotNull null
                val amountSummary = if (isTransfer) {
                    val outText = legPairs.filter { it.first.isExpense }
                        .joinToString(" + ") { money(it.first.amountMinor, it.second.currency) }
                    val inText = legPairs.filter { !it.first.isExpense }
                        .joinToString(" + ") { money(it.first.amountMinor, it.second.currency) }
                    "$outText → $inText"
                } else {
                    val byCurrency = linkedMapOf<String, Long>()
                    legPairs.forEach { (leg, acc) ->
                        val signed = if (leg.isExpense == schedule.isExpense) leg.amountMinor else -leg.amountMinor
                        byCurrency[acc.currency] = (byCurrency[acc.currency] ?: 0L) + signed
                    }
                    byCurrency.entries.joinToString(" + ") { (cur, total) -> money(kotlin.math.abs(total), cur) }
                }
                val accountNames = legPairs.map { it.second.name }.distinct().sortedBy { it.lowercase() }
                val accountsSuffix = if (accountNames.isEmpty()) "" else " in ${accountNames.joinToString(", ")}"
                val title = schedule.note.ifBlank { schedule.movementsJson.draftLabel(schedule.isExpense) }
                LocalDate.of(schedule.nextYear, schedule.nextMonth, schedule.nextDay) to "$title · $amountSummary$accountsSuffix"
            } + loans.filter { it.resolvedAt == null && it.principalMinor > it.settledMinor }.mapNotNull {
                val date = it.dueDate ?: return@mapNotNull null
                epochMillisToLocalDate(date) to "${it.personName} · ${money(it.principalMinor - it.settledMinor, it.currency)}"
            }
            return answer("Due through ${end.minusDays(1)}", dates.filter { it.first < end }.sortedBy { it.first }.map { "${it.first} · ${it.second}" })
        }
        "loan" in phrase -> return answer("Open loans", loans.filter { it.resolvedAt == null && it.principalMinor > it.settledMinor }.map {
            "${it.personName} · ${if (it.isLent) "owed to you" else "you owe"} ${money(it.principalMinor - it.settledMinor, it.currency)}"
        })
        "balance" in phrase -> {
            fun value(a: LedgerAccount) = accountEstimatedValueMinor(a, balances[a.id] ?: a.openingMinor, this)
            if (account != null) return LedgerAnswer(account.name, money(value(account), account.currency))
            val totals = LedgerIntentQueries.accountBalanceSummary(accounts.map {
                AvailableBalanceAccount(currency = it.currency, balanceMinorUnits = value(it), isLoan = it.type == "loan",
                    includeInTotals = it.includeInTotals, isArchived = it.isArchived)
            })
            return answer("Included balances", totals.map { money(it.minorUnits, it.currency) })
        }
    }
    val history = "history" in phrase || "transaction" in phrase
    val spending = "spend" in phrase || "spent" in phrase || "expenses" in phrase
    if (!history && !spending) return when {
        "categor" in phrase -> answer("Categories", categories.filterNot { it.isArchived }.map { it.name })
        "account" in phrase -> answer("Accounts", accounts.filterNot { it.isArchived }.map { "${it.name} · ${it.currency}" })
        else -> null
    }
    val from = localDateToEpochMillis(start)
    val endExclusive = localDateToEpochMillis(end)
    val selected = entries.filter { it.createdAt in from until endExclusive && (account == null || it.accountId == account.id) }
    val scope = listOfNotNull(account?.name, category?.name, "$start – ${end.minusDays(1)}").joinToString(" · ")
    if (history) {
        val matches = selected.filter { LedgerCategories.matches(it.categoryId, category?.id, nodes) }.sortedByDescending { it.createdAt }
        return answer("History · $scope", matches.take(20).map {
            val label = if (it.isTransfer) "Transfer" else if (it.isExpense) "Expense" else "Income"
            "${epochMillisToLocalDate(it.createdAt)} · $label ${money(it.amountMinor, byId.getValue(it.accountId).currency)} ${it.note}"
        } + if (matches.size > 20) listOf("Showing the latest 20 of ${matches.size} entries.") else emptyList())
    }
    val transactions = ledgerMetricsSnapshotTransactions(selected, accounts).map {
        AnalyticsTransaction(it.kind == "expense", it.dateEpochMillis, it.categoryId, it.outflows, it.inflows)
    }
    val summary = LedgerIntentQueries.spendingSummary(transactions, accounts.map { it.currency }, nodes, category?.id)
    return answer("Spending · $scope", summary.currencyTotals.map { money(it.minorUnits, it.currency) } +
        summary.topCategories.map { "${nodes[it.categoryId]?.name ?: "Uncategorized"} · ${money(it.minorUnits, it.currency)}" })
}
