package com.turboready.data

import android.content.Context
import android.content.SharedPreferences
import com.turboready.core.CooldownConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class ConnType { CLASSIC, BLE }
enum class BubbleShape { CIRCLE, PILL }

/** SIGNATURE = black body, red/white ring. TRAFFIC = filled red/orange/green. */
enum class ColorStyle { SIGNATURE, TRAFFIC }

@Serializable
data class AppSettings(
    val serviceEnabled: Boolean = false,
    val demoMode: Boolean = false,
    // adaptér
    val connType: ConnType = ConnType.CLASSIC,
    val deviceAddress: String = "",
    val deviceName: String = "",
    val protocol: String = "6",
    val pollMs: Int = 250,
    // teploty
    val oilColdBelow: Int = 60,
    val oilReadyFrom: Int = 80,
    val coolColdBelow: Int = 70,
    val coolReadyFrom: Int = 85,
    val forceCoolant: Boolean = false,
    // turbo
    val loadThreshold: Int = 70,
    val rpmThreshold: Int = 3500,
    val speedThreshold: Int = 150,
    val windowMin: Int = 5,
    val cooldownMinSec: Int = 30,
    val cooldownMaxSec: Int = 90,
    val minHardSec: Int = 10,
    val fullHardSec: Int = 120,
    val idleRpmMax: Int = 1300,
    // bublina
    val overlayEnabled: Boolean = true,
    val shape: BubbleShape = BubbleShape.CIRCLE,
    val colorStyle: ColorStyle = ColorStyle.SIGNATURE,
    val bubbleSizeDp: Int = 52,
    val opacity: Int = 85,
    val snapToEdge: Boolean = true,
    val posX: Int = -1,
    val posY: Int = -1,
    val vibrate: Boolean = true,
    val sound: Boolean = true,
    // autoštart
    val autoStartBoot: Boolean = true,
    val autoStartPower: Boolean = false,
    val autoStartBt: Boolean = false,
    // vlastný PID oleja
    val customEnabled: Boolean = false,
    val customHeader: String = "",
    val customCea: String = "",
    val customCra: String = "",
    val customRequest: String = "",
    val customRespPrefix: String = "",
    val customFormula: String = "A-40",
    // diagnostika
    val verboseLog: Boolean = false,
) {
    fun cooldownConfig() = CooldownConfig(
        loadThreshold = loadThreshold,
        rpmThreshold = rpmThreshold,
        speedThreshold = speedThreshold,
        windowSec = windowMin * 60,
        minSec = cooldownMinSec,
        maxSec = cooldownMaxSec.coerceAtLeast(cooldownMinSec),
        minHardSec = minHardSec,
        fullHardSec = fullHardSec,
        idleRpmMax = idleRpmMax,
    )
}

/** Nastavenia v SharedPreferences (JSON), sprístupnené ako StateFlow. */
object Prefs {
    private const val KEY = "settings_json"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var sp: SharedPreferences? = null
    private val _flow = MutableStateFlow(AppSettings())
    val flow: StateFlow<AppSettings> = _flow
    val current: AppSettings get() = _flow.value

    @Synchronized
    fun init(ctx: Context) {
        if (sp != null) return
        val p = ctx.getSharedPreferences("turboready", Context.MODE_PRIVATE)
        sp = p
        _flow.value = p.getString(KEY, null)
            ?.let { runCatching { json.decodeFromString(AppSettings.serializer(), it) }.getOrNull() }
            ?: AppSettings()
    }

    @Synchronized
    fun update(f: (AppSettings) -> AppSettings) {
        val n = f(_flow.value)
        if (n == _flow.value) return
        _flow.value = n
        sp?.edit()?.putString(KEY, json.encodeToString(AppSettings.serializer(), n))?.apply()
    }
}
