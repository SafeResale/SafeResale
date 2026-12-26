package com.saferesale.app

import com.saferesale.app.R
import com.razorpay.PaymentResultWithDataListener
import com.razorpay.PaymentData
import com.saferesale.app.data.RazorpayHelper
import android.os.Build
import com.google.firebase.messaging.FirebaseMessaging
import com.saferesale.app.data.SafeResaleNotificationManager
import com.saferesale.app.data.marketplace.MarketplaceRepository


import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.saferesale.app.data.ApiClient
import com.saferesale.app.data.DiagReportReq
import com.saferesale.app.data.TokenStore
import com.saferesale.app.data.marketplace.MyListingsStore
import com.saferesale.app.diagnostics.CoreVScoreReport
import com.saferesale.app.ui.AuthScreen
import com.saferesale.app.ui.CaptureScreen
import com.saferesale.app.ui.SellerKycScreen
import com.saferesale.app.ui.InspectionRequestScreen
import com.saferesale.app.ui.NewCheckScreen
import com.saferesale.app.ui.screens.diagnose.DiagnoseFlowScreen
import com.saferesale.app.ui.screens.diagnose.DiagnosisPairScreen
import com.saferesale.app.ui.screens.diagnose.FullScreenTouchTest
import com.saferesale.app.ui.screens.diagnose.FullScreenDisplayTest
import com.saferesale.app.ui.ScoreScreen
import com.saferesale.app.ui.market.ChatThreadScreen
import com.saferesale.app.ui.market.ContactScreen
import com.saferesale.app.ui.market.ExploreScreen
import com.saferesale.app.ui.market.ListingDetailScreen
import com.saferesale.app.ui.market.MarketMainScreen
import com.saferesale.app.ui.market.ReportScreen
import com.saferesale.app.ui.navigation.CoreVNavGraph
import com.saferesale.app.ui.navigation.Screen
import com.saferesale.app.ui.theme.CoreVTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/** Categories whose product is an electronic device, so the on-device CoreV
 *  hardware bench is meaningful. Every other category (books, furniture,
 *  bicycle, sports, toys, instruments, vehicles…) skips diagnostics entirely. */
val DIAGNOSTIC_CATEGORIES = setOf(
    "mobile", "laptop", "tablet", "phone", "smartphone",
)


@AndroidEntryPoint
class MainActivity : ComponentActivity(), PaymentResultWithDataListener {
    override fun onPaymentSuccess(razorpayPaymentId: String?, paymentData: PaymentData?) {
        val pid = razorpayPaymentId ?: paymentData?.paymentId ?: ""
        val oid = paymentData?.orderId ?: ""
        val sig = paymentData?.signature ?: ""
        RazorpayHelper.onPaymentSuccessCallback?.invoke(pid, oid, sig)
    }

