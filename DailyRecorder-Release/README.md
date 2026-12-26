# 每日记录 · 发行版


回归测试：

- `BackupRoutePreservationTest`：导入含 `.route` 的备份后再次导出，逐字节比较。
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
> `IllegalAccessError`，因此发行版的 release 构建保持未启用该压缩。移除 MapLibre
> 后 APK 仍只有约 5.6 MB。

根目录的 `DailyRecorder-1.0-release.apk` 是本工程构建出的安装包副本。
