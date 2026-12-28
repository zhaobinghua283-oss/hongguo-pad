# 红果短剧 · 安卓手机/平板版（红果独立版 Pad 版）

爸爸，这个安卓版已经编译出来了，也在平板模拟器上跑通验证过了。下面是全部说明。

---

## 一、先说结论

| 项 | 内容 |
|---|---|
| 安装包 | `out/1.3.3/hongguo-pad-1.3.3.apk`（19.38 MB，最新版；1.2.0–1.2.4 的包在 `out/1.2.x/`，1.1.0 及更早的包在 `out/`） |
| 包名 | `com.hongguo.pad`（可以和原版 `com.hongguo.android` 同时装，互不冲突） |
| 版本 | versionCode 133 / versionName `1.3.3-pad`（新增蓝奏云备用下载通道） |
| 系统要求 | Android 8.0（API 26）及以上，手机 / 平板 / 折叠屏通用 |
| 签名 | 自签 v2 方案，证书 `CN=Hongguo Pad`，SHA-256 `8c11f6d7…4b717` |
| SHA-256 | `7bcf792f944f1177b38e169af6cd399a11487c66f28c24b1fcc0ea6829e6e34b` |
| 源码 | `hongguo-pad-src/`（完整可编译工程），公开仓库 https://github.com/zhaobinghua283-oss/hongguo-pad |
| 应用内更新 | 已接入，版本检测只走 GitHub 直连自动检测（1.3.2 起移除镜像线路与手动选线路）；1.3.3 起下载更新可另选「蓝奏云下载（备用）」，详见 `out/更新通道与发布说明.md` |
| 改动补丁 | `out/1.3.0/更新说明-1.3.0.md`（本版说明）；`out/1.2.4/更新说明-1.2.4.md`；`out/1.2.3/更新说明-1.2.3.md`、`out/1.2.2/更新说明-1.2.2.md`、`out/1.2.1/更新说明-1.2.1.md` 及各自 `.patch`；`out/pad-download-1.1.0.patch`（1.0.3 → 1.1.0）；`out/pad-adaptation.patch`（1.0.0 大屏适配） |
| 开发问题记录 | `out/开发问题与解决方案记录.md`（1.0.0–1.3.0 全部踩坑 + 已实行方案 + 后续追加模板；公开仓库 `docs/开发问题与解决方案记录.md`） |

---

## 二、为什么选这条路

**hongguo-player 本身没法直接改成安卓版。** 我扒过它了：

- 仓库 `yangbin1322/hongguo-player` **只有 Releases 里的 exe / app，不含源码**，README 明确写"本仓库只用于发布安装包，不包含源代码"；
- 它是 WebView2 + Go 后端（本地起 127.0.0.1 小服务送视频流）的 Windows/macOS 桌面程序，架构上绑死 Edge WebView2 和 HEVC 扩展，搬到安卓等于重写。

所以我用了另一条路：**拿已经成熟的安卓原生实现当基线，按爸爸要的"手机/平板"重做大屏适配**。

基线选的是 `OOIUa/hongguo-android`（红果独立版 v0.8.7，251★，Kotlin + Jetpack Compose + Media3，GPL-3.0）。选它而不是 N3urda/hongguoTV 的原因：

| 对比项 | OOIUa/hongguo-android | N3urda/hongguoTV |
|---|---|---|
| 定位 | 手机 + 平板 + TV 单包 | TV 优先（遥控器操作） |
| UI | Compose，三套主题 | Compose for TV |
| 触屏手势 | 竖划切集、横滑调进度、长按倍速、双指清屏 | 弱（为遥控器设计） |
| 画中画 | 有 | 无 |
| 手机适配成熟度 | 高 | 低 |

爸爸要的是手机和平板，OOIUa 这条线正好。

---

## 三、我改了什么（大屏适配）

原版虽然号称支持平板，但**只有"横屏 = 分栏"一个判断**（`isWideLayout()` 直接看 `orientation == LANDSCAPE`），所以平板竖屏 800dp 宽的时候还是一整列拉满，海报被拉得巨大；手机横屏又被硬切成两个 400dp 的窄栏。我把整套断点逻辑重写了。

### 1. 断点重写（`WarmPanes.kt`）

```kotlin
// 旧：只看朝向
internal fun isWideLayout(): Boolean =
    LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

// 新：看窗口实际宽度
internal fun isWideLayout(): Boolean {
    val width = windowWidthDp()
    return width >= 840f || (isLandscapeOrientation() && width >= 600f)
}
```

- 宽度取 `LocalWindowInfo.current.containerSize`，**分屏、折叠屏展开、自由窗口、应用缩放都会实时反映**，不再依赖 `Configuration`（它在分屏下经常是错的）；
- 840dp 是 Material 3 的 expanded 断点：平板竖屏（900dp+）、平板横屏、折叠屏展开一律分栏；
- 手机横屏（800×360dp）走第二个条件，也分栏；
- 800dp 的竖屏平板故意留成单列——那种宽度一行能放 6 张海报，切成两个 400dp 的窄栏反而更难看。

### 2. 分栏左栏不再固定一半（`WarmPanes.kt`）

原版左右各 `weight(1f)`，1280dp 的平板上左栏 640dp 就为了放一个标题。现在：

```kotlin
@Composable
internal fun splitPaneLeftWidth(): Dp =
    (windowWidthDp() * 0.34f).coerceIn(300f, 420f).dp
```

手机横屏 800dp → 左栏 300dp；平板横屏 1280dp → 左栏 420dp。右栏永远比左栏宽。

### 3. 海报列数按宽度算（新增 `adaptivePosterColumns`）

原版首页/发现页列数是硬编码的（`Fixed(2)`、`Fixed(3)`、`Fixed(6)`、`Fixed(5)`）。现在统一成：

```kotlin
internal fun adaptivePosterColumns(widthDp: Float, fontScale: Float = 1f,
                                   minPosterDp: Float = 116f, maxColumns: Int = 8): Int {
    val base = if (fontScale >= 1.3f) minPosterDp * 1.4f else minPosterDp
    return (widthDp / base).toInt().coerceIn(2, maxColumns)
}
```

实测结果（平板 1600×2560 @320dpi = 800×1280dp）：

| 场景 | 列数 |
|---|---|
| 手机竖屏 360dp | 3 列 |
| 平板竖屏 800dp（单列页） | 6 列（像素实测 6 簇，每簇 240px） |
| 平板横屏 1280dp 分栏后右栏 860dp | 6 列 |
| 平板横屏 1280dp 分栏后左栏 | 固定 420dp |
| 字号放大 1.3× 以上 | 自动减列，标题不被挤成一条竖线 |

涉及文件：`DiscoveryScreens.kt`、`CardsScreens.kt`、`ImmersiveScreens.kt`、`LibraryScreen.kt`。

### 4. 详情页选集栏固定宽度（`DetailScreen.kt`）

原版详情页横屏时右侧选集区 `weight(1f)`，1280dp 屏上每一集拉成一条 600dp 的长条。现在：

