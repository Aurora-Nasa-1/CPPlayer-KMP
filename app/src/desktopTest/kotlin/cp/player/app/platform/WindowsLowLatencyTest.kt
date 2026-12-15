package cp.player.app.platform

import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout
import java.nio.charset.StandardCharsets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowsLowLatencyTest {

    @Test
    fun `mode storage round trips and unknown defaults to ENABLED`() {
        WindowsLowLatency.Mode.entries.forEach { mode ->
            assertEquals(mode, WindowsLowLatency.Mode.fromStorage(mode.storage))
            assertEquals(mode, WindowsLowLatency.Mode.fromStorage(mode.name))
        }
        assertEquals(WindowsLowLatency.Mode.ENABLED, WindowsLowLatency.Mode.fromStorage(null))
        assertEquals(WindowsLowLatency.Mode.ENABLED, WindowsLowLatency.Mode.fromStorage(""))
        assertEquals(WindowsLowLatency.Mode.ENABLED, WindowsLowLatency.Mode.fromStorage("reflex2"))
    }

    @Test
    fun `nvapi sleep mode struct matches pack 8 ABI layout`() {
        assertEquals(44, WindowsLowLatency.NV_SET_SLEEP_MODE_PARAMS_SIZE)
        assertEquals(0x0001002C, WindowsLowLatency.NV_SET_SLEEP_MODE_PARAMS_VER1)

        Arena.ofConfined().use { arena ->
            val seg = arena.allocate(WindowsLowLatency.NV_SET_SLEEP_MODE_PARAMS_SIZE.toLong())
            WindowsLowLatency.fillSleepModeParams(
                seg = seg,
                lowLatency = true,
                boost = true,
                minimumIntervalUs = 16_666,
            )
            assertEquals(0x0001002C, seg.get(ValueLayout.JAVA_INT, 0L))
            assertEquals(1.toByte(), seg.get(ValueLayout.JAVA_BYTE, WindowsLowLatency.NV_OFF_SLEEP_MODE_LOW_LATENCY))
            assertEquals(1.toByte(), seg.get(ValueLayout.JAVA_BYTE, WindowsLowLatency.NV_OFF_SLEEP_MODE_BOOST))
            assertEquals(16_666, seg.get(ValueLayout.JAVA_INT, WindowsLowLatency.NV_OFF_SLEEP_MODE_MIN_INTERVAL_US))
            assertEquals(1.toByte(), seg.get(ValueLayout.JAVA_BYTE, WindowsLowLatency.NV_OFF_SLEEP_MODE_USE_MARKERS))
            assertEquals(1.toByte(), seg.get(ValueLayout.JAVA_BYTE, WindowsLowLatency.NV_OFF_SLEEP_MODE_USE_MIN_QUEUE))

            WindowsLowLatency.fillSleepModeParams(seg = seg, lowLatency = false, boost = true)
            assertEquals(0.toByte(), seg.get(ValueLayout.JAVA_BYTE, WindowsLowLatency.NV_OFF_SLEEP_MODE_LOW_LATENCY))
            assertEquals(0.toByte(), seg.get(ValueLayout.JAVA_BYTE, WindowsLowLatency.NV_OFF_SLEEP_MODE_BOOST))
        }
    }

    @Test
    fun `nvapi marker and latency result structs match pack 8 ABI layout`() {
        assertEquals(88, WindowsLowLatency.NV_LATENCY_MARKER_PARAMS_SIZE)
        assertEquals(0x00010058, WindowsLowLatency.NV_LATENCY_MARKER_PARAMS_VER1)
        assertEquals(15400, WindowsLowLatency.NV_LATENCY_RESULT_PARAMS_SIZE)
        assertEquals(0x00013C28, WindowsLowLatency.NV_LATENCY_RESULT_PARAMS_VER1)

        Arena.ofConfined().use { arena ->
            val markerSeg = arena.allocate(WindowsLowLatency.NV_LATENCY_MARKER_PARAMS_SIZE.toLong())
            WindowsLowLatency.fillLatencyMarkerParams(
                seg = markerSeg,
                frameId = 42L,
                markerType = WindowsLowLatency.NV_MARKER_RENDERSUBMIT_START,
            )
            assertEquals(0x00010058, markerSeg.get(ValueLayout.JAVA_INT, 0L))
            assertEquals(42L, markerSeg.get(ValueLayout.JAVA_LONG, WindowsLowLatency.NV_OFF_MARKER_FRAME_ID))
            assertEquals(
                WindowsLowLatency.NV_MARKER_RENDERSUBMIT_START,
                markerSeg.get(ValueLayout.JAVA_INT, WindowsLowLatency.NV_OFF_MARKER_TYPE),
            )

            val resultSeg = arena.allocate(WindowsLowLatency.NV_LATENCY_RESULT_PARAMS_SIZE.toLong())
            assertNull(WindowsLowLatency.parseLatestLatencySample(resultSeg))

            val latestBase = WindowsLowLatency.NV_FRAME_REPORT_OFFSET +
                63L * WindowsLowLatency.NV_FRAME_REPORT_STRIDE
            resultSeg.set(ValueLayout.JAVA_LONG, latestBase + WindowsLowLatency.NV_OFF_REPORT_FRAME_ID, 99L)
            resultSeg.set(ValueLayout.JAVA_LONG, latestBase + WindowsLowLatency.NV_OFF_REPORT_INPUT_SAMPLE, 1000L)
            resultSeg.set(ValueLayout.JAVA_LONG, latestBase + WindowsLowLatency.NV_OFF_REPORT_SIM_START, 1100L)
            resultSeg.set(ValueLayout.JAVA_LONG, latestBase + WindowsLowLatency.NV_OFF_REPORT_GPU_RENDER_END, 2300L)
            resultSeg.set(ValueLayout.JAVA_LONG, latestBase + WindowsLowLatency.NV_OFF_REPORT_PRESENT_END, 2650L)
            resultSeg.set(ValueLayout.JAVA_INT, latestBase + WindowsLowLatency.NV_OFF_REPORT_GPU_ACTIVE_US, 420)
            resultSeg.set(ValueLayout.JAVA_INT, latestBase + WindowsLowLatency.NV_OFF_REPORT_GPU_FRAME_US, 8333)

            val sample = WindowsLowLatency.parseLatestLatencySample(resultSeg)
            assertNotNull(sample)
            assertEquals(99L, sample.frameId)
            assertEquals(1650L, sample.pcLatencyUs)
            assertEquals(420, sample.gpuActiveUs)
            assertEquals(8333, sample.gpuFrameUs)
        }
    }

    @Test
    fun `amd antilag2 APIData_v1 matches 32-byte MSVC ABI layout`() {
        assertEquals(32, WindowsLowLatency.AMD_API_DATA_V1_SIZE)
        Arena.ofConfined().use { arena ->
            val seg = arena.allocate(WindowsLowLatency.AMD_API_DATA_V1_SIZE.toLong())
            val ctrl = arena.allocateFrom(WindowsLowLatency.AMD_OSD_CONTROL_STRING, StandardCharsets.US_ASCII)
            WindowsLowLatency.fillAmdApiData(
                seg = seg,
                enabled = true,
                controlStr = ctrl,
                controlStrLen = WindowsLowLatency.AMD_OSD_CONTROL_STRING.length,
                maxFps = 120,
            )
            assertEquals(32, seg.get(ValueLayout.JAVA_INT, WindowsLowLatency.AMD_OFF_API_UI_SIZE))
            assertEquals(1, seg.get(ValueLayout.JAVA_INT, WindowsLowLatency.AMD_OFF_API_UI_VERSION))
            assertEquals(WindowsLowLatency.AMD_MODE_ENABLE, seg.get(ValueLayout.JAVA_INT, WindowsLowLatency.AMD_OFF_API_MODE))
            assertEquals(ctrl.address(), seg.get(ValueLayout.ADDRESS, WindowsLowLatency.AMD_OFF_API_CONTROL_STR).address())
            assertEquals(
                WindowsLowLatency.AMD_OSD_CONTROL_STRING.length,
                seg.get(ValueLayout.JAVA_INT, WindowsLowLatency.AMD_OFF_API_CONTROL_STR_LEN),
            )
            assertEquals(120, seg.get(ValueLayout.JAVA_INT, WindowsLowLatency.AMD_OFF_API_MAX_FPS))
        }
    }

    @Test
    fun `present end marker ignores stale idle gaps`() {
        assertFalse(WindowsLowLatency.shouldRecordPresentEnd(0L, 100L, 200L))
        assertTrue(WindowsLowLatency.shouldRecordPresentEnd(10L, 1_000_000L, 17_000_000L))
        assertFalse(WindowsLowLatency.shouldRecordPresentEnd(10L, 1_000_000L, 500_000_000L))
    }
}
