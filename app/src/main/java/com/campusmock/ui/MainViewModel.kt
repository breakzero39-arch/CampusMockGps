package com.campusmock.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.campusmock.BuildConfig
import com.campusmock.core.Geo
import com.campusmock.core.LatLng
import com.campusmock.core.Oval
import com.campusmock.core.Presets
import com.campusmock.core.RouteFiles
import com.campusmock.core.RoutePath
import com.campusmock.core.RouteValidator
import com.campusmock.core.SimConfig
import com.campusmock.core.Site
import com.campusmock.data.SiteStore
import com.campusmock.service.Engine
import com.campusmock.service.MockLocationService
import com.campusmock.service.MockPermission
import com.campusmock.service.SimPlan
import com.campusmock.update.InstallLaunch
import com.campusmock.update.UpdateChecker
import com.campusmock.update.UpdateInfo
import com.campusmock.update.UpdateLogic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class UpdateState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val progress: Int = 0,
    val newVersion: UpdateInfo? = null,
    val readyToInstall: Boolean = false,
    val status: String? = null
)

data class UiState(
    val sites: List<Site> = emptyList(),
    val selectedId: String = "",
    val speedKmh: Float = 6f,
    val clockwise: Boolean = true,
    val cycles: Int = 0,
    val intervalMs: Long = 1000L,
    val sensorMode: Boolean = false,
    val mockGranted: Boolean = false,
    val engine: Engine.Snapshot = Engine.Snapshot(),
    val update: UpdateState = UpdateState(),
    val error: String? = null,
    val notice: String? = null
) {
    val site: Site? get() = sites.firstOrNull { it.id == selectedId }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SiteStore(application)
    private val initialSites = store.loadSites()
    private val initialId = store.selectedId?.takeIf { id -> initialSites.any { it.id == id } }
        ?: initialSites.first().id

    private val _state = MutableStateFlow(
        UiState(
            sites = initialSites,
            selectedId = initialId,
            speedKmh = store.speedKmh,
            clockwise = store.clockwise,
            cycles = store.cycles,
            intervalMs = store.intervalMs,
            sensorMode = store.sensorMode,
            mockGranted = MockPermission.isGranted(application)
        )
    )
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            Engine.state.collect { snapshot ->
                _state.update { it.copy(engine = snapshot) }
            }
        }
    }

    // ---------------------------------------------------------------- settings

    fun selectSite(id: String) {
        if (_state.value.sites.none { it.id == id }) return
        store.selectedId = id
        _state.update { it.copy(selectedId = id) }
    }

    fun setSpeed(value: Float) {
        val v = value.coerceIn(1f, 12f)
        store.speedKmh = v
        _state.update { it.copy(speedKmh = v) }
    }

    fun setClockwise(value: Boolean) {
        store.clockwise = value
        _state.update { it.copy(clockwise = value) }
    }

    fun setCycles(value: Int) {
        val v = value.coerceIn(0, 999)
        store.cycles = v
        _state.update { it.copy(cycles = v) }
    }

    fun setInterval(value: Long) {
        val v = value.coerceIn(200L, 10_000L)
        store.intervalMs = v
        _state.update { it.copy(intervalMs = v) }
    }

    fun setSensorMode(value: Boolean) {
        store.sensorMode = value
        _state.update { it.copy(sensorMode = value) }
    }

    fun refreshMockPermission() {
        val granted = MockPermission.isGranted(getApplication())
        _state.update { it.copy(mockGranted = granted) }
    }

    // ---------------------------------------------------------------- sites

    private fun updateSite(transform: (Site) -> Site) {
        val id = _state.value.selectedId
        val sites = _state.value.sites.map { if (it.id == id) transform(it) else it }
        store.saveSites(sites)
        _state.update { it.copy(sites = sites) }
    }

    fun setFence(vertices: List<LatLng>, calibrated: Boolean) {
        updateSite { it.copy(fence = vertices, calibrated = calibrated) }
        notice("围栏已保存（${vertices.size} 个顶点）")
    }

    fun setRoute(points: List<LatLng>) {
        val site = _state.value.site ?: return
        val check = RouteValidator.check(points, site.fence)
        if (!check.ok) {
            showError("无法保存路线：${check.message}")
            return
        }
        updateSite { it.copy(route = points, oval = null) }
        val length = RoutePath(points).lengthM
        notice(
            "路线已保存：${points.size} 个点，全长 ${"%.0f".format(length)} 米，" +
                "距围栏 ${"%.1f".format(check.clearanceM)} 米"
        )
    }

    fun generateOval(oval: Oval) {
        if (oval.semiMajorM <= 5 || oval.semiMinorM <= 2) {
            showError("椭圆半轴过小，请填写大于 5 米 / 2 米的数值")
            return
        }
        val points = Geo.ellipsePoints(oval, 180)
        updateSite { it.copy(route = points, oval = oval) }
        val site = _state.value.site ?: return
        val check = RouteValidator.check(points, site.fence)
        if (check.ok) {
            val length = RoutePath(points).lengthM
            notice("已生成椭圆路线：全长 ${"%.0f".format(length)} 米，围栏余量 ${"%.1f".format(check.clearanceM)} 米")
        } else {
            showError("已生成路线，但未通过围栏校验：${check.message}")
        }
    }

    fun resetSelectedSite() {
        val current = _state.value.site ?: return
        val preset = Presets.byId(current.id) ?: return
        updateSite { preset }
        notice("已恢复 OSM 预设：${preset.name}")
    }

    // ---------------------------------------------------------------- import / export

    fun importRoute(text: String, fileName: String) {
        val site = _state.value.site ?: return
        val points = when {
            text.trimStart().startsWith("{") || text.trimStart().startsWith("[") -> {
                val data = runCatching { RouteFiles.parseGeoJson(text) }
                    .getOrElse { showError("GeoJSON 解析失败：${it.message}"); return }
                data.lines.maxByOrNull { it.size }
            }

            else -> runCatching { RouteFiles.parseGpx(text) }
                .getOrElse { showError("GPX 解析失败：${it.message}"); return }
        } ?: run {
            showError("文件中没有找到可用的路线（需要 LineString 或 GPX 轨迹）")
            return
        }

        if (!RouteValidator.isImportClosed(points)) {
            showError(
                "路线不闭合：首尾相距 " +
                    "${"%.1f".format(Geo.distance(points.first(), points.last()))} 米。" +
                    "请导入闭合环形轨迹，或使用「生成椭圆」。"
            )
            return
        }

        val ring = RouteValidator.normalizeRing(points)
        if (ring.size < 3) {
            showError("路线点数不足（至少 3 个）")
            return
        }
        val check = RouteValidator.check(ring, site.fence)
        if (!check.ok) {
            showError("导入已取消：${check.message}")
            return
        }
        updateSite { it.copy(route = ring, oval = null) }
        val length = RoutePath(ring).lengthM
        notice("已导入 $fileName：${ring.size} 个点，全长 ${"%.0f".format(length)} 米")
    }

    fun importFence(text: String, fileName: String) {
        val data = runCatching { RouteFiles.parseGeoJson(text) }
            .getOrElse { showError("GeoJSON 解析失败：${it.message}"); return }
        val polygon = data.polygons.maxByOrNull { it.size }
        if (polygon == null) {
            showError("文件中没有 Polygon 围栏")
            return
        }
        val ring = RouteValidator.normalizeRing(polygon)
        if (ring.size < 3) {
            showError("围栏顶点不足（至少 3 个）")
            return
        }
        updateSite { it.copy(fence = ring, calibrated = false) }
        val site = _state.value.site ?: return
        val check = RouteValidator.check(site.route, site.fence)
        if (check.ok) {
            notice("已导入围栏：${ring.size} 个顶点，当前路线仍在围栏内")
        } else {
            showError("围栏已导入，但当前路线越界：${check.message}")
        }
    }

    fun exportGpx(): String? {
        val site = _state.value.site ?: return null
        return runCatching { RouteFiles.toGpx(site.name, site.route) }
            .getOrElse { showError("导出失败：${it.message}"); null }
    }

    fun exportGeoJson(): String? {
        val site = _state.value.site ?: return null
        return runCatching { RouteFiles.toGeoJson(site.name, site.fence, site.route) }
            .getOrElse { showError("导出失败：${it.message}"); null }
    }

    // ---------------------------------------------------------------- engine

    fun startSimulation(context: Context) {
        if (Engine.state.value.active) return
        val s = _state.value
        val site = s.site ?: run {
            showError("请选择场地")
            return
        }
        val check = RouteValidator.check(site.route, site.fence)
        if (!check.ok) {
            showError("无法开始：${check.message}")
            return
        }
        if (!MockPermission.isGranted(context)) {
            showError(
                "未授权模拟位置。请打开系统「开发者选项」，在「选择模拟位置信息应用」中选择本应用后再试。"
            )
            return
        }
        if (Build.VERSION.SDK_INT >= 34 &&
            context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            showError("Android 14 及以上运行前台定位服务需要授予定位权限")
            return
        }
        if (s.sensorMode &&
            context.checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            showError("需要「身体活动」权限才能用真实步数驱动")
            return
        }
        if (check.clearanceM < 1.0) {
            notice("提示：路线距围栏边缘仅 ${"%.1f".format(check.clearanceM)} 米")
        }

        Engine.plan = SimPlan(
            siteName = site.name,
            route = site.route,
            config = SimConfig(
                speedKmh = s.speedKmh.toDouble(),
                clockwise = s.clockwise,
                cycles = s.cycles,
                intervalMs = s.intervalMs,
                sensorMode = s.sensorMode
            )
        )
        try {
            context.startForegroundService(
                Intent(context, MockLocationService::class.java)
                    .setAction(MockLocationService.ACTION_START)
            )
        } catch (t: Throwable) {
            Engine.plan = null
            showError("无法启动前台服务：${t.message ?: t.javaClass.simpleName}")
        }
    }

    fun pauseSimulation(context: Context) = sendAction(context, MockLocationService.ACTION_PAUSE)

    fun resumeSimulation(context: Context) = sendAction(context, MockLocationService.ACTION_RESUME)

    fun stopSimulation(context: Context) = sendAction(context, MockLocationService.ACTION_STOP)

    private fun sendAction(context: Context, action: String) {
        runCatching {
            context.startService(
                Intent(context, MockLocationService::class.java).setAction(action)
            )
        }.onFailure { showError("服务操作失败：${it.message}") }
    }

    // ---------------------------------------------------------------- messages

    fun showError(message: String) {
        _state.update { it.copy(error = message) }
    }

    fun consumeError() {
        _state.update { it.copy(error = null) }
    }

    private fun notice(message: String) {
        _state.update { it.copy(notice = message) }
    }

    fun consumeNotice() {
        _state.update { it.copy(notice = null) }
    }

    fun consumeEngineMessage() {
        Engine.clearMessage()
    }

    // ---------------------------------------------------------------- in-app update

    private var downloadedApk: File? = null

    fun checkForUpdates() {
        val s = _state.value
        if (s.update.checking || s.update.downloading) return
        _state.update {
            it.copy(
                update = it.update.copy(
                    checking = true,
                    newVersion = null,
                    readyToInstall = false,
                    status = "正在访问 GitHub Releases…"
                )
            )
        }
        viewModelScope.launch {
            val result = UpdateChecker.checkLatest()
            _state.update { st ->
                val failure = result.exceptionOrNull()
                val info = result.getOrNull()
                val update = when {
                    failure != null -> st.update.copy(
                        checking = false,
                        status = "检查失败：${failure.message ?: "网络错误"}"
                    )

                    info == null -> st.update.copy(
                        checking = false,
                        status = "GitHub 上还没有可用的 Release"
                    )

                    UpdateLogic.isNewer(info.versionName, BuildConfig.VERSION_NAME) ->
                        st.update.copy(
                            checking = false,
                            newVersion = info,
                            status = "发现新版本 v${info.versionName}"
                        )

                    else -> st.update.copy(
                        checking = false,
                        status = "已是最新版本 v${BuildConfig.VERSION_NAME}"
                    )
                }
                st.copy(update = update)
            }
        }
    }

    fun downloadUpdate() {
        val s = _state.value
        val info = s.update.newVersion ?: return
        if (s.update.downloading) return
        _state.update {
            it.copy(
                update = it.update.copy(
                    downloading = true,
                    progress = 0,
                    readyToInstall = false,
                    status = "正在下载 v${info.versionName}…"
                )
            )
        }
        viewModelScope.launch {
            val result = runCatching {
                UpdateChecker.download(
                    info = info,
                    targetDir = File(getApplication<Application>().cacheDir, "updates")
                ) { percent ->
                    _state.update { st ->
                        st.copy(update = st.update.copy(progress = percent))
                    }
                }
            }
            val file = result.getOrNull()
            if (file == null) {
                _state.update {
                    it.copy(
                        update = it.update.copy(
                            downloading = false,
                            progress = 0,
                            status = "下载失败：${result.exceptionOrNull()?.message ?: "未知错误"}"
                        )
                    )
                }
                return@launch
            }

            val problem = UpdateChecker.verify(getApplication(), file)
            if (problem != null) {
                file.delete()
                _state.update {
                    it.copy(
                        update = it.update.copy(
                            downloading = false,
                            progress = 0,
                            status = "已拒绝安装：$problem"
                        )
                    )
                }
            } else {
                downloadedApk = file
                _state.update {
                    it.copy(
                        update = it.update.copy(
                            downloading = false,
                            progress = 100,
                            readyToInstall = true,
                            status = "下载完成，签名与版本已校验"
                        )
                    )
                }
            }
        }
    }

    fun installUpdate() {
        val file = downloadedApk ?: return
        when (UpdateChecker.install(getApplication(), file)) {
            InstallLaunch.STARTED -> _state.update {
                it.copy(update = it.update.copy(status = "已打开系统安装器"))
            }

            InstallLaunch.NEED_PERMISSION -> _state.update {
                it.copy(
                    update = it.update.copy(
                        status = "请在系统设置中允许本应用安装未知应用，然后再次点击“安装更新”"
                    )
                )
            }

            InstallLaunch.FAILED -> _state.update {
                it.copy(update = it.update.copy(status = "无法启动系统安装器"))
            }
        }
    }
}
