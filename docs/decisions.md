# 已确认决策

日期：2026-12-24

| 编号 | 决策 | 结论 |
|---|---|---|
| 1 | 包名 | `com.lclash.app`（debug 后缀 `.debug`）；核心模块 `com.lclash.core`，服务模块 `com.lclash.service` |
| 2 | SDK | minSdk 26（Android 8.0），targetSdk / compileSdk 36 |
| 3 | ABI | 仅 `arm64-v8a` |
| 4 | GEO 资源 | 精简内置（核心必需的 GEOIP/GEOSITE）+ 其余（ASN.mmdb、GEOIP.metadb 等）按需下载；P2 实现并实测 |
| 5 | 核心补丁 | 三项全保留：`trojan-notls.patch`、`trojan-xhttp.patch`、`anytls-fix.patch`，mihomo 固定提交 `8dcfec767d84431cd2dad88b99ef3b1cd450547e` |
| 6 | UI 方向 | 严格复刻 FlClash 信息架构与 Material You 风格（5 Tab：仪表盘/代理/配置/连接/设置） |
| 7 | 深链与外部入口 | 兼容 `clash://install-config`、`clashmeta://install-config`，新增 `lclash://install-config`；保留 START/STOP/TOGGLE action、磁贴、常驻通知等入口 |
| 8 | JS 脚本覆写 | 首版必须支持（QuickJS），`main(config)` 语义对齐 FlClash |
| 9 | 导入与发布 | 支持从 FlClash 导入配置/备份；GitHub Actions 负责构建、签名与 Release；FlClash-0.8.95 目录仅作只读参考 |
| 10 | 数据层选型调整 | 不引入 Room/KSP，使用 Android 内置 SQLite（`SQLiteOpenHelper`）+ 手写 DAO，减少依赖与构建复杂度，表结构仍对齐 FlClash 六表 |

## 技术栈（P0 落地版本）

- Gradle 8.14.3、AGP 8.13.2、Kotlin 2.2.21、JDK 17
- Compose BOM 2025.10.01、Material 3、activity-compose 1.11.0、lifecycle 2.9.4
- core：C++ JNI（沿用 FlClash `core.cpp`/`jni_helper` 并改名）+ Go 核心 `libclash.so`（Go 1.26.4、NDK r28c、`-tags with_gvisor -ldflags "-w -s" -buildmode=c-shared`）
