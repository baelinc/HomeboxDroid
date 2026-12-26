package app.homeboxdroid.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.max

object ImageUtil {
    /** Receipts keep more resolution than photos so the print stays readable; PDFs are copied as-is. */
    fun importReceipt(ctx: Context, uri: Uri): File {
        if (ctx.contentResolver.getType(uri) == "application/pdf") {
            val dir = File(ctx.filesDir, "pending").apply { mkdirs() }
            val out = File(dir, "receipt-${UUID.randomUUID()}.pdf")
            val input = ctx.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open the selected receipt")
            input.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            return out
        }
        val img = importPhoto(ctx, uri, maxSide = 3000)
        val renamed = File(img.parentFile, img.name.replace("photo-", "receipt-"))
        return if (img.renameTo(renamed)) renamed else img
    }

    /**
     * Copies a picked/captured photo into app storage, applies its EXIF rotation and
     * downsizes it so uploads over Wi-Fi stay quick and under Homebox's upload limit.
     */
    fun importPhoto(ctx: Context, uri: Uri, maxSide: Int = 2048): File {
        val dir = File(ctx.filesDir, "pending").apply { mkdirs() }
        val out = File(dir, "photo-${UUID.randomUUID()}.jpg")
        val resolver = ctx.contentResolver

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // decodeStream returns null in bounds-only mode, so check the stream itself, not the result.
        val stream = resolver.openInputStream(uri) ?: throw IOException("Cannot open the selected photo")
        stream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("The selected file is not a readable image")
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2

        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IOException("Cannot decode image")

        val orientation = resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL

        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
        }
        val scale = maxSide.toFloat() / max(bmp.width, bmp.height)
        if (scale < 1f) m.postScale(scale, scale)
        if (!m.isIdentity) {
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (rotated !== bmp) bmp.recycle()
            bmp = rotated
        }
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bmp.recycle()
        return out
    }
}
