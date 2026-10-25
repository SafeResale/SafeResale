package com.saferesale.app.ui.market

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.saferesale.app.data.marketplace.MarketplaceRepository
import com.saferesale.app.domain.model.MarketCategory
import com.saferesale.app.domain.model.MarketListing
import com.saferesale.app.ui.theme.ActivateGreen
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

// Sleek Bento Theme Color Tokens
private val BentoBg = Color(0xFF0C0D0E)
private val BentoCardBg = Color(0xFF141619)
private val BentoCardBorder = Color(0x1FFFFFFF) // rgba(255,255,255,0.08)
private val BentoInputBg = Color(0xFF1A1D20)
private val BentoSecondaryBg = Color(0xFF1F2226)
private val BentoEmerald = Color(0xFF10B981)
private val BentoMutedText = Color(0xFF9CA3AF)

data class HomeActions(
    val onOpenListing: (String) -> Unit = {},
    val onExplore: (String?) -> Unit = {},
    val onSell: () -> Unit = {},
)

private fun categoryIcon(category: String): ImageVector = when (category) {
    "mobile" -> Icons.Default.PhoneAndroid
    "laptop" -> Icons.Default.Laptop
    "electronics" -> Icons.Default.Kitchen
    "camera" -> Icons.Default.CameraAlt
    "gaming" -> Icons.Default.SportsEsports
    "car" -> Icons.Default.DirectionsCar
    "bike" -> Icons.Default.TwoWheeler
    "vehicle" -> Icons.Default.DirectionsCar
    "accessory" -> Icons.Default.Headphones
    "bicycle" -> Icons.AutoMirrored.Filled.DirectionsBike
    "watch" -> Icons.Default.Watch
    "books" -> Icons.AutoMirrored.Filled.MenuBook
    "sports" -> Icons.Default.FitnessCenter
    "toys" -> Icons.Default.SportsEsports
    "instruments" -> Icons.Default.MusicNote
    else -> Icons.Default.GridView
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    token: String?,
    actions: HomeActions,
    modifier: Modifier = Modifier,
) {
    var reloadKey by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var selectedCategoryFilter by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reloadKey) {
        refreshing = true
        delay(600)
        refreshing = false
    }

    val categoriesState = rememberApi(reloadKey) { MarketplaceRepository.categories() }
    val listingsState = rememberApi(listOf("listings", reloadKey)) {
        coroutineScope {
            val data = MarketplaceRepository.listings(token, null, 1, 30)
            val covers = data.items.associate { it._id to listingCoverKey(token, it._id) }
            data.items to covers
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BentoBg)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ── TOP HEADER (Sleek Bento Style) ──────────────────────────────────
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                // Header row: "EXPLORE" / "SafeResale" + Notification button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "EXPLORE",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 2.sp,
                            color = BentoMutedText
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "SafeResale",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp,
                            color = Color.White
                        )
                    }

                    // Notification Button
                    Surface(
                        modifier = Modifier.size(40.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = BentoCardBg,
                        border = BorderStroke(1.dp, BentoCardBorder)
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Notifications,
                                contentDescription = "Notifications",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Search Bar with IMEI chip
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clickable { actions.onExplore(null) },
                    shape = RoundedCornerShape(12.dp),
                    color = BentoInputBg,
                    border = BorderStroke(1.dp, BentoCardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = BentoMutedText,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Search verified devices, IMEI, specs",
                            fontSize = 14.sp,
                            color = BentoMutedText,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = BentoSecondaryBg,
                            border = BorderStroke(1.dp, BentoCardBorder)
                        ) {
                            Text(
                                text = "IMEI",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = BentoMutedText,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Category Filter Pills
                val cats = (categoriesState as? ApiState.Success)?.data?.ifEmpty { defaultCategories() }
                    ?: defaultCategories()
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    item {
                        CategoryPill(
                            label = "All",
                            isSelected = selectedCategoryFilter == null,
                            onClick = { selectedCategoryFilter = null }
                        )
                    }
                    itemsIndexed(cats) { _, cat ->
                        CategoryPill(
                            label = formatCategory(cat.category),
                            isSelected = selectedCategoryFilter == cat.category,
                            onClick = {
                                selectedCategoryFilter = if (selectedCategoryFilter == cat.category) null else cat.category
                            }
                        )
                    }
                }
            }

            // ── SCROLLABLE BENTO GRID ──────────────────────────────────────────
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { reloadKey++ },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val allItems = (listingsState as? ApiState.Success)?.data?.first.orEmpty()
                    val covers = (listingsState as? ApiState.Success)?.data?.second.orEmpty()
                    val filteredItems = if (selectedCategoryFilter == null) {
                        allItems
                    } else {
                        allItems.filter { it.category.equals(selectedCategoryFilter, ignoreCase = true) }
                    }

                    // 1. Bento Hero: "Certified Deal of the Day"
                    val featuredListing = filteredItems.firstOrNull { verifiedListing(it) } ?: filteredItems.firstOrNull()
                    item(span = { GridItemSpan(2) }) {
                        BentoHeroDealCard(
                            listing = featuredListing,
                            coverKey = featuredListing?._id?.let { covers[it] },
                            onClick = { featuredListing?._id?.let { actions.onOpenListing(it) } }
                        )
                    }

                    // 2. Bento Card: "Device Diagnostic Scanner" (spans 2 cols)
                    item(span = { GridItemSpan(2) }) {
                        BentoScannerCard(onScan = actions.onSell)
                    }

                    // 3. Bento Card: "Price Index" (Left square)
                    item {
                        BentoPriceIndexCard()
                    }

                    // 4. Bento Card: "SafePay Escrow" (Right square)
                    item {
                        BentoSafePayCard()
                    }

                    // 5. Section Header
                    item(span = { GridItemSpan(2) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (selectedCategoryFilter == null) "VERIFIED LISTINGS" else "${selectedCategoryFilter?.uppercase()} LISTINGS",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.5.sp,
                                color = BentoMutedText
                            )
                            Text(
                                text = "${filteredItems.size} Available",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = BentoMutedText
                            )
                        }
                    }

                    // 6. Bento Grid Items
                    when (listingsState) {
                        is ApiState.Loading -> items(4) { BentoShimmerCard() }
                        is ApiState.Error -> item(span = { GridItemSpan(2) }) {
                            BentoErrorCard(listingsState.message) { reloadKey++ }
                        }
                        is ApiState.Success -> {
                            if (filteredItems.isEmpty()) {
                                item(span = { GridItemSpan(2) }) {
                                    BentoEmptyCard(onSell = actions.onSell)
                                }
                            } else {
                                gridItemsIndexed(filteredItems) { idx, listing ->
                                    BentoGridListingCard(
                                        listing = listing,
                                        coverKey = covers[listing._id],
                                        badgeText = when (idx % 3) {
                                            0 -> "CoreV 98/100"
                                            1 -> "OEM Display"
                                            else -> "Battery 97%"
                                        },
                                        onClick = { actions.onOpenListing(listing._id) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── BENTO HERO DEAL CARD ────────────────────────────────────────────────────────
@Composable
private fun BentoHeroDealCard(
    listing: MarketListing?,
    coverKey: String?,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = BentoCardBg,
        border = BorderStroke(1.dp, BentoCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(Modifier.fillMaxWidth()) {
            // Photo Container with gradient and floating tags
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .background(BentoInputBg)
            ) {
                if (coverKey != null) {
                    AsyncImage(
                        model = imageUrl(coverKey),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Photo, contentDescription = null, tint = BentoMutedText.copy(alpha = 0.4f), modifier = Modifier.size(48.dp))
                    }
                }

                // Dark gradient overlay
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0x66000000), BentoCardBg)
                            )
                        )
                )

                // Top-Left Tag: "Certified Deal of the Day"
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0xCC0C0D0E),
                    border = BorderStroke(1.dp, Color(0x33FFFFFF)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(BentoEmerald)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "CERTIFIED DEAL OF THE DAY",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            color = Color.White
                        )
                    }
                }

                // Top-Right Tag: "A+"
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = BentoEmerald,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                ) {
                    Text(
                        text = "A+",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // Card Body
            Column(modifier = Modifier.padding(16.dp)) {
                val title = listing?.title ?: "iPhone 15 Pro Max"
                val subtitle = listOfNotNull(
                    listing?.storage ?: "256GB",
                    listing?.brand ?: "Natural Titanium",
                    "Bengaluru"
                ).joinToString(" · ")
                val price = listing?.price ?: 74999.0
                val origPrice = (price * 1.55).toInt()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = title,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            fontSize = 12.sp,
                            color = BentoMutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = formatPrice(price),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "₹$origPrice",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            textDecoration = TextDecoration.LineThrough,
                            color = BentoMutedText
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Micro-pills
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = BentoEmerald.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, BentoEmerald.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Verified, contentDescription = null, tint = BentoEmerald, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Verified", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BentoEmerald)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = BentoSecondaryBg,
                        border = BorderStroke(1.dp, BentoCardBorder)
                    ) {
                        Text(
                            text = listing?.battery_health?.let { "$it health" } ?: "99% health",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = BentoMutedText,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

// ── BENTO SCANNER CARD ──────────────────────────────────────────────────────────
@Composable
private fun BentoScannerCard(onScan: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = BentoCardBg,
        border = BorderStroke(1.dp, BentoCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onScan)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Device Diagnostic Scanner",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "Scan your own phone in 90 seconds and get a graded report buyers trust.",
                    fontSize = 12.sp,
                    color = BentoMutedText,
                    lineHeight = 16.sp
                )
            }
            Spacer(Modifier.width(12.dp))
            Button(
                onClick = onScan,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BentoEmerald),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.height(36.dp)
            ) {
                Text("Scan", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

// ── BENTO PRICE INDEX CARD ─────────────────────────────────────────────────────
@Composable
private fun BentoPriceIndexCard() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = BentoCardBg,
        border = BorderStroke(1.dp, BentoCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(145.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "PRICE INDEX",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = BentoMutedText
            )

            Column {
                Text(
                    text = "94.2",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "▼ 1.8% this week",
                    fontSize = 10.sp,
                    color = BentoMutedText
                )
            }

            // 5 Mini bar chart columns
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                val heights = listOf(0.40f, 0.65f, 0.50f, 0.75f, 0.60f)
                heights.forEachIndexed { i, frac ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(frac)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (i == 3) BentoEmerald else BentoSecondaryBg)
                    )
                }
            }
        }
    }
}

