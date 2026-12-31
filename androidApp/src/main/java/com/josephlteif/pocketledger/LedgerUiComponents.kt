package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.path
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
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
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
import java.util.Locale

private val ShortDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")
private val LowercaseDateConnectors = setOf("at", "of", "de", "du", "en", "à", "am", "pm")

fun capitalizeDateText(raw: String, locale: Locale = Locale.getDefault()): String {
    if (raw.isEmpty()) return raw
    return Regex("""\p{L}+""").replace(raw) { match ->
        val word = match.value
        if (match.range.first > 0 && word.lowercase(locale) in LowercaseDateConnectors) {
            word
        } else {
            word.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberExpandedSheetState(): SheetState {
    val dismissThresholdPx = with(LocalDensity.current) { 180.dp.toPx() }
    var expandedOffset by remember { mutableFloatStateOf(Float.NaN) }
    var stateRef by remember { mutableStateOf<SheetState?>(null) }
    val state = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            if (target != SheetValue.Hidden) return@rememberModalBottomSheetState true
            val currentOffset = runCatching { stateRef?.requireOffset() }.getOrNull() ?: return@rememberModalBottomSheetState false
            val baseOffset = expandedOffset
            if (baseOffset.isNaN()) false else (currentOffset - baseOffset) >= dismissThresholdPx
        },
    )
    stateRef = state
    LaunchedEffect(state) {
        snapshotFlow { state.currentValue to runCatching { state.requireOffset() }.getOrNull() }
            .collect { (value, offset) ->
                if (value == SheetValue.Expanded && offset != null && (expandedOffset.isNaN() || offset < expandedOffset)) {
                    expandedOffset = offset
                }
            }
    }
    return state
}

fun formatEpochDate(epochMillis: Long): String =
    capitalizeDateText(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().format(ShortDateFormatter))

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
                text = capitalizeDateText(date.format(ShortDateFormatter)),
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
            sheetState = rememberExpandedSheetState(),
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

object LedgerIcons {
    val Eye: ImageVector by lazy {
        ImageVector.Builder("Eye", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(2f, 12f)
                curveTo(4.5f, 7.5f, 8.2f, 5.5f, 12f, 5.5f)
                curveTo(15.8f, 5.5f, 19.5f, 7.5f, 22f, 12f)
                curveTo(19.5f, 16.5f, 15.8f, 18.5f, 12f, 18.5f)
                curveTo(8.2f, 18.5f, 4.5f, 16.5f, 2f, 12f)
                close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 9.2f)
                arcTo(2.8f, 2.8f, 0f, true, true, 11.99f, 9.2f)
                close()
            }
        }.build()
    }

    val EyeOff: ImageVector by lazy {
        ImageVector.Builder("EyeOff", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3f, 3f)
                lineTo(21f, 21f)
                moveTo(10.6f, 10.6f)
                arcTo(2.5f, 2.5f, 0f, false, false, 13.4f, 13.4f)
                moveTo(9.4f, 5.8f)
                curveTo(10.2f, 5.6f, 11.1f, 5.5f, 12f, 5.5f)
                curveTo(15.8f, 5.5f, 19.5f, 7.5f, 22f, 12f)
                curveTo(21.1f, 13.6f, 20f, 15f, 18.7f, 16f)
                moveTo(6.3f, 7.2f)
                curveTo(4.6f, 8.3f, 3.1f, 10f, 2f, 12f)
                curveTo(4.5f, 16.5f, 8.2f, 18.5f, 12f, 18.5f)
                curveTo(13.5f, 18.5f, 15f, 18.1f, 16.4f, 17.5f)
            }
        }.build()
    }

    val Sliders: ImageVector by lazy {
        ImageVector.Builder("Sliders", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(4f, 6f); lineTo(20f, 6f)
                moveTo(4f, 12f); lineTo(20f, 12f)
                moveTo(4f, 18f); lineTo(20f, 18f)
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(9f, 4f); arcTo(2f, 2f, 0f, true, true, 8.99f, 4f); close()
                moveTo(15f, 10f); arcTo(2f, 2f, 0f, true, true, 14.99f, 10f); close()
                moveTo(10f, 16f); arcTo(2f, 2f, 0f, true, true, 9.99f, 16f); close()
            }
        }.build()
    }

    val SwapHoriz: ImageVector by lazy {
        ImageVector.Builder("SwapHoriz", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(7f, 8f); lineTo(19f, 8f)
                moveTo(15f, 4f); lineTo(19f, 8f); lineTo(15f, 12f)
                moveTo(17f, 16f); lineTo(5f, 16f)
                moveTo(9f, 12f); lineTo(5f, 16f); lineTo(9f, 20f)
            }
        }.build()
    }

    val Tag: ImageVector by lazy {
        ImageVector.Builder("Tag", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(20.6f, 13.4f)
                lineTo(13.4f, 20.6f)
                arcTo(2f, 2f, 0f, false, true, 10.6f, 20.6f)
                lineTo(3.5f, 13.5f)
                lineTo(3.5f, 3.5f)
                lineTo(13.5f, 3.5f)
                lineTo(20.6f, 10.6f)
                arcTo(2f, 2f, 0f, false, true, 20.6f, 13.4f)
                close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(8.5f, 7f); arcTo(1.5f, 1.5f, 0f, true, true, 8.49f, 7f); close()
            }
        }.build()
    }

    val Bank: ImageVector by lazy {
        ImageVector.Builder("Bank", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3f, 9f); lineTo(12f, 4f); lineTo(21f, 9f); close()
                moveTo(5f, 10f); lineTo(5f, 18f)
                moveTo(9.5f, 10f); lineTo(9.5f, 18f)
                moveTo(14.5f, 10f); lineTo(14.5f, 18f)
                moveTo(19f, 10f); lineTo(19f, 18f)
                moveTo(3f, 20f); lineTo(21f, 20f)
            }
        }.build()
    }

    val Cash: ImageVector by lazy {
        ImageVector.Builder("Cash", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3f, 7f); lineTo(21f, 7f); lineTo(21f, 17f); lineTo(3f, 17f); close()
                moveTo(12f, 9.5f); arcTo(2.5f, 2.5f, 0f, true, true, 11.99f, 9.5f); close()
            }
        }.build()
    }

    val Diamond: ImageVector by lazy {
        ImageVector.Builder("Diamond", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 3f); lineTo(21f, 12f); lineTo(12f, 21f); lineTo(3f, 12f); close()
            }
        }.build()
    }

    val TrendUp: ImageVector by lazy {
        ImageVector.Builder("TrendUp", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3f, 17f); lineTo(9f, 11f); lineTo(13f, 15f); lineTo(21f, 7f)
                moveTo(16f, 7f); lineTo(21f, 7f); lineTo(21f, 12f)
            }
        }.build()
    }

    val ArrowDownLeft: ImageVector by lazy {
        ImageVector.Builder("ArrowDownLeft", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(17f, 7f); lineTo(7f, 17f)
                moveTo(15f, 17f); lineTo(7f, 17f); lineTo(7f, 9f)
            }
        }.build()
    }
}