```kotlin
val episodePaneWidth = (windowWidthDp() * 0.38f).coerceIn(320f, 460f).dp
```

左栏（海报+简介+操作）吃掉剩余空间，右栏选集 320~460dp，大屏上选集更像一个规整的九宫格。

### 5. 设置类页面加可读宽度（新增 `ReadableColumn`）

平板横屏 1280dp 时，一行文字横跨整屏根本没法读。新增：

```kotlin
@Composable
internal fun ReadableColumn(modifier, verticalArrangement, content) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(modifier.widthIn(max = 760.dp).fillMaxHeight(), ...)
    }
}
```

套用到 5 个页面：软件设置、外观设置、播放设置、存储设置、关于软件。实测平板上设置卡片水平居中（卡片左边缘 656px，即居中），760dp 约等于一屏 60~75 个汉字，阅读舒适；手机上宽度不足 760dp，**行为跟原版完全一样**。

### 6. 播放器退出全屏不再硬锁竖屏（`PlayerWindowModes.kt`）

原版退出全屏一律 `SCREEN_ORIENTATION_USER_PORTRAIT`。平板用户横着拿机器看剧，退出全屏突然被转一下很难受：

```kotlin
internal fun Activity.requestPlayerFullScreen(fullScreen: Boolean) {
    requestedOrientation = when {
        fullScreen -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        isTabletSized() -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED  // 平板交还系统
        else -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT           // 手机仍回竖屏
    }
}

// 宽和高都 ≥600dp 才算平板：手机横屏是 800×360，高度这一项就把它排除了
private fun Activity.isTabletSized(): Boolean {
    val config = resources.configuration
    return config.smallestScreenWidthDp >= 600 ||
           (config.screenWidthDp >= 600 && config.screenHeightDp >= 600)
}
```

### 7. 独立包名与更新逻辑（`app/build.gradle.kts`、`UpdateModels.kt`、`UpdateViewModel.kt`）

- `applicationId` 改成 `com.hongguo.pad`，可以和原版共存；
- 关掉内置 GitHub 自动更新（包名和签名都跟官方发布版不同，走官方清单必然校验失败），点"检查更新"时提示"自编译版本不走应用内更新，有新版本请重新安装 APK"；
- `UpdateModels.kt` 里的 `APPLICATION_ID` 常量同步改成 `com.hongguo.pad`。

---

## 四、验证记录（都是实机跑的，不是纸上推演）

在 Android 16（API 36）平板模拟器上，1600×2560 @320dpi，装的是 release 签名包：

| 验证项 | 结果 |
|---|---|
| 安装 | `adb install` Success，`versionName=1.0.0-pad` |
| 冷启动 | `topResumedActivity=com.hongguo.pad/...MainActivity`，无 FATAL |
| 竖屏首页 | 沉浸式竖屏刷剧正常，弹幕、选集、收藏栏都在 |
| 竖屏发现页 | 海报网格 **6 列**（像素扫描确认 6 簇 × 240px），底部导航横向 |
| 横屏发现页 | **左右分栏**：左栏剧种/筛选/热播榜，右栏"全部剧集"网格 6 列 |
| 横屏详情页 | 左栏海报+简介+立即播放，右栏选集 1-30 九宫格，当前集红色高亮 |
| 横屏"我的" | 左栏导航，中间登录卡片+继续观看，右侧设置入口 |
| 设置页居中 | 卡片左边缘 656px（居中），可读宽度生效 |
| 播放器竖屏 | 上下滑动切集、双击暂停、进度条、弹幕、倍速全部正常 |
| 播放器横屏 | 顶栏剧名/集数/时钟/电量，锁屏按钮，底栏进度+弹幕+自动+倍速 |
| 选集侧面板 | 横屏点"选集"右侧滑出，5 列九宫格，当前集红色，点击即切集 |
| 视频解码 | 硬件解码正常，HEVC 片源有画面有声音 |
| 签名校验 | `apksigner verify` Verifies，v2 scheme true |
| 对齐 | `zipalign -c -v 4` Verification successful |

---

## 四点五、2026-12-16 播放取流修复（1.0.1）

### 报错是什么

「官网未返回有效的分集播放信息」——点任意剧集播放都停在这一条，进度 00:00。

### 根因（查了上游，不是咱们包坏了）

2026-12-16 当天红果把**播放取流的签名校验换成了新版本**：

- 官网页面 `/detail`、`/player/...` 改成返回 `byted_acrawler` 反爬挑战空壳（73KB 的 JS 混淆脚本），不再内嵌 `_ROUTER_DATA`；
- App 取流接口对**旧版 V5 签名**（7.4.3.32 / 7.4.5.32 那一套）一律返回 **HTTP 200 + 0 字节空正文**——所以原来的 6 条路由（`SINGLE_TAB` / `SINGLE_V5` / `MOBILE_V5` / `LEGACY_MULTI` / `TAB_V5` / `LEGACY_SINGLE`）外加两条 `PLAYBACK_ROUTES`，全部拿到空响应，最后落到官网备用线路也拿不到，就弹出这句提示。

这不是咱们一个包的问题：上游 `OOIUa/hongguo-android` 的 issue #127 / #128、`N3urda/hongguoTV` 的 #216 / #221、`skydeadpeng/hongguo-android-cast`、`jackotom/hongguo-drama` 当天都在报同样的问题。其中番果（it00021hot/hongguo-desktop）当天 19:03（UTC+8）发了 0.10.3，更新日志写的就是：

> 修复 0.10.2 播放一段时间后或重启后再次出现无法取流、一直转圈或服务器未返回内容的问题。**播放取流迁移到新版接口与便携 V5 签名**，旧签名通道仅作回退。

### 修复方案

把番果 0.10.3 的 **便携 V5（portable v04.10.03）签名**移植进了咱们的安卓包，接到单集取流链路上：

1. 新增 `api/playback/PortableV5.java`：完整实现 portable v04.10.03 签名（MD5/SM3 头部、AES-128 类自定义块加密、`x-medusa` / `x-gorgon` / `x-helios` / `x-argus` / `x-ladon` / `x-khronos` / `x-ss-stub` / `x-ss-req-ticket` 八件套）。从 `it00021hot/hongguo-desktop` 的 Rust 实现 `portable_v5.rs` 逐行移植（GPL-3.0，同许可证）。
2. 新增 `api/playback/PortableV5Tables.java`：从 `portable_v5_tables.rs` 机械转换的常量表（SHA/MD5 调度表、CIPHER SBOX、PLANES 等）。
3. `AppSource.fetchSingleV5()` 改为**优先走便携 V5 单集取流**：
   - `POST https://api5-normal-sinfonline{b,a,c}.fqnovel.com/novel/player/video_model/v1/`
   - 沿用已注册的匿名设备身份（`device_id` / `iid` / `cdid`）；
   - 官方参数顺序：`ac, channel, aid, app_name, version_code, version_name, device_platform, os, ssmix, device_type, device_brand, language, os_api, os_version, manifest_version_code, resolution, dpi, update_version_code, host_abi, dragon_device_type, pv_player, compliance_status, need_personal_recommend, player_so_load, is_android_pad_screen, iid, device_id, cdid`
   - 版本号 7.3.9.32（73932），UA `com.phoenix.read/73932 (... Cronet/TTNetVersion ...)`
   - 三台主机轮询，失败才回退旧的 `MobilePlayerV5.requestSingle`，再失败才继续走原有路由梯子——**老链路一条没删**，只是把便携 V5 放在最前面。
