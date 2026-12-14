package cp.player.core.playback

import cp.player.core.playback.AndroidAudioFocusPolicyStateMachine.FocusChangeEvent
import cp.player.core.util.SettingsStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AndroidAudioFocusPolicyTest {

    @Test
    fun `settings persistence defaults, round-trips, and falls back on invalid values`() {
        val storage = FakeSettings()
        val defaults = AndroidAudioFocusSettings.read(storage)
        assertEquals(AudioFocusPreset.STANDARD, defaults.preset)
        assertTrue(defaults.enabled)
        assertEquals(AudioFocusPermanentAction.PAUSE, defaults.permanentLossAction)
        assertEquals(AudioFocusTransientAction.PAUSE_AND_RESUME, defaults.transientLossAction)
        assertEquals(AudioFocusTransientAction.DUCK, defaults.duckLossAction)
        assertEquals(20, defaults.duckVolumePercent)

        val custom = AndroidAudioFocusConfig(
            enabled = true,
            permanentLossAction = AudioFocusPermanentAction.IGNORE,
            transientLossAction = AudioFocusTransientAction.PAUSE_ONLY,
            duckLossAction = AudioFocusTransientAction.IGNORE,
            duckVolumePercent = 45,
        )
        AndroidAudioFocusSettings.write(storage, custom)
        val restored = AndroidAudioFocusSettings.read(storage)
        assertEquals(custom, restored)
        assertEquals(AudioFocusPreset.CUSTOM, restored.preset)
        assertFalse(restored.usesDucking)

        storage.putString(AndroidAudioFocusSettings.KEY_ENABLED, "not_bool")
        storage.putString(AndroidAudioFocusSettings.KEY_PERMANENT_LOSS_ACTION, "bogus")
        storage.putString(AndroidAudioFocusSettings.KEY_TRANSIENT_LOSS_ACTION, "bogus")
        storage.putString(AndroidAudioFocusSettings.KEY_DUCK_LOSS_ACTION, "bogus")
        storage.putString(AndroidAudioFocusSettings.KEY_DUCK_VOLUME_PERCENT, "999")
        val fallback = AndroidAudioFocusSettings.read(storage)
        assertTrue(fallback.enabled)
        assertEquals(AudioFocusPermanentAction.PAUSE, fallback.permanentLossAction)
        assertEquals(AudioFocusTransientAction.PAUSE_AND_RESUME, fallback.transientLossAction)
        assertEquals(AudioFocusTransientAction.DUCK, fallback.duckLossAction)
        assertEquals(AndroidAudioFocusSettings.MAX_DUCK_VOLUME_PERCENT, fallback.duckVolumePercent)
    }

    @Test
    fun `presets resolve and preserve identity cleanly`() {
        val base = AndroidAudioFocusConfig()
        assertEquals(AudioFocusPreset.STANDARD, base.preset)
        assertEquals(AudioFocusPreset.STRICT_PAUSE, base.withPreset(AudioFocusPreset.STRICT_PAUSE).preset)
        assertEquals(AudioFocusPreset.QUIET_NO_RESUME, base.withPreset(AudioFocusPreset.QUIET_NO_RESUME).preset)
        assertEquals(AudioFocusPreset.MIX_DUCK, base.withPreset(AudioFocusPreset.MIX_DUCK).preset)
        assertEquals(AudioFocusPreset.IGNORE_ALL, base.withPreset(AudioFocusPreset.IGNORE_ALL).preset)

        // Adjusting duck percentage keeps STANDARD / MIX_DUCK habit identity intact
        assertEquals(AudioFocusPreset.STANDARD, base.copy(duckVolumePercent = 35).preset)
        assertEquals(
            AudioFocusPreset.MIX_DUCK,
            base.withPreset(AudioFocusPreset.MIX_DUCK).copy(duckVolumePercent = 40).preset,
        )
    }

    @Test
    fun `standard preset pauses on call and resumes on gain, ducks on nav`() {
        val sm = AndroidAudioFocusPolicyStateMachine()
        val cfg = AndroidAudioFocusConfig().withPreset(AudioFocusPreset.STANDARD)

        assertTrue(sm.shouldRequestSystemFocus(cfg))
        sm.onFocusRequestResult(true)
        assertFalse(sm.shouldRequestSystemFocus(cfg))

        // Navigation prompt -> duck to 20%, keep playing
        val duck = sm.onFocusChange(FocusChangeEvent.LOSS_TRANSIENT_CAN_DUCK, cfg, isCurrentlyPlaying = true)
        assertFalse(duck.shouldPause)
        assertTrue(duck.volumeChanged)
        assertEquals(0.2f, duck.duckGain, 0.001f)
        assertTrue(sm.isDucked)

        // Prompt ends -> restore full volume
        val unduck = sm.onFocusChange(FocusChangeEvent.GAIN, cfg, isCurrentlyPlaying = true)
        assertFalse(unduck.shouldResume)
        assertTrue(unduck.volumeChanged)
        assertEquals(1.0f, unduck.duckGain, 0.001f)
        assertFalse(sm.isDucked)

        // Incoming call -> pause and mark for auto-resume
        val callStart = sm.onFocusChange(FocusChangeEvent.LOSS_TRANSIENT, cfg, isCurrentlyPlaying = true)
        assertTrue(callStart.shouldPause)
        assertFalse(callStart.isPermanentLoss)
        assertTrue(sm.pausedByFocusLoss)

        // Call ends -> auto-resume
        val callEnd = sm.onFocusChange(FocusChangeEvent.GAIN, cfg, isCurrentlyPlaying = false)
        assertTrue(callEnd.shouldResume)
        assertFalse(sm.pausedByFocusLoss)
    }

    @Test
    fun `strict pause pauses even on duckable loss and resumes on gain`() {
        val sm = AndroidAudioFocusPolicyStateMachine()
        val cfg = AndroidAudioFocusConfig().withPreset(AudioFocusPreset.STRICT_PAUSE)
        sm.onFocusRequestResult(true)

        val navStart = sm.onFocusChange(FocusChangeEvent.LOSS_TRANSIENT_CAN_DUCK, cfg, isCurrentlyPlaying = true)
        assertTrue(navStart.shouldPause)
        assertFalse(sm.isDucked)
        assertEquals(1.0f, navStart.duckGain, 0.001f)

        val navEnd = sm.onFocusChange(FocusChangeEvent.GAIN, cfg, isCurrentlyPlaying = false)
        assertTrue(navEnd.shouldResume)
    }

    @Test
    fun `quiet no resume pauses on transient loss without auto-resuming`() {
        val sm = AndroidAudioFocusPolicyStateMachine()
        val cfg = AndroidAudioFocusConfig().withPreset(AudioFocusPreset.QUIET_NO_RESUME)
        sm.onFocusRequestResult(true)

        val callStart = sm.onFocusChange(FocusChangeEvent.LOSS_TRANSIENT, cfg, isCurrentlyPlaying = true)
        assertTrue(callStart.shouldPause)
        assertFalse(sm.pausedByFocusLoss)

        val callEnd = sm.onFocusChange(FocusChangeEvent.GAIN, cfg, isCurrentlyPlaying = false)
        assertFalse(callEnd.shouldResume)
    }

    @Test
    fun `mix duck ignores permanent loss and ducks on transient and nav`() {
        val sm = AndroidAudioFocusPolicyStateMachine()
        val cfg = AndroidAudioFocusConfig().withPreset(AudioFocusPreset.MIX_DUCK)
        sm.onFocusRequestResult(true)

        val otherMedia = sm.onFocusChange(FocusChangeEvent.LOSS, cfg, isCurrentlyPlaying = true)
        assertFalse(otherMedia.shouldPause)
        assertFalse(otherMedia.isPermanentLoss)
        assertFalse(sm.hasAudioFocus)

        val transientDuck = sm.onFocusChange(FocusChangeEvent.LOSS_TRANSIENT, cfg, isCurrentlyPlaying = true)
        assertFalse(transientDuck.shouldPause)
        assertTrue(transientDuck.volumeChanged)
        assertEquals(0.25f, transientDuck.duckGain, 0.001f)
    }

    @Test
    fun `ignore all disables focus request and ignores focus events`() {
        val sm = AndroidAudioFocusPolicyStateMachine()
        val cfg = AndroidAudioFocusConfig().withPreset(AudioFocusPreset.IGNORE_ALL)

        assertFalse(sm.shouldRequestSystemFocus(cfg))
        val loss = sm.onFocusChange(FocusChangeEvent.LOSS, cfg, isCurrentlyPlaying = true)
        assertFalse(loss.shouldPause)
        val transient = sm.onFocusChange(FocusChangeEvent.LOSS_TRANSIENT, cfg, isCurrentlyPlaying = true)
        assertFalse(transient.shouldPause)
        val duck = sm.onFocusChange(FocusChangeEvent.LOSS_TRANSIENT_CAN_DUCK, cfg, isCurrentlyPlaying = true)
        assertFalse(duck.volumeChanged)
        assertEquals(1.0f, duck.duckGain, 0.001f)
    }

    @Test
    fun `user pause during duck or transient pause clears auto-resume and restores duck gain`() {
        val sm = AndroidAudioFocusPolicyStateMachine()
        val cfg = AndroidAudioFocusConfig().withPreset(AudioFocusPreset.STANDARD)
        sm.onFocusRequestResult(true)

        sm.onFocusChange(FocusChangeEvent.LOSS_TRANSIENT_CAN_DUCK, cfg, isCurrentlyPlaying = true)
        assertTrue(sm.isDucked)
        assertTrue(sm.onUserPauseOrStop())
        assertFalse(sm.isDucked)
        assertEquals(1.0f, sm.currentDuckGain, 0.001f)

        // Start playing again -> call pauses -> user manually pauses during call -> GAIN must not resume
        sm.onFocusRequestResult(true)
        sm.onFocusChange(FocusChangeEvent.LOSS_TRANSIENT, cfg, isCurrentlyPlaying = true)
        assertTrue(sm.pausedByFocusLoss)
        assertFalse(sm.onUserPauseOrStop())
        assertFalse(sm.pausedByFocusLoss)

        val gainAfterUserPause = sm.onFocusChange(FocusChangeEvent.GAIN, cfg, isCurrentlyPlaying = false)
        assertFalse(gainAfterUserPause.shouldResume)
    }

    @Test
    fun `ducked state interrupted by call restores duck gain before pausing and resumes after call`() {
        val sm = AndroidAudioFocusPolicyStateMachine()
        val cfg = AndroidAudioFocusConfig().withPreset(AudioFocusPreset.STANDARD)
        sm.onFocusRequestResult(true)

        val duck = sm.onFocusChange(FocusChangeEvent.LOSS_TRANSIENT_CAN_DUCK, cfg, isCurrentlyPlaying = true)
        assertEquals(0.2f, duck.duckGain, 0.001f)

        val call = sm.onFocusChange(FocusChangeEvent.LOSS_TRANSIENT, cfg, isCurrentlyPlaying = true)
        assertTrue(call.shouldPause)
        assertTrue(call.volumeChanged)
        assertEquals(1.0f, call.duckGain, 0.001f)
        assertFalse(sm.isDucked)

        val gain = sm.onFocusChange(FocusChangeEvent.GAIN, cfg, isCurrentlyPlaying = false)
        assertTrue(gain.shouldResume)
        assertEquals(1.0f, gain.duckGain, 0.001f)
    }

    @Test
    fun `live config reload handles switching between ignore and standard while playing or ducked`() {
        val sm = AndroidAudioFocusPolicyStateMachine()
        val standard = AndroidAudioFocusConfig().withPreset(AudioFocusPreset.STANDARD)
        val ignore = standard.withPreset(AudioFocusPreset.IGNORE_ALL)

        // Start under IGNORE_ALL while playing -> switch to STANDARD -> should request focus immediately
        val toStandard = sm.onConfigChanged(standard, isCurrentlyPlaying = true)
        assertTrue(toStandard.shouldRequestSystemFocus)
        sm.onFocusRequestResult(true)

        // Currently ducked at 20%, user drags slider to 50% -> duck gain updates live
        sm.onFocusChange(FocusChangeEvent.LOSS_TRANSIENT_CAN_DUCK, standard, isCurrentlyPlaying = true)
        val sliderUpdate = sm.onConfigChanged(standard.copy(duckVolumePercent = 50), isCurrentlyPlaying = true)
        assertTrue(sliderUpdate.volumeChanged)
        assertEquals(0.5f, sliderUpdate.duckGain, 0.001f)

        // Switch to IGNORE_ALL while ducked -> abandon system focus & restore 100% volume
        val toIgnore = sm.onConfigChanged(ignore, isCurrentlyPlaying = true)
        assertTrue(toIgnore.shouldAbandonSystemFocus)
        assertTrue(toIgnore.volumeChanged)
        assertEquals(1.0f, toIgnore.duckGain, 0.001f)
        assertFalse(sm.isDucked)
        assertFalse(sm.hasAudioFocus)
    }

    private class FakeSettings : SettingsStorage {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun clear() = map.clear()
    }
}
