// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.playback

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MobilePlayerV5Test {
    @Test fun legacyMedusaDeviceFieldsFollowTheSuppliedProfile() {
        val signer = Signer()
        val method = Signer::class.java.getDeclaredMethod("deviceProto", Map::class.java).apply { isAccessible = true }
        val fixture = AndroidPlaybackProfile.query().apply {
            put("device_id", "123")
            put("device_type", "FixturePhone")
            put("device_brand", "FixtureBrand")
            put("os_version", "13")
            put("os_api", "33")
        }
        val plaintext = String(method.invoke(signer, fixture) as ByteArray, Charsets.ISO_8859_1)
        assertTrue(plaintext.contains("FixturePhone"))
        assertTrue(plaintext.contains("FixtureBrand"))
        assertFalse(plaintext.contains("Redmi"))
        assertFalse(plaintext.contains("Xiaomi"))
    }

    @Test fun compressedSingleRequestAsksForTheSelectedEpisodeAndAllQualities() {
        val request = MobilePlayerV5.requestSingle(
            "1234", "1234567890123456789", "9876543210987654321", "synthetic", 1800000000000, null
        )
        assertTrue(request.url.startsWith(MobilePlayerV5.SINGLE_ENDPOINT + "?"))
        assertEquals("gzip", request.headers["Content-Encoding"])
        assertEquals(digest("MD5", request.body).hex().uppercase(), request.headers["x-ss-stub"])
        assertFalse(request.headers.keys.any { it.equals("Cookie", ignoreCase = true) })
        for (name in listOf("x-argus", "x-ladon", "x-gorgon", "x-helios", "x-medusa")) {
            assertFalse("Missing $name", request.headers[name].isNullOrBlank())
        }
        assertEquals("1800000000", request.headers["x-khronos"])
        assertEquals(request.url.substringAfter("_rticket=").substringBefore('&'), request.headers["x-ss-req-ticket"])
        val body = JSONObject(GZIPInputStream(ByteArrayInputStream(request.body)).bufferedReader().use { it.readText() })
        assertEquals("1234", body.getString("video_id"))
        assertFalse(body.has("mixed_video_id_map"))
        val options = body.getJSONObject("biz_param")
        assertEquals(1, options.getInt("device_level"))
        assertEquals(3, options.getInt("video_platform"))
        assertTrue(options.getBoolean("need_all_video_definition"))
    }

    @Test fun legacyBatchAndSingleTabUseTheirOwnParameterFormats() {
        val request = MobilePlayerV5.request("1234", "11", "22", "fixture", 1800000000000, legacy = true)
        val body = JSONObject(GZIPInputStream(ByteArrayInputStream(request.body)).bufferedReader().use { it.readText() })
        assertTrue(request.url.startsWith(MobilePlayerV5.LEGACY_ENDPOINT + "?"))
        assertEquals("1234", body.getJSONObject("mixed_video_id_map").getJSONArray("1").getString(0))
        assertEquals("1234", body.getString("video_id"))
        assertEquals(1, body.getInt("content_type"))
        assertFalse(body.has("dr_scene"))
        assertFalse(body.getJSONObject("biz_param").has("caller_scene"))
        for (single in listOf(true, false)) {
            val tab = MobilePlayerV5.requestVideoTab("1234", "11", "22", "fixture", 1800000000000, single = single)
            val endpoint = if (single) MobilePlayerV5.SINGLE_TAB_ENDPOINT else MobilePlayerV5.TAB_ENDPOINT
            assertTrue(tab.url.startsWith(endpoint + "?"))
            val fields = tab.url.substringAfter('?').split('&')
            assertTrue("video_id=1234" in fields)
            assertTrue("need_all_video_definition=" + (if (single) "true" else "1") in fields)
            for (key in listOf("need_mp4_align", "use_os_player"))
                assertTrue(key + "=" + (if (single) "false" else "0") in fields)
        }
    }

    @Test fun compressedModelAndSignatureUseIdenticalBytesWithoutAccountCookies() {
        val request = MobilePlayerV5.request("1234", "1234567890123456789", "9876543210987654321", "synthetic", 1800000000000)
        val body = JSONObject(GZIPInputStream(ByteArrayInputStream(request.body)).bufferedReader().readText())
        assertEquals(1, body.getJSONObject("biz_param").getInt("device_level"))
        assertEquals("1234", body.getJSONObject("mixed_video_id_map").getJSONArray("1").getString(0))
        assertEquals("player", body.getJSONObject("biz_param").getString("caller_scene"))
        assertFalse(body.has("video_id"))
        assertFalse(body.has("content_type"))
        assertEquals("player", body.getString("dr_scene"))
        assertEquals(digest("MD5", request.body).hex().uppercase(), request.headers["x-ss-stub"])
        assertEquals("gzip", request.headers["Content-Encoding"])
        assertEquals("1800000000", request.headers["x-khronos"])
        assertTrue(request.headers["x-medusa"]!!.isNotBlank())
        assertTrue(request.headers["x-helios"]!!.isNotBlank())
        assertFalse(request.headers.containsKey("Cookie"))
        assertFalse(request.headers.containsKey("x-argus"))
        assertFalse(request.headers.containsKey("x-ladon"))
        assertTrue(request.url.startsWith(MobilePlayerV5.ENDPOINT + "?"))
        assertEquals(0, Signer(mobileV5 = true).branch(request.url.substringAfter('?'), request.body, 1800000000))
    }

    /** 2026-12-24 起 7.4.7.32 官方单集取流：reading.snssdk.com + 扁平 body + 新信封。 */
    @Test fun currentSingleRequestMatchesThe74732WireShape() {
        val request = MobilePlayerV5.requestSingleCurrent(
            "1234", "1234567890123456789", "9876543210987654321", "synthetic", 1800000000000
        )
        assertTrue(request.url.startsWith(MobilePlayerV5.CURRENT_SINGLE_ENDPOINT + "?"))
        val query = request.url.substringAfter('?').split('&')
        assertEquals(21, query.size)
        for (expected in listOf(
            "aid=8662", "app_name=novelread", "version_code=74732", "version_name=7.4.7.32",
            "update_version_code=74732", "manifest_version_code=74732", "os=android", "ssmix=a",
            "channel=update_64", "device_platform=android", "device_type=25053RT47C",
            "device_brand=Redmi", "os_version=16", "os_api=36", "ac=wifi", "language=zh",
            "host_abi=arm64-v8a", "iid=9876543210987654321", "cdid=synthetic",
            "device_id=1234567890123456789",
        )) assertTrue("Missing $expected in $query", expected in query)
        val ticket = query.last()
        assertTrue(ticket, ticket.startsWith("_rticket=180000000000") && ticket.length == 22)
        assertEquals("gzip", request.headers["Content-Encoding"])
        assertEquals("okhttp/4.12.0", request.headers["User-Agent"])
        assertEquals("application/json", request.headers["Accept"])
        assertEquals(digest("MD5", request.body).hex().uppercase(), request.headers["x-ss-stub"])
        assertEquals("1800000000", request.headers["x-khronos"])
        assertTrue(request.headers["x-medusa"]!!.isNotBlank())
        assertTrue(request.headers["x-helios"]!!.isNotBlank())
        assertFalse(request.headers.keys.any { it.equals("Cookie", ignoreCase = true) })
        val body = JSONObject(GZIPInputStream(ByteArrayInputStream(request.body)).bufferedReader().readText())
        assertEquals("1234", body.getString("video_id"))
        assertEquals(0, body.getInt("video_id_type"))
        assertEquals(4, body.getInt("device_level"))
        assertTrue(body.getBoolean("need_all_video_definition"))
        assertFalse(body.getBoolean("need_mp4_align"))
        assertFalse(body.getBoolean("use_os_player"))
        assertEquals(1024, body.getInt("video_platform"))
        assertEquals(4, body.getInt("source"))
        assertEquals("", body.getString("from_video_id"))
        assertFalse(body.has("biz_param"))
    }
}
