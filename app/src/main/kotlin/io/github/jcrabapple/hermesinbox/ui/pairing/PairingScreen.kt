package io.github.jcrabapple.hermesinbox.ui.pairing

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

fun parsePairingUri(raw: String): Pair<String?, String?> {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("hermesinbox://pair", ignoreCase = true)) return null to null
    val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null to null
    return uri.getQueryParameter("url") to uri.getQueryParameter("code")
}

@Composable
fun PairingScreen(
    initialUrl: String = "",
    initialCode: String = "",
    onPair: (
        baseUrl: String,
        pairCode: String,
        deviceName: String,
        allowInsecureLan: Boolean,
        cfId: String?,
        cfSecret: String?,
    ) -> Unit,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    modifier: Modifier = Modifier,
) {
    var serverUrl by remember(initialUrl) { mutableStateOf(initialUrl) }
    var pairCode by remember(initialCode) { mutableStateOf(initialCode) }
    var deviceName by remember { mutableStateOf("Android Phone") }
    var allowLanHttp by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var cfId by remember { mutableStateOf("") }
    var cfSecret by remember { mutableStateOf("") }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Pair Hermes Inbox",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "Run `hermes-inbox pair-qr --url https://your-host` on your server and paste the 5-minute pairing code or URI below. Your master token never enters this phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = serverUrl,
                onValueChange = { input ->
                    val (parsedUrl, parsedCode) = parsePairingUri(input)
                    if (parsedUrl != null || parsedCode != null) {
                        if (parsedUrl != null) serverUrl = parsedUrl
                        if (parsedCode != null) pairCode = parsedCode
                    } else {
                        serverUrl = input
                    }
                },
                label = { Text("Server URL (https:// preferred)") },
                placeholder = { Text("https://inbox.example.com") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = pairCode,
                onValueChange = { input ->
                    val (parsedUrl, parsedCode) = parsePairingUri(input)
                    if (parsedCode != null) {
                        pairCode = parsedCode
                        if (parsedUrl != null && serverUrl.isBlank()) serverUrl = parsedUrl
                    } else {
                        pairCode = input
                    }
                },
                label = { Text("Single-use pairing code") },
                placeholder = { Text("hp_...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = deviceName,
                onValueChange = { deviceName = it },
                label = { Text("Device name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Allow Tailscale / LAN HTTP",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Off by default. Permits http:// only on RFC1918 and 100.64.0.0/10.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = allowLanHttp, onCheckedChange = { allowLanHttp = it })
            }

            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(if (showAdvanced) "Hide Cloudflare Access headers" else "Cloudflare Access headers (HTTPS only)")
            }

            if (showAdvanced) {
                OutlinedTextField(
                    value = cfId,
                    onValueChange = { cfId = it },
                    label = { Text("CF-Access-Client-Id (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = cfSecret,
                    onValueChange = { cfSecret = it },
                    label = { Text("CF-Access-Client-Secret (optional)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }

            Spacer(Modifier.height(4.dp))
            Button(
                onClick = {
                    onPair(
                        serverUrl.trim(),
                        pairCode.trim(),
                        deviceName.trim(),
                        allowLanHttp,
                        cfId.trim().takeIf { it.isNotBlank() },
                        cfSecret.trim().takeIf { it.isNotBlank() },
                    )
                },
                enabled = !isLoading && serverUrl.isNotBlank() && pairCode.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (isLoading) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                } else {
                    Text("Pair Device")
                }
            }
        }
    }
}
