package com.hongguo.android

import android.content.Context
import android.util.Log
import com.hongguo.api.playback.PlaybackConfig
import com.hongguo.api.playback.PlaybackConfigStore
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 关于页展示的取流配置状态。 */
data class PlaybackConfigStatus(
    val configVersion: Int = PlaybackConfig.BUILT_IN_VERSION,
    val name: String = "",
    val remote: Boolean = false,
    val refreshing: Boolean = false,
    /** 最近一次远程检查失败的原因；空表示正常。 */
    val lastError: String = "",
)

/**
 * 取流配置的远程热更新：
 * 1. 启动时先用本地缓存（或内置默认）立即生效，再后台拉取远程 `config/playback.json`；
 * 2. 远程 `configVersion` 不低于当前生效版本（且 `minVersionCode` 允许）时安装并落盘；
 * 3. 取流失败时（[refreshBlockingForRetry]）强制刷新一次，拿到新配置后由调用方重试取流。
 *
 * 配置来源依次为：GitHub Raw 直连 → jsDelivr → gh-proxy.com → ghfast.top。
 * 各线路缓存时间不同，若先到的线路仍是旧版本会继续尝试后面的线路，取版本最高的一份；
 * 全部失败时保留当前配置，不影响播放。
 */
object PlaybackConfigManager {
    private const val TAG = "PlaybackConfig"
    private const val PREFS = "playback_config"
    private const val KEY_JSON = "json"
    private const val KEY_FETCHED_AT = "fetched_at"
    private const val MAX_BYTES = 64 * 1024
    private const val CONNECT_TIMEOUT_MS = 2_500
    private const val READ_TIMEOUT_MS = 2_500
    /** 一次远程检查的总预算：超过后不再尝试后续线路。 */
    private const val FETCH_BUDGET_MS = 8_000L
    /** 取流失败触发的强制刷新，两次之间至少间隔这么久，避免连续失败时反复联网。 */
    private const val RETRY_COOLDOWN_MS = 15_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshing = AtomicBoolean(false)
    private val lock = Any()

    @Volatile private var appContext: Context? = null
    @Volatile private var lastAttemptAt = 0L
    @Volatile private var fetchedAt = 0L
    @Volatile private var checkedAt = 0L
    @Volatile private var lastError = ""

    private val _status = MutableStateFlow(PlaybackConfigStatus(name = PlaybackConfig.BUILT_IN.name))
    val status: StateFlow<PlaybackConfigStatus> = _status.asStateFlow()

    /** 应用启动时调用：先安装本地缓存/内置默认，再后台刷新远程配置。 */
    @JvmStatic
    fun initialize(context: Context) {
        appContext = context.applicationContext
        installCached()
        refreshAsync()
    }

    /** 手动刷新（关于页点击）：不检查冷却，强制联网拉取。 */
    fun refreshAsync() {
        if (appContext == null) return
        if (!refreshing.compareAndSet(false, true)) return
        _status.value = _status.value.copy(refreshing = true)
        scope.launch {
            var changed = false
            try {
                synchronized(lock) { changed = loadRemote() }
            } catch (error: Exception) {
                lastError = error.message ?: "刷新失败"
                Log.w(TAG, "refresh failed: ${error.javaClass.simpleName}: ${error.message}")
            } finally {
                refreshing.set(false)
                publish()
            }
            if (changed) Log.i(TAG, "playback config updated: v${PlaybackConfigStore.current().configVersion}")
        }
    }

    /**
     * 取流失败时调用（阻塞，须在 IO 线程）：若距上次检查已超过冷却时间，立即拉取远程配置。
     * @return 当前生效配置是否因此改变；true 时调用方应重试一次取流。
     */
    @JvmStatic
    fun refreshBlockingForRetry(): Boolean {
        if (appContext == null) return false
        synchronized(lock) {
            val now = System.currentTimeMillis()
            if (now - lastAttemptAt < RETRY_COOLDOWN_MS) return false
            return try {
                loadRemote()
            } catch (error: Exception) {
                lastError = error.message ?: "刷新失败"
                Log.w(TAG, "retry refresh failed: ${error.javaClass.simpleName}: ${error.message}")
                false
            }
        }
    }