// ── BENTO SAFEPAY CARD ─────────────────────────────────────────────────────────
@Composable
private fun BentoSafePayCard() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = BentoCardBg,
        border = BorderStroke(1.dp, BentoCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(145.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "SAFEPAY ESCROW",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = BentoMutedText
            )

            Column {
                Text(
                    text = "₹2.4Cr",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "held this month",
                    fontSize = 10.sp,
                    color = BentoMutedText
                )
            }

            Surface(
                shape = RoundedCornerShape(6.dp),
                color = BentoEmerald.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, BentoEmerald.copy(alpha = 0.35f)),
                modifier = Modifier.wrapContentWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, tint = BentoEmerald, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Protected", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = BentoEmerald)
                }
            }
        }
    }
}

// ── BENTO GRID LISTING CARD ────────────────────────────────────────────────────
@Composable
private fun BentoGridListingCard(
    listing: MarketListing,
    coverKey: String?,
    badgeText: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = BentoCardBg,
        border = BorderStroke(1.dp, BentoCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(130.dp)
                    .background(BentoInputBg)
            ) {
                if (coverKey != null) {
                    AsyncImage(
                        model = imageUrl(coverKey),
                        contentDescription = listing.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Photo, contentDescription = null, tint = BentoMutedText.copy(alpha = 0.4f), modifier = Modifier.size(32.dp))
                    }
                }

                // Bottom-Left Badge
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = BentoEmerald,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = badgeText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }

            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = listing.title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = formatPrice(listing.price),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = BentoSecondaryBg,
                    border = BorderStroke(1.dp, BentoCardBorder)
                ) {
                    Text(
                        text = if (verifiedListing(listing)) "Clean IMEI" else formatCategory(listing.category),
                        fontSize = 10.sp,
                        color = BentoMutedText,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

// ── CATEGORY PILL ITEM ─────────────────────────────────────────────────────────
@Composable
private fun CategoryPill(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (isSelected) BentoEmerald else BentoSecondaryBg,
        border = if (isSelected) null else BorderStroke(1.dp, BentoCardBorder),
        modifier = Modifier
            .height(36.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) Color.White else BentoMutedText
            )
        }
    }
}

