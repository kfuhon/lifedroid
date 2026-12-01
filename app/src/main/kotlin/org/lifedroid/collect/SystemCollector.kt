package org.lifedroid.collect

import android.app.ActivityManager
import android.os.StatFs
import android.os.SystemClock
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.log.Streams

class SystemCollector : Collector(Streams.SYSTEM) {

    override fun isEnabled(config: LifeDroidConfig) = config.collectors.system.enabled

    override fun intervalSeconds(config: LifeDroidConfig) = config.collectors.system.intervalSeconds

    override suspend fun poll(scope: CollectorScope) {
        val cfg = scope.config.collectors.system
        scope.emit(
            buildMap {
                if (cfg.includeStorage) {
                    val stat = StatFs(scope.context.filesDir.absolutePath)
                    put("storage_free", stat.availableBytes)
                    put("storage_total", stat.totalBytes)
                }
                if (cfg.includeMemory) {
                    val info = ActivityManager.MemoryInfo()
                    scope.context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
                    put("ram_avail", info.availMem)
                    put("ram_total", info.totalMem)
                }
                put("uptime", SystemClock.elapsedRealtime() / 1000)
            },
        )
    }
}
