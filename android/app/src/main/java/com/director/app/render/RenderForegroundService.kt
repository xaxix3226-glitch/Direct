package com.director.app.render

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.director.app.MainActivity
import com.director.app.data.AssetLibraryRepository
import com.director.app.data.ProjectRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class RenderForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                RenderStateHolder.activeSessionId?.let { FFmpegKit.cancel(it) }
                RenderStateHolder.update {
                    it.copy(phase = RenderPhase.CANCELLED)
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val projectId = intent.getStringExtra(EXTRA_PROJECT_ID) ?: run {
                    stopSelf()
                    return START_NOT_STICKY
                }
                ensureNotificationChannel()
                startForeground(
                    NOTIFICATION_ID,
                    buildProgressNotification(progressPercent = 0, title = "Preparing render...")
                )
                startRender(projectId)
            }
        }
        return START_NOT_STICKY
    }

    private fun startRender(projectId: String) {
        serviceScope.launch {
            val projectRepo = ProjectRepository(applicationContext)
            val libraryRepo = AssetLibraryRepository(applicationContext)

            val project = projectRepo.getProject(projectId)
            if (project == null) {
                RenderStateHolder.update {
                    it.copy(
                        projectId = projectId,
                        phase = RenderPhase.FAILED,
                        fullLog = "Project not found in app storage."
                    )
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }

            val mainVideo = projectRepo.resolveStoredFile(project.videoRelativePath)
            val assFile = projectRepo.resolveStoredFile(project.planRelativePath)
            val outputFile = projectRepo.exportOutputFile(project.id)
            val libraryMap = libraryRepo.loadLibraryMap()

            FfmpegCommandBuilder.registerBundledFonts(applicationContext)

            val args = FfmpegCommandBuilder.buildArguments(
                project = project,
                mainVideoFile = mainVideo,
                assFile = assFile,
                outputFile = outputFile,
                libraryMap = libraryMap,
                resolveAssetFile = libraryRepo::resolveAssetFile
            )

            val totalDurationMs = project.videoDurationMillis.coerceAtLeast(1L)
            val logBuffer = StringBuilder()
            logBuffer.append("ffmpeg ").append(args.joinToString(" ")).append("\n\n")

            RenderStateHolder.update {
                RenderStatus(
                    projectId = project.id,
                    phase = RenderPhase.RUNNING,
                    progress = 0f,
                    outputFilePath = null,
                    fullLog = logBuffer.toString()
                )
            }

            val session = FFmpegKit.executeWithArgumentsAsync(
                args.toTypedArray(),
                { completedSession ->
                    val returnCode = completedSession.returnCode
                    val finalLog = logBuffer.toString() + "\n" + (completedSession.allLogsAsString ?: "")
                    RenderStateHolder.activeSessionId = null

                    when {
                        ReturnCode.isSuccess(returnCode) -> {
                            serviceScope.launch {
                                projectRepo.markReadyToReview(
                                    projectId = project.id,
                                    exportedRelativePath = "${project.id}/${outputFile.name}"
                                )
                                RenderStateHolder.update {
                                    it.copy(
                                        phase = RenderPhase.SUCCEEDED,
                                        progress = 1f,
                                        outputFilePath = outputFile.absolutePath,
                                        fullLog = finalLog
                                    )
                                }
                                sendReadyToReviewNotification(project.id, project.title)
                                stopForeground(STOP_FOREGROUND_REMOVE)
                                stopSelf()
                            }
                        }

                        ReturnCode.isCancel(returnCode) -> {
                            if (outputFile.exists()) outputFile.delete()
                            RenderStateHolder.update {
                                it.copy(
                                    phase = RenderPhase.CANCELLED,
                                    fullLog = finalLog
                                )
                            }
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }

                        else -> {
                            if (outputFile.exists()) outputFile.delete()
                            RenderStateHolder.update {
                                it.copy(
                                    phase = RenderPhase.FAILED,
                                    fullLog = finalLog
                                )
                            }
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                },
                { log ->
                    logBuffer.append(log.message)
                },
                { stats ->
                    val ratio = (stats.time.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 0.99f)
                    RenderStateHolder.update {
                        if (it.phase == RenderPhase.RUNNING) it.copy(progress = ratio) else it
                    }
                    val pct = (ratio * 100).toInt()
                    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    manager.notify(
                        NOTIFICATION_ID,
                        buildProgressNotification(progressPercent = pct, title = "Rendering ${project.title}")
                    )
                }
            )

            RenderStateHolder.activeSessionId = session.sessionId
        }
    }

    private fun sendReadyToReviewNotification(projectId: String, title: String) {
        ensureNotificationChannel()
        val reviewIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_REVIEW_PROJECT_ID, projectId)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            projectId.hashCode(),
            reviewIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, REVIEW_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Ready to review")
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(REVIEW_NOTIFICATION_BASE_ID + (projectId.hashCode() and 0x0FFF), notification)
    }

    private fun buildProgressNotification(progressPercent: Int, title: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RenderForegroundService::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(title)
            .setContentText("$progressPercent%")
            .setProgress(100, progressPercent, progressPercent == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Video rendering",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    REVIEW_CHANNEL_ID,
                    "Ready to review",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        const val ACTION_START = "com.director.app.action.START_RENDER"
        const val ACTION_CANCEL = "com.director.app.action.CANCEL_RENDER"
        const val EXTRA_PROJECT_ID = "extra_project_id"
        const val EXTRA_REVIEW_PROJECT_ID = "extra_review_project_id"
        private const val CHANNEL_ID = "director_render_channel"
        private const val REVIEW_CHANNEL_ID = "director_review_channel"
        private const val NOTIFICATION_ID = 4101
        private const val REVIEW_NOTIFICATION_BASE_ID = 5000

        fun start(context: Context, projectId: String) {
            val intent = Intent(context, RenderForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PROJECT_ID, projectId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancel(context: Context) {
            val intent = Intent(context, RenderForegroundService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }
}
