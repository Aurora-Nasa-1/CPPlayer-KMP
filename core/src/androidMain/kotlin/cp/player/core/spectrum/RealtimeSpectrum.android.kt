package cp.player.core.spectrum

import cp.player.engine.RustEngine

actual fun fetchRealtimeSpectrumSnapshot(
    logScale: Boolean,
    binCount: Int,
    minHz: Float,
    maxHz: Float,
): RealtimeSpectrumSnapshot? {
    if (!RustEngine.isAvailable) return null
    val raw = RustEngine.getRealtimeSpectrumJson(
        logScale = logScale,
        binCount = binCount,
        minHz = minHz,
        maxHz = maxHz,
    )
    return parseRealtimeSpectrumJson(raw)
}
