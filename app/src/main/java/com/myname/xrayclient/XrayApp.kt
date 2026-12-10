package com.myname.xrayclient

import android.app.Application
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.myname.xrayclient.vpn.SubscriptionWorker
import java.io.File
import java.util.concurrent.TimeUnit

// Extends ics-openvpn's Application so its status/log plumbing
// (StatusListener binding to the :openvpn process) is initialized.
class XrayApp : de.blinkt.openvpn.core.ICSOpenVPNApplication() {
    override fun onCreate() {
        super.onCreate()
        scheduleSubscriptionUpdate()
    }

    private fun scheduleSubscriptionUpdate() {
        // Application.onCreate also runs in the :openvpn secondary process,
        // where androidx.startup's InitializationProvider (main process only)
        // never ran, so WorkManager is not initialized there and
        // WorkManager.getInstance() throws. Only schedule from the main
        // process, and never let scheduling crash app startup.
        if (!isMainProcess()) return
        try {
            // Auto-update subscription every 6 hours when network is available.
            val request = PeriodicWorkRequestBuilder<SubscriptionWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                "subscription-update", ExistingPeriodicWorkPolicy.KEEP, request)
        } catch (e: Exception) {
            // Subscription auto-update is best-effort; manual update still works.
        }
    }

    private fun isMainProcess(): Boolean {
        val processName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            try {
                File("/proc/self/cmdline").readText().trim { it <= ' ' || it == '\u0000' }
            } catch (e: Exception) {
                null
            }
        }
        // If the process name cannot be determined, assume main process;
        // the try/catch above still prevents a startup crash.
        return processName == null || processName == packageName
    }
}
