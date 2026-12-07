package cp.player.core.flags

import cp.player.core.sync.newDeviceId
import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSettingsStorage

/**
 * 本机持久化匿名安装标识。
 *
 * 与 `AppModel` 局域网发现共用 `cp_player_prefs` 中的 `device_id` 键：
 * 首次读取即生成并落盘，避免未开启局域网同步的用户退回固定 `"local"`，
 * 同时保证本地灰度分桶在进程重启与版本升级后保持稳定粘性（不主动上传外部服务）。
 */
object InstallIdentity {
    const val KEY_DEVICE_ID = "device_id"

    fun getOrCreate(storage: SettingsStorage = defaultSettingsStorage()): String {
        val existing = storage.getString(KEY_DEVICE_ID)?.trim()?.takeIf { it.isNotEmpty() }
        if (existing != null) return existing
        val generated = newDeviceId().trim().ifEmpty { "cp-fallback-install" }
        storage.putString(KEY_DEVICE_ID, generated)
        return generated
    }
}
