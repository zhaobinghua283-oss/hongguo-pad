package com.hongguo.account.protocol

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** 2026-12 云端收藏写入契约：gzip 压缩的 update/v 接口，来源 MainActivity。 */
class FavoriteRequestTest {
    private fun md5(bytes: ByteArray) = MessageDigest.getInstance("MD5").digest(bytes)
        .joinToString("") { "%02X".format(it.toInt() and 255) }

    @Test fun favoriteWriteUsesGzipUpdateEndpointAndMainActivitySource() {
        val server = MockWebServer(); server.start()
        val http = OkHttpClient()
        try {
            server.enqueue(MockResponse().setBody("""{"code":0}"""))
            server.enqueue(MockResponse().setBody("""{"code":0}"""))
            val credentials = AccountCredentials("sessionid=fixture; install_id=stale", "7100000000000000001", "7200000000000000001")
            val client = CloudAccountClient(http, server.url("/"), server.url("/register/"))
            val seriesId = "7300000000000000001"
            client.setFavorite(credentials, seriesId, true)
            val add = server.takeRequest()
            assertEquals("POST", add.method)
            assertEquals("/reading/bookapi/bookshelf/video/update/v", add.requestUrl!!.encodedPath)
            assertEquals(credentials.deviceId, add.requestUrl!!.queryParameter("device_id"))
            assertEquals(credentials.installId, add.requestUrl!!.queryParameter("iid"))
            assertEquals(appRequestCookie(credentials), add.getHeader("Cookie"))
            assertEquals("gzip", add.getHeader("Content-Encoding"))
            val addWire = add.body.readByteArray()
            assertEquals(md5(addWire), add.getHeader("x-ss-stub"))
            val addBody = JSONObject(GZIPInputStream(ByteArrayInputStream(addWire)).bufferedReader().use { it.readText() })
            assertEquals(false, addBody.getBoolean("is_cancelled"))
            val entry = addBody.getJSONArray("update_bookshelf_video_list").getJSONObject(0)
            assertEquals(seriesId, entry.getString("book_id"))
            assertEquals(2, entry.getInt("book_type"))
            assertEquals(13, entry.getLong("modify_time").toString().length)
            assertEquals(0, entry.getInt("video_shelf_operate_type"))
            val extra = addBody.getJSONObject("shark_extra")
            assertEquals("MainActivity", extra.getString("enter_from"))
            assertEquals("MainActivity", extra.getString("page_list"))
            assertEquals("", extra.getString("previous_page"))
            assertEquals("true", extra.getString("is_active_behavior"))
            assertEquals("0", extra.getString("inactive_type"))

            client.setFavorite(credentials, seriesId, false)
            val remove = server.takeRequest()
            assertEquals("/reading/bookapi/bookshelf/video/update/v", remove.requestUrl!!.encodedPath)
            assertEquals("gzip", remove.getHeader("Content-Encoding"))
            val removeWire = remove.body.readByteArray()
            assertEquals(md5(removeWire), remove.getHeader("x-ss-stub"))
            val removeBody = JSONObject(GZIPInputStream(ByteArrayInputStream(removeWire)).bufferedReader().use { it.readText() })
            assertFalse(removeBody.has("shark_extra"))
            val removed = removeBody.getJSONArray("update_bookshelf_video_list").getJSONObject(0)
            assertEquals(seriesId, removed.getString("book_id"))
            assertEquals(1, removed.getInt("video_shelf_operate_type"))
            assertEquals("", removed.getString("group_name"))
        } finally {
            server.shutdown(); http.dispatcher.executorService.shutdownNow(); http.connectionPool.evictAll()
        }
    }
}
