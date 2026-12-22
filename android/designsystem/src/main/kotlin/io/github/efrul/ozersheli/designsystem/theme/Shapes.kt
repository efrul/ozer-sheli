package io.github.efrul.ozersheli.designsystem.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath

/**
 * Shapes of one shape family (docs/design/README.md §4), beyond the M3 [Shapes] scale.
 *
 * @property iconContainers shapes for icon containers; the expressive family cycles through M3E polygons
 *   (Cookie, Sunny, Arch, Clover), the others use one shape.
 */
@Immutable
data class OzerShapes(
    val family: ShapeFamily,
    val card: CornerBasedShape,
    val cardLarge: Shape,
    val tile: Shape,
    val note: Shape,
    val chip: Shape,
    val button: Shape,
    val bar: Shape,
    val sheet: Shape,
    val fab: Shape,
    val segmentOuter: Dp,
    val segmentInner: Dp,
    val iconContainers: List<Shape>,
    /**
     * The suggested actions' icon containers. In the "rounded" family they keep the M3E shapes, which mark the actions
     * that stand out (design/README.md, "הערות לעיצוב"); in the other families they are the family's own.
     */
    val suggestedIcons: List<Shape> = iconContainers,
) {
    fun iconContainer(index: Int = 0): Shape = iconContainers[Math.floorMod(index, iconContainers.size)]

    fun suggestedIcon(index: Int = 0): Shape = suggestedIcons[Math.floorMod(index, suggestedIcons.size)]
}

private val Pill = RoundedCornerShape(percent = 50)

/**
 * A [Shape] from a normalized [RoundedPolygon] (M3E `MaterialShapes`), scaled to the layout size and centered.
 * Unlike `RoundedPolygon.toShape()` it is not composable, so shape sets can be built once per family.
 */
class PolygonShape(polygon: RoundedPolygon) : Shape {
    private val base: Path = polygon.toPath().asComposePath()

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        path.addPath(base)
        path.transform(Matrix().apply { scale(x = size.width, y = size.height) })
        path.translate(size.center - path.getBounds().center)
        return Outline.Generic(path)
    }
}

/** The experimental M3E polygons are used only in this file, so an API change breaks one place. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun expressiveIconShapes(): List<Shape> = listOf(
    MaterialShapes.Cookie9Sided,
    MaterialShapes.Sunny,
    MaterialShapes.Clover4Leaf,
    MaterialShapes.Arch,
    MaterialShapes.Cookie4Sided,
    MaterialShapes.SoftBurst,
).map(::PolygonShape)

/** A "done" polygon for the result-card icon (shape change on success, docs/design/README.md §9). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
val DoneShape: Shape by lazy { PolygonShape(MaterialShapes.Cookie9Sided) }

fun ozerShapes(family: ShapeFamily): OzerShapes = when (family) {
    ShapeFamily.ROUNDED -> OzerShapes(
        family = family,
        card = RoundedCornerShape(20.dp),
        cardLarge = RoundedCornerShape(24.dp),
        tile = RoundedCornerShape(24.dp),
        note = RoundedCornerShape(20.dp),
        chip = Pill,
        button = Pill,
        bar = RoundedCornerShape(28.dp),
        sheet = RoundedCornerShape(28.dp),
        fab = RoundedCornerShape(16.dp),
        segmentOuter = 16.dp,
        segmentInner = 4.dp,
        iconContainers = listOf(CircleShape),
        suggestedIcons = expressiveIconShapes(),
    )

    ShapeFamily.EXPRESSIVE -> OzerShapes(
        family = family,
        card = RoundedCornerShape(28.dp),
        cardLarge = RoundedCornerShape(32.dp),
        tile = RoundedCornerShape(32.dp),
        note = RoundedCornerShape(28.dp),
        chip = Pill,
        button = Pill,
        bar = RoundedCornerShape(28.dp),
        sheet = RoundedCornerShape(32.dp),
        fab = RoundedCornerShape(20.dp),
        segmentOuter = 24.dp,
        segmentInner = 6.dp,
        iconContainers = expressiveIconShapes(),
    )

    ShapeFamily.SOFT -> OzerShapes(
        family = family,
        card = RoundedCornerShape(12.dp),
        cardLarge = RoundedCornerShape(16.dp),
        tile = RoundedCornerShape(16.dp),
        note = RoundedCornerShape(12.dp),
        chip = RoundedCornerShape(12.dp),
        button = RoundedCornerShape(12.dp),
        bar = RoundedCornerShape(20.dp),
        sheet = RoundedCornerShape(24.dp),
        fab = RoundedCornerShape(16.dp),
        segmentOuter = 12.dp,
        segmentInner = 4.dp,
        iconContainers = listOf(RoundedCornerShape(percent = 30)),
    )

    ShapeFamily.SHARP -> OzerShapes(
        family = family,
        card = RoundedCornerShape(6.dp),
        cardLarge = RoundedCornerShape(8.dp),
        tile = RoundedCornerShape(8.dp),
        note = RoundedCornerShape(6.dp),
        chip = RoundedCornerShape(8.dp),
        button = RoundedCornerShape(8.dp),
        bar = RoundedCornerShape(12.dp),
        sheet = RoundedCornerShape(16.dp),
        fab = RoundedCornerShape(12.dp),
        segmentOuter = 8.dp,
        segmentInner = 2.dp,
        iconContainers = listOf(RoundedCornerShape(8.dp)),
    )
}

/** The M3 corner scale per family (0, 4, 8, 12, 16, 20, 28, 32, 48dp). */
fun materialShapes(family: ShapeFamily): Shapes = when (family) {
    ShapeFamily.ROUNDED -> Shapes()

    ShapeFamily.EXPRESSIVE -> Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(32.dp),
    )

    ShapeFamily.SOFT -> Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(12.dp),
        extraLarge = RoundedCornerShape(16.dp),
    )

    ShapeFamily.SHARP -> Shapes(
        extraSmall = RoundedCornerShape(2.dp),
        small = RoundedCornerShape(4.dp),
        medium = RoundedCornerShape(6.dp),
        large = RoundedCornerShape(8.dp),
        extraLarge = RoundedCornerShape(12.dp),
    )
}
