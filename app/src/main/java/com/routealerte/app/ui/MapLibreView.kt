package com.routealerte.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
import com.routealerte.app.BuildConfig
import com.routealerte.app.data.Report
import com.routealerte.app.data.ReportType
import com.routealerte.app.geo.LatLon
import com.routealerte.app.nav.Route
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val SRC_ROUTE = "route-src"
private const val SRC_REPORTS = "reports-src"
private const val SRC_ME = "me-src"
const val LAYER_REPORTS = "reports-layer"

@Composable
fun MapLibreView(
    myPos: LatLon?,
    bearing: Float,
    navigating: Boolean,
    route: Route?,
    reports: List<Report>,
    onReportClick: (String) -> Unit,
    onLongPress: (LatLon) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var centeredOnce by remember { mutableStateOf(false) }
    val reportClick by rememberUpdatedState(onReportClick)
    val longPress by rememberUpdatedState(onLongPress)

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            m.uiSettings.isCompassEnabled = true
            m.setStyle(Style.Builder().fromUri(BuildConfig.MAP_STYLE_URL)) { s ->
                setupLayers(context, s)
                style = s
            }
            m.addOnMapClickListener { latLng ->
                val pt = m.projection.toScreenLocation(latLng)
                val id = m.queryRenderedFeatures(pt, LAYER_REPORTS).firstOrNull()?.getStringProperty("id")
                if (id != null) {
                    reportClick(id)
                    true
                } else false
            }
            m.addOnMapLongClickListener { latLng ->
                longPress(LatLon(latLng.latitude, latLng.longitude))
                true
            }
            map = m
        }
    }

    // Tracé de l'itinéraire
    LaunchedEffect(style, route) {
        val s = style ?: return@LaunchedEffect
        val src = s.getSourceAs<GeoJsonSource>(SRC_ROUTE) ?: return@LaunchedEffect
        if (route == null) {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        } else {
            val pts = route.polyline.points.map { Point.fromLngLat(it.lon, it.lat) }
            src.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(pts)))
            if (!navigating && route.polyline.points.size >= 2) {
                val bounds = LatLngBounds.Builder()
                    .includes(route.polyline.points.map { LatLng(it.lat, it.lon) })
                    .build()
                map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 160), 800)
            }
        }
    }

    // Signalements
    LaunchedEffect(style, reports) {
        val s = style ?: return@LaunchedEffect
        val features = reports.map { r ->
            Feature.fromGeometry(Point.fromLngLat(r.position.lon, r.position.lat)).apply {
                addStringProperty("id", r.id)
                addStringProperty("type", r.type.name)
            }
        }
        s.getSourceAs<GeoJsonSource>(SRC_REPORTS)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    // Ma position + suivi caméra
    LaunchedEffect(style, myPos, bearing, navigating) {
        val s = style ?: return@LaunchedEffect
        val m = map ?: return@LaunchedEffect
        val p = myPos ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(SRC_ME)?.setGeoJson(Point.fromLngLat(p.lon, p.lat))
        if (navigating) {
            val cam = CameraPosition.Builder()
                .target(LatLng(p.lat, p.lon))
                .zoom(16.5)
                .bearing(bearing.toDouble())
                .tilt(45.0)
                .build()
            m.animateCamera(CameraUpdateFactory.newCameraPosition(cam), 900)
        } else if (!centeredOnce) {
            centeredOnce = true
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(p.lat, p.lon), 14.0), 800)
        }
    }

    // Retour à une vue à plat à la fin de la navigation
    LaunchedEffect(navigating) {
        if (!navigating) {
            val m = map ?: return@LaunchedEffect
            val p = myPos ?: return@LaunchedEffect
            val cam = CameraPosition.Builder().target(LatLng(p.lat, p.lon)).zoom(14.0).bearing(0.0).tilt(0.0).build()
            m.animateCamera(CameraUpdateFactory.newCameraPosition(cam), 800)
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun setupLayers(context: Context, style: Style) {
    val density = context.resources.displayMetrics.density
    ReportType.entries.forEach { style.addImage(it.name, markerBitmap(it, density)) }

    style.addSource(GeoJsonSource(SRC_ROUTE))
    style.addSource(GeoJsonSource(SRC_REPORTS))
    style.addSource(GeoJsonSource(SRC_ME))

    style.addLayer(
        LineLayer("route-casing", SRC_ROUTE).withProperties(
            PropertyFactory.lineColor(Color.parseColor("#0B4FA8")),
            PropertyFactory.lineWidth(11f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
    )
    style.addLayer(
        LineLayer("route-line", SRC_ROUTE).withProperties(
            PropertyFactory.lineColor(Color.parseColor("#35A3FF")),
            PropertyFactory.lineWidth(7f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
    )
    style.addLayer(
        CircleLayer("me-layer", SRC_ME).withProperties(
            PropertyFactory.circleRadius(9f),
            PropertyFactory.circleColor(Color.parseColor("#1A73E8")),
            PropertyFactory.circleStrokeColor(Color.WHITE),
            PropertyFactory.circleStrokeWidth(3f),
        )
    )
    style.addLayer(
        SymbolLayer(LAYER_REPORTS, SRC_REPORTS).withProperties(
            PropertyFactory.iconImage(Expression.get("type")),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        )
    )
}

/** Pastille ronde colorée avec l'émoji du type de signalement. */
private fun markerBitmap(type: ReportType, density: Float): Bitmap {
    val size = (40 * density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val r = size / 2f
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = type.color.toInt() }
    c.drawCircle(r, r, r - 2 * density, fill)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
    }
    c.drawCircle(r, r, r - 2 * density, stroke)
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size * 0.48f
        textAlign = Paint.Align.CENTER
    }
    c.drawText(type.emoji, r, r - (text.descent() + text.ascent()) / 2, text)
    return bmp
}
