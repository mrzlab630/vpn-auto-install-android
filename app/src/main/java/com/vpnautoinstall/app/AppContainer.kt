package com.vpnautoinstall.app

import android.content.Context
import android.os.SystemClock
import androidx.room.Room
import com.vpnautoinstall.app.config.AppConfig.Storage
import com.vpnautoinstall.app.lock.IdentityConfirmationGate
import com.vpnautoinstall.app.lock.LockController
import com.vpnautoinstall.app.probe.AndroidDirectSocketProvider
import com.vpnautoinstall.app.probe.DiagnosticsRunner
import com.vpnautoinstall.app.provisioning.AppDatabase
import com.vpnautoinstall.app.provisioning.ProvisionJobStore
import com.vpnautoinstall.app.provisioning.ProvisioningCoordinator
import com.vpnautoinstall.app.provisioning.SshDeploymentRunner
import com.vpnautoinstall.core.deploy.DeployPlanner
import com.vpnautoinstall.core.deploy.ScriptAssembler
import com.vpnautoinstall.core.vault.MasterKeyProvider
import com.vpnautoinstall.core.vault.VaultRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface VaultAccess {
    suspend fun <T> withVault(
        lease: LockController.ServiceLease? = null,
        operation: (VaultRepository) -> T,
    ): T
}

class AppContainer(context: Context) : VaultAccess {
    val scriptAssembler by lazy { ScriptAssembler(AssetScriptSource(context)).also { it.verifyChecksums() } }
    val preferences = PreferencesRepository(context)
    val identityGate = IdentityConfirmationGate()
    val lock = LockController(SystemClock::elapsedRealtime)
    private val keys = MasterKeyProvider(File(context.noBackupFilesDir, Storage.VAULT_DIR_NAME))
    private val vaultMutex = Mutex()
    val diagnostics = DiagnosticsRunner(this) { AndroidDirectSocketProvider(context) }
    private val database by lazy {
        Room.databaseBuilder(context, AppDatabase::class.java, Storage.DATABASE_NAME).build()
    }
    val jobs by lazy { ProvisionJobStore(database.provisionJobs()) }
    val provisioning by lazy {
        ProvisioningCoordinator(lock, jobs, this, SshDeploymentRunner(this) { DeployPlanner(scriptAssembler) })
    }

    /**
     * Serialized read/modify/write scope. Do not retain repositories or secrets in UI state.
     * The final requireAccess fails closed if access expired during the operation: a completed
     * write is not rolled back, but its result must not escape to a locked caller.
     */
    override suspend fun <T> withVault(
        lease: LockController.ServiceLease?,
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
