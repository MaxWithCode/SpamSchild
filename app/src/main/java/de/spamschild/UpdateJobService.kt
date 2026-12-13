package de.spamschild

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent

class UpdateJobService : android.app.job.JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        val mode = Store(applicationContext).updateMode
        if (mode == 1) { remind(applicationContext); return false }
        if (mode == 2) return false
        Thread {
            try { Updater.run(applicationContext) } finally { jobFinished(params, false) }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    private fun remind(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("update", "Update-Erinnerung", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val pi = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(ctx, "update")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("SpamSchild")
            .setContentText("Zeit, die Spam-Liste zu aktualisieren. Tippen zum Öffnen.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(1, n)
    }

    companion object {
        private const val JOB_ID = 42

        /** Plant den Job gemäß Einstellungen neu (nach jeder Änderung aufrufen). */
        fun reschedule(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java)
            js.cancel(JOB_ID)
            val store = Store(ctx)
            if (store.updateMode == 2) return
            val hours = Store.INTERVAL_HOURS[store.intervalIdx]
            val net = if (store.updateMode == 0) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_NONE
            val job = JobInfo.Builder(JOB_ID, ComponentName(ctx, UpdateJobService::class.java))
                .setRequiredNetworkType(net)
                .setPeriodic(hours * 60L * 60L * 1000L)
                .setPersisted(true)
                .build()
            js.schedule(job)
        }

        fun ensureScheduled(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(JOB_ID) == null) reschedule(ctx)
        }
    }
}
