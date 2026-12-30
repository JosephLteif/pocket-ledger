package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.BudgetExpense
import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.LedgerBudgets
import com.josephlteif.pocketledger.shared.LedgerCategories
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

fun YearMonth.monthKey() = year * 100 + monthValue
fun currentMonthKey() = YearMonth.now().monthKey()

fun LedgerBudgetEntity.activeIn(month: Int) = startMonth <= month && (endMonth == null || month < endMonth)

fun LedgerAccount.canSettle(inCurrency: String) = !isArchived && type != "physicalAsset" && currency == inCurrency

fun LedgerSnapshot.monthlyBudgets(
    month: Int,
    accountsById: Map<String, LedgerAccount>,
    categoryNodes: Map<String, CategoryNode>,
): List<BudgetUiItem> {
    val saved = budgetHistory.filter { it.month == month }.associateBy { it.budgetId }
    val archived = saved.values.map { row ->
        val budget = budgets.find { it.id == row.budgetId }
        BudgetUiItem(row.budgetId, row.categoryPath, row.currency, row.allowanceMinor, row.spentMinor,
            budget?.categoryId.orEmpty(), row.limitMinor ?: row.allowanceMinor, budget?.rollover ?: false, isFrozenHistory = true)
    }
    val active = budgets.filter { it.activeIn(month) && it.id !in saved }
    if (active.isEmpty()) return archived
    val firstMonth = active.filter { it.rollover && it.startMonth > 0 }.minOfOrNull { it.startMonth } ?: month
    val zone = ZoneId.systemDefault()
    val expenses = entries.asSequence().filter { it.isExpense && !it.isTransfer }.mapNotNull { entry ->
        val period = YearMonth.from(Instant.ofEpochMilli(entry.createdAt).atZone(zone)).monthKey()
        if (period !in firstMonth..month) return@mapNotNull null
        val account = accountsById[entry.accountId] ?: return@mapNotNull null
        period to BudgetExpense(entry.categoryId, account.currency, entry.amountMinor, account.includeInTotals && !account.isArchived)
    }.groupBy({ it.first }, { it.second })
    return archived + active.map { budget ->
        val changes = budgetLimits.filter { it.budgetId == budget.id }.associate { it.month to it.limitMinor }
        val spending = expenses.filterKeys { it == month || (budget.rollover && it >= budget.startMonth) }
            .mapValues { (_, rows) -> LedgerBudgets.spentForCategory(budget.categoryId, budget.currency, rows, categoryNodes) }
            .toMutableMap()
        if (budget.rollover) {
            for (row in budgetHistory) {
                if (row.budgetId == budget.id && row.month < month) spending[row.month] = row.spentMinor
            }
        }
        val result = if (spending.containsValue(null)) null else LedgerBudgets.monthlyBudget(
            budget.limitMinor, budget.startMonth.takeIf { it > 0 } ?: month, month, budget.rollover,
            changes, spending.mapValues { it.value!! },
        )
        BudgetUiItem(
            budget.id, LedgerCategories.path(budget.categoryId, categoryNodes), budget.currency,
            result?.allowance ?: 0L, result?.spent ?: 0L, budget.categoryId, result?.limit, budget.rollover,
        )
    }
}


// Freeze the ledger as it stood before the first change after a month boundary.
internal fun LedgerSnapshot.completedBudgetMonths(now: YearMonth): List<LedgerBudgetMonthEntity> {
    if (budgets.isEmpty()) return emptyList()
    val last = budgetHistory.groupBy { it.budgetId }.mapValues { (_, rows) -> rows.maxOf { it.month } }
    val pending = sortedSetOf<Int>()
    for (budget in budgets) {
        val previous = last[budget.id]
        val first = previous ?: budget.startMonth
        var month = if (first == 0) now.minusMonths(1) else YearMonth.of(first / 100, first % 100)
        if (previous != null) month = month.plusMonths(1)
        while (month < now && budget.activeIn(month.monthKey())) {
            pending.add(month.monthKey())
            month = month.plusMonths(1)
        }
    }
    if (pending.isEmpty()) return emptyList()
    val accountsById = accounts.associateBy { it.id }
    val nodes = categories.associate { it.id to CategoryNode(it.id, it.name, it.parentId, it.includeInTotals, it.isArchived) }
    return pending.flatMap { month ->
        monthlyBudgets(month, accountsById, nodes).filter { (last[it.id] ?: 0) < month }.map { item ->
            LedgerBudgetMonthEntity(item.id, month, item.categoryName, item.currency,
                item.spentMinor, item.limitMinor, requireNotNull(item.monthlyLimit))
        }
    }
}
