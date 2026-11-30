# 校园模拟定位（CampusMockGps）

面向 Android 定位功能开发测试的轻量 GPS 模拟工具。使用 Android 官方 Mock Location API，无需 Root。路线播放、围栏和文件操作支持离线运行。在线地图和 GitHub 更新检查由用户主动开启。

> 本项目仅用于定位功能的开发与测试。模拟位置始终带有 Android 系统的 mock 标记，本工具不隐藏该标记、不修改设备完整性状态，也不用于绕过第三方应用的反作弊或位置真实性验证。

## 已实现功能

- **三个武汉大学场地预设**：桂园操场、信息学部竹园田径场、医学部杏林田径场。边界坐标来自 OpenStreetMap 实地测绘数据（不是根据截图臆造），并附带自动拟合的参考闭合路线。
- **地理围栏**：多边形围栏，射线法 Point-in-Polygon 检测；开始前按 1 米间距逐点校验整条路线，越界则禁止启动并给出越界坐标。
- **路线系统**：
  - 在场地图上点击绘制闭合路线；
  - 输入中心、长/短半轴和方位角生成椭圆路线（本地米制平面采样，再换算 GPS，避免经纬度直接画椭圆造成的距离失真）；
  - 导入/导出 GPX 与 GeoJSON（GeoJSON 可携带围栏 + 路线）；
  - 手动编辑围栏顶点、标记“已现场校准”、一键恢复 OSM 预设。
- **模拟引擎**：将相同的路线坐标和时间写入 Android 的 GPS、Network 和系统融合定位（Android 12+）。设备安装了兼容的 Google Play 服务时，也会使用其融合定位模拟接口。
- **定位诊断**：开始模拟后，在「关于与更新 → 定位诊断」查看各来源的写入结果、实时回调和模拟标记。复制诊断报告会包含页面显示的坐标。
- **运动控制**：速度 1–12 km/h、顺/逆时针、循环次数（0 = 无限）、定位更新间隔（200 ms–5 s）、暂停、继续、停止。
- **传感器驱动（可选）**：读取手机自身的计步器（`TYPE_STEP_DETECTOR`），按真实步数沿路线前进，每步 0.7 米；设备没有计步器或未授予「身体活动」权限时自动回落到固定速度。
- **后台运行**：前台服务（`location` 类型）+ 通知栏暂停/继续/停止 + 部分唤醒锁；停止或服务销毁时立即移除测试提供器。
- **稳定性**：启动前校验 Mock Location 授权、围栏与路线；阻止重复启动；异常统一回传 UI；Android 14 定位前台服务权限处理。
- **界面**：Jetpack Compose + Material 3，默认深色、全中文；路线预览可在 **「离线示意」/「在线地图」** 间切换。在线模式使用 osmdroid + OpenStreetMap 栅格瓦片（可缓存），只有主动切换时才联网；离线模式完全不联网。
- **隐私**：核心功能不联网；只有手动检查更新时访问 GitHub Releases。无统计/广告 SDK；场地与设置仅存入本机 SharedPreferences。

## 构建

已验证的构建环境：

| 工具 | 版本 |
|---|---|
| JDK | 21.0.8 |
| Gradle | 8.11.1（项目内含 wrapper） |
| Android Gradle Plugin | 8.7.3 |
| Kotlin | 2.0.21 |
| Compose BOM | 2024.12.01 |
| compileSdk / targetSdk | 35 |
| minSdk | 29（Android 10） |

```bash
# Windows
gradlew.bat assembleDebug
gradlew.bat testDebugUnitTest
gradlew.bat lintDebug
```

`local.properties` 中的 `sdk.dir` 为构建机路径（`D:\Android\Sdk`），导入 Android Studio 后会自动改写。

关键依赖：地图使用 **osmdroid 6.1.20**（Apache-2.0）；在线底图瓦片来自 OpenStreetMap。

### 构建产物

```
app/build/outputs/apk/debug/app-debug.apk
```

- 当前源码版本为 1.5（versionCode 6），未发布；线上最新为 1.4（versionCode 5）。
- 签名：Android Debug 证书（仅用于测试安装，不用于上架）

