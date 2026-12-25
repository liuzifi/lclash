# Lclash — 基于 FlClash 的 Android 原生复刻：可行性分析与实施计划

> 参考对象：`C:\Users\Administrator\Desktop\FlClash-0.8.95`（下称 FlClash）
> 目标：改名 **Lclash**，用 Android 原生语言（Kotlin）复刻，仅支持 Android，做到性能更好、体积更小、开销更低。
> 状态：分析完成，未开始写代码。本文档为待办事项与步骤的唯一入口。

---

## 0. 结论（TL;DR）

1. **可行，但必须选对边界**：保留 mihomo（Clash.Meta）Go 核心（编译为 `libclash.so`，继续通过 JNI 调用），**用 Kotlin 重写全部客户端层**（UI、状态管理、数据库、配置/覆写流水线、订阅、WebDAV、VPN 服务外壳）。不建议用 Kotlin/Rust 重写代理核心。
2. **收益是真实的，但主要在客户端侧**：安装体积（去掉 Flutter 引擎与 Dart AOT 产物、去掉 Firebase）、冷启动、界面流畅度、UI 层内存占用。**代理数据面 CPU/耗电/峰值内存由 Go 核心决定，重写 UI 不会让它变快**。
3. **最大头是资源文件而非代码**：`assets/` 约 45 MB（GEO 数据 43 MB），FlClash 单 ABI APK 约 45–49 MB。体积优化第一优先级是 GEO 资源按需下载/裁剪，其次是去掉 Flutter 引擎。
4. **最大风险是功能面广和构建环境**：FlClash 的“覆写/脚本/节点编辑/YAML 编辑/规则/访问控制”等细节很多；本机当前**没有** JDK / Android SDK / Gradle / Go / NDK / Flutter，且是 Windows 7，必须先在 CI 或新机器上把工具链跑通，并拉取当前为空的 `core/Clash.Meta` 子模块。
5. 粗略工作量：**约 33–51 人日**（单人、含联调与验证，P0 后复核），分 6 期交付，每期都有可运行的里程碑。

---

## 1. FlClash 现状分析

### 1.1 版本与仓库事实

| 项 | 值 |
|---|---|
| 目录名 | `FlClash-0.8.95` |
| 实际代码版本 | `pubspec.yaml`：`0.9.16+2026122203`，git HEAD `0237bc9 v0.9.16` |
| 远端 | `liuzifi/FlClash-0.8.95`（fork 自 `chen08209/FlClash`） |
| 许可 | GPL-3.0（`LICENSE`）；mihomo 也是 GPL-3.0 |
| 核心子模块 | `core/Clash.Meta` 指向 `chen08209/Clash.Meta` 的 `FlClash` 分支，**本地目录为空**（未初始化） |
| 官方核心构建 | CI：Go 1.26.4 + NDK r28c，`CGO_ENABLED=1 -buildmode=c-shared -tags with_gvisor`；克隆固定提交 `8dcfec76…` 后应用 `trojan-notls.patch`、`trojan-xhttp.patch`、`anytls-fix.patch` |
| 官方 Android APK | v0.9.7：arm64 47.58 MB、armeabi-v7a 45.31 MB、x86_64 49.48 MB（GitHub Release 实测） |

### 1.2 代码体量

| 目录 | 文件数 | 体积 | 说明 |
|---|---|---|---|
| `lib/` | 278 | 3.4 MB | Flutter/Dart 业务与界面（约 65k 行） |
| `lib/pages`、`views`、`widgets`、`manager`、`models`、`providers`、`database`、`l10n` 等 | — | — | `views` 18k 行、`models` 26.7k 行（含生成代码）、`widgets` 10k 行、`providers` 9k 行 |
| `core/` | 19 | 0.1 MB | Go 包装层：初始化、方法分发、事件队列、TUN 桥接（mihomo 本体在子模块） |
| `android/` | 89 | 0.2 MB | Kotlin 约 2,766 行 + C/C++ 约 260 行，4 个 Gradle 模块 |
| `plugins/` | 166 | 0.4 MB | Flutter 原生/FFI 插件（`setup`、`proxy`、`rust_api`、`window_ext` 等） |
| `assets/` | 24 | 45 MB | GEOIP.dat 19.6 MB、ASN.mmdb 10.3 MB、GEOIP.metadb 9.2 MB、GEOSITE.dat 4.2 MB、字体 1.65 MB、图片 |
| `arb/` | 4 | 120 KB | 4 种语言：en、zh_CN、ja、ru |

### 1.3 分层结构

```
┌──────────────────────────────────────────────────────────────┐
│ Flutter UI 层  lib/pages, lib/views, lib/widgets             │
│   Riverpod 状态  lib/providers (+actions/*)                  │
│   Drift/SQLite  lib/database（6 张表）                        │
│   Dart 业务：配置生成、覆写、规则、脚本(QuickJS)、订阅、WebDAV │
└───────────────┬──────────────────────────────┬───────────────┘
                │ MethodChannel / FFI          │ 原生插件
┌───────────────▼──────────────────────────────▼───────────────┐
│ Android 原生层  android/app + :service + :core + :common      │
│   MainActivity、QuickActionActivity、TileService             │
│   ServiceState（生命周期唯一所有者）、ServiceController       │
│   VpnService（TUN）、ProxyService（仅代理）、通知/网络观察     │
│   AppPlugin（应用列表/访问控制）、TilePlugin                  │
│   Core.kt（JNI） ← core.cpp ← bride.c ← libclash.so           │
└───────────────┬──────────────────────────────────────────────┘
                │ JNI（c-shared）
┌───────────────▼──────────────────────────────────────────────┐
│ Go 核心  core/*.go + mihomo（Clash.Meta）                     │
│   34 个方法：initClash/setupConfig/updateConfig/getProxies/   │
│   changeProxy/asyncTestDelay/getConnections/getTraffic/…      │
│   JSON 信封 RPC；事件分优先队列(256) + 批量队列(256)，批量刷出 │
│   TUN 通过 C 回调 startTUN/stopTun/protect/resolverProcess    │
└──────────────────────────────────────────────────────────────┘
```

