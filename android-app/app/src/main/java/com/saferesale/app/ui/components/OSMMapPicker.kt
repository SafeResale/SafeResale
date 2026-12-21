package com.saferesale.app.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import androidx.compose.material3.CircularProgressIndicator
import com.google.android.gms.location.CurrentLocationRequest
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay

/** A null selection displays a map without sharing a default pickup pin. */
@SuppressLint("MissingPermission")
@Composable
fun OSMMapPicker(
    initialLat: Double?,
    initialLng: Double?,
    onLocationChange: (Double, Double) -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    onLocating: (Boolean) -> Unit = {},
) {
    val ctx = LocalContext.current
    val markerRef = remember { arrayOfNulls<Marker>(1) }
    val select by rememberUpdatedState(onLocationChange)
    val locating by rememberUpdatedState(onLocating)
    var request by remember { mutableStateOf<Int?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    fun startLookup() {
        message = null
        locating(true)
        request = 1
    }

    val permissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) startLookup()
        else message = "Location denied. Tap the map or type an area."
    }

    LaunchedEffect(request) {
        if (request == null) return@LaunchedEffect
        val source = CancellationTokenSource()
        try {
            val options = CurrentLocationRequest.Builder()
                .setMaxUpdateAgeMillis(30_000L)
                .setDurationMillis(6_000L)
                .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                .build()
            val fix = withTimeoutOrNull(6500L) {
                LocationServices.getFusedLocationProviderClient(ctx)
                    .getCurrentLocation(options, source.token).await()
            }
            if (request != null) {
                if (fix == null) {
                    message = "No fix. Turn on location or tap the map."
                } else {
                    select(fix.latitude, fix.longitude)
                    message = if (fix.accuracy > 100f) "Approximate location. Tap to adjust." else null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            message = "Location unavailable. Tap the map or type an area."
        } finally {
            source.cancel()
            request = null
            locating(false)
        }
    }

    fun placePin(map: MapView, geo: GeoPoint) {
        markerRef[0]?.let { map.overlays.remove(it) }
        val icon = try {
            BitmapDrawable(ctx.resources, BitmapFactory.decodeResource(ctx.resources, android.R.drawable.ic_menu_mylocation))
        } catch (_: Exception) {
            null
        }
        val m = Marker(map).apply {
            position = geo
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            icon?.let { this.icon = it }
            title = "Selected location"
        }
        map.overlays.add(m)
        markerRef[0] = m
        map.invalidate()
    }

    Box(modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)),
            factory = { context ->
                val map = MapView(context).apply {
                    Configuration.getInstance().userAgentValue = context.packageName
                    setTileSource(TileSourceFactory.MAPNIK)
                    setMultiTouchControls(true)
                    controller.setZoom(13.0)
                }
                if (initialLat == null || initialLng == null) {
                    map.controller.setZoom(4.0)
                    map.controller.setCenter(GeoPoint(22.5, 79.0))
                }
                if (!readOnly) {
                    val tap = object : Overlay() {
                        override fun onSingleTapConfirmed(e: android.view.MotionEvent?, mapView: MapView?): Boolean {
                            if (e == null || mapView == null) return false
                            val g = try {
                                mapView.projection.fromPixels(e.x.toInt(), e.y.toInt()) as? GeoPoint
                            } catch (_: Exception) {
                                null
                            } ?: return false
                            request = null
                            locating(false)
                            message = null
                            select(g.latitude, g.longitude)
                            return true
                        }
                    }
                    map.overlays.add(tap)
                }
                map
            },
            update = { map ->
                val old = markerRef[0]?.position
                if (initialLat == null || initialLng == null) {
                    markerRef[0]?.let { map.overlays.remove(it); map.invalidate() }
                    markerRef[0] = null
                } else if (old?.latitude != initialLat || old?.longitude != initialLng) {
                    val point = GeoPoint(initialLat, initialLng)
                    placePin(map, point)
                    if (map.zoomLevelDouble < 13.0) map.controller.setZoom(15.0)
                    map.controller.setCenter(point)
                }
            },
            onRelease = { it.onDetach() }
        )
        if (!readOnly) {
            message?.let {
                Surface(Modifier.align(Alignment.BottomCenter), color = MaterialTheme.colorScheme.surface) {
                    Text(it, Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clickable(enabled = request == null) {
                        if (permissions.any { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }) {
                            startLookup()
                        } else permLauncher.launch(permissions)
                    },
                shape = RoundedCornerShape(10.dp),
                tonalElevation = 3.dp,
                shadowElevation = 2.dp,
                color = MaterialTheme.colorScheme.surface,
            ) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (request != null) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.MyLocation, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (request != null) "Locating..." else "My location", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
