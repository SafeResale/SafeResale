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


@Composable
fun FullScreenDisplayTest(onComplete: (Boolean) -> Unit, onCancel: () -> Unit) {
    ImmersiveCheck()
    val colors = listOf(Color.Red, Color.Green, Color.Blue, Color.White, Color.Black, Color.Gray)
    var index by remember { mutableIntStateOf(-1) }
    BackHandler { if (index < 0) onCancel() else index = -1 }
    if (index in colors.indices) {
        Box(Modifier.fillMaxSize().background(colors[index]).clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null, onClickLabel = "Next color") { index++ })
    } else {
        val start = index < 0
        AlertDialog(onDismissRequest = onCancel,
            title = { Text(if (start) "Check the display" else "How did it look?") },
            text = { Text(if (start) "Inspect each of six solid colors for stuck pixels, lines or uneven areas. Tap to advance, including on black."
                else "Report any dead pixels, lines or uneven patches you noticed.") },
            confirmButton = { Button(onClick = { if (start) index = 0 else onComplete(false) }) {
                Text(if (start) "Start check" else "Looks clear")
            } },
            dismissButton = { TextButton(onClick = { if (start) onCancel() else onComplete(true) }) {
                Text(if (start) "Cancel" else "I saw a defect")
            } }
        )
    }
}
