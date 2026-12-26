package app.homeboxdroid.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.homeboxdroid.data.Attachment
import app.homeboxdroid.ui.AppViewModel
import app.homeboxdroid.ui.SectionCard
import coil.compose.AsyncImage
import java.io.File
import java.util.UUID

private val FieldShape = RoundedCornerShape(16.dp)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemEditScreen(vm: AppViewModel, onBack: () -> Unit, onScanSerial: () -> Unit, onScanProduct: () -> Unit) {
    val state by vm.edit.collectAsState()
    val locations by vm.locations.collectAsState()
    val labels by vm.labels.collectAsState()
    val session by vm.session.collectAsState()
    val lookingUp by vm.lookingUp.collectAsState()
    val lookupMiss by vm.lookupMiss.collectAsState()
    val receiptBusy by vm.receiptBusy.collectAsState()
    val receiptScan by vm.receiptCandidates.collectAsState()
    val ctx = LocalContext.current
    val d = state.draft

    var locMenu by rememberSaveable { mutableStateOf(false) }
    var qtyText by rememberSaveable(state.itemId) { mutableStateOf("") }
    LaunchedEffect(d.quantity) {
        if (qtyText.toIntOrNull() != d.quantity) qtyText = d.quantity.toString()
    }

    var giftOn by rememberSaveable(state.itemId) { mutableStateOf(false) }
    LaunchedEffect(d.giftFor) { if (d.giftFor.isNotBlank()) giftOn = true }

    // Camera capture goes to a cache file exposed through FileProvider.
    var pendingCapture by rememberSaveable { mutableStateOf<String?>(null) }
    var captureIsReceipt by rememberSaveable { mutableStateOf(false) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCapture?.let { Uri.parse(it) }
        if (ok && uri != null) {
            if (captureIsReceipt) vm.addReceipts(listOf(uri)) else vm.addPhotos(listOf(uri))
        }
        pendingCapture = null
    }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        if (uris.isNotEmpty()) vm.addPhotos(uris)
    }
    val pickReceipt = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.addReceipts(listOf(uri))
    }
    // Screenshots and saved pictures live in the gallery, so give them the system photo picker.
    val pickReceiptImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.addReceipts(listOf(uri))
    }
    fun launchCapture() {
        val dir = File(ctx.cacheDir, "photos").apply { mkdirs() }
        val file = File(dir, "capture-${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        pendingCapture = uri.toString()
        takePicture.launch(uri)
    }
    // The manifest declares CAMERA (for the scanner), so the system camera intent needs it granted first.
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) launchCapture()
    }
    fun requestCapture(forReceipt: Boolean) {
        captureIsReceipt = forReceipt
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchCapture()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(if (state.itemId == null) "New item" else "Edit item") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.navigationBarsPadding().padding(16.dp)) {
                    Button(
                        onClick = { vm.save(onDone = onBack) },
                        enabled = !state.saving && d.name.isNotBlank() && d.locationId != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (state.itemId == null) "Add to inventory" else "Save changes") }
                }
            }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            receiptScan?.let { scan ->
                AlertDialog(
                    onDismissRequest = vm::dismissReceiptCandidates,
                    title = { Text("Which line is this item?") },
                    text = {
                        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                            scan.rows.filter { it.price != null }.forEach { row ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { vm.applyReceiptRow(scan, row) }.padding(vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        row.text.replace(Regex("""\d{8,14}"""), "").replace(Regex("""\s+"""), " ").trim(),
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text("$" + row.price, style = MaterialTheme.typography.titleSmall)
                                }
                            }
                        }
                    },
                    confirmButton = {},
                    dismissButton = { TextButton(onClick = vm::dismissReceiptCandidates) { Text("Cancel") } },
                )
            }

            if (state.itemId == null) {
                FilledTonalButton(onClick = onScanProduct, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.QrCodeScanner, null, Modifier.size(18.dp))
                    Text("  Scan barcode to autofill")
                }
                if (lookingUp) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Looking up product…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                lookupMiss?.let { code ->
                    SectionCard("No product info found") {
                        Text(
                            "Nothing online matched barcode $code (store brands are often missing). The barcode was saved in the notes.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$code")))
                            }) {
                                Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
                                Text("  Search the web")
                            }
                            TextButton(onClick = vm::dismissLookupMiss) { Text("Dismiss") }
                        }
                    }
                }
            }

            SectionCard("Basics") {
                OutlinedTextField(
                    value = d.name, onValueChange = { v -> vm.updateDraft { it.copy(name = v) } },
                    label = { Text("Name *") }, singleLine = true, shape = FieldShape, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = d.description, onValueChange = { v -> vm.updateDraft { it.copy(description = v) } },
                    label = { Text("Description") }, minLines = 2, shape = FieldShape, modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { v ->
                            qtyText = v.filter { it.isDigit() }.take(6)
                            qtyText.toIntOrNull()?.let { n -> vm.setQuantity(n) }
                        },
                        label = { Text("Qty") }, singleLine = true, shape = FieldShape,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    ExposedDropdownMenuBox(expanded = locMenu, onExpandedChange = { locMenu = it }, modifier = Modifier.weight(2.2f)) {
                        OutlinedTextField(
                            value = locations.firstOrNull { it.id == d.locationId }?.name.orEmpty(),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Location *") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = locMenu) },
                            shape = FieldShape,
                            modifier = Modifier.menuAnchor().fillMaxWidth(),
                        )
                        ExposedDropdownMenu(expanded = locMenu, onDismissRequest = { locMenu = false }) {
                            locations.forEach { l ->
                                DropdownMenuItem(
                                    text = { Text(l.name) },
                                    onClick = {
                                        vm.updateDraft { it.copy(locationId = l.id) }
                                        locMenu = false
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (labels.isNotEmpty()) {
                SectionCard("Labels") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        labels.forEach { l ->
                            val on = l.id in d.labelIds
                            FilterChip(
                                selected = on,
                                onClick = {
                                    vm.updateDraft { it.copy(labelIds = if (on) it.labelIds - l.id else it.labelIds + l.id) }
                                },
                                label = { Text(l.name) },
                            )
                        }
                    }
                }
            }

            SectionCard("Details") {
                OutlinedTextField(
                    value = d.serialNumber, onValueChange = { v -> vm.updateDraft { it.copy(serialNumber = v) } },
                    label = { Text("Serial number") }, singleLine = true, shape = FieldShape, modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { IconButton(onClick = onScanSerial) { Icon(Icons.Filled.QrCodeScanner, "Scan serial number") } },
                )
                OutlinedTextField(
                    value = d.manufacturer, onValueChange = { v -> vm.updateDraft { it.copy(manufacturer = v) } },
                    label = { Text("Manufacturer") }, singleLine = true, shape = FieldShape, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = d.modelNumber, onValueChange = { v -> vm.updateDraft { it.copy(modelNumber = v) } },
                    label = { Text("Model number") }, singleLine = true, shape = FieldShape, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = d.notes, onValueChange = { v -> vm.updateDraft { it.copy(notes = v) } },
                    label = { Text("Notes") }, minLines = 3, shape = FieldShape, modifier = Modifier.fillMaxWidth(),
                )
            }

            SectionCard("Purchase") {
                OutlinedTextField(
                    value = d.purchasePrice, onValueChange = { v -> vm.setPrice(v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(10)) },
                    label = { Text(if (d.quantity > 1) "Total price paid" else "Price paid") }, singleLine = true, shape = FieldShape,
                    prefix = { Text("$") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = d.purchaseFrom, onValueChange = { v -> vm.updateDraft { it.copy(purchaseFrom = v) } },
                    label = { Text("Bought from") }, singleLine = true, shape = FieldShape, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = d.purchaseDate, onValueChange = { v -> vm.updateDraft { it.copy(purchaseDate = v.take(10)) } },
                    label = { Text("Purchase date") }, placeholder = { Text("YYYY-MM-DD") }, singleLine = true,
                    shape = FieldShape, modifier = Modifier.fillMaxWidth(),
                )
            }

            SectionCard("Gift") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CardGiftcard, null, tint = MaterialTheme.colorScheme.primary)
                        Text("  This item is a gift", style = MaterialTheme.typography.bodyLarge)
                    }
                    Switch(checked = giftOn, onCheckedChange = { on ->
                        giftOn = on
                        if (!on) vm.updateDraft { it.copy(giftFor = "") }
                    })
                }
                if (giftOn) {
                    val count = d.quantity.coerceIn(1, 20)
                    val names = d.giftFor.split(",").map { it.trim() }.let { l -> List(count) { i -> l.getOrElse(i) { "" } } }
                    names.forEachIndexed { i, name ->
                        OutlinedTextField(
                            value = name,
                            onValueChange = { v ->
                                val next = names.toMutableList().also { it[i] = v.replace(",", "") }
                                vm.updateDraft { it.copy(giftFor = next.joinToString(", ").trimEnd(',', ' ')) }
                            },
                            label = { Text(if (count == 1) "Gift for (name)" else "Gift ${i + 1} of $count for (name)") },
                            singleLine = true, shape = FieldShape, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            SectionCard("Receipt") {
                var confirmDelete by remember { mutableStateOf<Attachment?>(null) }
                state.existingReceipts.forEach { r ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Receipt, null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            "  " + r.title.ifBlank { "Saved receipt" },
                            modifier = Modifier.weight(1f).clickable { state.itemId?.let { id -> vm.openAttachment(id, r) } },
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                        )
                        if (!r.title.endsWith(".pdf", true)) {
                            IconButton(onClick = { vm.readStoredReceipt(r) }, enabled = !receiptBusy) {
                                Icon(Icons.Filled.Search, "Read price from this receipt")
                            }
                        }
                        IconButton(onClick = { confirmDelete = r }) { Icon(Icons.Filled.Delete, "Delete receipt") }
                    }
                }
                confirmDelete?.let { r ->
                    AlertDialog(
                        onDismissRequest = { confirmDelete = null },
                        title = { Text("Delete this receipt?") },
                        text = { Text("It will be removed from the item on the server. This can't be undone.") },
                        confirmButton = {
                            TextButton(onClick = { vm.deleteStoredReceipt(r); confirmDelete = null }) { Text("Delete") }
                        },
                        dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
                    )
                }
                state.receipts.forEach { uri ->
                    val isPdf = ctx.contentResolver.getType(uri) == "application/pdf"
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Receipt, null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            if (isPdf) "  Receipt (PDF)" else "  Receipt (photo)",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        IconButton(onClick = { vm.removeReceipt(uri) }) { Icon(Icons.Filled.Close, "Remove receipt") }
                    }
                }
                state.receipts.lastOrNull { ctx.contentResolver.getType(it) != "application/pdf" }?.let { photo ->
                    FilledTonalButton(onClick = { vm.readReceipt(photo) }, enabled = !receiptBusy, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
                        Text(if (receiptBusy) "  Reading receipt…" else "  Read price from this receipt")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { requestCapture(true) }, Modifier.weight(1f)) {
                        Icon(Icons.Filled.PhotoCamera, null, Modifier.size(18.dp))
                        Text("  Take photo")
                    }
                    OutlinedButton(
                        onClick = { pickReceiptImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(18.dp))
                        Text("  Screenshot")
                    }
                }
                OutlinedButton(
                    onClick = { pickReceipt.launch(arrayOf("image/*", "application/pdf")) },
                    Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Receipt, null, Modifier.size(18.dp))
                    Text("  Attach a PDF or other file")
                }
            }

            SectionCard("Photos") {
                if (state.existingPhotos.isNotEmpty() || state.photos.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(state.existingPhotos, key = { it.id }) { p ->
                            val itemId = state.itemId
                            if (itemId != null) {
                                AsyncImage(
                                    model = session.attachmentUrl(itemId, p.id),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)),
                                )
                            }
                        }
                        items(state.photos, key = { it.toString() }) { uri ->
                            Box(Modifier.size(96.dp)) {
                                AsyncImage(
                                    model = uri,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)),
                                )
                                Surface(
                                    onClick = { vm.removePhoto(uri) },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(24.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Filled.Close, "Remove photo", Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = {
                        requestCapture(false)
                    }, Modifier.weight(1f)) {
                        Icon(Icons.Filled.PhotoCamera, null, Modifier.size(18.dp))
                        Text("  Camera")
                    }
                    OutlinedButton(onClick = {
                        pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }, Modifier.weight(1f)) {
                        Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(18.dp))
                        Text("  Gallery")
                    }
                }
            }
            Text(
                "Changes are saved on this phone first and uploaded as soon as the server is reachable.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
}