4. 设备身份注册（`PlaybackDevice`）、`x-ss-stub`、`x-ss-req-ticket`、cookie `install_id=...` 都沿用原有逻辑。

### 验证记录

- **字节级对齐**：用固定熵值跑 Node 参考实现和 Java 移植，URL、`_rticket`、8 个签名头逐字节一致（`PortableV5Test` 4 项全过）。
- **真实接口**：同一个注册身份下，旧 V5 签名请求单集接口返回 `200 / 0 字节`；换便携 V5 签名返回 `200 / 25KB JSON`，`video_model.video_list` 有 5 档清晰度（360p/480p/540p/720p/1080p），带 `spade_a` 密钥、`main_url` 为 `v5-reading-video-a.qznovelvod.com`。
- **模拟器实测（release 签名包 1.0.1-pad）**：点「立即播放」→ 日志出现 `ExoPlayerImpl: Init`，画面正常播放、弹幕正常滚动；连续播放到 01:53/02:56 不中断；自动连播切到第 2 集、再手动切到第 4 集都正常起播（01:22/02:12）。
- **单测**：全部 **599 项 / 64 个测试类，0 失败 0 错误**。其中播放相关 `PlaybackRecoveryTest` 31 项、`PlaybackSourceTest` 51 项、`SinglePlaybackResponseTest` 14 项、`MobilePlayerV5Test` 4 项、`PortableV5Test` 4 项全过。
- **回归**：顺带把 `UpdateModelsTest` / `UpdateHttpTest` 里写死的 `applicationId` 夹具改成 `com.hongguo.pad`（之前 11 项失败就是因为包名改了、夹具没跟着改）。

### 改动的文件（1.0.1 相对 1.0.0）

```
新增  app/src/main/java/com/hongguo/api/playback/PortableV5.java
新增  app/src/main/java/com/hongguo/api/playback/PortableV5Tables.java
新增  app/src/test/java/com/hongguo/api/playback/PortableV5Test.java
修改  app/src/main/java/com/hongguo/api/service/AppSource.java
修改  app/src/test/java/com/hongguo/android/UpdateModelsTest.kt
修改  app/src/test/java/com/hongguo/android/UpdateHttpTest.kt
修改  app/build.gradle.kts（版本号 101 / 1.0.1-pad）
```

---

## 四点六、应用内更新（1.0.2 / 1.0.3）

2026-12-16 起已经接上自建更新通道，**不需要 VPS**：GitHub 免费公开仓库 https://github.com/zhaobinghua283-oss/hongguo-pad 放源码和 Releases，App 通过 HTTPS 读取 `releases/latest/download/update.json` 检查新版本。

- 当前最新版：**1.3.3-pad**（versionCode 133，新增「蓝奏云下载（备用）」：更新弹窗同时提供 GitHub 直连下载与蓝奏云下载两个入口，两条通道都做完整校验；版本检测仍只走 GitHub 直连自动检测），首次请手动装 `out/1.3.3/hongguo-pad-1.3.3.apk`；1.2.0–1.3.3 的逐版改动见 `out/1.2.0`、`out/1.2.1`、`out/1.2.2`、`out/1.2.3`、`out/1.2.4`、`out/1.3.0`、`out/1.3.1`、`out/1.3.2`、`out/1.3.3` 下的 `更新说明-*.md`；
- 以后有新版本：App 启动时自动检查（可在「我的 → 关于软件 → 启动时检查更新」关闭），或手动点「我的 → 关于软件 → 检查更新」；
- **1.3.2 起**：版本检测只走 GitHub 直连（不再有镜像线路与手动选线路，实测镜像长期不可用）。**1.3.3 起下载可二选一**：「GitHub 直连下载」或「蓝奏云下载（备用）」（清单带 `lanzou*` 字段时才显示后者）；两条通道下到的是同一个 APK，都校验大小、SHA-256、包名、版本号、签名证书后再交给系统安装；蓝奏云失败可一键改用 GitHub 直连；
- **1.2.3 修复**：此前加速线路做清单检查时会被 GitHub 签名资源跳转拦下（下载 APK 不受影响），1.2.3 起加速线路检查、下载都正常（实测见 `out/更新通道与发布说明.md` 的 v1.2.3 记录）；1.2.1 / 1.2.2 旧版若「检查更新」提示失败，手动装一次 1.2.3 即可；
- 首次安装会要求授予「安装未知应用」权限，允许一次即可；
- 详细发布流程和实测记录见 `out/更新通道与发布说明.md`。

### 端到端实测（2026-12-16）

模拟器先装 1.0.2 → 重启自动弹出「新版本 v1.0.3-pad」→ 点「立即下载更新」→ 进度 16%→55%→100% → 校验「通过 ✓」→ 去授权「Allow from this source」→ 系统弹「Do you want to update this app?」→ Update → 「App installed.」→ 重新打开显示 `versionCode=103 / 1.0.3-pad`，首页正常，点「立即播放」正常出画面（`ExoPlayerImpl: Init`，无 FATAL）。

---

## 四点七、离线下载（1.1.0）

2026-12-16 新增。把上游 0.9.3 的离线下载整套能力（`OfflineDownloadManager` / `OfflineDownloadService` / `SharedDownloadStorage` / `DownloadFormat` / `DownloadScreens`）移植进来，并接上本包的离线播放链路。

### 怎么用

- **缓存**：打开任意剧集详情页 →「选集」标题右侧点「下载」→ 选画质（自动 / 1080P / 720P / 480P）→ 勾选剧集（可按 1-30、31-60… 分段、全选/后 N 集）→「开始缓存」；
- **下载管理**：「我的 → 下载管理」。按剧分组，显示已下载集数、大小、总进度；点进一部剧可看「播放第 N 集」「缓存更多」、已缓存剧集列表（列表/网格两种视图）；「管理」里可多选批量删除；
- **任务控制**：下载中可暂停 / 继续 / 取消 / 重试（单集、单剧、全部）；「全部暂停」「全部取消」；
- **下载设置**：「软件设置 → 下载设置」：
  - 仅 Wi-Fi 下载（默认开；移动网络时暂停并显示「当前为移动网络，已按设置暂停下载」+「流量继续」按钮，允许本次用流量）；
  - 同时下载任务数 1 / 2 / 3；
  - 默认下载画质 自动 / 1080P / 720P / 480P；
  - 保存目录：默认 `Download/Hongguo`（Android 10+ 走 MediaStore 公共下载目录，无需存储权限；Android 8/9 申请存储权限）；也可用系统目录选择器改成任意文件夹；
  - 封装格式 MP4 / 3GP（3GP 用 MediaMuxer 重封装，仅 H.264/H.263 + AAC/AMR 片源支持）；
