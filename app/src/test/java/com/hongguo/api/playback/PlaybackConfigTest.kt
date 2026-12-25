package com.hongguo.api.playback

import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 取流配置（内置默认 + 远程 JSON）的解析、校验与请求构造测试。
 * 配置驱动的目标是：接口地址 / 公共参数 / 请求体 / UA / 线路顺序变化时无需发版。
 */
class PlaybackConfigTest {
    @After fun cleanup() {
        PlaybackConfigStore.reset()
    }

    @Test fun repositoryConfigIsValidAndNotOlderThanBuiltIn() {
        val candidates = listOf(
            File("config/playback.json"),
            File("../config/playback.json"),
            File("../../config/playback.json"),
        )
        val file = candidates.firstOrNull { it.isFile }
        assertNotNull("config/playback.json should exist next to the app module", file)
        val repo = PlaybackConfig.parse(file!!.readText())
        assertEquals(PlaybackConfig.SCHEMA_VERSION, repo.schemaVersion)
        assertTrue(repo.configVersion >= PlaybackConfig.BUILT_IN_VERSION)
        // 同版本时必须与内置默认逐字段一致，避免「仓库配置」与「发包内置」悄悄分叉。
        if (repo.configVersion == PlaybackConfig.BUILT_IN.configVersion) {
            assertEquals(PlaybackConfig.BUILT_IN, repo)
        }
    }

    @Test fun builtInConfigKeepsThe124WireShape() {
        val config = PlaybackConfig.BUILT_IN
        assertEquals(1, config.configVersion)
        assertEquals(listOf("https://reading.snssdk.com/novel/player/video_model/v1/"), config.singleCurrent.endpoints)
        assertTrue(config.singleCurrent.enabled)
        assertTrue(config.singleCurrent.gzip)
        assertEquals("okhttp/4.12.0", config.singleCurrent.userAgent)
        assertEquals(
            "{\"video_id\":\"4242\",\"video_id_type\":0,\"device_level\":4,\"need_all_video_definition\":true," +
                "\"need_mp4_align\":false,\"use_os_player\":false,\"video_platform\":1024,\"source\":4,\"from_video_id\":\"\"}",
            config.singleCurrent.bodyText("4242"),
        )
        assertEquals(
            listOf("SINGLE_CURRENT", "SINGLE_TAB", "SINGLE_V5", "MOBILE_V5", "LEGACY_MULTI", "TAB_V5", "LEGACY_SINGLE"),
            config.modelRoutes,
        )
        assertEquals("74732", config.singleCurrent.appParameters["version_code"])
        assertEquals("7.4.7.32", config.singleCurrent.appParameters["version_name"])
    }

    @Test fun customConfigBuildsOneRequestPerEndpointWithoutGzip() {
        val config = PlaybackConfig.parse(
            """
            {
              "schemaVersion": 1,
              "configVersion": 7,
              "name": "测试配置",
              "singleCurrent": {
                "enabled": true,
                "endpoints": [
                  "https://api5-normal-sinfonlinea.fqnovel.com/novel/player/video_model/v1/",
                  "https://reading.snssdk.com/novel/player/video_model/v1/"
                ],
                "appParameters": {"version_code": "75000", "version_name": "7.5.0.0", "device_type": "25053RT47C",
                                  "os_version": "16", "channel": "update_64", "custom": "x"},
                "body": {"video_id": "${'$'}vid", "source": 9, "use_os_player": false},
                "gzip": false,
                "userAgent": "CustomUA/1.0"
              },
              "modelRoutes": ["SINGLE_TAB", "SINGLE_CURRENT"]
            }
            """.trimIndent()
        )
        assertEquals(7, config.configVersion)
        assertEquals("测试配置", config.name)
        assertEquals(listOf("SINGLE_TAB", "SINGLE_CURRENT"), config.modelRoutes)

        val requests = MobilePlayerV5.requestSingleCurrent("4242", config, "111", "222", "333", 1_800_000_000_000L)
        assertEquals(2, requests.size)
        val plain = "{\"video_id\":\"4242\",\"source\":9,\"use_os_player\":false}"
        for ((index, request) in requests.withIndex()) {
            assertEquals(config.singleCurrent.endpoints[index], request.url.substringBefore("?"))
            assertTrue(request.url.contains("version_name=7.5.0.0"))
            assertTrue(request.url.contains("custom=x"))
            assertTrue(request.url.contains("device_id=111"))
            assertTrue(request.url.contains("iid=222"))
            assertTrue(request.url.contains("cdid=333"))
            assertEquals(plain, String(request.body, Charsets.UTF_8))
            assertEquals("CustomUA/1.0", request.headers["User-Agent"])
            assertNull("未压缩时不应带 Content-Encoding", request.headers["Content-Encoding"])
            assertEquals(md5(plain), request.headers["x-ss-stub"])
            assertNotNull(request.headers["x-medusa"])
            assertNotNull(request.headers["x-khronos"])
        }
    }

