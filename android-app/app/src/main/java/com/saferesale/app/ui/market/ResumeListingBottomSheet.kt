package com.saferesale.app.ui.market

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.saferesale.app.DIAGNOSTIC_CATEGORIES
import com.saferesale.app.domain.model.MarketListing

/**
 * ResumeListingBottomSheet
 *
 * Allows sellers to resume an ad from where they left off, run diagnostics again,
 * update/retake photos, or resubmit the listing for AI model verification.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResumeListingBottomSheet(
    listing: MarketListing,
    onDismiss: () -> Unit,
    onResumeStep: (step: String) -> Unit, // "diagnose" | "capture" | "score"
    onRemove: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
        ) {
            Text(
                "Resume Listing & Verification",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                listing.title.ifBlank { "Listing ${listing._id.take(8)}" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(20.dp))

            val isDeviceCategory = listing.category.trim().lowercase() in DIAGNOSTIC_CATEGORIES

            // Step 1: Hardware Diagnostics (for electronic / device categories)
            if (isDeviceCategory) {
                val hasDiag = listing.diagnostic_score != null
                ResumeStepItem(
                    icon = Icons.Default.Devices,
                    title = if (hasDiag) "Run Diagnosis Again" else "Run Device Diagnosis",
                    subtitle = if (hasDiag) {
                        "Diagnostic score: ${listing.diagnostic_score}/100. Tap to re-test hardware."
                    } else {
                        "Required for ${listing.category}. Generate pairing token or laptop link."
                    },
                    statusBadge = if (hasDiag) "Tested (${listing.diagnostic_score}/100)" else "Pending",
                    badgeColor = if (hasDiag) Color(0xFF16A34A) else Color(0xFFCA8A04),
                    onClick = {
                        onDismiss()
                        onResumeStep("diagnose")
                    }
                )
                Spacer(Modifier.height(10.dp))
            }

            // Step 2: Photo Angles & Verification
            ResumeStepItem(
                icon = Icons.Default.CameraAlt,
                title = "Photo Verification",
                subtitle = "Take or review the required angles to ensure AI verification passes.",
                statusBadge = "Angles",
                badgeColor = MaterialTheme.colorScheme.primary,
                onClick = {
                    onDismiss()
                    onResumeStep("capture")
                }
            )

            Spacer(Modifier.height(10.dp))

            // Step 3: Recalculate Score & Resubmit
            ResumeStepItem(
                icon = Icons.Default.CheckCircle,
                title = "Resubmit for AI Verification",
                subtitle = "Run vision models, compute multi-layer risk, and update trust score.",
                statusBadge = "Score & Submit",
                badgeColor = MaterialTheme.colorScheme.secondary,
                onClick = {
                    onDismiss()
                    onResumeStep("score")
                }
            )

            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            // Remove option
            TextButton(
                onClick = {
                    onDismiss()
                    onRemove()
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Remove this listing", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ResumeStepItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    statusBadge: String,
    badgeColor: Color,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Row(
            Modifier.padding(14.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                color = badgeColor.copy(alpha = 0.12f),
                shape = CircleShape,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = badgeColor, modifier = Modifier.size(20.dp))
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Surface(
                        color = badgeColor.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            statusBadge,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