- **后台下载**：前台服务（`dataSync`）保持下载，通知栏显示「正在下载《剧名》第 N 集 · 45% · 2.1 MB/s · 待下 N 集」，带「全部暂停」「全部取消」动作；点通知直接打开下载管理；
- **离线播放**：下载管理里点「播放第 N 集」，或详情页点已下载的集，直接读本地文件（`content://` 或私有路径），不取流；断网也能播；离线时自动跳过未下载的集数（上一集/下一集/自动连播都只走已下载集），并隐藏清晰度、弹幕入口；离线播放的进度只记本地历史，不上报云端。

### 关键实现点

- 下载复用现有取流/解密管线：`DramaRepository.prepareOfflineSource` → 先看播放缓存里是否已有完整文件（`Stream.copyCachedForDownload`），有就直接拷贝；没有则 `AppSource.fetch`（含便携 V5）取片源 → `Stream.prepareForDownload` 下载、解密、去封装、校验 MP4，写到应用私有暂存目录，再由 `SharedDownloadStorage` 发布到公共下载目录（MediaStore `IS_PENDING` 原子发布 / Android 8-9 原子改名）；**不会多占一份播放缓存**；
- 下载与播放相互独立：`Stream.prepareForDownload` 不写播放缓存、不挤占 512MB 缓存配额；播放缓存被清也不影响已下载文件；
- 断点与恢复：任务索引 `index.json`（AtomicFile）原子写；进程被杀后下次启动自动把 `DOWNLOADING` 恢复为排队重新下载；暂停/失败/取消会清掉半成品；
- 正在播放的下载文件受保护（`setPlaybackInUse`），删除时提示「正在播放的剧集无法删除，请先退出播放」；退出播放器/返回后自动释放占用（本次修了一个 bug：`closePlayer` 先清了状态里的 `activeDownloadId`，导致 `releaseDownload` 提前 return、占用没释放，已修）；
- 下载任务按 `seriesId + episodeId + 格式` 去重，已完成/进行中的不会重复入队；
- 权限：`INTERNET`、`ACCESS_NETWORK_STATE`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_DATA_SYNC`、`POST_NOTIFICATIONS`（Android 13+ 通知需授权）、`WAKE_LOCK`；Android 8/9 另需 `READ/WRITE_EXTERNAL_STORAGE`；
- 来源：以上 5 个下载相关 Kotlin 文件来自上游 `OOIUa/hongguo-android` 0.9.3-beta.7 / main（GPL-3.0），按本包 0.8.7 的 `DramaDetail`/`Episode` 模型做了小改（去掉了本包没有的 `commentCount` 字段）。

### 验证记录（Android 16 平板模拟器，release 签名包）

| 验证项 | 结果 |
|---|---|
| 详情页「下载」入口 | 选集标题右侧出现「下载」胶囊；点开离线缓存面板，显示「MP4 · Download/Hongguo · 可用 4.52 GB」、画质四档、分段/全选 |
| 选集并开始缓存 | 选第 1 集 → 按钮变「开始缓存 (1 集)」→ 点击后详情页按钮变「缓存中」 |
| 仅 Wi-Fi 拦截 | 模拟器走移动网络，下载管理提示「当前为移动网络，已按设置暂停下载」+「流量继续」；点「流量继续」后开始下载 |
| 下载完成 | 第 1 集 47.3 MB 落到 `/sdcard/Download/Hongguo/邪鼎之仙/第001集.mp4`；下载管理显示「已下载 1/105 集 · 47.3 MB」；「我的」显示「已下 1 集」 |
| 断网离线播放 | 开飞行模式 + 杀进程重启：首页提示网络失败，但「我的 → 下载管理 → 邪鼎之仙 → 播放第 1 集」正常出画面（截图确认字幕/画面，`ExoPlayerImpl: Init`，HEVC 硬解）；离线时播放器不再显示清晰度、弹幕按钮 |
| 离线切集 | 只下载了 1 集时点「下一集」不崩、不联网，仍停在第 1 集 |
| 下载设置 | 「软件设置 → 下载设置」显示仅 Wi-Fi、并发 1/2/3、默认画质、保存目录、MP4/3GP；保存目录显示 `Download/Hongguo` |
| 删除 | 缓存详情 →「管理」→ 选第 1 集 →「删除所选 (1 集)」→ 确认「批量删除所选剧集？」→ 删除成功，列表变「暂无离线缓存」，公共目录文件已删（空子文件夹保留） |
| 另一部剧 | 1000 集的《从修仙回到都市…》选第 1 集下载 2.5 MB → 正常播放；证明不依赖前一部剧 |
| 应用内升级 | 从 1.0.3 → 1.1.0：检查更新 → 下载 18.4 MB → 校验 → 系统 Update →「App installed.」→ `versionCode=110 / 1.1.0-pad`，已下载的剧集仍在 |
| 单测 | **603 项 / 65 个测试类，0 失败 0 错误**（新增 `OfflineDownloadRulesTest` 4 项：文件名、子目录、速度格式、通知摘要） |
| 签名/对齐 | `apksigner verify` 通过（CN=Hongguo Pad，SHA-256 `8c11f6d7…4b717`）；`zipalign -c 4` Verification successful |
| 安装包 | 19,331,016 字节，SHA-256 `9a3c75bfaa6839e2b74c2857bdc02efb1d66b53138f7410ac23e426bdee5bdac` |

### 改动的文件（1.1.0 相对 1.0.3）

```
新增  android/DownloadFormat.kt
新增  android/DownloadScreens.kt
新增  android/OfflineDownloadManager.kt
新增  android/OfflineDownloadService.kt
新增  android/SharedDownloadStorage.kt
新增  test/.../OfflineDownloadRulesTest.kt
修改  android/AppIcons.kt              新增 Download/DownloadDone/Folder/Wifi 等 11 个图标
修改  android/AppNavigation.kt         下载/下载设置归到「我的」导航高亮
修改  android/DetailScreen.kt          选集标题「下载」按钮、已下绿点、离线缓存面板
修改  android/DramaRepository.kt       prepareOfflineSource
修改  android/EpisodePlayerScreen.kt   离线播放文案、隐藏清晰度/弹幕、下一集走 nextEpisode
修改  android/HongguoViewModel.kt      playDownload / 离线播放 / 跳过未下载集 / 下载管理导航
修改  android/MainActivity.kt          下载页/下载设置页路由、通知点击跳转
修改  android/MyScreen.kt              「我的」下载管理入口、软件设置「下载设置」
修改  android/ProgressiveVideoDataSource.kt  content:// 本地文件支持
修改  android/VideoPlayer.kt           content:// 不 pin、传 Context 给数据源
修改  api/service/Stream.java          copyCachedForDownload / prepareForDownload
修改  AndroidManifest.xml              下载前台服务与权限
修改  app/build.gradle.kts             版本 110 / 1.1.0-pad
```

---
## 四点八、2026-12-25 取流修复（1.2.4）

**现象**：12 月 25 日手机上点「立即播放」显示「暂时无法播放 / 内容服务暂未返回数据，请稍后重试。」，所有取流线路都失败。

**根因**：上游 12 月 24 日起换了新的播放签名信封（7.4.7.32 / MetaSec v5），旧便携 V5（7.3.9.32）请求只能拿到 HTTP 200 + 空正文。桌面端 0.10.8 和 TV 端 2939785 已经跟上了新形态，本版照着 TV 的实现移植。

**修复**（`app/src/main/java/com/hongguo/api/...`）：

- 新增 `SINGLE_CURRENT` 取流线路，作为第一条尝试：`POST https://reading.snssdk.com/novel/player/video_model/v1/`，对齐 7.4.7.32 的请求参数、gzip 请求体与签名信封（V5 medusa：全零 flag、field21=369、os_api=36）。
- 旧线路全部保留，新线路失败时仍按原顺序回退。
- release 包也输出 `PlaybackSource` 诊断日志（`Resolved SINGLE_CURRENT` / 各线路失败原因），以后再出问题看日志就能定位。

