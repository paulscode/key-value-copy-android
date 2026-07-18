package com.paulscode.keyvaluecopy.ui.pair

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.paulscode.keyvaluecopy.pairing.PairPhase

@Composable
fun PairScreen(vm: PairViewModel, modifier: Modifier = Modifier) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasCamera = granted }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Pair with your server", style = MaterialTheme.typography.headlineSmall)

        when {
            state.phase != null && state.phase != PairPhase.Done -> PairingProgress(state.phase!!)
            state.payload == null -> ScanOrEnter(
                hasCamera = hasCamera,
                requestCamera = { permLauncher.launch(Manifest.permission.CAMERA) },
                onDetected = vm::onCodeDetected,
                onManual = vm::onManualEntry,
            )
            else -> ConfirmPair(
                label = state.label,
                onLabelChange = vm::onLabelChange,
                onPair = vm::startPairing,
                onRescan = vm::rescan,
            )
        }

        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Start)
        }
    }
}

@Composable
private fun ScanOrEnter(
    hasCamera: Boolean,
    requestCamera: () -> Unit,
    onDetected: (String) -> Unit,
    onManual: (String) -> Unit,
) {
    Text(
        "In the web app open Devices → Add device, then scan the QR code — " +
            "or paste the pairing code below.",
        style = MaterialTheme.typography.bodyMedium,
    )
    if (hasCamera) {
        QrScanner(
            onDetected = onDetected,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp)),
        )
    } else {
        OutlinedButton(onClick = requestCamera, modifier = Modifier.fillMaxWidth()) {
            Text("Enable camera to scan")
        }
    }

    var manual by remember { mutableStateOf("") }
    OutlinedTextField(
        value = manual,
        onValueChange = { manual = it },
        label = { Text("Pairing code / JSON") },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { onManual(manual) },
        enabled = manual.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Use this code") }
}

@Composable
private fun ConfirmPair(
    label: String,
    onLabelChange: (String) -> Unit,
    onPair: () -> Unit,
    onRescan: () -> Unit,
) {
    Text("Code accepted. Name this device so you can recognize it in the web app.")
    OutlinedTextField(
        value = label,
        onValueChange = onLabelChange,
        label = { Text("Device name") },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = onPair, modifier = Modifier.fillMaxWidth()) { Text("Pair") }
    OutlinedButton(onClick = onRescan, modifier = Modifier.fillMaxWidth()) { Text("Scan a different code") }
}

@Composable
private fun PairingProgress(phase: PairPhase) {
    val text = when (phase) {
        PairPhase.StartingTor -> "Connecting over Tor…"
        PairPhase.Claiming -> "Claiming the pairing code…"
        PairPhase.StoringKeys -> "Securing keys on this device…"
        PairPhase.Bootstrapping -> "Confirming the connection…"
        PairPhase.FirstSync -> "Downloading your vault…"
        PairPhase.Done -> "Done"
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        CircularProgressIndicator()
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}
