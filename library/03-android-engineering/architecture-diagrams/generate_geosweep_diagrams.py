"""Generate proposal and architecture diagrams for GeoSweep.

The three outputs are concept illustrations and do not assert shipped v1.0 behavior.
"""

import math
import os

from matplotlib.axes import Axes
import matplotlib.patches as patches
import matplotlib.pyplot as plt

OUT_DIR = os.path.dirname(os.path.abspath(__file__)) if "__file__" in globals() else "."

BG = "#0B1220"
CARD = "#131F33"
BORDER = "#2A3F5F"
CYAN = "#38BDF8"
TEAL = "#2DD4BF"
AMBER = "#FBBF24"
CORAL = "#FB7185"
PURPLE = "#A78BFA"
TEXT = "#F1F5F9"
MUTED = "#94A3B8"


def draw_box(
    ax: Axes,
    x: float,
    y: float,
    w: float,
    h: float,
    title: str,
    subtitle: str = "",
    edge: str = CYAN,
    fill: str = CARD,
    title_size: float = 11,
    sub_size: float = 8.5,
) -> None:
    """Add a rounded rectangle and centered labels to the diagram axes.

    Parameters
    ----------
    ax : Axes
        Matplotlib axes receiving the diagram shapes and labels.
    x : float
        Horizontal coordinate in diagram units.
    y : float
        Vertical coordinate in diagram units.
    w : float
        Width in pixels or normalized diagram units.
    h : float
        Height in pixels or normalized diagram units.
    title : str
        Primary label text.
    subtitle : str
        Optional secondary label text.
    edge : str
        Outline color as a hexadecimal string.
    fill : str
        Fill color as a hexadecimal string.
    title_size : float
        Primary label font size in points.
    sub_size : float
        Secondary label font size in points.
    """
    box = patches.FancyBboxPatch(
        (x, y),
        w,
        h,
        boxstyle="round,pad=0.02,rounding_size=0.02",
        linewidth=1.8,
        edgecolor=edge,
        facecolor=fill,
    )
    ax.add_patch(box)
    if subtitle:
        ax.text(
            x + w / 2,
            y + h * 0.68,
            title,
            color=TEXT,
            fontsize=title_size,
            fontweight="bold",
            ha="center",
            va="center",
            family="sans-serif",
        )
        ax.text(
            x + w / 2,
            y + h * 0.30,
            subtitle,
            color=MUTED,
            fontsize=sub_size,
            ha="center",
            va="center",
            family="sans-serif",
        )
    else:
        ax.text(
            x + w / 2,
            y + h / 2,
            title,
            color=TEXT,
            fontsize=title_size,
            fontweight="bold",
            ha="center",
            va="center",
            family="sans-serif",
        )


def draw_arrow(ax: Axes, x1: float, y1: float, x2: float, y2: float, color: str = MUTED) -> None:
    """Add a directed arrow between two diagram coordinates.

    Parameters
    ----------
    ax : Axes
        Matplotlib axes receiving the diagram shapes and labels.
    x1 : float
        Starting horizontal coordinate in diagram units.
    y1 : float
        Starting vertical coordinate in diagram units.
    x2 : float
        Ending horizontal coordinate in diagram units.
    y2 : float
        Ending vertical coordinate in diagram units.
    color : str
        Hexadecimal color string used for the arrow.
    """
    ax.annotate(
        "",
        xy=(x2, y2),
        xytext=(x1, y1),
        arrowprops=dict(arrowstyle="->,head_width=0.25,head_length=0.3", color=color, lw=1.6),
    )


