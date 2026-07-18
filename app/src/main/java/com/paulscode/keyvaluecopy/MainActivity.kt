package com.paulscode.keyvaluecopy

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.paulscode.keyvaluecopy.ui.theme.KeyValueCopyTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.paulscode.keyvaluecopy.ui.pair.PairScreen
import com.paulscode.keyvaluecopy.ui.pair.PairViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as App).container
        setContent {
            KeyValueCopyTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var paired by remember { mutableStateOf(container.isPaired) }
                    if (paired) {
                        PairedPlaceholder()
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

@Composable
private fun PairedPlaceholder() {
    Column(modifier = Modifier.padding(24.dp)) {
        Text("Key Value Copy", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("Paired. Vault list & sync land in the next milestone.")
    }
}
