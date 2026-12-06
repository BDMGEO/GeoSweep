package app.geosweep.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val GeoSweepShapes = Shapes(
    small = RoundedCornerShape(8.dp),   // Status pills (LIVE, STALE, 5G/VPN)
    medium = RoundedCornerShape(12.dp), // Floating HUD cards & TemporalDateStampOverlay
    large = RoundedCornerShape(16.dp)   // Modal bottom sheets (Offline Maps, Layers, Diagnostics)
)
