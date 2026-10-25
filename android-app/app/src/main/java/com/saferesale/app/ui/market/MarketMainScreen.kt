package com.saferesale.app.ui.market

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.saferesale.app.ui.theme.TerritoryAccent

@Composable
fun MarketMainScreen(
    token: String?,
    onStartCheck: () -> Unit,
    onOpenListing: (String) -> Unit,
    onExplore: (String?) -> Unit,
    onLogout: () -> Unit,
    initialCategory: String?,
    onOpenThread: (String) -> Unit = onOpenListing,
    onDiagnoseDevice: (() -> Unit)? = null,
    onResumeCheck: ((listingId: String, category: String, step: String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val marketNav = rememberNavController()
    val backStackEntry by marketNav.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    fun go(route: String) {
        marketNav.navigate(route) {
            popUpTo(marketNav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        modifier = modifier,
        bottomBar = {
            MarketBottomBar(
                selected = currentRoute ?: "home",
                onSelect = { go(it) },
                onSell = onStartCheck,
            )
        },
    ) { innerPadding ->
        NavHost(
            navController = marketNav,
            startDestination = "home",
            modifier = Modifier.padding(innerPadding),
        ) {
            composable("home") {
                HomeScreen(
                    token = token,
                    actions = HomeActions(
                        onOpenListing = onOpenListing,
                        onExplore = onExplore,
                        onSell = onStartCheck,
                    ),
                )
            }
            composable("inbox") {
                InboxScreen(token = token, onStartCheck = onStartCheck, onOpenThread = onOpenThread)
            }
            composable("myads") {
                MyAdsScreen(
                    token = token,
                    onOpenListing = onOpenListing,
                    onNewCheck = onStartCheck,
                    onResumeCheck = onResumeCheck,
                )
            }
            composable("profile") {
                ProfileScreen(
                    token = token,
                    onOpenListing = onOpenListing,
                    onNewCheck = onStartCheck,
                    onMyAds = { go("myads") },
                    onLogout = onLogout,
                    onDiagnoseDevice = onDiagnoseDevice,
                )
            }
        }
    }
}

/**
 * Modern Curved Bottom Navigation Bar with centered prominent Sell action
 */
@Composable
private fun MarketBottomBar(
    selected: String,
    onSelect: (String) -> Unit,
    onSell: () -> Unit,
) {
    Surface(
        color = Color(0xFF141619),
        tonalElevation = 6.dp,
        shadowElevation = 12.dp,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        border = BorderStroke(1.dp, Color(0x1FFFFFFF)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Explore (Home)
            BentoNavItem(
                tab = "home",
                icon = Icons.Default.Home,
                label = "Explore",
                selected = selected == "home",
                onSelect = onSelect,
                modifier = Modifier.weight(1f)
            )

            // Chat
            BentoNavItem(
                tab = "inbox",
                icon = Icons.AutoMirrored.Filled.Chat,
                label = "Chats",
                selected = selected == "inbox",
                onSelect = onSelect,
                modifier = Modifier.weight(1f)
            )

            // Prominent Scan / Sell Center Action
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    onClick = onSell,
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF10B981),
                    border = BorderStroke(1.dp, Color(0x33FFFFFF)),
                    shadowElevation = 6.dp,
                    modifier = Modifier.size(width = 46.dp, height = 44.dp)
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = "Post / Scan",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            // My Ads / Saved
            BentoNavItem(
                tab = "myads",
                icon = Icons.Default.Sell,
                label = "My Ads",
                selected = selected == "myads",
                onSelect = onSelect,
                modifier = Modifier.weight(1f)
            )

            // Profile
            BentoNavItem(
                tab = "profile",
                icon = Icons.Default.Person,
                label = "Profile",
                selected = selected == "profile",
                onSelect = onSelect,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun BentoNavItem(
    tab: String,
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val emerald = Color(0xFF10B981)
    val muted = Color(0xFF9CA3AF)

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = { onSelect(tab) }
            )
            .padding(vertical = 4.dp, horizontal = 2.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Color(0xFF1F2226) else Color.Transparent
    ) {
        Column(
            modifier = Modifier.padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (selected) emerald else muted,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) Color.White else muted
            )
        }
    }
}
