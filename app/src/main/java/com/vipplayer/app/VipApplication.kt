package com.vipplayer.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.vipplayer.app.data.Net
import com.vipplayer.app.data.Store

class VipApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        com.vipplayer.app.data.Reports.init(this)
        Store.init(this)
        com.vipplayer.app.data.AppProxy.install()
        com.vipplayer.app.ui.Lang.init(this)
        com.vipplayer.app.data.Panel.init(this)
        com.vipplayer.app.ui.VipColors.load()
        com.vipplayer.app.background.Reminders.init(this)
        com.vipplayer.app.background.Recordings.init(this)
        com.vipplayer.app.background.Downloads.init(this)
    }

    /**
     * Logos and posters: decoded at display size, RGB565 to halve memory, a
     * big disk cache, and cache headers ignored (IPTV panels often send
     * "no-cache", which would re-download every logo on every scroll).
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient { Net.client }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("images"))
                .maxSizeBytes(300L * 1024 * 1024)
                .build()
        }
        .respectCacheHeaders(false)
        .allowRgb565(true)
        .crossfade(false)
        .build()
}
