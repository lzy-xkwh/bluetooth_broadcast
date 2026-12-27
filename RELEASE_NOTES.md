# v1.7.0-magic11 · 适配荣耀 MagicOS 11（Android 17）

这版把 `targetSdkVersion` 从 23 提到 36，修掉 MagicOS 11 上“装不上 / 装完起不来 / 后台被系统拦”的一整串问题，并补上了荣耀的保活与权限引导。

## 为什么必须升级

- MagicOS 11 基于 Android 17（API 37）。Android 15 起系统安装器会拦截 `targetSdk < 24` 的包，`v1.6.9` 及更早版本在 MagicOS 11 上装不上。
- 即使侧载成功，Android 14+ 要求前台服务声明类型、Android 8+ 不允许后台直接 `startService`、Android 12+ 不允许后台随意创建前台服务，旧写法也会失败。

## 适配内容

### 安装与前台服务
- `targetSdkVersion` 23 → 36，`minSdkVersion` 仍为 21。
- 常驻服务声明 `foregroundServiceType="connectedDevice|specialUse"`，申请 `FOREGROUND_SERVICE_CONNECTED_DEVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`。
- 未授予蓝牙权限时自动改用 `specialUse`；两种类型都起不来时主动收尾，避免 5 秒后 `ForegroundServiceDidNotStartInTimeException` 被系统强杀。
- 新增 `WAKE_LOCK`、`SCHEDULE_EXACT_ALARM`、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 权限声明；`BLUETOOTH` / `BLUETOOTH_ADMIN` 限定 `maxSdkVersion=30`。

### 后台触发与自恢复
- 新增 `ServiceStart` 统一入口：前台服务 → 普通服务 → 闹钟延迟拉起（有“闹钟和提醒”权限用精确闹钟，否则普通闹钟）。
- 修复开机自启（`BOOT_COMPLETED` 改走 `startForegroundService`）、通知监听、车载蓝牙 `ACL_CONNECTED` 三条路径在 Android 8+ / 12+ 被系统拦截的问题。
- 桌面小组件按钮改用 `PendingIntent.getForegroundService`。
- 新增 `WatchdogJobService`（JobScheduler 持久化周期任务）作为第二条自恢复通道；未关闭电池优化时可能被拦，失败会自动转交闹钟通道。
- 6 小时健康检查在允许“闹钟和提醒”后改用精确闹钟；1 分钟快速恢复仍用普通闹钟，避免 Doze 下的精确闹钟限频。
- 广播开始后申请 15 秒 `PARTIAL_WAKE_LOCK`，锁屏/待机时也能按时在 10 秒后停止广播。

### 通知与界面
- 通知改用通知渠道“蓝牙钥匙常驻状态”；自定义布局压到 Android 12+ 模板允许的 48dp 高，固定浅色底 + 深色字，MagicOS 深色 / 液态玻璃主题下仍可读。
- 适配 Android 15+ 强制 edge-to-edge：状态栏、导航栏、输入法内边距自动留白；主题与运行时同时把状态栏 / 导航栏图标设为深色。
- 首页新增“系统保活与权限（MagicOS 11）”区块：一键跳转荣耀启动管理、电池优化、闹钟和提醒、应用通知设置、应用详情页。
- 状态区新增“电池优化 / 精确闹钟”状态，以及“最近后台启动异常 / 后台启动降级 / 最近前台服务异常”诊断信息。

### 构建
- `build_minimal.sh` 改用 `aapt2` + `d8`，默认 `platforms/android-36` 与 `build-tools/36.0.0`；显式传入无效路径时自动回退探测。
- GitHub Actions 发布工作流同步升级到 API 36 / build-tools 36.0.0。

## 覆盖安装

本次 Release 仍使用仓库 Secrets 中的固定签名（证书 SHA-256 `5442ce2d79fc033a73227c26d45b4ab07fdebc9e4a37f2f735429e1f8ac0b9da`），`versionCode 21 > 20`，可直接覆盖安装 `v1.6.9`，已保存的 MAC / Key 不会丢。

## 升级后请做（MagicOS 11）

1. 打开一次 App，授予“附近的设备”和通知权限。
2. 首页点“打开自启动管理”→ 关闭“自动管理”，打开“允许自启动 / 允许关联启动 / 允许后台活动”。
3. 点“设置电池优化为不限制”，再点“允许闹钟和提醒（后台自恢复）”。
4. 通知管理里允许本应用通知，不要设为静默通知；最近任务卡片下拉加锁。
5. 回到 App，状态区应显示“电池优化：已忽略”“精确闹钟：已允许”“服务自恢复：已启用”。

## 文件

- `poersmart-car-key.apk`：包名 `com.poersmart.charge`，版本 `1.7.0-magic11`（versionCode 21）
- `poersmart-car-key.apk.sha256`：APK 校验值（下载后可核对）

## 说明

- 本版的构建与静态校验（`targetSdkVersion`、前台服务类型、资源对齐、v1/v2/v3 签名）均已通过；真机 MagicOS 11 上的运行时表现请以 App 首页状态区的诊断信息为准。
- 固定签名所用 keystore 仍可从仓库历史中恢复，固定签名不等于保密渠道；如需更高安全性可轮换签名 key（代价是现有设备需卸载重装一次，MAC / Key 需重填）。
