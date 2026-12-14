package com.example.iptv

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** Refreshes channels, movies and shows once a day (around 04:00) even when the app is closed. */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val p = applicationContext.getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val server = p.getString("server", null) ?: return@withContext Result.success()
        val c = Creds(server, p.getString("user", "") ?: "", p.getString("pass", "") ?: "")
        fun stillActive() = !isStopped && p.getBoolean("s_daily", true) &&
            p.getString("server", null) == c.server && p.getString("user", "") == c.user &&
            p.getString("pass", "") == c.pass
        if (!stillActive()) return@withContext Result.success()
        try {
            Repo.clearCache()
            Repo.verify(c)
            var liveList: List<Media> = emptyList()
            for (k in Kind.values()) {
                val l = Repo.fetch(c, k)
                if (!stillActive()) return@withContext Result.success()
                if (k == Kind.LIVE) liveList = l
                Cache.save(applicationContext.noBackupFilesDir, c, k, l)
            }
            try {
                val wanted = liveList.mapNotNull { it.epgId?.lowercase() }.toHashSet()
                val g = Repo.xmltv(c, wanted, System.currentTimeMillis())
                if (!stillActive()) return@withContext Result.success()
                if (g.isNotEmpty()) Cache.saveEpg(applicationContext.noBackupFilesDir, c, g)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {}
            if (!stillActive()) return@withContext Result.success()
            p.edit().putLong("synced_" + Cache.key(c), System.currentTimeMillis()).apply()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            Result.failure()
        } catch (e: Exception) {
            if (runAttemptCount >= 2) Result.failure() else Result.retry()
        }
    }

    companion object {
        fun schedule(ctx: Context, on: Boolean) {
            val wm = WorkManager.getInstance(ctx)
            if (!on) { wm.cancelUniqueWork("daily_sync"); return }
            val now = Calendar.getInstance()
            val next = (now.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 4); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
                if (before(now)) add(Calendar.DAY_OF_YEAR, 1)
            }
            val req = PeriodicWorkRequestBuilder<SyncWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(next.timeInMillis - now.timeInMillis, TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork("daily_sync", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
