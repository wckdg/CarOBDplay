package com.turboready.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.turboready.BuildConfigInfo
import com.turboready.core.ConnStatus
import com.turboready.core.CooldownState
import com.turboready.core.Formula
import com.turboready.core.LiveState
import com.turboready.core.TempLevel
import com.turboready.core.TempSource
import com.turboready.data.AppSettings
import com.turboready.data.BubbleShape
import com.turboready.data.ColorStyle
import com.turboready.data.ConnType
import com.turboready.data.DiagLog
import com.turboready.data.Prefs
import com.turboready.engine.TurboEngine
import com.turboready.service.Alerts
import com.turboready.service.MonitorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

private fun Context.safeStart(i: Intent, fallback: Intent? = null) {
    try {
        startActivity(i)
    } catch (e: ActivityNotFoundException) {
        if (fallback != null) runCatching { startActivity(fallback) } else toast(this, "This setting is not available on this device")
    } catch (e: SecurityException) {
        if (fallback != null) runCatching { startActivity(fallback) }
    }
}

private fun appDetails(ctx: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))

fun btPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

private fun granted(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

@Composable
fun SettingsScreen(resumeTick: Int) {
    val s by Prefs.flow.collectAsStateWithLifecycle()
    val live by TurboEngine.state.collectAsStateWithLifecycle()
    val running by MonitorService.running.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Header()
        HeroCard(live, running, s)
        PermissionsCard(resumeTick)
        ControlCard(s, running)
        AdapterCard(s, resumeTick)
        TempCard(s)
        TurboCard(s)
        OverlayCard(s, running)
        CustomPidCard(s, live)
        TerminalCard(live)
        LogCard(s)
        AutostartCard(s)
        Text(
            "TURBOREADY ${BuildConfigInfo.VERSION}",
            style = MaterialTheme.typography.titleMedium, color = TR.Text3,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 16.dp),
        )
    }
}

@Composable
private fun Header() {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)) {
        Text("TURBO", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium, color = TR.White)
        Text("READY", style = MaterialTheme.typography.headlineSmall, color = TR.Red)
        Spacer(Modifier.weight(1f))
        Text("E92 · N57", style = MaterialTheme.typography.titleMedium, color = TR.Text3)
    }
}

// ------------------------------------------------------------------ hero gauge

private fun accentOf(st: LiveState): Color = when {
    st.cooldown is CooldownState.Running -> TR.Ice
    st.level == TempLevel.COLD -> TR.Red
    st.level == TempLevel.WARM -> Color(0xFFFF8A80)
    st.level == TempLevel.READY -> TR.White
    else -> TR.Text3
}

@Composable
private fun HeroCard(st: LiveState, running: Boolean, s: AppSettings) {
    val cd = st.cooldown
    val temp = st.displayTemp
    val ready = if (st.source == TempSource.COOLANT) s.coolReadyFrom else s.oilReadyFrom
    val progress = when {
        cd is CooldownState.Running -> cd.remainingSec / cd.totalSec.toFloat().coerceAtLeast(1f)
        temp != null -> ((temp - 20) / (ready - 20).coerceAtLeast(1)).toFloat().coerceIn(0.03f, 1f)
        else -> 0f
    }
    val accent = accentOf(st)
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, TR.Line),
    ) {
        Box(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF18181C), Color(0xFF050507))))
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val sw = 7.dp.toPx()
                        val inset = sw / 2 + 2.dp.toPx()
                        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                        val tl = Offset(inset, inset)
                        drawArc(TR.Line, 0f, 360f, false, tl, arcSize, style = Stroke(sw))
                        if (progress > 0f) {
                            val brush = if (st.level == TempLevel.WARM && cd !is CooldownState.Running)
                                Brush.sweepGradient(listOf(TR.Red, TR.Red, TR.White, TR.Red))
                            else Brush.linearGradient(listOf(accent, accent))
                            drawArc(brush, -90f, 360f * progress, false, tl, arcSize, style = Stroke(sw, cap = StrokeCap.Round))
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            when {
                                cd is CooldownState.Running -> "${cd.remainingSec}"
                                temp != null -> "${temp.roundToInt()}°"
                                else -> "--"
                            },
                            fontSize = 40.sp, fontWeight = FontWeight.Light, color = TR.White,
                        )
                        Text(
                            when {
                                cd is CooldownState.Running -> "SECONDS"
                                st.source != null -> st.source.short
                                else -> "OBD"
                            },
                            style = MaterialTheme.typography.titleMedium, color = accent,
                        )
                    }
                }
                Spacer(Modifier.width(20.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        when (cd) {
                            is CooldownState.Running -> "TURBO COOLING"
                            is CooldownState.Done -> "SAFE TO SWITCH OFF"
                            else -> if (st.level == TempLevel.UNKNOWN) "NO DATA" else st.level.label
                        },
                        fontSize = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 3.sp, color = accent,
                    )
                    Text(if (running) st.statusText else "Service stopped", style = MaterialTheme.typography.bodySmall, color = TR.Text2)
                    if (st.adapterInfo.isNotBlank()) Hint(st.adapterInfo)
                    if (st.oilInfo.isNotBlank()) Hint(st.oilInfo)
                }
            }
        }
        val sn = st.snapshot
        fun f(v: Double?) = v?.let { "${it.roundToInt()}°" } ?: "–"
        Row(Modifier.fillMaxWidth().background(TR.Card).padding(vertical = 12.dp, horizontal = 8.dp)) {
            Metric("OIL", f(sn.oilTemp), Modifier.weight(1f))
            Metric("COOLANT", f(sn.coolantTemp), Modifier.weight(1f))
            Metric("RPM", sn.rpm?.toString() ?: "–", Modifier.weight(1f))
            Metric("LOAD", sn.load?.let { "$it%" } ?: "–", Modifier.weight(1f))
            Metric("KM/H", sn.speed?.toString() ?: "–", Modifier.weight(1f))
            Metric("TURBO", "${(st.loadScore * 100).roundToInt()}%", Modifier.weight(1f))
        }
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TR.White, maxLines = 1)
        Text(label, fontSize = 9.sp, letterSpacing = 1.4.sp, color = TR.Text3, maxLines = 1)
    }
}

