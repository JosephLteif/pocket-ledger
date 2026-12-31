package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.LedgerCategories
import com.josephlteif.pocketledger.shared.LedgerCategoryPickerSection
import com.josephlteif.pocketledger.shared.LedgerPresentation

private val CategoryIconPresets: List<Pair<String, String>> = listOf(
    "tag" to "🏷️",
    "fork.knife" to "🍽️",
    "house" to "🏠",
    "car" to "🚗",
    "cart" to "🛒",
    "bag" to "🛍️",
    "heart" to "❤️",
    "cross.case" to "🩺",
    "gamecontroller" to "🎮",
    "book" to "📚",
    "airplane" to "✈️",
    "fuelpump" to "⛽",
    "phone" to "📱",
    "gift" to "🎁",
    "lightbulb" to "💡",
    "creditcard" to "💳",
    "banknote" to "💵",
    "repeat" to "🔁",
    "pawprint" to "🐾",
    "leaf" to "🌿",
    "wrench.and.screwdriver" to "🔧",
)

fun categoryIconGlyph(systemImage: String, name: String): String {
    val firstCodePoint = name.trim().codePoints().findFirst().orElse(-1)
    if (firstCodePoint > 0x2600) {
        return String(Character.toChars(firstCodePoint))
    }
    return CategoryIconPresets.firstOrNull { it.first == systemImage }?.second ?: "🏷️"
}

internal fun categoryPickerSectionsForAndroid(categories: List<LedgerCategoryEntity>): List<LedgerCategoryPickerSection> =
    LedgerPresentation.buildCategoryPickerSections(categories.map {
        CategoryNode(it.id, it.name, it.parentId, it.includeInTotals, it.isArchived)
    })

internal fun categoryBreadcrumbForAndroid(categoryId: String, categoriesById: Map<String, CategoryNode>): String? =
    LedgerPresentation.categoryBreadcrumb(categoryId, categoriesById)

