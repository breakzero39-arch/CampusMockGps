package com.campusmock.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.SigningInfo
import android.net.Uri
import android.provider.Settings
import android.util.Base64
import androidx.core.content.FileProvider
import com.campusmock.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object UpdateChecker {
    /** Public GitHub repository whose Releases provide update APKs. */
    const val REPO = "breakzero39-arch/CampusMockGps"
    val REPO_URL: String get() = "https://github.com/$REPO"

    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    suspend fun checkLatest(): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val connection = open(API)
            try {
                when (val code = connection.responseCode) {
                    200 -> {
                        val body = connection.inputStream.bufferedReader().use { it.readText() }
                        UpdateLogic.parseLatestRelease(body)
                    }

                    404 -> null // repository exists but no release yet

                    403 -> error("GitHub API 访问频率受限，请稍后再试")

                    else -> error("GitHub 返回 HTTP $code")
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    /**
     * Downloads the release APK into [targetDir]. Progress is reported 0..100 when the server
     * provides a content length.
     */
    suspend fun download(
        info: UpdateInfo,
        targetDir: File,
        onProgress: (Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val connection = open(info.downloadUrl)
        try {
            if (connection.responseCode !in 200..299) {
                error("下载失败：HTTP ${connection.responseCode}")
            }
            val total = connection.contentLengthLong
            targetDir.mkdirs()
            val target = File(targetDir, "update-${info.versionName}.apk")
            if (target.exists()) target.delete()

            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var readTotal = 0L
                    onProgress(0)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        readTotal += read
                        if (total > 0) {
                            onProgress(((readTotal * 100) / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
            onProgress(100)
            target
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Rejects APKs that are not the same package, not signed by the installed app's certificate,
     * or not actually newer. Returns an error message, or null when the APK is safe to install.
     */
    @Suppress("DEPRECATION")
    fun verify(context: Context, file: File): String? {
        val packageManager = context.packageManager
        val archive = packageManager.getPackageArchiveInfo(
            file.absolutePath,
            PackageManager.GET_SIGNING_CERTIFICATES
        ) ?: return "下载的文件不是有效 APK"

        if (archive.packageName != context.packageName) {
            return "安装包包名不匹配（${archive.packageName}）"
        }

        val downloadedSigners = signerFingerprints(archive.signingInfo)
        val installed = packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_SIGNING_CERTIFICATES
        )
        val installedSigners = signerFingerprints(installed.signingInfo)
        if (downloadedSigners.isEmpty() || downloadedSigners != installedSigners) {
            return "签名校验失败：更新包必须与当前应用使用同一签名"
        }

        val newVersion = archive.versionName ?: return "无法读取更新包版本号"
        if (!UpdateLogic.isNewer(newVersion, BuildConfig.VERSION_NAME)) {
            return "更新包版本 $newVersion 不比当前版本 ${BuildConfig.VERSION_NAME} 新"
        }
        return null
    }

    fun install(context: Context, file: File): InstallLaunch {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val opened = runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.isSuccess
            return if (opened) InstallLaunch.NEED_PERMISSION else InstallLaunch.FAILED
        }

        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            InstallLaunch.STARTED
        }.getOrDefault(InstallLaunch.FAILED)
    }

    private fun signerFingerprints(info: SigningInfo?): Set<String> =
        info?.apkContentsSigners
            ?.map { Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP) }
            ?.toSet()
            ?: emptySet()

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "CampusMockGps/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
        }
}

enum class InstallLaunch { STARTED, NEED_PERMISSION, FAILED }
