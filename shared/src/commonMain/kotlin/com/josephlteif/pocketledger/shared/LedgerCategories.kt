package com.josephlteif.pocketledger.shared

data class CategoryNode(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val includeInTotals: Boolean = true,
    val isArchived: Boolean = false,
)

object LedgerCategories {
    const val BALANCE_ADJUSTMENT_ID: String = "6BFD8D43-EBD4-4B87-A024-A51032A440A1"
    private const val LEGACY_ADJUSTMENT_NAME: String = "Modified Bal."
    private const val UNCATEGORIZED_LABEL: String = "Uncategorized"

    /** Cycle-safe ancestor chain starting with [categoryId] and walking up to the root. */
    fun ancestors(
        categoryId: String,
        byId: Map<String, CategoryNode>,
    ): List<String> {
        val chain = mutableListOf<String>()
        val visited = HashSet<String>()
        var currentId: String? = categoryId
        while (currentId != null && visited.add(currentId)) {
            val current = byId[currentId] ?: break
            chain.add(currentId)
            currentId = current.parentId
        }
        return chain
    }

    /** Formats a category's full hierarchy ("Parent / Child") or "Uncategorized". */
    fun path(
        categoryId: String?,
        byId: Map<String, CategoryNode>,
    ): String {
        if (categoryId == null) return UNCATEGORIZED_LABEL
        val names = ancestors(categoryId, byId).asReversed().mapNotNull { byId[it]?.name }
        return if (names.isEmpty()) UNCATEGORIZED_LABEL else names.joinToString(" / ")
    }

    /** Matches Swift LedgerIndex.categoryMatches(_:selectedCategoryID:). */
    fun matches(
        categoryId: String?,
        selectedCategoryId: String?,
        byId: Map<String, CategoryNode>,
    ): Boolean {
        if (selectedCategoryId == null) return true
        if (categoryId == null) return false
        if (categoryId == selectedCategoryId) return true
        return selectedCategoryId in ancestors(categoryId, byId)
    }

    /** Matches Swift LedgerIndex.categoryIsIncluded(_:categoriesByID:categoryAncestorsByID:balanceAdjustmentOverride:). */
    fun isIncludedInTotals(
        categoryId: String?,
        byId: Map<String, CategoryNode>,
        balanceAdjustmentOverride: Boolean? = null,
    ): Boolean {
        if (categoryId == null) return true
        for (id in ancestors(categoryId, byId)) {
            val category = byId[id] ?: break
            val isLegacyAdjustment = isLegacyBalanceAdjustment(category)
            val isAdjustment = id.equals(BALANCE_ADJUSTMENT_ID, ignoreCase = true) || isLegacyAdjustment
            if (balanceAdjustmentOverride != null && isAdjustment) {
                if (!balanceAdjustmentOverride) return false
                continue
            }
            if (isLegacyAdjustment || !category.includeInTotals) return false
        }
        return true
    }

    private fun isLegacyBalanceAdjustment(category: CategoryNode): Boolean =
        category.parentId == null &&
            category.name.trim().equals(LEGACY_ADJUSTMENT_NAME, ignoreCase = true)
}
