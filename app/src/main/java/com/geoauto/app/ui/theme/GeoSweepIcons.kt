package com.geoauto.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Self-contained 24dp stroked vector icons for GeoSweep HUD, sheets, and controls.
 * Avoids external material-icons-extended APK bloat while maintaining consistent 2dp stroke weight.
 */
object GeoSweepIcons {
    private val strokeBrush = SolidColor(Color.Black)

    private inline fun buildIcon(
        name: String,
        block: ImageVector.Builder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply(block).build()

    private inline fun ImageVector.Builder.strokePath(
        fill: SolidColor? = null,
        strokeWidth: Float = 2f,
        block: PathBuilder.() -> Unit
    ) {
        path(
            fill = fill,
            stroke = strokeBrush,
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block
        )
    }

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx + r, cy)
        arcToRelative(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, dx1 = -2f * r, dy1 = 0f)
        arcToRelative(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, dx1 = 2f * r, dy1 = 0f)
    }

    val RadarSweep: ImageVector by lazy {
        buildIcon("RadarSweep") {
            strokePath {
                // Outer 270-degree radar sweep arc
                moveTo(19.07f, 4.93f)
                arcToRelative(10f, 10f, 0f, isMoreThanHalf = true, isPositiveArc = false, dx1 = 2.93f, dy1 = 7.07f)
                // Inner ring
                circle(12f, 12f, 5.5f)
                // Sweep beam toward upper-right
                moveTo(12f, 12f)
                lineTo(19.07f, 4.93f)
            }
            path(fill = strokeBrush) {
                circle(12f, 12f, 1.75f)
            }
        }
    }

    val Layers: ImageVector by lazy {
        buildIcon("Layers") {
            strokePath {
                // Top diamond
                moveTo(12f, 3f)
                lineTo(2f, 8.5f)
                lineTo(12f, 14f)
                lineTo(22f, 8.5f)
                close()
                // Middle chevron
                moveTo(2f, 12.5f)
                lineTo(12f, 18f)
                lineTo(22f, 12.5f)
                // Bottom chevron
                moveTo(2f, 16.5f)
                lineTo(12f, 22f)
                lineTo(22f, 16.5f)
            }
        }
    }

    val OfflineCloud: ImageVector by lazy {
        buildIcon("OfflineCloud") {
            strokePath {
                moveTo(6.5f, 18f)
                horizontalLineTo(17.5f)
                arcToRelative(4f, 4f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = 0.7f, dy1 = -7.94f)
                arcToRelative(5.5f, 5.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = -10.56f, dy1 = -1.16f)
                arcToRelative(3.75f, 3.75f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = -1.14f, dy1 = 9.1f)
                close()
                // Download arrow inside cloud
                moveTo(12f, 11f)
                verticalLineTo(15.5f)
                moveTo(9.75f, 13.5f)
                lineTo(12f, 15.75f)
                lineTo(14.25f, 13.5f)
            }
        }
    }

    val NetworkPulse: ImageVector by lazy {
        buildIcon("NetworkPulse") {
            strokePath {
                moveTo(2f, 12f)
                horizontalLineTo(6f)
                lineTo(9f, 5f)
                lineTo(13f, 19f)
                lineTo(16.5f, 10f)
                lineTo(18.5f, 12f)
                horizontalLineTo(22f)
            }
        }
    }

    val Crosshair: ImageVector by lazy {
        buildIcon("Crosshair") {
            strokePath {
                circle(12f, 12f, 7f)
                moveTo(12f, 2f)
                verticalLineTo(6f)
                moveTo(12f, 18f)
                verticalLineTo(22f)
                moveTo(2f, 12f)
                horizontalLineTo(6f)
                moveTo(18f, 12f)
                horizontalLineTo(22f)
            }
            path(fill = strokeBrush) {
                circle(12f, 12f, 1.5f)
            }
        }
    }

    val CompassNorth: ImageVector by lazy {
        buildIcon("CompassNorth") {
            strokePath {
                circle(12f, 12f, 9f)
                moveTo(15.5f, 8.5f)
                lineTo(13.4f, 13.4f)
                lineTo(8.5f, 15.5f)
                lineTo(10.6f, 10.6f)
                close()
            }
        }
    }

    val NavigationArrow: ImageVector by lazy {
        buildIcon("NavigationArrow") {
            strokePath {
                moveTo(12f, 3f)
                lineTo(19f, 20f)
                lineTo(12f, 16.5f)
                lineTo(5f, 20f)
                close()
            }
        }
    }

    val RangeRings: ImageVector by lazy {
        buildIcon("RangeRings") {
            strokePath {
                circle(12f, 12f, 9.5f)
                circle(12f, 12f, 5.5f)
            }
            path(fill = strokeBrush) {
                circle(12f, 12f, 1.8f)
            }
        }
    }

    val Play: ImageVector by lazy {
        buildIcon("Play") {
            strokePath {
                moveTo(7f, 5f)
                lineTo(19f, 12f)
                lineTo(7f, 19f)
                close()
            }
        }
    }

    val Pause: ImageVector by lazy {
        buildIcon("Pause") {
            strokePath {
                moveTo(8f, 5f)
                verticalLineTo(19f)
                moveTo(16f, 5f)
                verticalLineTo(19f)
            }
        }
    }

    val Recenter: ImageVector by lazy {
        buildIcon("Recenter") {
            strokePath {
                // Corner reticle brackets
                moveTo(4f, 8f)
                verticalLineTo(5f)
                arcToRelative(1f, 1f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = 1f, dy1 = -1f)
                horizontalLineTo(8f)
                moveTo(16f, 4f)
                horizontalLineTo(19f)
                arcToRelative(1f, 1f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = 1f, dy1 = 1f)
                verticalLineTo(8f)
                moveTo(20f, 16f)
                verticalLineTo(19f)
                arcToRelative(1f, 1f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = -1f, dy1 = 1f)
                horizontalLineTo(16f)
                moveTo(8f, 20f)
                horizontalLineTo(5f)
                arcToRelative(1f, 1f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = -1f, dy1 = -1f)
                verticalLineTo(16f)
                circle(12f, 12f, 3.5f)
            }
        }
    }

    val InfoShield: ImageVector by lazy {
        buildIcon("InfoShield") {
            strokePath {
                moveTo(12f, 3f)
                lineTo(4.5f, 6.2f)
                verticalLineTo(11.5f)
                curveTo(4.5f, 16.4f, 7.7f, 20.3f, 12f, 21.5f)
                curveTo(16.3f, 20.3f, 19.5f, 16.4f, 19.5f, 11.5f)
                verticalLineTo(6.2f)
                close()
                moveTo(12f, 11.2f)
                verticalLineTo(16f)
            }
            path(fill = strokeBrush) {
                circle(12f, 8.2f, 1f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        buildIcon("Refresh") {
            strokePath {
                moveTo(20f, 11f)
                arcToRelative(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = false, dx1 = -2.1f, dy1 = 5.4f)
                moveTo(20f, 4f)
                verticalLineTo(11f)
                horizontalLineTo(13f)
            }
        }
    }

    val CheckCircle: ImageVector by lazy {
        buildIcon("CheckCircle") {
            strokePath {
                circle(12f, 12f, 9f)
                moveTo(8.5f, 12.2f)
                lineTo(11f, 14.7f)
                lineTo(15.8f, 9.8f)
            }
        }
    }

    val WarningAmber: ImageVector by lazy {
        buildIcon("WarningAmber") {
            strokePath {
                moveTo(10.5f, 4.4f)
                lineTo(3.2f, 17.5f)
                arcToRelative(1.7f, 1.7f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = 1.5f, dy1 = 2.5f)
                horizontalLineTo(19.3f)
                arcToRelative(1.7f, 1.7f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = 1.5f, dy1 = -2.5f)
                lineTo(13.5f, 4.4f)
                arcToRelative(1.7f, 1.7f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = -3f, dy1 = 0f)
                close()
                moveTo(12f, 9.5f)
                verticalLineTo(13.5f)
            }
            path(fill = strokeBrush) {
                circle(12f, 16.5f, 1f)
            }
        }
    }

    val ChevronUp: ImageVector by lazy {
        buildIcon("ChevronUp") {
            strokePath {
                moveTo(6f, 15f)
                lineTo(12f, 9f)
                lineTo(18f, 15f)
            }
        }
    }

    val ChevronDown: ImageVector by lazy {
        buildIcon("ChevronDown") {
            strokePath {
                moveTo(6f, 9f)
                lineTo(12f, 15f)
                lineTo(18f, 9f)
            }
        }
    }

    val Delete: ImageVector by lazy {
        buildIcon("Delete") {
            strokePath {
                moveTo(4f, 7f)
                horizontalLineTo(20f)
                moveTo(9f, 7f)
                verticalLineTo(4.5f)
                arcToRelative(0.5f, 0.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = 0.5f, dy1 = -0.5f)
                horizontalLineTo(14.5f)
                arcToRelative(0.5f, 0.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = 0.5f, dy1 = 0.5f)
                verticalLineTo(7f)
                moveTo(6.5f, 7f)
                lineTo(7.4f, 19.2f)
                arcToRelative(1f, 1f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = 1f, dy1 = 0.8f)
                horizontalLineTo(15.6f)
                arcToRelative(1f, 1f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = 1f, dy1 = -0.8f)
                lineTo(17.5f, 7f)
                moveTo(10f, 11f)
                verticalLineTo(16f)
                moveTo(14f, 11f)
                verticalLineTo(16f)
            }
        }
    }

    val Close: ImageVector by lazy {
        buildIcon("Close") {
            strokePath {
                moveTo(6f, 6f)
                lineTo(18f, 18f)
                moveTo(18f, 6f)
                lineTo(6f, 18f)
            }
        }
    }

    val LockKey: ImageVector by lazy {
        buildIcon("LockKey") {
            strokePath {
                moveTo(5.5f, 11f)
                horizontalLineTo(18.5f)
                arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = 1.5f, dy1 = 1.5f)
                verticalLineTo(19f)
                arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = -1.5f, dy1 = 1.5f)
                horizontalLineTo(5.5f)
                arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = -1.5f, dy1 = -1.5f)
                verticalLineTo(12.5f)
                arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = 1.5f, dy1 = -1.5f)
                close()
                moveTo(8f, 11f)
                verticalLineTo(7.5f)
                arcToRelative(4f, 4f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = 8f, dy1 = 0f)
                verticalLineTo(11f)
                moveTo(12f, 15f)
                verticalLineTo(17.2f)
            }
        }
    }

    val ContentCopy: ImageVector by lazy {
        buildIcon("ContentCopy") {
            strokePath {
                moveTo(9f, 9f)
                horizontalLineTo(19f)
                arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = 1.5f, dy1 = 1.5f)
                verticalLineTo(19.5f)
                arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = -1.5f, dy1 = 1.5f)
                horizontalLineTo(9f)
                arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = -1.5f, dy1 = -1.5f)
                verticalLineTo(10.5f)
                arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = 1.5f, dy1 = -1.5f)
                close()
                moveTo(5f, 15f)
                horizontalLineTo(4.5f)
                arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = -1.5f, dy1 = -1.5f)
                verticalLineTo(4.5f)
                arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = 1.5f, dy1 = -1.5f)
                horizontalLineTo(13.5f)
                arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = true, dx1 = 1.5f, dy1 = 1.5f)
                verticalLineTo(5f)
            }
        }
    }

    val Speed: ImageVector by lazy {
        buildIcon("Speed") {
            strokePath {
                moveTo(4.6f, 17.4f)
                arcToRelative(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, dx1 = 14.8f, dy1 = 0f)
                moveTo(12f, 13.5f)
                lineTo(16.5f, 9f)
            }
            path(fill = strokeBrush) {
                circle(12f, 13.5f, 1.5f)
            }
        }
    }
}
