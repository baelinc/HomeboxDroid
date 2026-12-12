package app.homeboxdroid.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
        } else if (route != null && route != "login") {
            nav.navigate("login") { popUpTo(0) }
        }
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
                )
            }
            composable("scan/{mode}", arguments = listOf(navArgument("mode") { type = NavType.StringType })) { entry ->
                val mode = entry.arguments?.getString("mode").orEmpty()
                ScannerScreen(
                    vm = vm,
                    serialMode = mode == "serial",
                    onBack = { nav.popBackStack() },
                    onOpenItem = { id ->
                        nav.popBackStack()
                        nav.navigate("item/$id")
                    },
                    onCreateWithCode = { code ->
                        vm.startEdit(null, serial = code)
                        nav.popBackStack()
                        nav.navigate("edit")
                    },
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}