关键设计（值得保留，不要“重写时丢掉”）：

- **Android 服务生命周期收敛**：`ServiceState` 是唯一权威，持有 `RunRequest`、`STOPPED/STARTING/STARTED/STOPPING` 四态；Flutter 侧 start/stop 只做乐观请求，不做状态源。`ServiceController` 负责绑定 `VpnService` 或 `ProxyService`，5 秒连接超时；支持常驻 VPN（always-on）经广播恢复、VPN 撤销、快捷设置磁贴、通知栏、无 Flutter 引擎时的原生兜底启动。
- **事件不阻塞核心**：优先事件（delay、provider、geo）+ 批量事件（日志、连接、请求）双队列；满队列丢最旧；32 条或 16 ms 批量刷新。
- **配置生成与覆写在 Dart 侧**：把订阅 YAML 与用户覆写（自定义代理/策略组/规则/Provider/图标/脚本）合并后，调用核心 `setupConfig`/`updateConfig`；JS 脚本用 QuickJS（`main(config)` 函数）对配置对象做变换。
- **访问控制**：`VpnService.Builder` 结合 UID/包名做允许/绕过；Android 10+ 用 `ConnectivityManager.getConnectionOwnerUid` 做按进程解析。

### 1.4 功能清单（按界面模块）

| 模块 | 功能 |
|---|---|
| 仪表盘 | 启动/停止、当前配置、出站模式（规则/全局/直连）、实时流量曲线、网速、内存信息、快捷开关、网络检测（内网 IP/出口 IP）、收藏节点、核心状态（重启/重连） |
| 配置（Profiles） | 添加（URL / 文件 / 二维码 / 剪贴板）、编辑、自动更新、切换、预览；节点列表（搜索、筛选、延迟测试、测速图标、节点编辑含 VMess/VLESS/Trojan 的 WS Host/Path、YAML 编辑与校验、DNS 检查、收藏）；覆写（标准覆写 YAML、JS 脚本覆写；自定义代理、策略组、规则、代理 Provider、图标） |
| 代理 | 策略组标签页、代理卡片、延迟测试、选中、Provider 列表与刷新 |
| 连接 | 活动连接列表、请求记录、排序、关闭单条/全部、重置 |
| 日志 | 核心日志实时查看/清空 |
| 配置页 | 通用（主题、语言、启动、TUN 模式、栈、DNS 劫持、自定义配置）、网络（端口、出站、路由）、DNS（21 KB 视图，规则化 DNS 配置）、规则、脚本、按需连接（Wi-Fi SSID 条件）、高级 |
| 资源 | GEOIP/GEOSITE/ASN/GeoIP metadb 更新、外部 Provider 更新 |
| 工具/设置 | 备份与恢复（本地 + WebDAV）、访问控制（按应用/UID）、主题（Material You、深浅色、配色）、关于、开发者、搜索定位设置项；桌面端另有热键/托盘/窗口（Android 不需要） |

### 1.5 Android 原生已有部分（可直接移植/参考）

| 文件 | 职责 | 处理方式 |
|---|---|---|
| `service/VpnService.kt`（8.3 KB） | TUN 建立、路由、DNS、MTU、访问控制、`setHttpProxy`、`protect`、通知 | 移植并重构 |
| `service/ProxyService.kt` | 仅 HTTP/SOCKS 代理模式前台服务 | 移植 |
| `service/modules/*` | 通知、网络观察、挂起（熄屏/后台策略） | 移植 |
| `service/FilesProvider.kt` | DocumentsProvider（导出文件） | 可选保留 |
| `app/ServiceState.kt`、`ServiceController.kt` | 生命周期状态机 | 移植，去掉 Flutter 回调分支 |
| `app/TileService.kt`、`QuickActionActivity.kt`、`ServiceBroadcastReceiver.kt`、`NodeSwitcher.kt` | 磁贴、外部 action、广播、节点切换 | 移植并改名 `Lclash` |
| `app/plugins/AppPlugin.kt`、`TilePlugin.kt` | 应用列表/UID、磁贴与引擎通信 | 重写为 Kotlin 直接调用 |
| `core/Core.kt`、`cpp/core.cpp`、`core/*` Go | JNI 桥、核心 RPC | 保留协议并改名/精简 |

---

## 2. 复刻范围：换什么、留什么

