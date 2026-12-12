# ZeroTierOne-MD3E

基于 **Kotlin**、**Jetpack Compose** 与 **Material Design 3 Expressive (MD3E)** 打造的现代化 ZeroTier One Android 客户端（`v1.0.0`），内置 ZeroTier 原生 C++ 内核（`v1.12.2`）与 L2/L3 虚拟以太网 VPN 隧道，支持五套实时切换 UI 风格与控制中心多网络一键热切换。

## 主要特性

- **完整 ZeroTier One 客户端功能**：
  - 原生 C++ 内核（`libZeroTierOneJNI.so`，兼容 16KB 页对齐），支持 `arm64-v8a`、`armeabi-v7a`、`x86_64` 分架构分发（单包仅 5.1–5.7 MB）。
  - 网络加入/删除、实时网络遥测（分配 IP、虚拟 MAC、MTU/广播/桥接、托管路由表、下发 DNS）、全局默认路由（`Route via ZeroTier`）与自定义 IPv4/IPv6 DNS。
  - 在线节点（Peers）角色筛选与路径/延迟监控、Moon 手动 Orbit 及 `.moon` 文件导入、自定义 Planet 本地导入与 URL 下载。
- **控制中心多网络快捷开关**：
  - 支持最多 8 个独立系统控制中心（Quick Settings）磁贴槽位，可自定义显示名称；在网络 A 已连接时点击网络 B 的磁贴可自动断开 A 并无缝切换至 B。
- **现代化视觉与多端适配**：
  - 支持 **Material 3 Expressive / Miuix / Mochi / COUI / OxygenX** 五套实时切换 UI 风格，支持莫奈系统动态取色、自定义种子色、纯黑模式、液态玻璃悬浮底栏与渐进式模糊顶栏。
  - 适配平板横屏侧边导航栏与双栏主从详情布局。
  - 全新 Material You 风格自适应软件图标（支持 Android 13+ 动态主题单色图标）。
- **后台防误清与国际化**：
  - 支持在最近任务列表中隐藏后台卡片（防止误滑清除后台）及一键跳转系统后台保活/电池优化设置。
  - 完整支持 **简体中文 / 繁體中文 / English / 跟随系统** 实时切换（对接 Android 13+ 系统每应用语言设置）。

## 构建说明

### 环境要求
- JDK 21
- Android SDK Platform 37.2（UI 子模块依赖 SDK 36 / 37）与 NDK `28.2.13676358`、CMake `3.22.1`
- Python 3.11+

### 获取源码（含 ZeroTierOne 子模块）

```bash
git clone --recurse-submodules https://github.com/weskongxing/ZeroTierOne-MD3E.git
cd ZeroTierOne-MD3E
```

### 准备内置 UI 依赖并构建分架构 Release APK

```powershell
python scripts/prepare-ui-forks.py --check
python scripts/prepare-ui-forks.py
.\gradlew.bat :app:assembleRelease
```

分架构安装包输出至 `app/build/outputs/apk/release/`：
- `app-arm64-v8a-release.apk`（主流 64 位 ARM 手机/平板）
- `app-armeabi-v7a-release.apk`（32 位 ARM 设备）
- `app-x86_64-release.apk`（x86_64 模拟器/平板）

## 开源与致谢

- 原生核心基于 [ZeroTierOne](https://github.com/zerotier/ZeroTierOne) 及 [kaaass/ZeroTierOne](https://github.com/kaaass/ZeroTierOne)（`jni/1.12.2`）。
- 界面架构与多风格组件体系基于 [Legado with MD3](https://github.com/HapeLee/legado-with-MD3) 与 [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)。
- 本项目遵循 [GPL-3.0 许可](LICENSE)。
