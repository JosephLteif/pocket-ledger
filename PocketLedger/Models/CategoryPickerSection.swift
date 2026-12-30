import Foundation
import LedgerShared

struct CategoryPickerSection: Identifiable {
    struct Entry: Identifiable {
        let category: LedgerCategory
        let depth: Int

        var id: UUID { category.id }

        var label: String {
            guard depth > 0 else { return category.displayName }
            return "\(String(repeating: "  ", count: depth))\(category.displayName)"
        }
    }

    let title: String
    let entries: [Entry]

    var id: UUID { entries[0].category.id }

    static func make(from categories: [LedgerCategory]) -> [CategoryPickerSection] {
        let sharedCategories = categories.map { category in
            LedgerShared.CategoryNode(
                id: category.id.uuidString,
                name: category.displayName,
                parentId: category.parentID?.uuidString,
                includeInTotals: category.includeInTotals,
                isArchived: category.isArchived
            )
        }
        let categoriesByID = Dictionary(categories.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        return LedgerPresentation.shared.buildCategoryPickerSections(categories: sharedCategories).compactMap { section in
            let entries = section.entries.compactMap { item -> Entry? in
                guard let id = UUID(uuidString: item.categoryId), let category = categoriesByID[id] else { return nil }
                return Entry(category: category, depth: Int(item.depth))
            }
            guard !entries.isEmpty else { return nil }
            return CategoryPickerSection(title: section.title, entries: entries)
        }
    }

    static func breadcrumb(
        for category: LedgerCategory,
        categoriesByID: [UUID: LedgerCategory]
    ) -> String? {
        var sharedCategoriesByID = Dictionary(uniqueKeysWithValues: categoriesByID.values.map { item in
            (item.id.uuidString, LedgerShared.CategoryNode(
                id: item.id.uuidString,
                name: item.displayName,
                parentId: item.parentID?.uuidString,
                includeInTotals: item.includeInTotals,
                isArchived: item.isArchived
            ))
        })
        sharedCategoriesByID[category.id.uuidString] = LedgerShared.CategoryNode(
            id: category.id.uuidString,
            name: category.displayName,
            parentId: category.parentID?.uuidString,
            includeInTotals: category.includeInTotals,
            isArchived: category.isArchived
        )
        return LedgerPresentation.shared.categoryBreadcrumb(
            categoryId: category.id.uuidString,
            categoriesById: sharedCategoriesByID
        )
    }

}
