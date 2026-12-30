package com.josephlteif.pocketledger.shared

data class LedgerCategoryPickerEntry(
    val categoryId: String,
    val displayName: String,
    val depth: Int,
)

data class LedgerCategoryPickerSection(
    val title: String,
    val entries: List<LedgerCategoryPickerEntry>,
)

enum class LedgerTransactionKind { EXPENSE, INCOME, TRANSFER }

enum class TransactionFilterKind { ALL, EXPENSE, INCOME, TRANSFER, UNCATEGORIZED }

enum class TransactionQuickFilterKind { NONE, THIS_MONTH, UNCATEGORIZED, NEEDS_RECEIPT, CASH }

data class TransactionFilterCandidate(
    val transactionKind: LedgerTransactionKind,
    val categoryIds: List<String?>,
    val accountIds: List<String>,
    val hasCashAccount: Boolean,
    val hasAttachments: Boolean,
    val searchableFields: List<String>,
)

data class TransactionFilterCriteria(
    val filterKind: TransactionFilterKind,
    val quickFilter: TransactionQuickFilterKind,
    val accountId: String?,
    val categoryId: String?,
    val includesCategoryDescendants: Boolean,
    val categoriesById: Map<String, CategoryNode>,
    val query: String,
)

object LedgerPresentation {
    fun buildCategoryPickerSections(categories: List<CategoryNode>): List<LedgerCategoryPickerSection> {
        val unique = categories.distinctBy { it.id }
        val categoriesById = unique.associateBy { it.id }
        val childrenByParentId = unique.groupBy { it.parentId }
        val roots = unique.filter { category ->
            val parentId = category.parentId
            parentId == null || parentId !in categoriesById
        }
        return sorted(roots).map { root ->
            val entries = mutableListOf<LedgerCategoryPickerEntry>()
            appendDepthFirst(root, 0, childrenByParentId, mutableSetOf(), entries)
            LedgerCategoryPickerSection(root.name, entries)
        }
    }

    fun categoryBreadcrumb(categoryId: String, categoriesById: Map<String, CategoryNode>): String? {
        var parentId = categoriesById[categoryId]?.parentId
        val visited = mutableSetOf(categoryId)
        val ancestors = mutableListOf<String>()
        while (parentId != null && visited.add(parentId)) {
            val parent = categoriesById[parentId] ?: break
            ancestors.add(parent.name)
            parentId = parent.parentId
        }
        return ancestors.asReversed().takeIf { it.isNotEmpty() }?.joinToString(" › ")
    }

    fun matchesTransactionFilter(
        transaction: TransactionFilterCandidate,
        criteria: TransactionFilterCriteria,
    ): Boolean {
        val uncategorized = transaction.transactionKind == LedgerTransactionKind.EXPENSE &&
            transaction.categoryIds.any { it == null }
        val kindMatches = when (criteria.filterKind) {
            TransactionFilterKind.ALL -> true
            TransactionFilterKind.EXPENSE -> transaction.transactionKind == LedgerTransactionKind.EXPENSE
            TransactionFilterKind.INCOME -> transaction.transactionKind == LedgerTransactionKind.INCOME
            TransactionFilterKind.TRANSFER -> transaction.transactionKind == LedgerTransactionKind.TRANSFER
            TransactionFilterKind.UNCATEGORIZED -> uncategorized
        }
        if (!kindMatches) return false
        if (criteria.quickFilter == TransactionQuickFilterKind.UNCATEGORIZED && !uncategorized) return false
        if (criteria.quickFilter == TransactionQuickFilterKind.NEEDS_RECEIPT && transaction.hasAttachments) return false
        if (criteria.quickFilter == TransactionQuickFilterKind.CASH && !transaction.hasCashAccount) return false
        if (criteria.accountId != null && criteria.accountId !in transaction.accountIds) return false
        val selectedCategoryId = criteria.categoryId
        if (selectedCategoryId != null && transaction.categoryIds.none { candidateCategoryId ->
                candidateCategoryId != null && (
                    if (criteria.includesCategoryDescendants) {
                        LedgerCategories.matches(candidateCategoryId, selectedCategoryId, criteria.categoriesById)
                    } else candidateCategoryId == selectedCategoryId
                )
            }) return false
        return criteria.query.isBlank() || LedgerSearch.matches(criteria.query, transaction.searchableFields)
    }

    private fun appendDepthFirst(
        category: CategoryNode,
        depth: Int,
        childrenByParentId: Map<String?, List<CategoryNode>>,
        visited: MutableSet<String>,
        entries: MutableList<LedgerCategoryPickerEntry>,
    ) {
        if (!visited.add(category.id)) return
        entries.add(LedgerCategoryPickerEntry(category.id, category.name, depth))
        sorted(childrenByParentId[category.id].orEmpty()).forEach { child ->
            appendDepthFirst(child, depth + 1, childrenByParentId, visited, entries)
        }
    }

    private fun sorted(categories: List<CategoryNode>): List<CategoryNode> =
        categories.sortedWith(compareBy<CategoryNode> { it.name.lowercase() }.thenBy { it.id })
}
