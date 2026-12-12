package app.homeboxdroid.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.homeboxdroid.ui.AppViewModel

private val FieldShape = RoundedCornerShape(16.dp)

@Composable
fun LoginScreen(vm: AppViewModel) {
    val session by vm.session.collectAsState()
    val busy by vm.loginBusy.collectAsState()
    val error by vm.loginError.collectAsState()

    val saved = remember { Regex("""^(https?)://([^/:]+)(?::(\d+))?""").find(session.serverUrl) }
    var host by rememberSaveable { mutableStateOf(saved?.groupValues?.get(2) ?: "") }
    var port by rememberSaveable { mutableStateOf(saved?.groupValues?.get(3)?.ifBlank { null } ?: if (saved == null) "3100" else "") }
    var https by rememberSaveable { mutableStateOf(saved?.groupValues?.get(1) == "https") }
    var user by rememberSaveable { mutableStateOf(session.username.takeIf { it != "API key" }.orEmpty()) }
    var secret by rememberSaveable { mutableStateOf("") }
    var useApiKey by rememberSaveable { mutableStateOf(false) }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.background))
        )
    ) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(84.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Inventory2, null, Modifier.size(42.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Homebox", style = MaterialTheme.typography.headlineLarge)
            Text(
                "Connect to your self-hosted server",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))

            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it },
                            label = { Text("Server IP / host") },
                            placeholder = { Text("192.168.1.10") },
                            singleLine = true,
                            shape = FieldShape,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.weight(2f),
                        )
                        OutlinedTextField(
                            value = port,
                            onValueChange = { port = it.filter { c -> c.isDigit() }.take(5) },
                            label = { Text("Port") },
                            placeholder = { Text("3100") },
                            singleLine = true,
                            shape = FieldShape,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Use HTTPS", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = https, onCheckedChange = { https = it })
                    }
                    if (!useApiKey) {
                        OutlinedTextField(
                            value = user,
                            onValueChange = { user = it },
                            label = { Text("Email / username") },
                            singleLine = true,
                            shape = FieldShape,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    OutlinedTextField(
                        value = secret,
                        onValueChange = { secret = it },
                        label = { Text(if (useApiKey) "API key" else "Password") },
                        singleLine = true,
                        shape = FieldShape,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Sign in with an API key", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = useApiKey, onCheckedChange = { useApiKey = it })
                    }

                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }

                    Button(
                        onClick = { vm.login(buildServerUrl(host, port, https), user, secret, useApiKey) },
                        enabled = !busy && host.isNotBlank() && secret.isNotBlank() && (useApiKey || user.isNotBlank()),
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Text("Connect")
                    }
                }
            }
        }
    }
}

/** Joins the separate host and port fields; tolerates a pasted scheme, port or path in the host field. */
private fun buildServerUrl(hostInput: String, port: String, https: Boolean): String {
    var h = hostInput.trim().substringAfter("://").substringBefore("/")
    var p = port.trim()
    if (h.count { it == ':' } == 1) {
        val (hh, pp) = h.split(":")
        h = hh
        if (p.isBlank()) p = pp
    }
    return (if (https) "https" else "http") + "://" + h + if (p.isNotBlank()) ":$p" else ""
}
