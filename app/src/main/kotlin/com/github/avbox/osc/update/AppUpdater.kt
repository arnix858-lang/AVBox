package com.github.avbox.osc.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object AppUpdater {
    private const val RELEASE_API =
        "https://api.github.com/repos/arnix858-lang/AVBox/releases/latest"
    private const val VERSION_CODE_BASE = 1000L
    private const val APK_NAME = "AVBox-update.apk"

    data class UpdateInfo(
        val versionName: String,
        val versionCode: Long,
        val apkUrl: String,
        val notes: String,
        val sha256: String?,
    )

    suspend fun check(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "AVBox-Android-Updater")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("GitHub HTTP ${connection.responseCode}")
            }
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val tag = json.optString("tag_name")
            val buildNumber = tag.substringAfterLast('-').toLongOrNull()
                ?: throw IOException("Некорректный тег обновления: $tag")
            val latestCode = VERSION_CODE_BASE + buildNumber
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val installedCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }
            if (latestCode <= installedCode) return@withContext null

            val assets = json.optJSONArray("assets") ?: throw IOException("В релизе нет APK")
            var apkUrl: String? = null
            var digestValue: String? = null
            for (index in 0 until assets.length()) {
                val asset = assets.getJSONObject(index)
                if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                    apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                    digestValue = asset.optString("digest").takeIf { it.startsWith("sha256:") }
                        ?.removePrefix("sha256:")
                    break
                }
            }
            val downloadUrl = apkUrl ?: throw IOException("В релизе не найден APK")
            UpdateInfo(
                versionName = json.optString("name").ifBlank { tag },
                versionCode = latestCode,
                apkUrl = downloadUrl,
                notes = json.optString("body").trim(),
                sha256 = digestValue,
            )
        } finally {
            connection.disconnect()
        }
    }

    suspend fun download(context: Context, update: UpdateInfo): File = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(folder, APK_NAME)
        val temporary = File(folder, "$APK_NAME.part")
        val connection = (URL(update.apkUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AVBox-Android-Updater")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("Download HTTP ${connection.responseCode}")
            }
            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output -> input.copyTo(output) }
            }
            if (!temporary.exists() || temporary.length() == 0L) {
                throw IOException("Загруженный APK пуст")
            }
            update.sha256?.let { expected ->
                val digest = MessageDigest.getInstance("SHA-256")
                temporary.inputStream().use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expected, ignoreCase = true)) {
                    throw IOException("Проверка целостности APK не пройдена")
                }
            }
            if (target.exists()) target.delete()
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
            target
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    fun installDownloaded(context: Context): Boolean {
        val apk = File(File(context.cacheDir, "updates"), APK_NAME)
        if (!apk.isFile || apk.length() == 0L) {
            throw IOException("Сначала скачайте обновление")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            return false
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }
}
