package com.saferesale.app.ui.screens.diagnose

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saferesale.app.diagnostics.DiagTest
import com.saferesale.app.ui.components.*
import com.saferesale.app.ui.theme.*
import kotlinx.coroutines.*

import android.view.MotionEvent
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

@Composable
internal fun ImmersiveCheck() {
    val view = LocalView.current
    val activity = LocalContext.current as? android.app.Activity ?: return
    DisposableEffect(view) {
        val controller = WindowCompat.getInsetsController(activity.window, view)
        val behavior = controller.systemBarsBehavior
        val bars = WindowInsetsCompat.Type.systemBars()
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(bars)
        val keep = view.keepScreenOn
        view.keepScreenOn = true
        onDispose {
            controller.show(bars)
            controller.systemBarsBehavior = behavior
            view.keepScreenOn = keep
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun FullScreenTouchTest(onComplete: (Int, Boolean) -> Unit, onCancel: () -> Unit) {
    ImmersiveCheck()
    BoxWithConstraints(Modifier.fillMaxSize().background(BrandInk)) {
        val cols = (maxWidth / 50.dp).toInt().coerceIn(6, 16)
        val rows = (maxHeight / 50.dp).toInt().coerceIn(8, 28)
        val total = rows * cols
        val seen = remember(cols, rows) { mutableStateMapOf<Int, Boolean>() }
        val pct = seen.size * 100 / total
        var menu by remember { mutableStateOf(false) }
        BackHandler { menu = true }
        // Only measured positions count. Never fill gaps between different fingers or strokes.
        Canvas(Modifier.fillMaxSize().pointerInteropFilter { event ->
            if (event.actionMasked != MotionEvent.ACTION_CANCEL && !menu) {
                fun mark(x: Float, y: Float) {
                    if (x >= 0 && x < constraints.maxWidth && y >= 0 && y < constraints.maxHeight) {
                        val col = (x * cols / constraints.maxWidth).toInt()
                        val row = (y * rows / constraints.maxHeight).toInt()
                        seen[row * cols + col] = true
                    }
                }
                for (i in 0 until event.pointerCount) {
                    for (h in 0 until event.historySize) mark(event.getHistoricalX(i,h),event.getHistoricalY(i,h))
                    mark(event.getX(i),event.getY(i))
                }
            }
            true
        }) {
            val dx = size.width / cols
            val dy = size.height / rows
            val gap = 2.dp.toPx()
            repeat(total) { i ->
                val origin = Offset(i % cols * dx, i / cols * dy)
                drawRoundRect(if (seen.containsKey(i)) BrandLime else Color(0xFF213437),
                    origin + Offset(gap,gap), Size(dx-gap*2,dy-gap*2), CornerRadius(9.dp.toPx()))
                if (!seen.containsKey(i)) drawCircle(Color.White.copy(.35f), 2.dp.toPx(), origin + Offset(dx/2,dy/2))
            }
        }
        // Non-interactive overlays allow touches through to the entire grid.
        if (seen.isEmpty()) {
            Column(Modifier.align(Alignment.Center).padding(30.dp)
                .background(BrandInk, RoundedCornerShape(22.dp)).padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Touch grid", color = BrandLime, style = MaterialTheme.typography.headlineMedium)
                Text("Swipe across every tile, including the edges. Use Back to reset or finish early.",
                    textAlign = TextAlign.Center, color = Color.White)
            }
        } else Box(Modifier.align(Alignment.TopCenter).padding(top = 30.dp).background(BrandInk.copy(.60f), CircleShape)
            .padding(horizontal = 14.dp, vertical = 6.dp)) {
            Text("$pct%   ·   ${total - seen.size} left   ·   Back for options", color = Color.White)
        }
        if (menu || seen.size == total) AlertDialog(
            onDismissRequest = { menu = false },
            title = { Text(if (pct == 100) "All tiles reached" else "Touch coverage  $pct%") },
            text = { Text("${seen.size} of $total tiles registered a touch. " +
                if (pct == 100) "Every tile responded." else "An untouched tile may just need another swipe.") },
            confirmButton = {
                Button(onClick = { onComplete(pct, pct == 100) }) { Text(if (pct == 100) "Continue" else "Record incomplete") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = onCancel) { Text("Exit") }
                    TextButton(onClick = { seen.clear(); menu = false }) { Text("Reset") }
                    if (pct < 100) TextButton(onClick = { menu = false }) { Text("Resume") }
                }
            }
        )
    }
}
