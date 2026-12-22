package com.saferesale.app.ui.market

import com.saferesale.app.ui.theme.BrandInk
import com.saferesale.app.ui.theme.BrandLime
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saferesale.app.R
import com.saferesale.app.ui.components.*
import com.saferesale.app.data.marketplace.MarketplaceRepository
import com.saferesale.app.domain.model.MarketCategory
import com.saferesale.app.ui.theme.ActivateGreen
import com.saferesale.app.ui.theme.TerritoryAccent
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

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
    nearby: androidx.compose.runtime.MutableState<NearbyArea?>,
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
    val listingsState = rememberApi(listOf("listings", token, selectedCategoryFilter, nearby.value, reloadKey)) {
        coroutineScope {
            val data = MarketplaceRepository.listings(token, selectedCategoryFilter, 1, 30, sort = if (nearby.value == null) "newest" else "nearest", area = nearby.value)
            val covers = listingCovers(token, data.items)
            data.items to covers
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp)
                ) {
                    // Brand Header
                    HomeHeader(actions.onSell)

                    Spacer(Modifier.height(8.dp))

                    // Sticky Search Bar
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { HomeSearchBar(onClick = { actions.onExplore(null) }) }
                        NearbyButton(nearby)
                    }

                    Spacer(Modifier.height(10.dp))

                    // Sticky Horizontal Categories Row
                    when (val c = categoriesState) {
                        is ApiState.Success -> {
                            val cats = c.data.ifEmpty { defaultCategories() }
                            HomeCategoryRow(
                                cats = cats,
                                selected = selectedCategoryFilter,
                                onSelect = { selectedCategoryFilter = it }
                            )
                        }
                        else -> {
                            HomeCategoryRow(
                                cats = defaultCategories(),
                                selected = selectedCategoryFilter,
                                onSelect = { selectedCategoryFilter = it }
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        // ── SCROLLABLE LISTINGS FEED ──────────────────────────────────────────────────
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { reloadKey++ },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (selectedCategoryFilter == null) item(span = { GridItemSpan(2) }) {
                    InkPanel(Modifier.clickable { actions.onSell() }) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Ready for a new owner?", style = MaterialTheme.typography.titleLarge, color = Color.White)
                                Spacer(Modifier.height(10.dp))
                                Text("List an item  ↗", style = MaterialTheme.typography.labelLarge, color = BrandLime)
                            }
                            GearArt(Modifier.fillMaxWidth(.45f).height(110.dp))
                        }
                    }
                }
                // Section Title
                item(span = { GridItemSpan(2) }) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (nearby.value != null) "Near you" else if (selectedCategoryFilter == null) "Latest finds" else "${selectedCategoryFilter?.replaceFirstChar { it.uppercase() }} Listings",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        TextButton(
                            onClick = { actions.onExplore(selectedCategoryFilter) },
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Text("See all", color = TerritoryAccent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Listings Grid
                when (val s = listingsState) {
                    is ApiState.Loading -> items(6) { ShimmerCard() }
                    is ApiState.Error -> item(span = { GridItemSpan(2) }) {
                        ErrorBox(s.message) { reloadKey++ }
                    }
                    is ApiState.Success -> {
                        val (items, covers) = s.data
                        if (items.isEmpty()) {
                            item(span = { GridItemSpan(2) }) {
                                EmptyMarketBox(
                                    title = "No listings found",
                                    subtitle = if (nearby.value != null) "Try a wider radius or search everywhere." else if (selectedCategoryFilter != null) {
                                        "No items found for this category yet. Be the first to post!"
                                    } else {
                                        "Be the first to list a device with AI verified inspection."
                                    },
                                    actionLabel = if (nearby.value == null) "Sell an item" else "Search everywhere",
                                    onAction = { if (nearby.value != null) nearby.value = null else actions.onSell() },
                                )
                            }
                        } else {
                            gridItemsIndexed(items) { _, listing ->
                                ListingCard(
                                    listing = listing,
                                    coverKey = covers[listing._id],
                                    onClick = { actions.onOpenListing(listing._id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── Modern Brand Top Header ─────────────────────────────────────────────────────
@Composable
private fun HomeHeader(onSell: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Image(painterResource(R.mipmap.ic_launcher_round), null,
            Modifier.size(48.dp).clip(RoundedCornerShape(50)))
        Spacer(Modifier.width(8.dp))
        Text("SafeResale", style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.3).sp)
        Spacer(Modifier.weight(1f))
        Surface(onClick = onSell, shape = RoundedCornerShape(50), color = BrandLime,
            contentColor = BrandInk) {
            Text("+  Sell", modifier = Modifier.padding(horizontal = 18.dp, vertical = 13.dp),
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun HomeSearchBar(onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = TerritoryAccent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "Search listings",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )

        }
    }
}

@Composable
private fun HomeCategoryRow(
    cats: List<MarketCategory>,
    selected: String?,
    onSelect: (String?) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        item {
            CategoryChipItem(
                label = "All",
                icon = Icons.Default.GridView,
                isSelected = selected == null,
                onClick = { onSelect(null) }
            )
        }
        itemsIndexed(cats) { _, cat ->
            CategoryChipItem(
                label = formatCategory(cat.category),
                icon = categoryIcon(cat.category),
                isSelected = selected == cat.category,
                onClick = { onSelect(if (selected == cat.category) null else cat.category) }
            )
        }
    }
}

@Composable
private fun CategoryChipItem(
    label: String,
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Column(Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick)
        .defaultMinSize(minWidth = 62.dp).padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(50.dp).clip(RoundedCornerShape(18.dp))
            .background(if (isSelected) BrandInk else MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(24.dp), tint = if (isSelected) BrandLime else MaterialTheme.colorScheme.onSurface)
        }
        Text(label, Modifier.padding(top = 5.dp), style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium)
    }
}

private fun defaultCategories(): List<MarketCategory> = listOf(
    MarketCategory(category = "mobile"),
    MarketCategory(category = "laptop"),
    MarketCategory(category = "electronics"),
    MarketCategory(category = "camera"),
    MarketCategory(category = "gaming"),
    MarketCategory(category = "appliance"),
    MarketCategory(category = "car"),
    MarketCategory(category = "bike"),
    MarketCategory(category = "furniture"),
    MarketCategory(category = "accessory"),
    MarketCategory(category = "bicycle"),
    MarketCategory(category = "watch"),
    MarketCategory(category = "books"),
    MarketCategory(category = "sports"),
    MarketCategory(category = "toys"),
    MarketCategory(category = "instruments"),
)

@Composable
fun ShimmerCard() {
    Card(
        modifier = Modifier.shimmer(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            )
            Column(Modifier.padding(12.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth(0.6f)
                        .height(18.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            }
        }
    }
}

@Composable
fun ErrorBox(message: String, onRetry: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.13f)),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "Could not load listings",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(containerColor = TerritoryAccent)
            ) {
                Text("Retry")
            }
        }
    }
}

@Composable
fun EmptyMarketBox(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.13f)),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(CircleShape)
                    .background(TerritoryAccent.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.ShoppingBag,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = TerritoryAccent,
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null) {
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(containerColor = TerritoryAccent),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(actionLabel, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}