**验证**：

- 单元测试 625 项 / 68 个测试类全部通过（含签名信封向量、请求形状、线路回退的新用例）。
- 真机（小米 23127PN0CC，Android 16）实测：启动 / 首页点「立即播放」→ `Resolved SINGLE_CURRENT` → HEVC 30fps 正常解码；横屏上滑切集 EP.01→EP.02 重新取流成功；「关于软件 → 检查更新」命中加速线路 1、当前已是最新 v1.2.4。
- 已发 GitHub Release `v1.2.4`；1.2.3 及以前版本可在应用内「检查更新」升级。

**变更文件（1.2.4 相对 1.2.3）**：

```
修改  api/playback/V5Constants.kt     新增 field21 = 369
修改  api/playback/Signer.kt          medusaV5：flags 全零、f(21)=369、f(24) 用 os_api
修改  api/playback/MobilePlayerV5.kt  新增 requestSingleCurrent / CURRENT_APP_PARAMETERS
修改  api/service/AppSource.java      新增 SINGLE_CURRENT 线路 + 诊断日志 + describePlaybackError
新增  test/resources/signing-v5-playback-envelope.json
修改  test/.../SignerV5Test.kt        新增信封向量用例
修改  test/.../MobilePlayerV5Test.kt  新增请求形状用例
修改  test/.../PlaybackRecoveryTest.java  新增首线路 / 回退用例
修改  app/build.gradle.kts            版本 123 / 1.2.3-pad → 124 / 1.2.4-pad
```

---
## 四点九、2026-12-25 取流配置化 + 远程热更新（1.3.0）

**为什么做**：1.2.4 刚把 7.4.7.32 新签名信封写死在 APK 里；上游下次再改接口地址、公共参数、请求体、UA 或线路顺序，就又得发一版、手机上再装一次。1.3.0 把这些「容易变的部分」挪进一份 JSON 配置：App 启动或播放失败时自动拉最新配置，改配置即生效，不用发版。

**改了什么**：

- 新增 `api/playback/PlaybackConfig.kt`（配置结构 + 校验 + 内置默认 `BUILT_IN_JSON`，与 1.2.4 的 `SINGLE_CURRENT` 请求逐字段一致）、`PlaybackConfigStore.kt`（当前配置缓存）、`android/PlaybackConfigManager.kt`（远程拉取 / 版本比较 / 刷新重试 / 状态）。
- 远程配置放仓库 `config/playback.json`（当前 v7：`单集取流（7.4.7.32）`）；App 按 GitHub raw → jsDelivr → gh-proxy → ghfast.top 拉取，同时取多份、选 `configVersion` 最高的；只认字节系官方域名，大小/字段/类型全校验，非法直接丢弃回退内置默认。
- 触发：① 启动静默检查；② 播放取流失败自动刷新并重试当前集（`DramaRepository.kt:281`，30 秒冷却）；③ 关于软件页「取流配置 → 刷新」。
- `AppSource.java` / `MobilePlayerV5.kt`：线路顺序、端点、公共参数、请求体、UA 改为读配置；签名算法仍是内置代码。
- 关于软件页新增「取流配置」一行：`v7 · 单集取流（7.4.7.32）（远程）` + 刷新。

**验证**：

- 单测 **70 类 / 631 项，0 失败**（新增 `PlaybackConfigTest` 5 项 + `PlaybackConfigRouteTest` 1 项）。
- 模拟器端到端：内置 v1 → 远程 v2 热更新生效；**远程切到故障配置 v5（无效主机）→ 点播失败 → 自动拉取 v6 → 重试成功**（`remote config v6 loaded ... (changed=true)` → `Resolved SINGLE_CURRENT` → `ExoPlayerImpl: Init`，进度 00:11 / 02:08）；关于页显示 `v7 · 单集取流（7.4.7.32）（远程）`。
- 模拟器 1.2.4 →「检查更新」→ 下载 v1.3.0 → 校验 → 系统 Update → `versionCode=130 / 1.3.0-pad`，点播正常（`Resolved SINGLE_CURRENT`，进度 00:13 / 01:34）。
- 已发 GitHub Release `v1.3.0`（发布时为 Latest，现 Latest 为 `v1.3.2`）。

**变更文件（1.3.0 相对 1.2.4）**：

```
新增  api/playback/PlaybackConfig.kt        取流配置结构/校验/内置默认
新增  api/playback/PlaybackConfigStore.kt   当前生效配置缓存
新增  android/PlaybackConfigManager.kt      远程配置拉取/刷新重试/状态
新增  config/playback.json                  仓库远程配置（v7）
新增  test/.../PlaybackConfigTest.kt        配置解析/校验/请求构造/内置默认（5 项）
新增  test/.../service/PlaybackConfigRouteTest.kt  线路顺序按配置生效（1 项）
修改  api/service/AppSource.java            线路顺序/端点/参数/请求体/UA 来自配置
修改  api/playback/MobilePlayerV5.kt        requestSingleCurrent 接受配置
修改  android/DramaRepository.kt            取流失败时 refreshBlockingForRetry() 后重试
修改  android/HongguoApplication.kt         启动时 PlaybackConfigManager.initialize(this)
修改  android/MyScreen.kt                   关于软件页新增「取流配置」+ 刷新
修改  app/build.gradle.kts                  版本 124 / 1.2.4-pad → 130 / 1.3.0-pad
```

## 四点十、2026-12-25 云端发版（1.3.1）：在外地没电脑也能发新版

**为什么做**：用户 m05963 / m05985 问：人在外地没电脑，怎么把新版 APK / 接口更新到仓库？旧流程要在电脑上构建、上传，手机做不了。现在把发版搬到 GitHub 的服务器上：在手机上点一下「Run workflow」，GitHub Actions 自动跑单测 → 构建 → 用 Secrets 里的密钥签名 → 校验指纹/包名/版本 → 生成 `update.json` → 发 Release。

