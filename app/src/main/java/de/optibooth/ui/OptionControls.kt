package de.optibooth.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// One choice out of several: up to four short options are segments (OptionSegments, all visible at
// once), more or longer ones a drop-down (OptionDropdownRow). Chips are for picking several.

private val MENU_ITEM_HEIGHT = 48.dp

/** Title on the left, current option as a drop-down on the right. */
@Composable
internal fun <T> OptionDropdownRow(
    title: String,
    options: List<T>,
    selected: T?,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** False: the drop-down takes the full width, the title is only read out. */
    showTitle: Boolean = true,
    optionIcon: ((T) -> ImageVector)? = null
) {
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.DropdownList) { expanded = true }
            .then(if (showTitle) Modifier else Modifier.semantics { contentDescription = title })
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = if (showTitle) 4.dp else 0.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showTitle) Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Box(modifier = Modifier.weight(1.4f), contentAlignment = Alignment.CenterEnd) {
            Surface(shape = shape, color = SurfaceElevated, modifier = Modifier.border(1.dp, GlassBorder, shape)) {
                Row(
                    modifier = Modifier.heightIn(min = 40.dp).padding(start = 12.dp, end = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selected != null && optionIcon != null) {
                        Icon(optionIcon(selected), contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(18.dp))
                    }
                    Text(
                        text = selected?.let { optionLabel(it) } ?: "–",
                        color = AccentChampagne,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = !showTitle)
                    )
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
            // Long lists (shutter speeds) open at the current value.
            val firstVisible = with(LocalDensity.current) { MENU_ITEM_HEIGHT.roundToPx() } * (options.indexOf(selected) - 2).coerceAtLeast(0)
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                scrollState = remember(expanded) { ScrollState(firstVisible) },
                shape = shape,
                containerColor = SurfaceElevated,
                modifier = Modifier.heightIn(max = 420.dp)
            ) {
                options.forEach { option ->
                    val isSelected = option == selected
                    val color = if (isSelected) AccentChampagne else Color.White
                    DropdownMenuItem(
                        text = { Text(optionLabel(option), color = color, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal) },
                        leadingIcon = optionIcon?.let { icon -> { Icon(icon(option), contentDescription = null, tint = color) } },
                        trailingIcon = { if (isSelected) Icon(Icons.Rounded.Check, contentDescription = null, tint = AccentChampagne) },
                        onClick = {
                            expanded = false
                            if (!isSelected) onSelect(option)
                        },
                        modifier = Modifier.semantics { this.selected = isSelected }
                    )
                }
            }
        }
    }
}

/** Two to four short options side by side. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> OptionSegments(
    options: List<T>,
    selected: T,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 520.dp,
    optionEnabled: (T) -> Boolean = { true },
    optionIcon: ((T) -> ImageVector)? = null,
    optionDescription: (@Composable (T) -> String)? = null
) {
    SingleChoiceSegmentedButtonRow(modifier = modifier.widthIn(max = maxWidth).fillMaxWidth()) {
        options.forEachIndexed { idx, option ->
            val description = optionDescription?.invoke(option)
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                enabled = optionEnabled(option),
                shape = SegmentedButtonDefaults.itemShape(index = idx, count = options.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = AccentChampagne,
                    activeContentColor = Color.Black,
                    inactiveContainerColor = SurfaceElevated,
                    inactiveContentColor = Color.White
                ),
                icon = { optionIcon?.let { Icon(it(option), contentDescription = null, modifier = Modifier.size(18.dp)) } },
                modifier = if (description != null) Modifier.semantics { contentDescription = description } else Modifier
            ) {
                Text(optionLabel(option), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
