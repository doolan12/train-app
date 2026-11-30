package com.doolan.train.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** The newest build on GitHub. */
data class Release(val build: Int, val apkUrl: String, val notes: String?)

class UpdateException(message: String) : Exception(message)

/**
 * Checks GitHub for a newer build of the app and installs it. Every push builds `forge-N.apk` and
 * publishes it as release `build-N`; the app knows its own N from the build (BuildConfig.BUILD_NUMBER).
 * The APK is always signed with the same key, so it installs over the top and keeps all your data.
 */
object AppUpdate {
    private const val LATEST = "https://api.github.com/repos/doolan12/train-app/releases/latest"
    private const val TIMEOUT_MS = 20_000
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun latest(): Release = withContext(Dispatchers.IO) {
        val conn = URL(LATEST).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            val code = conn.responseCode
            if (code == 403 || code == 429) throw UpdateException("GitHub is busy right now. Try again in an hour.")
            if (code !in 200..299) throw UpdateException("Couldn't check for updates (error $code).")
            parseLatest(conn.inputStream.bufferedReader().use { it.readText() })
                ?: throw UpdateException("Couldn't read the latest release.")
        } catch (e: UpdateException) {
            throw e
        } catch (e: Exception) {
            throw UpdateException("Couldn't reach GitHub. Check your internet and try again.")
        } finally {
            conn.disconnect()
        }
    }

    /** Reads GitHub's latest-release reply: tag "build-42" with a forge-42.apk file. */
    fun parseLatest(text: String): Release? {
        val o = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val build = (o["tag_name"] as? JsonPrimitive)?.content?.removePrefix("build-")?.toIntOrNull() ?: return null
        val url = (o["assets"] as? JsonArray)
            ?.mapNotNull { ((it as? JsonObject)?.get("browser_download_url") as? JsonPrimitive)?.content }
            ?.firstOrNull { it.endsWith(".apk") } ?: return null
        val notes = (o["body"] as? JsonPrimitive)?.content
            ?.lines()?.filterNot { it.startsWith("Co-Authored-By") || it.startsWith("Claude-Session") }
            ?.joinToString("\n")?.trim()?.takeIf { it.isNotEmpty() }
        return Release(build, url, notes)
    }

    /** Downloads the APK into the app's cache, reporting progress from 0 to 1. */
    suspend fun download(context: Context, release: Release, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() } // only keep the newest
            val file = File(dir, "forge-${release.build}.apk")
            val conn = URL(release.apkUrl).openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = true
                conn.connectTimeout = TIMEOUT_MS
                conn.readTimeout = 60_000
                if (conn.responseCode !in 200..299) throw UpdateException("Download failed (error ${conn.responseCode}).")
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress(done.toFloat() / total)
                        }
                    }
                }
                file
            } catch (e: UpdateException) {
                throw e
            } catch (e: Exception) {
                file.delete()
                throw UpdateException("The download stopped. Check your internet and try again.")
            } finally {
                conn.disconnect()
            }
        }

    /** Android asks once for permission to install apps from Forge. */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** Opens Android's installer for the downloaded APK. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
