# 红果工具箱（HongGuoBox）

基于 [libxposed](https://github.com/libxposed/api) API 的 Xposed 模块。

## 功能

| 功能 | 生效包名 |
| --- | --- |
| 点击书名复制 | `com.phoenix.read`、`com.phoenix.read.oversea.gp` |
| 点按剧名复制 | `com.phoenix.read.oversea.gp` |
| 横屏方向翻转（`userLandscape` → `sensorLandscape`） | `com.phoenix.read`、`com.phoenix.read.oversea.gp` |

## 支持范围

- 最低 Android：8.0（API 26）
- 模块声明：`staticScope=true`、`autoHotReload=true`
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

1. 在 LSPosed 中启用模块，作用域勾选红果短剧（国际版）；
2. 强制停止并重启目标 App；
3. 查看日志定位问题，模块日志统一使用 tag `HongguoBox`：

```bash
adb logcat -s HongguoBox
```

## 免责声明

本项目仅用于个人学习与技术研究，请勿用于商业用途。使用本模块产生的一切后果由使用者自行承担。

## License

[GNU General Public License v3.0](LICENSE)
