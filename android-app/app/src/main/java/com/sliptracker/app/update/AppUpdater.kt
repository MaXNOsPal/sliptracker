package com.sliptracker.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.sliptracker.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class ReleaseUpdateInfo(
    val versionName: String,
    val versionCode: Int?,
    val tagName: String,
    val releaseNotes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val htmlUrl: String
)

object AppUpdater {
    private const val GITHUB_LATEST_RELEASE_URL =
        "https://api.github.com/repos/MaXNOsPal/sliptracker/releases/latest"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun checkForUpdate(): Result<ReleaseUpdateInfo?> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(GITHUB_LATEST_RELEASE_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "SlipTracker-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            client.newCall(req).execute().use { res ->
                if (res.code == 404) {
                    return@withContext Result.success(null)
                }
                val bodyStr = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    return@withContext Result.failure(Exception("เช็กอัปเดตไม่สำเร็จ (HTTP ${res.code})"))
                }

                val json = JSONObject(bodyStr)
                val tagName = json.optString("tag_name", "").trim()
                val versionName = tagName.removePrefix("v").removePrefix("V").trim()
                if (versionName.isBlank()) {
                    return@withContext Result.success(null)
                }

                val rawNotes = json.optString("body", "")
                val versionCodeMatch = Regex("""versionCode\s*:\s*(\d+)""", RegexOption.IGNORE_CASE)
                    .find(rawNotes)
                val remoteVersionCode = versionCodeMatch?.groupValues?.getOrNull(1)?.toIntOrNull()

                val isNewer = when {
                    remoteVersionCode != null && remoteVersionCode != BuildConfig.VERSION_CODE ->
                        remoteVersionCode > BuildConfig.VERSION_CODE
                    else -> compareSemVer(versionName, BuildConfig.VERSION_NAME) > 0
                }
                if (!isNewer) {
                    return@withContext Result.success(null)
                }

                val assets = json.optJSONArray("assets")
                var apkUrl = ""
                var apkName = ""
                var apkSize = 0L
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkName = name
                            apkUrl = a.optString("browser_download_url", "")
                            apkSize = a.optLong("size", 0L)
                            break
                        }
                    }
                }
                if (apkUrl.isBlank()) {
                    return@withContext Result.success(null)
                }

                val cleanNotes = rawNotes
                    .replace(Regex("""<!--[\s\S]*?-->"""), "")
                    .trim()
                    .ifBlank { "ปรับปรุงประสิทธิภาพและแก้ไขบั๊กทั่วไป" }

                Result.success(
                    ReleaseUpdateInfo(
                        versionName = versionName,
                        versionCode = remoteVersionCode,
                        tagName = tagName,
                        releaseNotes = cleanNotes,
                        apkUrl = apkUrl,
                        apkName = apkName,
                        apkSizeBytes = apkSize,
                        htmlUrl = json.optString("html_url", "")
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: ReleaseUpdateInfo,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { it.delete() }

            val safeName = info.apkName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                .ifBlank { "sliptracker-update.apk" }
            val outFile = File(updatesDir, safeName)

            val req = Request.Builder()
                .url(info.apkUrl)
                .header("User-Agent", "SlipTracker-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    return@withContext Result.failure(Exception("ดาวน์โหลดไฟล์ไม่สำเร็จ (HTTP ${res.code})"))
                }
                val body = res.body ?: return@withContext Result.failure(Exception("ไม่พบเนื้อหาไฟล์ APK"))
                val totalBytes = body.contentLength().takeIf { it > 0 } ?: info.apkSizeBytes

                var downloaded = 0L
                var lastPct = -1
                val buffer = ByteArray(16 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    withContext(Dispatchers.Main) { onProgress(pct) }
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (downloaded <= 0L) {
                    outFile.delete()
                    return@withContext Result.failure(Exception("ไฟล์ที่ดาวน์โหลดว่างเปล่า"))
                }
                withContext(Dispatchers.Main) { onProgress(100) }
                Result.success(outFile)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openUnknownSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun launchInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    internal fun compareSemVer(remote: String, local: String): Int {
        val rParts = remote.split("-", "+").first().split(".").map { it.toIntOrNull() ?: 0 }
        val lParts = local.split("-", "+").first().split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r != l) return r.compareTo(l)
        }
        return 0
    }
}
