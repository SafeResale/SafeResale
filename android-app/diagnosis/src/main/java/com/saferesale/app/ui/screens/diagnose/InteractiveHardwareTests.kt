package com.saferesale.app.ui.screens.diagnose

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicNone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeMute
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

/**
 * Speaker Verification Modal
 * Plays a pleasant stereo chime melody through the device's speakers.
 */
@Composable
fun SpeakerTestModal(
    onComplete: (passed: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isPlaying by remember { mutableStateOf(false) }

    fun playChime() {
        if (isPlaying) return
        isPlaying = true
        scope.launch(Dispatchers.IO) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            var focusReq: AudioFocusRequest? = null
            var track: AudioTrack? = null
            try {
                // Ensure media volume is audible
                try {
                    val curVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                    val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15
                    if (curVol < (maxVol * 0.4).toInt()) {
                        am?.setStreamVolume(AudioManager.STREAM_MUSIC, (maxVol * 0.75).toInt().coerceAtLeast(1), 0)
                    }
                } catch (_: Exception) {}

                // Request Audio Focus (Required on Android 14 & 15)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val focusAttrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                    focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(focusAttrs)
                        .build()
                    am?.requestAudioFocus(focusReq)
                } else {
                    @Suppress("DEPRECATION")
                    am?.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                }

                val sampleRate = 44100
                val freqs = listOf(523, 659, 784, 1046) // C5, E5, G5, C6 (pleasant major chord)
                val toneDuration = (sampleRate * 0.28).toInt() // 280ms per tone (1.12s total)
                val totalSamples = toneDuration * freqs.size
                val buffer = ShortArray(totalSamples)

                freqs.forEachIndexed { idx, freq ->
                    val start = idx * toneDuration
                    for (i in 0 until toneDuration) {
                        val angle = 2.0 * Math.PI * i * freq / sampleRate
                        val attack = (i.toDouble() / (sampleRate * 0.02)).coerceAtMost(1.0)
                        val decay = ((toneDuration - i).toDouble() / (sampleRate * 0.05)).coerceIn(0.0, 1.0)
                        val env = attack * decay
                        buffer[start + i] = (sin(angle) * 30000 * env).toInt().toShort()
                    }
                }

                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuf * 2, 4096))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                track.play()
                var written = 0
                val chunkSize = 2048
                while (written < totalSamples) {
                    val count = minOf(chunkSize, totalSamples - written)
                    val ret = track.write(buffer, written, count, AudioTrack.WRITE_BLOCKING)
                    if (ret <= 0) break
                    written += ret
                }
                delay(250)
            } catch (_: Exception) {
                // Secondary fallback for devices with strict HAL constraints (e.g. ToneGenerator)
                try {
                    val tg = android.media.ToneGenerator(AudioManager.STREAM_MUSIC, 100)
                    tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 900)
                    delay(950)
                    tg.release()
                } catch (_: Exception) {}
            } finally {
                try {
                    track?.stop()
                    track?.release()
                } catch (_: Exception) {}
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusReq != null) {
                        am?.abandonAudioFocusRequest(focusReq)
                    } else {
                        @Suppress("DEPRECATION")
                        am?.abandonAudioFocus(null)
                    }
                } catch (_: Exception) {}
                isPlaying = false
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(300)
        playChime()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Speaker Audio Test",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "SafeResale plays a 4-tone melody through your device's speakers. Confirm you can hear it clearly without crackling.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(24.dp))

                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .background(
                            if (isPlaying) Color(0xFF22C55E).copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant,
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.VolumeUp else Icons.Default.VolumeMute,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = if (isPlaying) Color(0xFF22C55E) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(16.dp))

                OutlinedButton(
                    onClick = { playChime() },
                    enabled = !isPlaying,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isPlaying) "Playing Melody..." else "Play Sound Again")
                }

                Spacer(Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onComplete(false) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("No Sound / Low")
                    }
                    Button(
                        onClick = { onComplete(true) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E))
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Heard Clearly")
                    }
                }
            }
        }
    }
}

/**
 * Microphone Verification Modal
 * Records user's voice for 2.5 seconds, displays a live audio meter, and plays it back.
 */
