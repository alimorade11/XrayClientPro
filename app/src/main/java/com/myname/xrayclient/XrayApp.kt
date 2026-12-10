package com.myname.xrayclient

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.myname.xrayclient.vpn.SubscriptionWorker
import java.util.concurrent.TimeUnit

class XrayApp : Application() {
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
