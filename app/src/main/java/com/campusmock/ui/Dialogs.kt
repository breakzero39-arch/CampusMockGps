package com.campusmock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.campusmock.core.Geo
import com.campusmock.core.LatLng
import com.campusmock.core.Oval
import com.campusmock.core.Presets
import com.campusmock.core.RoutePath
import com.campusmock.core.RouteValidator
import com.campusmock.core.Site
import kotlin.math.abs

private data class VertexRow(val lat: String, val lon: String)

@Composable
fun FenceEditorDialog(
    site: Site,
    onDismiss: () -> Unit,
    onSave: (vertices: List<LatLng>, calibrated: Boolean) -> Unit
) {
    var rows by remember(site.id) {
        mutableStateOf(site.fence.map { VertexRow(fmt(it.lat), fmt(it.lon)) })
    }
    var calibrated by remember(site.id) { mutableStateOf(site.calibrated) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑围栏顶点") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "围栏是允许模拟位置出现的多边形。路线必须完全位于围栏内部。" +
                        "坐标顺序为纬度 / 经度。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                rows.forEachIndexed { index, row ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "%02d".format(index + 1),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(24.dp)
                        )
                        OutlinedTextField(
                            value = row.lat,
                            onValueChange = { v ->
                                rows = rows.toMutableList().also {
                                    it[index] = row.copy(lat = v)
                                }
                            },
                            label = { Text("纬度") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        OutlinedTextField(
                            value = row.lon,
                            onValueChange = { v ->
                                rows = rows.toMutableList().also {
                                    it[index] = row.copy(lon = v)
                                }
                            },
                            label = { Text("经度") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                if (rows.size > 3) {
                                    rows = rows.filterIndexed { i, _ -> i != index }
                                } else {
                                    error = "围栏至少需要 3 个顶点"
                                }
                            }
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "删除顶点")
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            val last = rows.lastOrNull()
                            val base = last?.let {
                                LatLng(
                                    it.lat.toDoubleOrNull() ?: site.fence.last().lat,
                                    it.lon.toDoubleOrNull() ?: site.fence.last().lon
                                )
                            } ?: site.fence.last()
                            val next = Geo.offset(base, 5.0, 0.0)
                            rows = rows + VertexRow(fmt(next.lat), fmt(next.lon))
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("添加顶点")
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            val preset = Presets.byId(site.id)
                            if (preset != null) {
                                rows = preset.fence.map { VertexRow(fmt(it.lat), fmt(it.lon)) }
                                calibrated = false
                                error = null
                            }
                        }
                    ) {
                        Text("重置为 OSM 预设")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = calibrated, onCheckedChange = { calibrated = it })
                    Column {
                        Text("已现场校准", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "勾选表示你已在现场核对过场地边界",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsed = mutableListOf<LatLng>()
                    for (row in rows) {
                        val lat = row.lat.toDoubleOrNull()
                        val lon = row.lon.toDoubleOrNull()
                        if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                            error = "存在无效坐标，请检查所有经纬度"
                            return@TextButton
                        }
                        parsed += LatLng(lat, lon)
                    }
                    if (parsed.size < 3) {
                        error = "围栏至少需要 3 个顶点"
                        return@TextButton
                    }
                    if (abs(parsed.first().lat - parsed.last().lat) < 1e-9 &&
                        abs(parsed.first().lon - parsed.last().lon) < 1e-9
                    ) {
                        parsed.removeAt(parsed.lastIndex)
                    }
                    if (parsed.size < 3) {
                        error = "围栏至少需要 3 个不同顶点"
                        return@TextButton
                    }
                    onSave(parsed, calibrated)
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun OvalDialog(
    site: Site,
    onDismiss: () -> Unit,
    onGenerate: (Oval) -> Unit
) {
    val initial = site.oval ?: Oval(Geo.centroid(site.fence), 70.0, 35.0, 0.0)
    var lat by remember { mutableStateOf(fmt(initial.center.lat)) }
    var lon by remember { mutableStateOf(fmt(initial.center.lon)) }
    var major by remember { mutableStateOf("%.1f".format(initial.semiMajorM)) }
    var minor by remember { mutableStateOf("%.1f".format(initial.semiMinorM)) }
    var bearing by remember { mutableStateOf("%.0f".format(initial.bearingDeg)) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("生成椭圆路线") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "在本地米制平面上采样椭圆，再换算为 GPS 坐标，避免经纬度直接画圆造成的距离失真。" +
                        "生成后会立即校验路线是否完全位于围栏内。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = lat,
                        onValueChange = { lat = it },
                        label = { Text("中心纬度") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lon,
                        onValueChange = { lon = it },
                        label = { Text("中心经度") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = major,
                        onValueChange = { major = it },
                        label = { Text("长半轴 m") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = minor,
                        onValueChange = { minor = it },
                        label = { Text("短半轴 m") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = bearing,
                    onValueChange = { bearing = it },
                    label = { Text("长轴方位角（0=南北，90=东西）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val la = lat.toDoubleOrNull()
                    val lo = lon.toDoubleOrNull()
                    val a = major.toDoubleOrNull()
                    val b = minor.toDoubleOrNull()
                    val deg = bearing.toDoubleOrNull()
                    if (la == null || lo == null || a == null || b == null || deg == null) {
                        error = "请填写有效数字"
                        return@TextButton
                    }
                    if (la !in -90.0..90.0 || lo !in -180.0..180.0) {
                        error = "经纬度超出范围"
                        return@TextButton
                    }
                    if (a <= 5.0 || b <= 2.0 || a < b) {
                        error = "长半轴需大于 5 米、短半轴大于 2 米，且长半轴不小于短半轴"
                        return@TextButton
                    }
                    onGenerate(Oval(LatLng(la, lo), a, b, ((deg % 360) + 360) % 360))
                }
            ) {
                Text("生成")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun fmt(v: Double): String = "%.7f".format(v)

@Composable
fun RouteDrawDialog(
    site: Site,
    onDismiss: () -> Unit,
    onSave: (List<LatLng>) -> Unit
) {
    var points by remember(site.id) { mutableStateOf(emptyList<LatLng>()) }
    var error by remember { mutableStateOf<String?>(null) }
    val check = remember(points, site.fence) {
        if (points.size >= 3) RouteValidator.check(points, site.fence) else null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("绘制闭合路线") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SiteMapCanvas(
                    site = site,
                    position = null,
                    draftRoute = points,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    onTap = { p ->
                        points = points + p
                        error = null
                    }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "已添加 ${points.size} 个点",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            if (points.isNotEmpty()) points = points.dropLast(1)
                        }
                    ) { Text("撤销") }
                    TextButton(
                        onClick = {
                            points = emptyList()
                            error = null
                        }
                    ) { Text("清空") }
                    TextButton(
                        onClick = {
                            points = site.route
                            error = null
                        }
                    ) { Text("载入当前") }
                }
                Text(
                    if (points.size >= 3) {
                        val length = RoutePath(points).lengthM
                        "自动闭合首尾，全长约 ${"%.0f".format(length)} 米。" +
                            if (check?.ok == true) {
                                "围栏校验通过，距边缘 ${"%.1f".format(check.clearanceM)} 米。"
                            } else {
                                "警告：${check?.message ?: "路线未通过围栏校验"}"
                            }
                    } else {
                        "在场地轮廓内依次点击添加顶点，至少 3 个。蓝色折线会自动闭合。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (points.size < 3) {
                        error = "至少需要 3 个顶点"
                        return@TextButton
                    }
                    val c = RouteValidator.check(points, site.fence)
                    if (!c.ok) {
                        error = c.message
                        return@TextButton
                    }
                    onSave(points)
                }
            ) { Text("保存路线") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
