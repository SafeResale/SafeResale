package com.saferesale.app.ui.screens.diagnose

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberMultiplePermissionsState

fun diagnosisRequiredPermissions(): List<String> = buildList {
    add(Manifest.permission.CAMERA)
    add(Manifest.permission.RECORD_AUDIO)
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        add(Manifest.permission.BLUETOOTH_CONNECT)
    }
}

fun hasDiagnosisRights(context: Context): Boolean =
    diagnosisRequiredPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

@OptIn(ExperimentalPermissionsApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DiagnosisRightsScreen(
    onGranted: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val requiredPermissions = remember { diagnosisRequiredPermissions() }
    val permissionState = rememberMultiplePermissionsState(requiredPermissions)

    LaunchedEffect(permissionState.allPermissionsGranted) {
        if (permissionState.allPermissionsGranted) onGranted()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Device access") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Text("\u2190") }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState()).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Top
        ) {
            com.saferesale.app.ui.components.InkPanel {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("DEVICE CHECK", color = com.saferesale.app.ui.theme.BrandLime, style = MaterialTheme.typography.labelMedium)
                    Text("Before you start", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                    Text("Allow access to test the hardware on this device.", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                }
            }
            Spacer(Modifier.height(20.dp))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    requiredPermissions.forEach { perm ->
                        val granted = permissionState.permissions
                            .firstOrNull { it.permission == perm }?.status?.isGranted == true
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(when (perm) {
                                Manifest.permission.CAMERA -> "Camera"
                                Manifest.permission.RECORD_AUDIO -> "Microphone"
                                Manifest.permission.ACCESS_FINE_LOCATION -> "Precise location"
                                Manifest.permission.BLUETOOTH_CONNECT -> "Bluetooth"
                                else -> perm.substringAfterLast(".")
                            }, Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.titleMedium)
                            Icon(
                                if (granted) Icons.Default.Check else Icons.Default.Close,
                                contentDescription = if (granted) "Allowed" else "Not allowed",
                                tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = { permissionState.launchMultiplePermissionRequest() },
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Text("Review permissions")
            }
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onBack) { Text("Cancel") }
        }
    }
}