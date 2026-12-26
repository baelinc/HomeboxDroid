package app.homeboxdroid.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.homeboxdroid.HomeboxApp
import app.homeboxdroid.data.ApiException
import app.homeboxdroid.data.Attachment
import app.homeboxdroid.data.Item
import app.homeboxdroid.data.ItemDraft
import app.homeboxdroid.data.NamedCount
import app.homeboxdroid.data.ReceiptRow
import app.homeboxdroid.data.ReceiptScan
import app.homeboxdroid.data.ReceiptScanner
import app.homeboxdroid.data.ScanResult
import app.homeboxdroid.data.SyncWorker
import app.homeboxdroid.data.UnauthorizedException
import app.homeboxdroid.data.UpdateInfo
import app.homeboxdroid.data.normalizeUrl
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EditState(
    val itemId: String? = null,
    val draft: ItemDraft = ItemDraft(),
    val photos: List<Uri> = emptyList(),
    val receipts: List<Uri> = emptyList(),
    val existingPhotos: List<Attachment> = emptyList(),
    val existingReceipts: List<Attachment> = emptyList(),
    val saving: Boolean = false,
    /** Price of ONE unit as read from a receipt; the draft price is this times the quantity. */
    val unitPrice: String = "",
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateState
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as HomeboxApp
    private val repo = app.repository

    val session = app.session.state

    // ---- list state
    val query = MutableStateFlow("")
    val filterLocation = MutableStateFlow<String?>(null)
    val filterLabel = MutableStateFlow<String?>(null)

    val items: StateFlow<List<Item>> = combine(query, filterLocation, filterLabel) { q, l, lb -> Triple(q.trim(), l, lb) }
        .flatMapLatest { (q, l, lb) -> repo.observeItems(q, l, lb) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val locations: StateFlow<List<NamedCount>> = repo.observeLocations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val labels: StateFlow<List<NamedCount>> = repo.observeLabels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val pending = repo.observePending()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val refreshing = MutableStateFlow(false)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    // ---- login
    val loginBusy = MutableStateFlow(false)
    val loginError = MutableStateFlow<String?>(null)

    // ---- gifts
    val allItems: StateFlow<List<Item>> = repo.observeItems("", null, null)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** null when idle, else (done, total). */
    val giftsProgress = MutableStateFlow<Pair<Int, Int>?>(null)

    fun syncGifts(force: Boolean) {
        if (giftsProgress.value != null) return
        viewModelScope.launch {
            giftsProgress.value = 0 to 0
            val ok = guarded { repo.loadDetails(force) { d, t -> giftsProgress.value = d to t } }
            giftsProgress.value = null
            if (ok != null) messages.tryEmit("Gift info is up to date")
        }
    }

    // ---- edit
    val edit = MutableStateFlow(EditState())

    // ---- price from receipt photo
    val receiptBusy = MutableStateFlow(false)
    /** Set when the receipt was read but no line matched the item's barcode: the user picks the line. */
    val receiptCandidates = MutableStateFlow<ReceiptScan?>(null)

    /** Reads the price from a receipt already stored on the server (downloads it first). */
    fun readStoredReceipt(att: Attachment) {
        val itemId = edit.value.itemId ?: return
        if (att.title.endsWith(".pdf", true)) {
            messages.tryEmit("PDF receipts can't be read. Attach a photo or screenshot of it instead")
            return
        }
        viewModelScope.launch {
            receiptBusy.value = true
            val file = guarded {
                app.attachmentOpener.download(app.session.current.attachmentUrl(itemId, att.id), att.title.ifBlank { "receipt.jpg" })
            }
            receiptBusy.value = false
            if (file != null) readReceipt(Uri.fromFile(file))
        }
    }

    /** Permanently removes a stored receipt from the item on the server. */
    fun deleteStoredReceipt(att: Attachment) {
        val itemId = edit.value.itemId ?: return
        viewModelScope.launch {
            val ok = guarded { repo.deleteAttachment(itemId, att.id) }
            if (ok != null) {
                edit.update { st -> st.copy(existingReceipts = st.existingReceipts.filter { it.id != att.id }) }
                messages.tryEmit("Receipt deleted")
            }
        }
    }

    fun readReceipt(uri: Uri) {
        viewModelScope.launch {
            receiptBusy.value = true
            try {
                val scan = guarded { app.receiptScanner.scan(uri) } ?: return@launch
                val barcode = Regex("""Barcode: (\d+)""").find(edit.value.draft.notes)?.groupValues?.get(1)
                val match = barcode?.let { ReceiptScanner.findByBarcode(scan, it) }
                when {
                    match != null -> {
                        applyReceiptRow(scan, match)
                        messages.tryEmit("Matched barcode on the receipt: $${match.price}")
                    }
                    scan.rows.any { it.price != null } -> {
                        receiptCandidates.value = scan
                        messages.tryEmit(
                            if (barcode == null) "No barcode saved for this item — pick its line on the receipt"
                            else "Barcode not found on the receipt — pick the line for this item"
                        )
                    }
                    else -> messages.tryEmit("Couldn't read any prices. Try a flat, well-lit photo of the receipt")
                }
            } finally {
                receiptBusy.value = false
            }
        }
    }

    private fun total(unit: String, qty: Int): String {
        val v = unit.replace(',', '.').toDoubleOrNull() ?: return unit
        return String.format(java.util.Locale.US, "%.2f", v * qty.coerceAtLeast(1))
    }

    /** Typing a price by hand stops quantity changes from rescaling it. */
    fun setPrice(v: String) = edit.update { it.copy(unitPrice = "", draft = it.draft.copy(purchasePrice = v)) }

    /** Changing the quantity rescales a price that was read from a receipt. */
    fun setQuantity(n: Int) {
        edit.update { s ->
            val d = s.draft.copy(quantity = n)
            s.copy(draft = if (s.unitPrice.isNotBlank()) d.copy(purchasePrice = total(s.unitPrice, n)) else d)
        }
    }

    fun applyReceiptRow(scan: ReceiptScan, row: ReceiptRow) {
        edit.update { s ->
            val d = s.draft
            s.copy(
                unitPrice = row.price.orEmpty(),
                draft = d.copy(
                    purchasePrice = total(row.price.orEmpty(), d.quantity),
                    purchaseFrom = d.purchaseFrom.ifBlank { scan.store },
                    purchaseDate = d.purchaseDate.ifBlank { scan.date },
                )
            )
        }
        receiptCandidates.value = null
    }

    fun dismissReceiptCandidates() {
        receiptCandidates.value = null
    }

    // ---- barcode autofill
    val lookingUp = MutableStateFlow(false)
    /** The barcode of the last lookup that found nothing, so the form can offer a web search. */
    val lookupMiss = MutableStateFlow<String?>(null)

    fun dismissLookupMiss() {
        lookupMiss.value = null
    }

    /** Looks the barcode up online and fills the empty fields of the item being created. */
    fun autofillFromBarcode(code: String) {
        viewModelScope.launch {
            lookingUp.value = true
            lookupMiss.value = null
            try {
                val info = app.productLookup.lookup(code)
                val barcodeNote = "Barcode: ${code.trim()}"
                edit.update { s ->
                    val d = s.draft
                    val baseNotes = d.notes.ifBlank { info?.notes.orEmpty() }
                    val notes = if (baseNotes.contains(barcodeNote)) baseNotes
                    else if (baseNotes.isBlank()) barcodeNote else "$baseNotes\n$barcodeNote"
                    s.copy(
                        draft = d.copy(
                            name = d.name.ifBlank { info?.name.orEmpty() },
                            description = d.description.ifBlank { info?.description.orEmpty() },
                            manufacturer = d.manufacturer.ifBlank { info?.manufacturer.orEmpty() },
                            modelNumber = d.modelNumber.ifBlank { info?.modelNumber.orEmpty() },
                            notes = notes,
                        )
                    )
                }
                if (info == null) {
                    lookupMiss.value = code.trim()
                    messages.tryEmit("No product info found online for $code — barcode saved in notes")
                } else {
                    messages.tryEmit("Filled in from ${info.source}")
                    info.imageUrl?.let { url ->
                        app.productLookup.downloadImage(app.cacheDir, url)?.let { f ->
                            addPhotos(listOf(Uri.fromFile(f)))
                        }
                    }
                }
            } finally {
                lookingUp.value = false
            }
        }
    }

    // ---- self update
    val update = MutableStateFlow<UpdateState>(UpdateState.Idle)

    /** manual = true reports "up to date" / errors; the automatic check on launch stays silent. */
    fun checkUpdate(manual: Boolean) {
        if (update.value !is UpdateState.Idle) return
        viewModelScope.launch {
            update.value = UpdateState.Checking
            try {
                val info = app.updater.check()
                if (info != null) {
                    update.value = UpdateState.Available(info)
                    return@launch
                }
                if (manual) messages.tryEmit("You're on the latest version")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (manual) messages.tryEmit("Update check failed: ${e.message}")
            }
            update.value = UpdateState.Idle
        }
    }

    fun startUpdate(info: UpdateInfo) {
        viewModelScope.launch {
            update.value = UpdateState.Downloading(info, 0)
            try {
                val apk = app.updater.download(info) { pct -> update.value = UpdateState.Downloading(info, pct) }
                if (!app.updater.install(apk)) {
                    messages.tryEmit("Allow installs from Homebox in the settings screen, then tap Check for updates again")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.tryEmit("Update failed: ${e.message}")
            }
            update.value = UpdateState.Idle
        }
    }

    fun dismissUpdate() {
        update.value = UpdateState.Idle
    }

    private fun friendly(e: Throwable): String = when (e) {
        is UnauthorizedException -> "Not authorized"
        is ApiException -> "Server said ${e.code}: ${e.message}"
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException,
        is javax.net.ssl.SSLException ->
            "Can't reach the server — are you on the home network? (${e.message ?: "network error"})"
        is IOException -> e.message ?: "I/O error"
        else -> e.message ?: e.javaClass.simpleName
    }

    private suspend fun <T> guarded(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: UnauthorizedException) {
        app.session.update(app.session.current.copy(token = ""))
        messages.tryEmit("Session expired — please sign in again")
        null
    } catch (e: Exception) {
        messages.tryEmit(friendly(e))
        null
    }

    // ------------------------------------------------------------------ auth

    fun login(url: String, user: String, secret: String, useApiKey: Boolean) {
        viewModelScope.launch {
            loginBusy.value = true
            loginError.value = null
            try {
                val base = normalizeUrl(url)
                require(base.isNotEmpty()) { "Enter the server address" }
                if (useApiKey) {
                    app.session.update(app.client.apiKeySession(base, secret))
                    try {
                        app.client.verifySelf()
                    } catch (e: Exception) {
                        app.session.update(app.session.current.copy(token = ""))
                        throw e
                    }
                } else {
                    app.session.update(app.client.login(base, user.trim(), secret))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loginError.value = friendly(e)
            } finally {
                loginBusy.value = false
            }
        }
    }

    fun logout() {
        app.session.update(app.session.current.copy(token = ""))
    }

    // ------------------------------------------------------------------ data

    fun refresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            SyncWorker.enqueue(getApplication<Application>())
            guarded { repo.refreshAll() }
            refreshing.value = false
        }
    }

    fun syncNow() {
        SyncWorker.enqueue(getApplication<Application>())
        messages.tryEmit("Sync started")
    }

    fun observeItem(id: String) = repo.observeItem(id)

    fun loadDetail(id: String) {
        viewModelScope.launch { guarded { repo.loadDetail(id) } }
    }

    fun delete(id: String, onDone: () -> Unit) {
        viewModelScope.launch {
            guarded { repo.delete(id) }?.let {
                messages.tryEmit("Item deleted")
                onDone()
            }
        }
    }

    fun retryFailed() {
        viewModelScope.launch { repo.retryFailed() }
    }

    fun discardPending(id: Long) {
        viewModelScope.launch { repo.discardPending(id) }
    }

    fun showLocation(id: String) {
        filterLocation.value = id
        filterLabel.value = null
        query.value = ""
    }

    fun showLabel(id: String) {
        filterLabel.value = id
        filterLocation.value = null
        query.value = ""
    }

    // ------------------------------------------------------------------ scanning

    suspend fun lookup(code: String): ScanResult? = guarded { repo.lookup(code) }

    // ------------------------------------------------------------------ editing

    fun startEdit(itemId: String?, serial: String? = null) {
        viewModelScope.launch {
            if (itemId == null) {
                edit.value = EditState(draft = ItemDraft(serialNumber = serial.orEmpty(), locationId = filterLocation.value))
            } else {
                val item = repo.getCached(itemId)
                edit.value = if (item == null) {
                    EditState(itemId = itemId)
                } else {
                    EditState(
                        itemId = itemId,
                        draft = ItemDraft(
                            remoteId = itemId,
                            name = item.name,
                            description = item.description,
                            quantity = item.quantity,
                            locationId = item.location?.id,
                            labelIds = item.labels.map { it.id },
                            serialNumber = item.serialNumber,
                            manufacturer = item.manufacturer,
                            modelNumber = item.modelNumber,
                            notes = item.notes,
                            giftFor = item.giftFor,
                            purchasePrice = item.purchasePrice,
                            purchaseFrom = item.purchaseFrom,
                            purchaseDate = item.purchaseDate,
                        ),
                        existingPhotos = item.attachments.filter { it.type == "photo" },
                        existingReceipts = item.attachments.filter { it.type == "receipt" },
                    )
                }
            }
        }
    }

    fun updateDraft(f: (ItemDraft) -> ItemDraft) = edit.update { it.copy(draft = f(it.draft)) }

    fun addPhotos(uris: List<Uri>) = edit.update { it.copy(photos = it.photos + uris) }

    fun removePhoto(uri: Uri) = edit.update { it.copy(photos = it.photos - uri) }

    fun addReceipts(uris: List<Uri>) = edit.update { it.copy(receipts = it.receipts + uris) }

    fun removeReceipt(uri: Uri) = edit.update { it.copy(receipts = it.receipts - uri) }

    /** Downloads a stored attachment (receipt) and opens it in the phone's viewer. */
    fun openAttachment(itemId: String, att: Attachment) {
        viewModelScope.launch {
            messages.tryEmit("Opening ${att.title.ifBlank { "receipt" }}…")
            guarded { app.attachmentOpener.open(app.session.current.attachmentUrl(itemId, att.id), att.title) }
        }
    }

    fun save(onDone: () -> Unit) {
        val s = edit.value
        if (s.draft.name.isBlank() || s.draft.locationId == null) {
            messages.tryEmit("A name and a location are required")
            return
        }
        viewModelScope.launch {
            edit.update { it.copy(saving = true) }
            val ok = guarded { repo.enqueueSave(s.draft.copy(remoteId = s.itemId), s.photos, s.receipts) }
            edit.update { it.copy(saving = false) }
            if (ok != null) {
                messages.tryEmit("Saved — syncing with server")
                onDone()
            }
        }
    }
}