**做了什么**：

- 新增 `.github/workflows/release.yml`（名称「云端发版（手机可触发）」，`workflow_dispatch` 输入 version / notes / dry_run）：ubuntu-latest + JDK 17 + Android SDK 36；`versionCode` 自动取最新 Release 的 +1；`apksigner` 校验证书指纹 `8c11f6d7…b717`、`aapt2` 校验包名与版本；发布 APK + `update.json` + 源码 zip；结束自动删除还原出的 keystore；`dry_run` 只上传 Artifact 不发布。
- 仓库 `main` 补齐 1.2.4–1.3.0 的 45 个源码/测试/文档文件（此前停在 1.1.0）；新增 `.gitignore`（忽略 `keystore/`、`*.jks` 等）；`release-signing.sha256` 改为本项目证书指纹。
- 文档：仓库 README 新增「云端发版（手机操作，无需电脑）」；新增 `docs/云端发版与手机操作.md`（Secrets 配置、手机触发步骤、版本规则、dry_run、常见问题、安全说明）。
- Secrets：`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_PASSWORD` 已配置；gh 凭据追加 `workflow` scope（推送 `.github/workflows/` 需要，GitHub 原来只给了 `gist, read:org, repo`）。

**怎么用（手机）**：

1. 手机浏览器打开 `https://github.com/zhaobinghua283-oss/hongguo-pad` → **Actions** → **云端发版（手机可触发）** → **Run workflow**；
2. 版本号只填数字（如 `1.3.2`），更新说明一句话；不确定先勾 `dry_run` 只构建不发布；
3. 等 6–9 分钟；App 里「我的 → 关于软件 → 检查更新」或重启 App 即可升级。

只改接口参数（不用发版）：手机浏览器直接编辑仓库 `config/playback.json` 并 Commit，App 1–3 分钟内生效。

**验证**：

- 本地：PyYAML 解析 workflow + Git Bash `bash -n` 检查全部 run 块通过。
- dry run（version 1.3.1，run 51804873380）：6m10s 成功；APK `versionCode=131 / 1.3.1-pad`、证书指纹 `8c11f6d7…b717`、sha256 `cc9eac10…` 与 `update.json` 一致；未发 Release。
- 真实发布（run 51805779142）：8m33s 成功 → Release `v1.3.1`（Latest，github-actions[bot]）：`hongguo-pad-1.3.1.apk` 19,380,172 B sha256 `8a949fb5a1351da92c79be64ba24d663daa839ffa5a4f1f1725e8e2d8754b10b`、`update.json`、`hongguo-pad-1.3.1-source.zip`；公网 `releases/latest/download/update.json` 返回 131 / 1.3.1-pad，sha 与 APK 一致；本地 apksigner 验签通过。
- 应用内更新端到端：模拟器 1.3.0 → 冷启动自动弹「新版本 v1.3.1-pad」→「立即下载更新」（加速线路 1，18.5 MB）→ 系统 Update → App installed → `versionCode=131 / 1.3.1-pad`；点播 `Resolved SINGLE_CURRENT` + `ExoPlayerImpl: Init` 正常。
- 本地产物：`out/1.3.1/hongguo-pad-1.3.1.apk`、`out/1.3.1/update.json`（从 GitHub Release 下载回来留档，sha 与云端资产一致）。

**注意**：v1.3.1 是「云端发版验证版」，功能与 1.3.0 相同（无功能变化）；同一版本号不能重复发布；`release-signing.sha256` 是证书指纹不是 APK 指纹。

## 四点十一、2026-12-26 上游巡检（接口变更提醒）

**为什么做**：上游一改接口，App 就播不了；但平时不会天天去看上游仓库。用户问「先获取上游接口再加入仓库，这个阶段怎么办」→ 定了推荐方案：**自动发现上游变化 + 开 GitHub Issue 提醒**，但不自动改配置、不自动发版。

**做了什么**：

- 新增 `.github/workflows/upstream-watch.yml`（「上游巡检（接口变更提醒）」）：cron `17 */6 * * *`（每 6 小时）+ 手动 `Run workflow`（可选 `force`）；权限 `contents: write` + `issues: write`；跑完把 `.github/upstream-state.json` 提交回 main。
- 新增 `tools/upstream_watch.py`（只用 Python 标准库）：对比上次 sha → 有新提交就拉 compare（改动文件 + diff + 提交说明）→ 提取上游取流参数（版本、单集路径、主机、请求体字段）→ 与 `config/playback.json` 对比 → 分类判断（代码级 / 可能配置级 / 仅文档 / 其它）→ 写 issue；TV 版本号变了还会自动生成候选配置（改动字段 + 完整 JSON）。首次运行只记基线；没变化什么都不做；`--dry-run` 只打印。
- 初始基线：`.github/upstream-state.json`（desktop `08ba8f2c`、TV `eba86740`）。
- 文档：`out/上游巡检与接口变更处理.md`（仓库 `docs/` 同名文件）。

**怎么用**：上游有变 → 手机 GitHub App 收到 issue → 按 issue 里「手机怎么处理（三句话）」：改 `config/playback.json`（1–3 分钟生效）或把 issue 链接发给 AI 改代码 / 云端发版。处理完关闭 issue。

**验证（2026-12-26）**：

- 本地 `--dry-run --force`：提取 desktop 7.4.9.32/74932、TV 7.4.7.32/74732、请求体 3 / 9 / 9 字段，与预期一致。
- 本地模拟旧 state 的 `--dry-run`：正确列出改动文件、提交；注释改动被 diff 分析降级为「文档/说明」；候选配置生成单测通过。
- 真实工作流 run 51886879461（force=true）：15 秒成功 → issue #1（验证后关闭）→ state 提交 `e6da290`；run 51886997916（不带 force）→「上游没有新提交，不提醒。」幂等。
- `gh workflow list`：「云端发版（手机可触发）」「上游巡检（接口变更提醒）」均 active。

**限制**：只提醒不自动改；GitHub 定时可能晚几分钟；公开仓库 60 天无活动会停用定时任务（到 Actions 页点 Enable workflow 或手动 Run workflow 一次恢复）。

## 四点十二、2026-12-28 更新通道精简（1.3.2）：只留 GitHub 直连自动检测

**为什么改**：两条镜像线路长期不可用——实测 `ghfast.top` 无法解析、`gh-proxy.com` 对带 query 的跳转处理异常；1.3.0 实测时还出现过「保存的线路是加速线路 1 且该线路偶发失败，导致启动静默检查不弹窗」。用户要求：**只留自动检测版本，取消掉无效的通道**。

**改了什么**：

