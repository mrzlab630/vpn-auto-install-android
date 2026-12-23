package com.vpnautoinstall.app.provisioning

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.vpnautoinstall.app.MainActivity
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.VpnAutoInstallApp
import com.vpnautoinstall.app.config.AppConfig.Provisioning
import com.vpnautoinstall.app.lock.VaultLockedException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class ProvisioningService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val active = ConcurrentHashMap<String, Job>()
    private val container get() = (application as VpnAutoInstallApp).container
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = checkNotNull(getSystemService(NotificationManager::class.java))
        manager.createNotificationChannel(
            NotificationChannel(Provisioning.CHANNEL_ID, "Установка VPN", NotificationManager.IMPORTANCE_LOW),
        )
        scope.launch {
            combine(container.jobs.observeAll(), container.provisioning.active) { jobs, running ->
                jobs.firstOrNull { it.jobId in running }
            }.collect { job ->
                if (job != null && active[job.jobId]?.isActive == true) {
                    startForeground(Provisioning.NOTIFICATION_ID, notification(job.progress(), job.step()))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val id = intent?.getStringExtra(Provisioning.EXTRA_JOB_ID)
        if (intent == null || id.isNullOrBlank()) {
            if (active.isEmpty()) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (active.containsKey(id)) return START_NOT_STICKY
        startForeground(
            Provisioning.NOTIFICATION_ID, notification("[1/${Provisioning.PROGRESS_MAX}] Проверка заказа", 1),
        )
        val task = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val coordinator = container.provisioning
                val pin = intent.getStringExtra(Provisioning.EXTRA_FINGERPRINT)
                when {
                    intent.hasExtra(Provisioning.EXTRA_AUTO_DNS) ->
                        coordinator.confirmDnsAndContinue(id, intent.getBooleanExtra(Provisioning.EXTRA_AUTO_DNS, false))
                    pin != null -> coordinator.approveSshAndContinue(id, pin)
                    else -> coordinator.startOrResume(id)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: VaultLockedException) {
                // Locked before the lease was minted. Resume explicitly from the unlocked UI.
            } finally {
                active.remove(id)
                if (active.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(lastStart)
                }
            }
        }
        if (active.putIfAbsent(id, task) == null) task.start() else task.cancel()
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // The service may receive a new start before onDestroy. Keep its parent scope alive.
        active.values.toList().forEach { it.cancel() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(stage: String, step: Int): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, Provisioning.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield_monochrome)
            .setContentTitle("VPN AutoInstall · Vultr")
            .setContentText(stage)
            .setContentIntent(open)
            .setProgress(Provisioning.PROGRESS_MAX, step, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
    }

    companion object {
        fun start(context: Context, jobId: String, autoDns: Boolean? = null, fingerprint: String? = null) {
            val intent = Intent(context, ProvisioningService::class.java).putExtra(Provisioning.EXTRA_JOB_ID, jobId)
            if (autoDns != null) intent.putExtra(Provisioning.EXTRA_AUTO_DNS, autoDns)
            if (fingerprint != null) intent.putExtra(Provisioning.EXTRA_FINGERPRINT, fingerprint)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