    @Test fun customConfigWithGzipCompressesBodyAndKeepsSignature() {
        val raw = PlaybackConfig.BUILT_IN_JSON
            .replace("https://reading.snssdk.com/novel/player/video_model/v1/", "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/video_model/v1/")
            .replace("\"configVersion\": 1", "\"configVersion\": 2")
        val config = PlaybackConfig.parse(raw)
        PlaybackConfigStore.install(config, remote = true)
        assertSame(config, PlaybackConfigStore.current())
        assertTrue(PlaybackConfigStore.isRemote())

        val request = MobilePlayerV5.requestSingleCurrent("4242", "111", "222", "333", 1_800_000_000_000L)
        assertTrue(request.url.startsWith("https://api5-normal-sinfonlineb.fqnovel.com/novel/player/video_model/v1/?"))
        assertEquals("gzip", request.headers["Content-Encoding"])
        val text = GZIPInputStream(ByteArrayInputStream(request.body)).use { it.readBytes().toString(Charsets.UTF_8) }
        assertEquals(config.singleCurrent.bodyText("4242"), text)
        // x-ss-stub 是实际发送的（gzip 压缩后的）请求体的 MD5，与 MobilePlayerV5 的既有行为一致。
        assertEquals(md5(request.body), request.headers["x-ss-stub"])

        PlaybackConfigStore.reset()
        assertFalse(PlaybackConfigStore.isRemote())
        assertTrue(
            MobilePlayerV5.requestSingleCurrent("4242", "111", "222", "333", 1_800_000_000_000L).url
                .startsWith("https://reading.snssdk.com/novel/player/video_model/v1/?"),
        )
    }

    @Test fun invalidConfigsAreRejected() {
        fun withChange(old: String, new: String): String {
            assertTrue("fixture should contain $old", PlaybackConfig.BUILT_IN_JSON.contains(old))
            return PlaybackConfig.BUILT_IN_JSON.replace(old, new)
        }
        val invalid = listOf(
            "not json" to "不是 JSON",
            withChange("\"schemaVersion\": 1", "\"schemaVersion\": 2") to "不支持的配置结构版本",
            withChange("\"configVersion\": 1", "\"configVersion\": 0") to "配置版本",
            withChange("https://reading.snssdk.com/novel/player/video_model/v1/", "http://reading.snssdk.com/novel/player/video_model/v1/") to "HTTPS",
            withChange("https://reading.snssdk.com/novel/player/video_model/v1/", "https://evil.example.com/novel/player/video_model/v1/") to "域名",
            withChange("https://reading.snssdk.com/novel/player/video_model/v1/", "https://user@reading.snssdk.com/novel/player/video_model/v1/") to "配置",
            withChange("\"video_id\": \"${'$'}vid\"", "\"video_id\": \"fixed\"") to "vid",
            withChange("  \"channel\": \"update_64\",\n", "") to "channel",
            withChange("\"version_name\": \"7.4.7.32\"", "\"version_name\": {\"nested\": 1}") to "version_name",
            withChange(
                "\"modelRoutes\": [\"SINGLE_CURRENT\", \"SINGLE_TAB\", \"SINGLE_V5\", \"MOBILE_V5\", \"LEGACY_MULTI\", \"TAB_V5\", \"LEGACY_SINGLE\"]",
                "\"modelRoutes\": [\"NOPE\"]",
            ) to "线路",
            withChange(
                "\"endpoints\": [\"https://reading.snssdk.com/novel/player/video_model/v1/\"]",
                "\"endpoints\": [\"https://a.fqnovel.com/1\", \"https://b.fqnovel.com/2\", \"https://c.fqnovel.com/3\", \"https://d.fqnovel.com/4\", \"https://e.fqnovel.com/5\"]",
            ) to "地址数量",
        )
        for ((raw, hint) in invalid) {
            val error = assertThrows("应拒绝：$hint", IllegalArgumentException::class.java) { PlaybackConfig.parse(raw) }
            assertNotNull(error.message)
        }
        // 配置解析失败不得影响当前生效配置。
        assertSame(PlaybackConfig.BUILT_IN, PlaybackConfigStore.current())
    }

    private fun md5(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02X".format(it) }

    private fun md5(text: String): String = md5(text.toByteArray(Charsets.UTF_8))
}