private fun defaultCategories(): List<MarketCategory> = listOf(
    MarketCategory(category = "mobile"),
    MarketCategory(category = "laptop"),
    MarketCategory(category = "electronics"),
    MarketCategory(category = "camera"),
    MarketCategory(category = "gaming"),
    MarketCategory(category = "car"),
    MarketCategory(category = "bike"),
    MarketCategory(category = "watch")
)

@Composable
fun BentoShimmerCard() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = BentoCardBg,
        border = BorderStroke(1.dp, BentoCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp)
    ) {
        Column {
            Box(Modifier.fillMaxWidth().height(120.dp).background(BentoInputBg))
            Spacer(Modifier.height(10.dp))
            Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth(0.6f).height(14.dp).background(BentoSecondaryBg))
            Spacer(Modifier.height(6.dp))
            Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth(0.4f).height(12.dp).background(BentoSecondaryBg))
        }
    }
}

@Composable
fun BentoErrorCard(message: String, onRetry: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = BentoCardBg,
        border = BorderStroke(1.dp, BentoCardBorder),
        modifier = Modifier.fillMaxWidth().padding(16.dp)
    ) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Could not load listings", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(4.dp))
            Text(message, fontSize = 12.sp, color = BentoMutedText, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onRetry, colors = ButtonDefaults.buttonColors(containerColor = BentoEmerald)) {
                Text("Retry", color = Color.White)
            }
        }
    }
}

