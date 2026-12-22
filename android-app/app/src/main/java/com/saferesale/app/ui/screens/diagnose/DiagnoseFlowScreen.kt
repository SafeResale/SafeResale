package com.saferesale.app.ui.screens.diagnose

import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saferesale.app.data.ApiClient
import com.saferesale.app.data.CreateDiagnosisSessionReq
import com.saferesale.app.data.TokenStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * DiagnoseFlowScreen
 *
 * Implements the SafeResale Device check flow on the listing device:
 * 1. Asks confirmation: "Are you selling this device?" (or laptop)
 *    - Cancel: stops without creating diagnosis session or running tests.
 *    - Continue: creates session and generates secure pairing token.
 * 2. If category is Laptop:
 *    - Provides a direct Web Diagnostic Link (https://moonbase.qzz.io/laptopdiagnosis/?token=...)
 *    - Provides Copy Link and Share Link buttons so the seller can open it on their laptop.
 *    - Automatically polls and syncs verified results when tests are submitted from the browser.
 * 3. If category is Mobile / other:
 *    - Displays token prominently with instructions to connect via Diagnosis app.
 * 4. Polls backend for verified transitions:
 *    awaiting_confirmation -> token_generated -> paired -> in_progress -> results_received -> verification_completed.
 * 5. Does NOT mark complete until backend confirms results receipt and verification.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnoseFlowScreen(
    token: String,
    listingId: String,
    category: String,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    onDone: () -> Unit,
    onDiagnoseThisDevice: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val isLaptop = remember(category) {
        val cat = category.trim().lowercase()
        cat in listOf("laptop", "computer", "pc", "macbook", "notebook", "desktop")
    }

    var stage by rememberSaveable(listingId) { mutableStateOf("confirm") } // confirm | creating | token | done | error
    var pairingToken by rememberSaveable(listingId) { mutableStateOf<String?>(null) }
    var sessionId by rememberSaveable(listingId) { mutableStateOf<String?>(null) }
    var expiresAt by rememberSaveable(listingId) { mutableStateOf<Double?>(null) }
    var statusText by rememberSaveable(listingId) { mutableStateOf("Awaiting confirmation") }
    var errorMessage by rememberSaveable(listingId) { mutableStateOf<String?>(null) }
    var diagnosisState by rememberSaveable(listingId) { mutableStateOf("awaiting_confirmation") }
    var diagnosticScore by rememberSaveable(listingId) { mutableStateOf<Int?>(null) }
    var copiedToast by remember { mutableStateOf(false) }
    var copiedLinkToast by remember { mutableStateOf(false) }

    val webDiagnosisUrl = remember(pairingToken) {
        if (pairingToken != null) {
            "https://moonbase.qzz.io/laptopdiagnosis/?token=$pairingToken"
        } else {
            "https://moonbase.qzz.io/laptopdiagnosis/"
        }
    }

    // Check if separate Diagnosis app package is installed
    val isDiagnosisAppInstalled = remember {
        try {
            context.packageManager.getPackageInfo("com.saferesale.diagnosis", 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    // Handles creating or regenerating a diagnosis session when stage is "creating"
    LaunchedEffect(stage) {
        if (stage != "creating") return@LaunchedEffect
        try {
            val authToken = token.ifBlank { TokenStore.access(context) ?: "" }
            val res = withContext(Dispatchers.IO) {
                if (sessionId != null) {
                    ApiClient.service.regenerateDiagnosisToken(sessionId!!, "Bearer $authToken")
                } else {
                    ApiClient.service.createDiagnosisSession(
                        CreateDiagnosisSessionReq(listing_id = listingId, category = category, force_new = true),
                        "Bearer $authToken",
                    )
                }
            }
            val sess = res["session"] as? Map<*, *>
            val sid = sess?.get("_id")?.toString() ?: sessionId
            var rawTok = res["token"]?.toString()

            // If token is null/blank, immediately regenerate to guarantee seller gets an active token
            if (rawTok.isNullOrBlank() && sid != null) {
                try {
                    val regenRes = withContext(Dispatchers.IO) {
                        ApiClient.service.regenerateDiagnosisToken(sid, "Bearer $authToken")
                    }
                    rawTok = regenRes["token"]?.toString()
                    expiresAt = (regenRes["expires_at"] as? Number)?.toDouble()
                    diagnosisState = "token_generated"
                } catch (_: Exception) {}
            } else {
                expiresAt = (res["expires_at"] as? Number)?.toDouble()
                diagnosisState = sess?.get("state")?.toString() ?: "token_generated"
            }

            sessionId = sid
            pairingToken = rawTok
            statusText = if (isLaptop) {
                "Waiting for laptop to open diagnostic link..."
            } else {
                "Waiting for the device to connect…"
            }
            errorMessage = null
            stage = "token"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = e.localizedMessage ?: e.message ?: "Failed to generate pairing link"
            stage = "error"
        }
    }

    // Polling loop: continuously observes real backend-confirmed state while in "token" stage
    LaunchedEffect(sessionId, stage) {
        val sid = sessionId ?: return@LaunchedEffect
        if (stage != "token") return@LaunchedEffect
        val authToken = token.ifBlank { TokenStore.access(context) ?: "" }
        while (true) {
            try {
                val res = withContext(Dispatchers.IO) {
                    ApiClient.service.diagnosisSession(sid, pairingToken, "Bearer $authToken")
                }
                val s = res["session"] as? Map<*, *>
                val st = s?.get("state")?.toString() ?: diagnosisState
                diagnosisState = st

                statusText = when (st) {
                    "token_generated" -> if (isLaptop) {
                        "Waiting for laptop to open diagnostic link..."
                    } else {
                        "Waiting for the device to connect…"
                    }
                    "paired" -> if (isLaptop) {
                        "Laptop connected! Running hardware tests in browser..."
                    } else {
                        "Pairing successful. Connected to device. Starting tests..."
                    }
                    "in_progress" -> if (isLaptop) {
                        "Hardware tests in progress on laptop..."
                    } else {
                        "Diagnosis in progress on paired device..."
                    }
                    "results_received" -> if (isLaptop) {
                        "Laptop test results received! Verifying..."
                    } else {
                        "Results received. Verifying..."
                    }
                    "verification_completed" -> "Verification completed."
                    "failed" -> "Diagnosis failed."
                    "expired" -> "Pairing token expired. Regenerate to retry."
                    else -> st
                }

                if (st == "results_received") {
                    try {
                        val verRes = withContext(Dispatchers.IO) {
                            ApiClient.service.verifyDiagnosisSession(sid, "Bearer $authToken")
                        }
                        diagnosisState = "verification_completed"
                        statusText = "Verification completed."
                        val sDoc = verRes["session"] as? Map<*, *>
                        val resDoc = sDoc?.get("results") as? Map<*, *>
                        diagnosticScore = (resDoc?.get("score") as? Number)?.toInt()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        statusText = "Waiting for verification. Retrying…"
                        delay(2500)
                        continue
                    }
                    stage = "done"
                    break
                }

                if (st == "verification_completed") {
                    diagnosticScore = ((s?.get("results") as? Map<*, *>)?.get("score") as? Number)?.toInt()
                    stage = "done"
                    break
                }

                if (st == "failed" || st == "expired") {
                    stage = "error"
                    errorMessage = statusText
                    break
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Transient polling issue (e.g. timeout or temporary network fluctuation) — log and retry
                android.util.Log.w("DiagnoseFlow", "Transient polling issue: ${e.message}")
            }
            delay(2500)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isLaptop) "Laptop check" else "Device check") },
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
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            when (stage) {
                "confirm" -> {
                    com.saferesale.app.ui.components.InkPanel {
                        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.Devices, null, Modifier.size(48.dp), tint = com.saferesale.app.ui.theme.BrandLime)
                            Text(if (isLaptop) "Test your laptop" else "Test your device",
                                style = MaterialTheme.typography.headlineSmall, color = androidx.compose.ui.graphics.Color.White)
                            Text(if (isLaptop) "Open a link on your laptop to check the display, keyboard, trackpad, camera, audio and battery."
                                else "Run hardware tests and include the results in your listing.",
                                style = MaterialTheme.typography.bodyMedium, color = androidx.compose.ui.graphics.Color.White)
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        OutlinedButton(
                            onClick = onBack,
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = {
                                errorMessage = null
                                stage = "creating"
                            },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text(if (isLaptop) "Get link" else "Continue")
                        }
                    }
                    TextButton(onClick = onSkip) { Text("Continue without tests") }
                }
                "creating" -> {
                    CircularProgressIndicator(modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(16.dp))
                    Text(if (isLaptop) "Generating diagnostic link..." else "Generating pairing token...", fontSize = 16.sp)
                }
                "token" -> {
                    if (isLaptop) {
                        // Laptop Diagnosis Web Link Flow
                        Text(
                            "Open this diagnostic link on the laptop you are selling:",
                            textAlign = TextAlign.Center,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(16.dp))

                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(
                                Modifier.padding(20.dp).fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    "LAPTOP DIAGNOSIS LINK",
                                    fontSize = 11.sp,
                                    letterSpacing = 1.2.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    webDiagnosisUrl,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = FontFamily.Monospace,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(Modifier.height(16.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(webDiagnosisUrl))
                                            copiedLinkToast = true
                                        },
                                        modifier = Modifier.weight(1f).height(42.dp)
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (copiedLinkToast) "Copied!" else "Copy Link", fontSize = 13.sp)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_SUBJECT, "SafeResale Laptop Diagnosis Link")
                                                putExtra(
                                                    Intent.EXTRA_TEXT,
                                                    "Open this link on the laptop being sold to run hardware diagnostics:\n$webDiagnosisUrl"
                                                )
                                            }
                                            context.startActivity(Intent.createChooser(shareIntent, "Share diagnostic link to laptop"))
                                        },
                                        modifier = Modifier.weight(1f).height(42.dp)
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Share Link", fontSize = 13.sp)
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // Compact Token Card
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        "PAIRING TOKEN",
                                        fontSize = 10.sp,
                                        letterSpacing = 1.sp,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        pairingToken ?: "...",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        pairingToken?.let {
                                            clipboard.setText(AnnotatedString(it))
                                            copiedToast = true
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (copiedToast) "Copied!" else "Copy", fontSize = 12.sp)
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        // Instructions Card
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text("HOW IT WORKS:", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.height(6.dp))
                                Text("1. Open the link on the laptop (Chrome, Edge, Safari).", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("2. The laptop pairs automatically with this listing.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("3. Run the hardware tests (Display, Keyboard, Mic, etc.).", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("4. Click 'Sync Diagnostic Score' — results sync here instantly!", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                    } else {
                        if (onDiagnoseThisDevice != null && pairingToken != null) {
                            Button(onClick = { onDiagnoseThisDevice(pairingToken!!) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                                Text("Test this phone", style = MaterialTheme.typography.titleMedium)
                            }
                            Spacer(Modifier.height(20.dp))
                            Text("Using another phone?", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(8.dp))
                        }
                        Text(
                            "On the phone you’re selling, open Profile and choose Test this device.",
                            textAlign = TextAlign.Center,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(20.dp))
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(
                                Modifier.padding(24.dp).fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    "PAIRING TOKEN",
                                    fontSize = 11.sp,
                                    letterSpacing = 1.5.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    pairingToken ?: "...",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    textAlign = TextAlign.Center,
                                    letterSpacing = 0.sp
                                )
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = {
                                            pairingToken?.let {
                                                clipboard.setText(AnnotatedString(it))
                                                copiedToast = true
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (copiedToast) "Copied!" else "Copy Token", fontSize = 13.sp)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    TextButton(
                                        onClick = {
                                            errorMessage = null
                                            stage = "creating"
                                        }
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = "New Token", modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("New Token", fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    // Status pill
                    Surface(
                        color = when (diagnosisState) {
                            "paired" -> MaterialTheme.colorScheme.secondaryContainer
                            "in_progress" -> MaterialTheme.colorScheme.tertiaryContainer
                            else -> MaterialTheme.colorScheme.surface
                        },
                        shape = RoundedCornerShape(20.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(statusText, fontSize = 13.sp, textAlign = TextAlign.Center)
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    expiresAt?.let {
                        val mins = ((it - System.currentTimeMillis() / 1000.0) / 60).toInt().coerceAtLeast(0)
                        Text(
                            "Expires in ~$mins min",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (diagnosisState in listOf("paired", "in_progress") || pairingToken.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = {
                                errorMessage = null
                                stage = "creating"
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Reset & Generate Fresh Token", fontSize = 12.sp)
                        }
                    }

                    Spacer(Modifier.height(24.dp))
                    if (!isLaptop && isDiagnosisAppInstalled) {
                        Button(
                            onClick = {
                                try {
                                    val launchIntent = context.packageManager.getLaunchIntentForPackage("com.saferesale.diagnosis")
                                    // Keep this paired check in the listing task, even if the
                                    // standalone app has an unfinished local check elsewhere.
                                    requireNotNull(launchIntent)
                                    launchIntent.flags = 0
                                    launchIntent.putExtra("pairing_token", pairingToken)
                                    context.startActivity(launchIntent)
                                } catch (_: Exception) {
                                    errorMessage = "Couldn’t open Diagnosis. Try testing this phone here."
                                    stage = "error"
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("Open Diagnosis App")
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    TextButton(onClick = onSkip) {
                        Text("Continue without tests")
                    }
                }
                "done" -> {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        if (isLaptop) "Laptop check Complete" else "Diagnosis Complete",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (isLaptop) {
                            "Hardware test results verified from laptop and linked to your listing."
                        } else {
                            "Hardware test results verified and linked to your listing."
                        },
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp
                    )
                    diagnosticScore?.let {
                        Spacer(Modifier.height(12.dp))
                        com.saferesale.app.ui.components.ScorePanel(it, "Diagnostics", "Hardware tested", "Results linked to this listing")
                    }
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = onDone, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Text("Continue to score")
                    }
                }
                "error" -> {
                    Text(
                        "Diagnosis Issue",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(errorMessage ?: "Unknown error", textAlign = TextAlign.Center, fontSize = 14.sp)
                    Spacer(Modifier.height(24.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (sessionId != null) {
                            Button(onClick = {
                                errorMessage = null
                                stage = "creating"
                            }) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (sessionId != null) "Regenerate Token" else "Retry")
                            }
                        }
                        OutlinedButton(onClick = onSkip) { Text("Skip") }
                    }
                }
            }
        }
    }
}
