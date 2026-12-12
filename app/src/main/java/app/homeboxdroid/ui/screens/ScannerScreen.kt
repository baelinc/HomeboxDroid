package app.homeboxdroid.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.homeboxdroid.data.ScanResult
import app.homeboxdroid.ui.AppViewModel
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.launch

/**
 * Camera barcode / QR scanner.
 *  - mode "serial": the first code read is written into the item form's serial number field.
 *  - mode "product": the code is looked up online and the new-item form is pre-filled.
 *  - mode "find": the code is looked up (Homebox QR labels, asset ids, serial/model numbers).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    vm: AppViewModel,
    mode: String,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
    onCreateWithCode: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    var scanning by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<ScanResult?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (mode) {
                            "serial" -> "Scan serial number"
                            "product" -> "Scan product barcode"
                            else -> "Scan code"
                        }
                    )
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (granted) {
                CameraPreview(enabled = scanning) { code ->
                    scanning = false
                    if (mode == "serial") {
                        vm.updateDraft { it.copy(serialNumber = code) }
                        onBack()
                    } else if (mode == "product") {
                        vm.autofillFromBarcode(code)
                        onBack()
                    } else {
                        scope.launch {
                            val r = vm.lookup(code)
                            if (r == null) scanning = true else result = r
                        }
                    }
                }
                Box(
                    Modifier.align(Alignment.Center).size(260.dp)
                        .border(3.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(28.dp))
                )
                Text(
                    "Point the camera at a barcode or QR code",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(32.dp)
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            } else {
                Text("Camera permission is needed to scan codes.", Modifier.padding(24.dp))
            }
        }
    }

    when (val r = result) {
        is ScanResult.Found -> LaunchedEffect(r) { onOpenItem(r.item.id) }
        is ScanResult.Many -> AlertDialog(
            onDismissRequest = { result = null; scanning = true },
            title = { Text("Several matches") },
            text = {
                androidx.compose.foundation.layout.Column {
                    r.items.forEach { item ->
                        ListItem(
                            headlineContent = { Text(item.name) },
                            supportingContent = { Text(item.location?.name.orEmpty()) },
                            trailingContent = { TextButton(onClick = { onOpenItem(item.id) }) { Text("Open") } },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { result = null; scanning = true }) { Text("Scan again") } },
        )
        is ScanResult.None -> AlertDialog(
            onDismissRequest = { result = null; scanning = true },
            title = { Text("No matching item") },
            text = { Text("Nothing in your inventory matches “${r.code}”. Create a new item and fill it in from the barcode?") },
            confirmButton = { TextButton(onClick = { onCreateWithCode(r.code) }) { Text("Create item") } },
            dismissButton = { TextButton(onClick = { result = null; scanning = true }) { Text("Scan again") } },
        )
        null -> Unit
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraPreview(enabled: Boolean, onCode: (String) -> Unit) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnCode by rememberUpdatedState(onCode)
    val currentEnabled by rememberUpdatedState(enabled)
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient() }
    val fired = remember { AtomicBoolean(false) }
    LaunchedEffect(enabled) { if (enabled) fired.set(false) }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            scanner.close()
            executor.shutdown()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { c ->
            val previewView = PreviewView(c)
            val providerFuture = ProcessCameraProvider.getInstance(c)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { proxy ->
                    val media = proxy.image
                    if (media == null || !currentEnabled) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    val image = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                    scanner.process(image)
                        .addOnSuccessListener { codes ->
                            val value = codes.firstNotNullOfOrNull { it.rawValue?.takeIf { v -> v.isNotBlank() } }
                            if (value != null && currentEnabled && fired.compareAndSet(false, true)) currentOnCode(value)
                        }
                        .addOnCompleteListener { proxy.close() }
                }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }, ContextCompat.getMainExecutor(c))
            previewView
        },
    )
}
