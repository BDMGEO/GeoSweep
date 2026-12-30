package com.geoauto.app.data

/**
 * Single registry for GeoSweep's built-in service endpoints, basemap styles,
 * and default fallback map center coordinates.
 */
object DefaultEndpoints {
    const val NOAA_NWS_HOST = "api.weather.gov"
    const val NOAA_NWS_BASE_URL = "https://$NOAA_NWS_HOST"
    const val OPEN_METEO_HOST = "api.open-meteo.com"
    const val OPEN_METEO_BASE_URL = "https://$OPEN_METEO_HOST"
    const val OPEN_METEO_FORECAST_URL = "$OPEN_METEO_BASE_URL/v1/forecast"
    const val IEM_RADAR_HOST = "mesonet.agron.iastate.edu"
    const val IEM_RADAR_METADATA = "https://$IEM_RADAR_HOST/data/gis/images/4326/USCOMP/n0q_0.json"
    const val IEM_RADAR_WMS_ENDPOINT = "https://$IEM_RADAR_HOST/cgi-bin/wms/nexrad/n0q-t.cgi"
    const val IEM_RADAR_XYZ_TEMPLATE = "https://$IEM_RADAR_HOST/cache/tile.py/1.0.0/nexrad-n0q-900913/{z}/{x}/{y}.png"
    const val IEM_RADAR_LAYER = "nexrad-n0q-wmst"
    const val OPENFREEMAP_HOST = "tiles.openfreemap.org"
    const val LIGHT_STYLE_URL = "https://$OPENFREEMAP_HOST/styles/liberty"
    const val DARK_STYLE_URL = "https://$OPENFREEMAP_HOST/styles/dark"
    const val DEFAULT_LATITUDE = 39.0707
    const val DEFAULT_LONGITUDE = -75.5602
}
