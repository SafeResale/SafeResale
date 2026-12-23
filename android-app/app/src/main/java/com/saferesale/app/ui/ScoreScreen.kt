package com.saferesale.app.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.saferesale.app.ui.components.*
import com.saferesale.app.ui.theme.*
import kotlin.math.roundToInt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.saferesale.app.DIAGNOSTIC_CATEGORIES
import com.saferesale.app.data.ApiClient
import com.saferesale.app.data.marketplace.MarketplaceRepository
import com.saferesale.app.diagnostics.BenchScore
import com.saferesale.app.diagnostics.CoreVScoreReport
import com.saferesale.app.diagnostics.DeviceInfo
import com.saferesale.app.diagnostics.DiagTest
import com.saferesale.app.diagnostics.DiagnosticsReport
import com.saferesale.app.diagnostics.ModuleScore
import com.saferesale.app.ui.market.ApiState
import com.saferesale.app.ui.market.rememberApi
import kotlinx.coroutines.launch

/**
 * Score screen: runs vision + risk on the server, grades the full CoreV
 * bench (weighted module scores, A+..D band) and shows everything as a
 * testing-app style module grid.
 * Flow: photos (capture) + CoreV inspection already synced →
 * run-vision (defects + condition) → compute-risk (0.4 physical + 0.4
 * diagnostic + 0.2 behavioral → decision + badge) → bench grading →
 * latest-scores display.
 */