已发布的安装包见 GitHub Releases：
https://github.com/breakzero39-arch/CampusMockGps/releases

`dist/` 保存本地 APK 副本。发行版安装包通过 GitHub Releases 分发。

## 安装与授权（OPPO Find X8 / ColorOS）

1. 将 `app-debug.apk` 传到手机并安装；如系统提示，允许“安装未知应用”。
   也可用 adb：`adb install -r app-debug.apk`。
2. 打开系统 **设置 → 关于本机 → 版本信息**，连续点按“版本号”7 次，启用开发者选项。
3. 打开 **设置 → 系统设置 → 开发者选项**，滚动到页面底部的 **「位置信息」** 分组 → **选择模拟位置信息应用** → **校园模拟定位**。
   ColorOS 的入口不在「调试」分组，而在页面底部的「位置信息」；部分版本名称略有差异。

   - **列表里没有本应用**：确认安装的是 **v1.1 或更高**。v1.0 没有在 Manifest 中声明 `ACCESS_MOCK_LOCATION`，不会出现在该列表里；安装后退出开发者选项再重新进入。v1.2+ 包含在线地图，v1.3 包含后台保活修复与“后台运行设置”按钮。
   - 在 Android 17 / ColorOS 上，`adb shell appops set com.campusmock android:mock_location allow` 会被系统拒绝（shell 缺少 `MANAGE_APP_OPS_MODES`），**不能**作为替代方案；请使用系统选择器。

4. 打开本应用，按提示授予定位权限与通知权限。Android 14+ 运行 `location` 类型前台服务必须持有定位权限。
5. 建议在 **应用设置 → 耗电管理** 中做两件事：
   - **完全允许后台行为**（会弹确认框，点“允许”）；
   - 允许自启动。
   实测 ColorOS 默认的“智能优化后台运行”会在切到后台约 6 秒后冻结本应用，导致 mock 位置停止更新；改为“完全允许后台行为”后，后台 20 秒以上仍持续注入。最近任务里也可以锁定本应用。应用首页的 **“后台运行设置”** 按钮可直接打开电池优化授权入口。
6. 返回应用，选择场地、设置速度/方向/圈数/间隔，点击“开始模拟”。

停止模拟后，应用会移除会话使用的 Android 测试提供器，并退出 Google Play 融合定位的模拟模式。诊断页会显示恢复失败的来源。

### 后台保活（ColorOS 实测）

| 设置 | 结果 |
|---|---|
| 默认“智能优化后台运行” | 切后台约 6 秒后冻结，`dumpsys location` 的 mock 时间戳停止，乐跑显示“GPS信号弱 / 0.00 公里” |
| 耗电管理 → 完全允许后台行为（已点“允许”） | 切后台 20 秒、再 4 秒，mock 时间戳持续前进 |

如果仍然被系统冻结，最可靠的做法是**分屏**：让“校园模拟定位”保持可见，乐跑放在另一半屏；这样应用不会被当作纯后台进程处理。

## 使用说明

- **场地**：下拉选择三个预设之一。标记“待现场校准”表示坐标来自 OSM 边界数据，尚未实地核对。
- **离线路线预览**：绿色为围栏，蓝色为路线，粉色为起点，橙色为当前位置；比例尺按真实米制计算。
- **在线地图**：在「路线预览」卡片切换到「在线地图」即可看到 OpenStreetMap 街道底图，支持双指缩放和拖动。瓦片缓存在应用私有目录，已浏览过的区域断网也能显示；只有切到在线模式时才会请求瓦片。在线底图 © OpenStreetMap contributors。
- **绘制路线**：在示意图上依次点击添加顶点（至少 3 个），首尾自动闭合；保存前会检查是否全部位于围栏内。
- **编辑围栏**：逐点编辑纬度/经度，可增删顶点、恢复 OSM 预设；在实地核对后勾选“已现场校准”。
- **生成椭圆**：填写中心经纬度、长/短半轴与长轴方位角；生成后立即执行围栏校验。
- **导入/导出**：支持 GPX（轨迹）与 GeoJSON（LineString 路线、Polygon 围栏）；文件读写通过系统文件选择器完成，应用不申请存储权限。
- **开始前检查**：Mock Location 授权、前台服务权限、路线闭合、整条路线是否位于围栏内、路线与围栏的最小距离。任一项不满足都会拒绝启动并显示原因。
- **运行中**：通知栏提供“暂停/继续”和“停止”；地图、坐标、距离、圈数和运行时间实时刷新。达到设定圈数后自动停止并释放提供器。

