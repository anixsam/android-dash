package dev.anix.dash.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.anix.dash.offline.MapConfig
import dev.anix.dash.ui.theme.DashColors
import dev.anix.dash.protocol.LatLon
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * A dark MapLibre map showing the rider and the active route.
 *
 * Tiles: OpenFreeMap's "dark" style on OpenStreetMap data. Areas saved in
 * Offline maps load without data; elsewhere it needs internet, and tiles
 * already seen stay cached for a while.
 */
@Composable
fun DashMap(
    position: LatLon?,
    headingDeg: Float?,
    route: List<LatLon>?,
    follow: Boolean,
    interactive: Boolean,
    modifier: Modifier = Modifier,
    recenterKey: Int = 0,
    onLongPress: ((LatLon) -> Unit)? = null,
    /** A place being previewed (search result, shared link, dropped pin). */
    pin: LatLon? = null,
    /** Stops on a shared route or the running one. */
    stops: List<LatLon> = emptyList(),
    /** Where the map is centred, each time it stops moving. */
    onCameraIdle: ((LatLon) -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember { MapView(context).apply { onCreate(null) } }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val longPress by rememberUpdatedState(onLongPress)
    val cameraIdle by rememberUpdatedState(onCameraIdle)

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onPause(); mapView.onStop(); mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            m.uiSettings.apply {
                isScrollGesturesEnabled = interactive
                isZoomGesturesEnabled = interactive
                isRotateGesturesEnabled = interactive
                isTiltGesturesEnabled = false
                isCompassEnabled = interactive
                isLogoEnabled = false
            }
            m.addOnCameraIdleListener {
                m.cameraPosition.target?.let { t -> cameraIdle?.invoke(LatLon(t.latitude, t.longitude)) }
            }
            m.addOnMapLongClickListener { p ->
                longPress?.invoke(LatLon(p.latitude, p.longitude)); longPress != null
            }
            map = m
        }
    }

    // Dark or light map to match the theme; layers are re-added on each style load.
    val styleUrl = if (DashColors.light) MapConfig.STYLE_LIGHT_URL else MapConfig.STYLE_URL
    LaunchedEffect(map, styleUrl) {
        val m = map ?: return@LaunchedEffect
        style = null
        run {
            m.setStyle(Style.Builder().fromUri(styleUrl)) { s ->
                s.addSource(GeoJsonSource(ROUTE))
                s.addSource(GeoJsonSource(ME))
                s.addSource(GeoJsonSource(PIN))
                s.addSource(GeoJsonSource(STOPS))
                s.addLayer(LineLayer("$ROUTE-casing", ROUTE).withProperties(
                    lineColor("#0B2E73"), lineWidth(11f),
                    lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
                ))
                s.addLayer(LineLayer(ROUTE, ROUTE).withProperties(
                    lineColor("#2E7BFF"), lineWidth(7f),
                    lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
                ))
                s.addLayer(CircleLayer(ME, ME).withProperties(
                    circleRadius(9f), circleColor("#2E7BFF"),
                    circleStrokeColor("#FFFFFF"), circleStrokeWidth(3f),
                ))
                s.addLayer(CircleLayer(STOPS, STOPS).withProperties(
                    circleRadius(8f), circleColor("#FFFFFF"),
                    circleStrokeColor("#1F5FE0"), circleStrokeWidth(4f),
                ))
                s.addLayer(CircleLayer(PIN, PIN).withProperties(
                    circleRadius(11f), circleColor("#FFB020"),
                    circleStrokeColor("#1A1200"), circleStrokeWidth(3f),
                ))
                style = s
            }
        }
    }

    // Route line; fit it on screen when a new route arrives and we're not following.
    LaunchedEffect(style, route) {
        val s = style ?: return@LaunchedEffect
        val src = s.getSourceAs<GeoJsonSource>(ROUTE) ?: return@LaunchedEffect
        if (route.isNullOrEmpty()) {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        } else {
            src.setGeoJson(LineString.fromLngLats(route.map { Point.fromLngLat(it.lon, it.lat) }))
            if (!follow && route.size > 1) {
                val bounds = LatLngBounds.Builder().includes(route.map { LatLng(it.lat, it.lon) }).build()
                map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 120), 800)
            }
        }
    }

    LaunchedEffect(style, stops) {
        val s = style ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(STOPS)?.setGeoJson(
            FeatureCollection.fromFeatures(stops.map { org.maplibre.geojson.Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)) })
        )
    }

    // The previewed place: show it and bring it into view.
    LaunchedEffect(style, pin) {
        val s = style ?: return@LaunchedEffect
        val src = s.getSourceAs<GeoJsonSource>(PIN) ?: return@LaunchedEffect
        if (pin == null) {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        } else {
            src.setGeoJson(Point.fromLngLat(pin.lon, pin.lat))
            val here = position
            val update = if (here != null && !follow) {
                CameraUpdateFactory.newLatLngBounds(
                    LatLngBounds.Builder().include(LatLng(here.lat, here.lon)).include(LatLng(pin.lat, pin.lon))
                        .apply { stops.forEach { include(LatLng(it.lat, it.lon)) } }.build(), 160)
            } else CameraUpdateFactory.newLatLngZoom(LatLng(pin.lat, pin.lon), 15.0)
            if (!follow) map?.animateCamera(update, 800)
        }
    }

    // The rider's dot, and the camera when following.
    LaunchedEffect(style, position, follow, recenterKey) {
        val s = style ?: return@LaunchedEffect
        val p = position ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(ME)?.setGeoJson(Point.fromLngLat(p.lon, p.lat))
        if (follow || map?.cameraPosition?.zoom?.let { it < 3 } == true) {
            val camera = CameraPosition.Builder()
                .target(LatLng(p.lat, p.lon))
                .zoom(if (follow) 16.5 else 14.0)
                .bearing(if (follow) (headingDeg ?: 0f).toDouble() else 0.0)
                .tilt(if (follow) 45.0 else 0.0)
                .build()
            map?.animateCamera(CameraUpdateFactory.newCameraPosition(camera), 900)
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private const val ROUTE = "route"
private const val ME = "me"
private const val PIN = "pin"
private const val STOPS = "stops"
