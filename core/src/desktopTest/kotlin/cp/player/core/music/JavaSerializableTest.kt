package cp.player.core.music

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.Serializable
import cp.player.core.provider.ProviderSettingItemSchema
import cp.player.core.provider.ProviderSettingOption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 领域模型必须实现 [java.io.Serializable]。
 *
 * 背景：Android 上保存导航返回栈（锁屏 / 切后台触发 `onSaveInstanceState`）走的是
 * Java 序列化，导航条目携带的领域模型不可序列化就会抛 `NotSerializableException`。
 * 各模型经 `cp.player.core.util.JavaSerializable`（expect/actual = `java.io.Serializable`）桥接，
 * 本测试保证现有 Android 状态保存兼容性没有被无意拆掉。
 */
class JavaSerializableTest {

    private fun assertSerializable(vararg instances: Any) {
        for (instance in instances) {
            assertTrue(
                instance is Serializable,
                "${instance::class.simpleName} 必须实现 java.io.Serializable（Android 返回栈持久化依赖）",
            )
        }
    }

    @Test
    fun domainModelsAreJavaSerializable() {
        val track = TrackSummary(
            id = "1", name = "歌", artist = "歌手", album = "专辑", coverUrl = null,
            durationMs = 0L, artists = listOf(ArtistSummary(1L, "歌手", null)),
        )
        assertSerializable(
            PlaylistSummary(1L, "歌单", null, 1, null),
            track,
            track.artists.first(),
            PlaylistDetail(PlaylistSummary(1L, "歌单", null, 1, null), listOf(track), null),
            AlbumSummary(1L, "专辑", null, "歌手", 1),
            AlbumDetail(1L, "专辑", null, "歌手", 1L, null, null, null, listOf(track)),
            ArtistProfile(1L, "歌手", null, null, emptyList(), 0, 0, 0),
            ProfileBundle(
                1L, setOf(ProfileRole.USER, ProfileRole.ARTIST), "昵称", null, null,
                albumCount = 2, playlistCount = 3, follows = 4, followeds = 5,
            ),
        )
    }

    @Test
    fun trackSummaryRoundTripsThroughObjectStream() {
        val track = TrackSummary(
            id = "1", name = "歌", artist = "A / B", album = "专辑", coverUrl = "https://x/y.jpg",
            durationMs = 1234L, artists = listOf(ArtistSummary(1L, "A", null), ArtistSummary(0L, "B", null)),
        )
        val bytes = ByteArrayOutputStream().use { out ->
            ObjectOutputStream(out).use { it.writeObject(track) }
            out.toByteArray()
        }
        val restored = ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() }
        assertEquals(track, restored)
    }

    @Test
    fun providerSettingSchemaAndNestedOptionsRoundTripThroughObjectStream() {
        val schema = ProviderSettingItemSchema(
            key = "quality",
            label = "音质",
            type = "select",
            options = listOf(
                ProviderSettingOption(label = "标准", value = "standard"),
                ProviderSettingOption(label = "无损", value = "lossless"),
            ),
        )
        assertSerializable(schema, *schema.options!!.toTypedArray())
        val bytes = ByteArrayOutputStream().use { out ->
            ObjectOutputStream(out).use { it.writeObject(schema) }
            out.toByteArray()
        }
        val restored = ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() }
        assertEquals(schema, restored)
    }
}
