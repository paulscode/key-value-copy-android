package com.paulscode.keyvaluecopy

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.fillMaxSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.paulscode.keyvaluecopy.sync.SyncWorker
import com.paulscode.keyvaluecopy.ui.pair.PairScreen
import com.paulscode.keyvaluecopy.ui.pair.PairViewModel
import com.paulscode.keyvaluecopy.ui.theme.KeyValueCopyTheme
import com.paulscode.keyvaluecopy.ui.vault.VaultScreen
import com.paulscode.keyvaluecopy.ui.vault.VaultViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as App).container
        setContent {
            KeyValueCopyTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var paired by remember { mutableStateOf(container.isPaired) }
                    if (paired) {
                        val context = LocalContext.current
                        LaunchedEffect(Unit) {
                            SyncWorker.schedulePeriodic(context)
                            container.vault.syncNow() // refresh on entering the vault
                        }
                        val vm: VaultViewModel = viewModel(
                            factory = viewModelFactory {
                                initializer { VaultViewModel(container.vault) }
                            },
                        )
                        VaultScreen(vm)
                    } else {
                        val vm: PairViewModel = viewModel(
                            factory = viewModelFactory {
                                initializer {
                                    PairViewModel(container.pairing, defaultLabel = Build.MODEL ?: "Android device")
                                }
                            },
                        )
                        val state by vm.state.collectAsStateWithLifecycle()
                        if (state.done) paired = true
                        PairScreen(vm)
                    }
                }
            }
        }
    }
}
