// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.playback

import com.hongguo.api.util.Json
import java.net.URI
import java.util.Locale

/**
 * 取流配置：把「单集取流」的接口地址、公共参数、请求体模板、UA 与模型线路顺序变成数据，
 * 而不是写死在代码里。内置默认（[BUILT_IN_JSON]）与 1.2.4 的发包内容逐字节一致；
 * 远程 `config/playback.json` 的 `configVersion` 不低于当前生效版本时覆盖内置默认。
 *
 * 签名算法（x-medusa 信封）仍在代码里：签名方式变了仍需发版；
 * 接口地址 / 公共参数 / 请求体 / UA / 线路顺序变了，只需改远程配置。
 */
data class PlaybackConfig(
    val schemaVersion: Int,
    val configVersion: Int,
    val name: String = "",
    val publishedAt: String = "",
    val notes: String = "",
    /** 低于该 versionCode 的客户端应忽略本配置（例如新配置依赖新版签名实现）。 */
    val minVersionCode: Int = 0,
    val singleCurrent: SingleCurrent,
    /** 模型线路顺序；空表示使用代码内置的全部线路顺序。 */
    val modelRoutes: List<String> = emptyList(),
) {
    data class SingleCurrent(
        val enabled: Boolean,
        val endpoints: List<String>,
        val appParameters: LinkedHashMap<String, String>,
        /** 有序的请求体模板；字符串值恰好等于 `$vid` 的字段会替换为当前分集编号。 */
        val body: LinkedHashMap<String, Any?>,
        val gzip: Boolean,
        val userAgent: String,
    ) {
        /** 渲染后的请求体明文（未压缩）。 */
        fun bodyText(videoId: String): String = Json.stringify(renderTemplate(body, videoId))
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val MAX_JSON_BYTES = 32 * 1024
        const val MAX_ENDPOINTS = 4
        const val MAX_PARAMETERS = 64
        const val MAX_BODY_FIELDS = 64
        const val MAX_BODY_BYTES = 8 * 1024
        const val VIDEO_PLACEHOLDER = "\$vid"

        /** 允许的接口域名后缀：只向字节系官方域名发送带签名的请求。 */
        val ALLOWED_HOST_SUFFIXES = listOf(
            "fqnovel.com", "snssdk.com", "douyin.com", "bytedance.com", "pstatp.com", "byteimg.com",
        )

        /** 与 AppSource.ModelRoute 的名称一致。 */
        val ROUTE_NAMES = listOf(
            "SINGLE_CURRENT", "SINGLE_TAB", "SINGLE_V5", "MOBILE_V5", "LEGACY_MULTI", "TAB_V5", "LEGACY_SINGLE",
        )

        /** x-medusa 签名读取的查询参数，缺一不可。 */
        private val REQUIRED_PARAMETERS = listOf("version_name", "device_type", "os_version", "channel")

        /**
         * 内置默认配置：与 1.2.4（2026-12-24 对齐 7.4.7.32）的硬编码请求完全一致。
         * 修改内置默认时必须同步提升 [BUILT_IN_VERSION] 并更新仓库里的 config/playback.json。
         */
        const val BUILT_IN_VERSION = 1

        val BUILT_IN_JSON = """
            {
              "schemaVersion": 1,
              "configVersion": 1,
              "name": "单集取流（7.4.7.32）",
              "publishedAt": "2026-12-25T22:00:00+08:00",
              "notes": "7.4.7.32 单集接口 + 新签名信封；与内置默认一致。",
              "minVersionCode": 0,
              "singleCurrent": {
                "enabled": true,
                "endpoints": ["https://reading.snssdk.com/novel/player/video_model/v1/"],
                "appParameters": {
                  "aid": "8662",
                  "app_name": "novelread",
                  "version_code": "74732",
                  "version_name": "7.4.7.32",
                  "update_version_code": "74732",
                  "manifest_version_code": "74732",
                  "os": "android",
                  "ssmix": "a",
                  "channel": "update_64",
                  "device_platform": "android",
                  "device_type": "25053RT47C",
                  "device_brand": "Redmi",
                  "os_version": "16",
                  "os_api": "36",
                  "ac": "wifi",
                  "language": "zh",
                  "host_abi": "arm64-v8a"
                },
                "body": {
                  "video_id": "${'$'}vid",
                  "video_id_type": 0,
                  "device_level": 4,
                  "need_all_video_definition": true,
                  "need_mp4_align": false,
                  "use_os_player": false,
                  "video_platform": 1024,
                  "source": 4,
                  "from_video_id": ""
                },
                "gzip": true,
                "userAgent": "okhttp/4.12.0"
              },
              "modelRoutes": ["SINGLE_CURRENT", "SINGLE_TAB", "SINGLE_V5", "MOBILE_V5", "LEGACY_MULTI", "TAB_V5", "LEGACY_SINGLE"]
            }
        """.trimIndent()

        /** 内置默认配置；首次访问时解析。 */
        val BUILT_IN: PlaybackConfig by lazy { parse(BUILT_IN_JSON) }

        /**
         * 解析并校验远程/内置配置。任何不合法内容都抛 [IllegalArgumentException]，调用方应保留当前配置。
         */
        fun parse(raw: String): PlaybackConfig {
            val bytes = raw.toByteArray(Charsets.UTF_8)
            if (bytes.isEmpty() || bytes.size > MAX_JSON_BYTES) throw IllegalArgumentException("配置大小超出限制")
            val root = try {
                Json.parseObject(raw)
            } catch (error: Json.JsonException) {
                throw IllegalArgumentException("配置不是有效的 JSON", error)
            }
            val schema = Json.optInt(root["schemaVersion"], -1)
            if (schema != SCHEMA_VERSION) throw IllegalArgumentException("不支持的配置结构版本：$schema")
            val configVersion = Json.optInt(root["configVersion"], 0)
            if (configVersion < 1 || configVersion > 1_000_000) throw IllegalArgumentException("configVersion 无效：$configVersion")
            val singleRaw = Json.optObj(root["singleCurrent"]) ?: throw IllegalArgumentException("缺少 singleCurrent")
            return PlaybackConfig(
                schemaVersion = schema,
                configVersion = configVersion,
                name = cleanText(Json.optStr(root["name"]), 60),
                publishedAt = cleanText(Json.optStr(root["publishedAt"]), 40),
                notes = cleanText(Json.optStr(root["notes"]), 300),
                minVersionCode = Json.optInt(root["minVersionCode"], 0).coerceAtLeast(0),
                singleCurrent = parseSingle(singleRaw),
                modelRoutes = parseRoutes(root["modelRoutes"]),
            )
        }

        private fun parseSingle(raw: Map<String, Any?>): SingleCurrent {
            val enabled = Json.optBool(raw["enabled"], true)
            val endpointsRaw = Json.optArr(raw["endpoints"]) ?: throw IllegalArgumentException("singleCurrent.endpoints 缺失")
            if (endpointsRaw.isEmpty() || endpointsRaw.size > MAX_ENDPOINTS) throw IllegalArgumentException("singleCurrent.endpoints 数量无效")
            val endpoints = endpointsRaw.map { validateEndpoint(it) }
            val paramsRaw = Json.optObj(raw["appParameters"]) ?: throw IllegalArgumentException("singleCurrent.appParameters 缺失")
            if (paramsRaw.isEmpty() || paramsRaw.size > MAX_PARAMETERS) throw IllegalArgumentException("singleCurrent.appParameters 数量无效")
            val params = LinkedHashMap<String, String>()
            for ((key, value) in paramsRaw) {
                if (!key.matches(Regex("[A-Za-z0-9_]{1,40}"))) throw IllegalArgumentException("appParameters 键无效：$key")
                val text = scalarText(value) ?: throw IllegalArgumentException("appParameters.$key 必须是字符串或数字")
                if (text.isEmpty() || text.length > 256 || text.any { it == '\r' || it == '\n' })
                    throw IllegalArgumentException("appParameters.$key 值无效")
                params[key] = text
            }
            for (required in REQUIRED_PARAMETERS) {
                if (params[required].isNullOrEmpty()) throw IllegalArgumentException("appParameters 缺少 $required")
            }
            val bodyMap = Json.optObj(raw["body"]) ?: throw IllegalArgumentException("singleCurrent.body 缺失")
            if (bodyMap.isEmpty() || bodyMap.size > MAX_BODY_FIELDS) throw IllegalArgumentException("singleCurrent.body 字段数无效")
            if (!containsPlaceholder(bodyMap)) throw IllegalArgumentException("singleCurrent.body 缺少 $VIDEO_PLACEHOLDER 占位符")
            val rendered = Json.stringify(renderTemplate(bodyMap, "1234567890"))
            if (rendered.toByteArray(Charsets.UTF_8).size > MAX_BODY_BYTES) throw IllegalArgumentException("singleCurrent.body 过大")
            Json.parseObject(rendered)
            val bodyRaw = LinkedHashMap<String, Any?>(bodyMap)
            val gzip = Json.optBool(raw["gzip"], true)
            val userAgent = cleanText(Json.optStr(raw["userAgent"], "okhttp/4.12.0"), 200).ifEmpty { "okhttp/4.12.0" }
            if (userAgent.any { it == '\r' || it == '\n' }) throw IllegalArgumentException("singleCurrent.userAgent 无效")
            return SingleCurrent(enabled, endpoints, params, bodyRaw, gzip, userAgent)
        }

        private fun parseRoutes(value: Any?): List<String> {
            val raw = Json.optArr(value) ?: return emptyList()
            val known = raw.mapNotNull { item -> (item as? String)?.trim() }.filter { it in ROUTE_NAMES }.distinct()
            if (raw.isNotEmpty() && known.isEmpty()) throw IllegalArgumentException("modelRoutes 无有效线路")
            return known
        }

        private fun validateEndpoint(value: Any?): String {
            val text = (value as? String)?.trim().orEmpty()
            if (text.isEmpty() || text.length > 512) throw IllegalArgumentException("接口地址无效")
            if (text.any { it.isWhitespace() }) throw IllegalArgumentException("接口地址无效")
            val uri = try {
                URI(text)
            } catch (error: Exception) {
                throw IllegalArgumentException("接口地址无效")
            }
            if (!"https".equals(uri.scheme, ignoreCase = true)) throw IllegalArgumentException("接口地址必须为 https")
            if (uri.userInfo != null || uri.fragment != null) throw IllegalArgumentException("接口地址无效")
            if (uri.port != -1 && uri.port != 443) throw IllegalArgumentException("接口地址端口无效")
            val host = uri.host?.lowercase(Locale.ROOT) ?: throw IllegalArgumentException("接口地址无效")
            if (ALLOWED_HOST_SUFFIXES.none { host == it || host.endsWith(".$it") })
                throw IllegalArgumentException("接口域名不在允许范围：$host")
            return text
        }

        private fun scalarText(value: Any?): String? = when (value) {
            is String -> value
            is Boolean -> value.toString()
            is Number -> Json.optStr(value)
            else -> null
        }

        private fun cleanText(value: String, max: Int): String =
            value.replace(Regex("[\\p{Cntrl}]"), " ").trim().take(max)

        private fun containsPlaceholder(value: Any?): Boolean = when (value) {
            is String -> value == VIDEO_PLACEHOLDER
            is Map<*, *> -> value.values.any { containsPlaceholder(it) }
            is List<*> -> value.any { containsPlaceholder(it) }
            else -> false
        }
    }
}

/** 深拷贝模板并把恰好等于 `$vid` 的字符串替换为分集编号；保持键顺序。 */
private fun renderTemplate(value: Any?, videoId: String): Any? = when (value) {
    is Map<*, *> -> LinkedHashMap<String, Any?>().also { out ->
        for ((key, item) in value) out[key.toString()] = renderTemplate(item, videoId)
    }
    is List<*> -> value.map { renderTemplate(it, videoId) }
    is String -> if (value == PlaybackConfig.VIDEO_PLACEHOLDER) videoId else value
    else -> value
}
