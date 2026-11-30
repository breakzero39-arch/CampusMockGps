package com.campusmock.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.campusmock.BuildConfig
import com.campusmock.core.Geo
import com.campusmock.core.LatLng
import com.campusmock.core.RoutePath
import com.campusmock.core.STEP_LENGTH_M
import com.campusmock.core.Site
import com.campusmock.core.cadenceForSpeedKmh
import com.campusmock.core.speedKmhForCadence
import com.campusmock.diagnostics.DiagnosticsActivity
import com.campusmock.update.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var showFenceEditor by remember { mutableStateOf(false) }
    var showOvalEditor by remember { mutableStateOf(false) }
    var showRouteDraw by remember { mutableStateOf(false) }
    var onlineMap by rememberSaveable { mutableStateOf(false) }
    var importAsFence by remember { mutableStateOf(false) }
    var importMenuOpen by remember { mutableStateOf(false) }
    var exportMenuOpen by remember { mutableStateOf(false) }
    var siteMenuOpen by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.refreshMockPermission()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                }
            }.getOrNull()
            if (text == null) {
                vm.showError("无法读取所选文件")
                return@launch
            }
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "文件"
            if (importAsFence) vm.importFence(text, name) else vm.importRoute(text, name)
        }
    }

    val createGpx = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/gpx+xml")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = vm.exportGpx() ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = writeText(context, uri, text)
            snackbar.showSnackbar(if (ok) "已导出 GPX" else "GPX 导出失败")
        }
    }

    val createGeoJson = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/geo+json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = vm.exportGeoJson() ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = writeText(context, uri, text)
            snackbar.showSnackbar(if (ok) "已导出 GeoJSON" else "GeoJSON 导出失败")
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        vm.startSimulation(context)
    }

    fun requestStart() {
        val needed = buildList {
            val fineGranted =
                context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
            val coarseGranted =
                context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
            if (Build.VERSION.SDK_INT >= 34 && !fineGranted && !coarseGranted) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (state.sensorMode &&
                context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.ACTIVITY_RECOGNITION)
            }
        }
        if (needed.isEmpty()) {
            vm.startSimulation(context)
        } else {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbar.showSnackbar(it)
            vm.consumeNotice()
        }
    }
    LaunchedEffect(state.engine.message) {
        state.engine.message?.let {
            snackbar.showSnackbar(it)
            vm.consumeEngineMessage()
        }
    }

    val site = state.site
    val engine = state.engine
    val routeLength = remember(site?.route) {
        site?.route?.let { runCatching { RoutePath(it).lengthM }.getOrNull() } ?: 0.0
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                ),
                title = {
                    Column {
                        Text(
                            "校园模拟定位",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "本地运行 · 无广告 · 仅用于定位开发测试",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PermissionCard(
                granted = state.mockGranted,
                onOpenDeveloperOptions = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                        )
                    }.onFailure { vm.showError("无法打开开发者选项，请手动进入系统设置") }
                },
                onOpenAppSettings = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    }.onFailure { vm.showError("无法打开应用设置") }
                },
                onOpenBatterySettings = {
                    val packageUri = Uri.parse("package:${context.packageName}")
                    val requested = runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                packageUri
                            )
                        )
                    }
                    if (requested.isFailure) {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
                            )
                        }.onFailure { vm.showError("无法打开后台运行设置") }
                    }
                }
            )

            if (site == null) {
                SectionCard {
                    Text("未选择场地")
                }
                return@Column
            }

            SectionCard(title = "场地") {
                Box(Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { siteMenuOpen = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                site.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                "${site.fence.size} 个围栏顶点 · 路线 ${"%.0f".format(routeLength)} 米",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Icons.Default.ArrowDropDown, contentDescription = "选择场地")
                    }
                    DropdownMenu(
                        expanded = siteMenuOpen,
                        onDismissRequest = { siteMenuOpen = false }
                    ) {
                        state.sites.forEach { s ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(s.name)
                                        Text(
                                            s.source,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                onClick = {
                                    vm.selectSite(s.id)
                                    siteMenuOpen = false
                                }
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Pill(
                        text = if (site.calibrated) "已现场校准" else "待现场校准",
                        color = if (site.calibrated) Color(0xFF34D399) else Color(0xFFF59E0B)
                    )
                    Pill(
                        text = "OSM 数据",
                        color = Color(0xFF38BDF8)
                    )
                }

                Text(
                    "来源：${site.source}。预设边界来自开源地图，路线为按边界拟合的参考椭圆，" +
                        "未做实地测量；请在「编辑围栏」中按现场情况校准。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showRouteDraw = true },
                        modifier = Modifier.weight(1f)
                    ) { Text("绘制路线") }
                    OutlinedButton(
                        onClick = { showFenceEditor = true },
                        modifier = Modifier.weight(1f)
                    ) { Text("编辑围栏") }
                    OutlinedButton(
                        onClick = { showOvalEditor = true },
                        modifier = Modifier.weight(1f)
                    ) { Text("生成椭圆") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { importMenuOpen = true },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("导入") }
                        DropdownMenu(
                            expanded = importMenuOpen,
                            onDismissRequest = { importMenuOpen = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("导入路线（GPX / GeoJSON）") },
                                onClick = {
                                    importAsFence = false
                                    importMenuOpen = false
                                    openDocument.launch(arrayOf("*/*"))
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("导入围栏（GeoJSON Polygon）") },
                                onClick = {
                                    importAsFence = true
                                    importMenuOpen = false
                                    openDocument.launch(arrayOf("*/*"))
                                }
                            )
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { exportMenuOpen = true },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("导出") }
                        DropdownMenu(
                            expanded = exportMenuOpen,
                            onDismissRequest = { exportMenuOpen = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("导出 GPS 轨迹（GPX）") },
                                onClick = {
                                    exportMenuOpen = false
                                    createGpx.launch("campus-route.gpx")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("导出围栏 + 路线（GeoJSON）") },
                                onClick = {
                                    exportMenuOpen = false
                                    createGeoJson.launch("campus-site.geojson")
                                }
                            )
                        }
                    }
                }
                TextButton(onClick = { vm.resetSelectedSite() }) {
                    Text("恢复该场地的 OSM 预设")
                }
            }

            SectionCard(title = "路线预览") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !onlineMap,
                        onClick = { onlineMap = false },
                        label = { Text("离线示意") }
                    )
                    FilterChip(
                        selected = onlineMap,
                        onClick = { onlineMap = true },
                        label = { Text("在线地图") }
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (onlineMap) "OSM" else "内置",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (onlineMap) {
                    OsmMapView(
                        site = site,
                        position = engine.position ?: site.route.firstOrNull(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                    Text(
                        "在线底图 © OpenStreetMap contributors · 双指缩放，拖动查看。" +
                            "瓦片会缓存到本机；只有切到“在线地图”时才会向 OSM 请求当前区域的瓦片。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    SiteMapCanvas(
                        site = site,
                        position = engine.position ?: site.route.firstOrNull(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                    Text(
                        "无底图示意（完全离线）· 围栏数据 © OpenStreetMap contributors（ODbL 1.0）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            SectionCard(title = "移动参数") {
                Text(
                    "速度 ${"%.1f".format(state.speedKmh)} km/h",
                    style = MaterialTheme.typography.bodyMedium
                )
                androidx.compose.material3.Slider(
                    value = state.speedKmh,
                    onValueChange = { vm.setSpeed((it * 2).toInt() / 2f) },
                    valueRange = 1f..12f,
                    steps = 21
                )
                if (!state.sensorMode) {
                    Text(
                        "≈ ${"%.0f".format(cadenceForSpeedKmh(state.speedKmh.toDouble()))} 步/分",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(90 to "慢走", 110 to "步行", 130 to "快走", 160 to "跑步")
                            .forEach { (cadence, label) ->
                                val kmh = speedKmhForCadence(cadence.toDouble()).toFloat()
                                FilterChip(
                                    selected = kotlin.math.abs(state.speedKmh - kmh) < 0.3f,
                                    onClick = { vm.setSpeed(kmh) },
                                    label = { Text("$label $cadence") }
                                )
                            }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = state.sensorMode,
                        onClick = { vm.setSensorMode(!state.sensorMode) },
                        label = { Text("用真实步数驱动") }
                    )
                }
                if (state.sensorMode) {
                    Text(
                        "按手机计步器前进，每步 ${STEP_LENGTH_M} 米，速度滑块不再生效；" +
                            "需要「身体活动」权限。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "方向",
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.clockwise,
                        onClick = { vm.setClockwise(true) },
                        label = { Text("顺时针") }
                    )
                    FilterChip(
                        selected = !state.clockwise,
                        onClick = { vm.setClockwise(false) },
                        label = { Text("逆时针") }
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("循环", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { vm.setCycles(state.cycles - 1) }) { Text("−") }
                    Text(
                        if (state.cycles == 0) "无限" else "${state.cycles} 圈",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    OutlinedButton(onClick = { vm.setCycles(state.cycles + 1) }) { Text("+") }
                }
                Text("定位更新间隔", style = MaterialTheme.typography.bodyMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(200L, 500L, 1000L, 2000L, 5000L).forEach { ms ->
                        FilterChip(
                            selected = state.intervalMs == ms,
                            onClick = { vm.setInterval(ms) },
                            label = {
                                Text(if (ms < 1000) "${ms}ms" else "${ms / 1000}s")
                            }
                        )
                    }
                }
                if (routeLength > 0 && state.speedKmh > 0 && !state.sensorMode) {
                    val lapSeconds = routeLength / (state.speedKmh / 3.6)
                    Text(
                        "单圈 ${"%.0f".format(routeLength)} 米 · 按当前速度约 ${formatClock((lapSeconds * 1000).toLong())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            SectionCard(title = "模拟控制") {
                val statusText = when {
                    engine.active && engine.paused -> "已暂停"
                    engine.active -> "运行中"
                    else -> "未启动"
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val statusColor = when {
                        engine.active && engine.paused -> MaterialTheme.colorScheme.secondary
                        engine.active -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Box(
                        Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(statusText, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    Text(
                        "模拟位置有系统 mock 标记",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (engine.active && engine.lapLengthM > 0) {
                    val fraction = (engine.lapDistanceM / engine.lapLengthM)
                        .coerceIn(0.0, 1.0)
                        .toFloat()
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        !engine.active -> Button(
                            onClick = { requestStart() },
                            modifier = Modifier.weight(1f)
                        ) { Text("开始模拟") }

                        engine.paused -> Button(
                            onClick = { vm.resumeSimulation(context) },
                            modifier = Modifier.weight(1f)
                        ) { Text("继续") }

                        else -> Button(
                            onClick = { vm.pauseSimulation(context) },
                            modifier = Modifier.weight(1f)
                        ) { Text("暂停") }
                    }
                    if (engine.active) {
                        OutlinedButton(
                            onClick = { vm.stopSimulation(context) },
                            modifier = Modifier.weight(1f)
                        ) { Text("停止") }
                    }
                }

                val currentPos = engine.position ?: site.route.firstOrNull()
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Stat("当前坐标", currentPos?.let { Geo.format(it) } ?: "—", Modifier.weight(1f))
                    Stat("已运行", formatClock(engine.elapsedMs), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Stat("已跑距离", "${"%.0f".format(engine.distanceM)} 米", Modifier.weight(1f))
                    Stat(
                        "已完成圈数",
                        if (engine.lapLengthM > 0) {
                            "${engine.completedCycles} / ${if (state.cycles == 0) "∞" else state.cycles}"
                        } else "—",
                        Modifier.weight(1f)
                    )
                }
                Text(
                    "请在系统「开发者选项 → 位置信息 → 选择模拟位置信息应用」中选择本应用" +
                        "（ColorOS 的该入口在开发者选项页面底部的位置信息分组）。" +
                        "开始后可通过通知栏暂停、继续或停止。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(context, DiagnosticsActivity::class.java))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("定位诊断")
                }
            }

            SectionCard(title = "关于与更新") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "校园模拟定位 v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.weight(1f))
                    Pill("开源", Color(0xFF38BDF8))
                }
                Text(
                    UpdateChecker.REPO_URL,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val update = state.update
                if (update.downloading) {
                    LinearProgressIndicator(
                        progress = { update.progress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "下载中 ${update.progress}%",
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                update.newVersion?.let { info ->
                    if (!update.readyToInstall) {
                        Text(
                            "新版本 v${info.versionName}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (info.notes.isNotBlank()) {
                            Text(
                                info.notes.take(280),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = { vm.downloadUpdate() },
                            enabled = !update.downloading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val sizeText = if (info.sizeBytes > 0) {
                                "（${"%.1f".format(info.sizeBytes / 1_048_576.0)} MB）"
                            } else ""
                            Text("下载更新$sizeText")
                        }
                    }
                }

                if (update.readyToInstall) {
                    Button(
                        onClick = { vm.installUpdate() },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("安装更新") }
                }

                OutlinedButton(
                    onClick = { vm.checkForUpdates() },
                    enabled = !update.checking && !update.downloading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (update.checking) "正在检查…" else "检查更新")
                }

                update.status?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "仅在点击“检查更新”时访问 GitHub Releases；不上传位置、设备或使用数据。" +
                        "更新包会校验包名、签名和版本后才允许安装。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SectionCard(title = "隐私与边界") {
                Text(
                    "核心模拟功能完全离线运行，不收集、不存储、不上传任何位置或轨迹数据；" +
                        "场地和设置只保存在本机。只有你主动点击“检查更新”时，应用才会访问 GitHub Releases，" +
                        "且不会上传位置或设备信息。",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "模拟位置始终带有 Android 系统的 mock 标记，也不修改设备完整性状态。" +
                        "本工具用于定位功能开发测试，不保证第三方应用接受模拟位置，也不用于绕过反作弊或位置真实性验证。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showFenceEditor && site != null) {
        FenceEditorDialog(
            site = site,
            onDismiss = { showFenceEditor = false },
            onSave = { vertices, calibrated ->
                vm.setFence(vertices, calibrated)
                showFenceEditor = false
            }
        )
    }

    if (showOvalEditor && site != null) {
        OvalDialog(
            site = site,
            onDismiss = { showOvalEditor = false },
            onGenerate = { oval ->
                vm.generateOval(oval)
                showOvalEditor = false
            }
        )
    }

    if (showRouteDraw && site != null) {
        RouteDrawDialog(
            site = site,
            onDismiss = { showRouteDraw = false },
            onSave = { points ->
                vm.setRoute(points)
                showRouteDraw = false
            }
        )
    }

    state.error?.let { message ->
        AlertDialog(
            onDismissRequest = { vm.consumeError() },
            title = { Text("无法继续") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { vm.consumeError() }) { Text("知道了") }
            }
        )
    }
}

@Composable
private fun PermissionCard(
    granted: Boolean,
    onOpenDeveloperOptions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit
) {
    SectionCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Pill(
                text = if (granted) "模拟位置权限已开启" else "模拟位置权限未开启",
                color = if (granted) Color(0xFF34D399) else Color(0xFFF59E0B)
            )
        }
        Text(
            if (granted) {
                "系统会将本应用注入的位置标记为模拟位置。可在通知栏随时暂停或停止。"
            } else {
                "请打开开发者选项，滚动到页面底部的「位置信息」分组，在「选择模拟位置信息应用」" +
                    "中选择「校园模拟定位」，然后返回本页。若开发者选项未启用，请先在「关于手机」中连续点按版本号。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "Android 14 及以上要求前台定位服务持有定位权限；本应用不读取、不保存、不上传真实位置。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenDeveloperOptions, modifier = Modifier.weight(1f)) {
                Text("开发者选项")
            }
            OutlinedButton(onClick = onOpenAppSettings, modifier = Modifier.weight(1f)) {
                Text("应用设置")
            }
        }
        OutlinedButton(onClick = onOpenBatterySettings, modifier = Modifier.fillMaxWidth()) {
            Text("后台运行设置")
        }
        Text(
            "ColorOS 等系统可能限制后台运行。若模拟在锁屏后停止，请在应用设置中允许后台运行并关闭电池优化。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SectionCard(
    title: String? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (title != null) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            content()
        }
    }
}

@Composable
private fun Pill(text: String, color: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(text, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace
        )
    }
}

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

private fun writeText(context: android.content.Context, uri: Uri, text: String): Boolean =
    runCatching {
        context.contentResolver.openOutputStream(uri)?.use {
            it.write(text.toByteArray(Charsets.UTF_8))
        } != null
    }.getOrDefault(false)
