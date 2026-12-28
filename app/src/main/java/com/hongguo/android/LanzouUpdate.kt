package com.hongguo.android

import com.hongguo.api.util.Json
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileOutputStream
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

/**
 * Alternative update download channel: the release APK is wrapped in a zip and shared through
 * Lanzou Cloud (蓝奏云). Lanzou's free accounts cannot share APK files, so the shared archive
 * contains exactly the same APK that is published on GitHub. Both the archive and the extracted
 * APK are checked against the SHA-256 values in the update manifest before anything is installed.
 */
internal object LanzouShare {
    private val HOST = Regex(
        "^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.lanzou[a-z]\\.com$",
        RegexOption.IGNORE_CASE,
    )
    private val PATH = Regex("^/[A-Za-z0-9_-]{5,64}/?$")

    fun validateShareUrl(raw: String): URI {
        val uri = try { URI(raw.trim()) } catch (_: Exception) { throw IllegalArgumentException("LANZOU_URL_INVALID") }
        val host = uri.host
        val valid = uri.scheme.equals("https", ignoreCase = true) && host != null && HOST.matches(host) &&
            (uri.port == -1 || uri.port == 443) && uri.rawUserInfo == null && uri.rawFragment == null &&
            !uri.isOpaque && PATH.matches(uri.rawPath.orEmpty())
        if (!valid) throw IllegalArgumentException("LANZOU_URL_INVALID")
        return uri
    }

    fun isShareHost(host: String?): Boolean = host != null && HOST.matches(host)
}

/** Solves Lanzou's `acw_sc__v2` JavaScript cookie challenge (pure JVM, no WebView needed). */
internal object AcwChallenge {
    private val ARG1 = Regex("arg1='([0-9A-Za-z]+)'")
    private val ORDER = intArrayOf(
        15, 35, 29, 24, 33, 16, 1, 38, 10, 9, 19, 31, 40, 27, 22, 23, 25, 13, 6, 11,
        39, 18, 20, 8, 14, 21, 32, 26, 2, 30, 7, 4, 17, 5, 3, 28, 34, 37, 12, 36,
    )
    private const val KEY = "3000176000856006061501533003690027800375"
    private const val HEX = "0123456789abcdef"

    fun solve(html: String): String? = ARG1.find(html)?.groupValues?.get(1)?.let(::solveArg)

    fun solveArg(arg1: String): String {
        val unboxed = CharArray(ORDER.size)
        for (index in 0 until minOf(arg1.length, ORDER.size)) {
            val position = ORDER.indexOf(index + 1)
            if (position >= 0) unboxed[position] = arg1[index]
        }
        val output = StringBuilder(ORDER.size)
        for (index in 0 until ORDER.size step 2) {
            val left = unboxed[index].digitToIntOrNull(16) ?: return ""
            val right = unboxed[index + 1].digitToIntOrNull(16) ?: return ""
            val keyLeft = KEY[index].digitToIntOrNull(16) ?: return ""
            val keyRight = KEY[index + 1].digitToIntOrNull(16) ?: return ""
            val value = ((left shl 4) or right) xor ((keyLeft shl 4) or keyRight)
            output.append(HEX[value ushr 4]).append(HEX[value and 0x0f])
        }
        return output.toString()
    }
}

