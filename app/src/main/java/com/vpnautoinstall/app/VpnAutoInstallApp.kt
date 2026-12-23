package com.vpnautoinstall.app

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.vpnautoinstall.app.lock.BackgroundLockCoordinator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class VpnAutoInstallApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        val process = ProcessLifecycleOwner.get()
        val lock = container.lock
        val coordinator = BackgroundLockCoordinator(
            lock, container.identityGate, SystemClock::elapsedRealtime,
        ) { timeout, action ->
            process.lifecycleScope.launch {
                delay(timeout)
                action()
            }
        }
        process.lifecycleScope.launch {
            container.preferences.settings.collect(lock::configure)
        }
        process.lifecycleScope.launch {
            container.identityGate.pending.collect(coordinator::onIdentityChanged)
        }
        process.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = coordinator.onStart()
            override fun onStop(owner: LifecycleOwner) = coordinator.onStop()
        })
    }
}
