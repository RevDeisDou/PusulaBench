package dev.pusula.bench

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import java.io.File
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider

data class LiveSample(val appPercent: Double?, val usage: List<Double?>, val mhz: List<Int?>, val power: PowerStats? = null)

private fun cpuStats() = runCatching {
    File("/proc/stat").useLines { lines ->
        lines.drop(1).takeWhile { it.startsWith("cpu") }.take(64).joinToString("\n")
    }
}.getOrDefault("")

// rikka.shizuku:api requires API 24 (java.util.function.Predicate).
// On Android 6.0 (API 23), /proc/stat is readable directly, so skip Shizuku init.
class ShizukuCompatProvider : ShizukuProvider() {
    override fun onCreate(): Boolean =
        if (Build.VERSION.SDK_INT >= 24) super.onCreate() else true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? =
        if (Build.VERSION.SDK_INT >= 24) super.call(method, arg, extras) else null
}

@Keep
class CpuReader : ICpuReader.Stub() {
    override fun sample() = cpuStats()
    override fun destroy() = kotlin.system.exitProcess(0)
}

internal class Monitoring(context: Context, status: (String) -> Unit) {
    private val bridge: ShizukuBridge? =
        if (Build.VERSION.SDK_INT >= 24) ShizukuBridge(context, status) else null

    init {
        if (bridge == null) status("Doğrudan izleme")
    }

    fun connect() {
        if (Build.VERSION.SDK_INT >= 24) bridge?.connect()
    }

    fun stats() =
        (if (Build.VERSION.SDK_INT >= 24) bridge?.stats() else null) ?: cpuStats()

    fun close() {
        if (Build.VERSION.SDK_INT >= 24) bridge?.close()
    }
}

@RequiresApi(24)
private class ShizukuBridge(context: Context, private val status: (String) -> Unit) {
    private val args = Shizuku.UserServiceArgs(ComponentName(context, CpuReader::class.java))
        .daemon(false).processNameSuffix("cpu_reader").version(BuildConfig.VERSION_CODE)
    @Volatile private var reader: ICpuReader? = null
    private var bound = false
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (!bound) return
            reader = ICpuReader.Stub.asInterface(service)
            status("Shizuku etkin")
        }
        override fun onServiceDisconnected(name: ComponentName) = reset()
    }
    private fun reset() {
        bound = false
        reader = null
        status("Shizuku bağlantısı kesildi")
    }
    private val permission = Shizuku.OnRequestPermissionResultListener { code, grant ->
        if (code == 27) {
            if (grant == PackageManager.PERMISSION_GRANTED) connect()
            else status("Shizuku izni verilmedi")
        }
    }
    private val dead = Shizuku.OnBinderDeadListener { reset() }
    private val ready = Shizuku.OnBinderReceivedListener {
        if (runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false))
            connect()
    }
    init {
        Shizuku.addRequestPermissionResultListener(permission)
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addBinderReceivedListenerSticky(ready)
    }
    fun connect() {
        if (bound) return
        runCatching {
            when {
                !Shizuku.pingBinder() -> status("Önce Shizuku’yu başlatın")
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ->
                    Shizuku.requestPermission(27)
                else -> {
                    bound = true
                    status("Shizuku bağlanıyor")
                    Shizuku.bindUserService(args, connection)
                }
            }
        }.onFailure { reset() }
    }
    fun stats() = runCatching { reader?.sample() }.getOrNull()
    fun close() {
        Shizuku.removeBinderReceivedListener(ready)
        Shizuku.removeBinderDeadListener(dead)
        Shizuku.removeRequestPermissionResultListener(permission)
        if (bound) runCatching { Shizuku.unbindUserService(args, connection, true) }
        bound = false
        reader = null
    }
}

internal class Sampler(private val count: Int) {
    private val whitespace = Regex("\\s+")
    private var previous = emptyMap<Int, Pair<Long,Long>>()
    private var last = 0L
    private var cpu = 0L
    private val paths = List(count) { File("/sys/devices/system/cpu/cpu$it/cpufreq/scaling_cur_freq") }
    fun sample(stats: String) = update(SystemClock.elapsedRealtime(), Process.getElapsedCpuTime(), stats,
        paths.map { runCatching { it.readText().trim().toInt()/1000 }.getOrNull()?.takeIf { it > 0 } })

    fun update(now: Long, used: Long, stats: String, mhz: List<Int?>): LiveSample {
        val app = if (last == 0L || now <= last) null else
            (100.0 * (used-cpu) / (now-last) / count).coerceIn(0.0,100.0)
        last = now
        cpu = used
        val next = stats.lineSequence().mapNotNull { line ->
            val fields = line.trim().split(whitespace)
            val id = fields.first().removePrefix("cpu").toIntOrNull() ?: return@mapNotNull null
            val values = fields.drop(1).take(8).mapNotNull { it.toLongOrNull() }
            if (values.size < 5) return@mapNotNull null
            id to (values.sum() to (values[3]+values[4]))
        }.toMap()
        val usage = List(count) { id ->
            val a = previous[id] ?: return@List null
            val b = next[id] ?: return@List null
            val total = b.first-a.first
            val idle = b.second-a.second
            if (total > 0 && idle in 0..total) 100.0*(total-idle)/total else null
        }
        previous = next
        return LiveSample(app, usage, mhz)
    }
}
