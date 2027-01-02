package com.photomanager.client.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * One line style for the whole app: a 24-unit grid, a 1.8 stroke, round caps
 * and joins. The common ones are the set the other DevStore apps draw with
 * (DevStore `docs/design/reference/mobile/icons.js`); Slide, Box, Swap, Runs
 * and Cull are this app's own, drawn the same way.
 */
object Ico {
    val Back by lazy { line("Back", "M19 12H5M11 6l-6 6 6 6") }
    val Forward by lazy { line("Forward", "M9.5 6l6 6-6 6") }
    val Up by lazy { line("Up", "M12 19V5M6 11l6-6 6 6") }
    val Down by lazy { line("Down", "M6.5 9.5l5.5 5.5 5.5-5.5") }
    val Fold by lazy { line("Fold", "M6.5 14.5L12 9l5.5 5.5") }
    val Close by lazy { line("Close", "M6.5 6.5l11 11M17.5 6.5l-11 11") }
    val Plus by lazy { line("Plus", "M12 5v14M5 12h14") }
    val Check by lazy { line("Check", "M5 12.5l4.5 4.5L19 7.5") }
    val Ok by lazy { line("Ok", "M3.5 12a8.5 8.5 0 1 0 17.0 0a8.5 8.5 0 1 0 -17.0 0M8.5 12.3l2.4 2.4 4.6-5") }
    val Info by lazy { line("Info", "M3.5 12a8.5 8.5 0 1 0 17.0 0a8.5 8.5 0 1 0 -17.0 0M12 11v5.2M12 7.8v.1") }
    val Warning by lazy { line("Warning", "M10.3 4.6 3.2 17a2 2 0 0 0 1.7 3h14.2a2 2 0 0 0 1.7-3L13.7 4.6a2 2 0 0 0-3.4 0zM12 9.5v4M12 16.8v.1") }
    val Share by lazy { line("Share", "M12 14.5V3.8M8 7.5l4-4 4 4M7.5 11H6a1.5 1.5 0 0 0-1.5 1.5v6A1.5 1.5 0 0 0 6 20h12a1.5 1.5 0 0 0 1.5-1.5v-6A1.5 1.5 0 0 0 18 11h-1.5") }
    val Trash by lazy { line("Trash", "M4.5 7h15M9.5 7V5a1 1 0 0 1 1-1h3a1 1 0 0 1 1 1v2M6.5 7l.8 11.6a1.5 1.5 0 0 0 1.5 1.4h6.4a1.5 1.5 0 0 0 1.5-1.4L17.5 7M10 11v5.5M14 11v5.5") }
    val Filter by lazy { line("Filter", "M4 7h9M17 7h3M4 17h3M11 17h9M13 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M7 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0") }
    val Again by lazy { line("Again", "M19.5 12a7.5 7.5 0 1 1-2.4-5.5M19.5 4v4h-4") }
    val Undo by lazy { line("Undo", "M8.5 5L4.5 9l4 4M4.5 9H14a5.2 5.2 0 0 1 0 10.4H9") }
    val Folder by lazy { line("Folder", "M3.5 7.5a2 2 0 0 1 2-2h3.6a1 1 0 0 1 .8.4L11.4 8h7.1a2 2 0 0 1 2 2v7.5a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z") }
    val Page by lazy { line("Page", "M7 3.5h6.5L18 8v11a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 6 19V4.5a1 1 0 0 1 1-1zM13.5 3.5V8H18") }
    val Lock by lazy { line("Lock", "M7.5 10.5h9a2 2 0 0 1 2 2v5.5a2 2 0 0 1 -2 2h-9a2 2 0 0 1 -2 -2v-5.5a2 2 0 0 1 2 -2zM8.5 10.5V8a3.5 3.5 0 0 1 7 0v2.5M12 14.4v2") }
    val Nearby by lazy { line("Nearby", "M10.2 12a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0M8.4 8.4a5.1 5.1 0 0 0 0 7.2M15.6 8.4a5.1 5.1 0 0 1 0 7.2M5.6 5.6a9 9 0 0 0 0 12.8M18.4 5.6a9 9 0 0 1 0 12.8") }
    val Tag by lazy { line("Tag", "M4.5 5.5a1 1 0 0 1 1-1h6l8 8a1.4 1.4 0 0 1 0 2l-5 5a1.4 1.4 0 0 1-2 0l-8-8zM7.5 8.6a1.1 1.1 0 1 0 2.2 0a1.1 1.1 0 1 0 -2.2 0") }
    val Play by lazy { line("Play", "M8 5.6v12.8c0 .8.9 1.3 1.5.8l9.6-6.4c.6-.4.6-1.2 0-1.6L9.5 4.8C8.9 4.3 8 4.8 8 5.6z") }
    val Map by lazy { line("Map", "M12 21c4.2-4.6 6.3-8.1 6.3-11.1a6.3 6.3 0 0 0-12.6 0C5.7 12.9 7.8 16.4 12 21zM9.7 9.9a2.3 2.3 0 1 0 4.6 0a2.3 2.3 0 1 0 -4.6 0") }
    val Pause by lazy { line("Pause", "M9 6v12M15 6v12") }
    val Search by lazy { line("Search", "M4.5 10.7a6.2 6.2 0 1 0 12.4 0a6.2 6.2 0 1 0 -12.4 0M15.3 15.3l4.7 4.7") }
    val Settings by lazy { line("Settings", "M5.8 12a6.2 6.2 0 1 0 12.4 0a6.2 6.2 0 1 0 -12.4 0M9.8 12a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0M12 5.8V3.2M12 20.8v-2.6M5.8 12H3.2M20.8 12h-2.6M7.6 7.6L5.8 5.8M18.2 18.2l-1.8-1.8M16.4 7.6l1.8-1.8M5.8 18.2l1.8-1.8") }
    val Star by lazy { line("Star", "M12 3.6l2.6 5.3 5.8.8-4.2 4.1 1 5.8L12 16.9l-5.2 2.7 1-5.8L3.6 9.7l5.8-.8z") }
    val Slide by lazy { line("Slide", "M6.0 3.5h12.0a2.5 2.5 0 0 1 2.5 2.5v12.0a2.5 2.5 0 0 1 -2.5 2.5h-12.0a2.5 2.5 0 0 1 -2.5 -2.5v-12.0a2.5 2.5 0 0 1 2.5 -2.5zM8 8h8a1 1 0 0 1 1 1v6a1 1 0 0 1 -1 1h-8a1 1 0 0 1 -1 -1v-6a1 1 0 0 1 1 -1z") }
    val Box by lazy { line("Box", "M5.5 8.5h13.0a1.5 1.5 0 0 1 1.5 1.5v8.5a1.5 1.5 0 0 1 -1.5 1.5h-13.0a1.5 1.5 0 0 1 -1.5 -1.5v-8.5a1.5 1.5 0 0 1 1.5 -1.5zM4.6 8.6L6.8 4.8a1 1 0 0 1 .9-.5h8.6a1 1 0 0 1 .9.5l2.2 3.8M8 13h8M8 16h5") }
    val Swap by lazy { line("Swap", "M8 4.5v15M4.5 8L8 4.5 11.5 8M16 19.5v-15M12.5 16l3.5 3.5 3.5-3.5") }
    val Phone by lazy { line("Phone", "M8 3.5h8a1.5 1.5 0 0 1 1.5 1.5v14a1.5 1.5 0 0 1 -1.5 1.5h-8a1.5 1.5 0 0 1 -1.5 -1.5v-14a1.5 1.5 0 0 1 1.5 -1.5zM10.5 17.8h3") }
    val Server by lazy { line("Server", "M5 4.5h14a1 1 0 0 1 1 1v5a1 1 0 0 1 -1 1h-14a1 1 0 0 1 -1 -1v-5a1 1 0 0 1 1 -1zM5 12.5h14a1 1 0 0 1 1 1v5a1 1 0 0 1 -1 1h-14a1 1 0 0 1 -1 -1v-5a1 1 0 0 1 1 -1zM7.5 8v.1M7.5 16v.1M11 8h5.5M11 16h5.5") }
    val Copy by lazy { line("Copy", "M9.5 8.5h9a1 1 0 0 1 1 1v9a1 1 0 0 1 -1 1h-9a1 1 0 0 1 -1 -1v-9a1 1 0 0 1 1 -1zM5.5 15.5h-1v-10a1 1 0 0 1 1 -1h10v1") }
    val Runs by lazy { line("Runs", "M3.5 6.5h17v11h-17zM8.8 6.5v11M15.2 6.5v11M6 9.2v.1M6 14.8v.1M18 9.2v.1M18 14.8v.1") }
    val Cull by lazy { line("Cull", "M4 19l1-4L15.6 4.4a1.6 1.6 0 0 1 2.3 0l1.7 1.7a1.6 1.6 0 0 1 0 2.3L9 19zM13.5 6.5l4 4") }
    val StarOn by lazy { line("StarOn", "M12 3.6l2.6 5.3 5.8.8-4.2 4.1 1 5.8L12 16.9l-5.2 2.7 1-5.8L3.6 9.7l5.8-.8z", filled = true) }

    private fun line(name: String, d: String, filled: Boolean = false) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = false).addPath(
            pathData = addPathNodes(d), fill = if (filled) SolidColor(Color.Black) else null,
            stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
}