| 层 | FlClash 实现 | Lclash 方案 | 理由 |
|---|---|---|---|
| 代理核心 | Go mihomo → `libclash.so`（c-shared，CGO，with_gvisor） | **保留**，沿用固定提交 + 3 个补丁，改名/精简包装层 | 协议栈（VMess/VLESS/Trojan/SS/SSR/Hysteria1/2/TUIC/AnyTLS/Snell/WireGuard…）、规则引擎、DNS、TUN 重写成本与风险都不可接受 |
| 核心接口 | JSON RPC + C/JNI 桥 + 双队列事件 | 保留 JSON 方法集；高频路径（流量、事件）做类型化 JNI 直通；事件批量 | 复用已有稳定协议，减少 bug |
| UI | Flutter + Material You | **Kotlin + Jetpack Compose（Material 3）** | 原生、体积小、启动快、动态取色原生支持 |
| 状态管理 | Riverpod | ViewModel + StateFlow（或轻量 UDF） | 标准 Android |
| 数据库 | Drift/SQLite 6 表 | Room/SQLite 同结构（Profiles、Scripts、Rules、ProfileRuleLinks、ProxyGroups、IconRecords） | 数据模型可直接照搬 |
| 设置存储 | shared_preferences | DataStore(Preferences)/SharedPreferences | 原生 |
| 配置合并/覆写/规则 | Dart 业务代码（约 20+ 文件） | **Kotlin 重写**，按模块逐个对齐并加单测 | 核心难点之一，需逐条核对行为 |
| JS 脚本覆写 | `flutter_js`（QuickJS），脚本 `main(config)` | QuickJS Android 绑定（App.cash QuickJS / quickjs-kt） | 保持脚本兼容 |
| 订阅下载、WebDAV、延迟测试 | dio / webdav_client / 核心 | OkHttp + 手写 WebDAV（PROPFIND/GET/PUT/MKCOL/DELETE） | 依赖小、可控 |
| YAML 解析/编辑 | yaml + re_editor + re_highlight | SnakeYAML（Android）+ Sora Editor 或 Compose 简易高亮编辑器；校验仍可交核心 `validateConfig` | 代码编辑器功能按需降级 |
| 二维码扫描 | mobile_scanner | ZXing core + CameraX | 不依赖 GMS，体积小 |
| 图标加载 | flutter_svg / 缓存 | Coil（含 SVG 解码）或 OkHttp + LruCache | 代理图标/自定义图标 |
| 动态取色 | dynamic_color | Android 12+ `dynamicColorScheme` | — |
| 应用列表 | PackageManager + `QUERY_ALL_PACKAGES` | 同 | — |
| 桌面端插件 | window_manager、tray、hotkey、launch_at_startup、proxy、rust_api、wifi_ssid 等 | **全部删除**；Wi-Fi SSID 用 `WifiManager`/`ConnectivityManager` 按需实现 | 仅 Android |
| 统计/崩溃 | Firebase Analytics + Crashlytics NDK | **移除**（可后续接可选的自托管崩溃收集） | 减体积、减隐私风险 |
| 本地化 | arb 4 语言 | `values`、`values-zh-rCN`、`values-ja`、`values-ru` | 对齐 4 语言 |
| 构建/打包 | Flutter + Gradle 9/AGP 9 | 纯 Gradle（Kotlin DSL、AGP、Kotlin 2.x、JDK 17），NDK 仅用于编译核心 | 去掉 Flutter 工具链 |
| 许可 | GPL-3.0 | 继续 GPL-3.0，保留版权与修改声明 | 合规 |

**不做/后置**：桌面平台一切功能、Firebase、Android TV 专用资源（可保留 leanback 入口但不保证体验）、x86_64 ABI（除非有模拟器需求）。

---

## 3. 方案选型

| 方案 | 做法 | 优点 | 缺点 | 结论 |
|---|---|---|---|---|
| **A. Kotlin + Compose + 保留 Go 核心** | 全部客户端层 Kotlin 重写，Compose UI | 收益/成本平衡最好；原生取色、列表性能、生态成熟；开发速度较快 | 安装包比纯 Views 大约多 3–6 MB（Compose 运行时） | **推荐** |
| B. Kotlin + XML Views + 保留 Go 核心 | RecyclerView/ViewBinding | 体积最小、启动最快 | 大量自定义绘制（流量图、卡片、主题）工作量大，开发慢 | 仅在“极限小体积”是硬指标时选 |
| C. 连核心一起用 Kotlin/Rust 重写 | 自研代理核心 | 可能极致性能/单语言 | 需重写 mihomo 数十种协议与规则引擎，等于重做项目，兼容性和漏洞风险巨大 | **不推荐** |
| D. 只做 Flutter 瘦身（不换 UI） | 删资源/去 Firebase | 最快 | 不满足“安卓原生语言复刻” | 不符合需求 |

---

## 4. Lclash 目标架构

### 4.1 工程与模块

```
lclash/
├─ settings.gradle.kts / build.gradle.kts / gradle/libs.versions.toml
├─ app/                       # 应用层：Compose UI、ViewModel、业务、数据、WorkManager/JobScheduler
│  └─ src/main/java/com/lclash/app/...
├─ core/                      # Go 核心构建产物 + JNI + Kotlin Core 封装（或做成 Gradle 模块）
│  ├─ src/main/cpp/core.cpp   # 移植自 FlClash，包名改名
│  ├─ src/main/jniLibs/<abi>/libclash.so
│  └─ src/main/java/.../core/Core.kt
├─ service/                   # VpnService、ProxyService、ServiceState/Controller、通知、磁贴、广播
├─ core-go/                   # 从 FlClash core/ 拷来的 Go 包装层（module 改名）
│  └─ Clash.Meta/             # 通过脚本拉取固定提交 + 3 个补丁（不入库源码，CI 缓存 .so）
├─ assets/geo/                # GEO 资源（只保留一份按需下载策略，见 §5）
└─ docs/
```

> 建议：先保持与 FlClash 对应的 `:app` / `:core` / `:service` 三个模块，`:common` 可合并进 `:service` 或 `:app`，减少模块数。

### 4.2 组件与进程模型

- **单进程**：UI 与 Go 核心同进程（与 FlClash Android 相同），核心事件通过 JNI 回调直接进 Kotlin `Flow`；不需要桌面端 IPC。
- **前台服务**：`VpnService`（`foregroundServiceType=specialUse` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE=vpn`，与原实现一致，适配 Android 14+/targetSdk 36）、`ProxyService`（仅代理模式）。
- **入口组件**：`MainActivity`（Compose 单 Activity + Navigation）、`QuickActionActivity`（`${applicationId}.action.START/STOP/TOGGLE`）、`TileService`（快捷设置磁贴）、`ServiceBroadcastReceiver`（权限保护的 `VPN_START_REQUESTED` / `VPN_REVOKED`）、`FilesProvider`（可选）。
- **External intents**：`lclash://install-config?url=...`；建议同时兼容 `clash://install-config` 以便一键订阅链接直接可用（需确认）。
- **生命周期**：完整保留 `ServiceState` 单一所有者模型；去掉与 Flutter 引擎互通的代码，直接调用 Kotlin 层 `AppRepository`/`CoreBridge`。
- **启动/停止路径**：Always-on VPN 走系统 `onStartCommand` → 广播 → `ServiceState` 恢复；磁贴/通知/App 内按钮统一走 `ServiceState.requestStart()/requestStop()`。

### 4.3 核心桥接（JNI）

