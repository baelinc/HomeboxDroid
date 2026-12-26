package app.homeboxdroid.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.homeboxdroid.BuildConfig
import app.homeboxdroid.data.ApiFlavor
import app.homeboxdroid.data.Item
import app.homeboxdroid.data.NamedCount
import app.homeboxdroid.data.Session
import app.homeboxdroid.data.db.PendingEntity
import app.homeboxdroid.ui.AppViewModel
import app.homeboxdroid.ui.EmptyState
import app.homeboxdroid.ui.ItemCard
import app.homeboxdroid.ui.ItemGridCard
import app.homeboxdroid.ui.SectionCard

private data class TabSpec(val label: String, val selected: ImageVector, val unselected: ImageVector)

@Composable
fun MainScreen(
    vm: AppViewModel,
    onOpenItem: (String) -> Unit,
    onAdd: () -> Unit,
    onScan: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(
        TabSpec("Items", Icons.Filled.Inventory2, Icons.Outlined.Inventory2),
        TabSpec("Locations", Icons.Filled.Place, Icons.Outlined.Place),
        TabSpec("Labels", Icons.Filled.Label, Icons.Outlined.Label),
        TabSpec("Gifts", Icons.Filled.CardGiftcard, Icons.Outlined.CardGiftcard),
        TabSpec("Settings", Icons.Filled.Settings, Icons.Outlined.Settings),
    )
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(if (tab == i) t.selected else t.unselected, contentDescription = t.label) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab == 0) {
                ExtendedFloatingActionButton(
                    onClick = onAdd,
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text("Add item") },
                )
            }
        },
    ) { pad ->
        when (tab) {
            0 -> ItemsTab(vm, pad, onOpenItem, onScan)
            1 -> NamedList(
                title = "Locations",
                icon = Icons.Filled.Place,
                rows = vm.locations.collectAsState().value,
                padding = pad,
            ) { id ->
                vm.showLocation(id)
                tab = 0
            }
            2 -> NamedList(
                title = "Labels",
                icon = Icons.Filled.Label,
                rows = vm.labels.collectAsState().value,
                padding = pad,
            ) { id ->
                vm.showLabel(id)
                tab = 0
            }
            3 -> GiftsTab(vm, pad, onOpenItem)
            else -> SettingsTab(vm, pad)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ItemsTab(
    vm: AppViewModel,
    pad: PaddingValues,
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
    var grid by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.padding(pad).fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("My stuff", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "${items.size} item${if (items.size == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { grid = !grid }) {
                Icon(
                    if (grid) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                    contentDescription = if (grid) "List view" else "Grid view",
                )
            }
            FilledTonalIconButton(onClick = onScan) { Icon(Icons.Filled.QrCodeScanner, "Scan code") }
        }

        TextField(
            value = query,
            onValueChange = { vm.query.value = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            placeholder = { Text("Search name, model, serial…") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Filled.Close, "Clear") }
            },
            singleLine = true,
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
        )

        AnimatedVisibility(locFilter != null || labelFilter != null) {
            Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                locFilter?.let { id ->
                    FilterChip(
                        selected = true,
                        onClick = { vm.filterLocation.value = null },
                        label = { Text(locations.firstOrNull { it.id == id }?.name ?: "Location") },
                        leadingIcon = { Icon(Icons.Filled.Place, null, Modifier.size(16.dp)) },
                        trailingIcon = { Icon(Icons.Filled.Close, null, Modifier.size(16.dp)) },
                    )
                }
                labelFilter?.let { id ->
                    FilterChip(
                        selected = true,
                        onClick = { vm.filterLabel.value = null },
                        label = { Text(labels.firstOrNull { it.id == id }?.name ?: "Label") },
                        leadingIcon = { Icon(Icons.Filled.Label, null, Modifier.size(16.dp)) },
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
            val contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp)
            when {
                items.isEmpty() -> EmptyState(
                    Icons.Filled.Inventory2,
                    if (refreshing) "Loading…" else "Nothing here yet",
                    "Pull down to sync with your server, or tap Add item to create one.",
                )
                grid -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(160.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = contentPadding,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items.size, key = { items[it].id }) { i ->
                        val item = items[i]
                        ItemGridCard(item, imageUrl(session, item), onClick = { if (!item.pending) onOpenItem(item.id) })
                    }
                }
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(items, key = { it.id }) { item ->
                        ItemCard(item, imageUrl(session, item), onClick = { if (!item.pending) onOpenItem(item.id) })
                    }
                }
            }
        }
    }
}

private fun imageUrl(session: Session, item: Item): String? =
    item.imageId?.let { session.attachmentUrl(item.id, it) }

