package com.saferesale.app.ui.screens.diagnose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * FullScreenDisplayTest
 *
 * Full-screen display panel and dead-pixel diagnostic test.
 * Cycles through standard primary color screens (Red, Green, Blue, White, Black).
 * Sellers and buyers visually inspect the entire display panel for dead pixels,
 * backlight bleeding, burn-in, or tint issues.
 */
@Composable
fun FullScreenDisplayTest(
    onComplete: (hasDefects: Boolean) -> Unit,
    onCancel: () -> Unit
) {
    val colors = remember {
        listOf(
            Triple(Color(0xFFFF0000), "Pure Red", "Check for dead/black pixels in red subpixels"),
            Triple(Color(0xFF00FF00), "Pure Green", "Check for dead/stuck pixels in green subpixels"),
            Triple(Color(0xFF0000FF), "Pure Blue", "Check for dead/stuck pixels in blue subpixels"),
            Triple(Color(0xFFFFFFFF), "Pure White", "Inspect for dark spots, backlight bleeding & uniform brightness"),
            Triple(Color(0xFF000000), "Pure Black", "Inspect for stuck/white pixels and OLED/IPS light bleeding")
        )
    }

    var colorIndex by remember { mutableIntStateOf(0) }
    var showDialog by remember { mutableStateOf(false) }

    val current = colors[colorIndex.coerceIn(0, colors.lastIndex)]
    val isLightBg = current.first == Color(0xFFFFFFFF)
    val pillTextColor = if (isLightBg) Color(0xFF0F172A) else Color.White
    val pillBgColor = if (isLightBg) Color(0xDDFFFFFF) else Color(0xCC0F172A)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(current.first)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (colorIndex < colors.lastIndex) {
                    colorIndex++
                } else {
                    showDialog = true
                }
            }
    ) {
        // Subtle floating guidance pill at the bottom
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 36.dp, start = 20.dp, end = 20.dp),
            shape = RoundedCornerShape(24.dp),
            color = pillBgColor,
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "SCREEN COLOR ${colorIndex + 1}/${colors.size}: ${current.second.uppercase()}",
                        color = pillTextColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    )
                    Text(
                        current.third,
                        color = pillTextColor.copy(alpha = 0.8f),
                        fontSize = 11.sp
                    )
                }

                Text(
                    "Tap to Next",
                    color = pillTextColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Close button at top corner
        IconButton(
            onClick = onCancel,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(20.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = pillBgColor
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Cancel",
                    tint = pillTextColor,
                    modifier = Modifier.padding(8.dp)
                )
            }
        }

        // Inspection result dialog
        if (showDialog) {
            AlertDialog(
                onDismissRequest = { showDialog = false },
                title = {
                    Text(
                        "Display Inspection Result",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                },
                text = {
                    Text(
                        "Did you observe any dead pixels, discoloration lines, or display abnormalities during the color cycle test?",
                        fontSize = 14.sp
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showDialog = false
                            onComplete(false) // Flawless (no defects)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E))
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Screen Intact (Passed)")
                    }
                },
                dismissButton = {
                    OutlinedButton(
                        onClick = {
                            showDialog = false
                            onComplete(true) // Defects spotted
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Defects Spotted")
                    }
                }
            )
        }
    }
}