/** Parsers for the three Lanzou pages involved in resolving a share link to a temporary file URL. */
internal object LanzouPages {
    private val IFRAME = Regex("<iframe[^>]*\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val WP_SIGN = Regex("var\\s+wp_sign\\s*=\\s*'([^']*)'")
    private val AJAX_DATA = Regex("var\\s+ajaxdata\\s*=\\s*'([^']*)'")
    private val KDNS = Regex("var\\s+kdns\\s*=\\s*(\\d+)")
    private val FILE_ID = Regex("/ajaxfiles\\.php\\?file=(\\d+)")
    private val DOWN_3 = Regex("var\\s+down_3\\s*=\\s*'([^']*)'")

    data class Ticket(
        val fileId: String,
        val wpSign: String,
        val ajaxData: String,
        val kdns: String,
        val down3: String,
    )

    data class Direct(val dom: String, val url: String)

    fun iframePath(html: String): String? {
        val path = IFRAME.find(html)?.groupValues?.get(1)?.trim() ?: return null
        return path.takeIf { it.startsWith("/") && !it.startsWith("//") && it.length <= 512 }
    }

    fun parseTicket(html: String): Ticket? {
        val fileId = FILE_ID.find(html)?.groupValues?.get(1) ?: return null
        val sign = WP_SIGN.find(html)?.groupValues?.get(1) ?: return null
        if (sign.isBlank() || fileId.isBlank()) return null
        return Ticket(
            fileId = fileId,
            wpSign = sign,
            ajaxData = AJAX_DATA.find(html)?.groupValues?.get(1).orEmpty(),
            kdns = KDNS.find(html)?.groupValues?.get(1) ?: "1",
            down3 = DOWN_3.find(html)?.groupValues?.get(1).orEmpty(),
        )
    }

    fun parseAjax(body: String): Direct? {
        val root = try { Json.parseObject(body.trim()) } catch (_: RuntimeException) { return null }
        if (Json.optStr(root["zt"]) != "1") return null
        val dom = Json.optStr(root["dom"]).trim().trimEnd('/')
        val url = Json.optStr(root["url"])
        if (dom.isEmpty() || url.isEmpty()) return null
        return Direct(dom, url)
    }

    fun errorMessage(shareHtml: String): String? = when {
        shareHtml.contains("非会员") -> "蓝奏云分享不可用（非会员无法分享 APK），请改用 GitHub 直连下载"
        shareHtml.contains("文件不存在") || shareHtml.contains("取消分享") ||
            shareHtml.contains("链接失效") || shareHtml.contains("来晚啦") -> "蓝奏云分享已失效，请改用 GitHub 直连下载"
        shareHtml.contains("输入密码") || shareHtml.contains("提取码") -> "蓝奏云分享需要提取码，请改用 GitHub 直连下载"
        else -> null
    }
}

/**
 * Resolves a Lanzou share link (share page -> iframe page -> ajaxfiles ticket -> node URL) and
 * streams the shared zip to a file. Only HTTPS is followed. Every failure is translated into a
 * short user-facing [UpdateInstallException] that suggests the GitHub channel instead.
 */
