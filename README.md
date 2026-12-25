# Lclash

Android 原生（Kotlin + Jetpack Compose + Material 3）Clash 客户端，基于 [FlClash](https://github.com/chen08209/FlClash) 的信息架构与 [mihomo（Clash.Meta）](https://github.com/MetaCubeX/mihomo) 核心复刻。仅支持 `arm64-v8a`，最低 Android 8.0（API 26），目标 API 36。

- 可行性分析与完整计划：[docs/feasibility-and-plan.md](docs/feasibility-and-plan.md)
- 已确认决策：[docs/decisions.md](docs/decisions.md)

## 功能

- **5 Tab 信息架构**（与 FlClash 一致）：仪表盘 / 代理 / 配置 / 连接 / 设置，Material You 动态配色，浅色/深色/跟随系统，简体中文 / English。
- **VPN 与核心生命周期**：`VpnService`（`specialUse` 前台服务）+ `libclash.so`（Go c-shared，mihomo 固定提交 `8dcfec7`，保留 `trojan-notls` / `trojan-xhttp` / `anytls-fix` 三项补丁）；支持 TUN（Mixed / System / gVisor 栈）、IPv4/IPv6、DNS 劫持、局域网共享、绕过 VPN、系统 HTTP 代理（Android 10+）。
- **配置管理**：订阅 URL / 本地 YAML / 剪贴板 / 文件 / 图片二维码导入，手动与自动更新、流量与到期信息解析、编辑、切换、删除；配置经「JS 覆写脚本 → 内置设置 → 自定义规则」流水线生成最终 YAML（与 FlClash 的 task 流水线一致）。
- **订阅 User-Agent**：设置页内置默认（Lclash 风格）、FlClash 风格、`clash-verge/v2.4.2`、`ClashforWindows/0.19.23`、`clash.meta` 与自定义（上限 512 字符）选项；同时通过配置字段 `global-ua` 注入核心。
- **JS 脚本覆写**：基于 QuickJS（`app.cash.quickjs`，arm64-v8a），遵循 FlClash 的 `function main(config) { ... return config; }` 约定，脚本管理页支持新建/编辑/删除并绑定到配置。
- **规则覆写**：为当前配置添加自定义规则（`no-resolve`、`src` 标记），插入规则列表最前，修改后自动重载核心。
- **核心配置与 DNS**：日志等级、统一延迟、TCP 并发、保活间隔、自定义 Hosts 与绕过域名；独立 DNS 设置页支持覆写开关、enable / IPv6 / HTTP3、use-hosts / system-hosts、respect-rules、fake-ip / redir-host、Fake-IP 地址段与过滤列表、nameserver / default-nameserver / fallback / proxy-server-nameserver 列表及「追加系统 DNS（`system://`）」，对应 FlClash 高级配置 → DNS。
- **外部 Provider**：读取并展示配置中的 proxy-providers / rule-providers（类型、条目数、更新时间、订阅流量），支持单个或全部远程更新。
- **代理**：读取 `getProxies` 分组与节点，点击切换（`changeProxy`），分组测速（`asyncTestDelay`），实时延迟显示。
- **连接**：轮询 `getConnections` 展示实时连接（目标、来源、规则、代理链、上下行、时长），支持单条断开（`closeConnection`）、关闭全部（`closeConnections`）与重置（`resetConnections`）。
- **访问控制**：`acceptSelected` / `rejectSelected` 两种模式，应用列表搜索多选，写入 `VpnOptions.accessControlProps`。
- **外部入口**：`clash://`、`clashmeta://`、`flclash://`、`lclash://` 深链（`install-config`），快速设置磁贴（START / STOP / TOGGLE），常驻通知与通知栏「停止」动作，支持系统 Always-on VPN。
- **GEO 资源**：APK 仅内置必需的 `GEOIP.dat` 与 `GEOSITE.dat`；`ASN.mmdb`、`GEOIP.metadb` 在设置页或启动时按需下载，可配置下载源。
- **备份与恢复**：导出/导入 ZIP 备份（配置、脚本、规则、设置；不包含 WebDAV 密码），支持本地文件与 WebDAV；每次恢复前自动保留一份撤销备份，可在设置页「撤销上次恢复」一键回退；ZIP 内的 YAML 配置可批量导入（可迁移 FlClash 导出的配置/订阅文件，FlClash 备份格式兼容性待真机实测）。
- **运行日志**：实时监听核心日志并支持清空。

## 工程结构

```
app/        应用层：Compose UI、业务仓库、数据层（SQLiteOpenHelper 六表）、服务控制
core/       核心桥接：JNI（C++）+ libclash.so（Go c-shared，构建产物不入库）
core-go/    Go 包装层（Clash.Meta 源码由脚本按固定提交拉取并打补丁）
patches/    mihomo 补丁（trojan-notls / trojan-xhttp / anytls-fix）
service/    VpnService、通知、网络监听等生命周期模块
scripts/    build-core.sh：编译 libclash.so
```

## 构建

核心 `.so` 需要 Go 1.26.4 + Android NDK r28c；完整 APK 需要 JDK 17、Android SDK 36。推荐直接使用 GitHub Actions：

- `.github/workflows/build.yml`：push / PR 时构建 `libclash.so`（带 Go 模块与编译缓存）并产出 debug APK（artifact `lclash-debug-apk`）。
- `.github/workflows/release.yml`：`v*` tag 或手动触发时产出 Release APK（R8 + 资源收缩）并发布 GitHub Release。

CI 实测 Release APK 约 46MB（仅 `arm64-v8a`，原生库压缩存储，内置 GEOIP/GEOSITE）；debug APK 体积略大（未做 R8 收缩）。

本地（Linux/macOS）：

```bash
export ANDROID_NDK_ROOT=/path/to/android-ndk-r28c
bash scripts/build-core.sh
./gradlew :app:assembleDebug
```

> 说明：`scripts/build-core.sh` 会把本机 `llvm-strip` 处理后的 `libclash.so` 放到 `core/src/main/jniLibs/arm64-v8a/` 并生成头文件；这些产物不入库，由 CI 的 `core` job 上传为 `native-arm64-v8a` 供 `app` job 使用。

## 发布签名

在仓库 Actions Secrets 配置（已配置）：

| Secret | 说明 |
|---|---|
| `LCLASH_KEYSTORE_BASE64` | PKCS12 keystore 的 base64 |
| `LCLASH_STORE_PASSWORD` | keystore 口令 |
| `LCLASH_KEY_ALIAS` | 密钥别名（`lclash`） |
| `LCLASH_KEY_PASSWORD` | 密钥口令（PKCS12 与 store 口令一致） |

推送 `v*` tag 触发 release workflow；也可在 Actions 页手动 `workflow_dispatch`。未配置 Secrets 时 Release 包回退 debug 签名，仅供测试。**keystore 不入库**，仅保存在 GitHub Secrets 中，请自行做好离线备份。

## 深链

```
clash://install-config?url=<订阅地址>&name=<可选名称>
clashmeta://install-config?url=...
flclash://install-config?url=...
lclash://install-config?url=...
```

也支持 `http(s)` 链接与 `?link=` / `?config=` 参数形式，详见 `app/src/main/java/com/lclash/app/MainActivity.kt`。

## 与 FlClash 的已知差异 / 限制

- 仅提供 Android 平台与 `arm64-v8a` 单一 ABI；不包含桌面端（Windows/macOS/Linux）。
- 数据层使用 Android 内置 SQLite（`SQLiteOpenHelper` 手写 DAO），未使用 Room/KSP；表结构对齐 FlClash 六表，但备份导入只保证配置/脚本/规则/设置的迁移。
- 界面为 Compose 原生重写，信息架构与操作流程对齐 FlClash，但并非逐像素复刻；二维码导入为「从图片识别」（zxing），未集成相机扫码。
- 订阅/规则/脚本等异步操作均通过核心 `CoreBridge` 调用；核心未启动时仅部分功能可用（启动后自动重载配置）。
- 未在真机完成 Macrobenchmark / Baseline Profile、稳定性矩阵（多版本 Android、后台/杀进程/网络切换）与 FlClash 性能对比实测，详见 `docs/feasibility-and-plan.md` §10。

## 许可证

本项目以 [GPL-3.0](LICENSE) 发布。mihomo（Clash.Meta）、FlClash 均为 GPL-3.0 项目；QuickJS Android 绑定（`app.cash.quickjs`）、SnakeYAML、ZXing 等第三方组件遵循各自许可证。
