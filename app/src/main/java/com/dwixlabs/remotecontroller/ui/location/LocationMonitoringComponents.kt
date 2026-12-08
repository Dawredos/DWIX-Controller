package com.dwixlabs.remotecontroller.ui.location

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixEmptyState
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixFormatters
import com.dwixlabs.remotecontroller.domain.model.DeviceLocation
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.Locale

private const val OPENFREEMAP_LIGHT_STYLE = "https://tiles.openfreemap.org/styles/liberty"
private const val OPENFREEMAP_DARK_STYLE = "https://tiles.openfreemap.org/styles/dark"
private const val SOURCE_POINT = "dwix-device-point-source"
private const val SOURCE_HISTORY = "dwix-device-history-source"
private const val LAYER_HALO = "dwix-device-halo-layer"
private const val LAYER_MARKER = "dwix-device-marker-layer"
private const val LAYER_HISTORY = "dwix-device-history-layer"

@Composable
fun DeviceLocationTab(
    deviceName: String,
    latestLocation: DeviceLocation?,
    locationHistory: List<DeviceLocation>,
    onRefreshLocation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focusedLocation by remember(latestLocation) { mutableStateOf(latestLocation) }
    val activePoint = focusedLocation ?: latestLocation

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Interactive OpenStreetMap", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "MapLibre + OpenFreeMap vector tiles • 100% Free, No API Key",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(onClick = onRefreshLocation) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                            Text("Refresh")
                        }
                    }

                    MapLibreOsmViewport(
                        deviceName = deviceName,
                        activePoint = activePoint,
                        history = locationHistory,
                    )
                }
            }
        }

        if (activePoint == null) {
            item {
                DwixEmptyState(
                    icon = Icons.Outlined.LocationOn,
                    title = "No Location Data Yet",
                    description = "Tap Refresh to queue a REQUEST_LOCATION command. Coordinates and accuracy circles appear on OpenStreetMap once the Agent reports a fix.",
                    actionLabel = "Request Location Update",
                    onAction = onRefreshLocation,
                )
            }
        } else {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("Selected Fix Telemetry", style = MaterialTheme.typography.titleMedium)
                        LocationMetricRow("Latitude", String.format(Locale.US, "%.6f", activePoint.latitude))
                        LocationMetricRow("Longitude", String.format(Locale.US, "%.6f", activePoint.longitude))
                        LocationMetricRow("Accuracy", String.format(Locale.US, "±%.1f m", activePoint.accuracyMeters))
                        LocationMetricRow("Provider", activePoint.provider)
                        LocationMetricRow("Last Update", DwixFormatters.formatFullDateTime(activePoint.recordedAt))
                    }
                }
            }

            if (locationHistory.isNotEmpty()) {
                item {
                    Text("Location History (${locationHistory.size})", style = MaterialTheme.typography.titleMedium)
                }
                items(locationHistory, key = { it.locationId }) { point ->
                    Card(
                        onClick = { focusedLocation = point },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(
                                    text = String.format(Locale.US, "%.5f, %.5f", point.latitude, point.longitude),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(
                                    text = "${point.provider} • ±${point.accuracyMeters.toInt()}m",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = DwixFormatters.formatTimestamp(point.recordedAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MapLibreOsmViewport(
    deviceName: String,
    activePoint: DeviceLocation?,
    history: List<DeviceLocation>,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val darkTheme = isSystemInDarkTheme()
    val styleUrl = if (darkTheme) OPENFREEMAP_DARK_STYLE else OPENFREEMAP_LIGHT_STYLE

    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(null) }
    }
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }

    DisposableEffect(lifecycleOwner, mapView) {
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
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .height(250.dp)
            .clip(MaterialTheme.shapes.medium),
    ) {
        AndroidView(
            factory = {
                mapView.apply {
                    getMapAsync { map ->
                        mapRef = map
                        map.setStyle(styleUrl) { style ->
                            val pointSource = GeoJsonSource(SOURCE_POINT, buildPointGeoJson(activePoint))
                            val historySource = GeoJsonSource(SOURCE_HISTORY, buildHistoryGeoJson(history))
                            style.addSource(historySource)
                            style.addSource(pointSource)

                            style.addLayer(
                                LineLayer(LAYER_HISTORY, SOURCE_HISTORY).withProperties(
                                    lineColor("#00B89C"),
                                    lineWidth(3.5f),
                                    lineOpacity(0.8f),
                                ),
                            )
                            style.addLayer(
                                CircleLayer(LAYER_HALO, SOURCE_POINT).withProperties(
                                    circleRadius(22f),
                                    circleColor("#0EA5E9"),
                                    circleOpacity(0.22f),
                                ),
                            )
                            style.addLayer(
                                CircleLayer(LAYER_MARKER, SOURCE_POINT).withProperties(
                                    circleRadius(8f),
                                    circleColor("#00B89C"),
                                    circleStrokeWidth(2.5f),
                                    circleStrokeColor("#FFFFFF"),
                                ),
                            )
                        }
                        if (activePoint != null) {
                            map.moveCamera(
                                CameraUpdateFactory.newLatLngZoom(
                                    LatLng(activePoint.latitude, activePoint.longitude),
                                    14.5,
                                ),
                            )
                        }
                    }
                }
            },
            update = {
                val map = mapRef ?: return@AndroidView
                map.getStyle { style ->
                    style.getSourceAs<GeoJsonSource>(SOURCE_POINT)?.setGeoJson(buildPointGeoJson(activePoint))
                    style.getSourceAs<GeoJsonSource>(SOURCE_HISTORY)?.setGeoJson(buildHistoryGeoJson(history))
                }
                if (activePoint != null) {
                    map.animateCamera(
                        CameraUpdateFactory.newLatLngZoom(
                            LatLng(activePoint.latitude, activePoint.longitude),
                            14.5,
                        ),
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private fun buildPointGeoJson(point: DeviceLocation?): String {
    if (point == null) {
        return """{"type":"FeatureCollection","features":[]}"""
    }
    return String.format(
        Locale.US,
        """{"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"Point","coordinates":[%.6f,%.6f]}}]}""",
        point.longitude,
        point.latitude,
    )
}

private fun buildHistoryGeoJson(history: List<DeviceLocation>): String {
    if (history.size < 2) {
        return """{"type":"FeatureCollection","features":[]}"""
    }
    val coords = history.joinToString(",") {
        String.format(Locale.US, "[%.6f,%.6f]", it.longitude, it.latitude)
    }
    return """{"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"LineString","coordinates":[$coords]}}]}"""
}

@Composable
private fun LocationMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelLarge)
    }
}