    override fun onPaymentError(code: Int, response: String?, paymentData: PaymentData?) {
        RazorpayHelper.onPaymentErrorCallback?.invoke(code, response ?: "Payment cancelled or failed")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        ApiClient.init(applicationContext)
        SafeResaleNotificationManager.createNotificationChannel(applicationContext)
        setContent {
            var darkTheme by remember { mutableStateOf(false) }
            CoreVTheme(darkTheme = darkTheme) {
                val nav = rememberNavController()
                val context = LocalContext.current
                var token by remember { mutableStateOf(TokenStore.access(context)) }
                val nearby = remember(token) { mutableStateOf<com.saferesale.app.ui.market.NearbyArea?>(null) }
                val notifPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                    onResult = { }
                )

                // Request notification permission and register FCM token
                LaunchedEffect(token) {
                    val currentToken = token
                    if (currentToken != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        runCatching {
                            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                                if (task.isSuccessful) {
                                    val fcm = task.result
                                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                                        runCatching {
                                            MarketplaceRepository.registerFcmToken(currentToken, fcm)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Observe forced logout (refresh token invalid)
                LaunchedEffect(Unit) {
                    ApiClient.onSessionCleared {
                        token = null
                    }
                }

                // Navigate to auth when token is cleared externally
                LaunchedEffect(token) {
                    if (token == null && nav.currentDestination?.route != "auth") {
                        nav.navigate("auth") { popUpTo(0) { inclusive = true } }
                    }
                }

                NavHost(
                    navController = nav,
                    startDestination = if (token != null) "main" else "auth",
                ) {
                    composable("auth") {
                        AuthScreen(onAuthed = { t ->
                            token = t
                            nav.navigate("main") { popUpTo("auth") { inclusive = true } }
                        })
                    }
                    composable("main") { entry ->
                        val scope = rememberCoroutineScope()
                        var checkingSeller by remember(token) { mutableStateOf(false) }
                        MarketMainScreen(
                            nearby = nearby,
                            onVerifySeller = { nav.navigate("profile_kyc") },
                            token = token,
                            onStartCheck = sell@{
                                val session = token ?: return@sell
                                if (checkingSeller) return@sell
                                checkingSeller = true
                                scope.launch {
                                    try {
                                        val status = try {
                                            kotlinx.coroutines.withTimeoutOrNull(2500L) {
                                                MarketplaceRepository.profile(session).kyc_status
                                            }
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            null
                                        }
                                        if (session != token || nav.currentBackStackEntry != entry) return@launch
                                        // KYC is optional for listing. Only prompt on a confirmed incomplete profile.
                                        val prompt = status != null && status != "approved"
                                        nav.navigate(if (prompt) "seller_kyc" else "newcheck") {
                                            launchSingleTop = true
                                        }
                                    } finally {
                                        checkingSeller = false
                                    }
                                }
                            },
                            onOpenListing = { id -> nav.navigate("listing/$id") },
                            onExplore = { cat ->
                                nav.navigate(if (cat == null) "explore" else "explore?cat=$cat") {
                                    launchSingleTop = true
                                }
                            },
                            onLogout = {
                                token = null
                                nav.navigate("auth") { popUpTo(0) { inclusive = true } }
                            },
                            initialCategory = null,
                            onOpenThread = { id, peer -> nav.navigate("chat/$id?peer=$peer") },
                            onDiagnoseDevice = { nav.navigate("diagnose_pair") },
                            onResumeCheck = { id, cat, step ->
                                val effectiveCat = cat.ifBlank { "mobile" }
                                val route = when (step) {
                                    "capture" -> "capture/$id/$effectiveCat"
                                    "diagnose" -> if (effectiveCat.lowercase() in DIAGNOSTIC_CATEGORIES) "diagnose/$id/$effectiveCat" else "score/$id/$effectiveCat"
                                    else -> "score/$id/$effectiveCat"
                                }
                                nav.navigate(route)
                            },
                        )
                    }
                    // ── Seller KYC — shown once before the first listing ──
                    composable("profile_kyc") {
                        SellerKycScreen(token = token, onDone = { nav.popBackStack() },
                            onBack = { nav.popBackStack() }, fromProfile = true)
                    }
                    composable("seller_kyc") {
                        SellerKycScreen(
                            token = token,
                            onDone = {
                                nav.navigate("newcheck") {
                                    popUpTo("seller_kyc") { inclusive = true }
                                }
                            },
                            onBack = { nav.popBackStack() },
                        )
                    }
                    composable(
                        "explore?cat={cat}",
                        arguments = listOf(navArgument("cat") { type = NavType.StringType; defaultValue = "" }),
                    ) { back ->
                        val cat = back.arguments?.getString("cat")
                        ExploreScreen(
                            nearby = nearby,
                            token = token,
                            initialCategory = cat?.ifBlank { null },
                            onBack = { nav.popBackStack() },
                            onOpenListing = { id -> nav.navigate("listing/$id") },
                        )
                    }
                    composable("listing/{lid}") { back ->
                        val lid = back.arguments?.getString("lid")
                        ListingDetailScreen(
                            token = token,
                            listingId = lid.orEmpty(),
                            onBack = { nav.popBackStack() },
                            onReport = { id -> nav.navigate("report/$id") },
                            onContact = { id -> nav.navigate("chat/$id") },
                            onBookInspection = { id -> nav.navigate("inspection/$id") },
                            onResumeCheck = { id, cat, step ->
                                val effectiveCat = cat.ifBlank { "mobile" }
                                val route = when (step) {
                                    "capture" -> "capture/$id/$effectiveCat"
                                    "diagnose" -> if (effectiveCat.lowercase() in DIAGNOSTIC_CATEGORIES) "diagnose/$id/$effectiveCat" else "score/$id/$effectiveCat"
                                    else -> "score/$id/$effectiveCat"
                                }
                                nav.navigate(route)
                            },
                            onDeleted = { nav.popBackStack() },
                        )
                    }
                    composable(
                        "chat/{lid}?peer={peer}",
                        arguments = listOf(navArgument("lid") { type = NavType.StringType },
                            navArgument("peer") { type = NavType.StringType; nullable = true; defaultValue = null }),
                    ) { back ->
                        val lid = back.arguments?.getString("lid").orEmpty()
                        ChatThreadScreen(token = token, listingId = lid, peer = back.arguments?.getString("peer"), onBack = { nav.popBackStack() })
                    }
                    composable("inspection/{lid}") { back ->
                        val lid = back.arguments?.getString("lid")
                        InspectionRequestScreen(
                            token = token,
                            listingId = lid.orEmpty(),
                            onBack = { nav.popBackStack() },
                        )
                    }
                    composable("report/{lid}") { back ->
                        val lid = back.arguments?.getString("lid")
                        ReportScreen(
                            token = token,
                            listingId = lid.orEmpty(),
                            onBack = { nav.popBackStack() },
                        )
                    }
                    composable("contact/{lid}") { back ->
                        val lid = back.arguments?.getString("lid")
                        ContactScreen(
                            token = token,
                            listingId = lid.orEmpty(),
                            onBack = { nav.popBackStack() },
                        )
                    }
                    // Guided check flow: draft -> 8 photos -> diagnostics -> score.
                    // The listingId created in newcheck travels through every step,
                    // so uploads + diagnostics + scores all land on the same listing.
                    composable("newcheck") {
                        NewCheckScreen(
                            token = token,
                            onBack = { nav.popBackStack() },
                            onCreated = { lid, category ->
                                MyListingsStore.add(context, lid)
                                nav.navigate("capture/$lid/$category")
                            }
                        )
                    }
                    composable(
                        "capture/{lid}/{category}",
                        arguments = listOf(
                            navArgument("lid") { type = NavType.StringType },
                            navArgument("category") { type = NavType.StringType },
                        )
                    ) { back ->
                        val lid = back.arguments?.getString("lid")
                        val category = back.arguments?.getString("category").orEmpty()
                        CaptureScreen(token = token, listingId = lid, onDone = {
                            if (category in DIAGNOSTIC_CATEGORIES) nav.navigate("diagnose/$lid/$category")
                            else nav.navigate("score/$lid/$category")
                        })
                    }
                    // Device inspection = CoreV's real bench (all 18 modules), opened
                    // in check-flow mode with a sync bar. Only for device categories.
                    composable(
                        "inspect/{lid}/{category}",
                        arguments = listOf(
                            navArgument("lid") { type = NavType.StringType },
                            navArgument("category") { type = NavType.StringType },
                        )
                    ) { back ->
                        val lid = back.arguments?.getString("lid")
                        val category = back.arguments?.getString("category").orEmpty()
                        BenchScaffold(
                            darkTheme = darkTheme,
                            onToggleTheme = { darkTheme = !darkTheme },
                            onBack = { nav.popBackStack() },
                            flowListingId = lid,
                            flowToken = token,
                            flowCategory = category,
                            onFlowScore = { id -> nav.navigate("score/$id/$category") }
                        )
                    }
                    composable(
                        "diagnose/{lid}/{category}",
                        arguments = listOf(
                            navArgument("lid") { type = NavType.StringType },
                            navArgument("category") { type = NavType.StringType },
                        )
                    ) { back ->
                        val lid = back.arguments?.getString("lid").orEmpty()
                        val category = back.arguments?.getString("category").orEmpty()
                        DiagnoseFlowScreen(
                            token = token ?: "",
                            listingId = lid,
                            category = category,
                            onBack = { nav.popBackStack() },
                            onSkip = { nav.navigate("score/$lid/$category") },
                            onDone = { nav.navigate("score/$lid/$category") },
                            onDiagnoseThisDevice = { pToken -> nav.navigate("diagnose_pair?pToken=$pToken") },
                        )
                    }
                    composable(
                        "diagnose_pair?pToken={pToken}",
                        arguments = listOf(
                            navArgument("pToken") { type = NavType.StringType; defaultValue = "" }
                        )
                    ) { back ->
                        val pToken = back.arguments?.getString("pToken").orEmpty()
                        DiagnosisPairScreen(
                            initialToken = pToken,
                            onBack = { nav.popBackStack() },
                            onComplete = { nav.popBackStack() }
                        )
                    }
                    composable("diagnose_pair") {
                        DiagnosisPairScreen(
                            initialToken = "",
                            onBack = { nav.popBackStack() },
                            onComplete = { nav.popBackStack() }
                        )
                    }
                    composable(
                        "score/{lid}/{category}",
                        arguments = listOf(
                            navArgument("lid") { type = NavType.StringType },
                            navArgument("category") { type = NavType.StringType },
                        )
                    ) { back ->
                        val lid = back.arguments?.getString("lid")
                        val category = back.arguments?.getString("category").orEmpty()
                        ScoreScreen(
                            token = token,
                            listingId = lid,
                            category = category,
                            onDone = {
                                nav.navigate("main") { popUpTo("main") { inclusive = false } }
                            },
                            onRetakePhotos = {
                                if (lid != null) {
                                    nav.navigate("capture/$lid/$category") {
                                        popUpTo("score/$lid/$category") { inclusive = true }
                                    }
                                }
                            }
                        )
                    }
                    composable("bench") {
                        BenchScaffold(
                            darkTheme = darkTheme,
                            onToggleTheme = { darkTheme = !darkTheme },
                            onBack = { nav.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BenchScaffold(
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onBack: () -> Unit,
    // Check-flow mode: when set, the bench IS the device-inspection step and a
    // bottom bar collects the touch check + syncs CoreV results to the score.
    flowListingId: String? = null,
    flowToken: String? = null,
    flowCategory: String? = null,
    onFlowScore: ((String) -> Unit)? = null
) {
    val benchNav = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val inFlow = flowListingId != null && onFlowScore != null

    var touchCovered by remember { mutableStateOf(setOf<Int>()) }
    var touchCoveragePct by remember { mutableIntStateOf(-1) }
    var touchPassed by remember { mutableStateOf(false) }
    var showTouchTest by remember { mutableStateOf(false) }
    var showDisplayTest by remember { mutableStateOf(false) }
    var displayDefects by remember { mutableStateOf(false) }
    var displayTested by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(false) }
    var syncMsg by remember { mutableStateOf("") }

    // Runtime permissions up front so CoreV probes + contract gates see them.
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) { }
    LaunchedEffect(inFlow) {
        if (inFlow) permLauncher.launch(arrayOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.BLUETOOTH_CONNECT,
        ))
    }

    fun syncCoreVResults() {
        val lid = flowListingId ?: return
        val token = flowToken ?: run { syncMsg = "Login expired — go back and log in again"; return }
        syncing = true
        syncMsg = "Reading CoreV results…"
        scope.launch {
            try {
                // Same CoreV repositories the bench screens display, mapped to
                // the scoring contract (CoreVScoreReport) — no custom probes.
                val report = CoreVScoreReport.build(ctx = ctx, category = flowCategory ?: "mobile", touchCoveragePct = touchCoveragePct.takeIf { it >= 0 }, displayDefects = displayDefects.takeIf { displayTested })
                val passed = report.tests.count { it.status == "passed" }
                syncMsg = "Syncing ${report.tests.size} CoreV results ($passed passed)…"
                val body = DiagReportReq(
                    device = mapOf("model" to report.device.model,
                        "os_version" to report.device.os_version, "sdk" to report.device.sdk),
                    category = report.category,
                    skipped = report.skipped,
                    tests = report.tests.map {
                        mapOf("id" to it.id, "status" to it.status, "value" to it.value,
                            "unit" to it.unit, "simulated" to it.simulated,
                            "measured_at" to it.measured_at, "meta" to it.meta)
                    }
                )
                val res = ApiClient.service.runDiagnostics(lid, body, "Bearer $token")
                val srvScore = (res["diagnostic_score"] as? Number)?.toInt()
                syncMsg = "Server score $srvScore/100 — opening score…"
                onFlowScore?.invoke(lid)
            } catch (e: Exception) {
                syncMsg = "Sync failed: ${e.message}"
            } finally {
                syncing = false
            }
        }
    }

    if (showTouchTest) {
        FullScreenTouchTest(
            onComplete = { pct, passed ->
                touchCoveragePct = pct
                touchPassed = passed
                touchCovered = (0 until (pct * 9 / 100)).toSet()
                showTouchTest = false
            },
            onCancel = { showTouchTest = false }
        )
        return
    }

    if (showDisplayTest) {
        FullScreenDisplayTest(
            onComplete = { defects ->
                displayDefects = defects
                displayTested = true
                showDisplayTest = false
            },
            onCancel = { showDisplayTest = false }
        )
        return
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            BenchDrawer(onNavigate = { route ->
                scope.launch { drawerState.close() }
                benchNav.navigate(route) { launchSingleTop = true }
            })
        }
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                        containerColor = com.saferesale.app.ui.theme.BrandInk,
                        titleContentColor = androidx.compose.ui.graphics.Color.White,
                        navigationIconContentColor = com.saferesale.app.ui.theme.BrandLime),
                    title = {
                        val currentRoute by benchNav.currentBackStackEntryFlow
                            .collectAsState(initial = benchNav.currentBackStackEntry)
                        Text(
                            text = titleFor(currentRoute?.destination?.route),
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    },
                    navigationIcon = {
                        Row {
                            IconButton(onClick = onBack) {
                                Icon(Icons.Default.ArrowBack, "Back to SafeResale")
                            }
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Default.Menu, "Open bench menu")
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = onToggleTheme) {
                            Icon(
                                if (darkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = "Toggle theme",
                                tint = com.saferesale.app.ui.theme.BrandLime
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (inFlow) {
                    Surface(shadowElevation = 8.dp) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text("Interactive Screen & Hardware Checks",
                                style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showTouchTest = true },
                                    modifier = Modifier.weight(1f),
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (touchPassed) {
                                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp), tint = Color(0xFF16A34A))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Touch: 100%", fontSize = 12.sp, maxLines = 1)
                                        } else if (touchCovered.isNotEmpty()) {
                                            Text("Touch: $touchCoveragePct%", fontSize = 12.sp, maxLines = 1)
                                        } else {
                                            Icon(Icons.Default.TouchApp, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Touch Grid", fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                }
                                OutlinedButton(
                                    onClick = { showDisplayTest = true },
                                    modifier = Modifier.weight(1f),
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (displayTested) {
                                            if (displayDefects) {
                                                Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.error)
                                                Spacer(Modifier.width(4.dp))
                                                Text("Defect", fontSize = 12.sp, maxLines = 1)
                                            } else {
                                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp), tint = Color(0xFF16A34A))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Screen OK", fontSize = 12.sp, maxLines = 1)
                                            }
                                        } else {
                                            Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Display RGBW", fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                            Button(onClick = { syncCoreVResults() }, enabled = !syncing,
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)) {
                                Text(if (syncing) "Syncing CoreV results…" else "Sync CoreV results → Score")
                            }
                            if (syncMsg.isNotEmpty()) Text(syncMsg,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        ) { padding ->
            CoreVNavGraph(navController = benchNav, modifier = Modifier.padding(padding))
        }
    }
}

fun titleFor(route: String?): String = when (route) {
    Screen.Dashboard.route -> "Hardware Bench"
    Screen.Device.route -> "Device Info"
    Screen.Cpu.route -> "CPU"
    Screen.Ram.route -> "RAM"
    Screen.Storage.route -> "Storage"
    Screen.Battery.route -> "Battery"
    Screen.Sensors.route -> "Sensors"
    Screen.Network.route -> "Network"
    Screen.NetworkTools.route -> "Network Tools"
    Screen.Camera.route -> "Camera"
    Screen.Audio.route -> "Audio"
    Screen.Display.route -> "Display"
    Screen.Security.route -> "Security"
    Screen.Apps.route -> "Installed Apps"
    Screen.Gps.route -> "GPS"
    Screen.Benchmark.route -> "Benchmark"
    Screen.HardwareTest.route -> "Hardware Tests"
    Screen.Export.route -> "Export Report"
    else -> "Hardware Bench"
}

data class BenchNavItem(val label: String, val icon: ImageVector, val route: String)

val benchNavItems = listOf(
    BenchNavItem("Dashboard", Icons.Default.Dashboard, Screen.Dashboard.route),
    BenchNavItem("Device Info", Icons.Default.PhoneAndroid, Screen.Device.route),
    BenchNavItem("CPU", Icons.Default.Memory, Screen.Cpu.route),
    BenchNavItem("RAM", Icons.Default.Storage, Screen.Ram.route),
    BenchNavItem("Storage", Icons.Default.SdStorage, Screen.Storage.route),
    BenchNavItem("Battery", Icons.Default.BatteryChargingFull, Screen.Battery.route),
    BenchNavItem("Sensors", Icons.Default.Sensors, Screen.Sensors.route),
    BenchNavItem("Network", Icons.Default.Wifi, Screen.Network.route),
    BenchNavItem("Network Tools", Icons.Default.NetworkCheck, Screen.NetworkTools.route),
    BenchNavItem("Camera", Icons.Default.CameraAlt, Screen.Camera.route),
    BenchNavItem("Audio", Icons.Default.VolumeUp, Screen.Audio.route),
    BenchNavItem("Display", Icons.Default.Monitor, Screen.Display.route),
    BenchNavItem("Security", Icons.Default.Security, Screen.Security.route),
    BenchNavItem("Installed Apps", Icons.Default.Apps, Screen.Apps.route),
    BenchNavItem("GPS", Icons.Default.LocationOn, Screen.Gps.route),
    BenchNavItem("Benchmark", Icons.Default.Speed, Screen.Benchmark.route),
    BenchNavItem("Hardware Tests", Icons.Default.BugReport, Screen.HardwareTest.route),
    BenchNavItem("Export Report", Icons.Default.FileDownload, Screen.Export.route),
)

@Composable
fun BenchDrawer(onNavigate: (String) -> Unit) {
    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.width(280.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.mipmap.ic_launcher_round),
                    contentDescription = "SafeResale bench icon",
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(
                        "SafeResale",
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    )
                    Text(
                        "Hardware Bench · 18 modules",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            benchNavItems.forEach { item ->
                NavigationDrawerItem(
                    label = { Text(item.label, style = MaterialTheme.typography.bodyMedium) },
                    icon = { Icon(item.icon, item.label, modifier = Modifier.size(20.dp)) },
                    selected = false,
                    onClick = { onNavigate(item.route) },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = Color.Transparent)
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))
        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(
                "SafeResale · CoreV-based diagnostics",
                style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
            )
        }
    }
}