def build_diagram_1(out_dir: str) -> str:
    """Render the modular topology and dependency injection diagram.

    Parameters
    ----------
    out_dir : str
        Directory where generated files are written.

    Returns
    -------
    str
        Path to the saved modular topology diagram PNG.
    """
    fig, ax = plt.subplots(figsize=(13, 7.5), dpi=180)
    fig.patch.set_facecolor(BG)
    ax.set_facecolor(BG)
    ax.set_xlim(0, 1)
    ax.set_ylim(0, 1)
    ax.axis("off")

    ax.text(
        0.5,
        0.94,
        "GeoSweep - Modular Gradle Topology & Multi-Surface DI Architecture",
        color=TEXT,
        fontsize=16,
        fontweight="bold",
        ha="center",
    )
    ax.text(
        0.5,
        0.90,
        "app.geosweep  |  API 36 (Android 16)  |  MapLibre Native 13.5.5  |  Car App 1.7.0  |  Zero-Tracker Core",
        color=CYAN,
        fontsize=10,
        ha="center",
    )

    draw_box(
        ax,
        0.28,
        0.76,
        0.44,
        0.10,
        ":app  (GeoSweepApplication + AppServicesContainer)",
        "DI Root | Build Flavors (sideload / play) | .debug suffix | R8",
        edge=AMBER,
        title_size=11,
    )

    draw_box(
        ax,
        0.04,
        0.50,
        0.28,
        0.16,
        ":feature-map  (Phone UI)",
        "Compose + DisposableEffect MapView\n6h Playback + Swipe Curtain\nOffline Sheet + Diagnostics",
        edge=CYAN,
    )
    draw_box(
        ax,
        0.36,
        0.50,
        0.28,
        0.16,
        ":feature-auto  (Android Auto)",
        "CarAppService (Flavor HostValidator)\nNavigationTemplate + stableArea\n30fps Cap + Passive Coexistence",
        edge=TEAL,
    )
    draw_box(
        ax,
        0.68,
        0.50,
        0.28,
        0.16,
        ":feature-widget  (Glance)",
        "Resizable AppWidget + WorkManager\nSemaphore(6) Parallel Tile Fetch\nBitmapFactory + Options Persist",
        edge=PURPLE,
    )

    draw_arrow(ax, 0.40, 0.76, 0.18, 0.67, AMBER)
    draw_arrow(ax, 0.50, 0.76, 0.50, 0.67, AMBER)
    draw_arrow(ax, 0.60, 0.76, 0.82, 0.67, AMBER)

    draw_box(
        ax,
        0.04,
        0.35,
        0.92,
        0.09,
        "Single Immutable State Engine  (StateFlow + Master UTC Clock + Per-Surface Overlay Instances)",
        "High-Freq GPS/Heading -> MapLibre Surface directly   |   Low-Freq Template State (distinctUntilChanged) -> Auto invalidate()",
        edge=AMBER,
        fill="#1B283E",
        title_size=10.5,
    )

    for cx in [0.18, 0.50, 0.82]:
        draw_arrow(ax, cx, 0.50, cx, 0.45, CYAN)

    draw_box(
        ax,
        0.04,
        0.09,
        0.28,
        0.18,
        ":core-ogc  (Pure Kotlin JVM)",
        "OGC Tiles {z}/{y}/{x} Normalizer\nEDR /position & /corridor (CRS84)\nCoverageJSON | STAC/COG | GeoRecipe\nZero Android SDK Dependencies",
        edge=TEAL,
    )
    draw_box(
        ax,
        0.36,
        0.09,
        0.28,
        0.18,
        ":core-location  (Geodesic)",
        "Hybrid Compass + GPS Heading Fusion\nWGS84 1 / 2.5 / 5 mi Range Rings\nOn-Device Point-in-Polygon Geofence\nMGRS / USNG / WKT Utilities",
        edge=CYAN,
    )
    draw_box(
        ax,
        0.68,
        0.09,
        0.28,
        0.18,
        ":core-database  (Storage & Vault)",
        "Tier 1: Offline .pmtiles / MBTiles\nTier 2: 250 MB Volatile Radar Cache\nAndroid Keystore Auth Vault\nRemote Static Catalog ETag Store",
        edge=CORAL,
    )

    for cx in [0.18, 0.50, 0.82]:
        draw_arrow(ax, cx, 0.35, cx, 0.28, MUTED)

    path = os.path.join(out_dir, "01_modular_topology_and_di.png")
    plt.tight_layout()
    plt.savefig(path, dpi=180, facecolor=BG)
    plt.close(fig)
    return path


