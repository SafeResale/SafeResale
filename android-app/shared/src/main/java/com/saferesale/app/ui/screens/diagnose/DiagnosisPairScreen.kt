package com.saferesale.app.ui.screens.diagnose

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saferesale.app.diagnostics.DiagTest
import com.saferesale.app.ui.components.*
import com.saferesale.app.ui.theme.*
import kotlinx.coroutines.*

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import com.saferesale.app.R
import com.saferesale.app.data.ApiClient
import com.saferesale.app.data.PairDiagnosisReq
import com.saferesale.app.data.ProgressDiagnosisReq
import com.saferesale.app.data.SubmitDiagnosisResultsReq
import com.saferesale.app.data.device.DeviceNameResolver
import com.saferesale.app.diagnostics.CoreVScoreReport

private fun issueCount(count: Int) = if (count == 1) "1 issue" else "$count issues"

private data class Check(val id: String, val label: String, val icon: ImageVector, val group: String)
private val checks = listOf(
    Check("touch","Touch grid",Icons.Default.GridView,"Screen"),
    Check("multitouch","Multi-touch",Icons.Default.TouchApp,"Screen"),
    Check("sys_display","Display colors",Icons.Default.Palette,"Screen"),
    Check("camera","Rear camera",Icons.Default.CameraAlt,"Cameras & audio"),
    Check("front_camera","Front camera",Icons.Default.CameraFront,"Cameras & audio"),
    Check("speaker","Speaker",Icons.Default.VolumeUp,"Cameras & audio"),
    Check("microphone","Microphone",Icons.Default.Mic,"Cameras & audio"),
    Check("buttons","Volume buttons",Icons.Default.Tune,"Controls & sensors"),
    Check("vibration","Vibration",Icons.Default.Vibration,"Controls & sensors"),
    Check("motion","Tilt response",Icons.Default.ScreenRotation,"Controls & sensors"),
    Check("proximity","Proximity",Icons.Default.Sensors,"Controls & sensors")
)
private val titles = checks.associate { it.id to it.label } + mapOf(
    "battery" to "Battery level", "wifi" to "Wi-Fi connection", "bluetooth" to "Bluetooth enabled",
    "gps" to "GPS fix", "sensor_accelerometer" to "Accelerometer reading",
    "sensor_gyroscope" to "Gyroscope reading", "sensor_proximity" to "Proximity reading",
    "sys_snapshot" to "System resources", "sys_security" to "Root check", "sys_functional" to "Audio & vibration"
)