    /** 读取本地缓存（有效且版本允许时）或回退内置默认。 */
    private fun installCached() {
        val context = appContext ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_JSON, null)
        val cachedAt = prefs.getLong(KEY_FETCHED_AT, 0L)
        if (!raw.isNullOrBlank()) {
            try {
                val parsed = PlaybackConfig.parse(raw)
                if (parsed.minVersionCode <= BuildConfig.VERSION_CODE) {
                    PlaybackConfigStore.install(parsed, remote = true)
                    fetchedAt = cachedAt
                    lastError = ""
                    publish()
                    Log.i(TAG, "cached config v${parsed.configVersion} installed")
                    return
                }
                Log.w(TAG, "cached config requires versionCode ${parsed.minVersionCode}; ignored")
            } catch (error: Exception) {
                Log.w(TAG, "cached config invalid: ${error.message}")
            }
        }
        PlaybackConfigStore.install(PlaybackConfig.BUILT_IN, remote = false)
        fetchedAt = 0L
        lastError = ""
        publish()
    }

    /**
     * 依次尝试各线路拉取远程配置并安装。返回当前生效配置是否改变。
     * 调用方必须持有 [lock]（或为单次启动调用）。
     */
    private fun loadRemote(): Boolean {
        val context = appContext ?: return false
        val now = System.currentTimeMillis()
        lastAttemptAt = now
        checkedAt = now
        val repository = BuildConfig.UPDATE_REPOSITORY
        if (repository.isBlank()) {
            lastError = "未配置远程仓库"
            return false
        }
        val active = PlaybackConfigStore.current()
        val deadline = now + FETCH_BUDGET_MS
        var failure = ""
        var best: PlaybackConfig? = null
        var bestRaw = ""
        var bestUrl = ""
        for (url in configUrls(repository)) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) { if (best == null) failure = "获取超时"; break }
            try {
                val raw = httpGet(url, remaining)
                val parsed = PlaybackConfig.parse(raw)
                if (parsed.minVersionCode > BuildConfig.VERSION_CODE) {
                    failure = "远程配置需要更新客户端"
                    continue
                }
                if (best == null || parsed.configVersion > best.configVersion) {
                    best = parsed
                    bestRaw = raw
                    bestUrl = url
                }
                // 各线路缓存时间不同：拿到比当前更新的版本即可停止；否则继续问下一条线路。
                if (parsed.configVersion > active.configVersion) break
            } catch (error: Exception) {
                failure = error.message ?: error.javaClass.simpleName
                Log.w(TAG, "config route failed: $url -> ${error.javaClass.simpleName}: ${error.message}")
            }
        }
        val parsed = best
        if (parsed == null) {
            lastError = failure.ifBlank { "获取远程配置失败" }
            return false
        }
        if (parsed.configVersion < active.configVersion) {
            // 远端版本更低：不降级，继续使用当前配置。
            lastError = ""
            return false
        }
        val changed = parsed != active
        PlaybackConfigStore.install(parsed, remote = true)
        fetchedAt = now
        lastError = ""
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_JSON, bestRaw).putLong(KEY_FETCHED_AT, now).apply()
        Log.i(TAG, "remote config v${parsed.configVersion} loaded from $bestUrl (changed=$changed)")
        return changed
    }

    private fun publish() {
        val active = PlaybackConfigStore.current()
        _status.value = PlaybackConfigStatus(
            configVersion = active.configVersion,
            name = active.name,
            remote = PlaybackConfigStore.isRemote(),
            refreshing = refreshing.get(),
            lastError = lastError,
        )
    }

    private fun configUrls(repository: String): List<String> {
        val raw = "https://raw.githubusercontent.com/$repository/main/config/playback.json"
        return listOf(
            raw,
            "https://cdn.jsdelivr.net/gh/$repository@main/config/playback.json",
            "https://gh-proxy.com/$raw",
            "https://ghfast.top/$raw",
        )
    }

    private fun httpGet(url: String, timeoutMs: Long): String {
        val connection = URL(url).openConnection() as HttpsURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = minOf(CONNECT_TIMEOUT_MS.toLong(), timeoutMs).toInt().coerceAtLeast(300)
        connection.readTimeout = minOf(READ_TIMEOUT_MS.toLong(), timeoutMs).toInt().coerceAtLeast(300)
        connection.instanceFollowRedirects = true
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "HongguoPad/${BuildConfig.VERSION_NAME}")
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    if (output.size() > MAX_BYTES) throw IOException("配置过大")
                }
            }
            return String(output.toByteArray(), Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }
}
