package com.director.app.render

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

class RenderScheduleWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val projectId = inputData.getString(KEY_PROJECT_ID) ?: return Result.failure()
        RenderForegroundService.start(applicationContext, projectId)
        return Result.success()
    }

    companion object {
        private const val KEY_PROJECT_ID = "project_id"

        fun schedule(context: Context, projectId: String, triggerAtMillis: Long) {
            val delayMillis = (triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            val request = OneTimeWorkRequestBuilder<RenderScheduleWorker>()
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(KEY_PROJECT_ID to projectId))
                .addTag("render_$projectId")
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "render_$projectId",
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
