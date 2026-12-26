# 每日记录 · 发行版

本目录是从上一级测试工程（调试版）复制出来的独立发行版工程。发行版与调试版保持
功能同步，只移除了 **足迹、抽签、自定义签文**（含自定义抽签逻辑及其提示文本）
三项功能。导入含这些数据的旧存档时，发行版不解析或展示它们，并会在再次导出时
把这些遗留文件与日记 `.tags` 中的 `checkin:` / `route:` 行原样保留。

回归测试：

- `DiaryTagPreservationTest`：`route:` / `checkin:` 标签作为不透明行读写后原样保留。

运行：

```bash
./gradlew :app:testDebugUnitTest
```

## 构建安装包

```bash
./gradlew :app:assembleRelease
```

APK 输出位置：

```
app/build/outputs/apk/release/app-release.apk
```

发行版使用与测试版相同的 Android debug keystore 签名，包名与版本号也相同
（`com.example.dailyrecorder`，1.0）。因此可以直接覆盖安装现有测试版并保留数据；
测试版也可以再覆盖安装回来。若要上架应用商店，请替换为自己的正式签名。

> 说明：AGP 9 的 `optimization` 压缩在本工程上会触发 Kotlin 集合类的运行时
> `IllegalAccessError`，因此发行版的 release 构建保持未启用该压缩。
