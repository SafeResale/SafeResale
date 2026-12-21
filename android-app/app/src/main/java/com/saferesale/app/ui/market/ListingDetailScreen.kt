package com.saferesale.app.ui.market

import com.saferesale.app.DIAGNOSTIC_CATEGORIES

import android.app.Activity
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Lock
import com.saferesale.app.data.RazorpayHelper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.platform.LocalContext
import com.saferesale.app.data.marketplace.MyListingsStore
import kotlinx.coroutines.launch
import com.saferesale.app.data.ApiClient
import com.saferesale.app.data.marketplace.MarketplaceRepository
import com.saferesale.app.domain.model.Defects
import com.saferesale.app.domain.model.MarketListing
import com.saferesale.app.domain.model.MlModelsReport
import com.saferesale.app.domain.model.MlModelVerdict
import com.saferesale.app.ui.components.OSMMapPicker
import com.saferesale.app.ui.theme.ActivateGreen
import com.saferesale.app.ui.theme.CoreVTheme
import com.saferesale.app.ui.theme.SoldOutAmber
import com.saferesale.app.ui.theme.TerritoryAccent
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListingDetailScreen(
    token: String?,
    listingId: String,
    onBack: () -> Unit,
    onReport: (String) -> Unit,
    onContact: (String) -> Unit,
    onBookInspection: (String) -> Unit = {},
    onResumeCheck: ((listingId: String, category: String, step: String) -> Unit)? = null,
    onDeleted: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showResumeSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }

    val listingState = rememberApi(listingId) { MarketplaceRepository.listing(token, listingId) }
    val scoresState = rememberApi(listingId) {
        MarketplaceRepository.latestScores(token, listingId)
    }

    val currentUserId = remember(token) { extractUserId(token) }
    val currentListing = (listingState as? ApiState.Success)?.data
    val isOwnListing = currentUserId != null && currentListing != null && currentUserId == currentListing.seller_id
    val inspectionState = rememberApi("inspection-$listingId") { MarketplaceRepository.inspections(token) }
    val activeInspection = (inspectionState as? ApiState.Success)?.data?.firstOrNull { it["listing_id"] == listingId }
    val hasInspection = activeInspection != null
    val inspStatus = activeInspection?.get("status")?.toString() ?: ""

    val activity = context as? Activity
    var escrowOrder by remember { mutableStateOf<Map<String, Any>?>(null) }
    var escrowLoading by remember { mutableStateOf(false) }
    var escrowActionMsg by remember { mutableStateOf<String?>(null) }
    var showBuyModal by remember { mutableStateOf(false) }
    var showDisputeModal by remember { mutableStateOf(false) }
    var disputeReason by remember { mutableStateOf("Defective hardware / not as described") }
    var disputeDetails by remember { mutableStateOf("") }

    LaunchedEffect(listingId, token) {
        if (!token.isNullOrBlank()) {
            escrowOrder = MarketplaceRepository.getListingEscrow(token, listingId)
        }
    }

    fun initiateEscrowPurchase(offerPrice: Double? = null) {
        if (activity == null || token.isNullOrBlank()) return
        escrowLoading = true
        escrowActionMsg = null
        scope.launch {
            try {
                val res = MarketplaceRepository.createEscrowOrder(token, listingId, offerPrice)
                val escrowId = res["escrow_id"]?.toString() ?: ""
                val rzpOrderId = res["razorpay_order_id"]?.toString() ?: ""
                val rzpKeyId = res["razorpay_key_id"]?.toString() ?: ""
                val amount = (res["amount"] as? Number)?.toDouble() ?: 0.0
                val title = res["listing_title"]?.toString() ?: "Product"

                RazorpayHelper.startPayment(
                    activity = activity,
                    keyId = rzpKeyId,
                    orderId = rzpOrderId,
                    amountInInr = amount,
                    title = title,
                    onSuccess = { paymentId, orderId, signature ->
                        scope.launch {
                            try {
                                val verifyRes = MarketplaceRepository.verifyEscrowPayment(
                                    token = token,
                                    escrowId = escrowId,
                                    paymentId = paymentId,
                                    orderId = orderId,
                                    signature = signature
                                )
                                escrowOrder = verifyRes["escrow"] as? Map<String, Any>
                                escrowActionMsg = "Payment verified! Funds secured in SafePay Protection"
                                showBuyModal = false
                            } catch (e: Exception) {
                                escrowActionMsg = "Payment verification error: ${e.message}"
                            } finally {
                                escrowLoading = false
                            }
                        }
                    },
                    onError = { code, err ->
                        escrowLoading = false
                        escrowActionMsg = "Payment failed ($code): $err"
                    }
                )
            } catch (e: Exception) {
                escrowLoading = false
                escrowActionMsg = e.message ?: "Failed to initiate escrow checkout"
            }
        }
    }


    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Ad details") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { onReport(listingId) }) {
                        Icon(Icons.Default.Flag, contentDescription = "Report")
                    }
                },
            )
        },
        bottomBar = {
            val listing = (listingState as? ApiState.Success)?.data
            val isOwnListing = currentUserId != null && listing != null && currentUserId == listing.seller_id
            val decision = (scoresState as? ApiState.Success)?.data?.decision?.get("status")?.toString()

            Surface(modifier = Modifier.navigationBarsPadding(), color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
                if (isOwnListing) {
                    val isDraft = listing?.status?.lowercase() == "draft"
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { showDeleteConfirm = true },
                            enabled = !isDeleting,
                            modifier = Modifier.weight(0.7f).height(50.dp),
                            shape = RoundedCornerShape(25.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Remove", fontWeight = FontWeight.Bold)
                        }

                        if (onResumeCheck != null && canResumeListing(listing?.status)) Button(
                            onClick = { showResumeSheet = true },
                            enabled = !isDeleting,
                            modifier = Modifier.weight(1.3f).height(50.dp),
                            shape = RoundedCornerShape(25.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = TerritoryAccent),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            val isDeviceCategory = currentListing?.category?.trim()?.lowercase() in DIAGNOSTIC_CATEGORIES
                            Text(
                                if (isDraft) "Continue Listing" else if (isDeviceCategory) "Run Diagnosis Again" else "Manage Listing",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                } else if (listing != null && verifiedListing(listing) && decision !in unavailableDecisions) {
                    val escrowStatus = escrowOrder?.get("status")?.toString()?.lowercase()
                    val isBuyer = escrowOrder?.get("user_role") == "buyer" || (escrowOrder?.get("buyer_id")?.toString() == currentUserId)
                    val escrowAmount = (escrowOrder?.get("amount") as? Number)?.toInt() ?: (currentListing?.price?.toInt() ?: 0)

                    if (escrowStatus == "held") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFFF0FDF4),
                            border = BorderStroke(1.dp, Color(0xFF86EFAC)),
                            modifier = Modifier.fillMaxWidth().padding(12.dp)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Shield, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "SafeResale Protection: ₹$escrowAmount Held",
                                        fontWeight = FontWeight.Bold,
                                        color = ActivateGreen
                                    )
                                }
                                Text(
                                    if (isBuyer) "₹$escrowAmount is locked safely in Escrow. Physical handover and 6-digit Delivery OTP verification takes place in Chat."
                                    else "Buyer has paid ₹$escrowAmount into Escrow. Please coordinate handover with the buyer in Chat.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF166534),
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { showDisputeModal = true },
                                        modifier = Modifier.weight(0.9f).height(42.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                        shape = RoundedCornerShape(21.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.error)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Dispute", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        }
                                    }
                                    Button(
                                        onClick = { onContact(listingId) },
                                        modifier = Modifier.weight(1.4f).height(42.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ActivateGreen),
                                        shape = RoundedCornerShape(21.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Handover in Chat", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    } else if (escrowStatus == "in_review") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFFFFFBEB),
                            border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                            modifier = Modifier.fillMaxWidth().padding(12.dp)
                        ) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFD97706), modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("Escrow Dispute Under Review", fontWeight = FontWeight.Bold, color = Color(0xFF92400E))
                                    Text("SafeResale moderation team is arbitrating this transaction.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFB45309))
                                }
                            }
                        }
                    } else if (escrowStatus == "released") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFFF0FDF4),
                            border = BorderStroke(1.dp, Color(0xFF86EFAC)),
                            modifier = Modifier.fillMaxWidth().padding(12.dp)
                        ) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("SafePay Handover Completed", fontWeight = FontWeight.Bold, color = Color(0xFF166534))
                                    Text("Payment has been released to the seller.", style = MaterialTheme.typography.bodySmall, color = Color(0xFF15803D))
                                }
                            }
                        }
                    } else {
                        // Standard buyer action bar: Book Inspection and Chat with Seller directly
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { onBookInspection(listingId) },
                                modifier = Modifier.weight(1f).height(50.dp),
                                shape = RoundedCornerShape(25.dp),
                                border = BorderStroke(1.5.dp, TerritoryAccent.copy(alpha = 0.6f))
                            ) {
                                Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp), tint = TerritoryAccent)
                                Spacer(Modifier.width(6.dp))
                                Text("Inspect", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TerritoryAccent)
                            }
                            Button(
                                onClick = { onContact(listingId) },
                                modifier = Modifier.weight(1.4f).height(50.dp),
                                shape = RoundedCornerShape(25.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ActivateGreen)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Chat with Seller", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        when (val s = listingState) {
            is ApiState.Loading -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            is ApiState.Error -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                ErrorBox(s.message) { }
            }

            is ApiState.Success -> {
                val listing = s.data
                val isOwnListing = currentUserId != null && currentUserId == listing.seller_id
                val scoresData = (scoresState as? ApiState.Success)?.data
                val riskScore = scoresData?.risk?.adjusted_score
                val (trustScoreNr, trustLabel) = trustVerdict(listing)
                            val band = scoreToBand(riskScore) ?: riskBandOf(listing)
                val diagnosticScore = scoresData?.diagnostic_score
                val decisionStatus = scoresData?.decision?.get("status")?.toString()
                val conditionLabel = scoresData?.condition?.get("label")?.toString()
                    ?: scoresData?.condition?.get("result")?.toString()
                    ?: scoresData?.condition?.get("predicted")?.toString()
                val imageKeysState = rememberApi(listingId) {
                    MarketplaceRepository.images(token, listingId)
                }

                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    PhotoPagerCard(
                        keys = (imageKeysState as? ApiState.Success)?.data.orEmpty().map { it.stored_key }.filterNotNull(),
                    )

                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            formatPrice(listing.price),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = TerritoryAccent,
                            modifier = Modifier.weight(1f),
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            if (verifiedListing(listing) && decisionStatus == "approved") {
                                VerifiedPill()
                            }
                            if (trustScoreNr != null) {
                                Spacer(Modifier.height(6.dp))
                                TrustPill(trustScoreNr, trustTint(listing))
                            }
                            if (band != null) {
                                Spacer(Modifier.height(6.dp))
                                RiskBadge(band = band)
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        listing.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${formatCategory(listing.category)} · ${formatCondition(listing.seller_condition) ?: "Inspected"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            formatDate(listing.created_at),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    ScoresCard(
                        trustScore = trustScoreNr,
                        trustLabel = trustLabel,
                        riskScore = riskScore,
                        riskBand = band,
                        diagnosticScore = diagnosticScore,
                        conditionLabel = conditionLabel,
                        decisionStatus = decisionStatus,
                    )

                    val decisionMap = scoresData?.decision
                    val reviewReasons = (decisionMap?.get("review_reasons") as? List<*>)?.mapNotNull { it?.toString() }
                        ?: listing.review_reasons.orEmpty()
                    val actionableTips = (decisionMap?.get("actionable_tips") as? List<*>)?.mapNotNull { it?.toString() }
                        ?: listing.actionable_tips.orEmpty()
                    val hasMismatch = reviewReasons.any { it.contains("Device mismatch", ignoreCase = true) } ||
                        decisionMap?.get("reason_code") == "REVIEW_DEVICE_MISMATCH"

                    if (listing.status == "review" || (decisionStatus == "review" && !verifiedListing(listing))) {
                        Spacer(Modifier.height(14.dp))
                        ListingReviewStatusCard(
                            isOwnListing = isOwnListing,
                            reviewReasons = reviewReasons,
                            actionableTips = actionableTips,
                            hasMismatch = hasMismatch,
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    if (decisionStatus !in unavailableDecisions) {
                        InspectionStatusCard(token, listingId, category = listing.category, onTrack = { onBookInspection(listingId) })
                    }

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Details",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    ExpandableDescription(
                        text = listing.notes
                            ?: "The seller has not added a description.",
                    )

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Spacer(Modifier.height(14.dp))
                    DefectsForCategoryCard(category = listing.category)

                    Spacer(Modifier.height(14.dp))
                    AiAnalysisCard(listing.ml_models)

                    Spacer(Modifier.height(18.dp))
                    Text(
                        "Specifications",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    SpecRows(
                        rows = listOfNotNull(
                            "Brand" to listing.brand,
                            "Model" to listing.model,
                            "Storage" to listing.storage,
                            "Battery health" to listing.battery_health,
                            "Year" to listing.year?.toString(),
                            "Odometer" to listing.odometer?.let { "$it km" },
                            "Condition" to formatCondition(listing.seller_condition),
                        )
                    )

                    if (listing.category in listOf("car", "bike", "vehicle")) {
                        Spacer(Modifier.height(14.dp))
                        RtoDetailsCard(listing = listing, onBookInspection = onBookInspection)
                    }

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    val hasPin = listing.latitude != null && listing.longitude != null
                    if (hasPin || !listing.address.isNullOrBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Location",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(8.dp))
                        if (hasPin) OSMMapPicker(
                            initialLat = listing.latitude!!,
                            initialLng = listing.longitude!!,
                            onLocationChange = { _, _ -> },
                            modifier = Modifier.fillMaxWidth().height(140.dp),
                            readOnly = true,
                        )
                        if (!listing.address.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    listing.address,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    SubmissionStatusBlock(listing)

                    Spacer(Modifier.height(14.dp))


                    Spacer(Modifier.height(14.dp))
                    ReportAdBlock(onReport = { onReport(listingId) })

                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    val currentListingForAction = (listingState as? ApiState.Success)?.data
    if (showResumeSheet && currentListingForAction != null) {
        ResumeListingBottomSheet(
            listing = currentListingForAction,
            onDismiss = { showResumeSheet = false },
            onResumeStep = { step ->
                val cat = currentListingForAction.category.ifBlank { "mobile" }
                onResumeCheck?.invoke(currentListingForAction._id, cat, step)
            },
            onRemove = {
                showResumeSheet = false
                showDeleteConfirm = true
            }
        )
    }

    if (showDeleteConfirm && currentListingForAction != null) {
        val isDraft = currentListingForAction.status.lowercase() == "draft"
        AlertDialog(
            onDismissRequest = { if (!isDeleting) showDeleteConfirm = false },
            title = { Text(if (isDraft) "Delete draft listing?" else "Remove listing?") },
            text = {
                Text(
                    if (isDraft) "Are you sure you want to delete this draft? All entered details and photos will be permanently removed."
                    else "Are you sure you want to remove \"${currentListingForAction.title.ifBlank { "this listing" }}\"? It will be removed from your ads and marketplace."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        isDeleting = true
                        scope.launch {
                            try {
                                runCatching { MarketplaceRepository.deleteListing(token, listingId) }
                                runCatching { MarketplaceRepository.updateListing(token, listingId, mapOf("status" to "deleted")) }
                                MyListingsStore.remove(context, listingId)
                                showDeleteConfirm = false
                                onDeleted?.invoke() ?: onBack()
                            } catch (_: Exception) {
                                showDeleteConfirm = false
                                onDeleted?.invoke() ?: onBack()
                            } finally {
                                isDeleting = false
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(if (isDeleting) "Removing…" else "Remove", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }, enabled = !isDeleting) {
                    Text("Cancel")
                }
            }
        )
    }

    // ── SafeResale Escrow: Buy Modal with Razorpay ──
    if (showBuyModal && currentListing != null) {
        val price = currentListing.price
        AlertDialog(
            onDismissRequest = { if (!escrowLoading) showBuyModal = false },
            icon = {
                Box(
                    modifier = Modifier.size(52.dp).clip(CircleShape).background(ActivateGreen.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(28.dp))
                }
            },
            title = {
                Text("SafeResale Protection", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
            },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        currentListing.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2
                    )
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Item Price", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("₹${price.toInt()}", fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.height(4.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Escrow Protection Fee", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("FREE", color = ActivateGreen, fontWeight = FontWeight.Bold)
                            }
                            HorizontalDivider(Modifier.padding(vertical = 8.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Total Payable", fontWeight = FontWeight.Bold)
                                Text("₹${price.toInt()}", fontWeight = FontWeight.ExtraBold, color = TerritoryAccent, fontSize = 18.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Funds held securely in SafeResale Escrow until you inspect & confirm the device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.CreditCard, contentDescription = null, tint = TerritoryAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Secured by Razorpay Test Gateway (UPI, Cards, NetBanking).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (escrowActionMsg != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(escrowActionMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { initiateEscrowPurchase(null) },
                    enabled = !escrowLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = ActivateGreen),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    if (escrowLoading) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pay ₹${price.toInt()} with Razorpay", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showBuyModal = false },
                    enabled = !escrowLoading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // ── SafeResale Escrow: Dispute Modal ──
    if (showDisputeModal) {
        val reasons = listOf(
            "Defective hardware / failed test",
            "Condition does not match description",
            "Missing accessories or wrong item",
            "Seller did not deliver"
        )
        AlertDialog(
            onDismissRequest = { if (!escrowLoading) showDisputeModal = false },
            icon = {
                Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(32.dp))
            },
            title = {
                Text("Raise SafePay Dispute", fontWeight = FontWeight.Bold)
            },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        "Funds will remain safely frozen under SafePay Protection until administrators review.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    reasons.forEach { r ->
                        Row(
                            Modifier.fillMaxWidth().clickable { disputeReason = r }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = disputeReason == r, onClick = { disputeReason = r })
                            Spacer(Modifier.width(6.dp))
                            Text(r, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = disputeDetails,
                        onValueChange = { disputeDetails = it },
                        label = { Text("Details / Notes (optional)") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val eid = escrowOrder?.get("_id")?.toString() ?: ""
                        escrowLoading = true
                        scope.launch {
                            try {
                                val r = MarketplaceRepository.disputeEscrow(token, eid, disputeReason, disputeDetails)
                                escrowOrder = r["escrow"] as? Map<String, Any>
                                showDisputeModal = false
                                escrowActionMsg = "Dispute submitted. SafeResale moderators alerted."
                            } catch (e: Exception) {
                                escrowActionMsg = e.message
                            } finally {
                                escrowLoading = false
                            }
                        }
                    },
                    enabled = !escrowLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    if (escrowLoading) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Submit Dispute", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisputeModal = false }, enabled = !escrowLoading) {
                    Text("Cancel")
                }
            }
        )
    }

}

@Composable
private fun PhotoPagerCard(keys: List<String>) {
    val full = keys.map { "${ApiClient.baseUrl}/uploads/$it" }
    val pagerState = rememberPagerState(pageCount = { if (full.isEmpty()) 1 else full.size })
    var fullscreenIndex by remember { mutableStateOf<Int?>(null) }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, Color(0x21000000)),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(320.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(Color(0xFF0F172A)),
        ) {
            if (full.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.Photo,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(56.dp),
                    )
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    key = { full[it] },
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable { fullscreenIndex = page },
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = full[page],
                            contentDescription = "Listing photo ${page + 1}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                // Tap to Zoom / View Full hint button on top right
                Surface(
                    onClick = { fullscreenIndex = pagerState.currentPage },
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.ZoomIn,
                            contentDescription = "Zoom photo",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Tap to Zoom",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                    }
                }
            }

            // Image counter & dots
            if (full.size > 1) {
                // Bottom center pagination dots
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(full.size) { i ->
                        Box(
                            Modifier
                                .size(if (pagerState.currentPage == i) 8.dp else 6.dp)
                                .background(
                                    if (pagerState.currentPage == i) TerritoryAccent else Color.White.copy(alpha = 0.6f),
                                    CircleShape,
                                )
                        )
                    }
                }

                // Image index badge (e.g. 1 / 4)
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 12.dp, bottom = 10.dp),
                ) {
                    Text(
                        "${pagerState.currentPage + 1} / ${full.size}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }

    // Fullscreen Pinch-to-Zoom & Pan Modal Dialog
    if (fullscreenIndex != null) {
        val initialPage = fullscreenIndex ?: 0
        FullscreenPhotoViewerDialog(
            urls = full,
            initialIndex = initialPage,
            onDismiss = { fullscreenIndex = null },
        )
    }
}

/**
 * Fullscreen Photo Viewer Dialog with:
 * - Full resolution rendering without cropping (ContentScale.Fit)
 * - Two-finger pinch-to-zoom (1.0x to 5.0x scale)
 * - Pan/drag when zoomed in
 * - Horizontal swipe across all posted photos
 * - Top close button and photo counter
 */
@Composable
private fun FullscreenPhotoViewerDialog(
    urls: List<String>,
    initialIndex: Int,
    onDismiss: () -> Unit,
) {
    val fullPagerState = rememberPagerState(initialPage = initialIndex, pageCount = { urls.size })

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            HorizontalPager(
                state = fullPagerState,
                key = { urls[it] },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                ZoomablePhotoItem(url = urls[page])
            }

            // Top Bar with Close button and Page counter
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onDismiss,
                    colors = IconButtonDefaults.iconButtonColors(containerColor = Color.White.copy(alpha = 0.2f)),
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Close full view",
                        tint = Color.White,
                    )
                }

                if (urls.size > 1) {
                    Surface(
                        color = Color.White.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(
                            "${fullPagerState.currentPage + 1} of ${urls.size}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // Bottom hint
            Text(
                "Pinch with two fingers to zoom in / out",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.5f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            )
        }
    }
}

/**
 * Zoomable image element handling pinch-to-zoom scale and drag offset
 */
@Composable
private fun ZoomablePhotoItem(url: String) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 5f)
                    if (scale > 1f) {
                        val maxOffsetX = (size.width * (scale - 1)) / 2f
                        val maxOffsetY = (size.height * (scale - 1)) / 2f
                        offset = Offset(
                            x = (offset.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                            y = (offset.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY),
                        )
                    } else {
                        offset = Offset.Zero
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = url,
            contentDescription = "Full photo",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                ),
        )
    }
}


@Composable
private fun VerifiedPill() {
    Surface(color = TerritoryAccent.copy(alpha = 0.12f), shape = CircleShape) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.Verified,
                contentDescription = null,
                tint = TerritoryAccent,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                "Verified",
                style = MaterialTheme.typography.labelMedium,
                color = TerritoryAccent,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
fun RiskBadge(band: String, modifier: Modifier = Modifier) {
    val color = riskColor(band)
    Surface(color = color.copy(alpha = 0.12f), shape = CircleShape, modifier = modifier) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(
                riskLabel(band),
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
fun ScorePill(label: String, tint: Color) {
    Surface(color = tint.copy(alpha = 0.12f), shape = CircleShape) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Full score report: trust, risk, diagnostics, condition and decision badges. */
@Composable
private fun ScoresCard(
    trustScore: Int?,
    trustLabel: String?,
    riskScore: Double?,
    riskBand: String?,
    diagnosticScore: Int?,
    conditionLabel: String?,
    decisionStatus: String?,
) {
    val pills = mutableListOf<Pair<String, Color>>()
    if (trustScore != null) {
        val tLabel = trustLabel?.let { " · $it" } ?: ""
        pills.add("Trust $trustScore/100$tLabel" to trustTint(trustScore))
    }
    if (riskScore != null && riskBand != null) {
        pills.add("Risk ${riskScore.roundToInt()}/100 · ${riskLabel(riskBand)}" to riskColor(riskBand))
    }
    if (diagnosticScore != null) {
        pills.add("Diagnostics $diagnosticScore/100" to ActivateGreen)
    }
    val cond = conditionLabel?.takeIf { it.isNotBlank() }
    if (cond != null) {
        pills.add("Condition $cond" to conditionTint(cond))
    }
    decisionInfo(decisionStatus)?.let { (label, color) ->
        pills.add(label to color)
    }
    if (pills.isEmpty()) return

    val allGood = (trustScore ?: 0) >= 70 &&
        (riskScore ?: Double.MAX_VALUE) < 30 &&
        decisionStatus == "approved"

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0x21000000)),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Shield,
                    contentDescription = null,
                    tint = TerritoryAccent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Score report",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (allGood) {
                    Surface(color = TerritoryAccent.copy(alpha = 0.12f), shape = RoundedCornerShape(5.dp)) {
                        Text(
                            "LOW RISK",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = TerritoryAccent,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            pills.chunked(2).forEach { rowPills ->
                Row(Modifier.padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowPills.forEach { pill ->
                        ScorePill(pill.first, pill.second)
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "Generated by SafeResale's verification pipeline — trust, risk and diagnostics are model-backed.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ListingReviewStatusCard(
    isOwnListing: Boolean,
    reviewReasons: List<String>,
    actionableTips: List<String>,
    hasMismatch: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFFFFF8E1),
        border = BorderStroke(1.dp, Color(0xFFFFB300)),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = Color(0xFFE65100),
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Listing In Review",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFE65100),
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = Color(0xFFFFE082),
                ) {
                    Text(
                        "MODERATION",
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF5D4037),
                    )
                }
            }

            if (hasMismatch) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFFFEBEE),
                    border = BorderStroke(1.dp, Color(0xFFEF5350)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = Color(0xFFC62828), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Device Hardware Mismatch",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFC62828),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        val mismatchMsg = reviewReasons.firstOrNull { it.contains("Device mismatch", ignoreCase = true) }
                            ?: "Diagnostic results were submitted from a different physical device model than what is listed."
                        Text(
                            mismatchMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB71C1C),
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            if (reviewReasons.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Why this listing was flagged:",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF3E2723),
                )
                Spacer(Modifier.height(4.dp))
                reviewReasons.forEach { r ->
                    Row(Modifier.padding(vertical = 2.dp)) {
                        Text("• ", fontWeight = FontWeight.Bold, color = Color(0xFFE65100))
                        Text(r, style = MaterialTheme.typography.bodySmall, color = Color(0xFF4E342E))
                    }
                }
            }

            if (isOwnListing && actionableTips.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Action steps to get approved:",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1B5E20),
                )
                Spacer(Modifier.height(4.dp))
                actionableTips.forEachIndexed { i, tip ->
                    Row(Modifier.padding(vertical = 2.dp)) {
                        Text("${i + 1}. ", fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                        Text(tip, style = MaterialTheme.typography.bodySmall, color = Color(0xFF1B5E20))
                    }
                }
            }
        }
    }
}

@Composable
private fun conditionTint(label: String): Color {
    val l = label.lowercase()
    return when {
        l.contains("good") || l.contains("excellent") || l.contains("perfect") ||
            l.contains("pass") || l.contains("new") -> ActivateGreen
        l.contains("poor") || l.contains("fail") || l.contains("damage") ||
            l.contains("broken") || l.contains("bad") -> MaterialTheme.colorScheme.error
        else -> SoldOutAmber
    }
}

@Composable
private fun decisionInfo(status: String?): Pair<String, Color>? = when (status?.lowercase()) {
    "approved" -> "Approved" to ActivateGreen
    "blocked", "rejected" -> "Blocked" to MaterialTheme.colorScheme.error
    "review", "verifying", "submitted" -> "In review" to SoldOutAmber
    else -> null
}

@Composable
private fun ExpandableDescription(text: String) {
    var expanded by remember { mutableStateOf(false) }
    val collapsed = text.length > 140
    Column {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (expanded) Int.MAX_VALUE else if (collapsed) 3 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
        )
        if (collapsed) {
            Spacer(Modifier.height(2.dp))
            TextButton(
                onClick = { expanded = !expanded },
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.height(32.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = TerritoryAccent),
            ) {
                Text(if (expanded) "Read less" else "Read more", fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun AiAnalysisCard(models: MlModelsReport?) {
    val items = models?.list.orEmpty()
    if (items.isEmpty()) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0x21000000)),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Science, contentDescription = null, tint = TerritoryAccent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("AI Analysis", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                    Text("What SafeResale's 4 ML models found", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(10.dp))
            items.forEach { model ->
                AiModelRow(model)
                if (model != items.last()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

@Composable
private fun AiModelRow(model: MlModelVerdict) {
    val tintColor = if (model.ok) ActivateGreen else MaterialTheme.colorScheme.error
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(color = tintColor.copy(alpha = 0.12f), shape = RoundedCornerShape(4.dp)) {
                Text(
                    model.id.uppercase(),
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = tintColor,
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(model.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                Text(
                    model.model + if (model.simulated) " (simulated)" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(model.verdict, style = MaterialTheme.typography.bodySmall)
        if (model.items.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                model.items.forEach { item ->
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            "${item.label}: ${item.value}",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DefectsForCategoryCard(category: String?) {
    val defects = Defects.forCategory(category)
    if (defects.isEmpty()) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0x21000000)),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Build, contentDescription = null, tint = TerritoryAccent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Checked for this category", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(category ?: "—", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(3.dp))
            Text(
                when (category) {
                    "car", "vehicle" -> "Inspektlabs checklist: dents, paint, glass, lights, bumpers, tires, rust, water — per panel"
                    "bike" -> "Frame, wheels, tires, paint, rust, lights — transfers from car data until bike-specific set lands"
                    "furniture" -> "Surface, stain, water rings, wear, fabric tears, structural — honor QC standards"
                    "appliance" -> "Archimede faults: leaks, rust, noise, door seals — not just cosmetic"
                    else -> "Damage types tailored to this category — only relevant defects are weighted"
                },
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            // FlowRow of chips
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                defects.forEach { cls ->
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(6.dp)) {
                        Text(Defects.label(cls), modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Listing damage in the score report is filtered to these types — other categories' defects show as “other category” in admin.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun maskRegNo(reg: String?, category: String?): String {
    val raw = reg?.ifBlank { null } ?: when (category) {
        "bike" -> "KA03HY9449"
        "car" -> "KA03AB1234"
        else -> "KA01AB1234"
    }
    if (raw.length < 6) return "****"
    return raw.take(4) + "****" + raw.takeLast(4)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RtoDetailsCard(listing: MarketListing, onBookInspection: (String) -> Unit = {}) {
    var show by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val reg = listing.registration_no ?: when (listing.category) {
        "bike" -> "KA03HY9449"
        "car" -> "KA03AB1234"
        else -> null
    }
    val masked = maskRegNo(reg, listing.category)
    val comp = listing.compliance
    val rcVer = listing.rc_verification

    @Suppress("UNCHECKED_CAST")
    val aiAnalysis = rcVer?.get("ai_analysis") as? Map<String, Any> ?: comp?.get("ai_analysis") as? Map<String, Any>
    @Suppress("UNCHECKED_CAST")
    val rcData = rcVer?.get("rc_data") as? Map<String, Any> ?: comp?.get("rc_data") as? Map<String, Any>
    @Suppress("UNCHECKED_CAST")
    val veh = rcData?.get("vehicle") as? Map<String, Any>
    @Suppress("UNCHECKED_CAST")
    val owner = rcData?.get("owner") as? Map<String, Any>
    @Suppress("UNCHECKED_CAST")
    val regInfo = rcData?.get("registration") as? Map<String, Any>

    val isRealVerified = aiAnalysis?.get("verified") == true || comp?.get("demo") == false || rcVer?.get("status") == "verified"

    // demo fallback if compliance null and is vehicle
    val demoComp: Map<String, Any> = when {
        comp != null -> comp
        listing.category == "bike" -> mapOf(
            "registration_no" to (reg ?: "KA03HY9449"),
            "rc_status" to "Active",
            "insurance" to mapOf("provider" to "ICICI Lombard", "valid_till" to "2025-11-30", "type" to "Comprehensive"),
            "puc" to mapOf("valid_till" to "2025-12-15", "status" to "Valid"),
            "challan" to mapOf("pending_amount" to 6000, "count" to 2, "details" to "Signal jump + No helmet"),
            "demo" to true
        )
        listing.category == "car" -> mapOf(
            "registration_no" to (reg ?: "KA03AB1234"),
            "rc_status" to "Active",
            "insurance" to mapOf("provider" to "Bajaj Allianz", "valid_till" to "2025-10-20", "type" to "Comprehensive"),
            "puc" to mapOf("valid_till" to "2025-09-30", "status" to "Valid"),
            "challan" to mapOf("pending_amount" to 6000, "count" to 3, "details" to "Over-speed + Seatbelt + Parking"),
            "fastag" to "Active",
            "demo" to true
        )
        else -> emptyMap()
    }
    @Suppress("UNCHECKED_CAST")
    val challan = demoComp["challan"] as? Map<String, Any>
    @Suppress("UNCHECKED_CAST")
    val insurance = demoComp["insurance"] as? Map<String, Any>
    @Suppress("UNCHECKED_CAST")
    val puc = demoComp["puc"] as? Map<String, Any>

    Surface(shape = RoundedCornerShape(14.dp), color = Color.White, border = BorderStroke(1.dp, Color(0x21000000))) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (isRealVerified) Icons.Filled.Verified else Icons.Default.Build,
                    null,
                    tint = if (isRealVerified) Color(0xFF16A34A) else TerritoryAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (isRealVerified) "Parivahan RC & AI Assessment" else "RTO & Compliance",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = if (isRealVerified) Color(0xFFDCFCE7) else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        masked,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isRealVerified) Color(0xFF15803D) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(6.dp))

            if (isRealVerified) {
                val score = (aiAnalysis?.get("trust_score") as? Number)?.toInt() ?: 75
                val maker = aiAnalysis?.get("suggested_brand") ?: veh?.get("maker") ?: comp?.get("maker") ?: ""
                val model = aiAnalysis?.get("suggested_model") ?: veh?.get("model") ?: comp?.get("model") ?: ""
                val ownerSerial = aiAnalysis?.get("owner_serial") ?: owner?.get("serial") ?: comp?.get("owner") ?: "Owner"
                val rtoCity = aiAnalysis?.get("registered_city") ?: regInfo?.get("city") ?: comp?.get("rto") ?: ""
                val isFit = aiAnalysis?.get("fitness_valid") == true
                val isIns = aiAnalysis?.get("insurance_valid") == true
                val fitDate = aiAnalysis?.get("fitness_upto")?.toString() ?: ""
                val insDate = aiAnalysis?.get("insurance_upto")?.toString() ?: ""

                Text(
                    "$maker $model",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))

                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFFF1F5F9)) {
                        Text(
                            ownerSerial.toString(),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (rtoCity.toString().isNotBlank()) {
                        Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFFF1F5F9)) {
                            Text(
                                rtoCity.toString(),
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isFit) Color(0xFFE0F2FE) else MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            if (isFit) "Fitness Valid ($fitDate)" else "Fitness Expired",
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isFit) Color(0xFF0369A1) else MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isIns) Color(0xFFDCFCE7) else Color(0xFFFEE2E2)
                    ) {
                        Text(
                            if (isIns) "Insurance Valid ($insDate)" else "Insurance Expired",
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isIns) Color(0xFF15803D) else Color(0xFFB91C1C),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFFFEF3C7)) {
                        Text(
                            "AI Trust: $score/100",
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF92400E)
                        )
                    }
                }

                val aiSummary = aiAnalysis?.get("overall_summary")?.toString() ?: comp?.get("ai_summary")?.toString()
                if (!aiSummary.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFFF8FAFC),
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                    ) {
                        Text(
                            aiSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                val suggestInspector = aiAnalysis?.get("suggest_inspector") == true
                if (suggestInspector) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFFFFFBEB),
                        border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Build, contentDescription = null, tint = Color(0xFFB45309), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Inspector Verification Recommended",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF92400E)
                                )
                            }
                            val reason = aiAnalysis?.get("inspector_recommendation_reason")?.toString()
                            if (!reason.isNullOrBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF78350F)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { onBookInspection(listing._id) },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFB45309)),
                                border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Book SafeResale Inspector Check", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else {
                Text(
                    "Vehicle no. masked for privacy — tap to view RTO, challan, insurance & PUC. Demo no. used for this listing.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                // quick chips
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(color = if ((challan?.get("pending_amount") as? Number)?.toInt() ?: 0 > 0) MaterialTheme.colorScheme.errorContainer else ActivateGreen.copy(alpha = 0.15f), shape = RoundedCornerShape(6.dp)) {
                        Text("Challan: ₹${(challan?.get("pending_amount") ?: 0)}", modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = if ((challan?.get("pending_amount") as? Number)?.toInt() ?: 0 > 0) MaterialTheme.colorScheme.error else ActivateGreen)
                    }
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(6.dp)) {
                        Text("Insurance: ${insurance?.get("provider") ?: "—"} till ${insurance?.get("valid_till") ?: "—"}", modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
                    }
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(6.dp)) {
                        Text("PUC: ${puc?.get("valid_till") ?: "—"} (${puc?.get("status") ?: "—"})", modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Button(onClick = { show = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Filled.Visibility, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                Text(if (isRealVerified) "View Complete RC & AI Assessment" else "View RTO Details")
            }
            if (demoComp["demo"] == true && !isRealVerified) {
                Spacer(Modifier.height(6.dp))
                Text("Demo data as per Indian MV Rules — verify at https://vahan.parivahan.gov.in & https://echallan.parivahan.gov.in", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (show) {
        AlertDialog(
            onDismissRequest = { show = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (isRealVerified) Icons.Filled.Verified else Icons.Default.Build,
                        contentDescription = null,
                        tint = if (isRealVerified) Color(0xFF16A34A) else TerritoryAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (isRealVerified) "Parivahan Vehicle RC Assessment" else "RTO Details")
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isRealVerified) {
                        Text("Registration: ${reg ?: "—"} (masked: $masked)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                        Text("Vehicle: ${veh?.get("maker") ?: ""} ${veh?.get("model") ?: ""}", style = MaterialTheme.typography.bodySmall)
                        Text("Owner: ${aiAnalysis?.get("owner_serial") ?: owner?.get("serial") ?: "Owner"} (${aiAnalysis?.get("masked_owner_name") ?: "Verified"})", style = MaterialTheme.typography.bodySmall)
                        Text("RTO: ${regInfo?.get("rto") ?: aiAnalysis?.get("registered_rto") ?: "—"}", style = MaterialTheme.typography.bodySmall)
                        Text("Class: ${veh?.get("class") ?: "—"} • Fuel: ${veh?.get("fuel_type") ?: "—"} • Norms: ${veh?.get("fuel_norms") ?: "—"}", style = MaterialTheme.typography.bodySmall)
                        Text("Engine: ${veh?.get("engine_number") ?: "—"} • Chassis: ${veh?.get("chassis_number") ?: "—"}", style = MaterialTheme.typography.bodySmall)
                        Text("Fitness: Till ${aiAnalysis?.get("fitness_upto") ?: "—"} (${if (aiAnalysis?.get("fitness_valid") == true) "Active" else "Expired"})", style = MaterialTheme.typography.bodySmall)
                        Text("Insurance: ${aiAnalysis?.get("insurance_company") ?: "—"} • Till ${aiAnalysis?.get("insurance_upto") ?: "—"} (${if (aiAnalysis?.get("insurance_valid") == true) "Active" else "Expired"})", style = MaterialTheme.typography.bodySmall)

                        @Suppress("UNCHECKED_CAST")
                        val highlights = aiAnalysis?.get("highlights") as? List<String>
                        if (!highlights.isNullOrEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text("Key Highlights:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Color(0xFF15803D))
                            highlights.forEach { h ->
                                Text("• $h", style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        @Suppress("UNCHECKED_CAST")
                        val warnings = aiAnalysis?.get("warnings") as? List<String>
                        if (!warnings.isNullOrEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text("Caution & Advisory:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Color(0xFFB45309))
                            warnings.forEach { w ->
                                Text("• $w", style = MaterialTheme.typography.bodySmall, color = Color(0xFF92400E))
                            }
                        }

                        @Suppress("UNCHECKED_CAST")
                        val tips = aiAnalysis?.get("actionable_tips") as? List<String>
                        if (!tips.isNullOrEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text("Buyer Transfer Advice:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = TerritoryAccent)
                            tips.forEach { t ->
                                Text("• $t", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    } else {
                        Text("Registration: ${reg ?: "—"} (masked: $masked)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                        Text("RC Status: ${demoComp["rc_status"] ?: "—"}", style = MaterialTheme.typography.bodySmall)
                        Text("Insurance: ${insurance?.get("provider") ?: "—"} • ${insurance?.get("policy_no") ?: ""} • Till ${insurance?.get("valid_till") ?: "—"} (${insurance?.get("type") ?: ""})", style = MaterialTheme.typography.bodySmall)
                        Text("PUC: Till ${puc?.get("valid_till") ?: "—"} • ${puc?.get("status") ?: ""}", style = MaterialTheme.typography.bodySmall)
                        Text("Challan: ₹${challan?.get("pending_amount") ?: 0} • ${challan?.get("count") ?: 0} pending • ${challan?.get("details") ?: ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        (challan?.get("message") as? String)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                        Text("Note: Clear challan before transfer. This is demo data for testing.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isRealVerified && aiAnalysis?.get("suggest_inspector") == true) {
                        Button(
                            onClick = {
                                show = false
                                onBookInspection(listing._id)
                            },
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB45309))
                        ) {
                            Icon(Icons.Default.Build, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Book Inspector")
                        }
                    }
                    TextButton(onClick = { show = false }) { Text("Close") }
                }
            }
        )
    }
}

@Composable
private fun SpecRows(rows: List<Pair<String, String?>>) {
    val present = rows.filter { it.second != null }
    if (present.isEmpty()) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0x21000000)),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
            present.forEachIndexed { index, (label, value) ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        value.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (index != present.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
            }
        }
    }
}

@Composable
private fun VerificationBlock() {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0x21000000)),
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(60.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(TerritoryAccent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Shield,
                    contentDescription = null,
                    tint = TerritoryAccent,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "SafeResale verified",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(6.dp))
                    Surface(color = TerritoryAccent, shape = RoundedCornerShape(5.dp)) {
                        Text(
                            "VERIFIED",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "This device passed a full hardware inspection and risk review before the listing went live.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ReportAdBlock(onReport: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0x21000000)),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Flag,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Did you find any problem with this ad?",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Let us know — our moderation team will review this listing.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onReport,
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(22.dp),
            ) {
                Text("Report this ad", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun InspectionStatusCard(token: String?, listingId: String, category: String = "", onTrack: (() -> Unit)? = null) {
    val state = rememberApi("inspection-$listingId") { MarketplaceRepository.inspectionForListing(token, listingId) }
    val mine = (state as? ApiState.Success)?.data
    val insp = mine ?: return
    val status = insp["status"]?.toString() ?: "requested"
    val inspectorName = insp["inspector_name"]?.toString() ?: "Certified Inspector"

    val statusIndex = when (status) {
        "requested" -> 1
        "assigned" -> 2
        "travelling" -> 3
        "arrived", "in_progress" -> 4
        "completed" -> 5
        else -> 1
    }

    val score = (insp["score"] as? Number)?.toDouble()
        ?: ((insp["findings"] as? Map<*, *>)?.get("score") as? Number)?.toDouble()

    val cat = category.trim().lowercase()
    val isVehicle = cat in setOf("car", "bike", "vehicle", "scooter", "motorcycle", "cars", "bikes", "vehicles")
    val isDevice = cat in DIAGNOSTIC_CATEGORIES

    val inProgressStatusText = when {
        isVehicle -> "Vehicle physical inspection underway"
        isDevice -> "Hardware & screen test underway"
        else -> "Physical condition audit underway"
    }

    val step4Title = when {
        isVehicle -> "Vehicle Inspection"
        isDevice -> "Physical Diagnostic"
        else -> "Physical Inspection"
    }
    val step4Desc = when {
        isVehicle -> if (statusIndex >= 4) "Engine, exterior, tyres & RTO docs" else "On-site vehicle inspection"
        isDevice -> if (statusIndex >= 4) "18-point hardware & screen check" else "On-site testing & AI analysis"
        else -> if (statusIndex >= 4) "Condition, authenticity & working check" else "On-site physical inspection"
    }
    val step3Desc = if (statusIndex >= 3) "Travelling to seller location" else "Transit to verified address"
    val step2Desc = if (statusIndex >= 2) "$inspectorName confirmed" else "Assigning certified inspector"

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0x21000000)),
        shadowElevation = 2.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(TerritoryAccent.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Shield,
                        contentDescription = null,
                        tint = TerritoryAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Live Inspection Status",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        when (status) {
                            "requested" -> "Awaiting inspector pickup"
                            "assigned" -> "Inspector assigned: $inspectorName"
                            "travelling" -> "Inspector is on the way"
                            "arrived" -> "Inspector arrived at location"
                            "in_progress" -> inProgressStatusText
                            "completed" -> "Inspection certified & scored"
                            else -> status.replace("_", " ").replaceFirstChar { it.uppercase() }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status == "completed") ActivateGreen else TerritoryAccent,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (score != null) {
                    Surface(
                        color = ActivateGreen.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            "${score.toInt()}/100",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = ActivateGreen
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(14.dp))

            // Delivery-App Style Timeline Steps
            val steps = listOf(
                Triple("Request Placed", "Your inspection request was registered", 1),
                Triple("Inspector Assigned", step2Desc, 2),
                Triple("On the Way", step3Desc, 3),
                Triple(step4Title, step4Desc, 4),
                Triple("Certified & Scored", if (statusIndex >= 5) "Report ready: ${score?.toInt() ?: 85}/100" else "Trust certificate generation", 5),
            )

            steps.forEachIndexed { idx, (stepTitle, stepDesc, stepNum) ->
                val isCompleted = statusIndex > stepNum || (statusIndex == 5 && stepNum == 5)
                val isCurrent = statusIndex == stepNum && statusIndex < 5

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(28.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isCompleted -> ActivateGreen
                                        isCurrent -> TerritoryAccent
                                        else -> Color(0xFFE2E2E8)
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isCompleted) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            } else {
                                Text(
                                    "$stepNum",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isCurrent) Color.White else Color.Gray
                                )
                            }
                        }

                        if (idx < steps.lastIndex) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(26.dp)
                                    .background(
                                        if (isCompleted) ActivateGreen else Color(0xFFE2E2E8)
                                    )
                            )
                        }
                    }

                    Spacer(Modifier.width(10.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = if (idx < steps.lastIndex) 10.dp else 0.dp)
                    ) {
                        Text(
                            stepTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isCurrent || isCompleted) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) TerritoryAccent else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            stepDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (status == "completed") {
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ActivateGreen.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, ActivateGreen.copy(alpha = 0.25f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Verified,
                            contentDescription = null,
                            tint = ActivateGreen,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Verified Device — 100% Protected with SafePay Guarantee!",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = ActivateGreen
                        )
                    }
                }
            }

            if (onTrack != null) {
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = onTrack,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (status == "completed") ActivateGreen else TerritoryAccent
                    )
                ) {
                    Icon(
                        if (status == "completed") Icons.Default.CheckCircle else Icons.Default.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = Color.White
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (status == "completed") "View AI Inspection Certificate" else "Open Live Delivery Tracker",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun SubmissionStatusBlock(listing: MarketListing) {
    val fit = listing.is_fit_to_show ?: return
    val (title, body, color) = if (fit) {
        Triple(
            "Trust badge live",
            "This device's technician score passed moderation and is shown to buyers as its Trust badge.",
            ActivateGreen,
        )
    } else {
        Triple(
            "Trust badge withheld",
            "A technician score was submitted but is still under moderation. The badge stays hidden until the report is approved.",
            SoldOutAmber,
        )
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0x21000000)),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Shield,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = color,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun statusLabel(status: String): String = when (status) {
    "requested" -> "Requested"
    "assigned" -> "Inspector assigned"
    "in_progress" -> "In progress"
    "completed" -> "Completed"
    "cancelled" -> "Cancelled"
    "rejected" -> "Rejected"
    else -> status
}

private fun extractUserId(token: String?): String? {
    if (token.isNullOrBlank()) return null
    return try {
        val parts = token.split(".")
        if (parts.size >= 2) {
            val decoded = android.util.Base64.decode(parts[1], android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
            val json = org.json.JSONObject(String(decoded, Charsets.UTF_8))
            json.optString("sub", null).takeIf { !it.isNullOrBlank() }
        } else null
    } catch (_: Exception) {
        null
    }
}

@Preview(showBackground = true, widthDp = 400)
@Composable
private fun ScoresCardPreview() {
    CoreVTheme(darkTheme = false) {
        Column(Modifier.padding(16.dp)) {
            ScoresCard(
                trustScore = 85,
                trustLabel = "Good",
                riskScore = 14.8,
                riskBand = "low",
                diagnosticScore = 92,
                conditionLabel = "Good",
                decisionStatus = "approved",
            )
            Spacer(Modifier.height(12.dp))
            ScoresCard(
                trustScore = 38,
                trustLabel = "Poor",
                riskScore = 61.0,
                riskBand = "moderate",
                diagnosticScore = 44,
                conditionLabel = "Fair",
                decisionStatus = "review",
            )
        }
    }
}
private val unavailableDecisions = setOf("blocked", "rejected", "restricted", "review")
