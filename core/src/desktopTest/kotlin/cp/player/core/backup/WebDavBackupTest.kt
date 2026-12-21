package cp.player.core.backup

import cp.player.core.util.SecretCipher
import cp.player.core.util.SettingsStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WebDavBackupTest {

    private class FakeSettings : SettingsStorage {
        val map = LinkedHashMap<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun remove(key: String) { map.remove(key) }
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun clear() { map.clear() }
        override fun getAll(): Map<String, String> = LinkedHashMap(map)
    }

    private class FakeCipher : SecretCipher {
        override fun encrypt(plain: String): String = plain.reversed()
        override fun decrypt(token: String): String = token.reversed()
    }

    @Test
    fun urlUtilsNormalizeAndEncode() {
        assertEquals("https://dav.example.com/dav", WebDavUrlUtils.normalizeServerUrl("  https://dav.example.com/dav/// "))
        assertEquals("/CPPlayer/backups", WebDavUrlUtils.normalizeRemoteDir("CPPlayer\\backups/"))
        assertEquals(
            "https://dav.example.com/dav/CPPlayer/backups/my%20backup.zip",
            WebDavUrlUtils.joinUrl("https://dav.example.com/dav/", "/CPPlayer/backups/my backup.zip"),
        )
        assertEquals("cpplayer-backup 1.zip", WebDavUrlUtils.fileNameFromHref("/dav/backups/cpplayer-backup%201.zip"))
    }

    @Test
    fun xmlParserHandlesPrefixedAndUnprefixedResponses() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>/dav/CPPlayer/backups/</D:href>
                <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/CPPlayer/backups/cpplayer-backup-20261220-120000.zip</D:href>
                <D:propstat><D:prop>
                  <D:getcontentlength>4096</D:getcontentlength>
                  <D:getlastmodified>Sun, 20 Dec 2026 12:00:00 GMT</D:getlastmodified>
                </D:prop></D:propstat>
              </D:response>
              <response>
                <href>/dav/CPPlayer/backups/my%20backup.zip</href>
                <propstat><prop>
                  <getcontentlength>1024</getcontentlength>
                  <getlastmodified>Mon, 21 Dec 2026 09:00:00 GMT</getlastmodified>
                </prop></propstat>
              </response>
            </D:multistatus>
        """.trimIndent()

        val files = WebDavXmlParser.parsePropfindResponse(xml, queriedDirName = "backups")
        assertEquals(2, files.size)
        assertEquals("cpplayer-backup-20261220-120000.zip", files[0].name)
        assertEquals(4096L, files[0].sizeBytes)
        assertEquals("my backup.zip", files[1].name)
        assertEquals(1024L, files[1].sizeBytes)
        assertTrue(files.all { it.isBackupArchive })
    }

    @Test
    fun configStoreEncryptsPassword() {
        val storage = FakeSettings()
        val store = WebDavConfigStore(storage = storage, cipher = FakeCipher())
        store.save(
            WebDavConfig(
                enabled = true,
                serverUrl = "https://dav.jianguoyun.com/dav/",
                username = "user@example.com",
                password = "app-password-123",
                remoteDir = "CPPlayer/backups",
            ),
        )
        // 落盘 JSON 中不能包含明文密码
        val rawJson = storage.getString("config_json").orEmpty()
        assertTrue(!rawJson.contains("app-password-123"))
        val loaded = store.load()
        assertEquals("app-password-123", loaded.password)
        assertEquals("https://dav.jianguoyun.com/dav", loaded.serverUrl)
        assertEquals("/CPPlayer/backups", loaded.remoteDir)
    }
}