@Composable
fun DiagnosisPairScreen(initialToken: String = "", onBack: () -> Unit, onComplete: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by rememberSaveable { mutableStateOf(initialToken) }
    var session by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf("mobile") }
    var inSuite by rememberSaveable { mutableStateOf(false) }
    var results by rememberSaveable { mutableStateOf(hashMapOf<String,String>()) }
    var coverage by rememberSaveable { mutableIntStateOf(0) }
    var active by remember { mutableStateOf<Check?>(null) }
    var guided by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<List<DiagTest>?>(null) }
    var synced by rememberSaveable { mutableStateOf(false) }
    var score by rememberSaveable { mutableStateOf<Int?>(null) }
    var confirmExit by remember { mutableStateOf(false) }
    val model = remember { DeviceNameResolver.resolveMarketName(context) }
    val displayName = if (Build.MODEL.startsWith("sdk_gphone")) "Android ${Build.VERSION.RELEASE} emulator" else model
    val device = remember { mapOf("model" to model, "market_name" to model, "device_name" to model,
        "hardware_model" to Build.MODEL, "hardware_id" to "${Build.MANUFACTURER} ${Build.MODEL}",
        "manufacturer" to Build.MANUFACTURER, "os_version" to "Android ${Build.VERSION.RELEASE}",
        "sdk" to Build.VERSION.SDK_INT, "brand" to Build.BRAND, "device" to Build.DEVICE) }

    fun pair() {
        error = null
        busy = "Connecting to listing…"
        scope.launch {
            try {
                val response = ApiClient.service.pairDiagnosis(PairDiagnosisReq(token = token.trim(), device = device,
                    device_id = "${Build.MANUFACTURER}_${Build.MODEL}"))
                val sid = (response["session"] as? Map<*,*>)?.get("_id")?.toString()
                check(!sid.isNullOrBlank())
                session = sid
                category = response["category"]?.toString() ?: "mobile"
                runCatching { ApiClient.service.reportDiagnosisProgress(sid,ProgressDiagnosisReq(token = token.trim())) }
                inSuite = true
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                error = if (e is retrofit2.HttpException && e.code() in 400..410)
                    "Check the pairing code or create a new one from your listing." else "Couldn’t connect. Check your internet and try again."
            } finally { busy = null }
        }
    }

    fun scan() {
        error = null
        busy = "Reading battery, radios and sensors…"
        scope.launch {
            try {
                val manual = checks.map {
                    val status = results[it.id] ?: "skipped"
                    if (it.id == "touch" && status in listOf("failed","passed"))
                        DiagTest(it.id,status,coverage,"%",meta = mapOf("coverage_pct" to coverage))
                    else DiagTest(it.id,status)
                }
                report = CoreVScoreReport.build(ctx = context,category = category,checks = manual).tests
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                error = "Some readings could not be collected. Your checks are saved for this session."
            } finally { busy = null }
        }
    }
    val radioPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { scan() }
    fun review() {
        val permissions = buildList {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) scan()
        else radioPermissions.launch(permissions.toTypedArray())
    }
    fun send() {
        val sid = session ?: return
        val tests = report ?: return
        busy = "Sending report…"
        error = null
        scope.launch {
            try {
                val payload = tests.map {
                    mapOf("id" to it.id,"status" to it.status,"value" to it.value,"unit" to it.unit,
                        "simulated" to it.simulated,"measured_at" to it.measured_at,"meta" to it.meta)
                }
                val result = ApiClient.service.submitDiagnosisResults(sid, SubmitDiagnosisResultsReq(
                    token = token.trim(),category = category,device = device,tests = payload))
                score = (result["diagnostic_score"] as? Number)?.toInt()
                synced = true
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                error = "Couldn’t confirm the upload. Check the listing before retrying."
            } finally { busy = null }
        }
    }

    fun exit() {
        when {
            busy != null -> return
            synced -> onComplete()
            active != null -> { active = null; guided = false }
            report != null -> { report = null; error = null }
            inSuite -> confirmExit = true
            else -> onBack()
        }
    }
    BackHandler { exit() }
    if (confirmExit) AlertDialog(onDismissRequest = { confirmExit = false },
        title = { Text("Leave this check?") }, text = { Text("Your unsent test results will be cleared.") },
        confirmButton = { TextButton(onClick = {
            confirmExit = false
            inSuite = false
            session = null
            results = hashMapOf()
            coverage = 0
            token = ""
            error = null
            if (initialToken.isNotBlank()) onBack()
        }) { Text("Leave") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Keep testing") } })
    val selected = active
    if (selected != null) {
        key(selected.id) {
            fun finish(status: String) {
                results = HashMap(results).apply { put(selected.id,status) }
                active = if (guided) checks.firstOrNull { !results.containsKey(it.id) } else null
                if (active == null) guided = false
            }
            val supported = remember(selected.id) {
                val pm = context.packageManager
                when (selected.id) {
                    "camera" -> pm.hasSystemFeature(PackageManager.FEATURE_CAMERA)
                    "front_camera" -> pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT)
                    "microphone" -> pm.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
                    "vibration" -> context.getSystemService(android.os.Vibrator::class.java)?.hasVibrator() == true
                    "motion" -> pm.hasSystemFeature(PackageManager.FEATURE_SENSOR_ACCELEROMETER)
                    "proximity" -> pm.hasSystemFeature(PackageManager.FEATURE_SENSOR_PROXIMITY)
                    else -> true
                }
            }
            val permission = when(selected.id) {
                "camera","front_camera" -> Manifest.permission.CAMERA
                "microphone" -> Manifest.permission.RECORD_AUDIO
                else -> null
            }
            var allowed by remember { mutableStateOf(permission == null || context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) }
            val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                if (it) allowed = true else finish("permission_required")
            }
            if (!supported) {
                LaunchedEffect(Unit) { finish("unsupported") }
            } else if (permission != null && !allowed) {
                AlertDialog(onDismissRequest = { exit() }, title = { Text(selected.label) },
                    text = { Text("Allow access for this check. No audio or images are uploaded.") },
                    confirmButton = { Button(onClick = { request.launch(permission) }) { Text("Continue") } },
                    dismissButton = { TextButton(onClick = { finish("skipped") }) { Text("Skip") } })
            } else when (selected.id) {
                "touch" -> FullScreenTouchTest({ pct, pass ->
                    coverage = pct
                    finish(if (pass) "passed" else "failed")
                }, ::exit)
                "sys_display" -> FullScreenDisplayTest({ defects -> finish(if (defects) "failed" else "passed") }, ::exit)
                else -> InteractiveCheck(selected.id,selected.label,::finish,::exit)
            }
        }
        return
    }

    val current = report
    val screen = when {
        busy != null -> "busy"
        synced -> "done"
        current != null -> "report"
        inSuite -> "tests"
        else -> "home"
    }
    Surface(Modifier.fillMaxSize(),color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (inSuite || context.packageName != "com.saferesale.diagnosis")
                    IconButton(onClick = ::exit) { Icon(Icons.Default.ArrowBack,"Back") }
                Image(painterResource(R.drawable.diagnosis_logo),null,Modifier.size(48.dp).clip(CircleShape))
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text("SafeResale", style = MaterialTheme.typography.titleLarge)
                    Text("DIAGNOSIS", style = MaterialTheme.typography.labelSmall,letterSpacing = 2.sp)
                }
                if (inSuite) Text(if (session == null) "Local" else "Paired",style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.background(BrandLime,CircleShape).padding(horizontal = 14.dp,vertical = 7.dp),color = BrandInk)
            }
            error?.let { Text(it,Modifier.padding(horizontal = 18.dp,vertical = 6.dp),color = MaterialTheme.colorScheme.error) }
            key(screen) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (screen) {
                        "busy" -> InkPanel {
                            Column(Modifier.padding(26.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                                CircularProgressIndicator(color = BrandLime)
                                Text(busy.orEmpty(),color = Color.White,style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        "home" -> {
                            InkPanel {
                                Column(Modifier.padding(22.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.PhonelinkSetup,null,tint = BrandLime)
                                        Spacer(Modifier.width(8.dp))
                                        Text(displayName,style = MaterialTheme.typography.labelLarge,color = BrandLime)
                                    }
                                    Text("Check your phone",style = MaterialTheme.typography.headlineLarge,color = Color.White)
                                    Text("Test the screen, cameras, sound and sensors. Your results stay on this phone.", color = Color.White.copy(.84f))
                                    Button(onClick = { error = null; inSuite = true },modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = BrandLime,contentColor = BrandInk)) {
                                        Text("Start a local check",style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                            }
                            Text("Testing for a listing?",Modifier.padding(top = 10.dp),style = MaterialTheme.typography.titleLarge)
                            Text("Enter the code from My Ads to link this phone. Review your results before sharing.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedTextField(value = token,onValueChange = { token = it.trim(); error = null },
                                label = { Text("Pairing code") },singleLine = true,modifier = Modifier.fillMaxWidth())
                            Button(onClick = ::pair,enabled = token.isNotBlank(),modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                                Text("Connect to listing")
                            }
                        }
                        "tests" -> {
                            InkPanel {
                                Column(Modifier.padding(20.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(displayName,color = BrandLime,style = MaterialTheme.typography.labelLarge)
                                    Text("${results.size} of ${checks.size} reviewed",color = Color.White,style = MaterialTheme.typography.headlineMedium)
                                    LinearProgressIndicator(progress = { results.size.toFloat()/checks.size }, modifier = Modifier.fillMaxWidth(),
                                        color = BrandLime,trackColor = Color.White.copy(.24f))
                                    Text("${results.values.count { it == "passed" }} passed  ·  ${issueCount(results.values.count { it == "failed" })}",
                                        color = Color.White,style = MaterialTheme.typography.bodyMedium)
                                    if (results.size < checks.size) Button(onClick = {
                                        guided = true
                                        active = checks.first { it.id !in results }
                                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = BrandLime,contentColor = BrandInk)) {
                                        Text(if (results.isEmpty()) "Start guided tests" else "Continue guided tests")
                                    }
                                }
                            }
                            checks.groupBy { it.group }.forEach { (label,items) ->
                                Text(label,style = MaterialTheme.typography.titleLarge)
                                Surface(shape = RoundedCornerShape(22.dp)) {
                                    Column {
                                        items.forEach { check ->
                                            Row(Modifier.fillMaxWidth().clickable { guided = false; active = check }
                                                .padding(14.dp),verticalAlignment = Alignment.CenterVertically) {
                                                Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceVariant,RoundedCornerShape(14.dp)),
                                                    contentAlignment = Alignment.Center) { Icon(check.icon,null,Modifier.size(21.dp)) }
                                                Text(check.label,Modifier.weight(1f).padding(horizontal = 10.dp),style = MaterialTheme.typography.titleMedium)
                                                results[check.id]?.let { ResultLabel(it) }
                                                Icon(Icons.Default.ChevronRight,null,Modifier.size(20.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "report" -> {
                            val tests = current.orEmpty().filterNot { it.id == "sys_functional" }
                            ScorePanel(null,"Check summary","${tests.count { it.status == "passed" }} passed",
                                "${issueCount(tests.count { it.status == "failed" })}  ·  ${tests.count { it.status !in listOf("passed","failed") }} unconfirmed")
                            if (session != null) Text("Skipped checks may reduce your listing score. Return to tests to finish them before sending.")
                            Text("Test results",style = MaterialTheme.typography.headlineSmall)
                            Surface(shape = RoundedCornerShape(22.dp)) {
                                Column(Modifier.padding(horizontal = 16.dp)) {
                                    tests.forEach { test ->
                                        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(titles[test.id] ?: test.id,style = MaterialTheme.typography.titleMedium)
                                                if (test.value != null) Text("${test.value} ${test.unit.orEmpty()}",style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            ResultLabel(test.status)
                                        }
                                    }
                                }
                            }
                            OutlinedButton(onClick = ::exit, modifier = Modifier.fillMaxWidth()) { Text("Return to tests") }
                        }
                        "done" -> ScorePanel(score,"Listing report","Report sent",
                            if (score == null) "Score unavailable. Check the listing for updates." else "Your diagnostic score is linked to the listing.")
                    }
                }
            }
            if (screen == "tests" || screen == "report" || screen == "done") Surface(shadowElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp,vertical = 10.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (screen == "tests") Text("Review also checks battery, sensors, Wi-Fi, Bluetooth and GPS. Untested items are marked skipped.",
                        style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = {
                        when {
                            screen == "tests" -> review()
                            screen == "report" && session != null -> send()
                            screen == "report" -> { inSuite = false; report = null; results = hashMapOf(); coverage = 0 }
                            else -> onComplete()
                        }
                    },modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(when {
                            screen == "tests" -> "Review results"
                            screen == "report" && session != null -> "Send report to listing"
                            else -> "Done"
                        })
                    }
                }
            }
        }
    }
}

internal fun diagnosticLabel(id: String) = titles[id] ?: id.replace('_', ' ')

@Composable
internal fun ResultLabel(status: String) {
    val bg = when(status) {
        "passed" -> BrandLime
        "failed" -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    Text(when(status) {
        "permission_required" -> "No access"
        "failed" -> "Issue"
        else -> status.replaceFirstChar { it.uppercase() }
    },Modifier.background(bg,CircleShape).padding(horizontal = 10.dp,vertical = 5.dp),
        color = if (status == "passed") BrandInk else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.labelMedium)
}
