package com.paulscode.keyvaluecopy

import android.content.Context
import androidx.room.Room
import com.paulscode.keyvaluecopy.crypto.SecretStore
import com.paulscode.keyvaluecopy.data.SettingsStore
import com.paulscode.keyvaluecopy.data.VaultDatabase
import com.paulscode.keyvaluecopy.data.VaultRepository
import com.paulscode.keyvaluecopy.lock.LockController
import com.paulscode.keyvaluecopy.net.ArtiTorController
import com.paulscode.keyvaluecopy.net.TorController
import com.paulscode.keyvaluecopy.net.Transport
import com.paulscode.keyvaluecopy.pairing.PairingCoordinator
import android.util.Log
import com.paulscode.keyvaluecopy.sync.SyncEngine
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency graph (no DI framework). One instance per process, held by
 * [App]. Wires the storage, transport, Tor seam, and pairing pieces together.
 */
class AppContainer(context: Context) {
    val db: VaultDatabase = Room.databaseBuilder(
        context, VaultDatabase::class.java, "kvc.db",
    ).addMigrations(VaultDatabase.MIGRATION_1_2).build()

    val secrets = SecretStore(context)
    val settings = SettingsStore(context)

    // Embedded Arti (Tor) behind the TorController seam. Only started when needed
    // (off-LAN); LAN sync never touches it.
    val tor: TorController = ArtiTorController(context)

    val transport = Transport(
        endpoints = settings.endpoints,
        tor = tor,
        apiKeyProvider = { secrets.getApiKey() },
    )

    val pairing = PairingCoordinator(
        transport = transport,
        tor = tor,
        secrets = secrets,
        settings = settings,
        dao = db.entryDao(),
    )

    // A background sync/Tor failure should surface as a status, never crash the
    // app; swallow-and-log any throwable that escapes a background coroutine.
    private val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, t -> Log.w("KVC", "background task failed", t) },
    )

    val syncEngine = SyncEngine(transport, db.entryDao(), settings)

    val vault = VaultRepository(db.entryDao(), syncEngine, secrets, appScope)

    val lock = LockController()

    val isPaired: Boolean get() = settings.isPaired && secrets.hasApiKey()

    /** Unpair this device: wipe secrets, settings, and the local vault mirror. */
    suspend fun unpair() {
        secrets.clear()
        settings.clear()
        db.clearAllTables()
    }
}
