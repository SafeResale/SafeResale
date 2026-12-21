package com.saferesale.app.ui

import com.saferesale.app.data.marketplace.MarketplaceRepository
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.saferesale.app.data.ApiClient
import com.saferesale.app.data.ConfirmReq
import com.saferesale.app.data.UploadTokenReq
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.atan2

/** Required angles — every listing needs these six. */
val REQUIRED_ANGLES = listOf("front", "back", "left", "right", "top", "bottom")
/** Optional bonus angles — the 45° shots add coverage but are not required. */
val OPTIONAL_ANGLES = listOf("front_45", "back_45")
val ANGLES = REQUIRED_ANGLES + OPTIONAL_ANGLES

fun isOptionalAngle(angle: String): Boolean = angle in OPTIONAL_ANGLES

private data class AngleGuide(val label: String, val hint: String)

private val ANGLE_GUIDES = mapOf(
    "front" to AngleGuide("Front", "Camera straight ahead, centered in front of the product."),
    "back" to AngleGuide("Back", "Move directly behind the product, shoot the back face."),
    "left" to AngleGuide("Left", "Shoot from the left side, 90° from the front face."),
    "right" to AngleGuide("Right", "Shoot from the right side, 90° from the front face."),
    "top" to AngleGuide("Top", "Hold the camera directly above, pointing straight down."),
    "bottom" to AngleGuide("Bottom", "Camera below the product, pointing up into the underside."),
    "front_45" to AngleGuide("Front 45°", "Angle the camera exactly 45° from the front face."),
    "back_45" to AngleGuide("Back 45°", "Mirror shot: angle the camera exactly 45° from the back face."),
)

private fun guideVector(angle: String): Pair<Offset, Boolean> = when (angle) {
    "front" -> Offset(0f, -1f) to false
    "back" -> Offset(0f, 1f) to false
    "left" -> Offset(-1f, 0f) to false
    "right" -> Offset(1f, 0f) to false
    "top" -> Offset(0f, -0.65f) to false
    "bottom" -> Offset(0f, 0.95f) to false
    "front_45" -> Offset(-0.7071f, -0.7071f) to true
    "back_45" -> Offset(0.7071f, 0.7071f) to true
    else -> Offset(0f, -1f) to false
}

/** On-device blur gate: variance of Laplacian on a downscaled grayscale
 *  thumbnail. Higher = sharper. Threshold ~100 rejects motion-blur/dark frames
 *  before any bytes leave the device (R-CAPTURE-03). */
fun laplacianVariance(jpeg: ByteArray): Double {
    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, boundsOpts)
    val origW = boundsOpts.outWidth
    val origH = boundsOpts.outHeight
    if (origW < 3 || origH < 3) return 0.0

    var sampleSize = 1
    val maxDim = maxOf(origW, origH)
    while (maxDim / (sampleSize * 2) >= 600) {
        sampleSize *= 2
    }

    val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, opts) ?: return 0.0
    val w = bmp.width
    val h = bmp.height
    if (w < 3 || h < 3) return 0.0
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    val gray = DoubleArray(w * h) { i ->
        val c = px[i]
        (0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF))
    }
    var sum = 0.0
    var sumSq = 0.0
    var n = 0
    for (y in 1 until h - 1) for (x in 1 until w - 1) {
        val lap = -4 * gray[y * w + x] + gray[y * w + x - 1] + gray[y * w + x + 1] +
            gray[(y - 1) * w + x] + gray[(y + 1) * w + x]
        sum += lap
        sumSq += lap * lap
        n++
    }
    if (n == 0) return 0.0
    val mean = sum / n
    return sumSq / n - mean * mean
}

const val BLUR_THRESHOLD = 15.0

data class AngleState(val angle: String, val status: String, val detail: String = "")
// status: pending | captured | uploaded | failed

@Composable
private fun AngleGuideDiagram(angle: String) {
    val (dir, is45) = guideVector(angle)
    val accent = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.fillMaxWidth().height(120.dp)) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val prodW = w * 0.30f
        val prodH = h * 0.30f
        drawRoundRect(
            color = accent,
            topLeft = Offset(cx - prodW / 2f, cy - prodH / 2f),
            size = Size(prodW, prodH),
            cornerRadius = CornerRadius(6.dp.toPx())
        )
        val dist = h * 0.36f
        val cam = Offset(cx + dir.x * dist, cy + dir.y * dist)
        drawLine(
            color = outline,
            start = Offset(cx, cy),
            end = cam,
            strokeWidth = 2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
        )
        val rot = Math.toDegrees(atan2(dir.y.toDouble(), dir.x.toDouble())).toFloat() + 90f
        rotate(rot, pivot = cam) {
            drawRoundRect(
                color = outline,
                topLeft = Offset(cam.x - 9.dp.toPx(), cam.y - 17.dp.toPx()),
                size = Size(18.dp.toPx(), 34.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx())
            )
            drawCircle(color = accent, radius = 3.dp.toPx(), center = cam)
        }
        if (is45) {
            val label = Offset((cx + cam.x) / 2f, (cy + cam.y) / 2f)
            drawCircle(color = accent, radius = 15.dp.toPx(), center = label)
            val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.WHITE
                textSize = 16.dp.toPx()
                isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
            }
            drawContext.canvas.nativeCanvas.drawText("45°", label.x, label.y + 5.dp.toPx(), paint)
        }
    }
}

