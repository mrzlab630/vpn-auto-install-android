package com.vpnautoinstall.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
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
        process.lifecycleScope.launch {
            container.preferences.settings.collect(lock::configure)
        }
        process.lifecycle.addObserver(object : DefaultLifecycleObserver {
            private var timer: Job? = null

            override fun onStart(owner: LifecycleOwner) {
                timer?.cancel()
                lock.onForeground()
            }

            override fun onStop(owner: LifecycleOwner) {
                val timeout = lock.onBackground() ?: return
                timer = owner.lifecycleScope.launch {
                    delay(timeout)
                    lock.expireIfNeeded()
                }
            }
        })
    }
}
