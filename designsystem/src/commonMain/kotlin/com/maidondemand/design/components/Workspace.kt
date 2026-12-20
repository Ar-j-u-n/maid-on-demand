package com.maidondemand.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Numeric
import com.maidondemand.design.theme.Palette
import com.maidondemand.design.theme.Radius
import com.maidondemand.design.theme.Spacing

/*
 * Wide-screen pieces, for the admin portal in a browser: a side navigation in the ink of the tab bar, a search
 * field for toolbars, tables of records and an activity feed. They use the same flat white material, tokens and
 * pills as the phone apps, so the three clients read as one product.
 */

/**
 * The portal's frame: [nav] on the left at full height, [content] on the grey page to its right.
 */
@Composable
fun WorkspaceLayout(nav: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxSize().background(Palette.Canvas)) {
        nav()
        Column(Modifier.weight(1f).fillMaxHeight(), content = content)
    }
}

/**
 * Vertical navigation on ink: the product name at the top, one row per [items] (with an
 * optional count in [BarItem.badge]), then at the bottom who is signed in ([account]) and [footer], e.g. a sign-out
 * button.
 */
@Composable
fun SideNav(
    brand: String,
    caption: String?,
    items: List<BarItem>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    account: String? = null,
    footer: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier.width(248.dp).fillMaxHeight().background(Palette.Ink).padding(Spacing.l),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(Spacing.s)) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(Radius.s)).background(Palette.Leaf), contentAlignment = Alignment.Center) {
                Icon(AppIcons.Home, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.padding(start = Spacing.m)) {
                Text(brand, style = MaterialTheme.typography.titleMedium, color = Color.White)
                caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.65f)) }
            }
        }
        Spacer(Modifier.height(Spacing.l))
        items.forEach { item ->
            val isSelected = item.key == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(Radius.m))
                    .background(if (isSelected) Color.White.copy(alpha = 0.12f) else Color.Transparent)
                    .pressable(onClick = { onSelect(item.key) }, role = Role.Tab)
                    .semantics { this.selected = isSelected }
                    .padding(horizontal = Spacing.m),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(item.icon, contentDescription = null, tint = if (isSelected) Palette.Mint else Color.White.copy(alpha = 0.7f), modifier = Modifier.size(20.dp))
                Text(
                    item.label,
                    modifier = Modifier.weight(1f).padding(start = Spacing.m),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.8f),
                )
                item.badge?.let {
                    Text(
                        it,
                        modifier = Modifier.clip(CircleShape).background(Palette.Marigold).padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall.merge(Numeric),
                        color = Palette.Ink,
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        account?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(horizontal = Spacing.s)) }
        footer()
    }
}

/** A page's title row on wide screens: [title] with [subtitle] under it, and [actions] on the right. */
@Composable
fun PageHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().background(Color.White).padding(horizontal = Spacing.xl, vertical = Spacing.l),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        onBack?.let { IconAction(AppIcons.Back, "Back", it) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = Palette.Ink, modifier = Modifier.semantics { heading() })
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted) }
        }
        actions()
    }
    HorizontalDivider(color = Palette.Line)
}

/** A one-line search box for a toolbar. [onSearch] runs on Enter. */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: () -> Unit = {},
) {
    Row(
        modifier.height(44.dp).flat(RoundedCornerShape(Radius.m)).padding(horizontal = Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Search, contentDescription = null, tint = Palette.Muted, modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f).padding(start = Spacing.s), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Palette.Ink),
                cursorBrush = SolidColor(Palette.Leaf),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }, onDone = { onSearch() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Icon(
                AppIcons.Close,
                contentDescription = "Clear search",
                tint = Palette.Muted,
                modifier = Modifier.size(28.dp).clip(CircleShape).pressable(onClick = { onValueChange(""); onSearch() }).padding(4.dp),
            )
        }
    }
}

/** A table column: its heading, its share of the width, and whether values sit on the right (amounts). */
data class TableColumn(val label: String, val weight: Float = 1f, val alignEnd: Boolean = false)

/** One cell: a line of [text], an optional muted [detail] under it, or a status [Pill] when [tone] is set. */
data class TableCell(val text: String, val detail: String? = null, val tone: Tone? = null)

/**
 * Records in a white card: a heading row, then one row per entry in [rows], each a list of cells in column order.
 * Rows are tappable when [onRowClick] is set. [empty] is shown when there are none.
 */
@Composable
fun DataTable(
    columns: List<TableColumn>,
    rows: List<List<TableCell>>,
    modifier: Modifier = Modifier,
    empty: String = "Nothing to show.",
    onRowClick: ((Int) -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().flat(RoundedCornerShape(Radius.l))) {
        Row(Modifier.fillMaxWidth().background(Palette.Well).padding(horizontal = Spacing.l, vertical = Spacing.s)) {
            columns.forEach { column ->
                Text(
                    column.label,
                    modifier = Modifier.weight(column.weight).padding(end = if (column.alignEnd) Spacing.xl else Spacing.s),
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.Muted,
                    textAlign = if (column.alignEnd) TextAlign.End else TextAlign.Start,
                )
            }
        }
        if (rows.isEmpty()) {
            Text(empty, modifier = Modifier.padding(Spacing.l), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        }
        rows.forEachIndexed { index, cells ->
            if (index > 0) HorizontalDivider(color = Palette.Line)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .then(if (onRowClick != null) Modifier.pressable(onClick = { onRowClick(index) }, role = Role.Button) else Modifier)
                    .padding(horizontal = Spacing.l, vertical = Spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                columns.forEachIndexed { c, column ->
                    val cell = cells.getOrNull(c) ?: TableCell("")
                    Column(
                        Modifier.weight(column.weight).padding(end = if (column.alignEnd) Spacing.xl else Spacing.s),
                        horizontalAlignment = if (column.alignEnd) Alignment.End else Alignment.Start,
                    ) {
                        if (cell.tone != null) {
                            Pill(cell.text, cell.tone)
                        } else {
                            Text(
                                cell.text,
                                style = MaterialTheme.typography.bodyMedium.merge(Numeric),
                                color = Palette.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        cell.detail?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** One event in an activity feed: what happened, by whom or with what [detail], and [time] on the right. */
@Composable
fun ActivityRow(title: String, detail: String?, time: String, modifier: Modifier = Modifier, tone: Tone = Tone.Neutral) {
    Row(modifier.fillMaxWidth().padding(vertical = Spacing.s), verticalAlignment = Alignment.Top) {
        val dot = when (tone) {
            Tone.Positive -> Palette.Leaf
            Tone.Warning -> Palette.Marigold
            Tone.Negative -> Palette.Danger
            Tone.Info -> Palette.Offer
            Tone.Neutral -> Palette.Muted
        }
        Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(dot))
        Column(Modifier.weight(1f).padding(horizontal = Spacing.m)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = Palette.Ink)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.Muted) }
        }
        Text(time, style = MaterialTheme.typography.bodySmall.merge(Numeric), color = Palette.Muted)
    }
}

/** A figure on the dashboard that opens its list: [value] large, [label] under it, tappable. */
@Composable
fun FigureTile(value: String, label: String, modifier: Modifier = Modifier, emphasis: Boolean = false, onClick: (() -> Unit)? = null) {
    StatTile(value, label, modifier.clip(RoundedCornerShape(Radius.l)).pressable(onClick = onClick, role = Role.Button), emphasis)
}