@Composable
private fun AngleGuideCard(angle: String, step: Int) {
    val guide = ANGLE_GUIDES[angle] ?: AngleGuide(angle, "")
    Card(Modifier.padding(12.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Guide · ${guide.label}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("$step/8", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(guide.hint, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            AngleGuideDiagram(angle)
            Text(
                "Keep the item in focus and fill the frame.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun CaptureScreen(token: String?, listingId: String?, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var idx by remember { mutableStateOf(0) }
    var states by remember { mutableStateOf(ANGLES.map { AngleState(it, "pending") }) }
    var busy by remember { mutableStateOf(false) }
    var restoring by remember(listingId) { mutableStateOf(true) }
    var msg by remember { mutableStateOf("") }
    var hasCamPerm by remember {
        mutableStateOf(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasCamPerm = ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    var imageCapture: ImageCapture? by remember { mutableStateOf(null) }

    LaunchedEffect(Unit) { if (!hasCamPerm) permLauncher.launch(Manifest.permission.CAMERA) }

    fun setState(angle: String, status: String, detail: String = "") {
        states = states.map { if (it.angle == angle) it.copy(status = status, detail = detail) else it }
    }

    LaunchedEffect(listingId, token) {
        restoring = true
        try {
            if (listingId != null) {
                val existing = MarketplaceRepository.images(token, listingId)
                    .filter { it.stored_key.isNotBlank() }.map { it.angle }.toSet()
                states = ANGLES.map { AngleState(it, if (it in existing) "uploaded" else "pending") }
                idx = ANGLES.indexOfFirst { it !in existing }.takeIf { it >= 0 } ?: 0
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            msg = "Could not load earlier photos. Reopen this draft to retry."
        } finally {
            restoring = false
        }
    }

    suspend fun uploadCurrent(bytes: ByteArray, angle: String, mime: String, filename: String) {
        val auth = "Bearer $token"
        val lid = listingId ?: throw RuntimeException("No listing — restart the check from Home")
        // 1) token
        val tok = ApiClient.service.uploadToken(
            lid, UploadTokenReq(angle, filename, mime, bytes.size), auth)
        val uploadUrl = tok["upload_url"] as? String ?: throw RuntimeException("No upload_url")
        val key = tok["key"] as? String ?: throw RuntimeException("No storage key")
        val upToken = tok["upload_token"] as? String ?: throw RuntimeException("No upload token")
        // 2) bytes (authorized: key is bound to our upload token)
        ApiClient.putBytes(uploadUrl, bytes, mime, auth)
        // 3) confirm (server re-hashes + runs OpenCV quality)
        val blur = withContext(Dispatchers.Default) { laplacianVariance(bytes) }
        ApiClient.service.confirmUpload(lid, ConfirmReq(
            upload_token = upToken,
            stored_key = key,
            angle = angle,
            quality = mapOf("blur" to blur, "passed" to (blur >= BLUR_THRESHOLD), "method" to "laplacian-variance")
        ), auth)
        setState(angle, "uploaded", "blur ${blur.toInt()}")
    }

    /** Shared gate: blur-check then upload. Used by camera capture and gallery picks. */
    suspend fun processBytes(angle: String, bytes: ByteArray, mime: String, filename: String) {
        val blur = withContext(Dispatchers.Default) { laplacianVariance(bytes) }
        if (blur < BLUR_THRESHOLD) {
            setState(angle, "captured", "too blurry (${blur.toInt()} < ${BLUR_THRESHOLD.toInt()}) — retake or pick another")
            msg = "$angle too blurry (score ${blur.toInt()}). Hold steady and retake, or pick another photo."
        } else {
            msg = "Uploading $angle…"
            uploadCurrent(bytes, angle, mime, filename)
            val requiredDone = REQUIRED_ANGLES.all { a -> states.any { it.angle == a && it.status == "uploaded" } }
            msg = if (requiredDone) "$angle uploaded — all required angles done, press Done." else "$angle uploaded."
            val missing = states.indexOfFirst { it.angle in REQUIRED_ANGLES && it.status != "uploaded" }
            if (missing >= 0) idx = missing else if (idx < ANGLES.lastIndex) idx++
        }
    }

    // Manual upload: pick a photo from the gallery for the current angle.
    // Same on-device blur gate + token → PUT → confirm pipeline as the camera.
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val angle = ANGLES[idx]
        busy = true
        scope.launch {
            try {
                val mime = ctx.contentResolver.getType(uri) ?: "image/jpeg"
                if (mime !in setOf("image/jpeg", "image/png", "image/webp")) {
                    msg = "Only jpeg/png/webp supported (got $mime)"
                    return@launch
                }
                val bytes = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw RuntimeException("Could not read picked image")
                }
                if (bytes.size > 10 * 1024 * 1024) {
                    msg = "Image too large (${bytes.size / 1024} KB, max 10 MB)"
                    return@launch
                }
                val name = (uri.lastPathSegment ?: "gallery.jpg").substringAfterLast('/').takeLast(60)
                processBytes(angle, bytes, mime, name)
            } catch (e: Exception) {
                setState(angle, "failed", e.message ?: "error")
                msg = "$angle failed: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    fun captureAndUpload() {
        val cap = imageCapture ?: run { msg = "Camera not ready yet"; return }
        if (token == null || listingId == null) { msg = "Login + listing required"; return }
        val angle = ANGLES[idx]
        busy = true
        msg = "Capturing $angle…"
        val file = File(ctx.cacheDir, "cap_${angle}_${System.currentTimeMillis()}.jpg")
        cap.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(ctx),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(out: ImageCapture.OutputFileResults) {
                    scope.launch {
                        try {
                            val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                            processBytes(angle, bytes, "image/jpeg", "$angle.jpg")
                        } catch (e: Exception) {
                            setState(angle, "failed", e.message ?: "error")
                            msg = "$angle failed: ${e.message}"
                        } finally {
                            busy = false
                        }
                    }
                }
                override fun onError(e: ImageCaptureException) {
                    busy = false
                    msg = "Capture failed: ${e.message}"
                }
            }
        )
    }

    val uploaded = states.count { it.status == "uploaded" }
    val requiredUploaded = states.count { it.status == "uploaded" && it.angle in REQUIRED_ANGLES }
    val requiredDone = requiredUploaded >= REQUIRED_ANGLES.size
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        val optionalTag = if (isOptionalAngle(ANGLES[idx])) "  (optional)" else ""
        val angleName = ANGLES[idx].replace("_45", " 45 degrees").replaceFirstChar { it.uppercase() }
        Text("${idx + 1}/8   $angleName$optionalTag", modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
        Text(
            "Uploaded $requiredUploaded/${REQUIRED_ANGLES.size} required · $uploaded/8 with 45° bonus",
            modifier = Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium
        )
        if (!hasCamPerm) {
            Text("Camera permission is required for capture.", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            Button(onClick = { permLauncher.launch(Manifest.permission.CAMERA) }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("Grant camera") }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(factory = { c ->
                PreviewView(c).also { pv ->
                    val fut = ProcessCameraProvider.getInstance(c)
                    fut.addListener({
                        val provider = fut.get()
                        val preview = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                        val cap = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                        imageCapture = cap
                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, preview, cap)
                    }, ContextCompat.getMainExecutor(c))
                }
            }, modifier = Modifier.fillMaxSize())
            AngleGuideCard(ANGLES[idx], idx + 1)
        }
        if (msg.isNotEmpty()) Text(msg, modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodyMedium)
        LazyColumn(Modifier.height(120.dp).padding(horizontal = 16.dp)) {
            items(states) { s ->
                val color = when (s.status) {
                    "uploaded" -> MaterialTheme.colorScheme.primary
                    "failed" -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                ListItem(
                    headlineContent = { Text(if (isOptionalAngle(s.angle)) "${s.angle} (optional)" else s.angle) },
                    supportingContent = { s.detail.takeIf { it.isNotEmpty() }?.let { Text(it) } },
                    trailingContent = { Badge(containerColor = color, contentColor = androidx.compose.ui.graphics.Color.White) { Text(s.status) } }
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Button(onClick = { idx-- }, enabled = idx > 0 && !busy && !restoring) { Text("Back") }
            Button(onClick = { captureAndUpload() }, enabled = !busy && !restoring && hasCamPerm && imageCapture != null) {
                Text(if (busy) "Working…" else "Capture")
            }
            Button(onClick = { galleryLauncher.launch("image/*") }, enabled = !busy && !restoring) { Text("Gallery") }
            Button(onClick = onDone, enabled = requiredDone && !busy && !restoring) { Text("Done") }
        }
    }
}