def build_diagram_2(out_dir: str) -> str:
    """Render the network cache tiers and upstream pipeline diagram.

    Parameters
    ----------
    out_dir : str
        Directory where generated files are written.

    Returns
    -------
    str
        Path to the saved cache tier diagram PNG.
    """
    fig, ax = plt.subplots(figsize=(13, 7.0), dpi=180)
    fig.patch.set_facecolor(BG)
    ax.set_facecolor(BG)
    ax.set_xlim(0, 1)
    ax.set_ylim(0, 1)
    ax.axis("off")

    ax.text(
        0.5,
        0.94,
        "GeoSweep - Cache Tier Isolation, PMTiles & Fair-Use Network Pipeline",
        color=TEXT,
        fontsize=16,
        fontweight="bold",
        ha="center",
    )
    ax.text(
        0.5,
        0.90,
        "Protects offline basemaps from high-churn radar eviction & prevents upstream IP bans",
        color=TEAL,
        fontsize=10,
        ha="center",
    )

    draw_box(
        ax,
        0.04,
        0.55,
        0.42,
        0.28,
        "Single Shared OkHttpClient",
        "Registered with MapLibre via HttpRequestUtil.setOkHttpClient\n\n- User-Agent: GeoSweep/1.0 (+https://geosweep.app)\n- Max 6 concurrent requests/host (NOAA, IEM, pygeoapi)\n- HTTP 429 Retry-After Exponential Backoff\n- Keystore Auth Header Injection + Telemetry Interceptor",
        edge=CYAN,
        title_size=12,
        sub_size=8.5,
    )

    draw_box(
        ax,
        0.54,
        0.57,
        0.42,
        0.26,
        "TIER 1 - Persistent Offline Storage",
        "Path: filesDir/tier1_basemaps/ & MapLibre OfflineManager\n\n- Local .pmtiles archives (pmtiles://file://...)\n- Static OGC reference layers + bundled PBF glyphs/sprites\n- Pre-flight check: usableSpace > required + 500 MB\n- NEVER evicted by radar playback or Clear Live Cache",
        edge=TEAL,
        fill="#0F262B",
        title_size=12,
        sub_size=8.5,
    )

    draw_box(
        ax,
        0.54,
        0.16,
        0.42,
        0.28,
        "TIER 2 - Volatile Real-Time Cache (250 MB Cap)",
        "Path: cacheDir/geosweep_tier2_http_cache/\n\n- High-churn 6-hour MRMS radar & GOES-East IR frames\n- OGC API - EDR CoverageJSON & STAC/COG dynamic tiles\n- Strict LRU eviction + 1-tap Clear Live Cache\n- Degrades gracefully offline (pauses retries, keeps Tier 1)",
        edge=AMBER,
        fill="#241E14",
        title_size=12,
        sub_size=8.5,
    )

    draw_box(
        ax,
        0.04,
        0.16,
        0.42,
        0.28,
        "Upstream Open Geospatial Ecosystem",
        "- Static Remote Catalog: geosweep.app/catalog/v1.json (ETag)\n- NOAA / IEM NEXRAD & GOES-East Temporal Tiles\n- Self-Hosted pygeoapi / Martin / TiTiler (Tailscale/HTTPS)\n- STAC API + Cloud Optimized GeoTIFF + FlatGeobuf",
        edge=PURPLE,
        title_size=12,
        sub_size=8.5,
    )

    draw_arrow(ax, 0.25, 0.44, 0.25, 0.55, PURPLE)
    draw_arrow(ax, 0.46, 0.70, 0.54, 0.70, TEAL)
    draw_arrow(ax, 0.46, 0.62, 0.54, 0.34, AMBER)

    ax.text(
        0.50,
        0.06,
        "Zero-Tracker Boundary: No third-party analytics or crash SDKs. Diagnostics stay in a 250-event in-memory ring buffer.",
        color=MUTED,
        fontsize=9.5,
        ha="center",
        style="italic",
    )

    path = os.path.join(out_dir, "02_cache_tiers_and_pmtiles_pipeline.png")
    plt.tight_layout()
    plt.savefig(path, dpi=180, facecolor=BG)
    plt.close(fig)
    return path


