package com.saferesale.app.diagnostics

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.media.AudioFormat
import android.media.AudioRecord
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import com.saferesale.app.data.audio.AudioInfoRepository
import com.saferesale.app.data.battery.BatteryInfoRepository
import com.saferesale.app.data.camera.CameraInfoRepository
import com.saferesale.app.data.cpu.CpuInfoRepository
import com.saferesale.app.data.gps.GpsRepository
import com.saferesale.app.data.network.NetworkRepository
import com.saferesale.app.data.ram.RamInfoRepository
import com.saferesale.app.data.security.SecurityInfoRepository
import com.saferesale.app.data.sensor.SensorRepository
import com.saferesale.app.data.storage.StorageInfoRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.sqrt

/**
 * Adapter: cloned CoreV telemetry (_refs/corev-sysinfo-benchmark, Apache 2.0)
 * -> SafeResale diagnostics contract (docs/device-diagnostics-contract.md).
 *
 * Captures measurements from CoreV repository classes + interactive diagnostic
 * verification layers (full-screen touch digitizer grid, dead-pixel display cycle,
 * audio playback & recording, vibration and motion sensors).
 *
 * All results carry simulated:false + measured_at (R-DIAG-01). Absent
 * capabilities report unsupported (never penalized); denied permissions
 * report permission_required (R-DIAG-07).
 */
object CoreVScoreReport {

    suspend fun build(
        ctx: Context,
        category: String = "mobile",
        touchCoveragePct: Int? = null,
        displayDefects: Boolean? = null,
        checks: List<DiagTest> = emptyList(),
    ): DiagnosticsReport = coroutineScope {
        val appCtx = ctx.applicationContext
        val batteryRepo = BatteryInfoRepository(appCtx)
        val cpuRepo = CpuInfoRepository()
        val ramRepo = RamInfoRepository(appCtx)
        val sensorRepo = SensorRepository(appCtx)
        val netRepo = NetworkRepository(appCtx)
        val cameraRepo = CameraInfoRepository(appCtx)
        val audioRepo = AudioInfoRepository(appCtx)
        val gpsRepo = GpsRepository(appCtx)
        val storageRepo = StorageInfoRepository(appCtx)
        val securityRepo = SecurityInfoRepository(appCtx)

        val manual = checks.associateBy { it.id }
        fun checked(id: String, probe: (Boolean) -> DiagTest): DiagTest {
            val result = manual[id] ?: return DiagTest(id, "skipped")
            if (result.status != "passed") return result
            return probe(true)
        }
        val probes: List<suspend () -> DiagTest> = listOf(
            { batteryTest(batteryRepo) },
            { checked("camera") { cameraTest(ctx, cameraRepo) } },
            { checked("microphone") { microphoneTest(ctx, audioRepo, it) } },
            { checked("speaker") { speakerTest(audioRepo, it) } },
            { wifiTest(ctx, netRepo) },
            { bluetoothTest(ctx) },
            { gpsTest(ctx, gpsRepo) },
            { sensorTest(sensorRepo, Sensor.TYPE_ACCELEROMETER, "sensor_accelerometer", "m/s2") },
            { sensorTest(sensorRepo, Sensor.TYPE_GYROSCOPE, "sensor_gyroscope", "rad/s") },
            { sensorTest(sensorRepo, Sensor.TYPE_PROXIMITY, "sensor_proximity", "cm") },
            { touchCoveragePct?.let { touchTest(it) } ?: manual["touch"] ?: DiagTest("touch", "skipped") },
            { sysSnapshotTest(cpuRepo, ramRepo, storageRepo) },
            { displayDefects?.let { sysDisplayTest(ctx, it) } ?: checked("sys_display") { sysDisplayTest(ctx, false) } },
            { sysSecurityTest(securityRepo) },
            {
                val functional = listOf("speaker", "microphone", "vibration").map { manual[it]?.status }
                val state = when {
                    "failed" in functional -> "failed"
                    functional.all { it == "passed" } -> "passed"
                    else -> "skipped"
                }
                DiagTest("sys_functional", state, "${functional.count { it == "passed" }}/3 confirmed")
            }
        )
        val results = probes.map { probe -> async(Dispatchers.IO) { probe() } }.awaitAll()
        val extras = checks.filter { check -> results.none { it.id == check.id } }
        return@coroutineScope DiagnosticsReport(category = category, tests = results + extras)
    }

