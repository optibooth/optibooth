package de.optibooth.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import de.optibooth.R
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.SurfaceElevated
import de.optibooth.ui.TextSecondary
import de.optibooth.ui.glassBorderBrush
import java.io.File

/** Bottom-sheet body: pick a photo for one slot from the session's raw shots or the gallery. */
@Composable
internal fun SlotPhotoPickerSheet(
    slotIndex: Int,
    sourceFiles: List<File>,
    galleryFiles: List<File>,
    onSelectFile: (File) -> Unit,
    onImportPhoto: () -> Unit
) {
    val context = LocalPlatformContext.current
    var showSources by remember(sourceFiles.isNotEmpty()) { mutableStateOf(sourceFiles.isNotEmpty()) }
    val activeFiles = if (showSources && sourceFiles.isNotEmpty()) sourceFiles else galleryFiles
    val chipColors = FilterChipDefaults.filterChipColors(
        containerColor = SurfaceElevated,
        labelColor = Color.White.copy(alpha = 0.86f),
        selectedContainerColor = AccentChampagne,
        selectedLabelColor = Color.Black
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.editor_picker_title, slotIndex + 1),
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
            OutlinedButton(onClick = onImportPhoto) {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.editor_picker_import), color = AccentChampagne)
            }
        }

        if (sourceFiles.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = showSources,
                    onClick = { showSources = true },
                    label = { Text(stringResource(R.string.editor_picker_sources, sourceFiles.size)) },
                    colors = chipColors
                )
                FilterChip(
                    selected = !showSources,
                    onClick = { showSources = false },
                    label = { Text(stringResource(R.string.common_gallery_count, galleryFiles.size)) },
                    colors = chipColors
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (activeFiles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.editor_picker_empty), color = TextSecondary, fontSize = 14.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                items(activeFiles, key = { it.absolutePath }) { file ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.5f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceElevated)
                            .border(1.dp, glassBorderBrush(), RoundedCornerShape(12.dp))
                            .clickable { onSelectFile(file) }
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(file)
                                .size(320)
                                .crossfade(150)
                                .build(),
                            contentDescription = file.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}
