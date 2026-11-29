package com.amyrmo.damavand.lite.ui

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.amyrmo.damavand.lite.ProfileRepository
import java.io.IOException

/** Background subscription refresh (WorkManager, 12 h, Wi-Fi-only). */
class SubRefreshWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            // 1.0.4 (C-6): the old code returned success no matter what,
            // so a network failure was never retried — and EVERY
            // exception (even a bug) retried forever. Now: retry only
            // when every subscription that tried failed on the network
            // (or the fetch threw an IOException); a run with at least
            // one success, or failures that are not the network's fault
            // (bad link, no usable configs), is a success.
            val result = ProfileRepository(applicationContext).refreshAllDetailed()
            val tried = result.perSub.values
            // A 4xx is the server saying no — retrying will not fix it.
            val transient = { r: ProfileRepository.FetchResult ->
                r is ProfileRepository.FetchResult.NetworkError ||
                    (r is ProfileRepository.FetchResult.HttpError && r.status >= 500)
            }
            if (tried.isNotEmpty() && tried.all(transient)) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (e: IOException) {
            Result.retry()
        } catch (_: Exception) {
            Result.success()
        }
    }
}
