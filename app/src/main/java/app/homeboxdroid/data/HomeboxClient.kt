package app.homeboxdroid.data

import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody

open class ApiException(val code: Int, message: String) : IOException(message)
class UnauthorizedException : ApiException(401, "Not authorized")

/**
 * Thin Homebox REST client. It speaks both the legacy (/v1/items, /v1/locations, /v1/labels)
 * and the 0.26+ unified (/v1/entities, /v1/tags) API; the flavor is detected after login.
 */
class HomeboxClient(private val session: SessionStore, private val http: OkHttpClient) {
    private val jsonType = "application/json".toMediaType()

    private val flavor get() = session.current.flavor
    private val itemsPath get() = if (flavor == ApiFlavor.ENTITIES) "/v1/entities" else "/v1/items"

    // ------------------------------------------------------------------ plumbing

    private suspend fun execute(req: Request): String = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            when {
                resp.code == 401 -> throw UnauthorizedException()
                !resp.isSuccessful -> throw ApiException(resp.code, text.take(300).ifBlank { resp.message })
                else -> text
            }
        }
    }

    private fun urlFor(path: String, query: Map<String, String> = emptyMap()) =
        "${session.current.serverUrl}/api$path".toHttpUrl().newBuilder().apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()

    private fun get(path: String, query: Map<String, String> = emptyMap()) =
        Request.Builder().url(urlFor(path, query)).get().build()

    private fun send(method: String, path: String, body: RequestBody?) =
        Request.Builder().url(urlFor(path)).method(method, body).build()

    // Send bytes, not a String: String.toRequestBody() appends "; charset=utf-8" to the media type, and
    // Homebox's login matches the Content-Type header exactly ("application/json").
    private fun jsonBody(o: JsonObject): RequestBody = o.toString().toByteArray(Charsets.UTF_8).toRequestBody(jsonType)

    private fun parse(text: String): JsonElement = AppJson.parseToJsonElement(text)

    private fun asBearer(token: String) = if (token.startsWith("Bearer ", ignoreCase = true)) token else "Bearer $token"

    // ------------------------------------------------------------------ auth

    suspend fun login(serverUrl: String, user: String, pass: String): Session {
        val body = buildJsonObject {
            put("username", user)
            put("password", pass)
            put("stayLoggedIn", true)
        }
        val req = Request.Builder().url("$serverUrl/api/v1/users/login").post(jsonBody(body)).build()
        val text = try {
            execute(req)
        } catch (e: UnauthorizedException) {
            throw ApiException(401, "Invalid username or password")
        }
        val token = parse(text).jsonObject.str("token") ?: throw ApiException(0, "Login response had no token")
        return Session(serverUrl = serverUrl, token = asBearer(token), username = user)
    }

    /** Homebox 0.26+ can mint static API keys; they are sent as a bearer token. */
    fun apiKeySession(serverUrl: String, key: String) =
        Session(serverUrl = serverUrl, token = asBearer(key.trim()), username = "API key")

    suspend fun verifySelf() {
        execute(get("/v1/users/self"))
    }

    suspend fun detectFlavor(): ApiFlavor {
        val text = try {
            execute(get("/v1/entities", mapOf("pageSize" to "1")))
        } catch (e: UnauthorizedException) {
            throw e
        } catch (e: ApiException) {
            return ApiFlavor.LEGACY
        }
        val isJsonWithItems = runCatching { parse(text).jsonObject.containsKey("items") }.getOrDefault(false)
        return if (isJsonWithItems) ApiFlavor.ENTITIES else ApiFlavor.LEGACY
    }

    // ------------------------------------------------------------------ reads

    suspend fun fetchAllItems(): List<Item> {
        val out = mutableListOf<Item>()
        var page = 1
        while (true) {
            val o = parse(execute(get(itemsPath, mapOf("page" to "$page", "pageSize" to "100")))).jsonObject
            val arr = o.arr("items") ?: break
            arr.forEach { (it as? JsonObject)?.let { j -> out += parseItem(j) } }
            val total = o.int("total") ?: out.size
            if (arr.isEmpty() || out.size >= total) break
            page++
        }
        return out
    }

    suspend fun fetchLocations(): List<Ref> {
        val req = if (flavor == ApiFlavor.ENTITIES) {
            get("/v1/entities", mapOf("isLocation" to "true", "pageSize" to "1000"))
        } else {
            get("/v1/locations")
        }
        val el = parse(execute(req))
        val arr = (el as? JsonArray) ?: (el as? JsonObject)?.arr("items") ?: JsonArray(emptyList())
        return arr.mapNotNull { parseRef(it) }
    }

    suspend fun fetchLabels(): List<Ref> {
        val paths = if (flavor == ApiFlavor.ENTITIES) listOf("/v1/tags", "/v1/labels") else listOf("/v1/labels", "/v1/tags")
        var last: ApiException? = null
        for (p in paths) {
            try {
                val el = parse(execute(get(p)))
                val arr = (el as? JsonArray) ?: (el as? JsonObject)?.arr("items") ?: JsonArray(emptyList())
                return arr.mapNotNull { parseRef(it) }
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: ApiException) {
                last = e
            }
        }
        throw last ?: ApiException(0, "Could not load labels")
    }

    suspend fun getItem(id: String): Item =
        parseItem(parse(execute(get("$itemsPath/$id"))).jsonObject)

    suspend fun searchItems(q: String): List<Item> {
        val o = parse(execute(get(itemsPath, mapOf("q" to q, "pageSize" to "25")))).jsonObject
        return o.arr("items").orEmpty().mapNotNull { (it as? JsonObject)?.let(::parseItem) }
    }

    suspend fun assetLookup(assetId: String): List<Item> {
        val o = parse(execute(get("/v1/assets/$assetId"))).jsonObject
        return o.arr("items").orEmpty().mapNotNull { (it as? JsonObject)?.let(::parseItem) }
    }

    /** Homebox's built-in barcode lookup (needs no key on the phone; the server does the search). */
    suspend fun productSearch(code: String): List<ProductInfo> {
        val arr = parse(execute(get("/v1/products/search-from-barcode", mapOf("data" to code)))) as? JsonArray
            ?: return emptyList()
        return arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val item = o["item"] as? JsonObject ?: return@mapNotNull null
            val name = item.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ProductInfo(
                name = name,
                description = item.str("description").orEmpty(),
                manufacturer = o.str("manufacturer").orEmpty(),
                modelNumber = o.str("modelNumber").orEmpty(),
                notes = o.str("notes").orEmpty(),
                imageUrl = o.str("imageURL")?.takeIf { it.isNotBlank() },
                source = o.str("search_engine_name")?.takeIf { it.isNotBlank() } ?: "your Homebox server",
            )
        }
    }

    // ------------------------------------------------------------------ writes

    private fun JsonObjectBuilder.locationAndLabels(d: ItemDraft) {
        val ids = JsonArray(d.labelIds.map { JsonPrimitive(it) })
        if (flavor == ApiFlavor.ENTITIES) {
            d.locationId?.let { put("parentId", it) }
            put("tagIds", ids)
        } else {
            d.locationId?.let { put("locationId", it) }
            put("labelIds", ids)
        }
    }

    suspend fun createItem(d: ItemDraft): String {
        val body = buildJsonObject {
            put("name", d.name)
            put("description", d.description)
            put("quantity", d.quantity)
            locationAndLabels(d)
        }
        val o = parse(execute(send("POST", itemsPath, jsonBody(body)))).jsonObject
        return o.str("id") ?: throw ApiException(0, "Create returned no id")
    }

    /**
     * Homebox PUT replaces the whole record, so start from the current server copy and
     * overwrite only the fields the app edits.
     */
    suspend fun updateItem(id: String, d: ItemDraft) {
        val cur = parse(execute(get("$itemsPath/$id"))).jsonObject
        val drop = setOf(
            "location", "parent", "labels", "tags", "attachments", "children", "entityType",
            "createdAt", "updatedAt", "imageId", "thumbnailId", "itemCount", "path", "totalPrice",
        )
        val body = buildJsonObject {
            cur.forEach { (k, v) -> if (k !in drop) put(k, v) }
            put("name", d.name)
            put("description", d.description)
            put("quantity", d.quantity)
            put("serialNumber", d.serialNumber)
            put("manufacturer", d.manufacturer)
            put("modelNumber", d.modelNumber)
            put("notes", d.notes)
            put("purchasePrice", d.purchasePrice.replace(",", ".").toDoubleOrNull() ?: 0.0)
            put("purchaseFrom", d.purchaseFrom.trim())
            if (d.purchaseDate.isNotBlank()) {
                // 0.26+ (entities API) renamed purchaseTime to purchaseDate.
                put(if (flavor == ApiFlavor.ENTITIES) "purchaseDate" else "purchaseTime", d.purchaseDate.trim())
            }
            // "Gift for" lives in a Homebox custom field; keep every other custom field untouched.
            val otherFields = cur.arr("fields").orEmpty().filter { (it as? JsonObject)?.str("name") != GIFT_FIELD }
            val giftField = d.giftFor.trim().takeIf { it.isNotEmpty() }?.let { who ->
                buildJsonObject {
                    put("name", GIFT_FIELD)
                    put("type", "text")
                    put("textValue", who)
                    put("numberValue", 0)
                    put("booleanValue", false)
                    put("timeValue", "0001-01-01T00:00:00Z")
                }
            }
            put("fields", JsonArray(otherFields + listOfNotNull(giftField)))
            if (flavor == ApiFlavor.LEGACY) {
                parseRef(cur["parent"])?.let { put("parentId", it.id) }
            }
            locationAndLabels(d)
        }
        execute(send("PUT", "$itemsPath/$id", jsonBody(body)))
    }

    suspend fun deleteAttachment(itemId: String, attachmentId: String) {
        execute(send("DELETE", "$itemsPath/$itemId/attachments/$attachmentId", null))
    }

    suspend fun deleteItem(id: String) {
        execute(send("DELETE", "$itemsPath/$id", null))
    }

    suspend fun uploadPhoto(itemId: String, file: File, primary: Boolean) =
        uploadAttachment(itemId, file, "photo", primary)

    /** type is a Homebox attachment type: "photo", "receipt", "manual", "warranty" or "attachment". */
    suspend fun uploadAttachment(itemId: String, file: File, type: String, primary: Boolean) {
        val mime = if (file.extension.equals("pdf", true)) "application/pdf" else "image/jpeg"
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.asRequestBody(mime.toMediaType()))
            .addFormDataPart("type", type)
            .addFormDataPart("name", file.name)
            .addFormDataPart("primary", primary.toString())
            .build()
        execute(send("POST", "$itemsPath/$itemId/attachments", form))
    }
}
