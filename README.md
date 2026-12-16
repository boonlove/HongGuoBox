# 红果工具箱（HongGuoBox）

基于 [libxposed](https://github.com/libxposed/api) API 的 Xposed 模块。

<div align="center">

[![Android CI status](https://github.com/boonlove/HongGuoBox/actions/workflows/android.yml/badge.svg)](https://github.com/boonlove/HongGuoBox/actions)
[![Downloads](https://img.shields.io/github/downloads/boonlove/HongGuoBox/total.svg)](https://github.com/boonlove/HongGuoBox/releases)
[![Latest Release Downloads](https://img.shields.io/github/downloads/boonlove/HongGuoBox/latest/total.svg)](https://github.com/boonlove/HongGuoBox/releases/latest)

</div>

## 功能

支持的软件：红果免费短剧（`com.phoenix.read`）、红果短剧Play版（`com.phoenix.read.oversea.gp`）

| 功能                   | 生效包名                                             |
| -------------------- | ------------------------------------------------ |
| 点击书名复制到剪贴板               | `com.phoenix.read.oversea.gp`                    |
| 点按剧名复制到剪贴板               | `com.phoenix.read.oversea.gp`                    |
| 播放器强制最高可用清晰度            | `com.phoenix.read.oversea.gp`                    |
| 屏蔽「我的」页面「游戏」入口        | `com.phoenix.read.oversea.gp`                    |
| 「我的」页首次打开默认选中「收藏」    | `com.phoenix.read.oversea.gp`                    |
| 横屏播放时随设备方向自由左右翻转     | `com.phoenix.read`、`com.phoenix.read.oversea.gp` |

## 支持范围

- 最低 Android：8.0（API 26）
- 模块声明：`staticScope=true`、`autoHotReload=true`
- libxposed API：101或102
- 作用域：`com.phoenix.read`、`com.phoenix.read.oversea.gp`

## 构建

环境要求：JDK 21、Android SDK 37。

```bash
./gradlew :app:assembleDebug     # 调试包
./gradlew :app:assembleRelease   # 发布包（开启混淆与资源压缩）
```

签名读取仓库根目录的 `keystore.properties`：

```properties
storeFile=xxx.jks
storePassword=***
keyAlias=***
keyPassword=***
```

版本号由 Git 自动生成，见 [build.gradle.kts](build.gradle.kts)：

- `versionCode`：git commit 数
- `versionName`：来自`git tag`
- 产物名：`HongGuoBox-v{versionName}-{versionCode}-release.apk`

## 安装与调试

1. 在 LSPosed 中启用模块，作用域勾选红果免费短剧 / 红果短剧（国际版）；
2. 强制停止并重启目标 App；
3. 查看日志定位问题，模块日志tag: tag/subtag，即`HongguoBox/<Hook 名>`；release 构建只输出 INFO、WARN、ERROR 级别日志：

```bash
adb logcat -v threadtime | grep -E '^[0-9-]+ [0-9:.]+ +[0-9]+ +[0-9]+ [VDIWEF] HongguoBox/'
```

## 鸣谢

- [dunxuan/io.github.dunxuan.hongguoorientationfix](https://github.com/dunxuan/io.github.dunxuan.hongguoorientationfix)

## 免责声明

本项目仅用于个人学习与技术研究，请勿用于商业用途。使用本模块产生的一切后果由使用者自行承担。

## License

[GNU General Public License v3.0](LICENSE)