- Go 侧保持 `core/*.go`（`hub.go`、`method.go`、`message.go`、`bride.c`、TUN 导出符号等）和现有 JSON 信封 `CoreMethodCall/CoreMethodResponse`；包名引用从 `com.follow.clash.core` 改为 Lclash 包名（需同步改 `JNIEXPORT` 函数名）。
- 事件：Go 通过 JNI 回调 `onEvent(String)`；Kotlin 侧用 `callbackFlow` 暴露 `Flow<CoreEvent>`（`delay`、`connections`、`traffic`、`log`、`memory`、`geo`、`provider`、`config` 等）。
- 高频直通：`getTraffic`/`getTotalTraffic`/`getMemory`/`forceGc` 保留直接 JNI 方法；事件批量解析用 `kotlinx.serialization`（走流式/树解析，避免 Gson 反射，利于 R8）。
- 迁入后第一件事：用一个小 Activity 跑通 `initClash → setupConfig → startListener → startTun(fd) → getProxies/asyncTestDelay/startLog` 全链路，并验证 TUN 上下行和访问控制。
- 核心编译脚本（CI/本地）：拉取 mihomo 固定提交 + 应用仓库根目录的三个补丁 → `go build -buildmode=c-shared -tags with_gvisor -ldflags "-s -w"`（CGO + NDK r28c clang）→ 产出 `libclash.so` 与头文件，放 `core/src/main/jniLibs/<abi>/`；只编目标 ABI。

### 4.4 数据与配置流水线

```
订阅 URL/文件/QR ──► 原始 YAML（profiles 表存 raw）
      │
      ├─ 解析（SnakeYAML）→ Profile 元数据（名称、host、port、代理/策略组/规则统计）
      │
      ├─ 覆写合并：标准覆写（自定义代理/策略组/规则/Provider/图标） + JS 脚本（QuickJS main(config)）
      │
      ├─ 规则关联（profile_rule_mapping：全局规则、配置内规则、自定义规则、禁用项）
      │
      └─ 写工作配置 work.yaml ──► Core.setupConfig/updateConfig ──► 启动/重载核心
```

- 表结构与 FlClash 一致：`Profiles`、`Scripts`、`Rules`、`ProfileRuleLinks`、`ProxyGroups`、`IconRecords`；排序可沿用 fractional indexing（字符串/小数索引）。
- 设置项对齐：应用设置、主题、VPN 选项、TUN 选项（栈、DNS 劫持、路由、访问控制模式/名单）、按需连接、自动更新、外部资源地址等。
- 兼容导入：可选支持从 FlClash 的旧数据目录/备份文件导入（提升换用意愿，后置 P4）。

### 4.5 推荐技术栈

| 领域 | 选型 |
|---|---|
| 语言/UI | Kotlin 2.x、Jetpack Compose（Material 3）、Accompanist 按需（尽量少） |
| 导航 | Navigation-Compose（或简单自研栈） |
| 状态 | ViewModel + StateFlow，手写轻量 UDF；不引入大型 DI 框架（可手写 ServiceLocator，或 Hilt `ksp`） |
| 异步 | Coroutines + Flow |
| 序列化 | kotlinx.serialization（JSON）；SnakeYAML（YAML 解析） |
| 数据库 | Room（SQLite，schema 对齐 v2 六表）；设置用 DataStore |
| 网络 | OkHttp（订阅、WebDAV、图标、外部 IP 检测） |
| 图片 | Coil（含 SVG 解码） |
| 二维码 | JourneyApps ZXing Android Embedded 或 ZXing core + CameraX |
| JS 引擎 | QuickJS Android 绑定（如 `app.cash.quickjs:quickjs-android`；实施前对比维护状态与 16 KB page size 兼容性） |
| 代码编辑 | 优先简化：Compose 基础编辑 + 行号/高亮（自研或 Sora Editor）；**不要为编辑器引入巨大依赖** |
| 构建 | Gradle Kotlin DSL、AGP、R8 full mode、Baseline Profile |
| 核心构建 | Go 1.26.x（与 CI 对齐）+ NDK r28c，产 `libclash.so` |

---

## 5. 性能 / 体积 / 开销策略与目标

### 5.1 预期收益与事实边界

- 去掉 Flutter 引擎（`libflutter.so` + Dart AOT snapshot + 引擎资源）：安装包直接省掉引擎部分，UI 进程 RSS 去掉引擎/Dart 堆（通常几十 MB 量级，**以实测为准**）。
- 原生 Compose 列表（`LazyColumn` + 稳定 key + 预取）在数百/上千节点、实时流量/连接刷新场景下比 Flutter 列表更省 CPU。
- 启动不需要 Flutter 引擎初始化，冷启动更快。
- Go 核心（mihomo）的 CPU/内存/耗电不会因为 UI 重写而下降；只做构建参数级优化（`-s -w`、裁剪不用的协议/特性——需实测验证构建标签）。
- 需要先测 FlClash 基线（冷启动、空闲 RSS、滚动帧率、APK 各组成占比），再设目标，避免拍脑袋。

### 5.2 体积优化清单

1. **GEO 资源（最大项，43 MB）**：
   - 方案 A：首次启动/需要时下载（内置仅极简占位或空），按需更新；APK 可降到十几 MB 以下量级。
   - 方案 B：内置精简版（只带 GEOIP/GEOSITE，不内置 ASN.mmdb、GEOIP.metadb），其余按需下载。
   - 需确认离线可用性要求（离线场景首启必须有可用规则，否则核心可能无法启动 → 至少要内置最小 geo 文件或让核心在缺失时安全降级）。
2. **ABI**：只出 `arm64-v8a`（可选 `armeabi-v7a` 另出包）；不打包 x86_64；用 AAB 或 per-ABI APK。
3. **移除 Flutter 及全部桌面插件、Firebase**；不引入 GMS 相关依赖。
4. R8 full mode + 资源压缩 + 语言资源裁剪；`kotlinx.serialization` 编译期生成，避免反射保留。
5. 依赖克制：不引入 Compose 全家桶之外的大库；图标资源用 VectorDrawable/WebP；字体仅保留必要字重（JetBrainsMono 可换系统等宽字体，Twemoji 视需求而定）。
6. 保留 4 语言资源但去除未用字符串；图片资源全部转 WebP/矢量。