// ------------------------------------------------------------------ permissions

@Composable
private fun PermissionsCard(tick: Int) {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val overlayOk = remember(tick, refresh) { Settings.canDrawOverlays(ctx) }
    val btOk = remember(tick, refresh) { btPermissions().all { granted(ctx, it) } }
    val notifOk = remember(tick, refresh) {
        Build.VERSION.SDK_INT < 33 || granted(ctx, Manifest.permission.POST_NOTIFICATIONS)
    }
    val batteryOk = remember(tick, refresh) {
        (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }

    if (overlayOk && btOk && notifOk && batteryOk) return
    SectionCard("Permissions") {
        PermRow("Display over other apps", overlayOk, "Required for the floating badge") {
            ctx.safeStart(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")),
                appDetails(ctx),
            )
        }
        PermRow(
            if (Build.VERSION.SDK_INT >= 31) "Nearby devices (Bluetooth)" else "Location (BLE scan only)",
            btOk, null,
        ) { launcher.launch(btPermissions()) }
        if (Build.VERSION.SDK_INT >= 33) {
            PermRow("Notifications", notifOk, "Persistent service notification") {
                launcher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
        }
        PermRow("Unrestricted battery", batteryOk, "Keeps the service alive") { requestBattery(ctx) }
    }
}

@SuppressLint("BatteryLife")
private fun requestBattery(ctx: Context) {
    ctx.safeStart(
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")),
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
    )
}

@Composable
private fun PermRow(label: String, ok: Boolean, desc: String?, onFix: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(8.dp).background(if (ok) TR.White else TR.Red, CircleShape),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (desc != null) Hint(desc)
        }
        if (!ok) PrimaryButton("Allow", onClick = onFix)
    }
}

// ------------------------------------------------------------------ control

