package com.krakenv4.lighting.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * App icons — 24×24 grid outlines, drawn by hand.
 *
 * Own vectors instead of the `material-icons-extended` package: only four simple
 * glyphs are needed, and the extra dependency weighs tens of megabytes. The color
 * comes from `tint`.
 */
object AppIcons {
    val Settings: ImageVector = stroked(
        "Settings",
        "M4 6h9M17 6h3M4 12h3M11 12h9M4 18h11M19 18h1",
        "M15 6a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
        "M9 12a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
        "M17 18a2 2 0 1 0 4 0a2 2 0 1 0 -4 0"
    )
    val Back: ImageVector = stroked("Back", "M15 5l-7 7 7 7", width = 2f)
    val Check: ImageVector = stroked("Check", "M5 12l5 5L19 7", width = 2.2f)
    val Power: ImageVector = stroked(
        "Power",
        "M12 3v9",
        "M7.5 6.5a7 7 0 1 0 9 0",
        width = 2f
    )

    private fun stroked(name: String, vararg paths: String, width: Float = 1.8f): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            paths.forEach { path ->
                addPath(
                    pathData = addPathNodes(path),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round
                )
            }
        }.build()
}
