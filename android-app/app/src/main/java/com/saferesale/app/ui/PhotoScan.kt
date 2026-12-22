package com.saferesale.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.saferesale.app.ui.theme.BrandInk
import com.saferesale.app.ui.theme.BrandLime

@Composable
internal fun PhotoScan(photo: Any?, stage: String, modifier: Modifier = Modifier) {
    val sweep = rememberInfiniteTransition(label = "Photo scan").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "Scan position"
    )
    Box(modifier.background(BrandInk), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.ImageSearch, null, Modifier.size(78.dp), tint = BrandLime.copy(.45f))
        if (photo != null) AsyncImage(model = photo, contentDescription = null,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(BrandInk.copy(.28f), BrandInk.copy(.12f), BrandInk.copy(.87f))))
            val pad = 18.dp.toPx()
            val bottom = (size.height - 72.dp.toPx()).coerceAtLeast(pad * 2)
            val y = pad + (bottom - pad) * sweep.value
            val span = 20.dp.toPx()
            for (x in listOf(pad, size.width - pad)) {
                for (edge in listOf(pad, bottom)) {
                    val corner = Offset(x, edge)
                    drawLine(Color.White, corner, corner + Offset(if (x == pad) span else -span, 0f), 2.dp.toPx())
                    drawLine(Color.White, corner, corner + Offset(0f, if (edge == pad) span else -span), 2.dp.toPx())
                }
            }
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, BrandLime.copy(.35f), Color.Transparent),
                y - span, y + span))
            drawLine(BrandLime, Offset(pad, y), Offset(size.width - pad, y), 2.dp.toPx(), StrokeCap.Round)
        }
        Text(stage, Modifier.align(Alignment.BottomCenter).padding(12.dp)
            .background(BrandInk, RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleSmall, color = BrandLime)
    }
}
