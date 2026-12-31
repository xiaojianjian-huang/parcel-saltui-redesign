# Parcel 取件码 · SaltUI 重构版

基于 [shareven/parcel](https://github.com/shareven/parcel) 重构的 Android 取件码工具，以 [SaltUI](https://github.com/Moriafly/SaltUI) 设计语言重新打造界面，并扩展了备份、统计、实况动态等能力。包名 `com.parcel.redesign`，可与原 App 共存。

自动解析取件短信、监听第三方 App 通知提取取件码，按地址智能聚合；新短信与通知到达即**实时刷新**首页、桌面小组件与实况提醒，不点开 App 也能一眼看到取件码。支持多种提醒方式：**多尺寸桌面小组件、Live Update 流体云 / 小米超级岛、锁屏显示**。

## 功能

**解析与聚合**
- 运行时申请 `READ_SMS`，移植原项目 `SmsParser` 全部规则：取件码、快递柜号（中文数字归一化）、格口、自定义与忽略关键词
- 按地址聚合、同日去重、柜机号优先；支持地址重命名与合并，解析结果可直接编辑
- 多来源：短信自动解析、第三方 App 通知提取（快递/电商/短信 App 通知）、手动粘贴添加与手工录入
- 实时刷新：短信广播 + 短信库监听 + 指纹轮询 + 通知监听 + 前台补扫 + 常驻保活多层兜底，新短信/通知到达即同步首页、小组件与实况；内容签名去重，避免重复刷新
- 识别记录可查看解析成功与失败的短信，并从失败短信一键添加解析规则

**取件与分享**
- 点击切换已取件状态并本地持久化；支持自动隐藏已取件、按名称/时间排序、滞留时长/到达时间显示
- 长按取件码弹出迷你菜单：快件备注、分享该取件码、分享所有未取件、查看原短信
- 电商取件码一键跳转拼多多 / 淘宝

**桌面与实况**
- 2×1 / 2×2 / 3×2 / 4×2 桌面小组件，取件码排序跟随主页，配色字号跟随系统深浅色；圆角与上下边距按类型自定义，HyperOS 澎湃小组件支持应用内一键添加（免上架应用商店）
- 状态栏实况动态（Android 16/17 实时动态 / OPPO 流体云、小米超级岛）与锁屏显示：在状态栏岛、胶囊与锁屏显示取件码，支持「有件常驻 / 每日定时」及自定义上岛时段

**统计与备份**
- 本地备份与恢复；WebDAV 云端备份与恢复（自定义地址映射与自定义规则，不含系统短信）
- 历史统计：本月/本年汇总、全年热力图、按年份浏览取件历史
- 年度报告：收件称谓、四宫格数据、上下半年热力图、左右滑动切换年份，支持导出完整长图分享

**个性化**
- 主题跟随系统、长辈模式、运行日志、快递柜号/格口显示开关、纵向/横向布局

## 隐私

全部数据仅在本机处理，免费、开源、无广告、不联网，不收集任何个人信息；云端备份仅在用户主动配置 WebDAV 后上传。

## 致谢与许可

- 原项目 [shareven/parcel](https://github.com/shareven/parcel) 由 shareven 开源，采用 MIT 协议，本项目在其解析规则与业务思路基础上重构，感谢原作者的贡献。
- 本项目同样以 MIT 协议开源，保留原作者版权声明，详见 [LICENSE](LICENSE)。
- 界面基于 [SaltUI](https://github.com/Moriafly/SaltUI) 设计语言。

## 构建

需要 JDK 21 与 Android SDK（compileSdk 37 / Build Tools 37.0.0），设置 `ANDROID_HOME`。

```bash
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/parcel-redesign-V<versionCode>-debug.apk
```

首次启动申请短信权限；拒绝后仍可手动添加取件信息。最新版本 APK 见 [Releases](https://github.com/xiaojianjian-huang/parcel-saltui-redesign/releases)。

## 源码结构

```
app/src/main/java/com/parcel/redesign/
├── MainActivity.kt              # 首页、设置与导航（SaltUI 组件）
├── ui/                          # 数据备份、历史统计、年度报告、通知等页面
├── data/                        # 数据模型、SharedPreferences、聚合与仓库
├── util/                        # 数据同步、短信指纹、备份、实况动态、图标启动器
├── service/                     # 通知监听、常驻保活、快捷开关
├── receiver/                    # 短信、开机、保活闹钟、实况动态广播
├── widget/                      # 2×1 / 2×2 / 3×2 / 4×2 与澎湃小组件、外观配置与刷新
└── worker/                      # 通知监听健康巡检
```
