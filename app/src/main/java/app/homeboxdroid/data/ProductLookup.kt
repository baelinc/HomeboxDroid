package app.homeboxdroid.data

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Finds product details for a UPC/EAN. Order: the Homebox server's own barcode search, then the
 * free UPCitemdb trial API (100 lookups/day, no key), then Open Food Facts (groceries).
 * None of the third-party requests carry your Homebox token.
 */
class ProductLookup(private val client: HomeboxClient, private val http: OkHttpClient) {

    private suspend fun <T> attempt(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    suspend fun lookup(raw: String): ProductInfo? {
        val code = raw.filter { it.isDigit() }.ifEmpty { raw.trim() }
        if (code.isEmpty()) return null
        attempt { client.productSearch(code).firstOrNull() }?.let { return it }
        attempt { upcItemDb(code) }?.let { return it }
        return attempt { openFoodFacts(code) }
    }

    private suspend fun fetchJson(url: String): JsonObject? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url)
            .header("User-Agent", "HomeboxDroid/1.0 (https://github.com/baelinc/HomeboxDroid)")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            AppJson.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
        }
    }

    private suspend fun upcItemDb(code: String): ProductInfo? {
        val o = fetchJson("https://api.upcitemdb.com/prod/trial/lookup?upc=$code") ?: return null
        val item = o.arr("items")?.firstOrNull() as? JsonObject ?: return null
        val title = item.str("title")?.takeIf { it.isNotBlank() } ?: return null
        val image = (item.arr("images")?.firstOrNull() as? kotlinx.serialization.json.JsonPrimitive)?.content
        return ProductInfo(
            name = title.take(255),
            description = item.str("description").orEmpty().take(1000),
            manufacturer = item.str("brand").orEmpty(),
            modelNumber = item.str("model").orEmpty(),
            notes = item.str("category")?.takeIf { it.isNotBlank() }?.let { "Category: $it" }.orEmpty(),
            imageUrl = image?.takeIf { it.startsWith("http") },
            source = "UPCitemdb",
        )
    }

    private suspend fun openFoodFacts(code: String): ProductInfo? {
        val o = fetchJson(
            "https://world.openfoodfacts.org/api/v2/product/$code.json" +
                "?fields=product_name,brands,generic_name,quantity,image_front_url"
        ) ?: return null
        if (o.int("status") != 1) return null
        val p = o["product"] as? JsonObject ?: return null
        val generic = p.str("generic_name").orEmpty()
        val name = p.str("product_name")?.takeIf { it.isNotBlank() } ?: generic.takeIf { it.isNotBlank() } ?: return null
        return ProductInfo(
            name = name.take(255),
            description = generic.takeIf { it != name }.orEmpty(),
            manufacturer = p.str("brands").orEmpty().substringBefore(",").trim(),
            notes = p.str("quantity")?.takeIf { it.isNotBlank() }?.let { "Package size: $it" }.orEmpty(),
            imageUrl = p.str("image_front_url")?.takeIf { it.startsWith("http") },
            source = "Open Food Facts",
        )
    }

    /** Downloads a product picture into app cache so it can be attached like a normal photo. */
    suspend fun downloadImage(cacheDir: File, url: String): File? = attempt {
        withContext(Dispatchers.IO) {
            val dir = File(cacheDir, "photos").apply { mkdirs() }
            val out = File(dir, "product-${System.currentTimeMillis()}.jpg")
            http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("image ${resp.code}")
                val body = resp.body ?: throw IOException("empty image")
                if (body.contentLength() > 8_000_000) throw IOException("image too large")
                out.outputStream().use { body.byteStream().copyTo(it) }
            }
            out
        }
    }
}