### 5.3 启动 / 运行开销优化清单

- 单 Activity；应用启动时只初始化必要组件（DataStore/DB 延迟打开），核心初始化放到连接时。
- 事件流按需订阅：日志页/连接页退出即取消收集，核心侧可 `stopLog`；流量刷新限频（如 1 Hz 内合并批量事件），UI 用 `collectAsStateWithLifecycle`。
- 避免在主线程做 YAML 解析/配置合并/JSON 解析（放 `Dispatchers.Default/IO`）。
- 大列表：`LazyColumn` + key + 固定高度项；延迟测试结果用 `SnapshotStateMap` 局部刷新，避免整表重组。
- 流量图自绘 Canvas（40–60 点滑动窗口），不引入图表库。
- Baseline Profile + 启动 Profile（Compose 收益明显）。
- 核心：`-ldflags "-s -w"`、按需 build tags（需验证 `with_gvisor` 必需性及其他可裁剪特性）；保持原事件批处理（32 条 / 16 ms）。

### 5.4 目标（初稿，P0 实测后调整）

| 指标 | FlClash（待实测） | Lclash 目标 |
|---|---|---|
| APK（arm64，内置完整 GEO） | ≈47.6 MB | ≤ 25 MB |
| APK（arm64，GEO 按需） | — | ≤ 12 MB（核心 .so 定下限，需实测） |
| 冷启动到可交互 | 待测 | 比 FlClash 快 ≥ 30% |
| 空闲常驻 RSS（UI+核心） | 待测 | UI 部分减少 30–50%，整体可见下降 |
| 1000 节点列表滚动 | 待测 | 稳定 60/120 fps，无卡顿 |
| 流量/日志刷新时的 CPU | 待测 | 不高于 FlClash |

---

## 6. 待做事项与分阶段步骤

> 估算单位：人日（含自测，不含真机长稳测试排队）；总 33–51 人日。

### P0 决策、基线与工程准备（1–2 天）

- [ ] 确认待定决策（见 §8）：包名、minSdk、ABI、GEO 策略、是否兼容 `clash://`/旧 action、UI 视觉方向、许可证署名。
- [ ] 测 FlClash 基线：APK 组成（解包看 `lib/`、`assets/`、`classes*.dex`、资源）、冷启动、空闲 RSS、运行时 CPU、节点列表滚动表现；记录到 `docs/baseline.md`。
- [ ] 准备构建环境：安装 JDK 17、Android SDK（platform 36、build-tools）、Gradle、Go 1.26.x、NDK r28c；Windows 7 本机不满足时改用 GitHub Actions（Linux runner）或新机器。
- [ ] 初始化 `lclash` 仓库（Gradle Kotlin DSL、空 Compose 工程、`.gitignore` 排除 keystore/本地配置）；**不修改** `FlClash-0.8.95` 原目录。
- [ ] 编写核心构建脚本：拉取 mihomo 固定提交 → 应用 `trojan-notls.patch`、`trojan-xhttp.patch`、`anytls-fix.patch` → 输出 `libclash.so`（arm64-v8a 起步）与头文件；在 CI 验证产物存在且可被 JNI 加载。
- [ ] 验收：空 Compose 工程可出 APK；`libclash.so` 构建成功并被 `System.loadLibrary` 加载，`getIsInit` 类调用有响应。

### P1 核心桥接与 VPN 服务打通（4–6 天）

- [ ] 移植 `core/*.go`（保持方法集与事件协议，模块/包名改名）；移植 `core.cpp`/`Core.kt` 并更新 JNI 符号。
- [ ] Kotlin `CoreBridge`：协程 `suspend fun invoke(method, args)`、事件 `Flow`、流量/内存直接 JNI；错误与超时封装。
- [ ] 移植 `:service`：`VpnService`（TUN、路由、DNS、MTU、访问控制、`setHttpProxy`、`protect`、`getConnectionOwnerUid` 解析）、`ProxyService`、通知模块、网络观察、挂起模块。
- [ ] 移植生命周期：`ServiceState` 四态与请求收敛、`ServiceController` 绑定超时、Always-on 恢复、`VPN_REVOKED`、通知/广播/磁贴/QuickAction 入口；改为 Kotlin 直接调用。
- [ ] 最小验证界面：选择配置文件 → 申请 VPN 权限 → 启动 → 显示核心状态/延迟/流量 → 停止；验证访问控制白/黑名单与 DNS 劫持。
- [ ] 验收：真机（或模拟器）上 TUN 模式与仅代理模式均可启停；切后台/杀 UI 后服务按设计存活或被系统收回；Always-on 重启可恢复；无崩溃。

### P2 数据层与配置流水线（6–10 天）

- [ ] Room 数据库 6 表（对齐 Drift v2 schema）与 DAO；DataStore 设置模型。
- [ ] 领域模型：Profiles、Proxy/ProxyGroup、Rule、Provider、Connections、Logs、Traffic、Delay、VpnOptions 等（对照 `lib/models`）。
- [ ] 配置生成：原始订阅 YAML 解析（SnakeYAML）→ 元数据统计 → 覆写合并（自定义代理/策略组/规则/Providers/图标）→ 规则关联与禁用 → 工作配置写出 → 调用核心 `setupConfig/updateConfig`。
- [ ] JS 脚本覆写：QuickJS Android 绑定，执行 `main(config)` 并回传对象；与 FlClash 相同脚本样例做对照测试。
- [ ] 订阅管理：URL/文件/剪贴板/QR 导入、更新、自动更新（JobScheduler/WorkManager）、User-Agent 等请求头、失败重试；外部 Provider 更新。
- [ ] 备份恢复：本地 zip 导出/导入；WebDAV 客户端（PROPFIND/GET/PUT/MKCOL/DELETE、密码加密存储）。
- [ ] GEO 资源管理：内置或下载、版本/更新、`updateGeoData` 对接。
- [ ] 单元测试：配置合并、规则去重/映射、覆写、脚本、YAML 校验、导入导出；以 FlClash 行为为基准做对照用例。
- [ ] 验收：导入真实订阅 → 生成配置 → 核心校验通过 → 启动可用；覆写/脚本行为与 FlClash 样例一致。