@Composable
fun ScoreScreen(token: String?, listingId: String?, category: String = "mobile", onDone: () -> Unit, onRetakePhotos: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    var cover by remember(listingId) { mutableStateOf<String?>(null) }
    var phase by remember { mutableStateOf("Starting…") }
    var vision by remember { mutableStateOf<Map<String, Any>?>(null) }
    var risk by remember { mutableStateOf<Map<String, Any>?>(null) }
    var scores by remember { mutableStateOf<Map<String, Any>?>(null) }
    var bench by remember { mutableStateOf<com.saferesale.app.diagnostics.BenchResult?>(null) }
    var error by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun run() {
        if (token == null || listingId == null) { error = "Sign in and select a listing to continue."; return }
        running = true
        error = ""
        scope.launch {
            try {
                val auth = "Bearer $token"
                phase = "Analyzing photos and condition…"
                vision = ApiClient.service.runVision(listingId, auth)
                phase = "Checking for risks…"
                risk = ApiClient.service.computeRisk(listingId, auth)
                phase = "Preparing your report…"
                scores = ApiClient.service.latestScores(listingId, auth)
                // The hardware bench only applies to device categories; other
                // categories (books, furniture, sports…) are scored on photos,
                // vision and risk alone.
                if (category in DIAGNOSTIC_CATEGORIES) {
                    phase = "Reviewing hardware tests…"
                    val diagMap = scores?.get("diagnostics") as? Map<*, *>
                    val diagScore = (scores?.get("diagnostic_score") as? Number)?.toInt()
                    if (diagMap != null && diagScore != null) {
                        val tests = diagMap["tests"] as? List<*>
                        val diagTests = (tests ?: emptyList<Any>()).mapNotNull { t ->
                            val tm = t as? Map<*, *> ?: return@mapNotNull null
                            @Suppress("UNCHECKED_CAST")
                            DiagTest(
                                id = tm["id"]?.toString() ?: "",
                                status = tm["status"]?.toString() ?: "skipped",
                                value = tm["value"],
                                unit = tm["unit"]?.toString(),
                                simulated = tm["simulated"] as? Boolean ?: false,
                                meta = tm["meta"] as? Map<String, Any?>
                            )
                        }
                        val devMap = diagMap["device"] as? Map<*, *>
                        val report = DiagnosticsReport(
                            device = DeviceInfo(model = devMap?.get("model")?.toString() ?: "Verified Device"),
                            category = category,
                            skipped = diagMap["skipped"] as? Boolean ?: false,
                            tests = diagTests
                        )
                        bench = BenchScore.grade(report)
                    } else {
                        bench = null
                    }
                } else {
                    phase = "Finishing up…"
                    bench = null
                }
                phase = "Done"
            } catch (e: Exception) {
                error = "Failed at ${phase}: ${e.message}"
            } finally {
                running = false
            }
        }
    }

    LaunchedEffect(listingId) { run() }
    LaunchedEffect(listingId, token) {
        if (listingId != null) runCatching {
            val images = MarketplaceRepository.images(token, listingId)
            val key = (images.firstOrNull { it.angle == "front" } ?: images.firstOrNull())?.stored_key
            if (!key.isNullOrBlank()) cover = com.saferesale.app.ui.market.imageUrl(key)
        }
    }

    fun strMap(m: Any?): Map<String, Any?> = ((m as? Map<*, *>)?.entries
        ?.associate { (it.key?.toString() ?: "?") to it.value } ?: emptyMap())

    val listingState = rememberApi(listingId) { MarketplaceRepository.listing(token, listingId.orEmpty()) }
    val submissionUrl = (listingState as? ApiState.Success)?.data?.submission_url
    val clipboard = LocalClipboardManager.current

    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        val scoreHeading = if (category in DIAGNOSTIC_CATEGORIES) "Device score" else "Listing score"
        Steps(2)
        Spacer(Modifier.height(18.dp))
        Text(scoreHeading, style = MaterialTheme.typography.headlineMedium)

        Spacer(Modifier.height(8.dp))
        if (phase != "Done" && error.isEmpty()) {
            PhotoScan(cover, phase, Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(24.dp)))
            Text("Keep this screen open while we check your listing.", Modifier.padding(top = 14.dp),
                style = MaterialTheme.typography.bodyMedium)
        }
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Verification Issue",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { run() },
                        enabled = !running,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retry Verification")
                    }
                }
            }
        }

        if (phase != "Done") {
            if (!running) TextButton(onClick = onDone) { Text("Back to home") }
            return@Column
        }
        if (strMap(risk?.get("decision"))["bank_required"] == true) {
            Text("Seller setup needed", style = MaterialTheme.typography.titleLarge)
            Text("Your listing passed the checks and was saved as a draft. Open Profile → Bank Account & Payouts to save a test bank account, then resume this draft in My Ads.")
            Button(onClick = onDone) { Text("Keep draft and return home") }
            return@Column
        }
        val images = strMap(scores?.get("images"))
        val condition = strMap(scores?.get("condition") ?: vision?.get("condition"))
        val decision = strMap(scores?.get("decision") ?: risk?.get("decision"))
        val hardStops = ((decision["hard_stops"] as? List<*>) ?: emptyList<Any>())

        val trust = (strMap(scores?.get("trust"))["score"] as? Number)?.toInt() ?: (risk?.get("adjusted_score") as? Number)?.let { (100 - it.toDouble()).roundToInt().coerceIn(0, 100) }
        val statusText = when (decision["status"]) {
            "approved" -> "Listing approved"
            "blocked" -> "Listing blocked"
            "review" -> "In review"
            else -> "Decision pending"
        }
        val photoCount = (images["count"] as? Number)?.toInt() ?: 0
        val conditionName = condition["label"] ?: condition["class"] ?: "Pending"
        ScorePanel(trust, if (trust == null) "Verification" else "Trust score", statusText,
            "$photoCount photos · $conditionName condition")
        if (decision.isNotEmpty()) {
            val status = decision["status"] as? String ?: "review"
            val color = when (status) {
                "approved" -> MaterialTheme.colorScheme.onSurface
                "blocked" -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.tertiary
            }
            val reviewReasons = (decision["review_reasons"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
            val actionableTips = (decision["actionable_tips"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()
            val hasMismatch = reviewReasons.any { it.contains("Device mismatch", ignoreCase = true) } || decision["reason_code"] == "REVIEW_DEVICE_MISMATCH"

            if (status != "approved" || hardStops.isNotEmpty() || reviewReasons.isNotEmpty()) Card(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                colors = CardDefaults.cardColors(containerColor = if (status == "approved") MaterialTheme.colorScheme.primaryContainer else color.copy(alpha = 0.12f)),
                border = BorderStroke(1.5.dp, color.copy(alpha = 0.5f))
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = when (status) {
                                "approved" -> Icons.Default.CheckCircle
                                "blocked" -> Icons.Default.Cancel
                                else -> Icons.Default.Warning
                            },
                            contentDescription = null,
                            tint = color,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when (status) {
                                "approved" -> "Listing approved"
                                "blocked" -> "Listing blocked"
                                else -> "In review"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = color
                        )
                    }

                    val hasDuplicateImages = decision["reason_code"] == "REVIEW_SIMILAR_ANGLES" || hardStops.any {
                        val m = it as? Map<*, *>
                        m?.get("code") == "HARD_DUPLICATE_IMAGES" || it.toString().contains("HARD_DUPLICATE_IMAGES")
                    }

                    if (hardStops.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        hardStops.forEach { item ->
                            val map = item as? Map<*, *>
                            val code = map?.get("code")?.toString() ?: ""
                            val rawMsg = map?.get("message")?.toString() ?: item.toString()
                            val cleanTitle = when (code) {
                                "HARD_DUPLICATE_IMAGES" -> "Duplicate Photos Detected"
                                "HARD_CRITICAL_DEFECT" -> "Critical Defect Detected"
                                "HARD_INVALID_PRICE" -> "Invalid Price"
                                "HARD_INVALID_YEAR" -> "Invalid Model Year"
                                else -> rawMsg
                            }
                            val cleanDesc = when (code) {
                                "HARD_DUPLICATE_IMAGES" -> "The exact same image was uploaded for multiple required angles. SafeResale requires unique photos for each angle (front, back, sides) to verify item condition."
                                "HARD_CRITICAL_DEFECT" -> "Severe liquid ingress or structural defect detected."
                                "HARD_INVALID_PRICE" -> "Please provide a valid selling price greater than 0."
                                else -> rawMsg
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(cleanTitle, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(cleanDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        }
                    }

                    if (hasDuplicateImages && onRetakePhotos != null) {
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = onRetakePhotos,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Retake photos", fontWeight = FontWeight.Bold)
                        }
                    }

                    // Prominent Device Hardware Mismatch Warning Banner
                    if (hasMismatch) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                        ) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Device Hardware Mismatch", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                                }
                                Spacer(Modifier.height(6.dp))
                                val mismatchMsg = reviewReasons.firstOrNull { it.contains("Device mismatch", ignoreCase = true) }
                                    ?: "The physical hardware tested does not match the device specified in the listing."
                                Text(mismatchMsg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    // Reasons why the listing is under review
                    if (reviewReasons.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text("What we found", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        reviewReasons.forEach { reason ->
                            Row(Modifier.padding(vertical = 3.dp)) {
                                Text("• ", fontWeight = FontWeight.Bold, color = color)
                                Text(reason, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    } else if (status != "approved" && decision["reason_code"] != null) {
                        Spacer(Modifier.height(6.dp))
                        Text("Reason: ${decision["reason_code"].toString().replace('_', ' ').lowercase()}", style = MaterialTheme.typography.bodySmall)
                    }

                    // Actionable steps for seller to get listing approved
                    if (status != "approved" && actionableTips.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text("Next steps", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        actionableTips.forEachIndexed { idx, tip ->
                            Row(Modifier.padding(vertical = 2.dp)) {
                                Text("${idx + 1}. ", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text(tip, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }

        // Aggregate bench score
        bench?.let { b ->
            Spacer(Modifier.height(12.dp))
            val diagScore = (scores?.get("diagnostic_score") as? Number)?.toInt()
            val report = strMap(scores?.get("diagnostics"))
            if (report["report_version"] == "2.0" && diagScore != null) {
                val metrics = strMap(report["metrics"])
                fun count(key: String) = (metrics[key] as? Number)?.toInt() ?: 0
                ScorePanel(diagScore, "Hardware", "Diagnostic score",
                    "${count("passed")} passed  ·  ${count("failed")} failed  ·  ${count("skipped") + count("permission_required") + count("unsupported")} unconfirmed")
                Spacer(Modifier.height(12.dp))
                val tests = (report["tests"] as? List<*>).orEmpty().map { strMap(it) }
                tests.filter { it["id"] != "sys_functional" }.forEach { test ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        val id = test["id"].toString()
                        Text(com.saferesale.app.ui.screens.diagnose.diagnosticLabel(id),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        com.saferesale.app.ui.screens.diagnose.ResultLabel(test["status"]?.toString() ?: "skipped")
                    }
                }
                return@let
            }
            ScorePanel(b.total, "Hardware", b.band,
                "Diagnostics ${diagScore ?: "…"} / 100 · ${b.modules.count { it.counted }} of ${b.modules.size} modules tested")
            Spacer(Modifier.height(12.dp))
            Text("Hardware modules", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            b.modules.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { m -> ModuleTile(m, Modifier.weight(1f)) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        if (bench == null && category in DIAGNOSTIC_CATEGORIES) {
            Card(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Device Health", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Device has not been tested. Hardware and internal components have not been independently verified.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        val visual = vision?.get("visual_analysis") as? Map<*, *>
        if (visual?.get("status") == "skipped") {
            Text("Automatic product identification unavailable", Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        val assessment = scores?.get("assessment") as? Map<*, *>
        var showAssessment by remember(listingId) { mutableStateOf(false) }
        if (assessment != null) {
            val identity = assessment["product_identity"] as? Map<*, *>
            val overall = assessment["overall_assessment"]?.toString()
            val unverified = assessment["unverified_claims"] as? List<*>
            val discrepancies = assessment["discrepancies"] as? List<*>

            Card(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Product assessment", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { showAssessment = !showAssessment }) {
                            Text(if (showAssessment) "Show less" else "Read more")
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (identity != null) {
                        Text(
                            listOfNotNull(identity["brand"], identity["model"])
                                .filterNot { it.toString().equals("unknown", true) }
                                .joinToString(" ").ifBlank { "Model unconfirmed" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (!overall.isNullOrBlank() && showAssessment) {
                        Spacer(Modifier.height(4.dp))
                        Text(overall, style = MaterialTheme.typography.bodySmall)
                    }
                    if (!discrepancies.isNullOrEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        discrepancies.forEach { disc ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(disc.toString(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (!unverified.isNullOrEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(if (showAssessment) "Unverified: ${unverified.joinToString(", ")}" else "Some claims still need an in-person check.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        risk?.let { result ->
            Card(Modifier.fillMaxWidth().padding(top = 12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Risk breakdown", style = MaterialTheme.typography.titleMedium)
                    Text("Lower risk means a higher trust score.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf("physical", "diagnostic", "behavioral").forEach { key ->
                        if (key != "diagnostic" || category in DIAGNOSTIC_CATEGORIES) {
                            val value = strMap(result["${key}_risk"])["score"] as? Number
                            if (value != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(when (key) {
                                        "physical" -> "Condition"
                                        "diagnostic" -> "Diagnostics"
                                        else -> "Activity"
                                    }, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                                    Box(Modifier.weight(1f).height(7.dp).clip(RoundedCornerShape(50))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)) {
                                        Box(Modifier.fillMaxHeight().fillMaxWidth((value.toFloat()/100).coerceIn(0f,1f))
                                            .background(MaterialTheme.colorScheme.primary))
                                    }
                                    Text(value.toString(), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    Text("Base ${result["raw_score"]}    ·    Adjusted ${result["adjusted_score"]}", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        if (submissionUrl != null) {
            Card(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Share with a technician", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Send this link for an in-person inspection. The final report can update your trust score.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { clipboard.setText(AnnotatedString(submissionUrl)) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy link")
                        }
                        Button(
                            onClick = {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, submissionUrl)
                                }
                                ctx.startActivity(Intent.createChooser(send, "Share with a technician"))
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share")
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text("Back to home") }
    }
}

@Composable
fun ModuleTile(m: ModuleScore, modifier: Modifier = Modifier) {
    val color = when {
        !m.counted -> MaterialTheme.colorScheme.outline
        m.score >= 80 -> MaterialTheme.colorScheme.primary
        m.score >= 50 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.error
    }
    Card(modifier, colors = CardDefaults.cardColors(
        containerColor = if (m.counted) MaterialTheme.colorScheme.surfaceVariant
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(containerColor = color) { Text(if (!m.counted) "N/A" else "${m.score}") }
                Spacer(Modifier.width(8.dp))
                Text(m.label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            }
            Spacer(Modifier.height(6.dp))
            if (m.counted) {
                LinearProgressIndicator(progress = { m.score / 100f }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
            }
            Text(m.detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
