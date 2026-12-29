package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerCategoriesBudgetsTest {
    private val food = CategoryNode(id = "food", name = "Food")
    private val dining = CategoryNode(id = "dining", name = "Dining", parentId = "food")
    private val coffee = CategoryNode(id = "coffee", name = "Coffee", parentId = "dining")
    private val transport = CategoryNode(id = "transport", name = "Transport")

    private val baseTree: Map<String, CategoryNode> = listOf(
        food,
        dining,
        coffee,
        transport,
    ).associateBy { it.id }

    @Test
    fun buildsNestedAncestorsAndPaths() {
        assertEquals(listOf("coffee", "dining", "food"), LedgerCategories.ancestors("coffee", baseTree))
        assertEquals(listOf("food"), LedgerCategories.ancestors("food", baseTree))
        assertEquals(emptyList(), LedgerCategories.ancestors("missing", baseTree))

        assertEquals("Food / Dining / Coffee", LedgerCategories.path("coffee", baseTree))
        assertEquals("Food", LedgerCategories.path("food", baseTree))
        assertEquals("Uncategorized", LedgerCategories.path(null, baseTree))
        assertEquals("Uncategorized", LedgerCategories.path("missing", baseTree))
    }

    @Test
    fun handlesDanglingParentAndCyclesSafely() {
        val dangling = CategoryNode(id = "orphan", name = "Orphan", parentId = "deleted")
        val selfCycle = CategoryNode(id = "self", name = "Self", parentId = "self")
        val cycleA = CategoryNode(id = "a", name = "A", parentId = "b")
        val cycleB = CategoryNode(id = "b", name = "B", parentId = "a")
        val byId = listOf(dangling, selfCycle, cycleA, cycleB).associateBy { it.id }

        assertEquals(listOf("orphan"), LedgerCategories.ancestors("orphan", byId))
        assertEquals("Orphan", LedgerCategories.path("orphan", byId))
        assertEquals(listOf("self"), LedgerCategories.ancestors("self", byId))
        assertEquals("Self", LedgerCategories.path("self", byId))
        assertEquals(listOf("a", "b"), LedgerCategories.ancestors("a", byId))
        assertEquals("B / A", LedgerCategories.path("a", byId))
        assertTrue(LedgerCategories.matches("a", "b", byId))
        assertTrue(LedgerCategories.isIncludedInTotals("a", byId))
    }

    @Test
    fun matchesCategoriesAcrossHierarchyAndMissingNodes() {
        assertTrue(LedgerCategories.matches(null, null, baseTree))
        assertTrue(LedgerCategories.matches("coffee", null, baseTree))
        assertFalse(LedgerCategories.matches(null, "food", baseTree))
        assertTrue(LedgerCategories.matches("coffee", "food", baseTree))
        assertTrue(LedgerCategories.matches("coffee", "dining", baseTree))
        assertTrue(LedgerCategories.matches("coffee", "coffee", baseTree))
        assertFalse(LedgerCategories.matches("food", "coffee", baseTree))
        assertFalse(LedgerCategories.matches("transport", "food", baseTree))
        assertTrue(LedgerCategories.matches("missing", "missing", baseTree))
    }

    @Test
    fun respectsIncludeInTotalsAndLegacyModifiedBalanceOverrides() {
        val legacyRoot = CategoryNode(id = "legacy", name = "  modified bal. ", includeInTotals = true)
        val legacyChild = CategoryNode(id = "legacy-child", name = "Adjustment", parentId = "legacy")
        val nonRootNamedLegacy = CategoryNode(id = "sub-mod", name = "Modified Bal.", parentId = "food")
        val excludedParent = CategoryNode(id = "excl", name = "Excluded", includeInTotals = false)
        val childOfExcluded = CategoryNode(id = "excl-child", name = "Child", parentId = "excl")
        val byId = (baseTree.values + listOf(
            legacyRoot,
            legacyChild,
            nonRootNamedLegacy,
            excludedParent,
            childOfExcluded,
        )).associateBy { it.id }

        assertTrue(LedgerCategories.isIncludedInTotals(null, byId))
        assertTrue(LedgerCategories.isIncludedInTotals("coffee", byId))
        assertTrue(LedgerCategories.isIncludedInTotals("sub-mod", byId))
        assertFalse(LedgerCategories.isIncludedInTotals("excl-child", byId))

        assertFalse(LedgerCategories.isIncludedInTotals("legacy", byId))
        assertFalse(LedgerCategories.isIncludedInTotals("legacy-child", byId))
        assertTrue(LedgerCategories.isIncludedInTotals("legacy", byId, balanceAdjustmentOverride = true))
        assertTrue(LedgerCategories.isIncludedInTotals("legacy-child", byId, balanceAdjustmentOverride = true))
        assertFalse(LedgerCategories.isIncludedInTotals("legacy", byId, balanceAdjustmentOverride = false))
    }

    @Test
    fun respectsBalanceAdjustmentIdOverridesAndChildExclusion() {
        val adjustment = CategoryNode(
            id = LedgerCategories.BALANCE_ADJUSTMENT_ID.lowercase(),
            name = "Balance Adjustment",
            includeInTotals = false,
        )
        val includedAdjustment = CategoryNode(
            id = LedgerCategories.BALANCE_ADJUSTMENT_ID,
            name = "Balance Adjustment",
            includeInTotals = true,
        )
        val excludedChild = CategoryNode(
            id = "adj-child",
            name = "Hidden Sub",
            parentId = adjustment.id,
            includeInTotals = false,
        )
        val excludedMap = listOf(adjustment, excludedChild).associateBy { it.id }
        val includedMap = mapOf(includedAdjustment.id to includedAdjustment)

        assertFalse(LedgerCategories.isIncludedInTotals(adjustment.id, excludedMap))
        assertTrue(LedgerCategories.isIncludedInTotals(adjustment.id, excludedMap, balanceAdjustmentOverride = true))
        assertFalse(LedgerCategories.isIncludedInTotals(excludedChild.id, excludedMap, balanceAdjustmentOverride = true))

        assertTrue(LedgerCategories.isIncludedInTotals(includedAdjustment.id, includedMap))
        assertFalse(LedgerCategories.isIncludedInTotals(includedAdjustment.id, includedMap, balanceAdjustmentOverride = false))
    }

    @Test
    fun rollsUpDescendantExpensesWithCurrencyAndInclusionFiltering() {
        val excludedDining = CategoryNode(id = "bar", name = "Bar", parentId = "dining", includeInTotals = false)
        val legacyRoot = CategoryNode(id = "legacy", name = "Modified Bal.")
        val byId = (baseTree.values + listOf(excludedDining, legacyRoot)).associateBy { it.id }

        val expenses = listOf(
            BudgetExpense(categoryId = "food", currency = "USD", minorUnits = 2_000L),
            BudgetExpense(categoryId = "dining", currency = "USD", minorUnits = 1_500L),
            BudgetExpense(categoryId = "coffee", currency = "USD", minorUnits = 450L),
            BudgetExpense(categoryId = "coffee", currency = "USD", minorUnits = -150L),
            BudgetExpense(categoryId = "coffee", currency = "EUR", minorUnits = 900L),
            BudgetExpense(categoryId = "transport", currency = "USD", minorUnits = 1_000L),
            BudgetExpense(categoryId = null, currency = "USD", minorUnits = 500L),
            BudgetExpense(categoryId = "bar", currency = "USD", minorUnits = 3_000L),
            BudgetExpense(categoryId = "coffee", currency = "USD", minorUnits = 700L, includeAccountInTotals = false),
            BudgetExpense(categoryId = "legacy", currency = "USD", minorUnits = 800L),
        )

        assertEquals(3_800L, LedgerBudgets.spentForCategory("food", "USD", expenses, byId))
        assertEquals(1_800L, LedgerBudgets.spentForCategory("dining", "USD", expenses, byId))
        assertEquals(900L, LedgerBudgets.spentForCategory("food", "EUR", expenses, byId))
        assertEquals(0L, LedgerBudgets.spentForCategory("food", "LBP", expenses, byId))
    }

    @Test
    fun computesBudgetProgressAndRejectsOverflowOrNegativeLimits() {
        assertEquals(
            BudgetProgress(10_000L, 4_000L, 6_000L, isOverBudget = false),
            LedgerBudgets.progress(10_000L, 4_000L),
        )
        assertEquals(
            BudgetProgress(10_000L, 10_000L, 0L, isOverBudget = false),
            LedgerBudgets.progress(10_000L, 10_000L),
        )
        assertEquals(
            BudgetProgress(10_000L, 12_500L, -2_500L, isOverBudget = true),
            LedgerBudgets.progress(10_000L, 12_500L),
        )
        assertEquals(
            BudgetProgress(0L, 1L, -1L, isOverBudget = true),
            LedgerBudgets.progress(0L, 1L),
        )
        assertEquals(
            BudgetProgress(10_000L, -500L, 10_500L, isOverBudget = false),
            LedgerBudgets.progress(10_000L, -500L),
        )

        assertNull(LedgerBudgets.progress(-1L, 0L))
        assertNull(LedgerBudgets.progress(Long.MAX_VALUE, -1L))
        assertNull(LedgerBudgets.progress(0L, Long.MIN_VALUE))
    }

    @Test
    fun rejectsSpentOverflowInEitherDirection() {
        val positiveOverflow = listOf(
            BudgetExpense(categoryId = "coffee", currency = "USD", minorUnits = Long.MAX_VALUE),
            BudgetExpense(categoryId = "food", currency = "USD", minorUnits = 1L),
        )
        val negativeOverflow = listOf(
            BudgetExpense(categoryId = "coffee", currency = "USD", minorUnits = Long.MIN_VALUE),
            BudgetExpense(categoryId = "food", currency = "USD", minorUnits = -1L),
        )

        assertNull(LedgerBudgets.spentForCategory("food", "USD", positiveOverflow, baseTree))
        assertNull(LedgerBudgets.spentForCategory("food", "USD", negativeOverflow, baseTree))
    }
}