### P3 核心界面（Compose）（10–15 天）

- [ ] 设计系统：Material 3 主题、深浅色、动态取色（Android 12+）、配色方案、字体、通用组件（卡片、开关、输入框、底部/顶部栏、提示）。
- [ ] 导航骨架：底部导航（仪表盘/代理/配置/连接/设置）+ 二级页面；设置搜索。
- [ ] 仪表盘：启动/停止按钮（带动画与状态）、当前配置、出站模式、流量图/网速、内存、快捷开关、网络检测（内网/出口 IP）、收藏节点、核心状态按钮。
- [ ] 配置（Profiles）：列表、添加（URL/文件/QR/剪贴板）、编辑、自动更新、切换、删除/排序、预览。
- [ ] 节点管理：节点列表（搜索/筛选/虚拟滚动）、延迟测试与结果呈现、收藏、节点编辑（协议参数、WS Host/Path 等）、YAML 编辑器（至少查看/编辑/校验/格式化）、DNS 检查。
- [ ] 代理页：策略组 Tab、节点卡片、延迟测试、选择、Provider 管理（刷新/更新）。
- [ ] 连接页：活动连接/请求记录、排序、关闭单条/全部、重置；日志页（实时流、过滤/清空）。
- [ ] 设置页：通用、网络/VPN（TUN 选项、栈、DNS 劫持、访问控制）、DNS、规则、脚本、按需连接、高级、资源、主题、关于、访问控制（应用列表）。
- [ ] 验收：日常使用闭环（导入订阅 → 选节点 → 启动 → 看流量/连接/日志 → 切节点 → 停止）；主要页面与 FlClash 功能对齐。

### P4 高级功能对齐（8–12 天）

- [ ] 覆写管理界面：自定义代理、策略组、规则、Provider、图标、脚本编辑器；标准覆写 YAML。
- [ ] 规则管理：全局/配置/自定义规则、启用禁用、排序、匹配验证；`ProfileRuleLinks` 映射。
- [ ] 按需连接（Wi-Fi SSID 条件）、通知栏快捷操作、磁贴状态同步、常驻通知自定义。
- [ ] 资源更新与外部 Provider 管理界面；GEO 按需下载交互。
- [ ] 二维码扫描页面；分享/剪贴板导入；`lclash://` / `clash://` 深链处理。
- [ ] 多语言（en/zh_CN/ja/ru）、空状态/错误提示、无障碍基础（contentDescription、触控尺寸）。
- [ ] 兼容导入 FlClash 数据（可选）。
- [ ] 验收：与 FlClash 逐项对照表全部勾选或明确标注“不支持（原因）”。

### P5 优化、测试与发布（4–6 天）

- [ ] 性能：Baseline Profile、R8 full mode、Resource shrink、启动分析（Macrobenchmark/Perfetto）、帧率与内存对比、修复卡顿。
- [ ] 体积：逐项核对 APK 内容（`analyze`/解包清单），裁剪未用资源与依赖；评估 GEO 按需方案的最终形态；产出 per-ABI APK/AAB。
- [ ] 稳定性：Android 8/10/12/14/16 多版本验证（与 minSdk/targetSdk 对应）；常驻/切换网络（Wi-Fi↔蜂窝）/熄屏/后台/杀进程/低内存；核心崩溃恢复。
- [ ] 安全：确认无敏感信息落日志/备份；WebDAV 密码与备份加密；不导出不必要组件；广播权限保护；Release 签名（keystore 不入库）。
- [ ] 发布流水线：GitHub Actions（Linux）构建核心 + Gradle 出包 + 测试 + 发布；GPL-3.0 源码与许可随发布提供。
- [ ] 文档：README、功能对照表、已知差异、构建说明。
- [ ] 验收：与基线对比报告（体积/启动/内存/CPU），目标表逐项判定。

### 里程碑

| 里程碑 | 内容 | 对应阶段 |
|---|---|---|
| M0 | 决策完成、环境可用、基线数据、空工程可出包 | P0 |
| M1 | 核心 .so 加载，VPN 可启停（最小界面） | P1 |
| M2 | 真实订阅可导入、生成配置、启动连接 | P2 |
| M3 | 日常功能 UI 完整（v0.1 内测） | P3 |
| M4 | 高级功能对齐（v0.5 公测） | P4 |
| M5 | 优化达标、发布版（v1.0） | P5 |

---

## 7. 风险与缓解

| 风险 | 说明 | 缓解 |
|---|---|---|
| 构建环境缺失 | 本机无 JDK/SDK/Gradle/Go/NDK/Flutter，且为 Windows 7；Android 构建工具链对 Win7 支持很差 | 优先 GitHub Actions（ubuntu-latest）或新机器/容器；核心 `.so` 作为 CI 产物缓存，不要求本机构建 |
| 核心子模块缺失 | `core/Clash.Meta` 为空，需从 `chen08209/Clash.Meta` 拉取指定提交并应用 3 个补丁 | 按官方 workflow 固定提交与补丁；记录 SHA256；先验证可编译再进入 P1 |
| 功能面广度 | 覆写/脚本/规则/节点编辑/按需连接细节多，容易“看起来能跑、边界不一致” | 以 FlClash 为行为基准写对照用例；P4 做逐项对照表并标明“不支持” |
| JS 脚本兼容 | QuickJS 绑定、脚本沙箱/超时、`main(config)` 返回值与异常表现需对齐 | 先用真实脚本样例打通；限制脚本执行超时；失败时回退原配置并提示 |
| 性能收益不及预期 | 若 GEO 仍内置且核心体积大，APK 下降有限；核心数据面开销不归 UI 层管 | 先测后设目标；把“UI 体积/启动/RSS”和“核心数据面”分开报告；重点做 GEO 按需 |
| 系统行为变化 | Android 14–16 前台服务/VPN/通知权限收紧、16 KB page size、目标 SDK 36 | 沿用原 manifest 声明并真机回归；核心与原生库验证 16 KB page 对齐（NDK r28 默认支持） |
| 许可与合规 | FlClash/mihomo 为 GPL-3.0，衍生作品需开源并保留声明；应用名/图标避免侵权 | 仓库保留 LICENSE 与来源说明；发布时提供对应源码 |
| 应用商店政策 | VPN 应用、`QUERY_ALL_PACKAGES`、`MANAGE_EXTERNAL_STORAGE` 有审核限制 | 首发走 GitHub Release；如需上架再收敛权限（如 SAF 替换存储权限） |

