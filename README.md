# Parcel 取件码 · SaltUI 重构版

基于 [SaltUI](https://github.com/Moriafly/SaltUI) / [SaltPlayerSource](https://github.com/Moriafly/SaltPlayerSource) 设计体系，对 [shareven/parcel](https://github.com/shareven/parcel) 做的一次界面重构探索。

> 这是**独立重写的演示 App**（包名 `com.parcel.redesign`），用于验证视觉与信息架构方向；原项目的短信解析、桌面小组件等业务逻辑未接入，取件码为内置示例数据。

## 设计要点

- **统一令牌**：字号 16/12/24sp、间距 16/12dp、圆角 8/16/24dp，配色取自 `SaltConfigs.default`（浅 #F3F3F3 / 深 #000000）。
- **信息分层**：首页「取件码」大标题 + 副标题汇总状态；三个纯图标（筛选 / 电商取件码 / 设置）置于标题下方。
- **动作可见、状态可懂**：多选一设置用 SaltUI `ItemDropdown` 迷你弹窗（主题模式、地址显示方式、取件码排序、隐藏已取件记录），取代平铺动作与底部 sheet。
- **二级页面**：添加取件信息（短信实时解析）、短信识别记录、规则列表、地址显示自定义、关于。
- **组件落地**：Jetpack Compose + `io.github.moriafly:salt-ui:3.1.0` 真实组件（`ScreenCard` / `Item` / `ItemSwitcher` / `ItemDropdown` / `PopupMenu`）。

## 相关链接

- 设计提案 issue：https://github.com/shareven/parcel/issues/58
- 在线展示（APK 下载 + 交互原型 + 对比说明）：https://a7db82cc52a5396fd.app.workbuddy.host/?sharecode=PKVPCX62CN

## 构建

需要 **JDK 21** 与 **Android SDK Platform 37 / Build Tools 37.0.0**（设置 `ANDROID_HOME`）。

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

## 项目结构

```
app/src/main/java/com/parcel/redesign/MainActivity.kt   # 全部 UI 与状态逻辑
app/src/main/res/values/themes.xml                       # 主题
settings.gradle.kts / build.gradle.kts / gradle.properties
```
