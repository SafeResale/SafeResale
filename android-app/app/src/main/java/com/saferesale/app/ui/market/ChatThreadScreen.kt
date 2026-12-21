package com.saferesale.app.ui.market

import android.app.Activity
import androidx.compose.ui.platform.LocalContext
import com.saferesale.app.data.RazorpayHelper
import com.saferesale.app.data.SafeResaleNotificationManager

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Info
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saferesale.app.data.marketplace.MarketplaceRepository
import com.saferesale.app.domain.model.ChatMessage
import com.saferesale.app.ui.theme.ActivateGreen
import com.saferesale.app.ui.theme.TerritoryAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatThreadScreen(
    token: String?,
    listingId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var listingTitle by remember { mutableStateOf<String?>(null) }
    var otherName by remember { mutableStateOf<String?>(null) }
    var currentUserId by remember { mutableStateOf<String?>(null) }
    var input by remember { mutableStateOf("") }
    var offerText by remember { mutableStateOf("") }
    var showOffer by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var blocked by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }

    val listState = rememberLazyListState()
    val activity = LocalContext.current as? Activity
    var escrowOrder by remember { mutableStateOf<Map<String, Any>?>(null) }
    var escrowLoading by remember { mutableStateOf(false) }
    var listingPrice by remember { mutableDoubleStateOf(0.0) }
    var acceptedOfferPrice by remember { mutableStateOf<Double?>(null) }
    var listingSellerId by remember { mutableStateOf<String?>(null) }
    val escrowStatus = escrowOrder?.get("status")?.toString()?.lowercase()
    val heldAmount = (escrowOrder?.get("amount") as? Number)?.toInt() ?: 0
    val isBuyer = escrowOrder?.get("user_role") == "buyer" || (escrowOrder?.get("buyer_id")?.toString() == currentUserId)
    val deliveryOtp = escrowOrder?.get("delivery_otp")?.toString()
    var sellerOtpInput by remember { mutableStateOf("") }
    var otpLoading by remember { mutableStateOf(false) }
    var otpError by remember { mutableStateOf<String?>(null) }
    var showDisputeDialog by remember { mutableStateOf(false) }
    var disputeReason by remember { mutableStateOf("Condition does not match description") }
    var disputeDetails by remember { mutableStateOf("") }
    var disputeLoading by remember { mutableStateOf(false) }

    fun refreshEscrow() {
        if (!token.isNullOrBlank()) {
            scope.launch {
                escrowOrder = MarketplaceRepository.getListingEscrow(token, listingId)
            }
        }
    }

    LaunchedEffect(listingId, token) {
        refreshEscrow()
    }

    suspend fun load() {
        if (token.isNullOrBlank()) return
        try {
            val result = MarketplaceRepository.getMessages(token, listingId, page = 1, pageSize = 100)
            messages = result.messages
            if (!result.otherUserName.isNullOrBlank()) {
                otherName = result.otherUserName
            }
            if (!result.listingTitle.isNullOrBlank()) {
                listingTitle = result.listingTitle
            }
            if (result.listingPrice != null && result.listingPrice > 0.0) {
                listingPrice = result.listingPrice
            }
            if (result.acceptedOfferPrice != null && result.acceptedOfferPrice > 0.0) {
                acceptedOfferPrice = result.acceptedOfferPrice
            }

            if (currentUserId.isNullOrBlank()) {
                runCatching { MarketplaceRepository.profile(token) }.onSuccess { currentUserId = it.id }
            }

            runCatching { MarketplaceRepository.listing(token, listingId) }.onSuccess {
                if (listingTitle.isNullOrBlank()) listingTitle = it.title
                if (listingPrice <= 0.0) listingPrice = it.price
                listingSellerId = it.seller_id
                if (otherName.isNullOrBlank() && currentUserId != null && it.seller_id != currentUserId && !it.seller_name.isNullOrBlank()) {
                    otherName = it.seller_name
                }
            }

            if (otherName.isNullOrBlank()) {
                runCatching { MarketplaceRepository.getThreads(token) }.onSuccess { threads ->
                    threads.firstOrNull { it.listing_id == listingId }?.let {
                        if (listingTitle.isNullOrBlank()) listingTitle = it.listing?.title
                        if (listingPrice <= 0.0) listingPrice = it.listing?.price ?: 0.0
                        if (otherName.isNullOrBlank()) otherName = it.other_user?.name
                    }
                }
            }
            error = null
        } catch (e: Exception) {
            val msg = e.message ?: "Could not load messages"
            if (msg.contains("blocked", ignoreCase = true) || msg.contains("403")) blocked = true
            error = msg
        } finally {
            loading = false
        }
    }

    fun payWithSafePay(amount: Double) {
        if (activity == null || token.isNullOrBlank()) return
        val currentEscrowStatus = escrowOrder?.get("status")?.toString()?.lowercase()
        if (currentEscrowStatus in listOf("held", "in_review", "released")) {
            refreshEscrow()
            return
        }
        escrowLoading = true
        scope.launch {
            try {
                val res = MarketplaceRepository.createEscrowOrder(token, listingId, amount)
                val escrowId = res["escrow_id"]?.toString() ?: ""
                val rzpOrderId = res["razorpay_order_id"]?.toString() ?: ""
                val rzpKeyId = res["razorpay_key_id"]?.toString() ?: ""
                val title = res["listing_title"]?.toString() ?: "Agreed Offer"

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
                                load()
                            } catch (e: Exception) {
                                error = "SafePay verification error: ${e.message}"
                            } finally {
                                escrowLoading = false
                            }
                        }
                    },
                    onError = { code, err ->
                        escrowLoading = false
                        error = "Payment failed ($code): $err"
                    }
                )
            } catch (e: Exception) {
                escrowLoading = false
                error = e.message ?: "Failed to start SafePay payment"
            }
        }
    }

    fun acceptOffer(messageId: String) {
        if (token.isNullOrBlank()) return
        scope.launch {
            try {
                MarketplaceRepository.acceptOffer(token, messageId)
                load()
            } catch (e: Exception) {
                error = e.message ?: "Failed to accept offer"
            }
        }
    }

    fun rejectOffer(messageId: String) {
        if (token.isNullOrBlank()) return
        scope.launch {
            try {
                MarketplaceRepository.rejectOffer(token, messageId)
                load()
            } catch (e: Exception) {
                error = e.message ?: "Failed to decline offer"
            }
        }
    }

    LaunchedEffect(listingId, token) {
        runCatching { MarketplaceRepository.profile(token) }.onSuccess { currentUserId = it.id }
        load()
    }

    // Auto-scroll to bottom on new message
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    // Poll every 3s
    LaunchedEffect(listingId, token) {
        while (isActive) {
            delay(3000)
            if (!token.isNullOrBlank() && !blocked) {
                runCatching { MarketplaceRepository.getMessages(token, listingId, page = 1, pageSize = 100) }
                    .onSuccess { result ->
                        val msgs = result.messages
                        if (msgs.size > messages.size && messages.isNotEmpty()) {
                            val newMsgs = msgs.takeLast(msgs.size - messages.size)
                            val fromOther = newMsgs.filter { it.sender_id != currentUserId }
                            if (fromOther.isNotEmpty()) {
                                val latest = fromOther.last()
                                SafeResaleNotificationManager.showNotification(
                                    context = activity ?: return@onSuccess,
                                    title = "Message on ${listingTitle ?: "Product"}",
                                    body = latest.message,
                                    listingId = listingId
                                )
                            }
                        }
                        if (msgs.size != messages.size) {
                            messages = msgs
                            refreshEscrow()
                        }
                        if (!result.otherUserName.isNullOrBlank() && otherName == null) {
                            otherName = result.otherUserName
                        }
                        if (result.acceptedOfferPrice != null && result.acceptedOfferPrice > 0.0) {
                            acceptedOfferPrice = result.acceptedOfferPrice
                        }
                    }
            }
        }
    }

    val isSellerOfListing = currentUserId != null && listingSellerId != null && currentUserId == listingSellerId
    val defaultRoleName = if (isSellerOfListing) "Buyer" else "Seller"
    val displayName = otherName?.takeIf { it.isNotBlank() && !it.startsWith("Listing #") } ?: defaultRoleName
    val initial = displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "U"

    Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }

                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(TerritoryAccent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = initial,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = TerritoryAccent
                            )
                        }

                        Spacer(Modifier.width(10.dp))

                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    Icons.Default.Verified,
                                    contentDescription = "Verified",
                                    tint = ActivateGreen,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Text(
                                listingTitle ?: "Product",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ActivateGreen.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, ActivateGreen.copy(alpha = 0.25f)),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Shield, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Safe Chat", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), fontWeight = FontWeight.Bold, color = ActivateGreen)
                            }
                        }
                    }

                    // Safety Advisory Notice Banner
                    Surface(
                        color = Color(0xFFF8FAFC),
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Security,
                                contentDescription = null,
                                tint = TerritoryAccent,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Safety Rule: Never share your OTP, phone number, or personal details in chat. Handover OTP must only be shared in person after physically inspecting the item.",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                color = Color(0xFF334155),
                                lineHeight = 14.sp
                            )
                        }
                    }


                    // SafePay Direct Action in Chat
                    val payableAmount = acceptedOfferPrice ?: listingPrice
                    if ((escrowStatus == null || escrowStatus == "pending" || escrowStatus == "cancelled") && !isSellerOfListing && payableAmount > 0) {
                        Surface(
                            color = Color(0xFFF0FDF4),
                            border = BorderStroke(1.dp, Color(0xFF86EFAC)),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Shield, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (acceptedOfferPrice != null) "Agreed Offer: ₹${payableAmount.toInt()}" else "SafePay Protection",
                                            fontWeight = FontWeight.Bold,
                                            color = ActivateGreen,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        if (acceptedOfferPrice != null) "Seller accepted your offer. 100% funds held safe until physical handover." else "100% funds held safe until physical handover.",
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                        color = Color(0xFF166534)
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Button(
                                    onClick = { payWithSafePay(payableAmount) },
                                    enabled = !escrowLoading && payableAmount > 0,
                                    shape = RoundedCornerShape(20.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = ActivateGreen),
                                    modifier = Modifier.height(38.dp)
                                ) {
                                    if (escrowLoading) {
                                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            "Pay ₹${payableAmount.toInt()}",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    } else if ((escrowStatus == null || escrowStatus == "pending") && isSellerOfListing && acceptedOfferPrice != null) {
                        Surface(
                            color = Color(0xFFF0FDF4),
                            border = BorderStroke(1.dp, Color(0xFF86EFAC)),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(
                                        "Agreed Offer: ₹${acceptedOfferPrice!!.toInt()}",
                                        fontWeight = FontWeight.Bold,
                                        color = ActivateGreen,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Text(
                                        "You accepted the offer. Waiting for buyer to proceed with SafePay payment.",
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                        color = Color(0xFF166534)
                                    )
                                }
                            }
                        }
                    }

                    if (escrowStatus == "held") {
                        Surface(
                            color = Color(0xFFF0FDF4),
                            border = BorderStroke(1.dp, Color(0xFF86EFAC)),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Shield, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("SafePay Protection: ₹$heldAmount Secured", fontWeight = FontWeight.Bold, color = ActivateGreen, style = MaterialTheme.typography.labelMedium)
                                }
                                Spacer(Modifier.height(4.dp))

                                if (isBuyer) {
                                    if (deliveryOtp.isNullOrBlank()) {
                                        Text(
                                            "Once you meet the seller and verify the exact item, tap below to generate your 6-digit Handover OTP.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFF166534)
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Button(
                                            onClick = {
                                                val eid = escrowOrder?.get("_id")?.toString() ?: ""
                                                otpLoading = true
                                                otpError = null
                                                scope.launch {
                                                    try {
                                                        val r = MarketplaceRepository.generateHandoverOtp(token, eid)
                                                        escrowOrder = r["escrow"] as? Map<String, Any>
                                                        refreshEscrow()
                                                        load()
                                                    } catch (e: Exception) {
                                                        otpError = e.message
                                                    } finally {
                                                        otpLoading = false
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = ActivateGreen),
                                            shape = RoundedCornerShape(16.dp),
                                            enabled = !otpLoading,
                                            modifier = Modifier.fillMaxWidth().height(38.dp)
                                        ) {
                                            if (otpLoading) {
                                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            } else {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("Received & Confirmed Product? Get OTP", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                }
                                            }
                                        }
                                    } else {
                                        Surface(
                                            color = Color.White,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.5.dp, ActivateGreen),
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                        ) {
                                            Column(
                                                Modifier.padding(10.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Default.Key, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("YOUR SAFEPAY HANDOVER OTP", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, color = ActivateGreen)
                                                }
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    deliveryOtp.chunked(1).joinToString("  "),
                                                    style = MaterialTheme.typography.headlineSmall,
                                                    fontWeight = FontWeight.Black,
                                                    letterSpacing = 4.sp,
                                                    color = TerritoryAccent
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = Color(0xFFFEF2F2),
                                                    border = BorderStroke(1.dp, Color(0xFFFECACA)),
                                                    modifier = Modifier.padding(top = 4.dp)
                                                ) {
                                                    Text(
                                                        "NEVER SHARE THIS OTP IN CHAT OR OVER PHONE. Show or tell the seller ONLY in person after inspecting the product.",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color(0xFFB91C1C),
                                                        textAlign = TextAlign.Center,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Buyer Dispute Option
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "Product not as described or defect found?",
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                            color = Color(0xFF166534)
                                        )
                                        TextButton(
                                            onClick = { showDisputeDialog = true },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(13.dp))
                                                Spacer(Modifier.width(3.dp))
                                                Text("Raise Dispute", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                } else {
                                    // SELLER VIEW
                                    Text(
                                        "Deliver item to buyer upon physical inspection. Ask the buyer for their 6-digit Delivery OTP to confirm handover:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFF166534)
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = sellerOtpInput,
                                            onValueChange = { if (it.length <= 6) sellerOtpInput = it.filter { c -> c.isDigit() } },
                                            placeholder = { Text("6-digit OTP") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            modifier = Modifier.weight(1f).height(46.dp),
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        Button(
                                            onClick = {
                                                val eid = escrowOrder?.get("_id")?.toString() ?: ""
                                                otpLoading = true
                                                otpError = null
                                                scope.launch {
                                                    try {
                                                        val r = MarketplaceRepository.verifyHandoverOtp(token, eid, sellerOtpInput)
                                                        escrowOrder = r["escrow"] as? Map<String, Any>
                                                        refreshEscrow()
                                                        load()
                                                    } catch (e: Exception) {
                                                        otpError = e.message ?: "Invalid OTP"
                                                    } finally {
                                                        otpLoading = false
                                                    }
                                                }
                                            },
                                            enabled = sellerOtpInput.length == 6 && !otpLoading,
                                            colors = ButtonDefaults.buttonColors(containerColor = ActivateGreen),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.height(46.dp)
                                        ) {
                                            if (otpLoading) {
                                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            } else {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Verify & Confirm", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                                }
                                            }
                                        }
                                    }
                                }

                                if (otpError != null) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(otpError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    } else if (escrowStatus == "in_review") {
                        Surface(
                            color = Color(0xFFFEF3C7),
                            border = BorderStroke(1.dp, Color(0xFFFCD34D)),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFB45309), modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "SafePay Dispute Under Review",
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF92400E),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Payment of ₹$heldAmount is safely frozen in SafePay Escrow. SafeResale Trust & Safety team is reviewing the claim and mediating resolution. Funds will not be released until resolved.",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = Color(0xFF78350F),
                                    lineHeight = 16.sp
                                )
                            }
                        }
                    } else if (escrowStatus == "released") {
                        val completionMsg = if (isSellerOfListing) {
                            "SafePay Complete! Your earnings of ₹$heldAmount will be credited to your bank account after the transaction is completed, according to the platform payout process."
                        } else {
                            "SafePay Complete! Your payment of ₹$heldAmount has been processed and transaction completed."
                        }
                        Surface(
                            color = Color(0xFFF0FDF4),
                            border = BorderStroke(1.dp, Color(0xFF86EFAC)),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Verified, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    completionMsg,
                                    fontWeight = FontWeight.Bold,
                                    color = ActivateGreen,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                tonalElevation = 4.dp,
                shadowElevation = 8.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp, start = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, tint = TerritoryAccent, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Safe Chat: Never share passwords, bank details, or OTPs here.",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                        )
                    }

                    if (showOffer) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = TerritoryAccent.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, TerritoryAccent.copy(alpha = 0.3f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = offerText,
                                    onValueChange = { offerText = it.filter { c -> c.isDigit() } },
                                    label = { Text("Offer Price (₹)") },
                                    prefix = { Text("₹ ", fontWeight = FontWeight.Bold, color = TerritoryAccent) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = { showOffer = false; offerText = "" }) {
                                    Text("Cancel")
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showOffer = !showOffer },
                            modifier = Modifier.size(42.dp)
                        ) {
                            Icon(
                                Icons.Default.LocalOffer,
                                contentDescription = "Make Offer",
                                tint = if (showOffer) TerritoryAccent else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(Modifier.width(4.dp))

                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = { Text(if (blocked) "User blocked" else "Type a message...") },
                            enabled = !blocked && !sending,
                            modifier = Modifier.weight(1f),
                            minLines = 1,
                            maxLines = 4,
                            shape = RoundedCornerShape(22.dp),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        )

                        Spacer(Modifier.width(8.dp))

                        Surface(
                            onClick = {
                                val text = input.trim()
                                if (text.isEmpty() && offerText.isEmpty()) return@Surface
                                val offer = offerText.toDoubleOrNull()
                                if (showOffer && offerText.isNotBlank() && offer == null) {
                                    error = "Enter a valid offer price"
                                    return@Surface
                                }
                                val msgToSend = if (offer != null) "Offer: ₹${offer.toInt()}. $text".trim() else text

                                sending = true
                                error = null
                                scope.launch {
                                    try {
                                        MarketplaceRepository.sendMessage(token, listingId, msgToSend, offer)
                                        input = ""
                                        offerText = ""
                                        showOffer = false
                                        load()
                                    } catch (e: Exception) {
                                        val m = e.message ?: "Send failed"
                                        if (m.contains("blocked", ignoreCase = true)) blocked = true
                                        error = m
                                    } finally {
                                        sending = false
                                    }
                                }
                            },
                            enabled = !blocked && !sending && (input.isNotBlank() || offerText.isNotBlank()),
                            shape = CircleShape,
                            color = if (input.isNotBlank() || offerText.isNotBlank()) TerritoryAccent else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (sending) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                } else {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send",
                                        tint = if (input.isNotBlank() || offerText.isNotBlank()) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (error != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            error!!,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        },
        modifier = modifier,
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = TerritoryAccent)
                }

                messages.isEmpty() -> Box(
                    Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(TerritoryAccent.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                modifier = Modifier.size(36.dp),
                                tint = TerritoryAccent
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Start the Conversation",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Ask questions about condition, inspection score, or submit a price offer.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isPaid = escrowStatus in listOf("held", "in_review", "released")
                    items(messages, key = { it.id }) { msg ->
                        val isMine = msg.sender_id == currentUserId
                        ModernMessageBubble(
                            msg = msg,
                            isMine = isMine,
                            isSeller = isSellerOfListing,
                            isPaid = isPaid,
                            onPayOffer = { amt -> payWithSafePay(amt) },
                            onAcceptOffer = { mid -> acceptOffer(mid) },
                            onRejectOffer = { mid -> rejectOffer(mid) },
                        )
                    }
                }
            }
        }
    }

    // Dispute Modal Dialog
    if (showDisputeDialog) {
        val disputeReasons = listOf(
            "Condition does not match description",
            "Defective hardware or not working",
            "Wrong item or missing accessories",
            "Seller did not show up",
            "Other problem"
        )
        AlertDialog(
            onDismissRequest = { if (!disputeLoading) showDisputeDialog = false },
            icon = {
                Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(28.dp))
            },
            title = {
                Text("Raise SafePay Dispute", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        "If the product has an issue or does not match description, raising a dispute immediately freezes the funds in SafePay escrow. Do NOT share your Handover OTP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    disputeReasons.forEach { r ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { disputeReason = r }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = disputeReason == r,
                                onClick = { disputeReason = r }
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(r, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = disputeDetails,
                        onValueChange = { disputeDetails = it },
                        label = { Text("Details / Explanation (optional)") },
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
                        disputeLoading = true
                        scope.launch {
                            try {
                                val r = MarketplaceRepository.disputeEscrow(token, eid, disputeReason, disputeDetails)
                                escrowOrder = r["escrow"] as? Map<String, Any>
                                showDisputeDialog = false
                                refreshEscrow()
                                load()
                            } catch (e: Exception) {
                                error = e.message ?: "Failed to submit dispute"
                            } finally {
                                disputeLoading = false
                            }
                        }
                    },
                    enabled = !disputeLoading,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (disputeLoading) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Submit Dispute", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDisputeDialog = false },
                    enabled = !disputeLoading
                ) {
                    Text("Cancel")
                }
            }
        )
    }

}

@Composable
private fun ModernMessageBubble(
    msg: ChatMessage,
    isMine: Boolean,
    isSeller: Boolean,
    isPaid: Boolean,
    onPayOffer: ((Double) -> Unit)? = null,
    onAcceptOffer: ((String) -> Unit)? = null,
    onRejectOffer: ((String) -> Unit)? = null,
) {
    val isSystemNotice = msg.type == "system" ||
            msg.message.startsWith("Offer of ", ignoreCase = true) ||
            msg.message.startsWith("Offer Accepted", ignoreCase = true) ||
            msg.message.startsWith("SafePay Protection", ignoreCase = true) ||
            msg.message.startsWith("Delivery Handover", ignoreCase = true) ||
            msg.message.startsWith("Handover Code Ready", ignoreCase = true) ||
            msg.message.startsWith("Handover complete", ignoreCase = true) ||
            msg.message.startsWith("Transaction Completed", ignoreCase = true) ||
            msg.message.startsWith("Dispute Opened", ignoreCase = true)

    if (isSystemNotice) {
        SystemEventCard(
            rawMessage = msg.message,
            isSeller = isSeller,
            createdAt = msg.created_at
        )
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        if (msg.offer_price != null) {
            val status = msg.offer_status ?: "pending"
            val offerPriceInt = msg.offer_price.toInt()

            // Highlighted Offer Card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = when (status) {
                    "accepted" -> Color(0xFFF0FDF4)
                    "rejected" -> Color(0xFFFEF2F2)
                    else -> if (isMine) TerritoryAccent.copy(alpha = 0.12f) else ActivateGreen.copy(alpha = 0.12f)
                },
                border = BorderStroke(
                    1.dp,
                    when (status) {
                        "accepted" -> Color(0xFF86EFAC)
                        "rejected" -> Color(0xFFFCA5A5)
                        else -> if (isMine) TerritoryAccent.copy(alpha = 0.5f) else ActivateGreen.copy(alpha = 0.5f)
                    }
                ),
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .widthIn(max = 300.dp)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.LocalOffer,
                            contentDescription = null,
                            tint = when (status) {
                                "accepted" -> ActivateGreen
                                "rejected" -> MaterialTheme.colorScheme.error
                                else -> if (isMine) TerritoryAccent else ActivateGreen
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (isMine) "Offer Sent" else "Offer Received",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isMine) TerritoryAccent else ActivateGreen
                            )
                            Text(
                                "₹$offerPriceInt",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isMine) TerritoryAccent else ActivateGreen
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    // Context-aware offer states and actions
                    if (!isMine) {
                        // Seller viewing Buyer's offer
                        when (status) {
                            "accepted" -> {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFFDCFCE7),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (isPaid) "Offer Accepted · Buyer payment secured in SafePay" else "Offer Accepted — Waiting for buyer payment",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF166534)
                                        )
                                    }
                                }
                            }
                            "rejected" -> {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFFFEE2E2),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "Offer Declined",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                            "superseded" -> {
                                Text(
                                    "Superseded by newer offer",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            else -> {
                                // PENDING: Seller sees Accept or Reject buttons
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { onAcceptOffer?.invoke(msg.id) },
                                        colors = ButtonDefaults.buttonColors(containerColor = ActivateGreen),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f).height(34.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Accept", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }

                                    OutlinedButton(
                                        onClick = { onRejectOffer?.invoke(msg.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                        modifier = Modifier.weight(1f).height(34.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Decline", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    } else {
                        // Buyer viewing own offer
                        when (status) {
                            "accepted" -> {
                                Column(Modifier.fillMaxWidth()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            if (isPaid) "Payment Completed" else "Offer Accepted by Seller!",
                                            fontWeight = FontWeight.Bold,
                                            color = ActivateGreen,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    if (isPaid) {
                                        Spacer(Modifier.height(4.dp))
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = Color(0xFFDCFCE7),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Default.Shield, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    "₹$offerPriceInt secured in SafePay Escrow",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Color(0xFF166534)
                                                )
                                            }
                                        }
                                    } else if (onPayOffer != null) {
                                        Spacer(Modifier.height(6.dp))
                                        Button(
                                            onClick = { onPayOffer(msg.offer_price) },
                                            colors = ButtonDefaults.buttonColors(containerColor = ActivateGreen),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.fillMaxWidth().height(34.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                        ) {
                                            Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Pay ₹$offerPriceInt with SafePay", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                            "rejected" -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "Offer Declined by Seller",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            "superseded" -> {
                                Text(
                                    "Superseded",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            else -> {
                                Text(
                                    "Waiting for seller to accept or decline...",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Regular Chat Bubble
        Surface(
            shape = if (isMine) {
                RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 4.dp)
            } else {
                RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 16.dp)
            },
            color = if (isMine) TerritoryAccent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.widthIn(max = 280.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(
                    text = msg.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = timeAgo(msg.created_at),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = if (isMine) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.align(Alignment.End)
                )
            }
        }
    }
}

private data class FormattedSystemMessage(
    val title: String,
    val description: String,
    val icon: ImageVector,
    val isSuccess: Boolean
)

@Composable
private fun SystemEventCard(
    rawMessage: String,
    isSeller: Boolean,
    createdAt: Double
) {
    val info = parseSystemMessage(rawMessage, isSeller)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (info.isSuccess) Color(0xFFF0FDF4) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            border = BorderStroke(1.dp, if (info.isSuccess) Color(0xFFBBF7D0) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.widthIn(max = 340.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        info.icon,
                        contentDescription = null,
                        tint = if (info.isSuccess) ActivateGreen else TerritoryAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        info.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (info.isSuccess) Color(0xFF166534) else MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(Modifier.height(4.dp))

                Text(
                    text = info.description,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = if (info.isSuccess) Color(0xFF15803D) else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 16.sp
                )

                Spacer(Modifier.height(4.dp))

                Text(
                    text = timeAgo(createdAt),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                )
            }
        }
    }
}

private fun parseSystemMessage(raw: String, isSeller: Boolean): FormattedSystemMessage {
    val clean = raw.trim()
    val amountMatch = Regex("""₹\s*(\d+)""").find(clean)?.groupValues?.get(1)
    val amtStr = if (amountMatch != null) "₹$amountMatch" else "agreed price"

    return when {
        clean.contains("accepted", ignoreCase = true) && clean.contains("offer", ignoreCase = true) -> {
            if (isSeller) {
                FormattedSystemMessage(
                    title = "Offer Accepted",
                    description = "You accepted the offer of $amtStr. Waiting for the buyer to complete payment.",
                    icon = Icons.Default.CheckCircle,
                    isSuccess = true
                )
            } else {
                FormattedSystemMessage(
                    title = "Offer Accepted",
                    description = "Your offer of $amtStr was accepted by the seller. Proceed to payment with SafePay to reserve the item.",
                    icon = Icons.Default.CheckCircle,
                    isSuccess = true
                )
            }
        }

        clean.contains("SafePay Protection", ignoreCase = true) || (clean.contains("payment", ignoreCase = true) && clean.contains("held", ignoreCase = true)) -> {
            if (isSeller) {
                FormattedSystemMessage(
                    title = "SafePay Protection Active",
                    description = "Buyer paid $amtStr. Payment is securely held in SafePay escrow. Coordinate meetup to hand over the item.",
                    icon = Icons.Default.Shield,
                    isSuccess = true
                )
            } else {
                FormattedSystemMessage(
                    title = "SafePay Protection Active",
                    description = "Your payment of $amtStr is securely held in SafePay escrow. Inspect the item in person before sharing your Handover OTP.",
                    icon = Icons.Default.Shield,
                    isSuccess = true
                )
            }
        }

        clean.contains("Handover", ignoreCase = true) && (clean.contains("OTP", ignoreCase = true) || clean.contains("code", ignoreCase = true)) && !clean.contains("verified", ignoreCase = true) && !clean.contains("complete", ignoreCase = true) -> {
            if (isSeller) {
                FormattedSystemMessage(
                    title = "Buyer Ready for Handover",
                    description = "Buyer has generated their 6-digit Handover OTP. After the buyer inspects the item, enter the code to verify delivery and claim your payment.",
                    icon = Icons.Default.Key,
                    isSuccess = true
                )
            } else {
                FormattedSystemMessage(
                    title = "Handover Code Ready",
                    description = "Your 6-digit Handover OTP is generated. Share this code with the seller only after inspecting and accepting the item in person.",
                    icon = Icons.Default.Key,
                    isSuccess = true
                )
            }
        }

        clean.contains("complete", ignoreCase = true) || clean.contains("verified", ignoreCase = true) || clean.contains("released", ignoreCase = true) -> {
            if (isSeller) {
                FormattedSystemMessage(
                    title = "Transaction Completed",
                    description = "Handover verified successfully. Your earnings of $amtStr will be credited to your bank account according to the payout schedule.",
                    icon = Icons.Default.Verified,
                    isSuccess = true
                )
            } else {
                FormattedSystemMessage(
                    title = "Transaction Completed",
                    description = "Handover OTP verified. You have received and accepted the item. SafePay transaction is complete.",
                    icon = Icons.Default.Verified,
                    isSuccess = true
                )
            }
        }

        clean.contains("dispute", ignoreCase = true) -> {
            FormattedSystemMessage(
                title = "Order Under Review",
                description = "A dispute has been raised. SafeResale Trust & Safety team is reviewing the transaction details.",
                icon = Icons.Default.Info,
                isSuccess = false
            )
        }

        else -> {
            FormattedSystemMessage(
                title = "SafeResale Notice",
                description = clean,
                icon = Icons.Default.Info,
                isSuccess = false
            )
        }
    }
}
