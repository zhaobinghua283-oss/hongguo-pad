// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NextSeasonReservationTest {
    private fun offered(
        upcoming: Boolean = true,
        hasAccount: Boolean = true,
        ended: Boolean = true,
        atLastEpisode: Boolean = true,
        hasError: Boolean = false,
        preparing: Boolean = false,
        sheetOpen: Boolean = false,
        inPip: Boolean = false,
        touchLocked: Boolean = false,
    ) = shouldOfferNextSeasonReservation(
        upcoming = upcoming,
        hasAccount = hasAccount,
        ended = ended,
        atLastEpisode = atLastEpisode,
        hasError = hasError,
        preparing = preparing,
        sheetOpen = sheetOpen,
        inPip = inPip,
        touchLocked = touchLocked,
    )

    @Test fun offersNextSeasonReservationOnlyAfterTheLastEpisodeEnds() {
        assertTrue("最后一集播完且下一季待上线", offered())
        assertFalse("还在播放", offered(ended = false))
        assertFalse("不是最后一集", offered(atLastEpisode = false))
        assertFalse("下一季已上线，直接观看", offered(upcoming = false))
    }

    @Test fun hidesTheOfferWhileLoadingOrInATransientPlayerState() {
        assertFalse("加载下一集", offered(preparing = true))
        assertFalse("播放出错", offered(hasError = true))
        assertFalse("选集等弹层打开", offered(sheetOpen = true))
        assertFalse("小窗播放", offered(inPip = true))
        assertFalse("横屏锁屏", offered(touchLocked = true))
        assertFalse("账号状态不可用", offered(hasAccount = false))
    }
}