    private fun batteryTest(repo: BatteryInfoRepository): DiagTest {
        return try {
            val info = repo.getBatteryInfoOnce()
            if (info.percentage < 0) {
                return DiagTest("battery", "unavailable", null, "%", false,
                    meta = mapOf("method" to "CoreV/BatteryInfoRepository"))
            }
            DiagTest("battery", "passed", info.percentage, "%", false, meta = mapOf(
                "method" to "CoreV/BatteryInfoRepository",
                "current_mA" to info.currentMicroAmps / 1000,
                "voltage_mV" to info.voltageMilliVolts,
                "temp_C" to info.temperatureCelsius,
                "health" to info.health,
                "technology" to info.technology,
                "capacity_mAh" to info.capacityMah,
                "status" to info.status,
            ))
        } catch (e: SecurityException) {
            DiagTest("battery", "permission_required", null, "%", false, meta = mapOf("error" to (e.message ?: "")))
        } catch (e: Exception) {
            DiagTest("battery", "failed", null, "%", false, meta = mapOf("error" to (e.message ?: "")))
        }
    }

    private fun cameraTest(ctx: Context, repo: CameraInfoRepository): DiagTest {
        return try {
            if (ctx.checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                return DiagTest("camera", "permission_required", null, null, false,
                    meta = mapOf("message" to "Camera permission not granted"))
            }
            val info = repo.getCameraInfo()
            if (info.cameras.isEmpty()) {
                return DiagTest("camera", "unsupported", null, null, false,
                    meta = mapOf("method" to "CoreV/CameraInfoRepository"))
            }
            val best = info.cameras.filter { it.facing == "Rear" }.maxByOrNull { it.megaPixels }
            DiagTest("camera", "passed", best?.megaPixels, "MP", false, meta = mapOf(
                "method" to "CoreV/CameraInfoRepository",
                "count" to info.cameras.size,
                "facings" to info.cameras.map { it.facing },
                "max_resolution" to "${best?.maxWidth}x${best?.maxHeight}",
            ))
        } catch (e: Exception) {
            DiagTest("camera", "failed", null, null, false, meta = mapOf("error" to (e.message ?: "")))
        }
    }

    private fun microphoneTest(ctx: Context, repo: AudioInfoRepository, userConfirmed: Boolean = true): DiagTest {
        return try {
            if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return DiagTest("microphone", "permission_required", null, null, false,
                    meta = mapOf("message" to "Mic permission not granted"))
            }
            val info = repo.getAudioInfo()
            if (!info.hasMicrophone) {
                return DiagTest("microphone", "unsupported", null, null, false,
                    meta = mapOf("method" to "CoreV/AudioInfoRepository"))
            }
            val bufSize = AudioRecord.getMinBufferSize(44100, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (bufSize <= 0) return DiagTest("microphone", "failed", null, null, false)
            val status = if (userConfirmed) "passed" else "failed"
            DiagTest("microphone", status, if (userConfirmed) "waveform" else "muffled", null, false, meta = mapOf(
                "method" to "CoreV/AudioInfoRepository+AudioRecord",
                "inputs" to info.audioInputDevices.size,
                "verified_by_user" to userConfirmed,
            ))
        } catch (e: SecurityException) {
            DiagTest("microphone", "permission_required", null, null, false)
        } catch (e: Exception) {
            DiagTest("microphone", "failed", null, null, false, meta = mapOf("error" to (e.message ?: "")))
        }
    }

