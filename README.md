# APK_SpeakerBoost

Android 扬声器增强（音量提升 + 均衡器）小工具的可编译源码工程。

## 来源说明

本仓库的 Java 源码与资源**不是原始工程**，而是从 APK 反编译还原出来的：

- 原始文件：`original-app.apk`（包名 `ru.soundamplifier`，版本 0.0.1，versionCode 1）
- 反编译工具：jadx 1.5.1
- 反编译产物只做了工程化整理：删除 jadx 自动生成的 `R.java` / `BuildConfig.java`（改由 Gradle 生成）、去掉 `res/values/public.xml`、补写 `AndroidManifest.xml` 与 Gradle 脚本

因此代码里会有 `/* loaded from: classes.dex */` 之类注释、部分合成分支和变量名丢失，逻辑正确但不等同于原始代码风格。

## 功能

- `SpeakerBoostService`：前台服务，持续把音效挂在当前输出上
- `LoudnessEnhancerBooster`：基于 `LoudnessEnhancer` 的整体响度提升
- `EqualizerBooster`：基于 `Equalizer` 的多段均衡
- `MarketDetector`：判断设备来源，决定走哪条音效链路
- `OnBootReceiver`：开机自启
- `Options` / `NewSettings`：设置界面（俄罗斯语界面文案，仅 `zh-rCN` 有部分中文字符串）
- 支持 Android TV：Manifest 里带 `LEANBACK_LAUNCHER` 和 `banner`

## 目录结构

```
app/src/main/java/soundamplifier/   反编译得到的 Java 源码
app/src/main/res/                   布局、图标、字符串、偏好设置 xml
app/src/main/assets/warning.html    首次启动提示页
original-app.apk                    原始 APK，仅作对照，不参与构建
```

## 构建

需要 JDK 11 与 Android SDK（compileSdk 33）：

```sh
./gradlew assembleDebug
```

当前仓库未带 Gradle Wrapper，第一次构建前先在本地执行 `gradle wrapper`，或用 Android Studio 直接打开工程。

## 已知问题

- 反编译产物，部分资源 ID 依赖 Gradle 重新生成的 `R`，如果后续改资源名会编译不过，需要同步改代码里的引用。
- 签名与原 APK 不同，装不上原版覆盖升级，得先卸载原版。
- `minSdk` 在原始 APK 里是 9，本工程统一提到 21；如果要回到 9，需要处理 `Notification`、`ForegroundService` 这些新 API 的兼容分支。
- 原始 APK 的版权归原作者，本仓库仅作源码留存与二次开发参考。
