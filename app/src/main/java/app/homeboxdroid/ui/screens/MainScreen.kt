package app.homeboxdroid.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.homeboxdroid.data.Item
import app.homeboxdroid.data.NamedCount
import app.homeboxdroid.data.db.PendingEntity
import app.homeboxdroid.ui.AppViewModel
import coil.compose.AsyncImage

@Composable
fun MainScreen(
    vm: AppViewModel,
    onOpenItem: (String) -> Unit,
    onAdd: () -> Unit,
    onScan: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(
        "Items" to Icons.Filled.Inventory2,
        "Locations" to Icons.Filled.Place,
        "Labels" to Icons.Filled.Label,
        "Settings" to Icons.Filled.Settings,
    )
    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab == 0) FloatingActionButton(onClick = onAdd) { Icon(Icons.Filled.Add, "Add item") }
        },
    ) { pad ->
        when (tab) {
            0 -> ItemsTab(vm, pad, onOpenItem, onScan)
            1 -> NamedList(
                title = "Locations",
                rows = vm.locations.collectAsState().value,
                padding = pad,
            ) { id ->
                vm.showLocation(id)
                tab = 0
            }
            2 -> NamedList(
                title = "Labels",
                rows = vm.labels.collectAsState().value,
                padding = pad,
            ) { id ->
                vm.showLabel(id)
                tab = 0
            }
            else -> SettingsTab(vm, pad)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ItemsTab(
    vm: AppViewModel,
    pad: androidx.compose.foundation.layout.PaddingValues,
    onOpenItem: (String) -> Unit,
    onScan: () -> Unit,
) {
    val items by vm.items.collectAsState()
    val query by vm.query.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    val locFilter by vm.filterLocation.collectAsState()
    val labelFilter by vm.filterLabel.collectAsState()
    val locations by vm.locations.collectAsState()
    val labels by vm.labels.collectAsState()
    val pending by vm.pending.collectAsState()
    val session by vm.session.collectAsState()

    Column(Modifier.padding(pad).fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.query.value = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Search items") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Filled.Close, "Clear") }
                },
                singleLine = true,
            )
            IconButton(onClick = onScan) { Icon(Icons.Filled.QrCodeScanner, "Scan code") }
        }

        if (locFilter != null || labelFilter != null) {
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                locFilter?.let { id ->
                    FilterChip(
                        selected = true,
                        onClick = { vm.filterLocation.value = null },
                        label = { Text(locations.firstOrNull { it.id == id }?.name ?: "Location") },
                        trailingIcon = { Icon(Icons.Filled.Close, null, Modifier.size(16.dp)) },
                    )
                }
                labelFilter?.let { id ->
                    FilterChip(
                        selected = true,
                        onClick = { vm.filterLabel.value = null },
                        label = { Text(labels.firstOrNull { it.id == id }?.name ?: "Label") },
                        trailingIcon = { Icon(Icons.Filled.Close, null, Modifier.size(16.dp)) },
                    )
                }
            }
        }

        SyncBanner(pending, onRetry = vm::retryFailed, onDiscard = vm::discardPending)

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { vm.refresh() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (refreshing) "Loading…" else "No items. Pull down to sync or tap + to add one.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(32.dp),
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(items, key = { it.id }) { item ->
                        ItemRow(item, session::attachmentUrlFor) { if (!item.pending) onOpenItem(item.id) }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

private fun app.homeboxdroid.data.Session.attachmentUrlFor(item: Item): String? =
    item.imageId?.let { attachmentUrl(item.id, it) }

@Composable
private fun ItemRow(item: Item, imageUrl: (Item) -> String?, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            val url = imageUrl(item)
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (url != null) {
                    AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(
                        if (item.pending) Icons.Filled.CloudOff else Icons.Filled.Inventory2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            val parts = buildList {
                if (item.pending) add("Waiting to sync")
                item.location?.name?.takeIf { it.isNotBlank() }?.let { add(it) }
                if (item.quantity != 1) add("×${item.quantity}")
                if (item.assetId.isNotBlank()) add(item.assetId)
            }
            Text(parts.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
    )
}

@Composable
private fun SyncBanner(pending: List<PendingEntity>, onRetry: () -> Unit, onDiscard: (Long) -> Unit) {
    val waiting = pending.count { it.error == null }
    val failed = pending.filter { it.error != null }
    if (waiting == 0 && failed.isEmpty()) return
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            if (waiting > 0) {
                Text("$waiting change${if (waiting == 1) "" else "s"} waiting to sync", style = MaterialTheme.typography.bodyMedium)
            }
            failed.forEach { p ->
                Text(p.error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(onClick = onRetry) { Text("Retry") }
                    TextButton(onClick = { onDiscard(p.id) }) { Text("Discard") }
                }
            }
        }
    }
}

@Composable
private fun NamedList(
    title: String,
    rows: List<NamedCount>,
    padding: androidx.compose.foundation.layout.PaddingValues,
    onClick: (String) -> Unit,
) {
    Column(Modifier.padding(padding).fillMaxSize().statusBarsPadding()) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp))
        if (rows.isEmpty()) {
            Text("Nothing here yet — pull to refresh on the Items tab.", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(rows, key = { it.id }) { r ->
                ListItem(
                    modifier = Modifier.clickable { onClick(r.id) },
                    headlineContent = { Text(r.name) },
                    supportingContent = { Text("${r.itemCount} item${if (r.itemCount == 1) "" else "s"}") },
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun SettingsTab(vm: AppViewModel, pad: androidx.compose.foundation.layout.PaddingValues) {
    val session by vm.session.collectAsState()
    val pending by vm.pending.collectAsState()
    Column(Modifier.padding(pad).fillMaxSize().statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        Text("Server: ${session.serverUrl}")
        Text("Signed in as: ${session.username.ifBlank { "—" }}")
        Text("API flavor: ${if (session.flavor == app.homeboxdroid.data.ApiFlavor.ENTITIES) "entities (0.26+)" else "legacy items/locations"}")
        Text("Queued changes: ${pending.size}")
        Text("App version: ${app.homeboxdroid.BuildConfig.VERSION_NAME}")
        OutlinedButton(onClick = { vm.checkUpdate(manual = true) }, Modifier.fillMaxWidth()) { Text("Check for updates") }
        OutlinedButton(onClick = { vm.syncNow() }, Modifier.fillMaxWidth()) { Text("Sync queued changes now") }
        OutlinedButton(onClick = { vm.refresh() }, Modifier.fillMaxWidth()) { Text("Re-download inventory") }
        Button(onClick = { vm.logout() }, Modifier.fillMaxWidth()) { Text("Sign out") }
    }
}
