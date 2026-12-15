# Parcel 取件码 · SaltUI 重构版（功能版）

基于 [SaltUI](https://github.com/Moriafly/SaltUI) / [SaltPlayerSource](https://github.com/Moriafly/SaltPlayerSource) 设计体系，对 [shareven/parcel](https://github.com/shareven/parcel) 做的界面重构，**并移植了原项目的核心业务功能**。

> 包名 `com.parcel.redesign`，可与原 App 共存。界面用 SaltUI 组件重写，业务逻辑移植自原项目源码。

## 已实现的真实功能

| 功能 | 说明 |
|---|---|
| 短信读取 | 运行时申请 `READ_SMS` 权限，读取收件箱取件短信 |
| 取件码解析 | 移植原项目 `SmsParser` 全部正则：菜鸟/丰巢/驿站取件码、快递柜号（含中文数字归一化）、格口、自定义关键词、忽略关键词 |
| 按地址聚合 | 移植 `SmsProcessor`：同地址取件码分组、同日去重、柜号优先排序 |
| 标记已取件 | 点击取件码切换完成态，持久化到 SharedPreferences |
| 时间筛选 | 全部 / 近3天 / 近7天 / 近30天 / 仅未取件 |
| 排序方式 | 默认排序 / 时间倒序 |
| 滞留时长 | 按短信时间以「X 分钟/小时/天」显示 |
| 添加取件信息 | 粘贴短信实时解析（取件码/地址/柜号格口），确认后保存 |
| 短信识别记录 | 真实的解析成功/失败列表 |
| 规则列表 | 忽略关键词增删、自定义取件码关键词、柜号优先开关 |
| 地址显示自定义 | 地址重命名 / 多个地址合并为同一标签 |
| 主题模式 | 深色 / 浅色 / 跟随系统（持久化） |
| 长辈模式 | 放大字体 |
| 电商取件码 | 跳转拼多多/淘宝 App（未安装会提示） |
| 运行日志 | 解析与操作记录本地留存 |

**未接入**（范围之外）：桌面小组件、通知监听（第三方 App 取件码）、Live Updates 上岛、二维码图片生成。

## 验证

解析核心用原项目测试用例验证通过：中文柜号「四/二十三/一百零五」归一化、阿拉伯柜号、地址归一化，以及驿站短信 `取件码 5-3-8021` 解析。

## 相关链接

- 设计提案 issue：https://github.com/shareven/parcel/issues/58
- 在线展示：https://a7db82cc52a5396fd.app.workbuddy.host/?sharecode=PKVPCX62CN

## 构建

需要 **JDK 21** 与 **Android SDK Platform 37.1 / Build Tools 37.0.0**（设置 `ANDROID_HOME`）。

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

首次启动会申请短信读取权限；拒绝后仍可用「添加取件信息」手动录入。

## 源码结构

```
app/src/main/java/com/parcel/redesign/
├── MainActivity.kt                 # 全部 UI（SaltUI 组件）
├── data/
│   ├── Models.kt                   # 数据模型
│   ├── Store.kt                    # SharedPreferences 持久化
│   └── Repository.kt               # 聚合/解析/完成态业务逻辑
└── util/
    ├── SmsParser.kt                # 取件短信解析器（移植自原项目）
    └── SmsUtil.kt                  # 短信读取/时间格式化
```
