package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.LedgerCategories
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val ShortDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

fun formatEpochDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().format(ShortDateFormatter)

fun localDateToEpochMillis(date: LocalDate): Long =
    date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

fun epochMillisToLocalDate(epochMillis: Long): LocalDate =
    Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable
fun LedgerSectionHeader(
    title: String,
    trailing: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalLedgerColors.current
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = colors.textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
        )
        if (trailing != null) {
            Text(
                text = trailing,
                color = colors.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
fun TabularAmountText(
    text: String,
    color: Color,
    fontSize: TextUnit = 15.sp,
    fontWeight: FontWeight = FontWeight.SemiBold,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        style = TextStyle(fontFeatureSettings = "tnum"),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
fun LedgerEmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(shape = CircleShape, color = colors.accent.copy(alpha = 0.12f)) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.padding(12.dp).size(24.dp),
                )
            }
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = body,
                color = colors.textSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) {
                    Text(actionLabel, color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerDatePickerRow(
    label: String,
    date: LocalDate,
    onDateSelected: (LocalDate) -> Unit,
    enabled: Boolean = true,
    maxDate: LocalDate? = null,
    minDate: LocalDate? = null,
) {
    val colors = LocalLedgerColors.current
    var showPicker by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceElevated.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, colors.divider),
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled) { showPicker = true },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.DateRange,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Text(label, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            Text(
                text = date.format(ShortDateFormatter),
                color = if (enabled) colors.accent else colors.textSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }

    if (showPicker) {
        val initialUtcMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val maxUtc = maxDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        val minUtc = minDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialUtcMillis,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    if (maxUtc != null && utcTimeMillis > maxUtc) return false
                    if (minUtc != null && utcTimeMillis < minUtc) return false
                    return true
                }
            },
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                            onDateSelected(picked)
                        }
                        showPicker = false
                    },
                ) { Text("Done", color = colors.accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("Cancel", color = colors.textSecondary) }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
fun LedgerConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(title, color = colors.textPrimary, fontWeight = FontWeight.SemiBold) },
        text = { Text(body, color = colors.textSecondary, fontSize = 14.sp) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    confirmLabel,
                    color = if (destructive) colors.expense else colors.accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = colors.textSecondary) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryBreadcrumbPickerField(
    label: String,
    categories: List<LedgerCategoryEntity>,
    selectedCategoryId: String?,
    allowNone: Boolean = true,
    allowParentsWithChildren: Boolean = true,
    noneLabel: String = "Uncategorized",
    onSelect: (String?) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var showSheet by remember { mutableStateOf(false) }
    val nodes = remember(categories) {
        categories.associate {
            it.id to CategoryNode(it.id, it.name, it.parentId, it.includeInTotals, it.isArchived)
        }
    }
    val parentIds = remember(categories) { categories.mapNotNull { it.parentId }.toSet() }
    val selectedPath = remember(selectedCategoryId, nodes) {
        selectedCategoryId?.let { LedgerCategories.path(it, nodes) } ?: noneLabel
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceElevated.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, colors.divider),
        modifier = Modifier.fillMaxWidth().clickable { showSheet = true },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(2.dp))
                Text(
                    selectedPath,
                    color = if (selectedCategoryId != null) colors.textPrimary else colors.textSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary)
        }
    }

    if (showSheet) {
        var query by remember { mutableStateOf("") }
        val active = remember(categories, nodes, allowParentsWithChildren) {
            categories.filter { !it.isArchived && (allowParentsWithChildren || it.id !in parentIds) }
                .map { it to (LedgerCategories.path(it.id, nodes) ?: it.name) }
                .sortedBy { it.second.lowercase() }
        }
        val filtered = remember(active, query) {
            val q = query.trim().lowercase()
            if (q.isEmpty()) active else active.filter { it.second.lowercase().contains(q) }
        }
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.background,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(label, color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    IconButton(onClick = { showSheet = false }) {
                        Icon(Icons.Filled.Close, contentDescription = "Close", tint = colors.textSecondary)
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search categories") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = colors.textSecondary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    if (allowNone && query.isBlank()) {
                        item {
                            CategoryPickerRow(
                                text = noneLabel,
                                selected = selectedCategoryId == null,
                                onClick = { onSelect(null); showSheet = false },
                            )
                            HorizontalDivider(color = colors.divider)
                        }
                    }
                    items(filtered, key = { it.first.id }) { (cat, path) ->
                        CategoryPickerRow(
                            text = path,
                            selected = selectedCategoryId == cat.id,
                            onClick = { onSelect(cat.id); showSheet = false },
                        )
                        HorizontalDivider(color = colors.divider)
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryPickerRow(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalLedgerColors.current
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = if (selected) colors.accent else colors.textPrimary,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
        }
    }
}
