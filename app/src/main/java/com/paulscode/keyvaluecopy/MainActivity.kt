package com.paulscode.keyvaluecopy

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.fragment.app.FragmentActivity
import com.paulscode.keyvaluecopy.lock.BiometricGate
import com.paulscode.keyvaluecopy.lock.LockScreen
import com.paulscode.keyvaluecopy.sync.SyncWorker
import com.paulscode.keyvaluecopy.ui.pair.PairScreen
import com.paulscode.keyvaluecopy.ui.pair.PairViewModel
import com.paulscode.keyvaluecopy.ui.settings.SettingsScreen
import com.paulscode.keyvaluecopy.ui.theme.KeyValueCopyTheme
import com.paulscode.keyvaluecopy.ui.vault.VaultScreen
import com.paulscode.keyvaluecopy.ui.vault.VaultViewModel

private enum class Screen { Vault, Settings }

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // No screenshots / recents preview of the vault (plan §10).
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        val container = (application as App).container
        // Re-lock after time in the background.
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = container.lock.onStart()
            override fun onStop(owner: LifecycleOwner) = container.lock.onStop()
        })

        setContent {
            KeyValueCopyTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var paired by remember { mutableStateOf(container.isPaired) }
                    if (!paired) {
                        PairFlow(container) { paired = true }
                    } else {
                        LockGate(container) {
                            var screen by remember { mutableStateOf(Screen.Vault) }
                            LaunchedEffect(Unit) {
                                SyncWorker.schedulePeriodic(this@MainActivity)
                                container.vault.syncNow()
                            }
                            when (screen) {
                                Screen.Vault -> {
                                    val vm: VaultViewModel = viewModel(
                                        factory = viewModelFactory {
                                            initializer { VaultViewModel(container.vault) }
                                        },
                                    )
                                    VaultScreen(vm, onOpenSettings = { screen = Screen.Settings })
                                }
                                Screen.Settings -> SettingsScreen(
                                    onBack = { screen = Screen.Vault },
                                    onUnpaired = { paired = false },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun LockGate(container: AppContainer, content: @Composable () -> Unit) {
        val locked by container.lock.locked.collectAsStateWithLifecycle()
        // No lockable credential → don't strand the user behind a gate.
        LaunchedEffect(Unit) {
            if (!BiometricGate.isAvailable(this@MainActivity)) container.lock.disable()
        }
        if (locked) {
            LaunchedEffect(Unit) { promptUnlock(container) }
            LockScreen(onUnlock = { promptUnlock(container) })
        } else {
            content()
        }
    }

    private fun promptUnlock(container: AppContainer) {
        BiometricGate.prompt(
            activity = this,
            onSuccess = { container.lock.unlock() },
            onFailure = { /* stay locked; user can retry via the Unlock button */ },
        )
    }

    @Composable
    private fun PairFlow(container: AppContainer, onPaired: () -> Unit) {
        val vm: PairViewModel = viewModel(
            factory = viewModelFactory {
                initializer {
                    PairViewModel(container.pairing, defaultLabel = Build.MODEL ?: "Android device")
                }
            },
        )
        val state by vm.state.collectAsStateWithLifecycle()
        if (state.done) onPaired()
        PairScreen(vm)
    }
}