@Composable
fun CategoriesMainScreen(
    categories: List<LedgerCategoryEntity>,
    categoryNodes: Map<String, CategoryNode>,
    onSaveCategory: (existingId: String?, name: String, parentId: String?, includeInTotals: Boolean, systemImage: String) -> Unit,
    onSetArchived: (LedgerCategoryEntity, Boolean) -> Unit,
    onDeleteCategory: (CategoryUiItem) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var drillParentId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingCategory by remember { mutableStateOf<LedgerCategoryEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<LedgerCategoryEntity?>(null) }

    val active = remember(categories) { categories.filter { !it.isArchived } }
    val archived = remember(categories) { categories.filter { it.isArchived } }
    val activeIds = remember(active) { active.map { it.id }.toSet() }
    val drillParent = drillParentId?.let { id -> active.firstOrNull { it.id == id } }
    androidx.activity.compose.BackHandler(enabled = drillParent != null) {
        drillParentId = drillParent?.parentId?.takeIf { it in activeIds }
    }
    val editingCategoryId = editingCategory?.id
    val activeById = remember(active) { active.associateBy { it.id } }
    val pickerSections = remember(active) { categoryPickerSectionsForAndroid(active) }
    val parentOptions = remember(active, categoryNodes, editingCategoryId) {
        active.filter { category ->
            category.id != editingCategoryId &&
                (editingCategoryId == null || !LedgerCategories.matches(category.id, editingCategoryId, categoryNodes))
        }
    }

    val displayed = remember(pickerSections, drillParent, activeById) {
        val orderedIds = if (drillParent == null) pickerSections.mapNotNull { it.entries.firstOrNull()?.categoryId }
        else pickerSections.flatMap { it.entries }.filter { activeById[it.categoryId]?.parentId == drillParent.id }.map { it.categoryId }
        orderedIds.mapNotNull(activeById::get)
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (drillParent != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = { drillParentId = drillParent.parentId?.takeIf { it in activeIds } }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.textPrimary)
                    }
                    Column {
                        val breadcrumb = categoryBreadcrumbForAndroid(drillParent.id, categoryNodes)
                        Text(listOfNotNull(breadcrumb, drillParent.name).joinToString(" › "), color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("Subcategories", color = colors.textSecondary, fontSize = 12.sp)
                    }
                }
                Button(
                    onClick = { editingCategory = null; showEditor = true },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary),
                ) { Text("Add", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            }
        } else {
            PlanningHeaderRow(
                title = "Categories",
                subtitle = "Make every expense easy to understand",
                actionLabel = "Add",
                onAction = { editingCategory = null; showEditor = true },
            )
        }

        if (displayed.isEmpty()) {
            LedgerCard {
                Text(
                    if (drillParent == null) "Add a top-level category to organize your transactions."
                    else "Add subcategories to make expenses easier to organize.",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                )
            }
        } else {
            // 2-column grid matching iOS CategoriesView
            displayed.chunked(2).forEach { rowItems ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowItems.forEach { cat ->
                        val childCount = active.count { it.parentId == cat.id }
                        CategoryGridTile(
                            category = cat,
                            childCount = childCount,
                            isRoot = drillParent == null,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (drillParent == null || childCount > 0) drillParentId = cat.id
                            },
                            onEdit = { editingCategory = cat; showEditor = true },
                            onArchive = { onSetArchived(cat, true) },
                            onDelete = { deleteTarget = cat },
                        )
                    }
                    if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        if (drillParent == null && archived.isNotEmpty()) {
            LedgerSectionHeader("Archived", "${archived.size}")
            LedgerCard {
                archived.forEachIndexed { idx, cat ->
                    if (idx > 0) HorizontalDivider(color = colors.divider)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(shape = CircleShape, color = colors.surfaceElevated) {
                            Text(categoryIconGlyph(cat.systemImage, cat.name), modifier = Modifier.padding(8.dp), fontSize = 15.sp)
                        }
                        Text(
                            listOfNotNull(categoryBreadcrumbForAndroid(cat.id, categoryNodes), cat.name).joinToString(" › "),
                            color = colors.textSecondary,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(onClick = { onSetArchived(cat, false) }) {
                            Text("Restore", color = colors.accent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        CategoryEditorSheet(
            existing = editingCategory,
            defaultParentId = editingCategory?.parentId ?: drillParent?.id,
            parentCategories = parentOptions,
            categoryNodes = categoryNodes,
            onDismiss = { showEditor = false; editingCategory = null },
            onSave = { name, parentId, include, icon ->
                onSaveCategory(editingCategory?.id, name, parentId, include, icon)
                showEditor = false
                editingCategory = null
            },
        )
    }
    deleteTarget?.let { target ->
        LedgerConfirmDialog(
            title = "Delete ${target.name}?",
            body = "Categories used by subcategories, transactions, or budgets cannot be deleted. Archive instead to hide it.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = {
                onDeleteCategory(CategoryUiItem(target.id, target.name, target.name, target.includeInTotals, target.isArchived))
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
        )
    }
}

@Composable
private fun CategoryGridTile(
    category: LedgerCategoryEntity,
    childCount: Int,
    isRoot: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.heightIn(min = if (isRoot) 132.dp else 104.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = colors.surface,
        shadowElevation = 2.dp,
        border = BorderStroke(0.75.dp, colors.divider.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Surface(shape = RoundedCornerShape(12.dp), color = colors.surfaceElevated) {
                    Text(
                        categoryIconGlyph(category.systemImage, category.name),
                        modifier = Modifier.padding(9.dp),
                        fontSize = 18.sp,
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Options", tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Edit") }, onClick = { menuOpen = false; onEdit() })
                        DropdownMenuItem(text = { Text("Archive") }, onClick = { menuOpen = false; onArchive() })
                        DropdownMenuItem(text = { Text("Delete", color = colors.expense) }, onClick = { menuOpen = false; onDelete() })
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                category.name,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (isRoot) {
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            !category.includeInTotals -> "Excluded"
                            childCount == 0 -> "No subcategories"
                            childCount == 1 -> "1 subcategory"
                            else -> "$childCount subcategories"
                        },
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CategoryEditorSheet(
    existing: LedgerCategoryEntity?,
    defaultParentId: String?,
    parentCategories: List<LedgerCategoryEntity>,
    categoryNodes: Map<String, CategoryNode>,
    onDismiss: () -> Unit,
    onSave: (name: String, parentId: String?, includeInTotals: Boolean, systemImage: String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var parentId by rememberSaveable(existing?.id, defaultParentId) { mutableStateOf(defaultParentId) }
    var includeInTotals by rememberSaveable(existing?.id) { mutableStateOf(existing?.includeInTotals ?: true) }
    var systemImage by rememberSaveable(existing?.id) { mutableStateOf(existing?.systemImage ?: "tag") }
    val trimmed = name.trim()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberExpandedSheetState(),
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = colors.textSecondary) }
                Text(
                    if (existing != null) "Edit category" else "New category",
                    color = colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    enabled = trimmed.isNotEmpty(),
                    onClick = { onSave(trimmed, parentId, includeInTotals, systemImage) },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary),
                ) { Text("Save", fontWeight = FontWeight.SemiBold) }
            }

            LedgerCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = CircleShape, color = colors.accent.copy(alpha = 0.14f)) {
                        Text(categoryIconGlyph(systemImage, name), modifier = Modifier.padding(10.dp), fontSize = 20.sp)
                    }
                    Text(trimmed.ifEmpty { "Category preview" }, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                var parentExpanded by remember { mutableStateOf(false) }
                val parentById = remember(parentCategories) { parentCategories.associateBy { it.id } }
                val parentLabel = parentId?.let { id ->
                    parentById[id]?.let { parent ->
                        listOfNotNull(categoryBreadcrumbForAndroid(parent.id, categoryNodes), parent.name).joinToString(" › ")
                    }
                } ?: "Top-level category"
                val parentSections = remember(parentCategories) { categoryPickerSectionsForAndroid(parentCategories) }
                ExposedDropdownMenuBox(expanded = parentExpanded, onExpandedChange = { parentExpanded = it }) {
                    OutlinedTextField(
                        value = parentLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Parent category") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = parentExpanded) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(expanded = parentExpanded, onDismissRequest = { parentExpanded = false }) {
                        DropdownMenuItem(text = { Text("Top-level category") }, onClick = { parentId = null; parentExpanded = false })
                        parentSections.forEach { section ->
                            Text(section.title, color = colors.textSecondary, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                            section.entries.forEach { entry ->
                                parentById[entry.categoryId]?.let { parent ->
                                    val breadcrumb = categoryBreadcrumbForAndroid(parent.id, categoryNodes)
                                    DropdownMenuItem(
                                        text = { Text(listOfNotNull(breadcrumb, parent.name).joinToString(" › ")) },
                                        onClick = { parentId = parent.id; parentExpanded = false },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            LedgerCard {
                Text("Icon", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CategoryIconPresets.forEach { (code, glyph) ->
                        FilterChip(
                            selected = systemImage == code,
                            onClick = { systemImage = code },
                            label = { Text(glyph, fontSize = 16.sp) },
                        )
                    }
                }
            }

            LedgerCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Include in totals and metrics", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Switch(checked = includeInTotals, onCheckedChange = { includeInTotals = it })
                }
                Text(
                    if (includeInTotals) "Expenses in this category count toward totals and metrics."
                    else "Expenses in this category are kept in the ledger but excluded from totals and metrics.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
