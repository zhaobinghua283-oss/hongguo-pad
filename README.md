# 红果短剧 · 安卓手机/平板版（红果独立版 Pad 版）

非官方、个人自用的安卓客户端构建。基于 [OOIUa/hongguo-android](https://github.com/OOIUa/hongguo-android)（GPL-3.0）改造：

- **手机 / 平板大屏适配**：宽屏分栏、海报列数自适应、设置页可读宽度、平板退出全屏不锁竖屏
- **播放取流修复**：接入便携 V5（portable v04.10.03）签名，适配 2026-12-16 上游取流变更
- **应用内更新**：检查更新指向本仓库 Releases，支持 GitHub 直连与两条加速线路
- **离线下载**：选集缓存、下载管理（暂停/继续/删除/批量）、下载设置、后台通知栏进度、断网离线播放

> 本仓库为个人自用构建，与红果短剧官方无关。安装包与源码按 GPL-3.0 提供，仅供学习交流，请勿商用或倒卖。

## 下载安装

- 最新版：[Releases](https://github.com/zhaobinghua283-oss/hongguo-pad/releases/latest)
- 安装包：`hongguo-pad-<版本>.apk`，Android 8.0（API 26）及以上，手机 / 平板 / 折叠屏通用
- 包名 `com.hongguo.pad`，可与原版 `com.hongguo.android` 共存

首次安装请手动下载 APK。安装 1.0.2 及之后版本，可在应用内「我的 → 关于软件 → 检查更新」升级。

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
  "publishedAt": "2026-12-16T14:46:00Z"
}
```

`apkUrl` 必须是 `https://github.com/zhaobinghua283-oss/hongguo-pad/releases/download/...` 形式。
下载后应用会校验 SHA-256、大小、包名、版本号与签名证书，全部通过才会交给系统安装。

## 源码构建

需要 JDK 17、Android SDK（platform 36、build-tools 36.0.0）。签名密钥 `keystore/hongguo-pad.jks` 不随仓库公开，需自备并放到该路径，或修改 `app/build.gradle.kts` 的 signingConfig。

```bash
./gradlew :app:assembleRelease
```

## 开发文档

- [开发问题与解决方案记录](docs/开发问题与解决方案记录.md)：1.0.0–1.2.3 开发过程中遇到的问题、根因、已实行的解决方案与验证记录（持续追加）
- [账号/收藏接入说明](docs/ACCOUNT_INTEGRATION.md)
- [横屏手势说明](docs/LANDSCAPE.md)

## 许可证

GPL-3.0-only。上游版权归各作者所有，详见 `LICENSE`、`THIRD_PARTY_NOTICES.md`。
