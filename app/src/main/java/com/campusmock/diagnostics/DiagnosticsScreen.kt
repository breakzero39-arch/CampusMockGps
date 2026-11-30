package com.campusmock.diagnostics

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val snapshot by Diagnostics.snapshot.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var permissionGranted by remember { mutableStateOf(hasLocationPermission(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionGranted = hasLocationPermission(context)
    }

    val locationDiagnostics = remember { LocationDiagnostics(context) }
    val readings by locationDiagnostics.readings.collectAsStateWithLifecycle()

    DisposableEffect(permissionGranted) {
        if (permissionGranted) {
            locationDiagnostics.start()
        } else {
            locationDiagnostics.stop()
        }
        onDispose { locationDiagnostics.close() }
    }

    fun copyReport() {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        if (clipboard == null) {
            scope.launch { snackbar.showSnackbar("剪贴板不可用") }
            return
        }
        clipboard.setPrimaryClip(
            ClipData.newPlainText("CampusMock diagnostics", Diagnostics.report(readings))
        )
        scope.launch { snackbar.showSnackbar("诊断报告已复制到剪贴板") }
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
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Column {
                        Text("定位诊断", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "只读对比注入端与系统回调",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { NoticeCard() }

            if (!permissionGranted) {
                item {
                    DiagCard {
                        Text("需要定位权限", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "授予定位权限后，即可查看各定位来源的实时回调。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("授予定位权限") }
                    }
                }
            }

            item { InjectionCard(snapshot) }

            item {
                Text(
                    "实时定位回调",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(readings, key = { it.provider }) { reading ->
                ProviderCard(reading)
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "最近诊断日志（${snapshot.logs.size}/${Diagnostics.LOG_CAP}）",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { copyReport() }) {
                        Text("复制诊断报告")
                    }
                }
            }

            if (snapshot.logs.isEmpty()) {
                item {
                    Text(
                        "暂无日志。启动模拟或授予权限后会自动产生。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(snapshot.logs.asReversed()) { log ->
                    Text(
                        log.format(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = when (log.level) {
                            "E" -> MaterialTheme.colorScheme.error
                            "W" -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            item {
                Text(
                    "关闭页面会停止监听。日志和坐标仅保存在内存中，复制报告会包含显示的坐标。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun NoticeCard() {
    DiagCard {
        Text("对比模拟位置与实时回调", style = MaterialTheme.typography.titleSmall)
        Text(
            "开始模拟后，各来源的回调会显示模拟标记和与写入坐标的距离。" +
                "系统融合定位与 Google Play 融合定位各自显示结果。",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun InjectionCard(snapshot: DiagnosticsSnapshot) {
    DiagCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("MockLocationService", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.width(8.dp))
            StatusPill(
                text = when {
                    !snapshot.serviceActive -> "未运行"
                    snapshot.servicePaused -> "已暂停"
                    else -> "运行中"
                },
                color = when {
                    !snapshot.serviceActive -> MaterialTheme.colorScheme.onSurfaceVariant
                    snapshot.servicePaused -> MaterialTheme.colorScheme.secondary
                    else -> Color(0xFF34D399)
                }
            )
        }
        for ((name, provider) in snapshot.providers) {
            Text("$name · ${provider.lastEvent.orEmpty()}", fontSize = 12.sp)
            provider.lastError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
        }
        Text(
            "injections=${snapshot.injectionCount} failures=${snapshot.injectionFailures} " +
                "ticks=${snapshot.tickCount} steps=${snapshot.stepCount}",
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp
        )
        Text(
            "lastGap=${snapshot.lastTickGapMs}ms configured=${snapshot.configuredIntervalMs}ms " +
                "timeouts=${snapshot.timeoutCount}",
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp
        )

        val last = snapshot.lastInjection
        if (last == null) {
            Text(
                "尚未注入位置。启动模拟后会显示序号、坐标、延迟和结果。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(
                "GPS #${last.seq} ${if (last.success) "OK" else "FAILED"} " +
                    "at ${formatTime(last.atMillis)}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "lat=${fmt6(last.lat)} lon=${fmt6(last.lon)} acc=${last.accuracy} " +
                    "speed=${last.speed} bear=${last.bearing}",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp
            )
            Text(
                "t=${last.atMillis} et=${last.elapsedRealtimeNanos} " +
                    "isMockAtInjection=${last.isMockAtInjection} latency=${last.latencyMs}ms",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp
            )
            last.error?.let {
                Text("error: $it", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ProviderCard(reading: ProviderReading) {
    DiagCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(reading.label, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.width(8.dp))
            StatusPill(
                text = when {
                    !reading.available -> "不可用"
                    !reading.enabled -> "未启用"
                    reading.hasCallback -> "已回调"
                    else -> "等待"
                },
                color = when {
                    !reading.available || !reading.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                    reading.hasCallback -> Color(0xFF34D399)
                    else -> MaterialTheme.colorScheme.secondary
                }
            )
        }
        Text(
            "provider=${reading.provider}",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        reading.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        val lat = reading.lat
        val lon = reading.lon
        if (lat == null || lon == null) {
            Text(
                if (reading.error == null) "等待实时回调…" else "无回调",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@DiagCard
        }

        Text(
            "坐标 ${fmt6(lat)}, ${fmt6(lon)}",
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp
        )
        Text(
            "精度 ${reading.accuracy?.let { fmt1(it) } ?: "-"} m · " +
                "速度 ${reading.speed?.let { fmt2(it.toDouble()) } ?: "-"} m/s · " +
                "方向 ${reading.bearing?.let { fmt1(it) } ?: "-"}°",
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp
        )
        Text(
            "isMock=${when (reading.isMock) {
                true -> "是（系统标记）"
                false -> "否（真实/融合）"
                null -> "-"
            }} · 年龄 ${reading.ageMs?.let { "$it ms" } ?: "-"} · " +
                "距最后注入 ${reading.distanceToInjectionM?.let { fmt2(it) } ?: "-"} m",
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp
        )

        val verdict = when {
            reading.isMock == true && (reading.distanceToInjectionM ?: Double.MAX_VALUE) < 2.0 ->
                "已收到与写入坐标一致的模拟位置"

            reading.isMock == true && reading.distanceToInjectionM == null ->
                "已收到带模拟标记的位置"

            reading.isMock == true ->
                "已收到模拟位置，坐标与最近一次写入有偏差"

            reading.isMock == false ->
                "此回调未带模拟标记"

            else -> "等待更多数据"
        }
        Text(
            verdict,
            style = MaterialTheme.typography.labelSmall,
            color = when {
                reading.isMock == true &&
                    (reading.distanceToInjectionM ?: Double.MAX_VALUE) < 2.0 ->
                    Color(0xFF34D399)

                reading.isMock == false -> MaterialTheme.colorScheme.secondary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}

@Composable
private fun DiagCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

private fun hasLocationPermission(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

private fun fmt6(value: Double): String = String.format(Locale.US, "%.6f", value)
private fun fmt2(value: Double): String = String.format(Locale.US, "%.2f", value)
private fun fmt1(value: Float): String = String.format(Locale.US, "%.1f", value)
