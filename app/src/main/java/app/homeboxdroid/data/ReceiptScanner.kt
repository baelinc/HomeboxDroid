package app.homeboxdroid.data

import android.content.Context
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlinx.coroutines.suspendCancellableCoroutine

/** One printed line of a receipt: its text, the long digit runs in it (UPC / item numbers) and its price. */
data class ReceiptRow(val text: String, val price: String?, val numbers: List<String>)

data class ReceiptScan(val rows: List<ReceiptRow>, val store: String, val date: String)

/**
 * Reads a receipt photo on the phone (ML Kit text recognition, nothing is uploaded) and pairs
 * each item line with its price. US receipts such as Walmart's print the UPC beside the price,
 * so an item can be matched by its barcode.
 */
class ReceiptScanner(private val ctx: Context) {

    private class Piece(val text: String, val left: Int, val cy: Int, val h: Int)

    suspend fun scan(uri: Uri): ReceiptScan {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val result = recognizer.process(InputImage.fromFilePath(ctx, uri)).awaitResult()
            return parse(result)
        } finally {
            recognizer.close()
        }
    }

    private fun parse(result: Text): ReceiptScan {
        val pieces = result.textBlocks.flatMap { it.lines }.mapNotNull { l ->
            val b = l.boundingBox ?: return@mapNotNull null
            Piece(l.text, b.left, b.centerY(), b.height().coerceAtLeast(1))
        }.sortedBy { it.cy }

        // Columns of one printed row come back as separate lines at the same height: glue them together.
        val rowsText = mutableListOf<String>()
        var cluster = mutableListOf<Piece>()
        fun flush() {
            if (cluster.isNotEmpty()) rowsText += cluster.sortedBy { it.left }.joinToString(" ") { it.text }
            cluster = mutableListOf()
        }
        for (p in pieces) {
            if (cluster.isNotEmpty()) {
                val avgCy = cluster.sumOf { it.cy } / cluster.size
                val avgH = cluster.sumOf { it.h } / cluster.size
                if (abs(p.cy - avgCy) > maxOf(avgH, p.h) * 0.6) flush()
            }
            cluster += p
        }
        flush()

        val rows = rowsText.map { t ->
            val price = PRICE.findAll(t).lastOrNull()?.value?.replace(',', '.')
            ReceiptRow(t.trim(), price, LONG_NUMBER.findAll(t).map { it.value }.toList())
        }
        val whole = result.text.lowercase()
        val store = STORES.firstOrNull { (key, _) -> whole.contains(key) }?.second.orEmpty()
        val date = DATE.find(result.text)?.let { m ->
            val mo = m.groupValues[1].toInt()
            val da = m.groupValues[2].toInt()
            var y = m.groupValues[3].toInt()
            if (y < 100) y += 2000
            if (mo in 1..12 && da in 1..31) "%04d-%02d-%02d".format(y, mo, da) else null
        }.orEmpty()
        return ReceiptScan(rows, store, date)
    }

    private suspend fun Task<Text>.awaitResult(): Text = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resume(it) }
        addOnFailureListener { c.resumeWithException(it) }
    }

    companion object {
        private val PRICE = Regex("""(?<!\d)\d{1,4}[.,]\d{2}(?!\d)""")
        private val LONG_NUMBER = Regex("""\d{8,14}""")
        private val DATE = Regex("""\b(\d{1,2})/(\d{1,2})/(\d{2,4})\b""")
        private val STORES = listOf(
            "walmart" to "Walmart", "wal-mart" to "Walmart", "sam's club" to "Sam's Club",
            "target" to "Target", "costco" to "Costco", "home depot" to "The Home Depot",
            "lowe's" to "Lowe's", "best buy" to "Best Buy", "kroger" to "Kroger",
            "aldi" to "Aldi", "walgreens" to "Walgreens", "cvs" to "CVS", "amazon" to "Amazon",
        )

        /** The receipt line whose printed UPC/item number matches the scanned barcode, if any. */
        fun findByBarcode(scan: ReceiptScan, barcode: String): ReceiptRow? {
            val body = barcode.filter { it.isDigit() }.trimStart('0')
            if (body.length < 8) return null
            val withoutCheck = body.dropLast(1)
            return scan.rows.firstOrNull { row ->
                row.price != null && row.numbers.any { n ->
                    val t = n.trimStart('0')
                    t == body || t == withoutCheck || (t.length >= 9 && (body.startsWith(t) || t.startsWith(body)))
                }
            }
        }
    }
}
