package com.saferesale.app.ui.market

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.saferesale.app.ui.components.OSMMapPicker
import com.saferesale.app.ui.theme.BrandInk
import com.saferesale.app.ui.theme.BrandLime

data class NearbyArea(val latitude: Double, val longitude: Double, val radiusKm: Int)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NearbyButton(area: MutableState<NearbyArea?>) {
    var open by remember { mutableStateOf(false) }
    val current = area.value
    Surface(onClick = { open = true }, shape = RoundedCornerShape(16.dp),
        color = if (current == null) BrandInk else BrandLime,
        contentColor = if (current == null) BrandLime else BrandInk) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.NearMe, null, Modifier.size(18.dp))
            Text(current?.let { "${it.radiusKm} km" } ?: "Nearby", style = MaterialTheme.typography.labelLarge)
        }
    }
    if (!open) return
    var point by remember { mutableStateOf(current?.let { it.latitude to it.longitude }) }
    var radius by remember { mutableIntStateOf(current?.radiusKm ?: 25) }
    var locating by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = { open = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Nearby listings", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                if (current != null) TextButton(onClick = { area.value = null; open = false }) { Text("Clear") }
            }
            Text("Tap the map or use your location to choose a search area.")
            OSMMapPicker(point?.first, point?.second, { lat, lng -> point = lat to lng },
                modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp, max = 250.dp),
                onLocating = { locating = it })
            Text("Search radius (km)", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(5, 10, 25, 50, 100).forEach { km ->
                    FilterChip(selected = km == radius, onClick = { radius = km },
                        label = { Text("$km", style = MaterialTheme.typography.labelLarge) })
                }
            }
            Button(onClick = {
                point?.let { area.value = NearbyArea(it.first, it.second, radius) }
                open = false
            }, enabled = !locating && point != null, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                Text(if (locating) "Finding your location…" else "Show listings within $radius km")
            }
        }
    }
}

internal fun Modifier.shimmer() = composed {
    val progress = rememberInfiniteTransition(label = "Loading").animateFloat(
        initialValue = -0.6f, targetValue = 1.6f,
        animationSpec = infiniteRepeatable(tween(1350, easing = LinearEasing)),
        label = "Highlight"
    )
    drawWithContent {
        drawContent()
        val x = size.width * progress.value
        drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(.68f), Color.Transparent),
            Offset(x - size.width * .42f, 0f), Offset(x + size.width * .42f, size.height * .24f)))
    }
}
