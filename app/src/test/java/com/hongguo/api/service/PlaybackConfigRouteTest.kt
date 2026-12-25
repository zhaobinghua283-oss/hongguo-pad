package com.hongguo.api.service

import com.hongguo.api.playback.PlaybackConfig
import com.hongguo.api.playback.PlaybackConfigStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 配置驱动的线路顺序：modelRoutes 决定先试哪条，singleCurrent.enabled=false 可整体跳过单集直连。 */
class PlaybackConfigRouteTest {
    @After fun cleanup() {
        PlaybackConfigStore.reset()
        AppSource.setCurrentSingleForTest(null)
        AppSource.setSinglePlaybackForTest(null)
        AppSource.setCorePlaybackForTest(null, null)
    }

    @Test fun configuredRouteOrderAndDisabledCurrentSingleAreHonored() {
        val track = Stream.VideoTrack()
        track.url = "https://v1.qznovelvod.com/configured.mp4"
        val order = ArrayList<String>()

        // 1) 线路顺序可配置：SINGLE_TAB 先于 SINGLE_CURRENT。
        val reordered = PlaybackConfig.BUILT_IN_JSON.replace(
            "\"modelRoutes\": [\"SINGLE_CURRENT\", \"SINGLE_TAB\"",
            "\"modelRoutes\": [\"SINGLE_TAB\", \"SINGLE_CURRENT\"",
        )
        PlaybackConfigStore.install(PlaybackConfig.parse(reordered), remote = true)
        // setCorePlaybackForTest 的第一个 reader 就是 SINGLE_TAB。
        AppSource.setCorePlaybackForTest({ _, _, _, _ ->
            order.add("single-tab")
            throw AppSource.EmptyPlaybackResponseException()
        }, null)
        AppSource.setCurrentSingleForTest { _, _, _, _ ->
            order.add("current")
            track
        }
        assertSame(track, AppSource.fetch("1", "auto", "99"))
        assertEquals(listOf("single-tab", "current"), order)

        // 2) SINGLE_CURRENT 关闭后即使列在 modelRoutes 里也会被跳过。
        order.clear()
        val disabled = PlaybackConfig.BUILT_IN_JSON.replace("\"enabled\": true", "\"enabled\": false")
        PlaybackConfigStore.install(PlaybackConfig.parse(disabled), remote = true)
        AppSource.setCorePlaybackForTest({ _, _, _, _ ->
            order.add("single-tab")
            track
        }, null)
        AppSource.setCurrentSingleForTest { _, _, _, _ ->
            order.add("current")
            throw AssertionError("SINGLE_CURRENT 已关闭，不应被调用")
        }
        assertSame(track, AppSource.fetch("1", "auto", "99"))
        assertEquals(listOf("single-tab"), order)
    }
}
