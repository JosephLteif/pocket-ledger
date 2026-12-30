package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerPresentationTest {
    @Test
    fun buildsSortedDepthFirstCategoryTree() {
        val categories = listOf(
            CategoryNode("root", "Root"),
            CategoryNode("zebra", "Zebra", parentId = "root"),
            CategoryNode("alpha", "alpha", parentId = "root"),
            CategoryNode("child", "Child", parentId = "alpha"),
        )

        val section = LedgerPresentation.buildCategoryPickerSections(categories).single()
        assertEquals("Root", section.title)
        assertEquals(listOf("root", "alpha", "child", "zebra"), section.entries.map { it.categoryId })
        assertEquals(listOf(0, 1, 2, 1), section.entries.map { it.depth })
    }

    @Test
    fun deduplicatesCategoryIdsAndKeepsFirstValue() {
        val categories = listOf(
            CategoryNode("same", "Original"),
            CategoryNode("same", "Duplicate"),
            CategoryNode("child", "Child", parentId = "same"),
        )

        val section = LedgerPresentation.buildCategoryPickerSections(categories).single()
        assertEquals("Original", section.title)
        assertEquals(listOf("Original", "Child"), section.entries.map { it.displayName })
    }

    @Test
    fun treatsOrphanedCategoriesAsRoots() {
        val categories = listOf(
            CategoryNode("orphan", "Orphan", parentId = "deleted"),
            CategoryNode("child", "Child", parentId = "orphan"),
            CategoryNode("root", "Root"),
        )

        val sections = LedgerPresentation.buildCategoryPickerSections(categories)
        assertEquals(listOf("Orphan", "Root"), sections.map { it.title })
        assertEquals(listOf("orphan", "child"), sections.first().entries.map { it.categoryId })
    }

    @Test
    fun sortsNamesCaseInsensitivelyAndUsesIdAsTieBreaker() {
        val sections = LedgerPresentation.buildCategoryPickerSections(
            listOf(
                CategoryNode("z", "Alpha"),
                CategoryNode("m", "Beta"),
                CategoryNode("a", "alpha"),
            ),
        )

        assertEquals(listOf("a", "z", "m"), sections.map { it.entries.single().categoryId })
    }

    @Test
    fun skipsRootlessCyclesWithoutRecursingForever() {
        val cycle = listOf(
            CategoryNode("self", "Self", parentId = "self"),
            CategoryNode("first", "First", parentId = "second"),
            CategoryNode("second", "Second", parentId = "first"),
        )

        assertTrue(LedgerPresentation.buildCategoryPickerSections(cycle).isEmpty())
    }

    @Test
    fun buildsBreadcrumbWithoutRepeatingSelectedCategory() {
        val categories = listOf(
            CategoryNode("home", "Home"),
            CategoryNode("groceries", "Groceries", parentId = "home"),
            CategoryNode("market", "Market", parentId = "groceries"),
        ).associateBy { it.id }

        assertEquals("Home › Groceries", LedgerPresentation.categoryBreadcrumb("market", categories))
    }

    @Test
    fun breadcrumbStopsAtMissingParentsAndCycles() {
        val orphan = CategoryNode("orphan", "Orphan", parentId = "deleted")
        val first = CategoryNode("first", "First", parentId = "second")
        val second = CategoryNode("second", "Second", parentId = "first")
        val categories = listOf(orphan, first, second).associateBy { it.id }

        assertNull(LedgerPresentation.categoryBreadcrumb("orphan", categories))
        assertNull(LedgerPresentation.categoryBreadcrumb("missing", categories))
        assertEquals("Second", LedgerPresentation.categoryBreadcrumb("first", categories))
    }

    @Test
    fun filtersByKindAndUncategorizedState() {
        val expense = candidate(categoryIds = listOf("food"))
        val income = candidate(kind = LedgerTransactionKind.INCOME)
        val uncategorizedExpense = candidate(categoryIds = listOf("food", null))

        assertTrue(matches(expense, filter = TransactionFilterKind.EXPENSE))
        assertFalse(matches(income, filter = TransactionFilterKind.EXPENSE))
        assertTrue(matches(income, filter = TransactionFilterKind.INCOME))
        assertTrue(matches(candidate(kind = LedgerTransactionKind.TRANSFER), filter = TransactionFilterKind.TRANSFER))
        assertTrue(matches(income, filter = TransactionFilterKind.ALL))
        assertTrue(matches(uncategorizedExpense, filter = TransactionFilterKind.UNCATEGORIZED))
        assertFalse(matches(expense, filter = TransactionFilterKind.UNCATEGORIZED))
        assertFalse(matches(candidate(kind = LedgerTransactionKind.INCOME, categoryIds = listOf(null)), filter = TransactionFilterKind.UNCATEGORIZED))
    }

    @Test
    fun quickUncategorizedMatchesExpenseWithAnUncategorizedMovement() {
        assertTrue(matches(candidate(categoryIds = listOf(null)), quickFilter = TransactionQuickFilterKind.UNCATEGORIZED))
        assertFalse(matches(candidate(categoryIds = listOf("food")), quickFilter = TransactionQuickFilterKind.UNCATEGORIZED))
    }

    @Test
    fun needsReceiptAndCashQuickFiltersUseTransactionProperties() {
        assertTrue(matches(candidate(), quickFilter = TransactionQuickFilterKind.NEEDS_RECEIPT))
        assertFalse(matches(candidate(hasAttachments = true), quickFilter = TransactionQuickFilterKind.NEEDS_RECEIPT))
        assertTrue(matches(candidate(hasCashAccount = true), quickFilter = TransactionQuickFilterKind.CASH))
        assertFalse(matches(candidate(), quickFilter = TransactionQuickFilterKind.CASH))
    }

    @Test
    fun filtersOnAnyAccountMovement() {
        val transaction = candidate(accountIds = listOf("checking", "cash"))

        assertTrue(matches(transaction, accountId = "cash"))
        assertFalse(matches(transaction, accountId = "savings"))
        assertTrue(matches(transaction))
    }

    @Test
    fun filtersCategoriesDirectlyOrThroughDescendants() {
        val categories = listOf(
            CategoryNode("food", "Food"),
            CategoryNode("dining", "Dining", parentId = "food"),
        ).associateBy { it.id }
        val transaction = candidate(categoryIds = listOf("dining"))

        assertTrue(matches(transaction, categoryId = "food", categoriesById = categories))
        assertFalse(matches(transaction, categoryId = "food", includesCategoryDescendants = false, categoriesById = categories))
        assertTrue(matches(transaction, categoryId = "dining", includesCategoryDescendants = false, categoriesById = categories))
    }

    @Test
    fun filtersSearchTokensAcrossFields() {
        val transaction = candidate(searchableFields = listOf("Café on Main", "Cash account"))

        assertTrue(matches(transaction, query = "cafe cash"))
        assertFalse(matches(transaction, query = "cafe savings"))
        assertTrue(matches(transaction, query = "   "))
    }

    private fun candidate(
        kind: LedgerTransactionKind = LedgerTransactionKind.EXPENSE,
        categoryIds: List<String?> = listOf("food"),
        accountIds: List<String> = listOf("checking"),
        hasCashAccount: Boolean = false,
        hasAttachments: Boolean = false,
        searchableFields: List<String> = listOf("Groceries"),
    ) = TransactionFilterCandidate(kind, categoryIds, accountIds, hasCashAccount, hasAttachments, searchableFields)

    private fun matches(
        transaction: TransactionFilterCandidate,
        filter: TransactionFilterKind = TransactionFilterKind.ALL,
        quickFilter: TransactionQuickFilterKind = TransactionQuickFilterKind.NONE,
        accountId: String? = null,
        categoryId: String? = null,
        includesCategoryDescendants: Boolean = true,
        categoriesById: Map<String, CategoryNode> = emptyMap(),
        query: String = "",
    ) = LedgerPresentation.matchesTransactionFilter(
        transaction,
        TransactionFilterCriteria(filter, quickFilter, accountId, categoryId, includesCategoryDescendants, categoriesById, query),
    )
}
