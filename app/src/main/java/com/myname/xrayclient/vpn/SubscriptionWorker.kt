package com.myname.xrayclient.vpn

import android.content.Context
import androidx.room.Room
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.myname.xrayclient.data.AppDatabase
import com.myname.xrayclient.data.ConfigRepository
import com.myname.xrayclient.data.SettingsStore
import kotlinx.coroutines.flow.first

/** WorkManager job: refreshes the subscription every 6 hours (scheduled in XrayApp). */
class SubscriptionWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val url = SettingsStore(applicationContext).settings.first().subscriptionUrl
        if (url.isBlank()) return Result.success()
        return try {
            val db = Room.databaseBuilder(applicationContext, AppDatabase::class.java, "xray.db").build()
            ConfigRepository(db.configDao()).updateSubscription(url)
            LogBus.log("Subscription auto-updated")
            Result.success()
        } catch (e: Exception) {
            LogBus.log("Subscription update failed: ${e.message}")
            Result.retry()
        }
    }
}
