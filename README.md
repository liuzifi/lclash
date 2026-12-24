# Lclash

Android 原生（Kotlin + Jetpack Compose）Clash 客户端，基于 [FlClash](https://github.com/chen08209/FlClash) 的信息架构与 mihomo（Clash.Meta）核心复刻，仅支持 Android（arm64-v8a，Android 8.0+）。

- 可行性分析与完整计划：[docs/feasibility-and-plan.md](docs/feasibility-and-plan.md)
- 已确认决策：[docs/decisions.md](docs/decisions.md)

## 工程结构

```
app/        应用层：Compose UI、业务、数据
core/       核心桥接：JNI（C++）+ libclash.so（Go c-shared，构建产物不入库）
core-go/    Go 包装层（mihomo 子模块由脚本拉取）
patches/    mihomo 补丁（trojan-notls / trojan-xhttp / anytls-fix）
service/    VpnService / 生命周期（P1 迁入）
scripts/    build-core.sh：编译 libclash.so
```

## 构建

核心 `.so` 需要 Go 1.26.x + Android NDK r28c；建议直接使用 GitHub Actions（`.github/workflows/build.yml`）。

本地（Linux/macOS）：

```bash
export ANDROID_NDK_ROOT=/path/to/android-ndk-r28c
bash scripts/build-core.sh
./gradlew :app:assembleDebug
```

## 发布签名

在仓库 Secrets 配置 `LCLASH_KEYSTORE_BASE64`、`LCLASH_STORE_PASSWORD`、`LCLASH_KEY_ALIAS`、`LCLASH_KEY_PASSWORD`，推送 `v*` tag 触发 `.github/workflows/release.yml`。未配置时 Release 包使用 debug 签名，仅供测试。
