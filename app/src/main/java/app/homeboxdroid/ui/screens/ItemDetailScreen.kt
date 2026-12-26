package app.homeboxdroid.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.homeboxdroid.ui.AppViewModel
import app.homeboxdroid.ui.Pill
import app.homeboxdroid.ui.SectionCard
import coil.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemDetailScreen(vm: AppViewModel, itemId: String, onBack: () -> Unit, onEdit: () -> Unit) {
    val item by remember(itemId) { vm.observeItem(itemId) }.collectAsState(initial = null)
    val session by vm.session.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(itemId) { vm.loadDetail(itemId) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = onEdit, enabled = item != null) { Icon(Icons.Filled.Edit, "Edit") }
                    IconButton(onClick = { confirmDelete = true }, enabled = item != null) { Icon(Icons.Filled.Delete, "Delete") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        val it = item
        if (it == null) {
            Text("Loading…", Modifier.padding(pad).padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Scaffold
        }
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---- hero photo carousel
            val photoIds = it.attachments.filter { a -> a.type == "photo" }.map { a -> a.id }
                .ifEmpty { listOfNotNull(it.imageId) }
            Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                if (photoIds.isEmpty()) {
                    Icon(
                        Icons.Filled.Inventory2, null,
                        Modifier.align(Alignment.Center).size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    )
                } else {
                    val pager = rememberPagerState(pageCount = { photoIds.size })
                    HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                        AsyncImage(
                            model = session.attachmentUrl(it.id, photoIds[page]),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (photoIds.size > 1) {
                        Row(
                            Modifier.align(Alignment.BottomCenter).padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            repeat(photoIds.size) { i ->
                                Box(
                                    Modifier.size(if (i == pager.currentPage) 9.dp else 7.dp)
                                        .clip(CircleShape)
                                        .background(if (i == pager.currentPage) Color.White else Color.White.copy(alpha = 0.55f))
                                )
                            }
                        }
                    }
                }
            }

            // ---- title block
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(it.name, style = MaterialTheme.typography.headlineMedium)
                it.location?.name?.takeIf { n -> n.isNotBlank() }?.let { loc ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Place, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text(loc, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (it.quantity != 1) {
                        Pill(
                            "Qty ${it.quantity}",
                            container = MaterialTheme.colorScheme.primaryContainer,
                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    if (it.giftFor.isNotBlank()) {
                        Pill(
                            "Gift for ${it.giftFor}",
                            container = MaterialTheme.colorScheme.tertiaryContainer,
                            content = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    it.labels.forEach { l -> Pill(l.name) }
                }
            }

            if (it.description.isNotBlank()) {
                SectionCard("About", Modifier.padding(horizontal = 16.dp)) {
                    Text(it.description, style = MaterialTheme.typography.bodyLarge)
                }
            }

            val facts = listOf(
                "Asset ID" to it.assetId,
                "Serial number" to it.serialNumber,
                "Manufacturer" to it.manufacturer,
                "Model number" to it.modelNumber,
                "Price paid" to (if (it.purchasePrice.isBlank()) "" else "$" + it.purchasePrice),
                "Bought from" to it.purchaseFrom,
                "Purchase date" to it.purchaseDate,
            ).filter { (_, v) -> v.isNotBlank() }
            if (facts.isNotEmpty()) {
                SectionCard("Details", Modifier.padding(horizontal = 16.dp)) {
                    facts.forEachIndexed { i, (k, v) ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(k, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(v, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
                        }
                    }
                }
            }

            if (it.notes.isNotBlank()) {
                SectionCard("Notes", Modifier.padding(horizontal = 16.dp)) {
                    Text(it.notes, style = MaterialTheme.typography.bodyLarge)
                }
            }

            val receipts = it.attachments.filter { a -> a.type == "receipt" }
            if (receipts.isNotEmpty()) {
                SectionCard("Receipts", Modifier.padding(horizontal = 16.dp)) {
                    receipts.forEach { r ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.openAttachment(it.id, r) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Receipt, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Text(r.title.ifBlank { "Receipt" }, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }

            Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onEdit, Modifier.weight(1f)) {
                    Icon(Icons.Filled.Edit, null, Modifier.size(18.dp))
                    Text("  Edit")
                }
                OutlinedButton(
                    onClick = { confirmDelete = true },
                    Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Filled.Delete, null, Modifier.size(18.dp))
                    Text("  Delete")
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete item?") },
            text = { Text("“${item?.name.orEmpty()}” and its attachments will be removed from the server. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.delete(itemId, onDone = onBack)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
