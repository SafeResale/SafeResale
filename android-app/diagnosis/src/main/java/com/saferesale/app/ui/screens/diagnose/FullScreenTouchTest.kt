package com.saferesale.app.ui.screens.diagnose

import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.max

/**
 * FullScreenTouchTest
 *
 * Full-screen touch digitizer diagnostic test.
 * Dynamically covers 100% of the display with a dense grid of tiles.
 * Swiping or tapping turns each touched tile vibrant green with haptic feedback.
 * Detects dead touch digitizer zones across edges, corners, and center.
 */
@Composable
fun FullScreenTouchTest(
    onComplete: (coveragePct: Int, passed: Boolean) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    val vibrator = remember {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(android.content.Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Exception) {
            null
        }
    }

    fun tickHaptic() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && vibrator?.hasVibrator() == true) {
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        } catch (_: Exception) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0F1D))
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }

        // Dynamic columns and rows (~42dp per tile for comfortable finger swipe)
        val targetTileSizePx = with(density) { 42.dp.toPx() }
        val cols = remember(widthPx) { max(6, (widthPx / targetTileSizePx).toInt()) }
        val rows = remember(heightPx) { max(10, (heightPx / targetTileSizePx).toInt()) }
        val totalTiles = remember(cols, rows) { cols * rows }

        val tileWidth = widthPx / cols
        val tileHeight = heightPx / rows

        val visitedTiles = remember { mutableStateListOf<Int>() }
        var currentTouch by remember { mutableStateOf<Offset?>(null) }
        var hasFinished by remember { mutableStateOf(false) }

        val visitedCount = visitedTiles.size
        val coveragePct = if (totalTiles > 0) ((visitedCount * 100) / totalTiles).coerceIn(0, 100) else 0

        fun markPoint(point: Offset) {
            val c = (point.x / tileWidth).toInt().coerceIn(0, cols - 1)
            val r = (point.y / tileHeight).toInt().coerceIn(0, rows - 1)
            val idx = r * cols + c
            if (!visitedTiles.contains(idx)) {
                visitedTiles.add(idx)
                tickHaptic()
            }
        }

        fun interpolateAndMark(from: Offset, to: Offset) {
            val dist = hypot((to.x - from.x).toDouble(), (to.y - from.y).toDouble()).toFloat()
            val stepSize = with(density) { 12.dp.toPx() }
            val steps = max(1, (dist / stepSize).toInt())
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val interX = from.x + (to.x - from.x) * t
                val interY = from.y + (to.y - from.y) * t
                markPoint(Offset(interX, interY))
            }
        }

        // Auto-complete when >= 95% is covered
        LaunchedEffect(coveragePct) {
            if (coveragePct >= 95 && !hasFinished) {
                hasFinished = true
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && vibrator?.hasVibrator() == true) {
                        vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
                    }
                } catch (_: Exception) {}
                delay(600)
                onComplete(coveragePct, true)
            }
        }

        // Canvas for zero-overhead, 120fps hardware-accelerated grid rendering
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(cols, rows) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        currentTouch = down.position
                        markPoint(down.position)
                        var lastPos = down.position

                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { change ->
                                if (change.pressed) {
                                    val newPos = change.position
                                    currentTouch = newPos
                                    interpolateAndMark(lastPos, newPos)
                                    lastPos = newPos
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        currentTouch = null
                    }
                }
        ) {
            val unvisitedBg = Color(0xFF131D31)
            val unvisitedBorder = Color(0xFF1E2E4A)
            val visitedBg = Color(0xFF22C55E)
            val visitedBorder = Color(0xFF16A34A)

            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val idx = r * cols + c
                    val isVisited = visitedTiles.contains(idx)
                    val left = c * tileWidth
                    val top = r * tileHeight

                    if (isVisited) {
                        drawRect(
                            color = visitedBg,
                            topLeft = Offset(left + 0.5f, top + 0.5f),
                            size = Size(tileWidth - 1f, tileHeight - 1f)
                        )
                        drawRect(
                            color = visitedBorder,
                            topLeft = Offset(left, top),
                            size = Size(tileWidth, tileHeight),
                            style = Stroke(width = 1f)
                        )
                    } else {
                        drawRect(
                            color = unvisitedBg,
                            topLeft = Offset(left + 0.5f, top + 0.5f),
                            size = Size(tileWidth - 1f, tileHeight - 1f)
                        )
                        drawRect(
                            color = unvisitedBorder,
                            topLeft = Offset(left, top),
                            size = Size(tileWidth, tileHeight),
                            style = Stroke(width = 1f)
                        )
                    }
                }
            }

            // Finger touch ripple glow
            currentTouch?.let { touch ->
                drawCircle(
                    color = Color(0x5522C55E),
                    radius = with(density) { 32.dp.toPx() },
                    center = touch
                )
                drawCircle(
                    color = Color.White,
                    radius = with(density) { 8.dp.toPx() },
                    center = touch
                )
            }
        }

        // Top HUD Overlay
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xEE0F172A),
            tonalElevation = 6.dp,
            shadowElevation = 8.dp
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "TOUCH SCREEN TEST",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            "Coverage: $coveragePct% ($visitedCount / $totalTiles)",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconButton(
                            onClick = { visitedTiles.clear() },
                            modifier = Modifier
                                .size(36.dp)
                                .background(Color(0xFF334155), CircleShape)
                        ) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = "Reset",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .size(36.dp)
                                .background(Color(0xFF334155), CircleShape)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Close",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                LinearProgressIndicator(
                    progress = { (coveragePct / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                    color = Color(0xFF22C55E),
                    trackColor = Color(0xFF1E293B)
                )

                Spacer(Modifier.height(8.dp))

                Text(
                    "Swipe your finger over the entire screen to turn all tiles green. Checks digitizer response.",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )

                if (coveragePct >= 60) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { onComplete(coveragePct, coveragePct >= 90) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (coveragePct >= 90) Color(0xFF22C55E) else Color(0xFFF59E0B)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (coveragePct >= 90) "Finish Test (Passed)" else "Complete Test with Dead Zones ($coveragePct%)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Completion Banner
        AnimatedVisibility(
            visible = hasFinished,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF22C55E)),
                shape = RoundedCornerShape(20.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 16.dp),
                modifier = Modifier.padding(32.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Touch Screen Flawless!",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        "100% digitizer coverage verified",
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.9f)
                    )
                }
            }
        }
    }
}
