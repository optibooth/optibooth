package de.optibooth.ui.editor

import androidx.compose.ui.res.stringResource
import android.graphics.Bitmap
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.render.frame.FrameOption
import de.optibooth.ui.CollageEditorAction
import de.optibooth.ui.CollageEditorTab
import de.optibooth.ui.CollageEditorUiState
import de.optibooth.settings.CaptureMode
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.SurfaceElevated
import de.optibooth.ui.TextSecondary
import de.optibooth.ui.glassBorderBrush

/** Segmented inspector (Layout / Frame / Look & FX) next to or below the stage. */
@Composable
internal fun EditorInspectorPanel(
    state: CollageEditorUiState,
    availableFrames: List<FrameOption>,
    isCompact: Boolean,
    onAction: (CollageEditorAction) -> Unit,
    onPickCustomOverlay: () -> Unit,
    onLoadFramePreview: suspend (frameId: String, frameText: String) -> Bitmap?,
    onLoadTemplatePreview: suspend (mode: CaptureMode, mosaicGrid: Int, frameText: String) -> Bitmap?,
    modifier: Modifier = Modifier
) {
    val chipColors = FilterChipDefaults.filterChipColors(
        containerColor = SurfaceElevated,
        labelColor = Color.White.copy(alpha = 0.86f),
        iconColor = Color.White.copy(alpha = 0.86f),
        selectedContainerColor = AccentChampagne,
        selectedLabelColor = Color.Black,
        selectedLeadingIconColor = Color.Black
    )
    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = AccentChampagne,
        unfocusedBorderColor = GlassBorder,
        focusedLabelColor = AccentChampagne,
        unfocusedLabelColor = TextSecondary,
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        cursorColor = AccentChampagne
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SurfaceCard,
        modifier = modifier.border(1.dp, glassBorderBrush(), RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            InspectorTabBar(
                activeTab = state.activeTab,
                onSelect = { onAction(CollageEditorAction.SelectTab(it)) }
            )

            HorizontalDivider(color = GlassBorder)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (state.activeTab) {
                    CollageEditorTab.LAYOUT -> LayoutTabContent(
                        state = state,
                        isCompact = isCompact,
                        chipColors = chipColors,
                        onAction = onAction,
                        onPickCustomOverlay = onPickCustomOverlay,
                        onLoadTemplatePreview = onLoadTemplatePreview
                    )
                    CollageEditorTab.FRAME -> FrameTabContent(
                        state = state,
                        availableFrames = availableFrames,
                        textFieldColors = textFieldColors,
                        onAction = onAction,
                        onPickCustomOverlay = onPickCustomOverlay,
                        onLoadFramePreview = onLoadFramePreview
                    )
                    CollageEditorTab.LOOK_FX -> LookFxTabContent(
                        state = state,
                        chipColors = chipColors,
                        onAction = onAction,
                        onPickCustomOverlay = onPickCustomOverlay
                    )
                }
            }
        }
    }
}

@Composable
private fun InspectorTabBar(
    activeTab: CollageEditorTab,
    onSelect: (CollageEditorTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CollageEditorTab.entries.forEach { tab ->
            val selected = activeTab == tab
            val icon = when (tab) {
                CollageEditorTab.LAYOUT -> Icons.Rounded.AutoAwesomeMosaic
                CollageEditorTab.FRAME -> Icons.Rounded.PhotoLibrary
                CollageEditorTab.LOOK_FX -> Icons.Rounded.Tune
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (selected) AccentChampagne else SurfaceElevated,
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(tab) }
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) Color.Black else Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(tab.labelRes),
                        color = if (selected) Color.Black else Color.White.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
