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
            NotificationChannel(CHANNEL, "Установка VPN", NotificationManager.IMPORTANCE_LOW),
        )
        scope.launch {
            combine(container.jobs.observeAll(), container.provisioning.active) { jobs, running ->
                jobs.firstOrNull { it.jobId in running }
            }.collect { job ->
                if (job != null && active.containsKey(job.jobId)) {
                    startForeground(NOTIFICATION, notification(job.progress(), job.step()))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val id = intent?.getStringExtra(JOB_ID)
        if (intent == null || id.isNullOrBlank()) {
            if (active.isEmpty()) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (active.containsKey(id)) return START_NOT_STICKY
        startForeground(NOTIFICATION, notification("[1/6] Проверка заказа", 1))
        val task = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val coordinator = container.provisioning
                val pin = intent.getStringExtra(FINGERPRINT)
                when {
                    intent.hasExtra(AUTO_DNS) ->
                        coordinator.confirmDnsAndContinue(id, intent.getBooleanExtra(AUTO_DNS, false))
                    pin != null -> coordinator.approveSshAndContinue(id, pin)
                    else -> coordinator.startOrResume(id)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IllegalStateException) {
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
        scope.cancel()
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
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_shield_monochrome)
            .setContentTitle("VPN AutoInstall · Vultr")
            .setContentText(stage)
            .setContentIntent(open)
            .setProgress(6, step, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
    }

    companion object {
        private const val CHANNEL = "provisioning_channel"
        private const val NOTIFICATION = 301
        private const val JOB_ID = "jobId"
        private const val AUTO_DNS = "autoDns"
        private const val FINGERPRINT = "fingerprint"

        fun start(context: Context, jobId: String, autoDns: Boolean? = null, fingerprint: String? = null) {
            val intent = Intent(context, ProvisioningService::class.java).putExtra(JOB_ID, jobId)
            if (autoDns != null) intent.putExtra(AUTO_DNS, autoDns)
            if (fingerprint != null) intent.putExtra(FINGERPRINT, fingerprint)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
