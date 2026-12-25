// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.playback

/**
 * 当前生效的取流配置。AppSource 每次取流时读取；Android 层的 PlaybackConfigManager
 * 负责把内置默认、磁盘缓存与远程配置装进来（内置默认在类加载时就绪，不依赖 Android）。
 */
object PlaybackConfigStore {
    @Volatile
    private var active: PlaybackConfig = PlaybackConfig.BUILT_IN

    @Volatile
    private var fromRemote: Boolean = false

    /** 当前生效配置；任何线程可读，读取到的是一份不可变快照。 */
    @JvmStatic
    fun current(): PlaybackConfig = active

    /** 当前配置是否来自远程下发（而非内置默认）。 */
    @JvmStatic
    fun isRemote(): Boolean = fromRemote

    @JvmStatic
    fun install(config: PlaybackConfig, remote: Boolean) {
        active = config
        fromRemote = remote
    }

    /** 测试用：恢复内置默认。 */
    @JvmStatic
    fun reset() {
        active = PlaybackConfig.BUILT_IN
        fromRemote = false
    }
}