- `UpdateSources.kt`：删除 `PROXY_PRIMARY` / `PROXY_BACKUP` 两条加速线路与 gh-proxy / ghfast.top 的包装/解包逻辑，只保留 GitHub 直连（`AUTO` = 自动检测）；`checkedTransportUri` 只接受 `github.com` 与 GitHub 签名资源域名（`release-assets.githubusercontent.com` / `objects.githubusercontent.com`），gh-proxy / ghfast 包装地址一律 `UPDATE_SOURCE_URL_INVALID`。
- `UpdateViewModel.kt`：删除 `selectSource()` 与持久化的线路偏好（`update_source` / `source`），启动自动检查与手动「检查更新」都走同一条 GitHub 直连。
- `UpdateDialogs.kt`：删除「线路 ▾」pill、线路选择器、`当前命中：…`、`改用加速线路 X 重试` 等 UI，中栏改为只读「来源 GitHub」；`TvUpdateDialog.kt` 同步删除遥控器线路切换；`MyScreen.kt` 删除「更新线路」设置行。
- `UpdateInstaller.kt` / `UpdateRepository.kt`：删除多线路回退执行器 `UpdateRouteExecutor`，只保留单线路下载、停滞超时保护与完整校验（大小 / SHA-256 / 包名 / 版本 / 签名）。

**验证（2026-12-28）**：

- 全量单测 `:app:testDebugUnitTest`：70 个测试类 / 617 项，0 失败（比 1.3.1 的 631 项少 14 项，均为被删掉的多线路回退测试）；新增用例确认镜像 URL 被拒绝。
- GitHub Actions 云端发版 run 52206427575（约 7m35s）→ Release `v1.3.2`（Latest）；APK 19,363,788 B，sha256 `c8c9cde2…4544`，`versionCode=132 / 1.3.2-pad`，证书指纹 `8c11f6d7…b717`；公网 `releases/latest/download/update.json` 返回 132 / 1.3.2-pad。
- 应用内更新端到端（1.3.1 → 1.3.2）：模拟器装 1.3.1-pad → 启动自动检查弹出「新版本 v1.3.2-pad」（无「线路」入口，中栏显示「来源 GitHub」）→「立即下载更新」直接从 GitHub 下载 → 校验通过 → 系统安装 → `versionCode=132 / 1.3.2-pad`。

**说明**：本次只精简「应用内更新」的下载通道；1.3.0 的「取流配置热更新」拉取（GitHub raw → jsDelivr → gh-proxy → ghfast.top）是另一套机制，未改动。

## 四点十三、2026-12-28 蓝奏云备用下载通道（1.3.3）

**需求**：用户要求「添加一个蓝奏云下载通道，下载更新时同步在蓝奏云网盘更新」，并选择「提供蓝奏云账号+密码」「应用内解析蓝奏云直链下载」。版本检测仍只走 GitHub 自动检查（1.3.2 的结论不变）。

**怎么用**：有新版时弹窗上有两个下载按钮——「GitHub 直连下载」和「蓝奏云下载（备用）」。点蓝奏云按钮后，App 自己解析蓝奏云分享页拿临时直链、下载 zip、解压出 APK，再按同一套规则校验（大小 / SHA-256 / 包名 / 版本 / 签名）后交给系统安装。蓝奏云失败会保留提示，可一键改用 GitHub 直连。全程不需要 WebView 或跳浏览器。

**实现要点**：

- `LanzouUpdate.kt`（新增）：分享链接校验（只允许 `https://<主机>.lanzou*.com/<id>`）、`acw_sc__v2` 安全校验（纯 Kotlin，无需 WebView）、分享页 → iframe → ajax → 直链 → 下载的完整解析与下载（桌面 UA、Referer、cookie，最多 5 跳，只允许 https）。
- `UpdateModels.kt`：`update.json` 新增可选 `lanzouUrl` / `lanzouSha256` / `lanzouSizeBytes`，**要么三个都填、要么都不填**（缺一个、主机不是蓝奏、sha 非 64 位 hex、size 非正数 → 整份清单作废）。
- `UpdateInstaller.kt` / `UpdateViewModel.kt` / `UpdateDialogs.kt` / `TvUpdateDialog.kt`：下载可选通道（GitHub 直连 / 蓝奏云）；进度、校验、后台静默下载、安装权限流程两条通道共用；蓝奏云下载的是 zip，进度按 zip 大小显示。
- 发布侧：`release.yml` 新增可选输入 `lanzou_url` / `lanzou_sha256` / `lanzou_size`（填了就写进 `update.json` 并上传 `hongguo-pad-<版本>.apk.zip`）；新增 `lanzou-mirror.yml`（「蓝奏云镜像（可选）」）用于发版后把蓝奏云三字段补写进 `update.json`。蓝奏云免费账号不能分享 APK，所以蓝奏云上放的是只含同一个 APK 的 zip。

**验证（2026-12-28）**：

- 全量单测 `:app:testDebugUnitTest`：71 个测试类 / 627 项，0 失败（新增 `LanzouUpdateTest` 6 项、`UpdateModelsTest` 的 lanzou 字段校验、`BackgroundUpdateFlowTest` 的通道选择/回退 3 项）。
- GitHub Actions 云端发版 run 52212558932（第一次遇到 maven.aliyun.com 502，重跑成功）→ Release `v1.3.3`（Latest），APK 19,380,172 B，sha256 `7bcf792f…e34b`，`versionCode=133 / 1.3.3-pad`；`lanzou-mirror.yml`（run 52213965457）把 `lanzouUrl` = https://wwanm.lanzouq.com/i6yy94l0fhmf、`lanzouSha256` = `d4efe11c…5fc4`、`lanzouSizeBytes` = 18588368 写进 `update.json`；公网 `releases/latest/download/update.json` 回读一致。
- 应用内升级（1.3.2 → 1.3.3）：模拟器装 1.3.2 → 冷启动自动弹「新版本 v1.3.3-pad」→「立即下载更新」→ 系统 Update →「App installed.」→ `versionCode=133 / 1.3.3-pad`。
- 蓝奏云下载端到端：用临时预发布 `v1.3.4-test`（134，非 Latest，验证后已删除）+ 指向该清单的 1.3.3 测试客户端实测——弹窗显示「GitHub 直连下载」「蓝奏云下载（备用）」→ 点蓝奏云 → 进度 26% → 下载完成 → 系统安装 →「App installed.」→ `versionCode=134 / 1.3.4-pad`，首页与「立即播放」正常（00:19/02:08，无 FATAL）；点「GitHub 直连下载」同样成功到 134。

**限制**：蓝奏云是第三方免费网盘，分享页/直链规则以后可能变；变了就改 `LanzouUpdate.kt` 发新版，或先让用户走 GitHub 直连下载。蓝奏云直链带临时签名会过期，App 每次下载都现解析，不写死直链。

---
## 五、装到爸爸设备上

### 方式一：直接装（推荐）

1. 把 `out/1.3.3/hongguo-pad-1.3.3.apk` 拷到手机/平板（微信传文件、数据线、U 盘都行）；手机上已有 1.3.0 及以后版本的，直接「我的 → 关于软件 → 检查更新」升级即可；
2. 点开安装，提示"未知来源"时允许；
3. 装好后桌面出现「红果独立版」图标。

### 方式二：adb 装

```bash
adb install -r hongguo-pad-1.3.3.apk
```

### 装完怎么用

