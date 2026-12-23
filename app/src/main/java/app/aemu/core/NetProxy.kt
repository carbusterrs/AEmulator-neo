package app.aemu.core

import android.content.Context

/**
 * Сетевые помощники гостя. Сеть у гостя работает напрямую (qemu передаёт сокеты в ядро телефона),
 * а прокси нужны для старых браузеров: HTTP-прокси и TLS-мост с современными шифрами.
 */
class NetProxy(private val ctx: Context, private val paths: VmPaths, private val log: (String) -> Unit) {
    private var tls: TlsBridge? = null
    private var capsule: TimeCapsuleProxy? = null

    fun start(): GuestRunner.NetConfig {
        val t = TlsBridge(ctx, paths, log)
        val port = t.start()
        tls = t
        return GuestRunner.NetConfig(https443 = port)
    }

    /** Time Capsule: the guest's HTTP (port 80) is answered from Wayback Machine snapshots near [date]. */
    fun startTimeCapsule(date: String): GuestRunner.NetConfig {
        val c = TimeCapsuleProxy(TimeCapsule.sanitizeDate(date), log)
        val port = c.start()
        capsule = c
        return GuestRunner.NetConfig(http80 = port)
    }

    fun stop() {
        tls?.stop()
        tls = null
        capsule?.stop()
        capsule = null
    }
}
