# 我吃药了吗？（Did I Take My Meds?）浩科优化版

基于开源项目 [CorruptedArk/did-i-take-my-meds](https://github.com/CorruptedArk/did-i-take-my-meds)（`v1.6.6`，commit `d0d79d16bb4dc8eebd822366734d20e1b4c44b81`）二次开发与深度优化的社区版本，遵循 **GNU General Public License v3.0 or later (GPL-3.0-or-later)** 协议公开全部修改源码。

- **正式版下载入口 / Download**: [浩科工具站 · 我吃药了吗？详情页](https://www.haoke.org/software/0f31822f9a05d427)
- **当前正式版本 / Current Release**: `1.6.6-haoke.3` (`versionCode: 39`)
- **正式包名 / Application ID**: `dev.corruptedark.diditakemymeds.haoke`（与上游官方包并存互不冲突）
- **系统要求 / Requirements**: Android 5.0+ (`minSdk 21`, `targetSdk 35`, `compileSdk 35`)

> 本版本为社区体验优化版，非上游作者 Noah Stanford (CorruptedArk) 官方发布。所有药品数据与服药历史均严格保留在用户设备本地，不上传云端；仅在检查浩科版签名更新时向 `www.haoke.org` 发起只读 HTTPS 请求，不上传任何个人用药信息。

---

## 本版核心亮点（v1.6.6-haoke.3）

### v1.6.6-haoke.3 真机实测打磨
- 修复服药日历与依从率统计将药品开始日期/首次记录之前的历史日期误判为“漏服”的问题（如今日新建药品不再将当月此前日期标红）。
- 增强深色模式下未开启开关（`SwitchMaterial`）滑块与轨道对比度，避免深色卡片上辨识度偏低。
- 精简设置页自动本地备份双按钮文案（`选择备份目录` / `立即备份`），消除窄屏双列尾字孤立换行。

### 1. 全新「瑞士清晰高对比 · 实体药盒色条」界面与图标（方案 E）
- **浅色 / 深色双主题高对比体系**：冷白药盒底面 `#EFF1F5` 与深岩夜色 `#0B1120` 配对纯白 / 深灰卡片，关键状态通过左侧 **5dp 药盒色条**直观区分（待服暖橙 `#EA580C`、已服翠绿 `#15803D`、余量低告警与钴蓝 `#1D4ED8` 主按钮）。
- **首页今日进度与高效操作**：顶栏单行简洁操作，双分段标签（今日待服 / 全部药品），家庭成员快速筛选芯片，分段进度块与百分比实时反馈，单手一键打卡与撤销。
- **全量页面、弹窗与桌面小组件统一**：药品详情、新建/编辑、服药记录详情、服药日历统计、设置、关于、菜单、对话框、Snackbar 与两款桌面小组件全部完成同步换肤，并适配 Android 15 边到边沉浸状态栏/导航栏极性。
- **同风格自适应图标**：钴蓝底白胶囊 + 翠绿对勾几何自适应矢量图标（支持 Android 13+ Material You 单色主题图标及 mdpi–xxxhdpi 全套传统图标）。

### 2. 九项深度实用功能（Room 数据库平滑升级至 v10）
1. **今日待服看板与一键打卡**：支持从主页直接打卡并附带 5 秒 Snackbar 撤销。
2. **余量预警与快捷补药**：可为药品设置余量阈值，列表与提醒通知同步提示，支持 +7/+14/+30 或自定义数量一键补药。
3. **补录漏记与服药备注**：支持补录历史时间服药并可选扣减余量，每条记录支持备注体温/剂量/体感。
4. **多模式灵活计划**：支持固定间隔、按星期几（如周一/三/五）以及避孕药周期模式。
5. **按距上次实际服药间隔提醒**：专为退烧药/抗生素设计，未满安全间隔时弹出防重复服药二次确认。
6. **防漏服提醒增强**：支持自定义延后时长（10/15/30/60 分钟）、常驻不可滑掉通知与未打卡自动重复提醒。
7. **服药日历、依从率统计与报告导出**：近 7/30 天依从率统计、月历红黄绿状态标记，支持一键导出 CSV 表格与 PDF 就诊报告。
8. **长辈大字模式、锁屏隐私脱敏与生物识别应用锁**：关怀大字布局、隐藏通知栏药名、指纹/PIN 应用锁，以及每次打卡后自动本地目录备份（SAF）。
9. **家庭成员档案管理与今日清单桌面小组件**：支持为本人/父母/孩子分组管理药品，并提供一键打卡今日待服桌面微件。

### 3. 上游问题修复、语言适配与签名更新校验
- **严格跟随系统首选语言**：简体/繁体中文环境自动显示完整中文化界面与图标名称“我吃药了吗？”，英文及其他语言环境回落英文 “Did I Take My Meds?”。
- **修复 14 项上游缺陷与现代工具链升级**：迁移至 AGP 8.7.3 / Gradle 8.10.2 / Kotlin 1.9.25 / Android 15 (`targetSdk 35`)，修复 Android 12+ 精确闹钟权限降级、Android 13+ 通知权限、Room 数据库迁移、备份导出、日期跨年/夏令时与广播重启恢复等稳定性问题。
- **浩科版 Ed25519 签名更新通知**：纯 Kotlin RFC 8032 Ed25519 离线验签（内置公钥 `haoke-updates-000ef7a45a5a58d5`），校验包名/通道/软件 ID/证书 SHA-256/有效期/防回滚与设备兼容性，仅展示版本说明并由用户主动点击跳转浩科下载页，绝不静默下载或安装。

---

## English Overview

Community-enhanced Android build of **Did I Take My Meds?** (`1.6.6-haoke.3`, `versionCode 39`), built upon upstream `v1.6.6` (`d0d79d16bb4dc8eebd822366734d20e1b4c44b81`) under **GPL-3.0-or-later**.

- **Official Haoke Download Page**: <https://www.haoke.org/software/0f31822f9a05d427>
- **Application ID**: `dev.corruptedark.diditakemymeds.haoke` (coexists cleanly with upstream package)
- **What's New**:
  - **Swiss High-Contrast Utility UI (Style E)** across Light & Dark themes, dialogs, popups, and both home widgets, paired with a matching adaptive + monochrome Material You app icon.
  - **9 Major Features**: Today checklist with 1-tap check-in & undo, low-supply warnings & quick refill, backdating & dose notes, weekday & birth-control schedules, safe interval-from-last-dose cooldown guard, snooze/sticky/auto-repeat reminders, adherence calendar + CSV/PDF export, elder large-text mode + notification privacy + biometric app lock + SAF auto-backup, and family member profiles + Today's Meds widget.
  - **Modernization & Fixes**: Updated to Android 15 (`compileSdk 35` / `targetSdk 35`), strict primary-language ZH/EN switching, 14 upstream stability/scheduling/migration fixes, and read-only Ed25519-verified Haoke update checks (zero medication telemetry).

---

## 正式版产物与校验信息 / Release Artifact Metadata

| 项目 / Field | 数值 / Value |
| --- | --- |
| 正式安装包 / APK Filename | `我吃药了吗_DidITakeMyMeds_1.6.6-haoke.3_Android_正式版.apk` |
| 文件大小 / Size | `6,083,694` bytes (5.80 MiB) |
| APK SHA-256 | `43549ef80098957f826127f59811b7b38a1dad7b712f679a412b0d8641a75ff3` |
| 签名证书 SHA-256 / Cert SHA-256 | `59c61c35c0ef5f9acd82e7d7749166b235b6b53de3cddf1e8653fbc14b1be43c` |
| 签名方案 / Signing Schemes | APK Signature Scheme v1 + v2 + v3 (RSA 4096, SHA256withRSA) |
| 最低/目标系统 / SDK | `minSdk 21` / `targetSdk 35` |

### 构建方式 / Build Instructions

Requires **JDK 17 or JDK 21** and **Android SDK Platform 35** (`build-tools 35.0.0`):

```bash
./gradlew testReleaseUnitTest lintRelease assembleRelease
```

The unsigned release APK is generated at `app/build/outputs/apk/release/app-release-unsigned.apk` and can be aligned and signed with your own keystore via `zipalign` and `apksigner`.

### 验证记录与范围说明 / Verification Scope

- **Unit Tests (`./gradlew testReleaseUnitTest`)**: `15/15` passed (`PureDataUnitTests` 9 + `HaokeUpdateVerifierTest` 6), covering scheduling/adherence/pre-start date boundaries/refill/interval logic, RFC 8032 Ed25519 vectors, re-sign business-field digest stability, tamper/rollback/expiry/cross-product/cert/SDK/ABI rejections, and strict Base64 checks.
- **Live Server Signature Interop**: Verified compiled `Ed25519Verifier` against a live Ed25519 envelope signed by `haoke.org` (`keyId: haoke-updates-000ef7a45a5a58d5`, verified `true`).
- **Android Lint (`./gradlew lintRelease`)**: `0` Errors / `0` Fatal issues.
- **APK Static Inspection**: `apksigner verify` (v1/v2/v3), `zipalign -c 4`, `aapt2 dump badging` (all 8 `zh*` labels verified as `我吃药了吗？`, EN/default as `Did I Take My Meds?`), and full ZIP content scan passed.
- **Physical Device Verification (Redmi K30 Pro, Android 12 / API 31, 1080×2400, zh-CN)**: Verified clean install & in-place `38 → 39` upgrade preserving medication/dose data, Light & Dark theme visual review across Home / Add Med / Schedule & Time Pickers / Med Detail / Refill Dialog / Calendar & Stats / Overflow Menu / Settings / About & manual update check (`ZERO_CRASHES`), workbench visual audit `overall 86.68` / `chromeScore 90.39` / `colorSimilarity 90.65`, cold-start median `477ms` (3 runs), and steady-state `dumpsys gfxinfo` (`215` frames, `4.19%` janky, P50 `5ms` / P90 `8ms` / P95 `15ms`, `0` slow bitmap uploads).

---

## 上游归属与开源许可 / Attribution & License

- **Upstream Project**: [CorruptedArk/did-i-take-my-meds](https://github.com/CorruptedArk/did-i-take-my-meds)
- **Original Author**: Copyright © 2021 Noah Stanford (`noahstandingford@gmail.com`)
- **License**: [GNU General Public License v3.0 or later (GPL-3.0-or-later)](LICENSE)
- **Third-Party Libraries**: AndroidX, Material Components for Android, Kotlin Coroutines, Gson (Apache-2.0); design preview typography rendered with Noto Sans SC (SIL Open Font License 1.1).