---

## 8. 需要确认的决策（已于 2026-12-24 全部确认，结论见 `docs/decisions.md`）

> 已确认：`com.lclash.app`；minSdk 26 / targetSdk 36；仅 arm64-v8a；GEO 精简内置 + 其余按需下载；三项核心补丁全保留；严格复刻 FlClash 信息架构；兼容 `clash://`、`clashmeta://` 与新增 `lclash://`；JS 脚本覆写首版必须支持；支持从 FlClash 导入；GitHub Actions 构建/签名/发布。实现细化：数据层改用 Android 内置 SQLite（不引入 Room/KSP）。

1. **应用包名 / applicationId**：如 `com.lclash.app`、`io.github.<owner>.lclash`？
2. **minSdk**：保持 23（Android 6）还是提高到 26（Android 8，减少兼容分支）？compileSdk/targetSdk 建议 36 对齐原项目。
3. **ABI**：仅 `arm64-v8a`，还是同时出 `armeabi-v7a`/`x86_64`？
4. **GEO 资源策略**：内置完整（离线友好，体积大）/ 内置精简 + 其余按需下载 / 完全按需下载（最小体积，首次需联网）？
5. **核心补丁**：是否必须保留 `trojan-notls`、`trojan-xhttp`、`anytls-fix` 三项（影响可用的 Trojan/AnyTLS 变体，建议保留）。
6. **UI 方向**：严格复刻 FlClash 的信息架构与 Material You 风格，还是借机重做视觉？是否保留底部 5 Tab 结构？
7. **深链与外部 action**：只保留 `lclash://install-config`，还是同时兼容 `clash://` / `clashmeta://` 及旧版广播 action（应用改名后旧 action 需按新包名定义）？
8. **JS 脚本覆写**：必须完全兼容 FlClash `main(config)` 脚本（决定引入 QuickJS 绑定），还是首版可推迟？
9. **签名/发布**：GitHub Actions 自动构建 + Release？签名密钥由你提供 Secrets。
10. **兼容导入**：是否需要从 FlClash 导入配置/设置/备份？

---

## 9. 下一步

按顺序建议：

1. 你确认 §8 的决策（至少 1、2、3、4、6）。
2. 我搭建 `lclash` 纯原生工程骨架（Gradle 版本目录 + `:app`/`:core`/`:service` + 最小 Compose 界面）与核心构建脚本/CI，先产出可安装的 M0 APK 和可加载的 `libclash.so`。
3. 随后按 P1 → P5 推进，每个阶段以可验证里程碑收尾。

> 备注：`FlClash-0.8.95` 目录保持只读参考，所有改动只发生在 `lclash`。

---

## 10. 执行记录

### 2026-12-25 · P0 脚手架（进行中）

已完成：

- 原生 Gradle 工程骨架：`:app`（Compose + Material 3）、`:core`（JNI + CMake + Go 核心产物位置）、`:service`（空模块，P1 迁入）；Gradle 8.14.3 wrapper、AGP 8.13.2、Kotlin 2.2.21。
- `:core` 核心桥接：移植 FlClash 的 `Core.kt`、`InvokeInterface`、`TunInterface`、`core.cpp`、`jni_helper.*`、`CMakeLists.txt`，包名与 JNI 符号改为 `com.lclash.core`；新增 `CoreBridge`（协程封装 `getIsInit` 探测）。
- `core-go/`：从 FlClash 拷贝 Go 包装层源码（16 个文件），`patches/` 拷贝三项补丁。
- `scripts/build-core.sh`：拉取 mihomo 固定提交、应用补丁、用 NDK clang 交叉编译 `libclash.so` 并复制头文件。
- CI：`.github/workflows/build.yml`（核心 arm64 → 放置产物 → debug APK）、`.github/workflows/release.yml`（Secrets 签名 + tag 发布 Release）。
- 文档：`docs/decisions.md`、`README.md`。

未完成 / 待验证（受本机环境限制：无 JDK / Android SDK / NDK / Go 1.26 / Flutter）：

- [ ] 推送仓库并运行 GitHub Actions，确认 `libclash.so` 与 `:app:assembleDebug` 首次构建通过。
- [ ] 用真机安装 debug APK，确认首页显示“原生库已加载，isInit=…”。
- [ ] 测 FlClash 基线并写入 `docs/baseline.md`。
- [ ] 下一步进入 P1（VpnService 与生命周期移植）。

### 2026-12-25 · P1–P5 实现、CI 验证与发布准备

已完成（已提交并推送至 `liuzifi/lclash` `main`）：

