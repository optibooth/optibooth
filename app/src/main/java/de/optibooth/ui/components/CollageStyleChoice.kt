package de.optibooth.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.optibooth.R
import de.optibooth.render.CollageFont
import de.optibooth.render.CollageStyles
import de.optibooth.render.ForestScene
import de.optibooth.settings.BOOMERANG_SEC_RANGE
import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.CollageLook
import de.optibooth.settings.MOSAIC_COLUMNS_RANGE
import de.optibooth.ui.AccentChampagne
import de.optibooth.ui.SurfaceDark

/** The styles of a collage as small samples of their paper; one tap changes the look. */
@Composable
internal fun CollageStyleChoice(
    look: CollageLook,
    onSelect: (CollageStyle) -> Unit,
    modifier: Modifier = Modifier,
    dotSize: Dp = 60.dp
) {
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (style in CollageStyle.entries) {
            val isSelected = style == look.style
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
                ) { StyleSample(look.copy(style = style)) }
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

/** The colors a collage can wear, as dots; the one it wears has a ring. [onSelect] gets what to store. */
@Composable
internal fun CollageColorChoice(look: CollageLook, onSelect: (CollageColor?) -> Unit, modifier: Modifier = Modifier, dotSize: Dp = 28.dp) {
    Row(modifier.selectableGroup()) {
        for (color in CollageColor.entries) {
            ColorDot(Color(CollageStyles.palette(color).paper), stringResource(color.labelRes), color == look.shownColor, dotSize, onClick = { onSelect(look.colorFor(color)) })
        }
    }
}

/** Choice that sits on the lower edge of a picture. */
@Composable
private fun PictureBar(modifier: Modifier, content: @Composable RowScope.() -> Unit) = Row(
    modifier
        .background(SurfaceDark.copy(alpha = 0.88f), CircleShape)
        .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
        .padding(horizontal = 6.dp)
        .selectableGroup(),
    content = content
)

/** How long a boomerang is recorded. */
@Composable
internal fun BoomerangLengthChoice(seconds: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    PictureBar(modifier) {
        for (n in BOOMERANG_SEC_RANGE) {
            val isSelected = n == seconds
            val name = pluralStringResource(R.plurals.cd_boomerang_length, n, n)
            Box(
                Modifier
                    .size(size)
                    .selectable(
                        selected = isSelected, role = Role.RadioButton, onClick = { onSelect(n) },
                        interactionSource = remember { MutableInteractionSource() }, indication = ripple(bounded = false, radius = size * 0.5f)
                    )
                    .clearAndSetSemantics {
                        contentDescription = name
                        selected = isSelected
                        role = Role.RadioButton
                        onClick { onSelect(n); true }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.boomerang_seconds, n), color = if (isSelected) AccentChampagne else Color.White.copy(alpha = 0.7f),
                    fontSize = 15.sp, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1
                )
            }
        }
    }
}

/** How fine a mosaic is: one small grid for each number of tiles. */
@Composable
internal fun MosaicTilesChoice(columns: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    PictureBar(modifier) {
        for (n in MOSAIC_COLUMNS_RANGE) {
            val isSelected = n == columns
            val name = pluralStringResource(R.plurals.cd_mosaic_tiles, n, n)
            Canvas(
                Modifier
                    .size(size)
                    .selectable(
                        selected = isSelected, role = Role.RadioButton, onClick = { onSelect(n) },
                        interactionSource = remember { MutableInteractionSource() }, indication = ripple(bounded = false, radius = size * 0.5f)
                    )
                    .semantics { contentDescription = name }
                    .padding(size * 0.26f)
            ) {
                val cell = this.size.width / n
                val gap = (cell * 0.18f).coerceAtLeast(1.dp.toPx())
                val color = if (isSelected) AccentChampagne else Color.White.copy(alpha = 0.6f)
                for (i in 0 until n * n) {
                    drawRoundRect(color, Offset((i % n) * cell + gap / 2f, (i / n) * cell + gap / 2f), Size(cell - gap, cell - gap), CornerRadius(1.dp.toPx()))
                }
            }
        }
    }
}

@Composable
private fun StyleSample(look: CollageLook) {
    val spec = remember(look) { CollageStyles.of(look) }
    Canvas(Modifier.fillMaxSize().background(Color(spec.paper))) {
        when (look.style) {
            CollageStyle.MAGAZINE -> Unit
            CollageStyle.ANALOG -> polaroid()
            CollageStyle.FESTIVE -> popper(spec.confetti.map(::Color), Color(spec.title.color))
            CollageStyle.FOREST -> drawIntoCanvas { c ->
                fun tree(kind: ForestScene.Palette, x: Float, height: Float) =
                    ForestScene.drawTree(c.nativeCanvas, size.width, size.height, ForestScene.Tree(kind, x, 0.86f, height), shadowAlpha = 0, snow = true, colors = spec.forest)
                tree(ForestScene.Palette.GREEN, 0.40f, 0.68f)
                tree(ForestScene.Palette.GOLD, 0.70f, 0.42f)
            }
        }
    }
    if (look.style == CollageStyle.MAGAZINE) {
        val assets = LocalContext.current.assets
        val serif = remember { FontFamily(Font(CollageFont.SERIF.asset, assets)) }
        Text("Aa", color = Color(spec.title.color), fontFamily = serif, fontSize = 27.sp)
    }
}

/** A party popper: the festive style in small. */
private fun DrawScope.popper(colors: List<Color>, stripe: Color) {
    val u = size.width / 100f
    fun at(x: Float, y: Float) = Offset(x * u, y * u)
    val cone = Path().apply {
        moveTo(20f * u, 82f * u)
        lineTo(35f * u, 41f * u)
        quadraticTo(54f * u, 46f * u, 61f * u, 67f * u)
        close()
    }
    drawPath(cone, colors[0])
    clipPath(cone) {
        drawLine(stripe, at(25f, 56f), at(47f, 80f), 6f * u)
        drawLine(stripe, at(33f, 42f), at(62f, 72f), 6f * u)
    }
    fun streamer(color: Color, x: Float, y: Float, path: Path.() -> Unit) =
        drawPath(Path().apply { moveTo(x * u, y * u); path() }, color, style = Stroke(5f * u, cap = StrokeCap.Round))
    streamer(colors[1], 47f, 40f) { cubicTo(42f * u, 32f * u, 56f * u, 28f * u, 49f * u, 17f * u) }
    streamer(colors[2], 57f, 46f) { cubicTo(60f * u, 34f * u, 70f * u, 42f * u, 74f * u, 28f * u) }
    streamer(colors[1], 63f, 56f) { cubicTo(70f * u, 50f * u, 74f * u, 63f * u, 84f * u, 56f * u) }
    drawCircle(colors[2], 4f * u, at(33f, 26f))
    drawCircle(colors[0], 4f * u, at(63f, 20f))
    drawCircle(colors[0], 4f * u, at(85f, 41f))
    drawCircle(colors[2], 4f * u, at(76f, 73f))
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
