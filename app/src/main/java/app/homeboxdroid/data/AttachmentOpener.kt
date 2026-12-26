package app.homeboxdroid.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Downloads an attachment (e.g. a receipt) from the server and opens it in the phone's viewer. */
class AttachmentOpener(private val ctx: Context, private val http: OkHttpClient) {
    suspend fun open(url: String, title: String) {
        val file = download(url, title)
        show(file)
    }

    suspend fun download(url: String, title: String): File {
        val name = title.ifBlank { "receipt.jpg" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "photos").apply { mkdirs() }
            val out = File(dir, name)
            http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Download failed (${resp.code})")
                val body = resp.body ?: throw IOException("Empty file")
                body.byteStream().use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            }
            out
        }
    }

    private fun show(file: File) {
        val mime = when (file.extension.lowercase()) {
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            else -> "*/*"
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
