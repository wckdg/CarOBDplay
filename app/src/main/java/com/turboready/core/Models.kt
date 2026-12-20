package com.turboready.core

enum class ConnStatus { STOPPED, DEMO, NO_DEVICE, NO_PERMISSION, BT_OFF, CONNECTING, INIT, WAITING_FOR_CAR, CONNECTED, ERROR }

enum class TempSource(val short: String) { OIL("OIL"), COOLANT("COOL") }

enum class TempLevel(val label: String) { COLD("EASY"), WARM("ALMOST"), READY("PUSH"), UNKNOWN("--") }

fun tempLevel(t: Double?, coldBelow: Int, readyFrom: Int): TempLevel = when {
    t == null -> TempLevel.UNKNOWN
    t < coldBelow -> TempLevel.COLD
    t < readyFrom -> TempLevel.WARM
    else -> TempLevel.READY
}

data class Snapshot(
    val oilTemp: Double? = null,
    val coolantTemp: Double? = null,
    val rpm: Int? = null,
    val speed: Int? = null,
    val load: Int? = null,
    val oilFrom: String? = null,
    val t: Long = 0,
)

data class LiveState(
    val status: ConnStatus = ConnStatus.STOPPED,
    val statusText: String = "Service stopped",
    val snapshot: Snapshot = Snapshot(),
    val displayTemp: Double? = null,
    val source: TempSource? = null,
    val level: TempLevel = TempLevel.UNKNOWN,
    val cooldown: CooldownState = CooldownState.Idle,
    val loadScore: Double = 0.0,
    val adapterInfo: String = "",
    val oilInfo: String = "",
)

sealed interface EngineEvent {
    data object CooldownFinished : EngineEvent
}
