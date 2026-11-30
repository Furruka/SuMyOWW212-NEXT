package com.sumy.oww212.ui.screen.superuser

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Matching optical height and stroke width; the id glyph must not inherit font scaling. */
internal object TerminalToolbarIcons {
    val Identity = toolbarIcon("TerminalIdentity") {
        moveTo(5f, 3f)
        lineTo(5f, 3.01f)
        moveTo(5f, 10f)
        lineTo(5f, 21f)
        moveTo(19f, 3f)
        lineTo(19f, 21f)
        moveTo(19f, 15.5f)
        curveTo(19f, 12.5f, 17f, 10f, 14f, 10f)
        curveTo(11f, 10f, 9f, 12.5f, 9f, 15.5f)
        curveTo(9f, 18.5f, 11f, 21f, 14f, 21f)
        curveTo(17f, 21f, 19f, 18.5f, 19f, 15.5f)
    }

    val Clear = toolbarIcon("TerminalClear") {
        moveTo(9f, 6f)
        lineTo(9f, 3f)
        lineTo(15f, 3f)
        lineTo(15f, 6f)
        moveTo(3f, 6f)
        lineTo(21f, 6f)
        moveTo(5f, 6f)
        lineTo(6f, 21f)
        lineTo(18f, 21f)
        lineTo(19f, 6f)
        moveTo(10f, 10f)
        lineTo(10f, 17f)
        moveTo(14f, 10f)
        lineTo(14f, 17f)
    }

    val Copy = toolbarIcon("TerminalCopy") {
        moveTo(16f, 3f)
        lineTo(5f, 3f)
        quadTo(3f, 3f, 3f, 5f)
        lineTo(3f, 16f)
        moveTo(10f, 8f)
        lineTo(19f, 8f)
        quadTo(21f, 8f, 21f, 10f)
        lineTo(21f, 19f)
        quadTo(21f, 21f, 19f, 21f)
        lineTo(10f, 21f)
        quadTo(8f, 21f, 8f, 19f)
        lineTo(8f, 10f)
        quadTo(8f, 8f, 10f, 8f)
        close()
    }
}

private fun toolbarIcon(name: String, draw: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = draw,
        )
    }.build()
