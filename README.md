# Parcel 取件码 · SaltUI 重构版

以 [SaltUI](https://github.com/Moriafly/SaltUI) 设计语言重构 [shareven/parcel](https://github.com/shareven/parcel) 的 Android 取件码工具，并移植其核心业务功能。包名 `com.parcel.redesign`，可与原 App 共存。

## 功能

- **短信解析**：运行时申请 `READ_SMS`，移植原项目 `SmsParser` 全部规则——取件码、快递柜号（中文数字归一化）、格口、自定义与忽略关键词
- **按地址聚合**：同地址归类、同日去重、柜号优先排序，解析结果可直接编辑
- **标记已取件**：点击切换完成态，本地持久化；支持时间筛选与排序
- **取件规则**：添加/编辑解析规则、忽略关键词、地址重命名与合并
- **多来源**：短信自动读取 + 手动粘贴添加 + 第三方 App 通知监听
- **桌面小组件**：2×2 显示待取件数与取件码，配色字号对齐原项目，跟随系统深浅色
- **电商取件码**：一键跳转拼多多 / 淘宝
- **其它**：主题跟随系统、长辈模式、运行日志

全部数据仅在本机处理，免费、开源、无广告、不联网。

## 构建

需要 JDK 21 与 Android SDK（compileSdk 37 / Build Tools 37.0.0），设置 `ANDROID_HOME`。

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

首次启动申请短信权限；拒绝后仍可手动添加取件信息。最新版本 APK 见 [Releases](https://github.com/xiaojianjian-huang/parcel-saltui-redesign/releases)。

## 源码结构

```
app/src/main/java/com/parcel/redesign/
├── MainActivity.kt              # UI 与导航（SaltUI 组件）
├── data/                        # 数据模型、SharedPreferences、聚合与解析业务
├── util/                        # 取件短信解析器、短信读取
└── widget/                      # 桌面小组件
```