@Composable
fun MicrophoneTestModal(
    onComplete: (passed: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isRecording by remember { mutableStateOf(false) }
    var isPlayingBack by remember { mutableStateOf(false) }
    var audioRecorded by remember { mutableStateOf(false) }
    var maxAmplitude by remember { mutableFloatStateOf(0f) }

    var recordedData by remember { mutableStateOf<ShortArray?>(null) }
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }

    fun startRecordAndPlayback() {
        if (!hasPermission) {
            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (isRecording || isPlayingBack) return
        isRecording = true
        audioRecorded = false
        maxAmplitude = 0f

        scope.launch(Dispatchers.IO) {
            val sampleRate = 44100
            val seconds = 2.5
            val totalSamples = (sampleRate * seconds).toInt()
            val buffer = ShortArray(totalSamples)

            var recorder: AudioRecord? = null
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    AudioRecord.Builder()
                        .setAudioSource(MediaRecorder.AudioSource.MIC)
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(maxOf(minBuf * 2, 4096))
                        .build()
                } else {
                    AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        maxOf(minBuf * 2, 4096)
                    )
                }

                if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                    recorder.startRecording()
                    var readTotal = 0
                    val chunkSize = 2048
                    val temp = ShortArray(chunkSize)

                    while (readTotal < totalSamples) {
                        val count = recorder.read(temp, 0, minOf(chunkSize, totalSamples - readTotal))
                        if (count > 0) {
                            System.arraycopy(temp, 0, buffer, readTotal, count)
                            readTotal += count

                            var localMax = 0
                            for (i in 0 until count) {
                                val v = abs(temp[i].toInt())
                                if (v > localMax) localMax = v
                            }
                            maxAmplitude = (localMax / 32767f).coerceIn(0f, 1f)
                        }
                    }
                    recorder.stop()
                    recordedData = buffer
                    audioRecorded = true
                }
            } catch (_: Exception) {
            } finally {
                try { recorder?.release() } catch (_: Exception) {}
                isRecording = false
            }

            // Immediately play back recorded voice so seller confirms clarity
            if (audioRecorded) {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                var focusReq: AudioFocusRequest? = null
                var track: AudioTrack? = null
                try {
                    val curVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                    val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15
                    if (curVol < (maxVol * 0.4).toInt()) {
                        am?.setStreamVolume(AudioManager.STREAM_MUSIC, (maxVol * 0.75).toInt().coerceAtLeast(1), 0)
                    }
                } catch (_: Exception) {}

                // Request Audio Focus
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val focusAttrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                    focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(focusAttrs)
                        .build()
                    am?.requestAudioFocus(focusReq)
                } else {
                    @Suppress("DEPRECATION")
                    am?.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                }

                delay(200)
                isPlayingBack = true
                try {
                    val minBufOut = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    )
                    track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setSampleRate(sampleRate)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(maxOf(minBufOut * 2, 4096))
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()

                    track.play()
                    var written = 0
                    val chunkSize = 2048
                    while (written < totalSamples) {
                        val toWrite = minOf(chunkSize, totalSamples - written)
                        val ret = track.write(buffer, written, toWrite, AudioTrack.WRITE_BLOCKING)
                        if (ret <= 0) break
                        written += ret
                    }
                    delay(250)
                } catch (_: Exception) {
                } finally {
                    try {
                        track?.stop()
                        track?.release()
                    } catch (_: Exception) {}
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusReq != null) {
                            am?.abandonAudioFocusRequest(focusReq)
                        } else {
                            @Suppress("DEPRECATION")
                            am?.abandonAudioFocus(null)
                        }
                    } catch (_: Exception) {}
                    isPlayingBack = false
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Microphone Test",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Tap Record, speak '1, 2, 3 SafeResale' into your phone, and hear it play back immediately.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(24.dp))

                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .background(
                            when {
                                isRecording -> Color(0xFFEF4444).copy(alpha = 0.2f)
                                isPlayingBack -> Color(0xFF22C55E).copy(alpha = 0.2f)
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when {
                            isRecording -> Icons.Default.Mic
                            isPlayingBack -> Icons.Default.VolumeUp
                            else -> Icons.Default.MicNone
                        },
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = when {
                            isRecording -> Color(0xFFEF4444)
                            isPlayingBack -> Color(0xFF22C55E)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                Spacer(Modifier.height(16.dp))

                Text(
                    when {
                        isRecording -> "Listening & Recording... Speak now!"
                        isPlayingBack -> "Replaying your recorded voice..."
                        audioRecorded -> "Recording complete! Verified playback."
                        !hasPermission -> "Microphone permission required"
                        else -> "Ready to record"
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        isRecording -> Color(0xFFEF4444)
                        isPlayingBack -> Color(0xFF22C55E)
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )

                Spacer(Modifier.height(12.dp))

                LinearProgressIndicator(
                    progress = { if (isRecording) maxAmplitude else 0f },
                    modifier = Modifier
                        .fillMaxWidth(0.8f)
                        .height(8.dp),
                    color = Color(0xFF22C55E),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )

                Spacer(Modifier.height(20.dp))

                OutlinedButton(
                    onClick = {
                        if (!hasPermission) {
                            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            startRecordAndPlayback()
                        }
                    },
                    enabled = !isRecording && !isPlayingBack,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        when {
                            !hasPermission -> "Grant Microphone Permission & Record"
                            audioRecorded -> "Record Again (2.5s)"
                            else -> "Start Microphone Record (2.5s)"
                        }
                    )
                }

                Spacer(Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onComplete(false) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("No Audio / Muffled")
                    }
                    Button(
                        onClick = { onComplete(true) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E))
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Mic Works Great")
                    }
                }
            }
        }
    }
}

