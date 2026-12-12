package app.homeboxdroid.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import app.homeboxdroid.BuildConfig
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.homeboxdroid.ui.screens.ItemDetailScreen
import app.homeboxdroid.ui.screens.ItemEditScreen
import app.homeboxdroid.ui.screens.LoginScreen
import app.homeboxdroid.ui.screens.MainScreen
import app.homeboxdroid.ui.screens.ScannerScreen

@Composable
fun AppRoot(vm: AppViewModel = viewModel()) {
    val session by vm.session.collectAsState()
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val start = remember { if (vm.session.value.loggedIn) "main" else "login" }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    // Follow the session: signed out -> login screen, signed in -> main screen + fresh sync.
    LaunchedEffect(session.loggedIn) {
        val route = nav.currentBackStackEntry?.destination?.route
        if (session.loggedIn) {
            if (route == "login") nav.navigate("main") { popUpTo("login") { inclusive = true } }
            vm.refresh()
            vm.checkUpdate(manual = false)
        } else if (route != null && route != "login") {
            nav.navigate("login") { popUpTo(0) }
        }
    }

    val upd by vm.update.collectAsState()
    when (val u = upd) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = vm::dismissUpdate,
            title = { Text("Update available") },
            text = { Text("Version ${u.info.name} is ready (you have ${BuildConfig.VERSION_NAME}).") },
            confirmButton = { TextButton(onClick = { vm.startUpdate(u.info) }) { Text("Update") } },
            dismissButton = { TextButton(onClick = vm::dismissUpdate) { Text("Later") } },
        )
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Downloading update…") },
            text = { LinearProgressIndicator(progress = { u.percent / 100f }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {},
        )
        else -> Unit
    }

    Box(Modifier.fillMaxSize()) {
        NavHost(navController = nav, startDestination = start) {
            composable("login") { LoginScreen(vm) }
            composable("main") {
                MainScreen(
                    vm = vm,
                    onOpenItem = { nav.navigate("item/$it") },
                    onAdd = {
                        vm.startEdit(null)
                        nav.navigate("edit")
                    },
                    onScan = { nav.navigate("scan/find") },
                )
            }
            composable("item/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
                val id = entry.arguments?.getString("id").orEmpty()
                ItemDetailScreen(
                    vm = vm,
                    itemId = id,
                    onBack = { nav.popBackStack() },
                    onEdit = {
                        vm.startEdit(id)
                        nav.navigate("edit")
                    },
                )
            }
            composable("edit") {
                ItemEditScreen(
                    vm = vm,
                    onBack = { nav.popBackStack() },
                    onScanSerial = { nav.navigate("scan/serial") },
                    onScanProduct = { nav.navigate("scan/product") },
                )
            }
            composable("scan/{mode}", arguments = listOf(navArgument("mode") { type = NavType.StringType })) { entry ->
                val mode = entry.arguments?.getString("mode").orEmpty()
                ScannerScreen(
                    vm = vm,
                    mode = mode,
                    onBack = { nav.popBackStack() },
                    onOpenItem = { id ->
                        nav.popBackStack()
                        nav.navigate("item/$id")
                    },
                    onCreateWithCode = { code ->
                        vm.startEdit(null)
                        vm.autofillFromBarcode(code)
                        nav.popBackStack()
                        nav.navigate("edit")
                    },
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}
