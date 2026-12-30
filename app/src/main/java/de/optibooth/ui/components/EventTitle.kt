package de.optibooth.ui.components

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import de.optibooth.settings.BuiltInProfiles

/** A typeface that ships with the app; [scale] makes the scripts as large as the others look. */
internal data class EventFont(val asset: String, val scale: Float = 1f)

internal fun eventFont(profileId: String?): EventFont = when (profileId) {
    BuiltInProfiles.WEDDING_ID -> EventFont("fonts/GreatVibes-Regular.ttf", 1.35f)
    BuiltInProfiles.CHRISTMAS_ID, BuiltInProfiles.BIRTHDAY_ID -> EventFont("fonts/KaushanScript-Regular.ttf", 1.05f)
    else -> EventFont("fonts/DMSerifDisplay-Regular.ttf")
}

/** The title of the event over a picture, in the lettering of its profile; long ones get smaller. */
@Composable
internal fun EventTitle(text: String, profileId: String?, fontSize: TextUnit, modifier: Modifier = Modifier, maxLines: Int = 2) {
    val assets = LocalContext.current.assets
    val font = eventFont(profileId)
    val family = remember(font.asset) { FontFamily(Font(font.asset, assets)) }
    BasicText(
        text = text,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = fontSize * 0.45f, maxFontSize = fontSize * font.scale),
        style = TextStyle(
            color = Color.White,
            fontFamily = family,
            lineHeight = 1.15.em,
            textAlign = TextAlign.Center,
            shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 18f)
        ),
        modifier = modifier
    )
}
