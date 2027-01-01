package com.geoauto.app.ui.components

import android.content.res.Resources
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.Settings
import android.widget.ImageView
import androidx.annotation.RawRes
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.SweepBlue600
import com.geoauto.app.ui.theme.SweepBorder
import com.geoauto.app.ui.theme.SweepCyan400
import com.geoauto.app.ui.theme.SweepNavy950
import com.geoauto.app.ui.theme.TelemetryNumericStyle
import kotlin.math.cos
import kotlin.math.sin

private val EmblemRadialCore = Color(0xFF162A4A)
private val EmblemBackdropColors = listOf(EmblemRadialCore, SweepNavy950)
private val EmblemSweepWedgeColors = listOf(
    SweepCyan400.copy(alpha = 0.45f),
    SweepCyan400.copy(alpha = 0.14f)
)
private val EmblemRingSpecs = listOf(
    0.84f to 0.30f,
    0.60f to 0.48f,
    0.36f to 0.70f
)
private val EmblemBeamAngleRad = Math.toRadians(-28.0)

/**
 * Static Supercell v2 brand emblem rendered via Compose Canvas: radial navy backdrop,
 * 1dp border ring, three concentric cyan radar rings, upper-right sweep wedge, and
 * centered blue location puck with crisp white stroke.
 */
@Composable
fun GeoSweepEmblem(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp
) {
    Spacer(
        modifier = modifier
            .size(size)
            .drawWithCache {
                val diameter = this.size.minDimension
                val radius = diameter / 2f
                val center = Offset(this.size.width / 2f, this.size.height / 2f)

                val backdropBrush = Brush.radialGradient(
                    colors = EmblemBackdropColors,
                    center = center,
                    radius = radius
                )

                val ringStrokeWidth = 1.dp.toPx()
                val ringStroke = Stroke(width = ringStrokeWidth)

                // Upper-right radar sweep wedge (-90 deg = 12 o'clock to 0 deg = 3 o'clock)
                val sweepRadius = radius * 0.88f
                val sweepBrush = Brush.radialGradient(
                    colors = EmblemSweepWedgeColors,
                    center = center,
                    radius = sweepRadius
                )
                val sweepTopLeft = Offset(center.x - sweepRadius, center.y - sweepRadius)
                val sweepSize = Size(sweepRadius * 2f, sweepRadius * 2f)

                // Leading sweep beam line at -28 deg (upper-right quadrant)
                val beamEnd = Offset(
                    x = center.x + (sweepRadius * cos(EmblemBeamAngleRad)).toFloat(),
                    y = center.y + (sweepRadius * sin(EmblemBeamAngleRad)).toFloat()
                )
                val beamStrokeWidth = (1.5f).dp.toPx()

                val outerBorderRadius = radius - ringStrokeWidth / 2f
                val puckRadius = (radius * 0.19f).coerceAtLeast(3.dp.toPx())
                val puckCollarRadius = puckRadius + 1.5.dp.toPx()

                onDrawBehind {
                    drawCircle(
                        brush = backdropBrush,
                        radius = radius,
                        center = center
                    )

                    EmblemRingSpecs.forEach { (fraction, alpha) ->
                        drawCircle(
                            color = SweepCyan400.copy(alpha = alpha),
                            radius = radius * fraction,
                            center = center,
                            style = ringStroke
                        )
                    }

                    drawArc(
                        brush = sweepBrush,
                        startAngle = -90f,
                        sweepAngle = 90f,
                        useCenter = true,
                        topLeft = sweepTopLeft,
                        size = sweepSize
                    )

                    drawLine(
                        color = SweepCyan400,
                        start = center,
                        end = beamEnd,
                        strokeWidth = beamStrokeWidth,
                        cap = StrokeCap.Round
                    )

                    // Outer border ring
                    drawCircle(
                        color = SweepBorder,
                        radius = outerBorderRadius,
                        center = center,
                        style = ringStroke
                    )

                    // Location puck dot with crisp white collar
                    drawCircle(
                        color = Color.White,
                        radius = puckCollarRadius,
                        center = center
                    )
                    drawCircle(
                        color = SweepBlue600,
                        radius = puckRadius,
                        center = center
                    )
                }
            }
    )
}

/**
 * Hardware-accelerated animated WebP brand logo (API 28+) that honors system reduced-motion
 * settings and cleanly falls back to [GeoSweepEmblem] on API 26-27, disabled animations, or
 * decode errors.
 */
@Composable
fun GeoSweepAnimatedLogo(
    @RawRes rawResId: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val animationsEnabled = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) > 0f
        }.getOrDefault(true)
    }

    val decodedDrawable = remember(rawResId, animationsEnabled, context, resources) {
        if (animationsEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            decodeAnimatedLogoDrawable(resources, rawResId)
        } else {
            null
        }
    }

    if (decodedDrawable != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        DisposableEffect(decodedDrawable) {
            startAnimatedDrawableIfSupported(decodedDrawable)
            onDispose {
                stopAnimatedDrawableIfSupported(decodedDrawable)
            }
        }
        AndroidView(
            factory = { viewContext ->
                ImageView(viewContext).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    this.contentDescription = contentDescription
                    setImageDrawable(decodedDrawable)
                    startAnimatedDrawableIfSupported(decodedDrawable)
                }
            },
            update = { imageView ->
                imageView.contentDescription = contentDescription
                if (imageView.drawable !== decodedDrawable) {
                    imageView.setImageDrawable(decodedDrawable)
                }
                startAnimatedDrawableIfSupported(decodedDrawable)
            },
            onRelease = { imageView ->
                stopAnimatedDrawableIfSupported(imageView.drawable)
                imageView.setImageDrawable(null)
            },
            modifier = modifier.size(size)
        )
    } else {
        GeoSweepEmblem(
            modifier = modifier.semantics {
                this.contentDescription = contentDescription
            },
            size = size
        )
    }
}

@RequiresApi(Build.VERSION_CODES.P)
private fun decodeAnimatedLogoDrawable(resources: Resources, @RawRes rawResId: Int): Drawable? =
    runCatching {
        val source = ImageDecoder.createSource(resources, rawResId)
        ImageDecoder.decodeDrawable(source)
    }.getOrNull()

@RequiresApi(Build.VERSION_CODES.P)
private fun startAnimatedDrawableIfSupported(drawable: Drawable?) {
    if (drawable is AnimatedImageDrawable) {
        drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
        if (!drawable.isRunning) {
            drawable.start()
        }
    }
}

@RequiresApi(Build.VERSION_CODES.P)
private fun stopAnimatedDrawableIfSupported(drawable: Drawable?) {
    if (drawable is AnimatedImageDrawable && drawable.isRunning) {
        drawable.stop()
    }
}

/**
 * Translucent instrument-grade HUD container card with calibrated 1dp border and elevation.
 */
@Composable
fun HudGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val extended = GeoSweepTheme.extendedColors
    Surface(
        modifier = modifier,
        shape = shape,
        color = extended.surfaceGlass,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, extended.borderSubtle),
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

/**
 * Compact 8dp rounded status pill with translucent tint fill, subtle border, optional status dot,
 * and tabular-numeral label.
 */
@Composable
fun HudStatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    showDot: Boolean = true
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(color = color, shape = CircleShape)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Standard section header for HUD sheets and cards with optional leading icon, subtitle, and
 * trailing action slot.
 */
@Composable
@Suppress("FunctionNaming")
fun HudSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.size(4.dp))
            trailing()
        }
    }
}
