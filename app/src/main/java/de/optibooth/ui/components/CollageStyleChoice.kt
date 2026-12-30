package de.optibooth.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.render.CollageFont
import de.optibooth.render.CollageStyles
import de.optibooth.render.ForestScene
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.Occasion
import de.optibooth.ui.AccentChampagne

/** The styles of a collage as small samples of their paper; one tap changes the look. */
@Composable
internal fun CollageStyleChoice(
    selected: CollageStyle,
    occasion: Occasion,
    onSelect: (CollageStyle) -> Unit,
    modifier: Modifier = Modifier,
    dotSize: Dp = 60.dp
) {
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (style in CollageStyle.entries) {
            val isSelected = style == selected
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .widthIn(min = dotSize + 14.dp)
                    .selectable(
                        selected = isSelected, role = Role.RadioButton, onClick = { onSelect(style) },
                        interactionSource = remember { MutableInteractionSource() }, indication = ripple(bounded = false, radius = dotSize * 0.7f)
                    )
            ) {
                Box(
                    Modifier
                        .border(2.5.dp, if (isSelected) AccentChampagne else Color.Transparent, CircleShape)
                        .padding(6.dp)
                        .size(dotSize)
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center
                ) { StyleSample(style, occasion) }
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(style.labelRes),
                    color = if (isSelected) AccentChampagne else Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun StyleSample(style: CollageStyle, occasion: Occasion) {
    val spec = remember(style, occasion) { CollageStyles.of(style, occasion) }
    Canvas(Modifier.fillMaxSize().background(Color(spec.paper))) {
        when (style) {
            CollageStyle.MAGAZINE -> Unit
            CollageStyle.ANALOG -> polaroid()
            CollageStyle.FESTIVE -> confetti(spec.confetti.map(::Color))
            CollageStyle.FOREST -> drawIntoCanvas { c ->
                ForestScene.drawTree(c.nativeCanvas, size.width, size.height, ForestScene.Tree(ForestScene.Palette.GREEN, 0.40f, 0.86f, 0.68f), shadowAlpha = 0, snow = true)
                ForestScene.drawTree(c.nativeCanvas, size.width, size.height, ForestScene.Tree(ForestScene.Palette.GOLD, 0.70f, 0.86f, 0.42f), shadowAlpha = 0, snow = true)
            }
        }
    }
    if (style == CollageStyle.MAGAZINE) {
        val assets = LocalContext.current.assets
        val serif = remember { FontFamily(Font(CollageFont.SERIF.asset, assets)) }
        Text("Aa", color = Color(spec.title.color), fontFamily = serif, fontSize = 27.sp)
    }
}

private fun DrawScope.polaroid() = rotate(-8f) {
    val w = size.width * 0.46f
    val h = w * 1.2f
    val left = (size.width - w) / 2f
    val top = (size.height - h) / 2f
    drawRect(Color(0x33000000), Offset(left + w * 0.05f, top + w * 0.06f), Size(w, h))
    drawRect(Color(0xFFFCFAF4), Offset(left, top), Size(w, h))
    drawRect(Color(0xFF6F7F80), Offset(left + w * 0.09f, top + w * 0.09f), Size(w * 0.82f, w * 0.78f))
}

private fun DrawScope.confetti(colors: List<Color>) {
    val u = size.width / 100f
    fun piece(x: Float, y: Float, angle: Float, color: Color) = rotate(angle, Offset(x * u, y * u)) {
        drawRoundRect(color, Offset((x - 13f) * u, (y - 4f) * u), Size(26f * u, 8f * u), CornerRadius(4f * u))
    }
    piece(30f, 34f, 30f, colors[0])
    piece(60f, 24f, -40f, colors[3])
    piece(63f, 56f, 60f, colors[2])
    piece(32f, 68f, -15f, colors[1])
    drawCircle(colors[0], 6.5f * u, Offset(75f * u, 76f * u))
    drawCircle(colors[1], 5f * u, Offset(47f * u, 47f * u))
}
