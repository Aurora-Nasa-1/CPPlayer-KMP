package cp.player.app

import cp.player.core.util.SettingsStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 轻量的持久化偏好流封装：把「读盘初值 → StateFlow 暴露 → 写盘 + 更新流」收口为一处，
 * 避免 `AppModel` 及各 Store 里为数十个开关重复同一套模板代码。
 */
internal class StoredPref<T>(
    private val storage: () -> SettingsStorage,
    val key: String,
    private val decode: (String?) -> T,
    private val encode: (T) -> String?,
    private val normalize: (T) -> T = { it },
    private val onChanged: ((T) -> Unit)? = null,
) {
    private val state by lazy { MutableStateFlow(read()) }
    val flow: StateFlow<T> get() = state.asStateFlow()

    val value: T get() = state.value

    fun read(): T = normalize(decode(storage().getString(key)))

    fun preview(value: T) {
        state.value = normalize(value)
    }

    fun set(value: T) {
        val normalized = normalize(value)
        val encoded = encode(normalized)
        val store = storage()
        if (encoded == null) store.remove(key) else store.putString(key, encoded)
        state.value = normalized
        onChanged?.invoke(normalized)
    }
}

internal fun boolPref(
    storage: () -> SettingsStorage,
    key: String,
    default: Boolean,
    onChanged: ((Boolean) -> Unit)? = null,
): StoredPref<Boolean> = StoredPref(
    storage = storage,
    key = key,
    decode = { it?.toBooleanStrictOrNull() ?: default },
    encode = { it.toString() },
    onChanged = onChanged,
)

internal fun clampedIntPref(
    storage: () -> SettingsStorage,
    key: String,
    default: Int,
    range: IntRange,
    onChanged: ((Int) -> Unit)? = null,
): StoredPref<Int> = StoredPref(
    storage = storage,
    key = key,
    decode = { (it?.toIntOrNull() ?: default).coerceIn(range.first, range.last) },
    encode = { it.toString() },
    normalize = { it.coerceIn(range.first, range.last) },
    onChanged = onChanged,
)

internal fun clampedFloatPref(
    storage: () -> SettingsStorage,
    key: String,
    defaultProvider: () -> Float,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
): StoredPref<Float> = StoredPref(
    storage = storage,
    key = key,
    decode = { (it?.toFloatOrNull() ?: defaultProvider()).coerceIn(range.start, range.endInclusive) },
    encode = { it.toString() },
    normalize = { it.coerceIn(range.start, range.endInclusive) },
)
