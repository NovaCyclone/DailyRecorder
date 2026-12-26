# 每日记录 · 发行版（无抽签 / 无足迹 / 无座右铭）

本目录是通过“另存为”方式从上一级测试工程复制出来的独立发行版工程。发行版去掉
了抽签、足迹与座右铭；上一级 `DailyRecorder` 测试工程保留抽签与足迹，座右铭也已
按相同方式删除。Android Studio 中继续打开上一级工程即可使用测试版。

## 本版移除的功能

- **抽签**
  - 主页工具栏的抽签入口
  - 日历中的签文卡片
  - 设置中的“自定义抽签 / 自定义逻辑”入口及相关页面
  - 签文的读取、写入与抽签条件逻辑
- **足迹**
  - 主页的“足迹”入口与地图页
  - 路线详情、打卡点编辑、足迹列表
  - MapLibre 依赖、原生库与地图样式加载
  - 网络、定位权限
  - 日记中的“添加足迹 / 打卡点”入口，以及快捷日记中的路线模板
- **座右铭**
  - 设置中的“座右铭”入口与编辑页
  - 主页的座右铭卡片，以及内容、样式、对齐与字号设置
  - 主页布局中的座右铭区域与连线目标

## 路线数据的兼容处理

发行版可以导入带有路线的存档，并且**不读取、不解析、不修改**路线内容：

- 备份导入时，`checkins/` 下的所有文件（含 `.route`、打卡点 txt / place /
  location / 图片）都按字节原样落到应用数据目录。
- 应用内已没有任何读取、解析或保存 `.route` 文件的代码。
- 日记 `.tags` 中的 `checkin:` / `route:` 行会被当作不透明的原始行原样写回；
  它们不会显示在界面上，也不能新增。
- 再次导出备份时，`.route` 与日记 `.tags` 的内容逐字节保持不变。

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