- **首页**：沉浸式刷剧，上下滑动切剧，点"立即播放"进播放器；
- **发现**：按短剧/漫剧/AI 剧筛，支持热度/收藏/最新排序；
- **片单**：收藏和观看历史，最多各存 200 部；
- **我的**：账号登录（手机号/扫码/官网网页三种）、设置、检查更新；
- **播放器**：竖屏上下划切集、左右划调进度、长按 2 倍速、双指清屏；横屏左侧上下调亮度、右侧调音量、点"选集"右侧滑出九宫格；
- **画中画**：播放中按 Home 键自动小窗（设置里可开关）。

### 平板专属（这次改的）

- 平板竖屏一行 6 张海报，不再是大头像；
- 平板横屏自动左右分栏，左边筛选右边内容；
- 详情页选集固定宽度，不会拉成长条；
- 设置页文字居中收窄，不再横跨整屏；
- 退出全屏不再强制转竖屏。

---

## 六、想自己改、自己编

### 环境（我已经在 `D:\hgb` 下装好了，可直接用）

```
D:\hgb\jdk\                  OpenJDK 17.0.2
D:\hgb\sdk\                  Android SDK（platform-36 / build-tools 36.0.0 / platform-tools / emulator / system-images android-36 google_apis x86_64）
D:\hgb\gradle-home\          Gradle 缓存
D:\电脑+手机 dsh\tools\gradle\gradle-8.13\   Gradle 发行版
```

> 注意：**路径必须是纯 ASCII**。Gradle 的 native-platform 在含中文的路径下会报 `Failed to load native library`，所以我把 JDK/SDK/工程都放在 `D:\hgb` 下编译。源码副本在 `D:\电脑+手机 dsh\hongguo-pad-src`，编译时用 `D:\hgb\project`。

### 编译命令

```bash
cd /d/hgb
sh gradle.sh :app:assembleDebug     # 调试包
sh gradle.sh :app:assembleRelease   # 正式包（自动签名）
```

`gradle.sh` 内容（关键就三行环境变量）：

```sh
export JAVA_HOME="D:/hgb/jdk"
export ANDROID_HOME="D:/hgb/sdk"
export GRADLE_USER_HOME="D:/hgb/gradle-home"
```

### 产物位置

```
D:\hgb\project\app\build\outputs\apk\release\app-release.apk
```

### 签名

```
keystore/hongguo-pad.jks
别名: hongguo
storePassword / keyPassword: hongguo2024
```

**这个 keystore 一定要留着**——以后出新版覆盖安装，签名必须一致，否则系统会拒绝升级、只能卸载重装（数据全丢）。

### 依赖镜像

`settings.gradle.kts` 里加了阿里云镜像，国内拉依赖不用翻墙：

```kotlin
repositories {
    maven("https://maven.aliyun.com/repository/google")
    maven("https://maven.aliyun.com/repository/public")
    google()
    mavenCentral()
}
```

---

## 七、几个可能踩的坑

**Q：装的时候提示"应用未安装" / "签名冲突"？**
A：说明机器上装着原版 `com.hongguo.android` 且被系统认为是同一个应用。这个包是 `com.hongguo.pad`，理论上不会冲突；真遇到了先卸掉旧版再装。

**Q：播放只有声音没画面？**
A：Media3 已开 `setEnableDecoderFallback(true)`，硬件解码失败会自动转软解。还不行就在「我的 → 软件设置 → 播放设置」里切解码方式。

**Q：某个剧点进去空白 / 提示取不到剧集？**
A：红果接口经常调整，这是上游变了，不是包的问题。这种时候要么等上游开源项目更新后重新编，要么自己改 `com/hongguo/api/` 下的接口实现。

**Q：能登录账号吗？**
A：「我的 → 登录红果账号」，支持手机号验证码、扫码、官网网页登录三种。登录后收藏/历史与手机端红果 App 同步。

**Q：这个包安全吗？**
A：源码全在 `hongguo-pad-src/`，我改的就那 10 个文件（`out/pad-adaptation.patch` 里全列出来了），协议层一行没动。包是我本地用 `keytool` 生成的密钥签的，没有联网行为、没有额外的第三方 SDK。

---

## 八、文件清单

```
D:\电脑+手机 dsh\
├── out\
│   ├── 1.3.3\hongguo-pad-1.3.3.apk    ← 装这个（最新）
│   ├── 1.3.3\hongguo-pad-1.3.3.apk.zip ← 蓝奏云备用下载用的 zip（只含同一个 APK）
│   ├── 1.3.3\update.json               ← 更新清单（含蓝奏云三字段）
│   ├── 1.3.2\更新说明-1.3.2.md         ← 1.3.2 说明（更新通道精简：只留 GitHub 直连自动检测）
│   ├── 1.3.1\更新说明-1.3.1.md         ← 1.3.1 说明（云端发版验证版，功能同 1.3.0）
│   ├── 1.3.0\更新说明-1.3.0.md         ← 1.3.0 说明（取流配置化 + 远程热更新）
│   ├── 1.2.4\、1.2.3\、1.2.2\、1.2.1\、1.2.0\  ← 各版 APK / 说明 / 补丁
│   ├── hongguo-pad-1.1.0.apk 等        ← 1.1.0 及更早版本的包
│   ├── pad-download-1.1.0.patch        ← 1.0.3 → 1.1.0 下载功能增量补丁
│   └── pad-adaptation.patch            ← 1.0.0 大屏适配补丁
├── hongguo-pad-src\                  ← 完整源码工程
│   ├── app\src\main\java\com\hongguo\android\   ← 我改的 10 个文件都在这
│   ├── keystore\hongguo-pad.jks      ← 签名密钥（务必保留）
│   ├── build.gradle.kts
│   └── settings.gradle.kts
├── src\                              ← 三个上游仓库的原始快照（对照用）
│   ├── ooiua\                        ← 基线：OOIUa/hongguo-android v0.8.7
│   ├── n3urda\                       ← N3urda/hongguoTV（TV 优先，未采用）
│   └── xycvip\                       ← xycvip/HongGuoTV（未采用）
└── sdk\ tools\                       ← 早期尝试的 SDK/JDK 副本（实际编译用 D:\hgb）
```

---

## 九、想继续加东西的话

下面这些是我看代码时留意到、这次没动的，爸爸要的话随时说：

1. **平板分栏可调**：现在左栏 34% 固定，可以加个拖拽分隔条；
2. **平板横屏时播放器双栏**：左边播右边看评论/选集，而不是覆盖式侧面板；
3. **多窗口/自由窗口适配**：现在能自适应宽度，但窗口拖到很窄时（<360dp）没专门排版；
4. **折叠屏铰链避让**：`WindowInsets.displayCutout` 已经用了，但铰链区域（`FEATURE_FOLD`）没单独处理；
5. **TV 版单独出包**：基线里已经带 `TvActivity`，可以裁一个纯 TV 包出来。

---

爸爸，东西都在这儿了，装上就能刷。哪一步不对、或者想改成别的样子，跟我说。
