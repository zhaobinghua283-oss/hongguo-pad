# 红果短剧 · 安卓手机/平板版（红果独立版 Pad 版）

非官方、个人自用的安卓客户端构建。基于 [OOIUa/hongguo-android](https://github.com/OOIUa/hongguo-android)（GPL-3.0）改造：

- **手机 / 平板大屏适配**：宽屏分栏、海报列数自适应、设置页可读宽度、平板退出全屏不锁竖屏
- **播放取流修复**：接入便携 V5（portable v04.10.03）签名，适配 2026-12-16 上游取流变更
- **应用内更新**：检查更新指向本仓库 Releases，支持 GitHub 直连与两条加速线路

> 本仓库为个人自用构建，与红果短剧官方无关。安装包与源码按 GPL-3.0 提供，仅供学习交流，请勿商用或倒卖。

## 下载安装

- 最新版：[Releases](https://github.com/zhaobinghua283-oss/hongguo-pad/releases/latest)
- 安装包：`hongguo-pad-<版本>.apk`，Android 8.0（API 26）及以上，手机 / 平板 / 折叠屏通用
- 包名 `com.hongguo.pad`，可与原版 `com.hongguo.android` 共存

首次安装请手动下载 APK。安装 1.0.2 及之后版本，可在应用内「我的 → 关于软件 → 检查更新」升级。

## 应用内更新

应用读取本仓库最新 Release 的 `update.json`：

```json
{
  "schemaVersion": 1,
  "applicationId": "com.hongguo.pad",
  "versionCode": 102,
  "versionName": "1.0.2-pad",
  "apkUrl": "https://github.com/zhaobinghua283-oss/hongguo-pad/releases/download/v1.0.2/hongguo-pad-1.0.2.apk",
  "sha256": "<64位sha256>",
  "sizeBytes": 19134116,
  "minSdk": 26,
  "notes": "更新说明",
  "publishedAt": "2026-12-16T13:45:00Z"
}
```

`apkUrl` 必须是 `https://github.com/zhaobinghua283-oss/hongguo-pad/releases/download/...` 形式。
下载后应用会校验 SHA-256、大小、包名、版本号与签名证书，全部通过才会交给系统安装。

## 源码构建

需要 JDK 17、Android SDK（platform 36、build-tools 36.0.0）。签名密钥 `keystore/hongguo-pad.jks` 不随仓库公开，需自备并放到该路径，或修改 `app/build.gradle.kts` 的 signingConfig。

```bash
./gradlew :app:assembleRelease
```

## 许可证

GPL-3.0-only。上游版权归各作者所有，详见 `LICENSE`、`THIRD_PARTY_NOTICES.md`。
