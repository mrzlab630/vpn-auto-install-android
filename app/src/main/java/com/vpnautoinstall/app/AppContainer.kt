package com.vpnautoinstall.app

import android.content.Context
import android.os.SystemClock
import com.vpnautoinstall.app.lock.LockController
import com.vpnautoinstall.core.deploy.ScriptAssembler
import com.vpnautoinstall.core.vault.MasterKeyProvider
import com.vpnautoinstall.core.vault.VaultRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AppContainer(context: Context) {
    val scriptAssembler by lazy { ScriptAssembler(AssetScriptSource(context)).also { it.verifyChecksums() } }
    val preferences = PreferencesRepository(context)
    val lock = LockController(SystemClock::elapsedRealtime)
    private val keys = MasterKeyProvider(File(context.noBackupFilesDir, "vault"))
    private val vaultMutex = Mutex()

    /** Serialized read/modify/write scope. Do not retain repositories or secrets in UI state. */
    internal suspend fun <T> withVault(
        lease: LockController.ServiceLease? = null,
        operation: (VaultRepository) -> T,
    ): T = withContext(Dispatchers.IO) {
        vaultMutex.withLock {
            lock.requireAccess(lease)
            val repository = VaultRepository(keys.openStore())
            lock.requireAccess(lease)
            val result = operation(repository)
            lock.requireAccess(lease)
            result
        }
    }
}