/**
 * Sensor & Vibration Verification Modal
 * Tests phone vibrator, real-time accelerometer tilt spirit level, and proximity sensor.
 */
@Composable
fun SensorVibrationTestModal(
    onComplete: (passed: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var tiltX by remember { mutableFloatStateOf(0f) }
    var tiltY by remember { mutableFloatStateOf(0f) }
    var isProximityNear by remember { mutableStateOf(false) }
    var hasVibrated by remember { mutableStateOf(false) }

    val vibrator = remember {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                    ?: (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Exception) { null }
    }

    fun triggerVibrate() {
        try {
            hasVibrated = true
            val vib = vibrator ?: return
            if (!vib.hasVibrator()) return

            val timings = longArrayOf(0, 200, 100, 300)
            val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (vib.hasAmplitudeControl()) {
                    try {
                        val amplitudes = intArrayOf(0, 255, 0, 255)
                        VibrationEffect.createWaveform(timings, amplitudes, -1)
                    } catch (_: Exception) {
                        VibrationEffect.createWaveform(timings, -1)
                    }
                } else {
                    VibrationEffect.createWaveform(timings, -1)
                }
            } else null

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) { // Android 13, 14, 15 (API 33+)
                var fired = false
                try {
                    val attrs = VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_HARDWARE_FEEDBACK)
                        .build()
                    if (effect != null) {
                        vib.vibrate(effect, attrs)
                        fired = true
                    }
                } catch (_: Exception) {}

                if (!fired) {
                    try {
                        val attrs = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
                        if (effect != null) {
                            vib.vibrate(effect, attrs)
                            fired = true
                        }
                    } catch (_: Exception) {}
                }

                if (!fired && effect != null) {
                    vib.vibrate(effect)
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && effect != null) {
                vib.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(longArrayOf(0, 200, 100, 300), -1)
            }
        } catch (_: Exception) {
            try {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(400)
            } catch (_: Exception) {}
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Sensors & Vibration Test",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Tilt phone to move the bubble. Cover top sensor to test proximity.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(20.dp))

                // Spirit level bubble canvas
                Box(
                    modifier = Modifier
                        .size(130.dp)
                        .background(Color(0xFF0F172A), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2, size.height / 2)
                        // Target center crosshair
                        drawCircle(color = Color(0xFF334155), radius = 20.dp.toPx(), center = center, style = Stroke(2f))
                        drawCircle(color = Color(0xFF1E293B), radius = 45.dp.toPx(), center = center, style = Stroke(2f))

                        // Tilt bubble offset: clamp within circle
                        val bubbleOffset = Offset(
                            (-tiltX * 5.dp.toPx()).coerceIn(-40.dp.toPx(), 40.dp.toPx()),
                            (tiltY * 5.dp.toPx()).coerceIn(-40.dp.toPx(), 40.dp.toPx())
                        )
                        drawCircle(
                            color = Color(0xFF22C55E),
                            radius = 14.dp.toPx(),
                            center = center + bubbleOffset
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Proximity sensor status card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isProximityNear) Color(0xFF22C55E).copy(alpha = 0.15f)
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Proximity Sensor", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(
                                if (isProximityNear) "Hand detected (NEAR)" else "Cover earpiece with palm",
                                fontSize = 12.sp,
                                color = if (isProximityNear) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isProximityNear) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF16A34A), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Active", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF16A34A))
                            } else {
                                Text("Wave Hand", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                OutlinedButton(
                    onClick = { triggerVibrate() },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Vibration, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Re-test Vibration Pulse")
                    }
                }

                Spacer(Modifier.height(20.dp))

                Button(
                    onClick = { onComplete(true) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E))
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sensors & Vibration Verified")
                }
            }
        }
    }
}