internal class LanzouDownloader(
    private val connectionFactory: (URI) -> HttpsURLConnection = { uri ->
        uri.toURL().openConnection() as HttpsURLConnection
    },
) {
    private class Reply(val status: Int, val location: String?, val body: ByteArray)

    fun download(
        update: AppUpdate,
        destination: File,
        onProgress: (Long, Long) -> Unit,
        checkCancelled: () -> Unit,
    ) {
        val expectedSize = update.lanzouSizeBytes
        val shareUri = try { LanzouShare.validateShareUrl(update.lanzouUrl) }
        catch (_: IllegalArgumentException) { throw UpdateInstallException("蓝奏云下载地址无效，请改用 GitHub 直连下载") }
        val cookies = mutableMapOf<String, String>()

        // 1. Share page -> iframe page -> file ticket.
        val (shareUrl, shareHtml) = fetchText(shareUri, null, cookies, checkCancelled, ::shareHost)
        val host = shareUrl.host ?: throw UpdateInstallException("蓝奏云链接已失效，请改用 GitHub 直连下载")
        val iframePath = LanzouPages.iframePath(shareHtml)
            ?: throw UpdateInstallException(LanzouPages.errorMessage(shareHtml) ?: "蓝奏云分享页面异常，请改用 GitHub 直连下载")
        val iframeUri = URI("https://$host$iframePath")
        val (iframeUrl, iframeHtml) = fetchText(iframeUri, shareUrl.toString(), cookies, checkCancelled, ::shareHost)
        val ticket = LanzouPages.parseTicket(iframeHtml)
            ?: throw UpdateInstallException("蓝奏云分享页面已变化，请改用 GitHub 直连下载")
        val referer = iframeUrl.toString()

        // 2. Ask the share API for the temporary node URL (POST, form encoded).
        val ajaxUri = URI("https://$host/ajaxfiles.php?file=${ticket.fileId}")
        val form = buildString {
            append("action=downprocess")
            append("&websignkey=").append(encode(ticket.ajaxData))
            append("&signs=").append(encode(ticket.ajaxData))
            append("&sign=").append(encode(ticket.wpSign))
            append("&websign=&kd=").append(encode(ticket.kdns.ifBlank { "1" }))
            append("&ves=1")
        }
        var direct: LanzouPages.Direct? = null
        var ajaxAttempts = 0
        while (direct == null) {
            checkCancelled()
            val reply = execute(ajaxUri, "POST", referer, cookies[host], form, checkCancelled)
            if (reply.status != 200) throw UpdateInstallException("蓝奏云接口暂时不可用（HTTP ${reply.status}），请改用 GitHub 直连下载")
            val text = String(reply.body, StandardCharsets.UTF_8)
            val solved = AcwChallenge.solve(text)
            if (solved != null) {
                cookies[host] = "acw_sc__v2=$solved"
                if (++ajaxAttempts > MAX_CHALLENGES) throw UpdateInstallException("蓝奏云安全校验未通过，请改用 GitHub 直连下载")
                continue
            }
            direct = LanzouPages.parseAjax(text)
                ?: throw UpdateInstallException("蓝奏云下载地址获取失败，请改用 GitHub 直连下载")
        }

        // 3. The node URL answers with another acw challenge or a redirect to the real file URL.
        val dom = try { URI(direct.dom) } catch (_: Exception) { null }
            ?: throw UpdateInstallException("蓝奏云下载地址无效，请改用 GitHub 直连下载")
        validateHttps(dom, "蓝奏云下载地址无效，请改用 GitHub 直连下载")
        val nodeUri = try { URI(dom.toString().trimEnd('/') + "/file/" + direct.url + ticket.down3.ifBlank { "&toolsdown" }) }
        catch (_: Exception) { throw UpdateInstallException("蓝奏云下载地址无效，请改用 GitHub 直连下载") }
        var directUri: URI? = null
        var nodeAttempts = 0
        var serverRetries = 0
        while (directUri == null) {
            checkCancelled()
            val reply = execute(nodeUri, "GET", referer, cookies[nodeUri.host], null, checkCancelled)
            when {
                reply.status in REDIRECT_STATUSES -> {
                    val location = reply.location ?: throw UpdateInstallException("蓝奏云下载地址解析失败，请改用 GitHub 直连下载")
                    directUri = resolveHttps(nodeUri, location, "蓝奏云下载地址无效，请改用 GitHub 直连下载")
                }
                reply.status == 200 -> {
                    val text = String(reply.body, StandardCharsets.UTF_8)
                    val solved = AcwChallenge.solve(text)
                    if (solved != null) {
                        val nodeHost = nodeUri.host ?: throw UpdateInstallException("蓝奏云下载地址无效，请改用 GitHub 直连下载")
                        cookies[nodeHost] = "acw_sc__v2=$solved"
                        if (++nodeAttempts > MAX_CHALLENGES) throw UpdateInstallException("蓝奏云安全校验未通过，请改用 GitHub 直连下载")
                    } else if (++serverRetries > 2) {
                        throw UpdateInstallException("蓝奏云下载地址解析失败，请改用 GitHub 直连下载")
                    }
                }
                reply.status >= 500 && ++serverRetries <= 2 -> Unit
                else -> throw UpdateInstallException("蓝奏云下载节点暂时不可用（HTTP ${reply.status}），请改用 GitHub 直连下载")
            }
        }

        // 4. Stream the zip and verify its declared size while writing.
        downloadStream(directUri, destination, expectedSize, referer, cookies, onProgress, checkCancelled)
    }

    private fun shareHost(uri: URI): URI {
        val host = uri.host
        val allowed = uri.scheme.equals("https", ignoreCase = true) && host != null && LanzouShare.isShareHost(host) &&
            (uri.port == -1 || uri.port == 443) && uri.rawUserInfo == null && uri.rawFragment == null && !uri.isOpaque
        if (!allowed) throw UpdateInstallException("蓝奏云链接已失效，请改用 GitHub 直连下载")
        return uri
    }

    private fun validateHttps(uri: URI, message: String) {
        val allowed = uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.rawUserInfo == null &&
            (uri.port == -1 || uri.port == 443) && uri.rawFragment == null && !uri.isOpaque
        if (!allowed) throw UpdateInstallException(message)
    }

    private fun resolveHttps(current: URI, location: String, message: String): URI {
        val next = try { current.resolve(location.trim()) } catch (_: Exception) { throw UpdateInstallException(message) }
        validateHttps(next, message)
        return next
    }

    private fun fetchText(
        start: URI,
        referer: String?,
        cookies: MutableMap<String, String>,
        checkCancelled: () -> Unit,
        allow: (URI) -> URI,
    ): Pair<URI, String> {
        var current = start
        var redirects = 0
        var challenges = 0
        repeat(MAX_REDIRECTS + MAX_CHALLENGES + 2) {
            val reply = execute(current, "GET", referer, current.host?.let { cookies[it] }, null, checkCancelled)
            if (reply.status in REDIRECT_STATUSES) {
                if (++redirects > MAX_REDIRECTS) throw UpdateInstallException("蓝奏云链接跳转过多，请改用 GitHub 直连下载")
                val location = reply.location ?: throw UpdateInstallException("蓝奏云链接已失效，请改用 GitHub 直连下载")
                current = try { allow(current.resolve(location.trim())) }
                catch (error: UpdateInstallException) { throw error }
                catch (_: Exception) { throw UpdateInstallException("蓝奏云链接已失效，请改用 GitHub 直连下载") }
                return@repeat
            }
            if (reply.status != 200) throw UpdateInstallException("蓝奏云暂时无法访问（HTTP ${reply.status}），请改用 GitHub 直连下载")
            val text = String(reply.body, StandardCharsets.UTF_8)
            val solved = AcwChallenge.solve(text)
            if (solved != null) {
                val host = current.host ?: throw UpdateInstallException("蓝奏云链接已失效，请改用 GitHub 直连下载")
                if (++challenges > MAX_CHALLENGES) throw UpdateInstallException("蓝奏云安全校验未通过，请改用 GitHub 直连下载")
                cookies[host] = "acw_sc__v2=$solved"
                return@repeat
            }
            return current to text
        }
        throw UpdateInstallException("蓝奏云暂时无法访问，请改用 GitHub 直连下载")
    }

    private fun execute(
        uri: URI,
        method: String,
        referer: String?,
        cookie: String?,
        form: String?,
        checkCancelled: () -> Unit,
    ): Reply {
        checkCancelled()
        val connection = try { connectionFactory(uri) }
        catch (error: Exception) { checkCancelled(); throw networkFailure(error) }
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 15_000
            connection.useCaches = false
            connection.requestMethod = method
            connection.setRequestProperty("User-Agent", DESKTOP_USER_AGENT)
            connection.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            connection.setRequestProperty(
                "Accept",
                if (form != null) "application/json, text/javascript, */*; q=0.01"
                else "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            )
            if (referer != null) connection.setRequestProperty("Referer", referer)
            if (cookie != null) connection.setRequestProperty("Cookie", cookie)
            val body = form?.toByteArray(StandardCharsets.UTF_8)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                connection.setRequestProperty("Origin", origin(uri))
                connection.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                connection.setFixedLengthStreamingMode(body.size)
            }
            connection.connect()
            checkCancelled()
            if (body != null) connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            checkCancelled()
            val location = connection.getHeaderField("Location")
            val response = if (status in 200..299) connection.inputStream.use { readLimited(it) } else ByteArray(0)
            return Reply(status, location, response)
        } catch (error: UpdateInstallException) {
            throw error
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            checkCancelled()
            throw networkFailure(error)
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    private fun readLimited(input: java.io.InputStream): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > MAX_PAGE_BYTES) throw UpdateInstallException("蓝奏云页面响应异常，请改用 GitHub 直连下载")
            if (count > 0) output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun downloadStream(
        start: URI,
        destination: File,
        expectedSize: Long,
        referer: String,
        cookies: Map<String, String>,
        onProgress: (Long, Long) -> Unit,
        checkCancelled: () -> Unit,
    ) {
        var current = start
        for (redirects in 0..MAX_REDIRECTS) {
            checkCancelled()
            val connection = try { connectionFactory(current) }
            catch (error: Exception) { checkCancelled(); throw networkFailure(error) }
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8_000
                connection.readTimeout = 15_000
                connection.useCaches = false
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", DESKTOP_USER_AGENT)
                connection.setRequestProperty("Accept", "*/*")
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("Referer", referer)
                current.host?.let { cookies[it] }?.let { connection.setRequestProperty("Cookie", it) }
                val status = connection.responseCode
                checkCancelled()
                if (status in REDIRECT_STATUSES) {
                    if (redirects == MAX_REDIRECTS) throw UpdateInstallException("蓝奏云下载重定向过多，请改用 GitHub 直连下载")
                    val location = connection.getHeaderField("Location")
                        ?: throw UpdateInstallException("蓝奏云下载地址已失效，请改用 GitHub 直连下载")
                    current = resolveHttps(current, location, "蓝奏云下载地址无效，请改用 GitHub 直连下载")
                    continue
                }
                if (status != 200) throw UpdateInstallException("蓝奏云下载失败（HTTP $status），请改用 GitHub 直连下载")
                val declared = connection.contentLengthLong
                if (declared >= 0 && declared != expectedSize) {
                    throw UpdateInstallException("蓝奏云文件大小与发布信息不一致，请重新检查更新")
                }
                var received = 0L
                var lastProgress = 0L
                val stall = UpdateDownloadStallGuard()
                connection.inputStream.use { input ->
                    FileOutputStream(destination).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            checkCancelled()
                            val count = input.read(buffer)
                            if (count < 0) break
                            checkCancelled()
                            received += count
                            stall.received(received)
                            if (count == 0) continue
                            if (received > expectedSize) {
                                throw UpdateInstallException("蓝奏云文件大小与发布信息不一致，请重新检查更新")
                            }
                            output.write(buffer, 0, count)
                            val now = System.nanoTime()
                            if (now - lastProgress > 100_000_000L) {
                                onProgress(received, expectedSize)
                                lastProgress = now
                            }
                        }
                        output.fd.sync()
                    }
                }
                checkCancelled()
                if (received != expectedSize) throw UpdateInstallException("蓝奏云下载不完整，请重试或改用 GitHub 直连下载")
                onProgress(received, expectedSize)
                return
            } catch (error: UpdateInstallException) {
                throw error
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                checkCancelled()
                throw networkFailure(error)
            } finally {
                runCatching { connection.disconnect() }
            }
        }
        throw UpdateInstallException("蓝奏云下载地址暂不可用，请改用 GitHub 直连下载")
    }

    private fun networkFailure(error: Exception): UpdateInstallException = when (error) {
        is UpdateInstallException -> error
        is SocketTimeoutException -> UpdateInstallException("蓝奏云连接超时，请检查网络或改用 GitHub 直连下载")
        is UnknownHostException -> UpdateInstallException("无法连接蓝奏云，请检查网络或改用 GitHub 直连下载")
        is SSLException -> UpdateInstallException("蓝奏云连接验证失败，请检查网络或改用 GitHub 直连下载")
        is InterruptedIOException -> UpdateInstallException("蓝奏云下载已中断，请重试")
        else -> UpdateInstallException("蓝奏云暂时无法访问，请检查网络或改用 GitHub 直连下载")
    }

    private fun origin(uri: URI): String = "${uri.scheme}://${uri.host}" + if (uri.port != -1) ":${uri.port}" else ""

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        const val MAX_REDIRECTS = 5
        const val MAX_CHALLENGES = 4
        const val MAX_PAGE_BYTES = 2 * 1024 * 1024
        private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