@Composable
fun LedgerToolbarPill(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalLedgerColors.current
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = colors.surfaceElevated.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, colors.divider),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
fun LedgerBackCircleButton(onClick: () -> Unit) {
    val colors = LocalLedgerColors.current
    Surface(
        shape = CircleShape,
        color = colors.surfaceElevated.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, colors.divider),
        modifier = Modifier.padding(start = 8.dp).size(40.dp).clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = colors.textPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun LedgerMonthPillSwitcher(
    label: String,
    canPrevious: Boolean,
    canNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalLedgerColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CircleShape,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.divider),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onPrevious, enabled = canPrevious) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "Previous",
                    tint = if (canPrevious) colors.textPrimary else colors.textTertiary,
                )
            }
            Text(
                text = label,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            IconButton(onClick = onNext, enabled = canNext) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Next",
                    tint = if (canNext) colors.textPrimary else colors.textTertiary,
                )
            }
        }
    }
}

@Composable
fun LedgerPrivacyGate(
    onReveal: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = LedgerIcons.EyeOff,
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(48.dp),
        )
        Text(
            text = "Financial amounts hidden",
            color = colors.textPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Reveal amounts to continue editing.",
            color = colors.textSecondary,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onReveal) {
            Icon(LedgerIcons.Eye, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Reveal", color = colors.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        TextButton(onClick = onClose) {
            Text("Close editor", color = colors.accent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
    }
}

fun accountTypeIcon(type: String): ImageVector = when (type) {
    "bankAccount" -> LedgerIcons.Bank
    "physicalAsset" -> LedgerIcons.Diamond
    "investment" -> LedgerIcons.TrendUp
    else -> LedgerIcons.Cash
}

@Composable
fun AccountTypeBadgeIcon(
    type: String,
    tint: Color = LocalLedgerColors.current.income,
    size: Int = 36,
) {
    val colors = LocalLedgerColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = colors.surfaceElevated,
        border = BorderStroke(0.75.dp, colors.divider),
        modifier = Modifier.size(size.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = accountTypeIcon(type),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size((size * 0.52f).dp),
            )
        }
    }
}
