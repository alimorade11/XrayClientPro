package com.myname.xrayclient

import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.myname.xrayclient.vpn.SubscriptionWorker
import java.util.concurrent.TimeUnit

// Extends ics-openvpn's Application so its status/log plumbing
// (StatusListener binding to the :openvpn process) is initialized.
class XrayApp : de.blinkt.openvpn.core.ICSOpenVPNApplication() {
    override fun onCreate() {
        super.onCreate()
        // Auto-update subscription every 6 hours when network is available.
        val request = PeriodicWorkRequestBuilder<SubscriptionWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "subscription-update", ExistingPeriodicWorkPolicy.KEEP, request)
    }
}
