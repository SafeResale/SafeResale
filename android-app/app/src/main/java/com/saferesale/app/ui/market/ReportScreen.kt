package com.saferesale.app.ui.market

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.saferesale.app.data.marketplace.MarketplaceRepository
import com.saferesale.app.ui.theme.TerritoryAccent
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(
    token: String?,
    listingId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val reasons = listOf(
        "Misleading listing",
        "Fake or counterfeit product",
        "Damaged beyond description",
        "Listing rule violation",
        "Suspicious seller",
        "Other",
    )
    var reason by remember { mutableStateOf<String?>(null) }
    var description by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Report listing") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
        )
    }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding).imePadding()
                .verticalScroll(rememberScrollState()).padding(20.dp),
        ) {
            if (done) {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Spacer(Modifier.height(32.dp))
                    Text("Report submitted", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "Thank you. Our moderation team will review this listing shortly.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(onClick = onBack) { Text("Back to listing") }
                }
            } else {
                com.saferesale.app.ui.components.InkPanel {
                    Column(Modifier.padding(18.dp)) {
                        Text("What went wrong?", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        Text("Choose the closest reason. You can add details below.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Spacer(Modifier.height(12.dp))
                reasons.forEach { r ->
                    val selected = reason == r
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable(enabled = !busy) { reason = r; error = null },
                        shape = RoundedCornerShape(18.dp),
                        color = if (selected) com.saferesale.app.ui.theme.BrandLime else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (selected) com.saferesale.app.ui.theme.BrandLime else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.13f),
                        ),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                r,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (selected) TerritoryAccent else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = TerritoryAccent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Details (optional)") },
                    minLines = 3,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        if (reason == null) {
                            error = "Please choose a reason"
                            return@Button
                        }
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                MarketplaceRepository.report(token, listingId, reason!!, description)
                                done = true
                            } catch (e: Exception) {
                                error = e.message ?: "Could not submit report"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy && reason != null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (busy) "Submitting…" else "Submit report")
                }
            }
        }
    }
}