package com.saferesale.app.ui.market

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Verified
import com.saferesale.app.ui.theme.ActivateGreen
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.saferesale.app.ui.theme.BrandInk
import com.saferesale.app.ui.theme.BrandLime
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saferesale.app.data.marketplace.MarketplaceRepository
import com.saferesale.app.domain.model.ChatThread
import com.saferesale.app.ui.theme.TerritoryAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    token: String?,
    onStartCheck: () -> Unit,
    onOpenThread: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var threads by remember { mutableStateOf<List<ChatThread>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var selectedFilter by remember { mutableStateOf<String?>("all") } // "all", "buying", "selling"

    suspend fun load() {
        try {
            if (token.isNullOrBlank()) {
                error = "Sign in to view your conversations"
                loading = false
                refreshing = false
                return
            }
            val data = MarketplaceRepository.getThreads(token)
            threads = data
            error = null
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = e.message ?: "Could not load conversations"
        } finally {
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(token, tick) { load() }

    // Poll every 5s for realtime updates
    LaunchedEffect(token) {
        while (isActive) {
            delay(5000)
            if (!token.isNullOrBlank()) {
                runCatching { MarketplaceRepository.getThreads(token) }
                    .onSuccess { threads = it }
            }
        }
    }

    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val filteredThreads = remember(threads, selectedFilter, query) {
        when (selectedFilter) {
            "buying" -> threads.filter { it.role != "selling" }
            "selling" -> threads.filter { it.role == "selling" }
            else -> threads
        }.filter { thread ->
            query.isBlank() || listOf(thread.other_user?.name, thread.listing?.title, thread.last_message)
                .any { it?.contains(query.trim(), ignoreCase = true) == true }
        }
    }

    Scaffold(
        topBar = {
            Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Messages", Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
                    IconButton(onClick = { searching = !searching; query = "" },
                        modifier = Modifier.background(BrandInk, CircleShape)) {
                        Icon(if (searching) Icons.Default.Close else Icons.Default.Search,
                            if (searching) "Close search" else "Search chats", tint = BrandLime)
                    }
                }
                if (searching) OutlinedTextField(value = query, onValueChange = { query = it },
                    placeholder = { Text("Search chats and listings") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
                Row(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(20.dp))
                    .background(BrandInk).padding(5.dp)) {
                    listOf("all" to "All", "buying" to "Buying", "selling" to "Selling").forEach { (key, label) ->
                        val selected = selectedFilter == key
                        val count = threads.filter { key == "all" || it.role == key }.sumOf { it.unread }
                        Surface(onClick = { selectedFilter = key }, modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp), color = if (selected) BrandLime else BrandInk) {
                            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                Text(if (count > 0) "$label  $count" else label, style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) BrandInk else Color.White)
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { refreshing = true; tick++ },
            modifier = modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                loading && threads.isEmpty() -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(5) { Box(Modifier.fillMaxWidth().height(88.dp).clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant).shimmer()) }
                }

                error != null && threads.isEmpty() -> Box(
                    Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Unable to load chats", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text(error ?: "Error", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = { loading = true; tick++ },
                                colors = ButtonDefaults.buttonColors(containerColor = TerritoryAccent)
                            ) {
                                Text("Retry")
                            }
                        }
                    }
                }

                filteredThreads.isEmpty() -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    item {
                        Spacer(Modifier.height(36.dp))
                        Box(Modifier.size(130.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Forum, null, Modifier.size(110.dp), tint = BrandInk)
                            Icon(Icons.AutoMirrored.Filled.Chat, null, Modifier.size(72.dp)
                                .align(Alignment.BottomEnd), tint = BrandLime)
                        }
                        Spacer(Modifier.height(22.dp))
                        Text(when {
                            query.isNotBlank() -> "No matches"
                            threads.isEmpty() -> "Your inbox is ready"
                            else -> "No $selectedFilter chats"
                        }, style = MaterialTheme.typography.headlineSmall)
                        Text(if (query.isNotBlank()) "Try another name or listing." else "Ask a seller a question or make an offer from a listing.",
                            Modifier.padding(horizontal = 36.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Button(onClick = { if (query.isNotBlank()) query = "" else onStartCheck() },
                            modifier = Modifier.padding(top = 8.dp).heightIn(min = 52.dp)) {
                            Text(if (query.isNotBlank()) "Clear search" else "Explore listings")
                        }
                    }
                }

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    filteredThreads.groupBy { it.role }.forEach { (role, conversations) ->
                        if (selectedFilter == "all") item(key = "section-$role") {
                            Text(if (role == "selling") "Selling" else "Buying",
                                Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.titleLarge)
                        }
                        items(conversations, key = { it.thread_id }) { thread ->
                            val peer = thread.other_user?.id.orEmpty()
                            ModernThreadCard(token = token, thread = thread, onClick = { onOpenThread(thread.listing_id, peer) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModernThreadCard(token: String?, thread: ChatThread, onClick: () -> Unit) {
    val unread = thread.unread > 0
    val isSeller = thread.role == "selling"

    val name = thread.other_user?.name?.takeIf { it.isNotBlank() } ?: if (isSeller) "Buyer" else "Seller"
    Surface(onClick = onClick, enabled = !thread.other_user?.id.isNullOrBlank(), shape = RoundedCornerShape(22.dp),
        color = if (unread) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChatProductPhoto(token, thread.listing_id, name.take(1), Modifier.size(62.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                    Text(timeAgo(thread.updated_at.takeIf { it != 0.0 } ?: thread.last_message_at),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val title = thread.listing?.title?.ifBlank { "Listing" } ?: "Listing"
                Text(if (thread.readOnly) "Sold  \u00b7  $title" else title,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(thread.last_message, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium, fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (unread) Badge(containerColor = BrandInk, contentColor = BrandLime) { Text(thread.unread.toString()) }
                }
            }
        }
    }
}

@Composable
internal fun ChatProductPhoto(token: String?, listingId: String, initial: String, modifier: Modifier) {
    val key by produceState<String?>(null, token, listingId) {
        value = listingCoverKey(token, listingId)
    }
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(BrandInk), contentAlignment = Alignment.Center) {
        Text(initial.uppercase(), color = BrandLime, style = MaterialTheme.typography.titleMedium)
        key?.let {
            coil.compose.AsyncImage(model = imageUrl(it), contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}
