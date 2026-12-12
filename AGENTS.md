# 模板工程约束

- Android 应用由 `:app` 构建。三个 `modules/` 子模块和 OxygenX 快照提供 UI 风格与玻璃组件，为固定版本依赖。
- 使用 Kotlin、Jetpack Compose、Navigation 3 和 JDK 21。新业务页面放在 `io.legado.app.feature` 下，由主导航注册。
- 通过 `AppScaffold` 和 `AppTheme` 提供组件风格、系统栏内边距和液态玻璃取样。采样图层只覆盖内容，读取该图层的控件放在它的外部。
- 外观读写走 `AppShellSettingsGateway`、`ThemeSettingsGateway` 和 `ThemePackageSettingsGateway`。UI 使用响应式状态和意图，不直接访问持久化数据。
- 验证命令为 `python scripts/prepare-ui-forks.py --check`、`gradlew :app:assembleDebug` 和 `git diff --check`。导航、不同风格及玻璃需要设备或模拟器验证。