## 应用内更新

入口：主界面 **关于与更新 → 检查更新**。

流程：

1. 手动点击后请求 `https://api.github.com/repos/breakzero39-arch/CampusMockGps/releases/latest`。
2. 比较 Release tag 与当前版本号（按数字逐段比较，`1.10 > 1.9`）。
3. 发现新版本后下载 Release 中的 `.apk` 资产到应用缓存目录。
4. **安装前校验**：包名必须为 `com.campusmock`、签名必须与已安装应用一致、版本必须比当前新。
5. 通过 `FileProvider` 把 APK 交给系统安装器；首次使用需允许本应用“安装未知应用”。

隐私：只有点击按钮时才联网，无后台轮询；请求只发往 GitHub，不上传位置、设备标识或使用数据。GitHub 作为服务方会看到请求 IP。

注意：

- 更新包必须与已安装应用使用**同一签名**。本项目默认使用 Debug 签名，换一台电脑重新构建会生成不同的 Debug 密钥，更新包会被拒绝。正式分发请配置固定的 release keystore。
- 安装更新会结束当前应用进程，正在运行的模拟会停止。
- 发布新版本时，先修改 `versionCode` / `versionName` 并构建 APK，再在 GitHub 创建版本标签并上传安装包。也可以使用以下命令。

  ```
  gh release create v1.4 app/build/outputs/apk/debug/app-debug.apk --title "v1.4" --notes "更新说明"
  ```

- v1.0 缺少 `ACCESS_MOCK_LOCATION`，升级后需要在系统开发者选项选择本应用。v1.3 用户可以覆盖安装同签名的 v1.4。

## 预设场地与数据来源

所有场地边界来自 OpenStreetMap 边界多边形，通过 OSM API 于 **2026-11-21** 获取，未使用截图推测坐标。