def build_diagram_3(out_dir: str) -> str:
    """Render the Android Auto layout and corridor concept diagram.

    Parameters
    ----------
    out_dir : str
        Directory where generated files are written.

    Returns
    -------
    str
        Path to the saved Android Auto concept diagram PNG.
    """
    fig, ax = plt.subplots(figsize=(13, 6.8), dpi=180)
    fig.patch.set_facecolor(BG)
    ax.set_facecolor(BG)
    ax.set_xlim(0, 1)
    ax.set_ylim(0, 1)
    ax.axis("off")

    ax.text(
        0.5,
        0.94,
        "Android Auto Coolwalk Layout, Passive Coexistence & EDR Corridor-Ahead",
        color=TEXT,
        fontsize=15.5,
        fontweight="bold",
        ha="center",
    )
    ax.text(
        0.5,
        0.90,
        "No navigationStarted() hijack  |  stableArea-padded HUD  |  15-mile projected OGC EDR /corridor query",
        color=CYAN,
        fontsize=10,
        ha="center",
    )

    bezel = patches.FancyBboxPatch(
        (0.04, 0.10),
        0.92,
        0.74,
        boxstyle="round,pad=0.015,rounding_size=0.03",
        linewidth=2.5,
        edgecolor="#475569",
        facecolor="#0F172A",
    )
    ax.add_patch(bezel)

    dock = patches.FancyBboxPatch(
        (0.055, 0.12),
        0.06,
        0.70,
        boxstyle="round,pad=0.005,rounding_size=0.015",
        linewidth=1,
        edgecolor="#334155",
        facecolor="#1E293B",
    )
    ax.add_patch(dock)
    ax.text(
        0.085,
        0.47,
        "AA\nDock",
        color=MUTED,
        fontsize=8.5,
        ha="center",
        va="center",
        fontweight="bold",
    )

    map_rect = patches.FancyBboxPatch(
        (0.13, 0.12),
        0.56,
        0.70,
        boxstyle="round,pad=0.005,rounding_size=0.02",
        linewidth=1.8,
        edgecolor=CYAN,
        facecolor="#0B192C",
    )
    ax.add_patch(map_rect)

    cx, cy = 0.39, 0.40
    for r, lbl in [(0.055, "1 mi"), (0.11, "2.5 mi"), (0.175, "5 mi")]:
        ring = patches.Circle(
            (cx, cy), r, fill=False, edgecolor=CYAN, linestyle="--", linewidth=1.1, alpha=0.65
        )
        ax.add_patch(ring)
        ax.text(cx + r * 0.72, cy - r * 0.72, lbl, color=CYAN, fontsize=7.5, alpha=0.85)

    corridor = patches.Polygon(
        [
            [cx - 0.015, cy + 0.01],
            [cx + 0.015, cy + 0.01],
            [cx + 0.085, cy + 0.30],
            [cx + 0.035, cy + 0.32],
        ],
        closed=True,
        facecolor=AMBER,
        alpha=0.22,
        edgecolor=AMBER,
        linewidth=1.5,
        linestyle="-",
    )
    ax.add_patch(corridor)
    ax.plot([cx, cx + 0.06], [cy, cy + 0.31], color=AMBER, linewidth=2.0)
    ax.text(
        cx + 0.12,
        cy + 0.25,
        "EDR /corridor\n15 mi ahead\n(LINESTRING)",
        color=AMBER,
        fontsize=8.5,
        fontweight="bold",
    )

    warn = patches.Polygon(
        [
            [cx + 0.02, cy + 0.19],
            [cx + 0.11, cy + 0.22],
            [cx + 0.09, cy + 0.33],
            [cx - 0.02, cy + 0.28],
        ],
        closed=True,
        facecolor=CORAL,
        alpha=0.28,
        edgecolor=CORAL,
        linewidth=1.5,
    )
    ax.add_patch(warn)
    ax.text(
        cx - 0.15,
        cy + 0.25,
        "On-Device Geofence\n(Warning Polygon)",
        color=CORAL,
        fontsize=8,
        fontweight="bold",
    )

    puck = patches.RegularPolygon(
        (cx, cy),
        numVertices=3,
        radius=0.02,
        orientation=math.radians(-12),
        facecolor=TEAL,
        edgecolor="white",
        linewidth=1.2,
    )
    ax.add_patch(puck)

    draw_box(
        ax,
        0.45,
        0.73,
        0.22,
        0.07,
        "ActionStrip: [Play 6h] [Identify]",
        edge=TEAL,
        fill="#132A33",
        title_size=8.5,
    )
    draw_box(
        ax,
        0.15,
        0.145,
        0.27,
        0.11,
        "Dec 6 | 8:15 AM  [LIVE]",
        "[-6h] --------* [Now]",
        edge=CYAN,
        fill="#0E1B2E",
        title_size=8.5,
        sub_size=8,
    )

    draw_box(
        ax,
        0.71,
        0.48,
        0.23,
        0.34,
        "Google Maps / Waze\n(Active Turn-by-Turn)",
        "Continues uninterrupted!\nGeoSweep omits\nnavigationStarted()",
        edge=TEAL,
        fill="#122620",
        title_size=10,
        sub_size=8.5,
    )

    draw_box(
        ax,
        0.71,
        0.12,
        0.23,
        0.32,
        "CarToast Alert\n(Zero Cloud)",
        "Severe T-Storm 3.2 mi\nahead (015 deg) | 52 dBZ\n\n+ MapActionStrip (+ / -)",
        edge=CORAL,
        fill="#2A1622",
        title_size=10,
        sub_size=8.5,
    )

    path = os.path.join(out_dir, "03_android_auto_coolwalk_and_edr_corridor.png")
    plt.tight_layout()
    plt.savefig(path, dpi=180, facecolor=BG)
    plt.close(fig)
    return path


if __name__ == "__main__":
    for fn in (build_diagram_1, build_diagram_2, build_diagram_3):
        print("Generated:", fn(OUT_DIR))
