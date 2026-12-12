package app.homeboxdroid.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import app.homeboxdroid.BuildConfig
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

data class UpdateInfo(val versionCode: Int, val name: String, val apkUrl: String, val notes: String)

/**
 * Self-update from this project's GitHub Releases. CI publishes a release tagged "build-<N>" for
 * every push to main, with the signed APK attached; N is also the app's versionCode.
 */
class Updater(private val ctx: Context, private val http: OkHttpClient) {

    /** Returns the newest release if it is newer than the installed build, else null. */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@withContext null // no release published yet
            if (!resp.isSuccessful) throw IOException("GitHub returned ${resp.code} while checking for updates")
            val o = AppJson.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            val tag = o.str("tag_name") ?: return@withContext null
            val code = Regex("""(\d+)$""").find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: return@withContext null
            if (code <= BuildConfig.VERSION_CODE) return@withContext null
            val apk = o.arr("assets").orEmpty()
                .mapNotNull { it as? JsonObject }
                .firstOrNull { it.str("name")?.endsWith(".apk") == true }
                ?.str("browser_download_url") ?: return@withContext null
            UpdateInfo(code, "1.0.$code", apk, o.str("body").orEmpty())
        }
    }

    suspend fun download(info: UpdateInfo, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "HomeboxDroid-${info.versionCode}.apk")
        http.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Download failed (${resp.code})")
            val body = resp.body ?: throw IOException("Empty download")
            val total = body.contentLength()
            var done = 0L
            body.byteStream().use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done * 100 / total).toInt())
                    }
                }
            }
        }
        out
    }

    /** Opens the system installer. Returns false if the user first has to allow installs from this app. */
    fun install(apk: File): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return true
    }

    companion object {
        const val REPO = "baelinc/HomeboxDroid"
    }
}
