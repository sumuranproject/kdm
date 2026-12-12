// SPDX-License-Identifier: GPL-3.0-or-later
package id.kdm.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.ServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

object Notifier {
    private const val CH_RUN = "xdm_running"
    private const val CH_DONE = "xdm_done"
    const val SUMMARY_ID = 1

    fun nid(id: Long): Int = (id and 0x3fffffffL).toInt() + 1000

    fun init(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_RUN, "Unduhan berjalan", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "Unduhan selesai", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun flags() = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        flags()
    )

    private fun openFile(ctx: Context, id: Long, uri: String): PendingIntent {
        val u = Uri.parse(uri)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(u, ctx.contentResolver.getType(u) ?: "*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(ctx, nid(id), i, flags())
    }

    private fun action(ctx: Context, id: Long, label: String): NotificationCompat.Action {
        val pi = PendingIntent.getBroadcast(
            ctx, nid(id), Intent(ctx, NotifActionReceiver::class.java).putExtra("id", id), flags()
        )
        return NotificationCompat.Action.Builder(0, label, pi).build()
    }

    fun show(ctx: Context, item: Item) {
        if (!canPost(ctx)) return
        val done = item.status == "Selesai"
        val failed = item.status.startsWith("Gagal")
        val b = NotificationCompat.Builder(ctx, if (done || failed) CH_DONE else CH_RUN)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(item.name)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ctx))
        when {
            done -> {
                b.setContentText(if (item.size > 0) "Unduhan selesai, ${Fmt.size(item.size)}" else "Unduhan selesai")
                    .setAutoCancel(true)
                item.uri?.let { b.setContentIntent(openFile(ctx, item.id, it)) }
            }
            failed -> b.setContentText(item.status).setAutoCancel(true).addAction(action(ctx, item.id, "Coba lagi"))
            !item.running -> b.setContentText("${item.status}, ${item.percent}%")
                .setProgress(100, item.percent, false)
                .addAction(action(ctx, item.id, "Lanjutkan"))
            else -> b.setContentText("${item.percent}%, ${Fmt.speed(item.speed)}")
                .setProgress(100, item.percent, item.percent == 0)
                .setOngoing(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .addAction(action(ctx, item.id, "Jeda"))
        }
        try { NotificationManagerCompat.from(ctx).notify(nid(item.id), b.build()) } catch (e: SecurityException) {}
    }

    fun cancel(ctx: Context, id: Long) {
        try { NotificationManagerCompat.from(ctx).cancel(nid(id)) } catch (e: SecurityException) {}
    }

    fun summary(ctx: Context, count: Int, speed: Float): Notification =
        NotificationCompat.Builder(ctx, CH_RUN)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("XDM")
            .setContentText("$count unduhan berjalan, ${Fmt.speed(speed)}")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ctx))
            .build()

    fun postSummary(ctx: Context, count: Int, speed: Float) {
        if (!canPost(ctx)) return
        try { NotificationManagerCompat.from(ctx).notify(SUMMARY_ID, summary(ctx, count, speed)) } catch (e: SecurityException) {}
    }
}

/** Menjaga proses tetap hidup selama ada unduhan berjalan. */
class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Notifier.init(this)
        val e = Engine.get(this)
        try {
            ServiceCompat.startForeground(
                this, Notifier.SUMMARY_ID, Notifier.summary(this, e.activeCount(), e.totalSpeed()),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } catch (ex: Exception) {
            stopSelf()
        }
        return START_NOT_STICKY
    }
}

/** Tombol Jeda / Lanjutkan / Coba lagi di notifikasi. */
class NotifActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Engine.get(context).toggleById(intent.getLongExtra("id", 0L))
    }
}
