# 红果短剧 · 安卓手机/平板版（红果独立版 Pad 版）

非官方、个人自用的安卓客户端构建。基于 [OOIUa/hongguo-android](https://github.com/OOIUa/hongguo-android)（GPL-3.0）改造：

- **手机 / 平板大屏适配**：宽屏分栏、海报列数自适应、设置页可读宽度、平板退出全屏不锁竖屏
- **播放取流修复**：接入便携 V5（portable v04.10.03）签名，适配 2026-12-16 上游取流变更
- **应用内更新**：检查更新指向本仓库 Releases，只走 GitHub 直连（自动检测新版本；1.3.2 起已移除两条镜像线路与手动选线路）；1.3.3 起下载更新时可另选「蓝奏云下载（备用）」
- **离线下载**：选集缓存、下载管理（暂停/继续/删除/批量）、下载设置、后台通知栏进度、断网离线播放

> 本仓库为个人自用构建，与红果短剧官方无关。安装包与源码按 GPL-3.0 提供，仅供学习交流，请勿商用或倒卖。

## 下载安装

- 最新版：[Releases](https://github.com/zhaobinghua283-oss/hongguo-pad/releases/latest)
- 安装包：`hongguo-pad-<版本>.apk`，Android 8.0（API 26）及以上，手机 / 平板 / 折叠屏通用
- 包名 `com.hongguo.pad`，可与原版 `com.hongguo.android` 共存

首次安装请手动下载 APK。安装 1.0.2 及之后版本，可在应用内「我的 → 关于软件 → 检查更新」升级；1.3.2 起版本检测只走 GitHub 直连，启动时自动检测新版本，不再有「线路」选项。1.3.3 起更新弹窗提供两个下载按钮：「GitHub 直连下载」与「蓝奏云下载（备用）」，两条通道下到的包都会做同样的 SHA-256 / 签名校验。

## 离线下载（1.1.0 起）

- 剧集详情页「选集」标题右侧点「下载」→ 选画质、勾选剧集 →「开始缓存」；
- 「我的 → 下载管理」查看进度/速度，支持暂停、继续、取消、重试、按剧或批量删除；
- 「软件设置 → 下载设置」可调：仅 Wi-Fi 下载（默认开，移动网络时暂停，可点「流量继续」）、同时下载 1~3 集、默认画质、保存目录、MP4/3GP 封装；
- 默认保存到公共目录 `Download/Hongguo/<剧名>/第001集.mp4`，可在系统文件管理器里找到；Android 10+ 无需存储权限；
- 下载由前台服务驱动，退到后台/息屏也会继续，通知栏显示进度并可「全部暂停 / 全部取消」；
- 已下载的剧集在下载管理里点「播放第 N 集」即可离线播放，断网也能看；离线时自动跳过未下载的集数，并隐藏清晰度、弹幕入口。

## 应用内更新

应用读取本仓库最新 Release 的 `update.json`：

```json
{
  "schemaVersion": 1,
  "applicationId": "com.hongguo.pad",
  "versionCode": 110,
  "versionName": "1.1.0-pad",
  "apkUrl": "https://github.com/zhaobinghua283-oss/hongguo-pad/releases/download/v1.1.0/hongguo-pad-1.1.0.apk",
  "sha256": "<64位sha256>",
  "sizeBytes": 19331016,
  "minSdk": 26,
  "notes": "更新说明",
  "publishedAt": "2026-12-16T14:46:00Z",
  "lanzouUrl": "https://wwanm.lanzouq.com/iyk4R4l0eb0b",
  "lanzouSha256": "<蓝奏云 zip 的64位sha256>",
  "lanzouSizeBytes": 18594581
}
```

`apkUrl` 必须是 `https://github.com/zhaobinghua283-oss/hongguo-pad/releases/download/...` 形式。
下载后应用会校验 SHA-256、大小、包名、版本号与签名证书，全部通过才会交给系统安装。

`lanzouUrl` / `lanzouSha256` / `lanzouSizeBytes` 是 1.3.3 起的可选备用下载通道（三个字段要么都填、要么都不填）。蓝奏云免费账号不能分享 APK，所以蓝奏云上放的是只含同一个 APK 的 zip（`hongguo-pad-<版本>.apk.zip`）；App 下载 zip 后先校验 zip 的 SHA-256 与大小，解压出 APK 再按 GitHub 包同样的规则校验 APK 的 SHA-256 / 大小 / 包名 / 版本 / 签名。任何一步失败都会提示并允许一键改用 GitHub 直连。不填这三个字段时，更新弹窗只显示 GitHub 直连下载。

更新通道（1.3.2 起）：只保留 GitHub 直连——`update.json` 与 APK 都直接从 `github.com` / GitHub 的签名资源跳转（`release-assets.githubusercontent.com` 等）下载。此前用于「线路切换」的 gh-proxy.com、ghfast.top 镜像已删除，因为实测长期不可用（ghfast.top 无法解析、gh-proxy 对带 query 的跳转处理异常）；遇到 GitHub 直连失败时，App 会提示稍后重试，不再自动回退镜像。

蓝奏云（1.3.3 起）：`update.json` 里的 `lanzouUrl` 指向一个蓝奏云分享页，App 会解析分享页拿到临时下载地址（需要时自动解 `acw_sc__v2` 安全校验），再下载 zip。它只是下载通道的备用选项，不参与版本检测；版本检测始终只看 GitHub 上的 `update.json`。

## 源码构建

需要 JDK 17、Android SDK（platform 36、build-tools 36.0.0）。签名密钥 `keystore/hongguo-pad.jks` 不随仓库公开，需自备并放到该路径，或修改 `app/build.gradle.kts` 的 signingConfig。

```bash
./gradlew :app:assembleRelease
```

## 云端发版（手机操作，无需电脑）

在外地没有电脑时，用手机就能发新版：

1. 手机浏览器登录 github.com → 本仓库 → **Actions** → **云端发版（手机可触发）** → **Run workflow**（GitHub App 可查看运行结果；若界面没有 Run workflow 按钮就用手机浏览器）；
2. 填版本号（只填数字，如 `1.3.1`，自动生成 `1.3.1-pad` / tag `v1.3.1` / `hongguo-pad-1.3.1.apk`）和一句话更新说明，点 **Run workflow**；
3. 等 3–5 分钟，Actions 会：跑单测 → 构建 Release APK → 用仓库 Secrets 里的签名密钥签名 → 校验包名/版本/证书指纹 → 生成 `update.json` → 创建 GitHub Release（APK + update.json + 源码包 + `hongguo-pad-<版本>.apk.zip` 蓝奏云备用包）；
4. 手机上的 App 打开「我的 → 关于软件 → 检查更新」（或重启 App 自动检查）即可下载安装。

- 只验证不发布：勾选 **dry_run**，构建产物只作为 Actions Artifact 保留 3 天，不会产生新版。
- 蓝奏云镜像（可选）：云端发版默认只出 GitHub 直连。要把新版同步到蓝奏云：把 Release 里的 `hongguo-pad-<版本>.apk.zip` 上传到蓝奏云 → 复制分享链接 → 在 Actions 里运行 **蓝奏云镜像（可选）**，填入版本号、分享链接、zip 的 SHA-256 与字节数；工作流会核对 zip 与 Release 资产一致后，把三个 `lanzou*` 字段写进 `update.json`。详见 [更新通道与发布说明](docs/更新通道与发布说明.md)。
- 首次使用需由仓库管理员在 **Settings → Secrets and variables → Actions** 配置：`KEYSTORE_BASE64`（`keystore/hongguo-pad.jks` 的 base64）、`KEYSTORE_PASSWORD`、`KEY_PASSWORD`。密钥只保存在 GitHub Secrets，工作流结束后会删除还原出的密钥文件。
- 详细步骤、排错与安全说明见 [云端发版与手机操作](docs/云端发版与手机操作.md)。

## 上游巡检（接口变更提醒）

上游（[it00021hot/hongguo-desktop](https://github.com/it00021hot/hongguo-desktop)、[tsukiyo-zero/hongguoTV](https://github.com/tsukiyo-zero/hongguoTV)）一改取流接口，App 就可能播不了。仓库里的 GitHub Actions 工作流「上游巡检（接口变更提醒）」每 6 小时自动检查这两个仓库有没有新提交 / 新 Release：

- 有新变化 → 自动开一个 GitHub Issue（手机 GitHub App 会推送），里面列出改动文件、提交说明、自动提取的上游取流参数与 `config/playback.json` 的对比、判断（代码级 / 可能只是版本参数 / 仅文档）以及处理建议；
- 只提醒，**不自动改配置、不自动发版**；上游 hongguoTV 版本号变了会附「候选配置」，复制进 `config/playback.json` 即可；
- 手机手动触发：**Actions** → **上游巡检（接口变更提醒）** → **Run workflow**（勾 `force` 可立刻生成一份状态报告）；
- 详细说明见 [上游巡检与接口变更处理](docs/上游巡检与接口变更处理.md)。

## 开发文档

- [开发问题与解决方案记录](docs/开发问题与解决方案记录.md)：1.0.0–1.3.0 开发过程中遇到的问题、根因、已实行的解决方案与验证记录（持续追加）
- [云端发版与手机操作](docs/云端发版与手机操作.md)：不用电脑，在手机上通过 GitHub Actions 发新版
- [上游巡检与接口变更处理](docs/上游巡检与接口变更处理.md)：每 6 小时检查上游取流接口变化，有变化开 GitHub Issue 提醒
- [账号/收藏接入说明](docs/ACCOUNT_INTEGRATION.md)
- [横屏手势说明](docs/LANDSCAPE.md)

## 许可证

GPL-3.0-only。上游版权归各作者所有，详见 `LICENSE`、`THIRD_PARTY_NOTICES.md`。
