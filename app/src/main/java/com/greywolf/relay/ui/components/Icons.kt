package com.greywolf.relay.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Relay's line icons (24-unit grid, 1.8 stroke, round ends), drawn here so the app ships no icon font. */
object Ico {
    private val paths = mapOf(
        "bluetooth" to "M7,7 L17,16.5 L12,21 L12,3 L17,7.5 L7,17",
        "wifi" to "M2.5,9 C8,4 16,4 21.5,9 M5.5,12.5 C9.3,9.3 14.7,9.3 18.5,12.5 M8.7,15.8 C10.6,14.3 13.4,14.3 15.3,15.8 M12,19.2 L12,19.3",
        "battery" to "M9,2.8 L15,2.8 M7.5,5 L16.5,5 L16.5,21 L7.5,21 Z M10,16.5 L14,16.5 M10,13 L14,13",
        "bolt" to "M13.2,2.5 L5.5,13.2 L11.4,13.2 L10.6,21.5 L18.5,10.6 L12.6,10.6 Z",
        "clock" to "M12,3 A9,9 0 1,1 11.99,3 Z M12,7.5 L12,12 L15,14",
        "phone" to "M7.5,2.5 L16.5,2.5 Q17.5,2.5 17.5,3.5 L17.5,20.5 Q17.5,21.5 16.5,21.5 L7.5,21.5 Q6.5,21.5 6.5,20.5 L6.5,3.5 Q6.5,2.5 7.5,2.5 Z M11,18.5 L13,18.5",
        "apps" to "M4,4 L10,4 L10,10 L4,10 Z M14,4 L20,4 L20,10 L14,10 Z M4,14 L10,14 L10,20 L4,20 Z M14,14 L20,14 L20,20 L14,20 Z",
        "music" to "M9,17.5 L9,5.5 L19.5,3.5 L19.5,15.5 M9,17.5 A2.6,2.6 0 1,1 3.8,17.5 A2.6,2.6 0 1,1 9,17.5 Z M19.5,15.5 A2.6,2.6 0 1,1 14.3,15.5 A2.6,2.6 0 1,1 19.5,15.5 Z",
        "bell" to "M6,16.5 L6,11 A6,6 0 0,1 18,11 L18,16.5 L19.8,18.3 L4.2,18.3 Z M10,21 L14,21",
        "lock" to "M6,10.8 L18,10.8 L18,21 L6,21 Z M8.5,10.8 L8.5,7.8 A3.5,3.5 0 0,1 15.5,7.8 L15.5,10.8 M12,14.8 L12,17",
        "globe" to "M12,3 A9,9 0 1,1 11.99,3 Z M3,12 L21,12 M12,3 C8.6,6.6 8.6,17.4 12,21 M12,3 C15.4,6.6 15.4,17.4 12,21",
        "branch" to "M6,20.5 L6,3.5 M6,13 C6,9 9.5,7.5 17.5,7.5 M14.5,4.5 L17.5,7.5 L14.5,10.5 M6,13 C6,17 9.5,18 17.5,18 M14.5,15 L17.5,18 L14.5,21",
        "headphones" to "M4,16 L4,12.5 A8,8 0 0,1 20,12.5 L20,16 M4,14.5 L7.5,14.5 L7.5,20.5 L4,20.5 Z M16.5,14.5 L20,14.5 L20,20.5 L16.5,20.5 Z",
        "power" to "M12,3 L12,11.5 M7,6 A7.8,7.8 0 1,0 17,6",
        "play" to "M8,5 L19,12 L8,19 Z",
        "flashlight" to "M7,2.5 L17,2.5 L17,6 L14.2,10 L14.2,21.5 L9.8,21.5 L9.8,10 L7,6 Z M7,6 L17,6 M12,13.5 L12,15.5",
        "volume" to "M4,9.2 L7.8,9.2 L12.5,5 L12.5,19 L7.8,14.8 L4,14.8 Z M15.8,9.2 A4,4 0 0,1 15.8,14.8 M18.4,6.4 A8,8 0 0,1 18.4,17.6",
        "moon" to "M19.5,14.6 A8,8 0 1,1 9.4,4.5 A6.4,6.4 0 0,0 19.5,14.6 Z",
        "vibrate" to "M8.5,4 L15.5,4 L15.5,20 L8.5,20 Z M4.8,8 L4.8,16 M19.2,8 L19.2,16 M2,10 L2,14 M22,10 L22,14",
        "toast" to "M4,14 L20,14 Q21,14 21,15 L21,19 Q21,20 20,20 L4,20 Q3,20 3,19 L3,15 Q3,14 4,14 Z M7,17 L14,17 M4,4 L20,4 M4,8 L14,8",
        "speak" to "M4,5 L20,5 L20,16 L10.5,16 L6.5,19.8 L6.5,16 L4,16 Z M8,9.2 L16,9.2 M8,12.2 L13,12.2",
        "sun" to "M12,8 A4,4 0 1,1 11.99,8 Z M12,2.5 L12,4.5 M12,19.5 L12,21.5 M2.5,12 L4.5,12 M19.5,12 L21.5,12 M5.3,5.3 L6.7,6.7 M17.3,17.3 L18.7,18.7 M5.3,18.7 L6.7,17.3 M17.3,6.7 L18.7,5.3",
        "code" to "M8.5,7 L3.5,12 L8.5,17 M15.5,7 L20.5,12 L15.5,17 M13.5,5 L10.5,19",
        "variable" to "M9,4 C6.2,4 7.2,11 4.5,12 C7.2,13 6.2,20 9,20 M15,4 C17.8,4 16.8,11 19.5,12 C16.8,13 17.8,20 15,20",
        "hourglass" to "M6.5,3 L17.5,3 M6.5,21 L17.5,21 M8,3 C8,9 16,9 16,12 C16,15 8,15 8,21 M16,3 C16,9 8,9 8,12 C8,15 16,15 16,21",
        "stop" to "M6.5,6.5 L17.5,6.5 L17.5,17.5 L6.5,17.5 Z",
        "car" to "M4,16.5 L4,12 L6.2,6.8 Q6.6,6 7.5,6 L16.5,6 Q17.4,6 17.8,6.8 L20,12 L20,16.5 Z M4,12 L20,12 M6,16.5 L6,19 M18,16.5 L18,19 M7.5,14.2 L8.5,14.2 M15.5,14.2 L16.5,14.2",
        "home" to "M3.5,11 L12,4 L20.5,11 M6,9 L6,20 L18,20 L18,9 M10,20 L10,14.5 L14,14.5 L14,20",
        "plus" to "M12,5 L12,19 M5,12 L19,12",
        "back" to "M15,5 L8,12 L15,19",
        "chevron" to "M9.5,6 L15.5,12 L9.5,18",
        "down" to "M6,9.5 L12,15.5 L18,9.5",
        "close" to "M6,6 L18,18 M18,6 L6,18",
        "check" to "M4.5,12.5 L9.5,17.5 L19.5,6.5",
        "search" to "M10.5,4 A6.5,6.5 0 1,1 10.49,4 Z M15.5,15.5 L20.5,20.5",
        "more" to "M12,5.5 L12,5.6 M12,12 L12,12.1 M12,18.5 L12,18.6",
        "trash" to "M4.5,6.5 L19.5,6.5 M9.5,6.5 L9.5,4 L14.5,4 L14.5,6.5 M6.5,6.5 L7.5,20.5 L16.5,20.5 L17.5,6.5",
        "copy" to "M9,9 L20,9 L20,20 L9,20 Z M15,9 L15,4 L4,4 L4,15 L9,15",
        "up" to "M6,14.5 L12,8.5 L18,14.5",
        "warn" to "M12,3.5 L21.5,20 L2.5,20 Z M12,9.5 L12,14 M12,17 L12,17.1",
        "shield" to "M12,3 L19.5,6 L19.5,11.5 C19.5,16 16.5,19.5 12,21 C7.5,19.5 4.5,16 4.5,11.5 L4.5,6 Z M8.8,12 L11,14.2 L15.4,9.8",
        "settings" to "M12,9 A3,3 0 1,1 11.99,9 Z M12,2.8 L13.6,5.2 L16.5,4.4 L17.1,7.2 L19.9,8.1 L19,10.9 L21.2,12.9 L19,14.8 L19.6,17.7 L16.8,18.2 L15.6,20.9 L12.9,19.6 L10.4,21 L9.1,18.3 L6.2,18 L6.6,15.1 L4.4,13.3 L6.4,11.2 L5.4,8.5 L8.2,7.4 L8.7,4.5 L11.5,5.1 Z",
        "list" to "M8.5,6.5 L20,6.5 M8.5,12 L20,12 M8.5,17.5 L20,17.5 M4,6.5 L4.1,6.5 M4,12 L4.1,12 M4,17.5 L4.1,17.5",
        "pulse" to "M2.5,12 L7,12 L9.5,5.5 L14,18.5 L16.5,12 L21.5,12",
        "antenna" to "M12,11 L12,21 M9,21 L15,21 M12,11 A1.6,1.6 0 1,1 11.99,11 Z M8.2,7.4 A5.3,5.3 0 0,0 8.2,14.6 M15.8,7.4 A5.3,5.3 0 0,1 15.8,14.6 M5.4,4.6 A9.2,9.2 0 0,0 5.4,17.4 M18.6,4.6 A9.2,9.2 0 0,1 18.6,17.4",
        "edit" to "M4,20 L4.8,16 L15.8,5 Q17,3.8 18.2,5 L19,5.8 Q20.2,7 19,8.2 L8,19.2 Z M14,6.8 L17.2,10",
        "not" to "M12,3 A9,9 0 1,1 11.99,3 Z M5.6,5.6 L18.4,18.4",
        "group" to "M4,4 L10,4 M4,4 L4,20 L10,20 M14,4 L20,4 L20,20 L14,20",
        "dot" to "M12,11.9 L12,12.1",
        "watch" to "M8,6.5 Q8,5.5 9,5.5 L15,5.5 Q16,5.5 16,6.5 L16,17.5 Q16,18.5 15,18.5 L9,18.5 Q8,18.5 8,17.5 Z M9.5,5.5 L10.2,2.5 L13.8,2.5 L14.5,5.5 M9.5,18.5 L10.2,21.5 L13.8,21.5 L14.5,18.5 M12,9.5 L12,12 L13.6,13.2",
        "skip" to "M5.5,6 L13.5,12 L5.5,18 Z M18,6 L18,18",
    )

    private val cache = HashMap<String, ImageVector>()

    fun get(name: String): ImageVector = cache.getOrPut(name) {
        val d = paths[name] ?: paths.getValue("bolt")
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(d),
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = if (name == "more" || name == "dot") 2.6f else 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
    }
}
