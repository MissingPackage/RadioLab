package app.radiolab.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Line icons drawn for the app, all on a 24×24 grid. */
object LabIcons {
    private fun icon(name: String, vararg strokes: PathBuilder.() -> Unit): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for (s in strokes) b.path(
            fill = null, stroke = SolidColor(Color.White), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathFillType = PathFillType.NonZero, pathBuilder = s,
        )
        return b.build()
    }

    val Course = icon("course", {
        moveTo(12f, 6f); curveTo(9.5f, 4.3f, 6.5f, 4f, 3.5f, 4.6f); lineTo(3.5f, 18.4f)
        curveTo(6.5f, 17.8f, 9.5f, 18.1f, 12f, 19.8f); curveTo(14.5f, 18.1f, 17.5f, 17.8f, 20.5f, 18.4f)
        lineTo(20.5f, 4.6f); curveTo(17.5f, 4f, 14.5f, 4.3f, 12f, 6f); lineTo(12f, 19.8f)
    })
    val Ble = icon("ble", { moveTo(7f, 7.5f); lineTo(16.5f, 16.5f); lineTo(12f, 20.5f); lineTo(12f, 3.5f); lineTo(16.5f, 7.5f); lineTo(7f, 16.5f) })
    val Signals = icon("signals", { moveTo(2.5f, 12f); curveTo(5f, 2f, 7.5f, 2f, 10f, 12f); curveTo(12f, 20f, 14f, 20f, 15.5f, 12f); curveTo(17f, 5f, 19f, 5f, 21.5f, 12f) })
    val SubGhz = icon("subghz", { moveTo(2.5f, 17f); lineTo(5f, 17f); lineTo(5f, 7f); lineTo(8f, 7f); lineTo(8f, 17f); lineTo(13f, 17f); lineTo(13f, 7f); lineTo(18.5f, 7f); lineTo(18.5f, 17f); lineTo(21.5f, 17f) })
    val Stats = icon("statistics", { moveTo(3f, 20f); lineTo(21f, 20f) }, { moveTo(3f, 17.5f); curveTo(8f, 17.5f, 8.5f, 4.5f, 12f, 4.5f); curveTo(15.5f, 4.5f, 16f, 17.5f, 21f, 17.5f) }, { moveTo(12f, 4.5f); lineTo(12f, 20f) })
    val Archive = icon("archive", { moveTo(3.5f, 5f); lineTo(20.5f, 5f); lineTo(20.5f, 9f); lineTo(3.5f, 9f); close() }, { moveTo(5f, 9f); lineTo(5f, 19.5f); lineTo(19f, 19.5f); lineTo(19f, 9f) }, { moveTo(10f, 13f); lineTo(14f, 13f) })
    val Info = icon("info", { moveTo(12f, 3f); curveTo(17f, 3f, 21f, 7f, 21f, 12f); curveTo(21f, 17f, 17f, 21f, 12f, 21f); curveTo(7f, 21f, 3f, 17f, 3f, 12f); curveTo(3f, 7f, 7f, 3f, 12f, 3f) }, { moveTo(12f, 11f); lineTo(12f, 16.5f) }, { moveTo(12f, 7.6f); lineTo(12f, 7.7f) })
    val Back = icon("back", { moveTo(19.5f, 12f); lineTo(4.5f, 12f) }, { moveTo(10.5f, 6f); lineTo(4.5f, 12f); lineTo(10.5f, 18f) })
    val Next = icon("next", { moveTo(9f, 5.5f); lineTo(15.5f, 12f); lineTo(9f, 18.5f) })
    val Check = icon("check", { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19.5f, 7f) })
    val Code = icon("code", { moveTo(8f, 6.5f); lineTo(2.8f, 12f); lineTo(8f, 17.5f) }, { moveTo(16f, 6.5f); lineTo(21.2f, 12f); lineTo(16f, 17.5f) }, { moveTo(13.6f, 5f); lineTo(10.4f, 19f) })
    val Run = icon("run", { moveTo(7f, 4.5f); lineTo(19f, 12f); lineTo(7f, 19.5f); close() })
    val Stop = icon("stop", { moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close() })
    val Undo = icon("undo", { moveTo(8.5f, 4.5f); lineTo(4f, 9f); lineTo(8.5f, 13.5f) }, { moveTo(4f, 9f); lineTo(14f, 9f); curveTo(17.5f, 9f, 20f, 11.4f, 20f, 14.5f); curveTo(20f, 17.6f, 17.5f, 20f, 14f, 20f); lineTo(9f, 20f) })
    val Redo = icon("redo", { moveTo(15.5f, 4.5f); lineTo(20f, 9f); lineTo(15.5f, 13.5f) }, { moveTo(20f, 9f); lineTo(10f, 9f); curveTo(6.5f, 9f, 4f, 11.4f, 4f, 14.5f); curveTo(4f, 17.6f, 6.5f, 20f, 10f, 20f); lineTo(15f, 20f) })
    val Search = icon("search", { moveTo(10.5f, 4f); curveTo(14.1f, 4f, 17f, 6.9f, 17f, 10.5f); curveTo(17f, 14.1f, 14.1f, 17f, 10.5f, 17f); curveTo(6.9f, 17f, 4f, 14.1f, 4f, 10.5f); curveTo(4f, 6.9f, 6.9f, 4f, 10.5f, 4f) }, { moveTo(15.3f, 15.3f); lineTo(20.5f, 20.5f) })
    val More = icon("more", { moveTo(12f, 5f); lineTo(12f, 5.1f) }, { moveTo(12f, 12f); lineTo(12f, 12.1f) }, { moveTo(12f, 19f); lineTo(12f, 19.1f) })
    val Add = icon("add", { moveTo(12f, 5f); lineTo(12f, 19f) }, { moveTo(5f, 12f); lineTo(19f, 12f) })
    val Close = icon("close", { moveTo(6f, 6f); lineTo(18f, 18f) }, { moveTo(18f, 6f); lineTo(6f, 18f) })
    val File = icon("file", { moveTo(6f, 3.5f); lineTo(14f, 3.5f); lineTo(18.5f, 8f); lineTo(18.5f, 20.5f); lineTo(6f, 20.5f); close() }, { moveTo(14f, 3.5f); lineTo(14f, 8f); lineTo(18.5f, 8f) })
    val Folder = icon("folder", { moveTo(3.5f, 6f); lineTo(9.5f, 6f); lineTo(11.5f, 8.5f); lineTo(20.5f, 8.5f); lineTo(20.5f, 19f); lineTo(3.5f, 19f); close() })
    val Sidebar = icon("sidebar", { moveTo(3.5f, 5f); lineTo(20.5f, 5f); lineTo(20.5f, 19f); lineTo(3.5f, 19f); close() }, { moveTo(9f, 5f); lineTo(9f, 19f) })
    val Enlarge = icon("enlarge", { moveTo(4.5f, 9.5f); lineTo(4.5f, 4.5f); lineTo(9.5f, 4.5f) }, { moveTo(19.5f, 14.5f); lineTo(19.5f, 19.5f); lineTo(14.5f, 19.5f) }, { moveTo(4.5f, 4.5f); lineTo(10f, 10f) }, { moveTo(19.5f, 19.5f); lineTo(14f, 14f) })
}
