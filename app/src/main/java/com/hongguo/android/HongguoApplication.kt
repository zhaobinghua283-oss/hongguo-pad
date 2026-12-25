package com.hongguo.android

import android.app.Application
import com.hongguo.account.AccountRepository
import com.hongguo.api.util.Config
import java.security.SecureRandom

class HongguoApplication : Application() {
    /** The media and account requesters share lifecycle, never credentials or device identity. */
    val accountRepository: AccountRepository by lazy { AccountRepository(this) }
    /** Upcoming works reserved on this device without logging in. */
    internal val localReservations: LocalReservationStore by lazy { LocalReservationStore(this) }

    override fun onCreate() {
        super.onCreate()
        val preferences = getSharedPreferences("installation", MODE_PRIVATE)
        val deviceId = preferences.getString("device_id", null) ?: run {
            val random = SecureRandom()
            val number = (random.nextLong().ushr(1) % 9_000_000_000_000_000L) + 1_000_000_000_000_000L
            number.toString().also { preferences.edit().putString("device_id", it).apply() }
        }
        val config = assets.open("upstream.json").bufferedReader().use { it.readText() }
        Config.initialize(config, cacheDir.resolve("media").absolutePath, deviceId)
        // 取流配置：先用本地缓存/内置默认，再后台拉取远程 playback.json（失败不影响播放）。
        PlaybackConfigManager.initialize(this)
    }
}
