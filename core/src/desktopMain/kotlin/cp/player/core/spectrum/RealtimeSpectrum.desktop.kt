package cp.player.core.spectrum

import cp.player.core.playback.DesktopHiResEngine

actual fun fetchRealtimeSpectrumSnapshot(
    logScale: Boolean,
    binCount: Int,
    minHz: Float,
    maxHz: Float,
): RealtimeSpectrumSnapshot? {
    if (!DesktopHiResEngine.isAvailable) return null
    val raw = DesktopHiResEngine.getRealtimeSpectrumJson(
        logScale = logScale,
        binCount = binCount,
        minHz = minHz,
        maxHz = maxHz,
    )
    return parseRealtimeSpectrumJson(raw)
}
