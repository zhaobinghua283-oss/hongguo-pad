package com.hongguo.android

import java.net.URI
import java.util.Locale

/**
 * 更新只走 GitHub 官方发布通道：清单和安装包必须是 github.com 的 release 地址，
 * 仅允许跳转到 GitHub 自己的签名资源域名。不再内置第三方加速镜像或手动线路。
 */
object UpdateSources {
    private val assetHosts = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")

    /** 校验并返回唯一的官方更新地址。 */
    fun canonical(canonicalUrl: String): String = canonicalUri(canonicalUrl).toString()

    fun checkedTransportUri(raw: String): URI {
        val uri = secureUri(raw)
        val host = uri.host.lowercase(Locale.ROOT)
        when {
            host == "github.com" -> canonicalUri(raw)
            host in assetHosts -> Unit // GitHub asset redirects contain an expiring signed query.
            else -> throw IllegalArgumentException("UPDATE_SOURCE_URL_INVALID")
        }
        return uri
    }

    /** Relative redirects are resolved manually because Android's URI.resolve drops path details. */
    fun resolveRedirect(current: URI, location: String): URI {
        val target = try {
            when {
                location.startsWith("//") -> "${current.scheme}:$location"
                location.startsWith('/') -> "${current.scheme}://${current.rawAuthority}$location"
                else -> java.net.URL(current.toURL(), location).toString()
            }
        } catch (_: Exception) { throw IllegalArgumentException("UPDATE_SOURCE_URL_INVALID") }
        return checkedTransportUri(target)
    }

    private fun canonicalUri(raw: String): URI {
        val uri = secureUri(raw)
        require(uri.host.equals("github.com", true) && uri.rawQuery == null) { "UPDATE_SOURCE_URL_INVALID" }
        val path = uri.path.orEmpty()
        require(path.startsWith('/') && path.none { it.isISOControl() || it == '\\' }) { "UPDATE_SOURCE_URL_INVALID" }
        val parts = path.removePrefix("/").split('/')
        require(parts.size == 6 && parts.none { it.isBlank() || it == "." || it == ".." }
            && parts[0].matches(Regex("[A-Za-z0-9][A-Za-z0-9-]{0,38}"))
            && parts[1].matches(Regex("[A-Za-z0-9_.-]{1,100}")) && parts[2] == "releases"
            && ((parts[3] == "latest" && parts[4] == "download") || parts[3] == "download")) {
            "UPDATE_SOURCE_URL_INVALID"
        }
        // Encoded slashes/dots cannot alter the interpretation of the nested GitHub URL.
        require(!uri.rawPath.orEmpty().contains(Regex("%(2f|5c|25)", RegexOption.IGNORE_CASE))) { "UPDATE_SOURCE_URL_INVALID" }
        return uri
    }

    private fun secureUri(raw: String): URI {
        val uri = try { URI(raw) } catch (_: Exception) { throw IllegalArgumentException("UPDATE_SOURCE_URL_INVALID") }
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.rawUserInfo == null
            && uri.rawFragment == null && !uri.isOpaque && (uri.port == -1 || uri.port == 443)) {
            "UPDATE_SOURCE_URL_INVALID"
        }
        return uri
    }
}
