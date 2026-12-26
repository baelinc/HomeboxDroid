package app.homeboxdroid.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import androidx.work.ListenableWorker
import app.homeboxdroid.data.db.AppDatabase
import app.homeboxdroid.data.db.ItemEntity
import app.homeboxdroid.data.db.LabelEntity
import app.homeboxdroid.data.db.LocationEntity
import app.homeboxdroid.data.db.PendingEntity
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

fun ItemEntity.toItem() = Item(
    id = id,
    name = name,
    description = description,
    quantity = quantity,
    location = locationId?.let { Ref(it, locationName) },
    labels = runCatching { AppJson.decodeFromString<List<Ref>>(labelsJson) }.getOrDefault(emptyList()),
    assetId = assetId,
    imageId = imageId,
    serialNumber = serialNumber,
    manufacturer = manufacturer,
    modelNumber = modelNumber,
    notes = notes,
    giftFor = giftFor,
    purchasePrice = purchasePrice,
    purchaseFrom = purchaseFrom,
    purchaseDate = purchaseDate,
    attachments = runCatching { AppJson.decodeFromString<List<Attachment>>(attachmentsJson) }.getOrDefault(emptyList()),
    hasDetail = hasDetail,
)

fun Item.toEntity() = ItemEntity(
    id = id,
    name = name,
    description = description,
    quantity = quantity,
    locationId = location?.id,
    locationName = location?.name.orEmpty(),
    labelIds = labels.joinToString("") { "|${it.id}|" },
    labelsJson = AppJson.encodeToString(labels),
    assetId = assetId,
    imageId = imageId,
    serialNumber = serialNumber,
    manufacturer = manufacturer,
    modelNumber = modelNumber,
    notes = notes,
    giftFor = giftFor,
    purchasePrice = purchasePrice,
    purchaseFrom = purchaseFrom,
    purchaseDate = purchaseDate,
    attachmentsJson = AppJson.encodeToString(attachments),
    hasDetail = hasDetail,
)

/**
 * Offline-first access to the inventory: reads come from Room, writes go into a queue
 * that [syncPending] pushes to the server whenever it can be reached.
 */