@Composable
private fun SyncBanner(pending: List<PendingEntity>, onRetry: () -> Unit, onDiscard: (Long) -> Unit) {
    val waiting = pending.count { it.error == null }
    val failed = pending.filter { it.error != null }
    if (waiting == 0 && failed.isEmpty()) return
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (failed.isEmpty()) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            if (waiting > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Sync, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("$waiting change${if (waiting == 1) "" else "s"} waiting to sync", style = MaterialTheme.typography.bodyMedium)
                }
            }
            failed.forEach { p ->
                Text(p.error.orEmpty(), style = MaterialTheme.typography.bodySmall)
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
    icon: ImageVector,
    rows: List<NamedCount>,
    padding: PaddingValues,
    onClick: (String) -> Unit,
) {
    Column(Modifier.padding(padding).fillMaxSize().statusBarsPadding()) {
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 12.dp))
        if (rows.isEmpty()) {
            EmptyState(icon, "No $title yet", "Pull to refresh on the Items tab.")
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(rows, key = { it.id }) { r ->
                Card(
                    onClick = { onClick(r.id) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(44.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${r.itemCount} item${if (r.itemCount == 1) "" else "s"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun SettingsTab(vm: AppViewModel, pad: PaddingValues) {
    val session by vm.session.collectAsState()
    val pending by vm.pending.collectAsState()
    Column(
        Modifier.padding(pad).fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 4.dp, top = 4.dp))

        SectionCard("Connection") {
            SettingRow(Icons.Filled.Dns, "Server", session.serverUrl)
            SettingRow(Icons.Filled.Person, "Signed in as", session.username.ifBlank { "—" })
            SettingRow(
                Icons.Filled.Info,
                "Server API",
                if (session.flavor == ApiFlavor.ENTITIES) "Entities (0.26+)" else "Legacy items / locations",
            )
        }

        SectionCard("Sync") {
            SettingRow(Icons.Filled.Sync, "Queued changes", pending.size.toString())
            OutlinedButton(onClick = { vm.syncNow() }, Modifier.fillMaxWidth()) { Text("Sync queued changes now") }
            OutlinedButton(onClick = { vm.refresh() }, Modifier.fillMaxWidth()) { Text("Re-download inventory") }
        }

        SectionCard("App") {
            SettingRow(Icons.Filled.SystemUpdate, "Version", BuildConfig.VERSION_NAME)
            OutlinedButton(onClick = { vm.checkUpdate(manual = true) }, Modifier.fillMaxWidth()) { Text("Check for updates") }
        }

        Button(onClick = { vm.logout() }, Modifier.fillMaxWidth()) {
            Icon(Icons.AutoMirrored.Filled.Logout, null, Modifier.size(18.dp))
            Text("  Sign out")
        }
    }
}


@Composable
private fun GiftsTab(vm: AppViewModel, pad: PaddingValues, onOpenItem: (String) -> Unit) {
    val all by vm.allItems.collectAsState()
    val progress by vm.giftsProgress.collectAsState()
    val unchecked = all.count { !it.hasDetail && !it.pending }
    // recipient -> (item, that person's share of the price)
    val groups = remember(all) {
        val map = sortedMapOf<String, MutableList<Pair<Item, Double>>>(String.CASE_INSENSITIVE_ORDER)
        all.forEach { item ->
            val names = item.giftFor.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val price = item.purchasePrice.replace(',', '.').toDoubleOrNull() ?: 0.0
            names.forEach { n -> map.getOrPut(n) { mutableListOf() }.add(item to price / names.size) }
        }
        map
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(pad),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Gifts", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        }
        item {
            SectionCard("Gift info") {
                val p = progress
                if (p != null) {
                    Text("Checking items… ${p.first} of ${p.second}", style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(
                        progress = { if (p.second == 0) 0f else p.first / p.second.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        if (unchecked > 0) "$unchecked item${if (unchecked == 1) " hasn't" else "s haven't"} been checked for gift info yet."
                        else "All items have been checked.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { vm.syncGifts(false) }, enabled = unchecked > 0) { Text("Check new items") }
                        OutlinedButton(onClick = { vm.syncGifts(true) }) { Text("Re-check all") }
                    }
                }
            }
        }
        if (groups.isEmpty()) {
            item {
                EmptyState(
                    Icons.Outlined.CardGiftcard, "No gifts yet",
                    "Turn on Gift when editing an item and enter who it's for. Tap Check new items to scan the rest of your inventory.",
                    Modifier.height(260.dp),
                )
            }
        }
        groups.forEach { (person, rows) ->
            item(key = "g-$person") {
                val total = rows.sumOf { it.second }
                SectionCard("$person · ${rows.size} gift${if (rows.size == 1) "" else "s"}" +
                    if (total > 0) " · $" + String.format(java.util.Locale.US, "%.2f", total) else "") {
                    rows.forEach { (item, share) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpenItem(item.id) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(item.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            if (share > 0) Text("$" + String.format(java.util.Locale.US, "%.2f", share), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
