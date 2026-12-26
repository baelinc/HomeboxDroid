package app.homeboxdroid.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** Name of the Homebox custom field that records who a gift is for. */
const val GIFT_FIELD = "Gift for"

/** Homebox 0.2x exposes /v1/items + /v1/locations + /v1/labels; 0.26+ merged them into /v1/entities + /v1/tags. */
enum class ApiFlavor { LEGACY, ENTITIES }

@Serializable
data class Ref(val id: String, val name: String)

@Serializable
data class Attachment(
    val id: String,
    val type: String = "",
    val primary: Boolean = false,
    val title: String = "",
)

data class Item(
    val id: String,
    val name: String,
    val description: String = "",
    val quantity: Int = 1,
    val location: Ref? = null,
    val labels: List<Ref> = emptyList(),
    val assetId: String = "",
    val imageId: String? = null,
    val serialNumber: String = "",
    val manufacturer: String = "",
    val modelNumber: String = "",
    val notes: String = "",
    val attachments: List<Attachment> = emptyList(),
    val giftFor: String = "",
    val purchasePrice: String = "",
    val purchaseFrom: String = "",
    val purchaseDate: String = "",
    val hasDetail: Boolean = false,
    val pending: Boolean = false,
)

/** A location or label together with the number of cached items that use it. */
data class NamedCount(val id: String, val name: String, val itemCount: Int)

/** What the user edits; also the payload stored in the offline queue. */
@Serializable
data class ItemDraft(
    val remoteId: String? = null,
    val name: String = "",
    val description: String = "",
    val quantity: Int = 1,
    val locationId: String? = null,
    val labelIds: List<String> = emptyList(),
    val serialNumber: String = "",
    val manufacturer: String = "",
    val modelNumber: String = "",
    val notes: String = "",
    val giftFor: String = "",
    val purchasePrice: String = "",
    val purchaseFrom: String = "",
    val purchaseDate: String = "",
)

/** Product details found for a scanned UPC/EAN, used to pre-fill a new item. */
data class ProductInfo(
    val name: String,
    val description: String = "",
    val manufacturer: String = "",
    val modelNumber: String = "",
    val notes: String = "",
    val imageUrl: String? = null,
    val source: String = "",
)

sealed interface ScanResult {
    data class Found(val item: Item) : ScanResult
    data class Many(val items: List<Item>) : ScanResult
    data class None(val code: String) : ScanResult
}

// ---------------------------------------------------------------- JSON helpers

fun JsonObject.str(key: String): String? {
    val e = this[key]
    return if (e is JsonPrimitive && e !is JsonNull) e.content else null
}

fun JsonObject.int(key: String): Int? = str(key)?.toDoubleOrNull()?.toInt()

fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

fun parseRef(e: JsonElement?): Ref? {
    val o = e as? JsonObject ?: return null
    val id = o.str("id") ?: return null
    return Ref(id, o.str("name") ?: "")
}

/** Homebox asset ids are shown as 000-001 but some versions return the bare number. */
fun formatAssetId(raw: String?): String {
    if (raw.isNullOrBlank() || raw == "0") return ""
    if (raw.contains("-")) return raw
    val digits = raw.filter { it.isDigit() }
    if (digits.isEmpty()) return raw
    val padded = digits.padStart(6, '0')
    return padded.substring(0, padded.length - 3) + "-" + padded.substring(padded.length - 3)
}

/** Parses both ItemSummary (list) and ItemOut (detail) from either API flavor. */
fun parseItem(o: JsonObject): Item {
    val attachments = o.arr("attachments").orEmpty().mapNotNull { el ->
        val a = el as? JsonObject ?: return@mapNotNull null
        val id = a.str("id") ?: return@mapNotNull null
        Attachment(
            id = id,
            type = a.str("type") ?: "",
            primary = (a["primary"] as? JsonPrimitive)?.booleanOrNull ?: false,
            title = a.str("title") ?: "",
        )
    }
    val labels = (o.arr("labels") ?: o.arr("tags")).orEmpty().mapNotNull { parseRef(it) }
    val location = parseRef(o["location"]) ?: parseRef(o["parent"])
    val photos = attachments.filter { it.type == "photo" }
    val primary = photos.firstOrNull { it.primary } ?: photos.firstOrNull()
    val hasDetail = o.containsKey("attachments") && o.containsKey("notes")
    return Item(
        id = o.str("id") ?: "",
        name = o.str("name") ?: "",
        description = o.str("description") ?: "",
        quantity = o.int("quantity") ?: 1,
        location = location,
        labels = labels,
        assetId = formatAssetId(o.str("assetId")),
        imageId = o.str("imageId") ?: primary?.id ?: o.str("thumbnailId"),
        serialNumber = o.str("serialNumber") ?: "",
        manufacturer = o.str("manufacturer") ?: "",
        modelNumber = o.str("modelNumber") ?: "",
        notes = o.str("notes") ?: "",
        attachments = attachments,
        giftFor = o.arr("fields").orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it.str("name") == GIFT_FIELD }?.str("textValue").orEmpty(),
        purchasePrice = o.str("purchasePrice")?.toDoubleOrNull()?.takeIf { it > 0 }
            ?.let { String.format(java.util.Locale.US, "%.2f", it) }.orEmpty(),
        purchaseFrom = o.str("purchaseFrom").orEmpty(),
        purchaseDate = (o.str("purchaseDate")?.takeIf { it.isNotBlank() } ?: o.str("purchaseTime"))?.take(10)
            ?.takeIf { it.length == 10 && !it.startsWith("0001") }.orEmpty(),
        hasDetail = hasDetail,
    )
}

fun normalizeUrl(raw: String): String {
    var u = raw.trim()
    if (u.isEmpty()) return ""
    if (!u.contains("://")) u = "http://$u"
    u = u.trimEnd('/')
    if (u.endsWith("/api")) u = u.removeSuffix("/api")
    return u
}
