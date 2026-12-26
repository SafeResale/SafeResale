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
import androidx.compose.material.icons.filled.Lock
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
import com.saferesale.app.ui.theme.BrandInk
import com.saferesale.app.ui.theme.BrandLime
import com.saferesale.app.ui.components.InkPanel
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatThreadScreen(
    token: String?,
    listingId: String,
    peer: String? = null,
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
    if (error == UPDATE_CHECKOUT) CheckoutUpdateDialog { error = null }
    var blocked by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }

    val listState = rememberLazyListState()
    val activity = LocalContext.current as? Activity
    var escrowOrder by remember { mutableStateOf<Map<String, Any>?>(null) }
    var escrowReady by remember(listingId, peer, token) { mutableStateOf(false) }
    var escrowLoading by remember { mutableStateOf(false) }
    var listingPrice by remember { mutableDoubleStateOf(0.0) }
    var acceptedOfferPrice by remember { mutableStateOf<Double?>(null) }
    var listingSellerId by remember { mutableStateOf<String?>(null) }
    val escrowStatus = escrowOrder?.get("status")?.toString()?.lowercase()
    var readOnly by remember(listingId, peer, token) { mutableStateOf(false) }
    val messagingDisabled = readOnly || escrowStatus == "released"

    fun handleChatFailure(e: Throwable): Boolean {
        if (e is kotlinx.coroutines.CancellationException) throw e
        if ((e as? retrofit2.HttpException)?.code() != 410) return false
        readOnly = true
        return true
    }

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

    var escrowFailed by remember { mutableStateOf(false) }
    fun refreshEscrow() {
        if (!token.isNullOrBlank()) {
            scope.launch {
                escrowFailed = false
                try {
                    val order = MarketplaceRepository.fetchListingEscrow(token, listingId)
                    escrowOrder = order?.takeIf {
                        peer == null || it["user_role"] == "buyer" || it["buyer_id"]?.toString() == peer
                    }
                    escrowReady = true
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    escrowReady = false
                    escrowFailed = true
                }
            }
        }
    }

    LaunchedEffect(listingId, peer, token) {
        refreshEscrow()
    }

    suspend fun load() {
        if (token.isNullOrBlank()) return
        try {
            val result = MarketplaceRepository.getMessages(token, listingId, page = 1, pageSize = 100, withUser = peer)
            if (result.readOnly) readOnly = true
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
            acceptedOfferPrice = result.acceptedOfferPrice?.takeIf { it > 0.0 }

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
                    threads.firstOrNull { it.listing_id == listingId && (peer == null || peer == it.other_user?.id) }?.let {
                        if (listingTitle.isNullOrBlank()) listingTitle = it.listing?.title
                        if (listingPrice <= 0.0) listingPrice = it.listing?.price ?: 0.0
                        if (otherName.isNullOrBlank()) otherName = it.other_user?.name
                    }
                }
            }
            error = null
        } catch (e: Exception) {
            if (handleChatFailure(e)) return
            val msg = e.message ?: "Could not load messages"
            if (msg.contains("blocked", ignoreCase = true) || msg.contains("403")) blocked = true
            error = msg
        } finally {
            loading = false
        }
    }

    fun payWithSafePay(amount: Double) {
        if (escrowLoading || activity == null || token.isNullOrBlank()) return
        val currentEscrowStatus = escrowOrder?.get("status")?.toString()?.lowercase()
        if (currentEscrowStatus in listOf("held", "in_review", "released")) {
            refreshEscrow()
            return
        }
        escrowLoading = true
        scope.launch {
            try {
                val res = MarketplaceRepository.createEscrowOrder(token, listingId, acceptedOfferPrice)
                check((res["amount"] as? Number)?.toDouble() == amount) {
                    "Price changed. Reopen chat to see the latest price."
                }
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
                error = demoCheckoutError(e)
            }
        }
    }

    fun acceptOffer(messageId: String) {
        if (token.isNullOrBlank()) return
        scope.launch {
            try {
                val accepted = MarketplaceRepository.acceptOffer(token, messageId)
                acceptedOfferPrice = (accepted["accepted_offer_price"] as? Number)?.toDouble()
                    ?: messages.firstOrNull { it.id == messageId }?.offer_price
                load()
            } catch (e: Exception) {
                if (handleChatFailure(e)) return@launch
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
                if (handleChatFailure(e)) return@launch
                error = e.message ?: "Failed to decline offer"
            }
        }
    }

    LaunchedEffect(listingId, peer, token) {
        runCatching { MarketplaceRepository.profile(token) }.onSuccess { currentUserId = it.id }
        load()
    }

    var activityOpen by remember { mutableStateOf(false) }
    val conversation = remember(messages) { messages.filterNot { it.type == "system" } }
    val events = remember(messages) { messages.filter { it.type == "system" }.asReversed() }

    // Auto-scroll to bottom on new message
    LaunchedEffect(conversation.lastOrNull()?.id) {
        if (conversation.isNotEmpty()) {
            listState.animateScrollToItem(conversation.lastIndex)
        }
    }

    // Keep the final history on screen without polling a completed conversation.
    LaunchedEffect(listingId, peer, token, readOnly) {
        if (readOnly) return@LaunchedEffect
        while (isActive) {
            delay(3000)
            if (!token.isNullOrBlank() && !blocked) {
                runCatching { MarketplaceRepository.getMessages(token, listingId, page = 1, pageSize = 100, withUser = peer) }
                    .onFailure { handleChatFailure(it) }
                    .onSuccess { result ->
                        if (result.readOnly) readOnly = true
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
                        if (msgs != messages) {
                            messages = msgs
                            refreshEscrow()
                        }
                        if (!result.otherUserName.isNullOrBlank() && otherName == null) {
                            otherName = result.otherUserName
                        }
                        acceptedOfferPrice = result.acceptedOfferPrice?.takeIf { it > 0.0 }
                    }
            }
        }
    }

    val isSellerOfListing = currentUserId != null && listingSellerId != null && currentUserId == listingSellerId
    var handoverOpen by remember { mutableStateOf(false) }
    val canTrade = !messagingDisabled && escrowReady && !loading && !blocked && currentUserId != null && listingSellerId != null &&
        escrowStatus in listOf(null, "pending", "cancelled")
    val offerClosed = acceptedOfferPrice != null || messages.any { it.offer_status == "accepted" }
    val canOffer = canTrade && !isSellerOfListing && !offerClosed && !escrowLoading
    LaunchedEffect(canOffer) {
        if (!canOffer) {
            showOffer = false
            offerText = ""
        }
    }
    val defaultRoleName = if (isSellerOfListing) "Buyer" else "Seller"
    val displayName = otherName?.takeIf { it.isNotBlank() && !it.startsWith("Listing #") } ?: defaultRoleName
    val initial = displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "U"

    var safetyOpen by remember { mutableStateOf(false) }
    if (safetyOpen) AlertDialog(
        onDismissRequest = { safetyOpen = false },
        icon = { Icon(Icons.Default.Security, null) },
        title = { Text("Chat safely") },
        text = { Text("Keep personal details private. Never share passwords, bank details or codes in chat. Give the handover code only in person after inspecting the item.") },
        confirmButton = { TextButton(onClick = { safetyOpen = false }) { Text("Got it") } }
    )
    Scaffold(
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                        ChatProductPhoto(token, listingId, initial, Modifier.size(46.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(listingTitle ?: "Listing", style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (events.isNotEmpty()) TextButton(onClick = { activityOpen = true }) {
                            Text("Activity", style = MaterialTheme.typography.labelLarge)
                        }
                        IconButton(onClick = { safetyOpen = true }) { Icon(Icons.Default.Security, "Chat safety tips") }
                    }

                    if (messagingDisabled) {
                        // The read-only footer replaces transaction actions.
                    } else if (escrowFailed) {
                        OrderStrip("SafePay unavailable", "Check your connection") {
                            TextButton(onClick = { refreshEscrow() }) { Text("Retry") }
                        }
                    } else if (escrowStatus == "held" && escrowOrder?.get("handover_at") != null) {
                        OrderStrip("Payment held", if (isBuyer) "Review your purchase" else "Waiting for buyer review") {
                            if (isBuyer) TextButton(onClick = { handoverOpen = true }) { Text("Review item") }
                        }
                    } else ChatOrderBar(
                        escrowStatus, heldAmount, isBuyer, canTrade, isSellerOfListing,
                        acceptedOfferPrice, listingPrice, escrowLoading,
                        onHandover = { handoverOpen = true }, onPay = ::payWithSafePay
                    )
                }
            }
        },
        bottomBar = {
            if (messagingDisabled) {
                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column {
                            Text("Item sold", style = MaterialTheme.typography.titleSmall)
                            Text("You can still read this chat. Messages and offers are disabled.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else if (!loading) Surface(
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                shadowElevation = 3.dp,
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
                            "Never share codes or bank details in chat.",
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
                        if (canOffer) IconButton(
                            onClick = {
                                if (showOffer) offerText = ""
                                showOffer = !showOffer
                            },
                            enabled = !blocked && !sending,
                            modifier = Modifier.size(48.dp).background(if (showOffer) BrandLime else MaterialTheme.colorScheme.surfaceVariant, CircleShape)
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
                            placeholder = { Text(if (blocked) "User blocked" else "Message…") },
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                unfocusedBorderColor = Color.Transparent),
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
                                val offer = if (showOffer && canOffer) offerText.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 && it <= 10_000_000 } else null
                                if (showOffer && offer == null) {
                                    error = "Enter an offer between ₹1 and ₹1,00,00,000"
                                    return@Surface
                                }
                                val msgToSend = if (offer != null) "Offer: ₹${offer.toInt()}. $text".trim() else text

                                sending = true
                                error = null
                                scope.launch {
                                    try {
                                        MarketplaceRepository.sendMessage(token, listingId, msgToSend, offer, recipientId = peer)
                                        input = ""
                                        offerText = ""
                                        showOffer = false
                                        load()
                                    } catch (e: Exception) {
                                        if (handleChatFailure(e)) return@launch
                                        if (offer != null && (e as? retrofit2.HttpException)?.code() == 409) {
                                            load()
                                            error = if (acceptedOfferPrice != null) "An offer has already been accepted."
                                                else "This offer could not be sent. Check the listing and try again."
                                            return@launch
                                        }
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
                            modifier = Modifier.size(50.dp)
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
                                        tint = if (input.isNotBlank() || offerText.isNotBlank()) BrandLime else MaterialTheme.colorScheme.onSurfaceVariant,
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
                loading -> Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    repeat(6) { index ->
                        Box(Modifier.align(if (index % 2 == 0) Alignment.Start else Alignment.End)
                            .fillMaxWidth(if (index % 3 == 0) .52f else .68f).height(52.dp)
                            .clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant).shimmer())
                    }
                }

                conversation.isEmpty() -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Box(Modifier.size(70.dp).clip(CircleShape).background(BrandInk), contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(30.dp), tint = BrandLime)
                    }
                    Text(if (messagingDisabled) "No messages" else if (blocked) "Chat unavailable" else "Start a conversation", Modifier.padding(top = 16.dp),
                        style = MaterialTheme.typography.headlineSmall)
                    if (!messagingDisabled && !blocked && input.isBlank() && !showOffer) {
                        Text("Tap to draft a message", Modifier.padding(top = 6.dp, bottom = 12.dp),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val prompts = if (isSellerOfListing) listOf("Yes, it’s still available.", "When would you like to meet?")
                            else listOf("Is this still available?", "Can I inspect it before buying?", "Is the price negotiable?")
                        prompts.forEach { prompt ->
                            Surface(onClick = { input = prompt }, shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(vertical = 4.dp)) {
                                Text(prompt, Modifier.padding(horizontal = 16.dp, vertical = 14.dp), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {

                    items(conversation, key = { it.id }) { msg ->
                        val isMine = msg.sender_id == currentUserId
                        ModernMessageBubble(
                            msg = msg,
                            isMine = isMine,
                            isSeller = isSellerOfListing,
                            canRespond = canTrade && !offerClosed,
                            onAcceptOffer = { mid -> acceptOffer(mid) },
                            onRejectOffer = { mid -> rejectOffer(mid) },
                        )
                    }
                }
            }
        }
    }

    if (!messagingDisabled && handoverOpen && escrowStatus == "held" && escrowOrder?.get("handover_at") != null) {
        if (isBuyer) BuyerReviewDialog(
            dismiss = { handoverOpen = false },
            report = { handoverOpen = false; showDisputeDialog = true }
        ) { rating, comment ->
            val id = requireNotNull(escrowOrder?.get("_id")).toString()
            val result = MarketplaceRepository.confirmEscrowReceived(token, id, rating, comment)
            readOnly = true
            handoverOpen = false
            escrowOrder = result["escrow"] as? Map<String, Any>
            // Fetch the receipt in the screen scope, which survives dialog dismissal.
            scope.launch { load() }
        }
    } else if (!messagingDisabled && handoverOpen && escrowStatus == "held") {
        ModalBottomSheet(onDismissRequest = { handoverOpen = false }) {
            Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(12.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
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
                                        colors = ButtonDefaults.buttonColors(containerColor = TerritoryAccent),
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
                                                Text("Get handover code", fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
                                                    "Share this code only in person after inspection. Never send it in chat or by phone.",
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
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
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
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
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
                                                    handoverOpen = false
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
                                        colors = ButtonDefaults.buttonColors(containerColor = TerritoryAccent),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.height(46.dp)
                                    ) {
                                        if (otpLoading) {
                                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        } else {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Verify", fontWeight = FontWeight.Bold, fontSize = 11.sp)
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
            }
        }
    }
    LaunchedEffect(escrowStatus, messagingDisabled) {
        if (messagingDisabled || escrowStatus != "held") {
            handoverOpen = false
            showDisputeDialog = false
            sellerOtpInput = ""
            otpError = null
        }
    }

    if (activityOpen) ModalBottomSheet(onDismissRequest = { activityOpen = false }) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text("Order activity", style = MaterialTheme.typography.headlineSmall)
                Text(listingTitle.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            }
            items(events, key = { it.id }) { event ->
                SystemEventCard(rawMessage = event.message, isSeller = isSellerOfListing, createdAt = event.created_at)
            }
        }
    }

    // Dispute Modal Dialog
    if (showDisputeDialog && escrowStatus == "held") {
        var disputeError by remember { mutableStateOf<String?>(null) }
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
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    disputeError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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
                                disputeError = e.message ?: "Failed to submit dispute"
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
internal fun ChatOrderBar(
    escrowStatus: String?,
    heldAmount: Int,
    isBuyer: Boolean,
    canTrade: Boolean,
    isSellerOfListing: Boolean,
    acceptedOfferPrice: Double?,
    listingPrice: Double,
    escrowLoading: Boolean,
    onHandover: () -> Unit,
    onPay: (Double) -> Unit,
) {
    val amount = acceptedOfferPrice ?: listingPrice
    when {
        escrowStatus == "held" -> OrderStrip("SafePay held", formatPrice(heldAmount.toDouble())) {
            TextButton(onClick = { onHandover() }) {
                Text(if (isBuyer) "Inspect or report" else "Verify handover")
            }
        }
        escrowStatus == "in_review" -> OrderStrip("Dispute under review", "Payment on hold")
        escrowStatus == "released" -> OrderStrip("Handover complete", "Demo order closed")
        canTrade && !isSellerOfListing && amount > 0 -> OrderStrip(
            if (acceptedOfferPrice == null) "SafePay" else "Offer accepted",
            "Test mode · No real payment"
        ) {
            Button(onClick = { onPay(amount) }, enabled = !escrowLoading,
                colors = ButtonDefaults.buttonColors(containerColor = BrandInk, contentColor = BrandLime)) {
                Text(if (escrowLoading) "Opening…" else "Pay ${formatPrice(amount)}")
            }
        }
        canTrade && isSellerOfListing && acceptedOfferPrice != null ->
            OrderStrip("Offer accepted", "Awaiting payment")
    }
}

@Composable
private fun OrderStrip(title: String, detail: String, action: @Composable () -> Unit = {}) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.Shield, null, Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge)
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
            action()
        }
    }
}

@Composable
internal fun ModernMessageBubble(
    msg: ChatMessage,
    isMine: Boolean,
    isSeller: Boolean,
    canRespond: Boolean,
    onAcceptOffer: ((String) -> Unit)? = null,
    onRejectOffer: ((String) -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
    ) {
        if (msg.offer_price != null) {
            val status = msg.offer_status ?: "pending"
            val label = when (status) {
                "accepted" -> "Accepted"
                "rejected" -> "Declined"
                "superseded" -> "Replaced"
                "pending" -> if (canRespond) "Pending" else "Closed"
                else -> "Closed"
            }
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.widthIn(max = 280.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.LocalOffer, null, Modifier.size(16.dp))
                        Text(if (isMine) "Your offer" else "Offer", style = MaterialTheme.typography.labelLarge)
                        Text("·  $label", style = MaterialTheme.typography.labelMedium)
                    }
                    Text(formatPrice(msg.offer_price), style = MaterialTheme.typography.titleLarge)
                    if (status == "pending" && canRespond && isSeller && !isMine) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onRejectOffer?.invoke(msg.id) }) { Text("Decline") }
                            Button(onClick = { onAcceptOffer?.invoke(msg.id) }) { Text("Accept") }
                        }
                    }
                    Text(timeAgo(msg.created_at), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // The offer card already displays the amount. Keep only the sender's note.
        val note = msg.offer_price?.let { amount ->
            msg.message.removePrefix("Offer: ₹${amount.toInt()}.").trim()
        } ?: msg.message
        if (note.isBlank()) return@Column
        Surface(
            shape = if (isMine) {
                RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 16.dp, bottomEnd = 4.dp)
            } else {
                RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 4.dp, bottomEnd = 16.dp)
            },
            color = if (isMine) com.saferesale.app.ui.theme.BrandLime else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 280.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isMine) TerritoryAccent else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = timeAgo(msg.created_at),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = if (isMine) TerritoryAccent.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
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
            color = if (info.isSuccess) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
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
                        color = if (info.isSuccess) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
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
                    description = "Buyer has generated their 6-digit Handover OTP. After the buyer inspects the item, enter the code to record delivery. The buyer must then review the item.",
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
                    description = "Handover verified successfully. Check Bank Account & Payouts for your demo earnings. No money was transferred.",
                    icon = Icons.Default.Verified,
                    isSuccess = true
                )
            } else {
                FormattedSystemMessage(
                    title = "Transaction Completed",
                    description = "You have confirmed receipt. SafePay transaction is complete.",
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
