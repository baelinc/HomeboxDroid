package app.homeboxdroid.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.homeboxdroid.ui.AppViewModel
import coil.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemDetailScreen(vm: AppViewModel, itemId: String, onBack: () -> Unit, onEdit: () -> Unit) {
    val item by remember(itemId) { vm.observeItem(itemId) }.collectAsState(initial = null)
    val session by vm.session.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(itemId) { vm.loadDetail(itemId) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(item?.name ?: "Item") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = onEdit, enabled = item != null) { Icon(Icons.Filled.Edit, "Edit") }
                    IconButton(onClick = { confirmDelete = true }, enabled = item != null) { Icon(Icons.Filled.Delete, "Delete") }
                },
            )
        },
    ) { pad ->
        val it = item
        if (it == null) {
            Text("Loading…", Modifier.padding(pad).padding(16.dp))
            return@Scaffold
        }
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val photos = it.attachments.filter { a -> a.type == "photo" }
            if (photos.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(photos, key = { p -> p.id }) { p ->
                        AsyncImage(
                            model = session.attachmentUrl(it.id, p.id),
                            contentDescription = p.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.height(220.dp).size(width = 280.dp, height = 220.dp).clip(RoundedCornerShape(12.dp)),
                        )
                    }
                }
            } else if (it.imageId != null) {
                AsyncImage(
                    model = session.attachmentUrl(it.id, it.imageId),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)),
                )
            }

            if (it.description.isNotBlank()) Text(it.description, style = MaterialTheme.typography.bodyLarge)

            Field("Location", it.location?.name)
            Field("Quantity", it.quantity.toString())
            Field("Asset ID", it.assetId)
            Field("Serial number", it.serialNumber)
            Field("Manufacturer", it.manufacturer)
            Field("Model number", it.modelNumber)
            Field("Notes", it.notes)

            if (it.labels.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    it.labels.forEach { l -> AssistChip(onClick = {}, label = { Text(l.name) }) }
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
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Field(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