- **P1**：`:service` 原生服务层（`VpnService`、`ProxyService`、`GlobalState`、`ServiceConfig`、通知/网络观察/挂起模块、模型）；`:app` 的 `ServiceController`（Mutex 串行状态机、`quickSetup`、`start/stop/reloadConfig`、请求收敛）、`LclashApplication`、`CoreEvents`、`ServiceBroadcastReceiver`、`QuickActionActivity`（START/STOP/TOGGLE）、`TileService`、`MainActivity`（深链 + Compose 入口）、Manifest 与主题。
- **P2**：SQLite 六表 `LclashDatabase`（`profiles`/`proxy_groups`/`rules`/`profile_rule_mapping`/`scripts`/`icon_records`）、`SettingsStore`、`Models`、`Repository`（订阅导入/更新、配置流水线、备份/恢复、WebDAV、导入导出、`validateConfig`）、`ConfigPipeline`（SnakeYAML）、`JsOverrideEngine`（QuickJS 反射调用，`main(config)`）、`Network`（`HttpURLConnection` 重定向/超时）、`GeoResourceManager`（内置 GEOIP/GEOSITE + 按需下载 ASN/GEOIP.metadb）、`JsonUtils`。
- **P3**：Material 3 主题（动态取色/深浅色）、5 Tab 导航与二级路由、`I18n`（zh/en）、通用组件；仪表盘、代理（分组/切换/测速）、配置（URL/YAML/剪贴板/文件/图片二维码导入、更新、脚本绑定、删除）、连接（实时轮询/单条断开/关闭全部/重置）、设置（外观/语言、网络与 VPN、访问控制、GEO、备份恢复与 WebDAV、脚本、规则、日志、关于）、规则/脚本/访问控制/日志子页。
- **P4**：规则与脚本管理界面、深链（`clash://`、`clashmeta://`、`flclash://`、`lclash://`、`install-config`）、二维码生成与图片识别（zxing）、磁贴/QuickAction/常驻通知、访问控制应用选择、设置页自动更新轮询（前台 60s）。
- **P5**：R8（full mode）+ `shrinkResources`，`proguard-rules.pro` 补充 QuickJS/SnakeYAML/native 保留规则；先以 `useLegacyPackaging = false` 产出 86.81MB Release APK，随后改为 `true` 压缩包内 `.so`，Release APK 降至 **46.05MB**（与 FlClash 一致）；CI 增加 Go 模块/编译缓存；仓库 Secrets 配置 4 项签名参数（PKCS12 keystore 不入库）；`release.yml` 校验并产出签名 Release APK；新增 `LICENSE`（GPL-3.0）、完善 `README.md`。

CI 与产物验证（GitHub Actions，ubuntu-latest）：

| 运行 | 提交 | 结果 | 产物 |
|---|---|---|---|
| `build.yml` #51687898545 | `7112696` | core success + app(debug) success | `lclash-debug-apk` |
| `release.yml` #51689329559 | `510430c` | core success + app(release) success | `lclash-release-apk`（artifact 28.33MB，APK 86.81MB，v2 签名证书 `CN=Lclash`，指纹 `7F:9E:B3:DC:85:A2:2A:46:E9:37:DC:71:F2:6E:06:DB:44:BF:07:FF:E6:FB:9A:6E:82:61:81:B4:A6:AA:76:1D`） |
| `build.yml` #51689319233 | `510430c` | core success + app(debug) success | `lclash-debug-apk`（APK 103.23MB，libclash.so 未压缩） |
| `release.yml` #51690048084 | `1782473` | core success + app(release) success | `lclash-release-apk`（artifact 27.74MB，APK **46.05MB**，`useLegacyPackaging = true` 后 `libclash.so` 在包内压缩为 20.51MB） |

APK 组成（解包实测）：`lib/arm64-v8a/libclash.so` 60.77MB（包内压缩后 20.51MB）、`assets/data/GEOIP.dat` 19.56MB（`noCompress` 原样存储）、`assets/data/GEOSITE.dat` 4.23MB、`classes.dex` 2.72MB（压缩后 1.32MB）、`lib/arm64-v8a/libquickjs.so` 0.81MB（压缩后 0.35MB）、`libcore.so` 0.01MB。`release` 包 R8 后仅保留 `arm64-v8a` 一个 ABI 的 native 库。

体积对比（仅作参考，非同等条件）：本版 Release APK 46.05MB；FlClash GitHub Release `v0.9.5` 的 `arm64` APK 为 58.27MB（`v0.9.7` 为 47.58MB），参考目录 `FlClash-0.8.95` 未附 APK，未做同版本对比。启动耗时/内存/CPU 数据待在真机测 FlClash 基线后补齐。

待真机/后续验证（当前环境无 Android 设备/模拟器，未做实机运行验证）：

- [ ] 真机安装 debug/release APK：首次启动、导入真实订阅、启动 VPN（TUN Mixed/gVisor）、切节点、测速、连接页、日志、停止。
- [ ] 深链（`clash://install-config` 等）、QuickAction、磁贴、常驻通知、Always-on、杀进程/重启恢复。
- [ ] 访问控制白/黑名单、DNS 劫持、系统 HTTP 代理、IPv6、绕过 VPN。
- [ ] JS 脚本覆写真实样例、FlClash 导出备份/配置迁移实测。
- [ ] P5 性能项：Baseline Profile 生成与 Macrobenchmark/Perfetto 启动/帧率/内存/CPU 对比、Android 8/10/12/14/16 稳定性矩阵（`docs/baseline.md` 尚未产出）。
- [ ] 安全复核：日志/备份脱敏、广播权限导出范围（`ServiceBroadcastReceiver` 当前包内广播）、WebDAV 密码本地存储加密方案。
- [x] 推送 `v*` tag 触发正式 GitHub Release：`v0.2.0` → release run #51690849596（core + release app 均 success），已发布 https://github.com/liuzifi/lclash/releases/tag/v0.2.0 ，附件 `app-release.apk` 46.05MB（`CN=Lclash` 签名，v2 scheme）；同提交 `build.yml` run #51690836820 亦通过。

差异说明：自动更新为应用内前台轮询（未使用 WorkManager/JobScheduler）；二维码为图片识别（未接相机）；Provider/图标/按需连接（SSID）/DNS/覆写可视化等高级子功能首版未提供独立界面；详见 `README.md`「与 FlClash 的已知差异 / 限制」。

