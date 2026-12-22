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

import android.media.*
import android.content.Context
import android.hardware.*
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.viewinterop.AndroidView
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.*

private const val RATE = 16000

private suspend fun play(samples: ShortArray) = withContext(Dispatchers.IO) {
    val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
        .setBufferSizeInBytes(samples.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
    try {
        check(track.write(samples, 0, samples.size) == samples.size)
        track.play()
        delay(samples.size * 1000L / RATE + 120)
        check(track.playbackHeadPosition >= samples.size * .95)
    } finally { track.release() }
}

@Suppress("MissingPermission")
private suspend fun record(onLevel: (Float) -> Unit) = withContext(Dispatchers.IO) {
    val audio = AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT, maxOf(8192, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)))
    val samples = ShortArray(RATE * 3)
    try {
        audio.startRecording()
        var offset = 0
        withTimeout(6000) {
            while (offset < samples.size) {
                ensureActive()
                val count = audio.read(samples, offset, minOf(800, samples.size-offset), AudioRecord.READ_NON_BLOCKING)
                check(count >= 0)
                if (count == 0) delay(15) else {
                    val peak = (offset until offset+count).maxOf { abs(samples[it].toInt()) }
                    onLevel(peak / 32768f)
                    offset += count
                }
            }
        }
        check(samples.any { abs(it.toInt()) > 64 }) { "No signal" }
        samples
    } finally { audio.release() }
}

@Composable
internal fun InteractiveCheck(id: String, name: String, onResult: (String) -> Unit, exit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf("") }
    var level by remember { mutableFloatStateOf(0f) }
    val instruction = when (id) {
        "speaker" -> "Disconnect headphones. Set a comfortable media volume and listen for four clear tones."
        "microphone" -> "Speak for three seconds. Listen to the replay. Audio stays in memory and is never uploaded."
        "camera", "front_camera" -> "Check that the live preview is sharp and responsive. No photos are saved."
        "buttons" -> "Press both volume buttons. The test won’t change the volume."
        "multitouch" -> "Place two fingers on the pad at the same time."
        "motion" -> "Tilt your phone to the left and right to move the dot to both edges."
        "proximity" -> "Cover the top sensor with your hand, then move it away."
        else -> "Hold the phone and check for two short pulses."
    }
    BackHandler(onBack = exit)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()
        .verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = exit) { Icon(Icons.Default.Close, "Exit test") }
        }
        Text(instruction, style = MaterialTheme.typography.bodyLarge)
        when (id) {
            "camera", "front_camera" -> LivePreview(id == "front_camera", { ready = it }, { hint = it })
            "motion", "proximity" -> MotionCheck(id, { ready = true }, { hint = it })
            "buttons" -> {
                val focus = remember { FocusRequester() }
                var up by remember { mutableStateOf(false) }
                var down by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { focus.requestFocus() }
                InkPanel(Modifier.focusRequester(focus).onPreviewKeyEvent {
                    when (it.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_VOLUME_UP -> up = true
                        KeyEvent.KEYCODE_VOLUME_DOWN -> down = true
                        else -> return@onPreviewKeyEvent false
                    }
                    ready = up && down
                    true
                }.focusable()) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 60.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        listOf("−" to down, "+" to up).forEach { (label,ok) ->
                            Box(Modifier.size(80.dp).background(if (ok) BrandLime else Color.White, CircleShape), contentAlignment = Alignment.Center) {
                                Text(label, color = BrandInk, style = MaterialTheme.typography.displaySmall)
                            }
                        }
                    }
                }
            }
            "multitouch" -> FingerPad { ready = true }
            else -> {
                InkPanel {
                    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        Icon(when(id) {
                            "speaker" -> Icons.Default.VolumeUp
                            "microphone" -> Icons.Default.Mic
                            else -> Icons.Default.Vibration
                        }, null, Modifier.size(72.dp), tint = BrandLime)
                        if (id == "microphone") LinearProgressIndicator(progress = { (level * 4).coerceIn(0f,1f) },
                            color = BrandLime, trackColor = Color.White.copy(.2f))
                        Button(enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = BrandLime, contentColor = BrandInk),
                            onClick = {
                                busy = true
                                ready = false
                                hint = ""
                                scope.launch {
                                    try {
                                        when (id) {
                                            "speaker" -> {
                                                hint = "Playing four tones…"
                                                val notes = listOf(440,554,659,880)
                                                play(ShortArray(RATE * 2) { i ->
                                                    val t = (i % (RATE / 2)).toDouble() / RATE
                                                    (5500 * sin(2 * PI * notes[i * 2 / RATE] * t) * sin(2 * PI * t)).toInt().toShort()
                                                })
                                                hint = "Did you hear all four tones clearly?"
                                            }
                                            "microphone" -> {
                                                hint = "Recording…"
                                                val samples = record { level = it }
                                                hint = "Playing back…"
                                                play(samples)
                                                hint = "Did you hear your voice clearly?"
                                            }
                                            else -> {
                                                val vib = context.getSystemService(Vibrator::class.java)
                                                check(vib?.hasVibrator() == true)
                                                vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0,180,180,180),-1))
                                                delay(600)
                                                hint = "Did you feel both pulses?"
                                            }
                                        }
                                        ready = true
                                    } catch (e: Exception) {
                                        currentCoroutineContext().ensureActive()
                                        hint = if (id == "microphone") "No usable audio. Check microphone access and retry." else "Couldn’t run the check. Retry or mark the issue."
                                    } finally { busy = false }
                                }
                            }) {
                            Text(if (busy) "Testing…" else when(id) {
                                "speaker" -> "Play tones"
                                "microphone" -> "Record and replay"
                                else -> "Vibrate"
                            })
                        }
                    }
                }
            }
        }
        if (hint.isNotEmpty()) Text(hint, style = MaterialTheme.typography.titleMedium)
        Button(onClick = { onResult("passed") }, enabled = ready && !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
            Text("Works correctly")
        }
        OutlinedButton(onClick = { onResult("failed") }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
            Text("Report a problem")
        }
        TextButton(onClick = { onResult("skipped") }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Skip this test") }
    }
}

