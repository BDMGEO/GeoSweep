package com.geoauto.app.offline

import android.app.job.JobParameters
import android.app.job.JobService

/**
 * JobService placeholder for user-initiated offline basemap region downloads (API 34+).
 */
class OfflineDownloadJobService : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        jobFinished(params, false)
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false
}
