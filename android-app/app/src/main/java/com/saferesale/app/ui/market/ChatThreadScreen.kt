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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Verified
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
    var listingSellerId by remember { mutableStateOf<String?>(null) }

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
            val (msgs, _) = MarketplaceRepository.getMessages(token, listingId, page = 1, pageSize = 100)
            messages = msgs
            if (msgs.isNotEmpty() && currentUserId.isNullOrBlank()) {
                runCatching { MarketplaceRepository.profile(token) }.onSuccess { currentUserId = it.id }
            }
            runCatching { MarketplaceRepository.listing(token, listingId) }.onSuccess {
                listingTitle = it.title
                listingPrice = it.price
                listingSellerId = it.seller_id
            }
            if (listingTitle == null) {
                runCatching { MarketplaceRepository.getThreads(token) }.onSuccess { threads ->
                    threads.firstOrNull { it.listing_id == listingId }?.let {
                        listingTitle = it.listing?.title
                        listingPrice = it.listing?.price ?: 0.0
                        otherName = it.other_user?.name
                    }
                }
            }
            if (currentUserId == null) {
                runCatching { MarketplaceRepository.profile(token) }.onSuccess { currentUserId = it.id }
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
                    .onSuccess { (msgs, _) ->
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
                    }
            }
        }
    }

    Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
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

                    val displayName = otherName ?: messages.firstOrNull { it.sender_id != currentUserId }?.sender_id?.take(8) ?: "Seller / Buyer"
                    val initial = displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "U"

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
                            listingTitle ?: "Listing #${listingId.take(8)}",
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
                val escrowStatus = escrowOrder?.get("status")?.toString()?.lowercase()
                val heldAmount = (escrowOrder?.get("amount") as? Number)?.toInt() ?: 0
                val isBuyer = escrowOrder?.get("user_role") == "buyer" || (escrowOrder?.get("buyer_id")?.toString() == currentUserId)
                val deliveryOtp = escrowOrder?.get("delivery_otp")?.toString()
                var sellerOtpInput by remember { mutableStateOf("") }
                var otpLoading by remember { mutableStateOf(false) }
                var otpError by remember { mutableStateOf<String?>(null) }

                // SafePay Direct Action in Chat
                val isSellerOfListing = currentUserId != null && listingSellerId != null && currentUserId == listingSellerId
                if ((escrowStatus == null || escrowStatus == "pending" || escrowStatus == "cancelled") && !isSellerOfListing && listingPrice > 0) {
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
                                        "SafePay Protection",
                                        fontWeight = FontWeight.Bold,
                                        color = ActivateGreen,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "100% funds held safe until physical handover.",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                    color = Color(0xFF166534)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = { payWithSafePay(listingPrice) },
                                enabled = !escrowLoading && listingPrice > 0,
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
                                        "Pay ₹${listingPrice.toInt()}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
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
                                        "Once you meet the seller and verify the exact device, tap below to generate your 6-digit Handover OTP.",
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
                                                Text("Received & Confirmed Exact Product? Get OTP", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                } else {
                                    Surface(
                                        color = Color.White,
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.5.dp, ActivateGreen),
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                    ) {
                                        Column(
                                            Modifier.padding(14.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(Icons.Default.Key, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("SAFEPAY HANDOVER OTP", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, color = ActivateGreen)
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = Color(0xFFDCFCE7)
                                                ) {
                                                    Text(
                                                        "STEP 2 OF 4",
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color(0xFF166534)
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.height(10.dp))
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                deliveryOtp.forEach { digit ->
                                                    Surface(
                                                        shape = RoundedCornerShape(8.dp),
                                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                                        border = BorderStroke(1.dp, ActivateGreen.copy(alpha = 0.6f)),
                                                        modifier = Modifier.size(width = 36.dp, height = 44.dp)
                                                    ) {
                                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                            Text(
                                                                digit.toString(),
                                                                style = MaterialTheme.typography.titleLarge,
                                                                fontWeight = FontWeight.Black,
                                                                color = TerritoryAccent
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                "Share this 6-digit OTP with the seller ONLY after physical inspection!",
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                                color = Color(0xFF15803D),
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            } else {
                                // SELLER VIEW
                                Text(
                                    "Deliver item to buyer upon physical inspection. Ask the buyer for their 6-digit Delivery OTP to claim funds via SafePay:",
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
                                                Text("Verify & Claim", fontWeight = FontWeight.Bold, fontSize = 11.sp)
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
                } else if (escrowStatus == "released") {
                    Surface(
                        color = Color(0xFFF0FDF4),
                        border = BorderStroke(1.dp, Color(0xFF86EFAC)),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Verified, contentDescription = null, tint = ActivateGreen, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("SafePay Complete! ₹$heldAmount released to seller", fontWeight = FontWeight.Bold, color = ActivateGreen, style = MaterialTheme.typography.labelMedium)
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
                                val msgToSend = if (offer != null) "Offer: ₹$offer. $text".trim() else text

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
                    items(messages, key = { it.id }) { msg ->
                        val isMine = msg.sender_id == currentUserId
                        ModernMessageBubble(msg = msg, isMine = isMine, onPayOffer = { amt -> payWithSafePay(amt) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ModernMessageBubble(msg: ChatMessage, isMine: Boolean, onPayOffer: ((Double) -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        if (msg.offer_price != null) {
            // Highlighted Offer Card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isMine) TerritoryAccent.copy(alpha = 0.15f) else ActivateGreen.copy(alpha = 0.15f),
                border = BorderStroke(1.dp, if (isMine) TerritoryAccent else ActivateGreen),
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .widthIn(max = 280.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.LocalOffer,
                        contentDescription = null,
                        tint = if (isMine) TerritoryAccent else ActivateGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            if (isMine) "Offer Sent" else "Offer Received",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isMine) TerritoryAccent else ActivateGreen
                        )
                        Text(
                            "₹${msg.offer_price.toInt()}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isMine) TerritoryAccent else ActivateGreen
                        )
                    }
                }
                if (!isMine && onPayOffer != null) {
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { onPayOffer(msg.offer_price) },
                        colors = ButtonDefaults.buttonColors(containerColor = ActivateGreen),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).height(32.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pay ₹${msg.offer_price.toInt()} with SafePay", fontSize = 11.sp, fontWeight = FontWeight.Bold)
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