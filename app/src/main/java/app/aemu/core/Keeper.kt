package app.aemu.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import app.aemu.R
import app.aemu.ui.VmActivity
import app.aemu.ui.VmActivity2
import app.aemu.ui.VmActivity3
import app.aemu.ui.VmActivity4

/**
 * Foreground service of one VM slot process (:vm, :vm2, :vm3, :vm4). While it
 * lives Android does not unload the process with the firmware when the app is
 * backgrounded and does not throttle its CPU. Each slot has its own Keeper
 * subclass, notification id and pending intent, so up to four guests run at
 * the same time without overwriting each other. The service also carries the
 * stop request for closing a background tab: [requestStop] starts the slot's
 * Keeper with [STOP_VM] and the running VmActivity of that slot shuts its own
 * guest down; other slots are not touched.
 */
open class Keeper : Service() {
    open val slot: Int = 1

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val title = i?.getStringExtra("title") ?: "Android"
        val vmId = i?.getStringExtra("id") ?: ""
        runCatching { startForeground(ID_BASE + slot, note(this, title, slot, vmId)) }
        if (i?.action == STOP_VM) {
            val cb = onStopRequest
            if (cb != null && vmId.isNotEmpty()) cb(vmId)
            else { runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }; stopSelf() }
        } else if (i?.action == STOP) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CH = "vm"
        private const val ID_BASE = 100
        const val STOP = "app.aemu.KEEPER_STOP"
        const val STOP_VM = "app.aemu.KEEPER_STOP_VM"

        /** Set by the VmActivity living in this slot process; receives the device id to shut down. */
        @Volatile var onStopRequest: ((String) -> Unit)? = null

        fun keeperClass(slot: Int): Class<out Keeper> = when (slot) {
            2 -> Keeper2::class.java
            3 -> Keeper3::class.java
            4 -> Keeper4::class.java
            else -> Keeper::class.java
        }

        fun vmActivityClass(slot: Int): Class<out VmActivity> = when (slot) {
            2 -> VmActivity2::class.java
            3 -> VmActivity3::class.java
            4 -> VmActivity4::class.java
            else -> VmActivity::class.java
        }

        fun ensureChannel(ctx: Context) {
            runCatching {
                ctx.getSystemService(NotificationManager::class.java)
                    .createNotificationChannel(NotificationChannel(CH, ctx.getString(R.string.channel_vm), NotificationManager.IMPORTANCE_LOW))
            }
        }

        fun note(ctx: Context, title: String, slot: Int = 1, vmId: String = ""): Notification {
            ensureChannel(ctx)
            val openIntent = Intent(ctx, vmActivityClass(slot))
                .putExtra(VmActivity.EXTRA_ID, vmId)
                .putExtra(VmActivity.EXTRA_SLOT, slot)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val open = PendingIntent.getActivity(ctx, slot, openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return Notification.Builder(ctx, CH)
                .setContentTitle(ctx.getString(R.string.vm_running, title))
                .setContentText(ctx.getString(R.string.vm_running_hint))
                .setSmallIcon(R.drawable.ic_stat_vm)
                .setContentIntent(open)
                .setOngoing(true)
                .build()
        }

        fun hold(ctx: Context, title: String, slot: Int = 1, vmId: String = "") {
            runCatching {
                ctx.startForegroundService(Intent(ctx, keeperClass(slot))
                    .putExtra("title", title).putExtra("id", vmId))
            }
        }

        fun release(ctx: Context, slot: Int = 1) {
            runCatching { ctx.stopService(Intent(ctx, keeperClass(slot))) }
        }

        /** Asks the VM in [slot] to shut down (closing its tab). Other slots keep running. */
        fun requestStop(ctx: Context, slot: Int, vmId: String) {
            runCatching {
                ctx.startForegroundService(Intent(ctx, keeperClass(slot))
                    .setAction(STOP_VM).putExtra("id", vmId))
            }
        }
    }
}

class Keeper2 : Keeper() { override val slot: Int = 2 }
class Keeper3 : Keeper() { override val slot: Int = 3 }
class Keeper4 : Keeper() { override val slot: Int = 4 }