@Composable
fun BentoEmptyCard(onSell: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = BentoCardBg,
        border = BorderStroke(1.dp, BentoCardBorder),
        modifier = Modifier.fillMaxWidth().padding(16.dp)
    ) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.ShoppingBag, contentDescription = null, tint = BentoEmerald, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(12.dp))
            Text("No Listings Yet", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(4.dp))
            Text("Be the first to post a certified listing with AI inspection.", fontSize = 12.sp, color = BentoMutedText, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            Button(onClick = onSell, colors = ButtonDefaults.buttonColors(containerColor = BentoEmerald)) {
                Text("Sell a Device", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}


@Composable
fun ShimmerCard() {
    BentoShimmerCard()
}

@Composable
fun ErrorBox(message: String, onRetry: () -> Unit) {
    BentoErrorCard(message = message, onRetry = onRetry)
}

@Composable
fun EmptyMarketBox(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = BentoCardBg,
        border = BorderStroke(1.dp, BentoCardBorder),
        modifier = Modifier.fillMaxWidth().padding(16.dp)
    ) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.ShoppingBag, contentDescription = null, tint = BentoEmerald, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(12.dp))
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, fontSize = 12.sp, color = BentoMutedText, textAlign = TextAlign.Center)
            if (actionLabel != null) {
                Spacer(Modifier.height(14.dp))
                Button(onClick = onAction, colors = ButtonDefaults.buttonColors(containerColor = BentoEmerald)) {
                    Text(actionLabel, color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
