package com.saferesale.app.ui.market

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.saferesale.app.data.ApiClient
import com.saferesale.app.data.marketplace.MarketplaceRepository
import com.saferesale.app.domain.model.MarketListing

private val ItemBorder = Color(0x21000000) // black @ 13%, eclassify card border

@Composable
fun ListingCard(
    listing: MarketListing,
    coverKey: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(5.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.95f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (coverKey != null) {
                    AsyncImage(
                        model = imageUrl(coverKey),
                        contentDescription = listing.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.Photo,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
                TrustBadge(
                    listing,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                )
            }
            Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 9.dp, bottom = 6.dp)) {
                Text(
                    formatPrice(listing.price),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    listing.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                if (timeAgo(listing.created_at).isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (listing.distance_km == null) Icons.Default.Schedule else Icons.Default.NearMe,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        listing.distance_km?.let { if (it < 1) "< 1 km away" else "%.1f km away".format(it) } ?: timeAgo(listing.created_at),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// eclassify horizontal list card (list-mode toggle): image left, content right
@Composable
fun ListingHorizontalCard(
    listing: MarketListing,
    coverKey: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ItemBorder),
        elevation = CardDefaults.cardElevation(0.dp),
    ) {
        Row {
            Box(
                Modifier
                    .width(104.dp)
                    .height(122.dp)
                    .clip(RoundedCornerShape(topStart = 17.dp, bottomStart = 17.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (coverKey != null) {
                    AsyncImage(
                        model = imageUrl(coverKey),
                        contentDescription = listing.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.Photo,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
                TrustBadge(
                    listing,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                )
            }
            Column(
                Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                val sub = listOfNotNull(
                    listing.brand,
                    listing.model,
                ).joinToString(" · ").ifBlank { formatCategory(listing.category) }
                Text(
                    sub,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    formatPrice(listing.price),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
                Text(
                    listing.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = Color.Black,
                )
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (listing.distance_km == null) Icons.Default.Schedule else Icons.Default.NearMe,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        listing.distance_km?.let { if (it < 1) "< 1 km away" else "%.1f km away".format(it) } ?: timeAgo(listing.created_at),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

fun imageUrl(storedKey: String): String = "${ApiClient.baseUrl}/uploads/$storedKey"

/** SafeResale trust badge: backend `trust` verdict rendered verbatim. */
@Composable
fun TrustBadge(listing: MarketListing, modifier: Modifier = Modifier) {
    val score = trustVerdict(listing).first ?: return
    TrustPill(score, trustColorOf(listing), modifier)
}

/** Generic trust pill (score + color provided by the caller). */
@Composable
fun TrustPill(score: Int, color: Color, modifier: Modifier = Modifier) {
    val ink = com.saferesale.app.ui.theme.BrandInk
    val lime = com.saferesale.app.ui.theme.BrandLime
    val accent = when (color) {
        com.saferesale.app.ui.theme.StatusGood -> lime
        com.saferesale.app.ui.theme.StatusWarning -> Color(0xFFFFD27A)
        else -> Color(0xFFFF9E94)
    }
    Surface(modifier = modifier, shape = RoundedCornerShape(14.dp),
        color = ink.copy(alpha = .95f), shadowElevation = 2.dp) {
        Row(Modifier.padding(start = 6.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { score.coerceIn(0, 100) / 100f },
                    modifier = Modifier.fillMaxSize(), color = accent, trackColor = Color.White.copy(.2f),
                    strokeWidth = 2.dp, gapSize = 0.dp)
                Icon(Icons.Default.Shield, null, Modifier.size(12.dp), tint = accent)
            }
            Text("Trust", color = Color.White, style = MaterialTheme.typography.labelSmall)
            Text(score.toString(), color = accent, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold)
        }
    }
}

suspend fun listingCoverKey(token: String?, listingId: String): String? {
    return runCatching {
        MarketplaceRepository.images(token, listingId)
            .firstOrNull { !it.stored_key.isNullOrBlank() }
            ?.stored_key
    }.getOrNull()
}

internal suspend fun listingCovers(token: String?, listings: List<MarketListing>) = coroutineScope {
    val requests = Semaphore(4)
    listings.map { listing ->
        async {
            listing._id to requests.withPermit { listingCoverKey(token, listing._id) }
        }
    }.awaitAll().toMap()
}