| 场地 | OSM way | 围栏顶点 | 参考椭圆路线 | 路线全长 | 最小围栏余量 | 状态 |
|---|---|---|---|---|---|---|
| 武汉大学桂园操场 | [way/737191905](https://www.openstreetmap.org/way/737191905) | 41 | 98.4 m × 49.2 m，方位 0° | ≈ 476 m | ≈ 2.8 m | 待现场校准 |
| 武汉大学信息学部竹园田径场 | [way/1382683958](https://www.openstreetmap.org/way/1382683958) | 15 | 88.1 m × 40.0 m，方位 0° | ≈ 416 m | ≈ 2.7 m | 待现场校准 |
| 武汉大学医学部杏林田径场 | [way/1382721845](https://www.openstreetmap.org/way/1382721845) | 11 | 89.3 m × 44.7 m，方位 90° | ≈ 432 m | ≈ 2.8 m | 待现场校准 |

说明：

- 围栏是 OSM 标注的体育场地边界（部分含围栏/看台范围），**不是**逐条跑道分道线的测量结果。
- 参考路线是在围栏内按最大内切椭圆拟合的闭合环线（本地米制采样 180 点），已通过应用内 1 米采样围栏校验；它不是标准 400 m 跑道的精确分道线。
- 三个场地均标记为“待现场校准”。请在现场核对围栏与跑道位置后调整顶点并勾选“已现场校准”；应用不会把未经核对的坐标标成已校准。

数据许可：场地边界数据 © OpenStreetMap contributors，依据 [Open Database License (ODbL) 1.0](https://www.openstreetmap.org/copyright) 使用。详见 `NOTICE.md`。

## 工程结构

```
app/src/main/java/com/campusmock/
├── MainActivity.kt                 单 Activity + Compose
├── core/
│   ├── Geo.kt                      LatLng、Haversine、方位角、米制偏移、PiP、椭圆采样、RoutePath、围栏校验
│   ├── RoutePlayer.kt              圈数/距离状态机、暂停计时器（纯 Kotlin，可单测）
│   ├── Presets.kt                  三个场地的 OSM 围栏与椭圆参数
│   └── RouteFiles.kt               GPX / GeoJSON 导入导出
├── data/SiteStore.kt               SharedPreferences + kotlinx.serialization 本地存储
├── update/
│   ├── UpdateLogic.kt              Release JSON 解析、数字版本比较（纯 Kotlin）
│   └── UpdateChecker.kt            GitHub 请求、APK 下载、签名/包名/版本校验、安装
├── service/
│   ├── Engine.kt                   UI ↔ 服务共享状态（StateFlow）
│   ├── MockPermission.kt           AppOps 检查模拟位置授权
│   └── MockLocationService.kt      前台服务、测试提供器、通知、唤醒锁
└── ui/
    ├── MainViewModel.kt            MVVM 状态与业务编排
    ├── MainScreen.kt               Material 3 主界面
    ├── MapCanvas.kt                离线示意地图、米制投影、点击绘制
    ├── OsmMapView.kt               在线 OpenStreetMap 底图（osmdroid）与叠加层
    ├── Dialogs.kt                  围栏编辑、椭圆生成、绘制路线
    └── Theme.kt                    深色主题
```

核心算法：

- `Geo.distance`：Haversine，地球半径 6 371 008.8 m。
- `Geo.offset`：以当地纬度余弦修正经度方向，短距离米制偏移误差可忽略。
- `Geo.ellipsePoints`：先在局部 ENU 平面采样椭圆，再转换为经纬度。
- `RoutePath`：按真实球面距离建立累计弧长，`pointAt(distance)` 做线性插值与方向计算。
- `RouteValidator.check`：沿闭合路线每 1 m 采样，逐点 Point-in-Polygon，并计算到围栏边界的最近距离。
- `RoutePlayer`：按实际经过时间推进距离，支持有限/无限圈数；暂停时服务停止计时并取消 tick。

模拟定位相关：

- 通过公开的 `LocationManager` 测试提供器 API 写入 `gps`、`network` 和 Android 12 及以上的 `fused`。Google Play 融合定位使用 `FusedLocationProviderClient` 的模拟模式。
- 注入前检查 `AppOpsManager.OPSTR_MOCK_LOCATION`；启动时若系统拒绝，服务捕获异常并回到 UI。
- 每个 `Location` 设置经纬度、高度 20 m、精度 5 m、速度、方向、方向/速度/垂直精度、`time` 与 `elapsedRealtimeNanos`。
- 不调用任何隐藏 API，不修改 `Location.isMock()`，不触及设备完整性/OEM 检测。

## 测试

### JVM 单元测试（已运行）

```bash
gradlew.bat testDebugUnitTest
```

v1.4 结果（2026-11-29）：**45 个测试全部通过，0 失败**。加入步数驱动后（2026-11-30）：**49 个测试全部通过，0 失败**。

| 测试类 | 覆盖内容 |
|---|---|
| `GeoTest` | Haversine 距离、米制偏移、方位角、Point-in-Polygon、椭圆半轴与周长、环归一化、质心 |
| `RoutePathTest` | 闭合路线弧长、插值、方向、距离回绕、有限/无限圈数、零速度、暂停计时与恢复 |
| `RouteValidationTest` | 路线在围栏内/越界、最小余量、顶点不足、导入闭合判定、三个预设路线全部通过校验 |
| `RouteFilesTest` | GPX 往返、属性顺序/引号、空轨迹、GeoJSON 往返、FeatureCollection 解析、导入后围栏校验 |
| `PresetsTest` | 三个场地、唯一 ID、路线点数、路线长度范围、经纬度范围、预设副本隔离 |
| `UpdateLogicTest` | GitHub Release JSON 解析、APK 资产筛选、无效 JSON、数字版本比较 |
| `DiagnosticsTest` | 各定位来源的写入结果、失败记录、报告和日志 |
| `SensorMotionTest` | 步数→速度换算、零步不动、非正间隔、速度×时间还原步距 |

### v1.3 真机验证（2026-11-21）

设备：OPPO PKT110，Android 17（SDK 37），ColorOS。

已实测通过：

- 应用出现在 **开发者选项 → 位置信息 → 选择模拟位置信息应用** 列表；选中后 app-op 为 `MOCK_LOCATION: allow`，应用首页显示“模拟位置权限已开启”。
- 开始模拟后 `dumpsys location` 显示：
  - `gps provider [mock]`
  - `identity=com.campusmock`
  - 速度 `1.6667 m/s`（6 km/h）、方向约 `214.96°`、精度 5 m、高度 20 m
- 界面状态依次为“运行中 → 已暂停 → 运行中 → 未启动”，计时和距离正确更新；停止后前台服务消失，`gps provider [mock]` 被移除。
- 应用内“检查更新”访问 GitHub Releases 成功，显示“已是最新版本 v1.3”。
- 应用内更新完整链路：在 v1.0 上检查到 v1.1 → 下载 24.4 MB → 包名/签名/版本校验通过 → 打开系统安装器 → 成功升级到 v1.1。首次安装需允许本应用“安装未知应用”。v1.0 未声明 `ACCESS_MOCK_LOCATION`，升级后需在开发者选项中选择一次模拟位置应用。
- 在线地图：OSM 瓦片正常加载；绿色围栏、蓝色路线、粉色起点、橙色当前位置均正确叠加；运行中橙色位置点随模拟移动；拖动地图正常。运行截图可见 OpenStreetMap 的“桂园操场”标注。
- 后台保活：默认 ColorOS 设置在切后台约 6 秒后冻结应用；改为“耗电管理 → 完全允许后台行为”后，切后台 20 秒以上 mock 时间戳仍持续更新。将该设置与“后台运行设置”入口写入 v1.3。
- 乐跑（`com.lptiyu.tanke`）实测：即使 mock 在后台持续更新，乐跑仍显示“GPS信号弱”、距离 0.00 公里，说明乐跑/高德侧不接受该 mock 轨迹；本工具不隐藏 mock 标记，也不绕过其校验。

尚未在真机覆盖：锁屏 5 分钟持续注入、1/12 km/h 全速段、顺/逆时针与有限圈数、围栏越界启动拦截、定位权限拒绝路径。

### v1.4 Android 模拟器测试（2026-11-29）

Android 15（API 35）模拟器通过 5 项仪器测试。GPS、Network、系统融合定位和 Google Play 融合定位都收到带模拟标记的路线坐标。测试也覆盖后台持续写入、暂停、继续和停止后清除模拟位置。

禁用模拟器的 Google Play 服务后复测，GPS、Network 和系统融合定位仍返回模拟坐标。诊断页将 Google Play 融合定位标为不可用。

在真机上运行仪器测试前需要完成以下步骤。

1. 在开发者选项 → 位置信息 中将本应用选为模拟位置应用；
2. 先手动打开一次应用（Android 12+ 限制后台启动前台服务）；
3. 执行 `gradlew.bat connectedDebugAndroidTest`。

### 静态检查

```bash
gradlew.bat lintDebug
```

v1.4 结果为 0 错误、11 条警告，主要涉及可更新的依赖和电池优化权限。

### 建议继续手工验收

- 三个场地逐一启动，确认通知栏出现进度、地图位置移动（竹园场已实测）；
- 分别测试 1 km/h 与 12 km/h、顺/逆时针、有限圈数；
- 暂停 1 分钟后继续，确认距离与时间没有跳变；
- 锁屏 5 分钟，确认仍持续注入（需关闭电池优化）；
- 把围栏改小到路线越界，确认无法启动并显示越界坐标；
- 在开发者选项中取消本应用的模拟位置授权，确认启动时给出明确错误且不创建提供器；
- 在 Android 14+ 上拒绝定位权限，确认启动被拒绝并提示原因；
- 在 v1.3 点击“检查更新”，应能找到 v1.4、下载并校验安装包，然后打开系统安装器。

单点注入由服务启动时立即推送路线起点覆盖；连续移动由 `RoutePath` / `RoutePlayer` 单元测试覆盖。核心链路已在真机确认；其余项目按上述清单继续验收。

## 已知限制

- **预设坐标未实地校准**：围栏来自 OSM 边界，路线为拟合椭圆，不等同于跑道分道线；请现场调整后勾选“已现场校准”。
- **ColorOS 后台冻结**：即使有前台服务、唤醒锁和电池白名单，ColorOS 的默认“智能优化后台运行”仍可能在切后台约 6 秒后冻结本应用。请在应用详情 → 耗电管理中选择 **完全允许后台行为**、允许自启动，并在最近任务中锁定；仍被冻结时使用分屏让本应用保持可见。
- **不保证第三方应用接受模拟位置**：乐跑（高德定位）会显示“GPS信号弱”并忽略 mock 轨迹；部分应用会读取 mock 标记、使用自有风控或忽略测试提供器。本工具不做任何隐藏或绕过。
- **传感器只读**：Android 没有向其他应用写入模拟传感器数据的公开接口。本工具只读取本机计步器来驱动路线，不伪造加速度计/陀螺仪读数，也不会改变其他应用看到的传感器数据。
- **定位来源取决于设备**：Android 10–11 提供 GPS 和 Network 模拟。系统融合定位从 Android 12 起启用。Google Play 融合定位需要兼容的 Google Play 服务。第三方应用仍可能依据自己的定位来源、缓存或模拟标记显示不同结果。
- **系统/OEM 后台限制**：ColorOS 的省电策略、自启动管理可能终止后台服务；应用已提供前台服务与唤醒锁，但无法覆盖所有厂商策略。
- **唤醒锁最长 6 小时**：超时后模拟继续运行但 CPU 可能休眠；重新开始会话会重新获取。
- **在线地图依赖网络与 OSM 瓦片服务**：切到“在线地图”时会访问 `tile.openstreetmap.org`，受 OSM 瓦片使用政策约束；网络受限或被阻断时底图可能空白，但围栏、路线、模拟不受影响。瓦片缓存在应用私有目录，已浏览区域可离线查看。默认的“离线示意”完全不联网。
- **在线底图不是卫星影像**：OSM 标准底图是街道/地形示意，用于核对场地位置；预设坐标仍标记为“待现场校准”。
- **仅支持闭合路线**：导入的 GPX/GeoJSON 必须首尾相接（15 m 内视为闭合，加载时会去掉重复末点）；开放轨迹会被拒绝。
- **Android 14+ 需要定位权限**：这是前台 `location` 服务的系统要求。定位诊断打开时会监听各来源的实时回调，可能显示真实位置。
- **应用内更新依赖 GitHub**：更新检查与 APK 下载需要能访问 `api.github.com` 和 `github.com`；网络受限时会失败。更新包必须与已安装应用同签名，Debug 签名换机/换电脑后会被校验拒绝；安装时还需允许“安装未知应用”。
- **Debug 签名**：当前 APK 使用 Android Debug 证书，仅适合自用测试；正式分发请配置自己的 release 签名，并保证所有更新包使用同一密钥。

## 隐私

- `INTERNET` 权限用于：用户主动点击“检查更新”时访问 GitHub Releases，以及用户切到“在线地图”时请求 OpenStreetMap 瓦片。模拟、围栏、路线、设置本身不联网，也没有后台轮询。
- 在线地图只会把当前查看区域的瓦片坐标请求发送给 OSM 瓦片服务器（服务器会看到请求 IP）；不会发送模拟位置、设备标识、账号或使用数据。瓦片缓存保存在本机。
- 检查更新只发送普通 HTTPS GET 请求，不发送位置、设备标识、账号或使用数据；GitHub 作为服务方会看到请求 IP。
- 无广告、统计、崩溃上报、账号或云端功能。
- 场地、围栏、路线与设置仅保存在本机 `SharedPreferences`。
- `allowBackup=false`，并通过 `dataExtractionRules` 排除本应用数据的云备份/设备迁移。
- 导入/导出文件由用户通过系统文件选择器主动选择。

## 许可证

- 本项目源代码采用 MIT License，见 `LICENSE`。
- 场地边界数据 © OpenStreetMap contributors，依据 ODbL 1.0 使用，见 `NOTICE.md`。