@Composable
private fun ControlCard(s: AppSettings, running: Boolean) {
    val ctx = LocalContext.current
    SectionCard("Service") {
        SwitchRow("Running", running, "Floating badge + OBD in the background") { on ->
            if (on) {
                if (!Settings.canDrawOverlays(ctx)) {
                    toast(ctx, "Allow 'Display over other apps' first")
                    return@SwitchRow
                }
                Prefs.update { it.copy(serviceEnabled = true) }
                MonitorService.start(ctx)
            } else {
                Prefs.update { it.copy(serviceEnabled = false) }
                MonitorService.stop(ctx)
            }
        }
        SwitchRow("Demo mode", s.demoMode, "Simulated drive: warm-up, hard run, stop, cooldown (4.5 min loop)") { on ->
            Prefs.update { it.copy(demoMode = on) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Reconnect", enabled = running) { TurboEngine.reconnect() }
            GhostButton("Test alert") { Alerts.play(ctx, Prefs.current) }
        }
    }
}

// ------------------------------------------------------------------ adapter

@Composable
private fun AdapterCard(s: AppSettings, tick: Int) {
    var picker by remember { mutableStateOf(false) }
    SectionCard("OBD adapter · ELM327") {
        RadioRow("Bluetooth Classic (SPP)", s.connType == ConnType.CLASSIC) { Prefs.update { it.copy(connType = ConnType.CLASSIC) } }
        RadioRow("Bluetooth LE (Vgate iCar Pro BLE …)", s.connType == ConnType.BLE) { Prefs.update { it.copy(connType = ConnType.BLE) } }
        Row(
            Modifier.fillMaxWidth().border(1.dp, TR.Line, RoundedCornerShape(12.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(if (s.deviceAddress.isBlank()) "No adapter selected" else s.deviceName.ifBlank { "(unnamed)" },
                    style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (s.deviceAddress.isNotBlank()) Hint(s.deviceAddress)
            }
            PrimaryButton("Select") { picker = true }
        }
        PrefTextField("Protocol (ATSP)", s.protocol, "6",
            supporting = "6 = ISO 15765-4 CAN 11-bit 500 kbit (BMW E9x D-CAN) · 0 = auto") { v ->
            Prefs.update { it.copy(protocol = v.trim().uppercase().take(2)) }
        }
        IntSlider("Poll interval", s.pollMs, 100..1000, 50, " ms") { v -> Prefs.update { it.copy(pollMs = v) } }
        Hint("Pair a Classic adapter in Android Bluetooth settings first (PIN 1234 or 0000). The service reconnects automatically after any change.")
    }
    if (picker) {
        if (s.connType == ConnType.CLASSIC) BondedDialog(tick) { picker = false } else BleScanDialog { picker = false }
    }
}

private fun looksObd(n: String) = listOf("OBD", "ELM", "VGATE", "V-LINK", "VLINK", "ICAR", "KONNWEI", "VEEPEAK", "OBDLINK", "CAN")
    .any { n.uppercase().contains(it) }

@Composable
private fun DeviceRow(name: String, addr: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
        Text(name, fontWeight = if (looksObd(name)) FontWeight.Bold else FontWeight.Normal,
            color = if (looksObd(name)) TR.White else TR.Text2)
        Hint(addr)
    }
    HorizontalDivider(color = TR.Line)
}

@SuppressLint("MissingPermission")
@Composable
private fun BondedDialog(tick: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val devices = remember(tick) {
        runCatching {
            val a = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
            a?.bondedDevices.orEmpty().map { (it.name ?: "(unnamed)") to it.address }
                .sortedByDescending { looksObd(it.first) }
        }.getOrElse { emptyList() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TR.Card,
        title = { Text("Paired devices") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                if (devices.isEmpty()) {
                    Text("No paired devices (or Bluetooth permission missing). Pair the adapter in Bluetooth settings.", color = TR.Text2)
                }
                devices.forEach { (name, addr) ->
                    DeviceRow(name, addr) {
                        Prefs.update { it.copy(deviceName = name, deviceAddress = addr, connType = ConnType.CLASSIC) }
                        onDismiss()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { ctx.safeStart(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) { Text("BLUETOOTH SETTINGS", color = TR.Red) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("CLOSE", color = TR.Text2) } },
    )
}

@SuppressLint("MissingPermission")
@Composable
private fun BleScanDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val found = remember { mutableStateMapOf<String, String>() }
    var error by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        val scanner = runCatching {
            (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.bluetoothLeScanner
        }.getOrNull()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, r: ScanResult) {
                val name = runCatching { r.device.name }.getOrNull() ?: r.scanRecord?.deviceName
                if (name != null || r.device.address !in found) found[r.device.address] = name ?: "(unnamed)"
            }

            override fun onScanFailed(errorCode: Int) {
                error = "Scan failed ($errorCode)"
            }
        }
        if (scanner == null) error = "Bluetooth is off or unavailable"
        else runCatching { scanner.startScan(cb) }.onFailure { error = "Permission missing: ${it.message}" }
        onDispose { runCatching { scanner?.stopScan(cb) } }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TR.Card,
        title = { Text("Scanning for BLE adapters…") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                error?.let { Text(it, color = TR.Red) }
                if (Build.VERSION.SDK_INT < 31) Hint("On Android 9–11, location (GPS) must be on and allowed for this app.")
                found.entries.sortedByDescending { looksObd(it.value) }.forEach { (addr, name) ->
                    DeviceRow(name, addr) {
                        Prefs.update { it.copy(deviceName = name, deviceAddress = addr, connType = ConnType.BLE) }
                        onDismiss()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("CLOSE", color = TR.Text2) } },
    )
}

// ------------------------------------------------------------------ temperatures

@Composable
private fun TempCard(s: AppSettings) {
    SectionCard("Warm-up thresholds") {
        SubHeader("Oil")
        IntSlider("EASY below", s.oilColdBelow, 30..100, 1, " °C") { v ->
            Prefs.update { it.copy(oilColdBelow = v, oilReadyFrom = maxOf(it.oilReadyFrom, v + 1)) }
        }
        IntSlider("PUSH from", s.oilReadyFrom, 40..120, 1, " °C") { v ->
            Prefs.update { it.copy(oilReadyFrom = v, oilColdBelow = minOf(it.oilColdBelow, v - 1)) }
        }
        SubHeader("Coolant · used when oil is unavailable")
        IntSlider("EASY below", s.coolColdBelow, 30..100, 1, " °C") { v ->
            Prefs.update { it.copy(coolColdBelow = v, coolReadyFrom = maxOf(it.coolReadyFrom, v + 1)) }
        }
        IntSlider("PUSH from", s.coolReadyFrom, 40..120, 1, " °C") { v ->
            Prefs.update { it.copy(coolReadyFrom = v, coolColdBelow = minOf(it.coolColdBelow, v - 1)) }
        }
        Hint("Coolant warms up much faster than oil, so it has its own, stricter thresholds. Between the two values the badge shows ALMOST.")
        SwitchRow("Always show coolant", s.forceCoolant) { v -> Prefs.update { it.copy(forceCoolant = v) } }
    }
}

// ------------------------------------------------------------------ turbo

@Composable
private fun TurboCard(s: AppSettings) {
    SectionCard("Turbo cooldown") {
        Hint("Hard driving = load OR rpm OR speed above threshold. Seconds above threshold (weighted 1–2× by how far above) within the last N minutes form a score. When you stop at idle, a countdown of min + (max − min) × score runs. Calm drives never trigger it.")
        IntSlider("Load above", s.loadThreshold, 40..100, 1, " %") { v -> Prefs.update { it.copy(loadThreshold = v) } }
        IntSlider("RPM above", s.rpmThreshold, 2000..5000, 100, "") { v -> Prefs.update { it.copy(rpmThreshold = v) } }
        IntSlider("Speed above", s.speedThreshold, 80..250, 5, " km/h") { v -> Prefs.update { it.copy(speedThreshold = v) } }
        IntSlider("Look-back window", s.windowMin, 1..15, 1, " min") { v -> Prefs.update { it.copy(windowMin = v) } }
        IntSlider("Countdown – light load", s.cooldownMinSec, 10..120, 5, " s") { v ->
            Prefs.update { it.copy(cooldownMinSec = v, cooldownMaxSec = maxOf(it.cooldownMaxSec, v)) }
        }
        IntSlider("Countdown – heavy load", s.cooldownMaxSec, 30..240, 5, " s") { v ->
            Prefs.update { it.copy(cooldownMaxSec = v, cooldownMinSec = minOf(it.cooldownMinSec, v)) }
        }
        IntSlider("Min. hard driving to trigger", s.minHardSec, 3..60, 1, " s") { v -> Prefs.update { it.copy(minHardSec = v) } }
        IntSlider("Hard driving for 100 % score", s.fullHardSec, 30..300, 10, " s") { v -> Prefs.update { it.copy(fullHardSec = v) } }
        IntSlider("Idle = RPM up to", s.idleRpmMax, 800..1600, 50, "") { v -> Prefs.update { it.copy(idleRpmMax = v) } }
    }
}

// ------------------------------------------------------------------ badge

@Composable
private fun OverlayCard(s: AppSettings, running: Boolean) {
    val ctx = LocalContext.current
    SectionCard("Floating badge") {
        SwitchRow("Show badge", s.overlayEnabled) { v -> Prefs.update { it.copy(overlayEnabled = v) } }
        SubHeader("Style")
        RadioRow("Signature · black, red & white", s.colorStyle == ColorStyle.SIGNATURE) {
            Prefs.update { it.copy(colorStyle = ColorStyle.SIGNATURE) }
        }
        RadioRow("Traffic light · red, orange & green", s.colorStyle == ColorStyle.TRAFFIC) {
            Prefs.update { it.copy(colorStyle = ColorStyle.TRAFFIC) }
        }
        SubHeader("Shape")
        RadioRow("Round", s.shape == BubbleShape.CIRCLE) { Prefs.update { it.copy(shape = BubbleShape.CIRCLE) } }
        RadioRow("Pill · with EASY / ALMOST / PUSH", s.shape == BubbleShape.PILL) { Prefs.update { it.copy(shape = BubbleShape.PILL) } }
        IntSlider("Size", s.bubbleSizeDp, 40..80, 2, " dp") { v -> Prefs.update { it.copy(bubbleSizeDp = v) } }
        IntSlider("Opacity", s.opacity, 30..100, 5, " %") { v -> Prefs.update { it.copy(opacity = v) } }
        SwitchRow("Snap to screen edge", s.snapToEdge) { v -> Prefs.update { it.copy(snapToEdge = v) } }
        SwitchRow("Vibrate when cooldown ends", s.vibrate) { v -> Prefs.update { it.copy(vibrate = v) } }
        SwitchRow("Chime when cooldown ends", s.sound) { v -> Prefs.update { it.copy(sound = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("Reset position") { Prefs.update { it.copy(posX = -1, posY = -1) } }
            GhostButton("Unhide", enabled = running) { MonitorService.send(ctx, MonitorService.ACTION_SHOW) }
        }
        Hint("Tap = details for 5 s · short hold (0.25 s) or move = drag · long hold (1.2 s) = hide for 10 min.")
    }
}

// ------------------------------------------------------------------ custom PID

@Composable
private fun CustomPidCard(s: AppSettings, live: LiveState) {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val formulaErr = remember(s.customFormula) { Formula.tryParse(s.customFormula).exceptionOrNull()?.message }
    SectionCard("Custom oil temperature command") {
        Hint("Like a custom PID in Car Scanner. BMW keeps oil temperature in the DDE behind a manufacturer ID (UDS 22xxxx). Copy the values from Car Scanner and press Test. Empty fields are not sent.")
        SwitchRow("Use custom command", s.customEnabled, "Falls back to PID 5C / coolant automatically if it fails") { v ->
            Prefs.update { it.copy(customEnabled = v) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrefTextField("Header (ATSH)", s.customHeader, "6F1", modifier = Modifier.weight(1f)) { v ->
                Prefs.update { it.copy(customHeader = v) }
            }
            PrefTextField("Ext. addr (ATCEA)", s.customCea, "12", modifier = Modifier.weight(1f)) { v ->
                Prefs.update { it.copy(customCea = v) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrefTextField("Rx filter (ATCRA)", s.customCra, "612", modifier = Modifier.weight(1f)) { v ->
                Prefs.update { it.copy(customCra = v) }
            }
            PrefTextField("Request", s.customRequest, "22XXXX", modifier = Modifier.weight(1f)) { v ->
                Prefs.update { it.copy(customRequest = v) }
            }
        }
        PrefTextField("Response starts with (optional)", s.customRespPrefix, "auto: request + 0x40, e.g. 62XXXX") { v ->
            Prefs.update { it.copy(customRespPrefix = v) }
        }
        PrefTextField(
            "Formula (A, B, C… = bytes after the response start)", s.customFormula, "A-40",
            supporting = formulaErr ?: "e.g. A-40 · (A*256+B)/10-273.1 · B*0.75-48",
            isError = formulaErr != null,
        ) { v -> Prefs.update { it.copy(customFormula = v) } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton(if (busy) "Testing…" else "Test", enabled = !busy && live.status == ConnStatus.CONNECTED) {
                busy = true
                scope.launch { result = TurboEngine.testCustom(); busy = false }
            }
            if (live.status != ConnStatus.CONNECTED) Hint("Available when the adapter is connected and ignition is on.")
        }
        if (result.isNotBlank()) SelectionContainer {
            Text(result, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = TR.White)
        }
        Hint("Extended addressing (ATCEA) needs a genuine ELM327 v1.4b+/v2.x or an OBDLink – cheap v1.5 clones often reject it.")
    }
}

// ------------------------------------------------------------------ terminal

@Composable
private fun TerminalCard(live: LiveState) {
    val scope = rememberCoroutineScope()
    val out = remember { mutableStateListOf<String>() }
    var cmd by remember { mutableStateOf("") }
    val canSend = live.status == ConnStatus.CONNECTED || live.status == ConnStatus.WAITING_FOR_CAR
    fun run(c: String) {
        if (c.isBlank()) return
        scope.launch {
            val r = TurboEngine.terminal(c)
            out.add(0, "> ${c.trim().uppercase()}\n$r")
            while (out.size > 30) out.removeAt(out.size - 1)
        }
    }
    SectionCard("Adapter terminal") {
        Hint("Send raw commands to find the right ID. ATSH / ATCEA / ATCRA stay active – restore with ATSH7DF, ATCEA, ATCRA or tap Reconnect.")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = cmd, onValueChange = { cmd = it }, singleLine = true,
                label = { Text("Command") }, modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp), colors = fieldColors(),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp),
            )
            PrimaryButton("Send", enabled = canSend) { run(cmd) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ATI", "ATDP", "ATRV", "0100", "0140", "015C", "0105", "ATSH7DF").forEach { q ->
                GhostButton(q, enabled = canSend, mono = true) { run(q) }
            }
        }
        if (out.isNotEmpty()) {
            SelectionContainer {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 260.dp).background(TR.Black, RoundedCornerShape(10.dp))
                        .border(1.dp, TR.Line, RoundedCornerShape(10.dp)).padding(10.dp).verticalScroll(rememberScrollState()),
                ) {
                    out.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = TR.Ok) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ log

private fun exportHeader(): String {
    val s = Prefs.current
    return buildString {
        append("TurboReady ${BuildConfigInfo.VERSION} – diagnostic log\n")
        append("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
        append("Adapter: ${s.connType} ${s.deviceName} ${s.deviceAddress}, ATSP${s.protocol}\n")
        append("Custom PID: enabled=${s.customEnabled} ATSH=${s.customHeader} ATCEA=${s.customCea} ATCRA=${s.customCra} ")
        append("req=${s.customRequest} prefix=${s.customRespPrefix} formula=${s.customFormula}\n")
    }
}

@Composable
private fun LogCard(s: AppSettings) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var show by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf(emptyList<String>()) }
    val stamp = { SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openOutputStream(uri)?.use { DiagLog.exportTo(it, exportHeader()) } }.isSuccess
            }
            toast(ctx, if (ok) "Log saved" else "Saving failed")
        }
    }
    LaunchedEffect(show) {
        while (show) {
            lines = DiagLog.lines().takeLast(250).reversed()
            delay(1000)
        }
    }
    SectionCard("Diagnostic log") {
        SwitchRow("Verbose (every adapter response)", s.verboseLog,
            "Otherwise only init, errors and the custom command are logged") { v -> Prefs.update { it.copy(verboseLog = v) } }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton(if (show) "Hide" else "View") { show = !show }
            GhostButton("Export") { exportLauncher.launch("turboready-log-${stamp()}.txt") }
            GhostButton("Share") {
                scope.launch {
                    val f = withContext(Dispatchers.IO) {
                        File(ctx.cacheDir, "turboready-log-${stamp()}.txt").also { f ->
                            f.outputStream().use { DiagLog.exportTo(it, exportHeader()) }
                        }
                    }
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    ctx.safeStart(Intent.createChooser(i, "Share log"))
                }
            }
            GhostButton("Clear") { DiagLog.clear(); lines = emptyList() }
        }
        if (show) {
            SelectionContainer {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 320.dp).background(TR.Black, RoundedCornerShape(10.dp))
                        .border(1.dp, TR.Line, RoundedCornerShape(10.dp)).padding(10.dp).verticalScroll(rememberScrollState()),
                ) {
                    if (lines.isEmpty()) Text("(empty)", fontSize = 11.sp, color = TR.Text3)
                    lines.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, color = TR.Ok) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ autostart

@Composable
private fun AutostartCard(s: AppSettings) {
    val ctx = LocalContext.current
    SectionCard("Autostart") {
        SwitchRow("When the device boots", s.autoStartBoot, "Head unit powers up with the car") { v ->
            Prefs.update { it.copy(autoStartBoot = v) }
        }
        SwitchRow("When charging starts", s.autoStartPower, "Phone on the car charger") { v ->
            Prefs.update { it.copy(autoStartPower = v) }
        }
        SwitchRow("When a Bluetooth device connects", s.autoStartBt, "Phone connects to the car's hands-free") { v ->
            Prefs.update { it.copy(autoStartBt = v) }
        }
        GhostButton("Battery optimisation") { requestBattery(ctx) }
        Hint("Many Android head units (FYT, TS10, PX5/PX6…) only sleep instead of shutting down – the service keeps running and reconnects when you start the car. If your unit has an 'Autostart' / 'Start on boot' list, add TurboReady to it.")
    }
}