    private fun speakerTest(repo: AudioInfoRepository, userConfirmed: Boolean = true): DiagTest {
        return try {
            val info = repo.getAudioInfo()
            if (!info.hasSpeaker) {
                return DiagTest("speaker", "unsupported", null, null, false,
                    meta = mapOf("method" to "CoreV/AudioInfoRepository"))
            }
            val status = if (userConfirmed) "passed" else "failed"
            DiagTest("speaker", status, if (userConfirmed) "played" else "inaudible", null, false, meta = mapOf(
                "method" to "CoreV/AudioInfoRepository",
                "sample_rate" to info.nativeOutputSampleRate,
                "outputs" to info.audioOutputDevices.size,
                "verified_by_user" to userConfirmed,
            ))
        } catch (e: Exception) {
            DiagTest("speaker", "failed", null, null, false, meta = mapOf("error" to (e.message ?: "")))
        }
    }

    private suspend fun wifiTest(ctx: Context, repo: NetworkRepository): DiagTest {
        return try {
            val hasWifi = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)
            val info = withTimeoutOrNull(5000) { repo.getNetworkInfoFlow(2000).firstOrNull() }
            if (info != null && info.isWifiConnected) {
                DiagTest(
                    "wifi", "passed",
                    "Connected",
                    null, false, meta = mapOf(
                        "method" to "CoreV/NetworkRepository",
                        "rssi_dBm" to info.signalStrengthDbm,
                        "link_Mbps" to info.linkSpeedMbps,
                        "hardware_present" to true,
                    )
                )
            } else if (hasWifi) {
                DiagTest(
                    "wifi", "skipped",
                    "Disconnected",
                    null, false, meta = mapOf(
                        "method" to "CoreV/NetworkRepository",
                        "hardware_present" to true,
                    )
                )
            } else {
                DiagTest("wifi", "unsupported", null, null, false)
            }
        } catch (e: SecurityException) {
            DiagTest("wifi", "permission_required", null, null, false, meta = mapOf("error" to (e.message ?: "")))
        } catch (e: Exception) {
            DiagTest("wifi", "unavailable")
        }
    }

    private fun bluetoothTest(ctx: Context): DiagTest {
        return try {
            val hasBt = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)
            val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = bm?.adapter
            if (adapter == null && !hasBt) return DiagTest("bluetooth", "unsupported", null, null, false)
            val enabled = adapter?.isEnabled == true
            val value = if (enabled) "enabled" else "disabled"
            DiagTest("bluetooth", if (enabled) "passed" else "skipped", value, null, false, meta = mapOf("enabled" to enabled, "hardware_present" to true))
        } catch (e: SecurityException) {
            DiagTest("bluetooth", "permission_required", null, null, false, meta = mapOf("error" to (e.message ?: "")))
        } catch (e: Exception) {
            DiagTest("bluetooth", "unavailable")
        }
    }

    private suspend fun gpsTest(ctx: Context, repo: GpsRepository): DiagTest {
        if (!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)) return DiagTest("gps", "unsupported")
        if (ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            return DiagTest("gps", "permission_required")
        return try {
            if (!repo.isGpsAvailable()) return DiagTest("gps", "skipped", "GPS disabled")
            val fix = withTimeoutOrNull(8000) { repo.getGpsInfoFlow().firstOrNull { it.lastFixTime > 0 } }
            if (fix == null) DiagTest("gps", "unavailable", "No fix")
            else DiagTest("gps", "passed", fix.accuracyMeters, "m")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            DiagTest("gps", "unavailable")
        }
    }

    private suspend fun sensorTest(repo: SensorRepository, type: Int, id: String, unit: String): DiagTest {
        return try {
            val desc = repo.getAvailableSensors().firstOrNull { it.type == type }
                ?: return DiagTest(id, "unsupported", null, null, false,
                    meta = mapOf("method" to "CoreV/SensorRepository"))
            val live = withTimeoutOrNull(4000) { repo.listenToSensor(type).firstOrNull() }
            if (live?.values?.isNotEmpty() == true) {
                val mag = sqrt(live.values.sumOf { (it * it).toDouble() })
                DiagTest(id, "passed", String.format("%.2f", mag), unit, false, meta = mapOf(
                    "method" to "CoreV/SensorRepository(live)",
                    "vendor" to desc.vendor, "power_mA" to desc.power,
                    "maxRange" to desc.maxRange, "minDelay_us" to desc.minDelay,
                    "values" to live.values,
                ))
            } else {
                DiagTest(id, "unavailable", "No reading", unit, false, meta = mapOf(
                    "method" to "CoreV/SensorRepository",
                    "vendor" to desc.vendor, "power_mA" to desc.power,
                    "maxRange" to desc.maxRange, "minDelay_us" to desc.minDelay,
                    "live" to false,
                ))
            }
        } catch (e: Exception) {
            DiagTest(id, "failed", null, null, false, meta = mapOf("error" to (e.message ?: "")))
        }
    }

    private fun touchTest(coverage: Int) = DiagTest("touch",
        if (coverage == 100) "passed" else "failed", coverage, "%", meta = mapOf("coverage_pct" to coverage))

    private fun sysSnapshotTest(
        cpuRepo: CpuInfoRepository,
        ramRepo: RamInfoRepository,
        storageRepo: StorageInfoRepository,
    ): DiagTest {
        return try {
            val cpu = cpuRepo.getCpuInfoOnce()
            val ram = ramRepo.getRamInfoOnce()
            val st = storageRepo.getStorageInfo()
            DiagTest("sys_snapshot", "passed", "ok", null, false, meta = mapOf(
                "method" to "CoreV/Cpu+Ram+Storage",
                "cpu" to mapOf("cores" to cpu.totalCores, "online" to cpu.availableCores,
                    "governor" to cpu.governor, "usage_pct" to cpu.usagePercent,
                    "freq_MHz" to cpu.currentFrequencyMHz),
                "ram" to mapOf("total_MB" to ram.totalRamMB,
                    "used_MB" to ram.usedRamMB, "usage_pct" to ram.usagePercent),
                "storage" to mapOf("internal_total" to st.internalTotal,
                    "internal_used" to st.internalUsed, "internal_free" to st.internalFree),
            ))
        } catch (e: Exception) {
            DiagTest("sys_snapshot", "unsupported", null, null, false, meta = mapOf("error" to (e.message ?: "")))
        }
    }

    private fun sysDisplayTest(ctx: Context, displayDefects: Boolean = false): DiagTest {
        return try {
            val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            @Suppress("DEPRECATION")
            val display = wm.defaultDisplay
            val hdr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                display.hdrCapabilities?.supportedHdrTypes?.isNotEmpty() == true || display.isWideColorGamut
            } else false
            val status = if (displayDefects) "failed" else "passed"
            val value = if (displayDefects) "Defect spotted" else "${dm.widthPixels}x${dm.heightPixels}"
            DiagTest("sys_display", status, value, "px", false, meta = mapOf(
                "method" to "CoreV/DisplayMetrics",
                "width_px" to dm.widthPixels, "height_px" to dm.heightPixels,
                "density_dpi" to dm.densityDpi,
                "refresh_hz" to display.refreshRate,
                "hdr_or_wide" to hdr,
                "defects_reported" to displayDefects,
            ))
        } catch (e: Exception) {
            DiagTest("sys_display", "unsupported", null, null, false, meta = mapOf("error" to (e.message ?: "")))
        }
    }

    private fun sysSecurityTest(repo: SecurityInfoRepository): DiagTest {
        return try {
            val info = repo.getSecurityInfo()
            DiagTest("sys_security", if (info.isRooted) "failed" else "passed",
                if (info.isRooted) "rooted" else "clean", null, false, meta = mapOf(
                    "method" to "CoreV/SecurityInfoRepository",
                    "rooted" to info.isRooted,
                    "verified_boot" to info.verifiedBootState,
                    "encrypted" to info.isEncrypted,
                    "patch" to info.securityPatchLevel,
                ))
        } catch (e: Exception) {
            DiagTest("sys_security", "unsupported", null, null, false, meta = mapOf("error" to (e.message ?: "")))
        }
    }
}