class Repository(
    private val ctx: Context,
    private val session: SessionStore,
    private val client: HomeboxClient,
    private val db: AppDatabase,
) {
    private val items = db.items()
    private val refs = db.refs()
    private val pendingDao = db.pending()

    // ------------------------------------------------------------------ observe

    fun observeItems(q: String, loc: String?, label: String?): Flow<List<Item>> =
        combine(items.observe(q, loc, label), pendingDao.observeAll()) { rows, pending ->
            val queued = pending.filter { it.remoteId == null && it.error == null }.mapNotNull { p ->
                val d = runCatching { AppJson.decodeFromString<ItemDraft>(p.draftJson) }.getOrNull() ?: return@mapNotNull null
                if (q.isNotEmpty() && !d.name.contains(q, ignoreCase = true)) return@mapNotNull null
                if (loc != null && d.locationId != loc) return@mapNotNull null
                if (label != null && label !in d.labelIds) return@mapNotNull null
                Item(id = "pending:${p.id}", name = d.name, quantity = d.quantity, description = d.description, pending = true)
            }
            queued + rows.map { it.toItem() }
        }

    fun observeItem(id: String): Flow<Item?> = items.observeOne(id).map { it?.toItem() }
    fun observeLocations() = refs.observeLocations()
    fun observeLabels() = refs.observeLabels()
    fun observePending() = pendingDao.observeAll()

    suspend fun getCached(id: String): Item? = items.get(id)?.toItem()
    suspend fun locationsOnce(): List<Ref> = refs.locationsOnce().map { Ref(it.id, it.name) }

    // ------------------------------------------------------------------ sync from server

    /** Pulls every item, location and label into the local cache. */
    suspend fun refreshAll() = withContext(Dispatchers.IO) {
        val flavor = client.detectFlavor()
        if (flavor != session.current.flavor) session.update(session.current.copy(flavor = flavor))

        val remote = client.fetchAllItems()
        val locations = client.fetchLocations()
        val labels = client.fetchLabels()

        val detailed = items.allDetailed().associateBy { it.id }
        val queuedIds = pendingDao.getAll().mapNotNull { it.remoteId }.toSet()
        val merged = remote.map { r ->
            val e = r.toEntity()
            val old = detailed[e.id]
            when {
                old != null && e.id in queuedIds -> old // keep the optimistic local edit
                old != null -> e.copy(
                    serialNumber = old.serialNumber,
                    manufacturer = old.manufacturer,
                    modelNumber = old.modelNumber,
                    notes = old.notes,
                    giftFor = old.giftFor,
                    purchasePrice = old.purchasePrice,
                    purchaseFrom = old.purchaseFrom,
                    purchaseDate = old.purchaseDate,
                    attachmentsJson = old.attachmentsJson,
                    hasDetail = true,
                )
                else -> e
            }
        }
        db.withTransaction {
            items.clear()
            items.insertAll(merged)
            refs.clearLocations()
            refs.insertLocations(locations.map { LocationEntity(it.id, it.name) })
            refs.clearLabels()
            refs.insertLabels(labels.map { LabelEntity(it.id, it.name) })
        }
    }

    /** Fetches full details for one item; falls back to the cached copy when offline. */
    suspend fun deleteAttachment(itemId: String, attachmentId: String) {
        withContext(Dispatchers.IO) { client.deleteAttachment(itemId, attachmentId) }
        runCatching { loadDetail(itemId) }
    }

    /** Fetches full records (custom fields, price) so the Gifts view can see "Gift for". Network errors stop it. */
    suspend fun loadDetails(force: Boolean, onProgress: (done: Int, total: Int) -> Unit) {
        val all = items.observe("", null, null).first()
        val todo = all.filter { force || !it.hasDetail }
        todo.forEachIndexed { i, e ->
            onProgress(i, todo.size)
            loadDetail(e.id)
        }
        onProgress(todo.size, todo.size)
    }

    suspend fun loadDetail(id: String): Item = withContext(Dispatchers.IO) {
        try {
            val fresh = client.getItem(id).copy(hasDetail = true)
            items.upsert(fresh.toEntity())
            fresh
        } catch (e: UnauthorizedException) {
            throw e
        } catch (e: IOException) {
            items.get(id)?.toItem() ?: throw e
        }
    }

    // ------------------------------------------------------------------ writes (queued)

    suspend fun enqueueSave(draft: ItemDraft, photos: List<Uri>, receipts: List<Uri> = emptyList()) = withContext(Dispatchers.IO) {
        val files = photos.map { ImageUtil.importPhoto(ctx, it).absolutePath }
        val receiptFiles = receipts.map { ImageUtil.importReceipt(ctx, it).absolutePath }

        val remoteId = draft.remoteId
        if (remoteId != null) {
            // Optimistic local update so the UI reflects the edit immediately.
            items.get(remoteId)?.let { old ->
                val locName = refs.locationsOnce().firstOrNull { it.id == draft.locationId }?.name ?: old.locationName
                val allLabels = AppJson.decodeFromString<List<Ref>>(old.labelsJson)
                val labels = allLabels.filter { it.id in draft.labelIds }
                items.upsert(
                    old.copy(
                        name = draft.name,
                        description = draft.description,
                        quantity = draft.quantity,
                        locationId = draft.locationId,
                        locationName = locName,
                        labelIds = draft.labelIds.joinToString("") { "|$it|" },
                        labelsJson = AppJson.encodeToString(labels),
                        serialNumber = draft.serialNumber,
                        manufacturer = draft.manufacturer,
                        modelNumber = draft.modelNumber,
                        notes = draft.notes,
                        giftFor = draft.giftFor.trim(),
                        purchasePrice = draft.purchasePrice.trim(),
                        purchaseFrom = draft.purchaseFrom.trim(),
                        purchaseDate = draft.purchaseDate.trim(),
                    )
                )
            }
        }
        pendingDao.insert(
            PendingEntity(
                remoteId = remoteId,
                draftJson = AppJson.encodeToString(draft),
                photoPaths = AppJson.encodeToString(files),
                receiptPaths = AppJson.encodeToString(receiptFiles),
            )
        )
        SyncWorker.enqueue(ctx)
    }

    suspend fun retryFailed() {
        pendingDao.clearErrors()
        SyncWorker.enqueue(ctx)
    }

    suspend fun discardPending(id: Long) {
        pendingDao.getAll().firstOrNull { it.id == id }?.let { p ->
            runCatching { AppJson.decodeFromString<List<String>>(p.photoPaths).forEach { File(it).delete() } }
            runCatching { AppJson.decodeFromString<List<String>>(p.receiptPaths).forEach { File(it).delete() } }
        }
        pendingDao.delete(id)
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        client.deleteItem(id)
        items.delete(id)
    }

    /** Pushes queued edits. Called by [SyncWorker]. */
    suspend fun syncPending(): ListenableWorker.Result {
        var retry = false
        for (original in pendingDao.getAll()) {
            if (original.error != null) continue
            var p = original
            try {
                val draft = AppJson.decodeFromString<ItemDraft>(p.draftJson)
                var remoteId = p.remoteId
                if (remoteId == null) {
                    remoteId = client.createItem(draft)
                    p = p.copy(remoteId = remoteId)
                    pendingDao.update(p) // remember the id so a retry never creates a duplicate
                }
                client.updateItem(remoteId, draft)

                val paths = AppJson.decodeFromString<List<String>>(p.photoPaths).toMutableList()
                if (paths.isNotEmpty()) {
                    var needPrimary = client.getItem(remoteId).imageId == null
                    for (path in paths.toList()) {
                        val f = File(path)
                        if (f.exists()) client.uploadPhoto(remoteId, f, needPrimary)
                        needPrimary = false
                        f.delete()
                        paths.remove(path)
                        p = p.copy(photoPaths = AppJson.encodeToString(paths))
                        pendingDao.update(p)
                    }
                }
                val receipts = AppJson.decodeFromString<List<String>>(p.receiptPaths).toMutableList()
                for (path in receipts.toList()) {
                    val f = File(path)
                    if (f.exists()) client.uploadAttachment(remoteId, f, "receipt", false)
                    f.delete()
                    receipts.remove(path)
                    p = p.copy(receiptPaths = AppJson.encodeToString(receipts))
                    pendingDao.update(p)
                }
                pendingDao.delete(p.id)
                runCatching { loadDetail(remoteId) }
            } catch (e: UnauthorizedException) {
                return ListenableWorker.Result.failure()
            } catch (e: ApiException) {
                if (e.code in 400..499 && e.code != 408 && e.code != 429) {
                    pendingDao.update(p.copy(error = "Server rejected it (${e.code}): ${e.message}"))
                } else {
                    retry = true
                }
            } catch (e: IOException) {
                retry = true
            }
        }
        if (!retry) runCatching { refreshAll() }
        return if (retry) ListenableWorker.Result.retry() else ListenableWorker.Result.success()
    }

    // ------------------------------------------------------------------ scanning

    /**
     * Resolves a scanned code. Homebox QR labels contain a URL ending in /a/<asset id>;
     * plain barcodes are matched against asset ids, serial/model numbers and then server search.
     */
    suspend fun lookup(raw: String): ScanResult = withContext(Dispatchers.IO) {
        val code = raw.trim()
        Regex("""/(?:a|assets?)/([0-9\-]+)""").find(code)?.groupValues?.get(1)?.let { return@withContext byAsset(it) }
        Regex("""/item/([0-9a-fA-F\-]{36})""").find(code)?.groupValues?.get(1)?.let {
            return@withContext ScanResult.Found(loadDetail(it))
        }
        if (Regex("""^\d{3}-?\d{3}$""").matches(code)) return@withContext byAsset(code)

        val local = items.byCode(code).map { it.toItem() }
        if (local.size == 1) return@withContext ScanResult.Found(local.first())
        if (local.size > 1) return@withContext ScanResult.Many(local)

        val remote = runCatching { client.searchItems(code) }.getOrElse { if (it is UnauthorizedException) throw it else emptyList() }
        when (remote.size) {
            0 -> ScanResult.None(code)
            1 -> ScanResult.Found(remote.first())
            else -> ScanResult.Many(remote)
        }
    }

    private suspend fun byAsset(asset: String): ScanResult {
        val digits = asset.replace("-", "")
        items.byAsset(digits)?.let { return ScanResult.Found(it.toItem()) }
        val remote = runCatching { client.assetLookup(asset) }.getOrElse { if (it is UnauthorizedException) throw it else emptyList() }
        return when (remote.size) {
            0 -> ScanResult.None(asset)
            1 -> ScanResult.Found(remote.first())
            else -> ScanResult.Many(remote)
        }
    }
}
