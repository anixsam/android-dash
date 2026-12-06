package dev.anix.dash.offline

/**
 * Map data sources. OpenFreeMap serves OpenStreetMap vector tiles for free with no
 * key and allows offline use; its "dark" style matches the dash.
 * https://openfreemap.org
 */
object MapConfig {
    const val STYLE_URL = "https://tiles.openfreemap.org/styles/dark"
    const val TILEJSON_URL = "https://tiles.openfreemap.org/planet"
    /** BRouter's road data, 5°×5° files. https://brouter.de/brouter/segments4/ */
    const val SEGMENTS_URL = "https://brouter.de/brouter/segments4/"
    const val MAX_ZOOM = 14.0
}
