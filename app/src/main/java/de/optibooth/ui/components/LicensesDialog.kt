package de.optibooth.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mikepenz.aboutlibraries.Libs
import de.optibooth.R
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.GlassBorder
import de.optibooth.ui.LocalDispatchers
import de.optibooth.ui.SurfaceCard
import de.optibooth.ui.TextSecondary
import de.optibooth.ui.glassBorderBrush

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.withContext

/** One shipped dependency; [licenseText] is null for licenses without bundled text (link only). */
@Immutable
internal data class LicenseEntry(
    val id: String,
    val name: String,
    val version: String?,
    val licenseNames: String,
    val licenseText: String?,
    val licenseUrl: String?
)

/**
 * Open-source notices for every library in the release build. The list is generated at build time
 * by the AboutLibraries Gradle plugin (`R.raw.aboutlibraries`), which also enforces the license
 * allow list in app/build.gradle.kts.
 */
@Composable
internal fun LicensesDialog(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val title = stringResource(R.string.settings_about_licenses)
    val resources = LocalResources.current
    val dispatchers = LocalDispatchers.current
    val entries by produceState<ImmutableList<LicenseEntry>?>(null) {
        value = withContext(dispatchers.io) {
            val json = resources.openRawResource(R.raw.aboutlibraries).bufferedReader().use { it.readText() }
            licenseEntries(Libs.Builder().withJson(json).build())
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.matchParentSize().modalScrim(onClose))
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SurfaceCard,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 640.dp)
                .heightIn(max = 720.dp)
                .border(1.dp, glassBorderBrush(highlighted = true), RoundedCornerShape(24.dp))
                .modalSurface(title)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Gavel, contentDescription = null, tint = AccentChampagne, modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            entries?.let {
                                Text(stringResource(R.string.licenses_count, it.size), color = TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close), tint = Color.White)
                    }
                }
                Spacer(modifier = Modifier.heightIn(min = 12.dp))
                val list = entries
                if (list == null) {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = AccentChampagne)
                    }
                } else {
                    LazyColumn {
                        items(list, key = { it.id }) { entry ->
                            LicenseRow(entry)
                            HorizontalDivider(color = GlassBorder)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LicenseRow(entry: LicenseEntry) {
    var expanded by rememberSaveable(entry.id) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(vertical = 10.dp, horizontal = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (entry.version != null) "${entry.name} ${entry.version}" else entry.name,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(entry.licenseNames, color = TextSecondary, fontSize = 12.sp)
            }
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = TextSecondary
            )
        }
        RevealedContent(visible = expanded) {
            Text(
                text = entry.licenseText ?: entry.licenseUrl.orEmpty(),
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

internal fun licenseEntries(libs: Libs): ImmutableList<LicenseEntry> =
    libs.libraries
        .map { lib ->
            val licenses = lib.licenses.sortedBy { it.name }
            LicenseEntry(
                id = lib.uniqueId,
                name = lib.name,
                version = lib.artifactVersion,
                licenseNames = licenses.joinToString(" · ") { it.name },
                licenseText = licenses.mapNotNull { it.licenseContent?.let(::cleanSpdxTemplate) }
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString("\n\n"),
                licenseUrl = licenses.mapNotNull { it.url }.joinToString("\n").ifBlank { null }
            )
        }
        .sortedBy { it.name.lowercase() }
        .toImmutableList()

private val SPDX_VAR = Regex("""<<var;[^>]*?original=(.*?);match=.*?>>""", RegexOption.DOT_MATCHES_ALL)
private val SPDX_MARKER = Regex("""<<(beginOptional|endOptional)[^>]*>>""")

/** SPDX license templates mark variable parts (`<<var;…;original=X;match=…>>`); keep only the text. */
internal fun cleanSpdxTemplate(text: String): String =
    text.replace(SPDX_VAR) { it.groupValues[1] }.replace(SPDX_MARKER, "").trim()
