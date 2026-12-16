package com.osorio.freemanga

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal sealed interface UpdateStatus {
    data object Checking : UpdateStatus
    data object Current : UpdateStatus
    data object Unavailable : UpdateStatus
    data class Ready(val apk: File, val version: Long) : UpdateStatus
}

internal data class InstalledVersion(val name:String,val code:Long)

internal class AppUpdate(private val context: Context) {
    private val client = OkHttpClient.Builder().callTimeout(90, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    private val file = File(context.cacheDir, "updates/FreeManga.apk")
    private val pm = context.packageManager
    @Suppress("DEPRECATION")
    private val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun installed() = pm.getPackageInfo(context.packageName, flag)

    @Suppress("DEPRECATION")
    private fun version(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    fun installedVersion():InstalledVersion{
        val info=installed()
        return InstalledVersion(info.versionName.orEmpty(),version(info))
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo) =
        (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures)
            ?.map { it.toCharsString() }?.toSet().orEmpty()

    private fun verifiedVersion(apk: File, expected: Long? = null): Long? {
        if (!apk.isFile) return null
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flag) ?: return null
        val current = installed()
        val candidate = version(archive)
        val signing = signers(current)
        return candidate.takeIf {
            archive.packageName == context.packageName && candidate > version(current) &&
                (expected == null || candidate == expected) && signing.isNotEmpty() && signing == signers(archive)
        }
    }

    suspend fun prepare(): UpdateStatus = lock.withLock {
        withContext(Dispatchers.IO) {
            var cached: UpdateStatus.Ready? = null
            try {
                cached = verifiedVersion(file)?.let { UpdateStatus.Ready(file, it) }
                val meta = readManifest()
                val expected = meta.getLong("versionCode")
                check(expected > 0 && meta.getString("applicationId") == context.packageName)
                if (cached != null && cached.version >= expected) return@withContext cached
                if (expected <= version(installed())) return@withContext UpdateStatus.Current
                val sha256 = meta.getString("sha256").lowercase()
                check(sha256.matches(Regex("[0-9a-f]{64}")))
                val url = meta.getString("apkUrl")
                check(url == "$releaseRoot/download/android-$expected/FreeManga.apk")
                val folder = file.parentFile ?: error("Missing update directory")
                check(folder.isDirectory || folder.mkdirs())
                val tmp = File(folder, "download.apk")
                try {
                    val hash = MessageDigest.getInstance("SHA-256")
                    download(url) { response ->
                        check(response.isSuccessful)
                        val body = response.body ?: error("Missing APK")
                        body.byteStream().use { input ->
                            tmp.outputStream().use { output ->
                                val buffer = ByteArray(65536)
                                var total = 0L
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    check(total <= 150L * 1024 * 1024)
                                    hash.update(buffer, 0, count)
                                    output.write(buffer, 0, count)
                                }
                            }
                        }
                    }
                    check(hash.digest().joinToString("") { "%02x".format(it) } == sha256)
                    check(verifiedVersion(tmp, expected) != null)
                    android.system.Os.rename(tmp.absolutePath, file.absolutePath)
                    UpdateStatus.Ready(file, expected)
                } finally {
                    tmp.delete()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                cached ?: UpdateStatus.Unavailable
            }
        }
    }

    private fun readManifest(): JSONObject = download("$releaseRoot/latest/download/update.json") { response ->
        check(response.isSuccessful)
        val body = response.peekBody(16385).bytes()
        check(body.size <= 16384)
        JSONObject(body.toString(Charsets.UTF_8))
    }

    private fun <T> download(start: String, read: (okhttp3.Response) -> T): T {
        var url = start.toHttpUrlOrNull() ?: error("Invalid update URL")
        repeat(6) {
            check(url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty())
            val githubPath = url.host == "github.com" &&
                url.encodedPath.startsWith("/osorio-ctrl/FreeManga/releases/")
            val assetHost = url.host == "release-assets.githubusercontent.com" ||
                url.host == "objects.githubusercontent.com"
            check(githubPath || assetHost)
            val response = client.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build()).execute()
            response.use {
                if (it.code !in listOf(301, 302, 303, 307, 308)) return read(it)
                url = url.resolve(it.header("Location") ?: error("Missing redirect")) ?: error("Invalid redirect")
            }
        }
        error("Too many redirects")
    }

    fun install(apk: File): Boolean {
        if (verifiedVersion(apk) == null) return false
        if (!pm.canRequestPackageInstalls()) {
            val settings = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settings)
            return false
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", apk)
        val installer = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(installer)
        return true
    }

    companion object {
        private const val releaseRoot = "https://github.com/osorio-ctrl/FreeManga/releases"
        private val lock = Mutex()
    }
}