@Composable
private fun LivePreview(front: Boolean, ready: (Boolean) -> Unit, hint: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().height(315.dp).clip(RoundedCornerShape(24.dp)))
    DisposableEffect(owner,front) {
        val future = ProcessCameraProvider.getInstance(context)
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
        var closed = false
        val observer = androidx.lifecycle.Observer<PreviewView.StreamState> { ready(it == PreviewView.StreamState.STREAMING) }
        view.previewStreamState.observe(owner,observer)
        future.addListener({
            if (!closed) try {
                val camera = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                future.get().bindToLifecycle(owner,camera,preview)
            } catch (_: Exception) { hint("No live preview. Check camera access or retry.") }
        },ContextCompat.getMainExecutor(context))
        onDispose {
            closed = true
            view.previewStreamState.removeObserver(observer)
            if (future.isDone) runCatching { future.get().unbind(preview) }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun FingerPad(done: () -> Unit) {
    var points by remember { mutableStateOf(emptyList<androidx.compose.ui.geometry.Offset>()) }
    var peak by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(24.dp)).background(BrandInk)
        .pointerInteropFilter { e ->
            points = if (e.actionMasked in listOf(MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL)) emptyList()
                else (0 until e.pointerCount).map { androidx.compose.ui.geometry.Offset(e.getX(it), e.getY(it)) }
            peak = max(peak,points.size)
            if (peak >= 2) done()
            true
        }, contentAlignment = Alignment.Center) {
        Text("Peak · $peak", style = MaterialTheme.typography.headlineMedium, color = Color.White)
        Canvas(Modifier.matchParentSize()) { points.forEach { drawCircle(BrandLime, 30.dp.toPx(),it) } }
    }
}

@Composable
private fun MotionCheck(id: String, done: () -> Unit, hint: (String) -> Unit) {
    val manager = LocalContext.current.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    val proximity = id == "proximity"
    var x by remember { mutableFloatStateOf(0f) }
    var first by remember { mutableStateOf(false) }
    var second by remember { mutableStateOf(false) }
    DisposableEffect(manager,id) {
        val sensor = manager.getDefaultSensor(if (proximity) Sensor.TYPE_PROXIMITY else Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            override fun onSensorChanged(event: SensorEvent) {
                val value = event.values[0]
                x = if (proximity) {
                    if (value < event.sensor.maximumRange) -1f else 1f
                } else (-value / 4).coerceIn(-1f,1f)
                if (x <= -.95f) first = true
                if (x >= .95f && (!proximity || first)) second = true
                if (first && second) done()
            }
        }
        if (sensor == null || !manager.registerListener(listener,sensor,SensorManager.SENSOR_DELAY_UI)) hint("Sensor unavailable")
        onDispose { manager.unregisterListener(listener) }
    }
    InkPanel {
        Column(Modifier.fillMaxWidth().padding(26.dp)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (proximity) "Covered" else "Left",color = if (first) BrandLime else Color.White)
                Text(if (proximity) "Clear" else "Right",color = if (second) BrandLime else Color.White)
            }
            Canvas(Modifier.fillMaxWidth().height(125.dp)) {
                val r = 19.dp.toPx()
                drawLine(Color.White.copy(.3f),center.copy(x = r),center.copy(x = size.width-r),6f)
                drawCircle(BrandLime,r,center.copy(x = center.x + x * (center.x-r)))
            }
        }
    }
}
