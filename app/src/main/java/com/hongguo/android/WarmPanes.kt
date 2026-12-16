// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * 宽屏分栏的公共容器。
 *
 * 约定：
 * 1. 宽屏（平板竖屏 / 平板横屏 / 手机横屏 / 折叠屏展开 / 分屏）左右分栏，窄屏保持一整列，
 *    所有分支统一由 [isWideLayout] 判断，不要在页面里各写各的横竖屏条件。
 * 2. 左栏宽度由 [splitPaneLeftWidth] 决定（窗口宽度的 34%，夹在 300~420dp），不是固定一半。
 * 3. 顶部留白由页面自己决定：主界面已经替普通页面让出状态栏，分栏页不要再加一次；
 *    只有本来就画到状态栏下面的页面（目前是详情页）才需要自己算
 *    `val topPad = warmStatusBarTop() + 额外间距`，左右两栏共用这一个值。
 */

/**
 * 宽屏判定：进入左右分栏的条件。
 *
 * 两种情形算宽屏：
 * 1. 窗口宽度 ≥ 840dp —— 平板竖屏（900dp 以上）、平板横屏、折叠屏展开、桌面模式；
 * 2. 处于横屏且宽度 ≥ 600dp —— 手机横屏（约 800×360dp），分栏后单栏不至于窄到放不下一行标题。
 *
 * 800dp 的竖屏平板故意留成单列：那样一行能放下 6 张海报，比切成两个 400dp 的窄栏更好看。
 * 宽度取 [LocalWindowInfo] 的 containerSize，分屏 / 自由窗口 / 应用缩放都会实时反映。
 */
@Composable
internal fun isWideLayout(): Boolean {
    val width = windowWidthDp()
    return width >= WideLayoutMinWidthDp || (isLandscapeOrientation() && width >= 600f)
}

/** 当前窗口可用宽度（dp）。分屏、折叠屏、自由窗口下都比屏幕宽度更准。 */
@Composable
internal fun windowWidthDp(): Float =
    with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp().value }

/** 真正处于横屏时才返回 true，用于"只跟屏幕朝向有关"的排版（状态栏留白、视频取景等）。 */
@Composable
internal fun isLandscapeOrientation(): Boolean =
    LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

/** 840dp 是 Material 3 的 expanded 断点：以上一律左右分栏。 */
internal const val WideLayoutMinWidthDp = 840f

/**
 * 分栏时左栏（入口 / 筛选 / 榜单）的宽度。
 *
 * 按窗口宽度的 34% 取，夹在 300~420dp：手机横屏 800dp → 300dp；平板横屏 1280dp → 420dp。
 * 右栏拿剩下的宽度，所以大屏上内容区永远比入口区宽。
 */
@Composable
internal fun splitPaneLeftWidth(): Dp =
    (windowWidthDp() * 0.34f).coerceIn(300f, 420f).dp

/** 分栏后右侧内容区的宽度（dp），用于算海报列数。 */
@Composable
internal fun splitPaneContentWidth(): Float = windowWidthDp() - splitPaneLeftWidth().value

/**
 * 设置 / 关于这类"一行一行读"的页面在大屏上的可读宽度：最宽 760dp 并水平居中。
 *
 * 平板横屏 1280dp 时，一行文字横跨整屏既难读也难看；760dp 大约是一屏 60~75 个汉字，
 * 手机上（宽度不足 760dp）完全不受影响，行为与改动前一致。
 */
@Composable
internal fun ReadableColumn(
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(modifier.widthIn(max = 760.dp).fillMaxHeight(), verticalArrangement = verticalArrangement, content = content)
    }
}

/**
 * 按可用宽度算海报列数：保证每张海报不小于 [minPosterDp]，同时不超过 [maxColumns]。
 *
 * 手机竖屏 360dp → 3 列；手机横屏 800dp → 6 列；平板竖屏 800dp → 6 列；平板横屏 1280dp → 8 列。
 * 字号放大（fontScale ≥ 1.3）时按更大的最小宽度算，避免标题挤成一条竖线。
 */
internal fun adaptivePosterColumns(widthDp: Float, fontScale: Float = 1f, minPosterDp: Float = 116f, maxColumns: Int = 8): Int {
    val base = if (fontScale >= 1.3f) minPosterDp * 1.4f else minPosterDp
    return (widthDp / base).toInt().coerceIn(2, maxColumns)
}

/** 同上，但用于左右分栏后只有半屏宽的内容区，最少 2 列。 */
internal fun adaptivePosterColumnsNarrow(widthDp: Float, fontScale: Float = 1f): Int =
    adaptivePosterColumns(widthDp, fontScale, minPosterDp = 132f, maxColumns = 6)

/**
 * 顶部留白按状态栏高度的这个比例取。
 * 1f = 完全让开状态栏；0.6f 是正在试的收紧版本，觉得挤就调回 1f。
 */
private const val WarmTopInsetScale = 0.6f

/** 画到状态栏下面的页面（目前只有详情页）用它算顶部留白；普通页面用主界面的固定留白。 */
@Composable
internal fun warmStatusBarTop(): Dp =
    if (isLandscapeOrientation()) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() * WarmTopInsetScale else 0.dp

/**
 * 左列固定可滚动、右列由页面决定是否滚动的两栏布局。
 *
 * 左侧适合放标题、筛选、Tab 这类入口；右侧放主内容（网格或列表），
 * 需要滚动的右列用 `rightScroll = true`，列表自己会滚的就传 false。
 * [dividerColor] 默认是暖白的半透明灰；深色主题传 `Line`，否则分隔线在深色底上会发白。
 */
@Composable
internal fun WarmTwoPane(
    left: @Composable ColumnScope.() -> Unit,
    rightScroll: Boolean = false,
    dividerColor: Color = Muted.copy(alpha = .16f),
    leftWidth: Dp? = null,
    right: @Composable () -> Unit,
) {
    // 左栏宽度默认按窗口宽度算（不是固定一半）：大屏上入口区不该和内容区一样宽。
    val leftPaneWidth = leftWidth ?: splitPaneLeftWidth()
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(leftPaneWidth).fillMaxHeight().verticalScroll(rememberScrollState())) {
            left()
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(dividerColor))
        if (rightScroll) {
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                right()
            }
        } else {
            Box(Modifier.weight(1f).fillMaxHeight()) { right() }
        }
    }
}
