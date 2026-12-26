package com.ytgrab.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache

class App : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Prefs.load(this)
        Engine.init(this)
        DownloadCenter.load(this)
        Origins.load(this, DownloadCenter.tasks.value)
        WatchHistory.load(this)
    }

    /** Thumbnails share the app's connections and are kept on disk, so lists fill in fast and stay filled. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(Http.client)
        .respectCacheHeaders(false)
        .crossfade(150)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("thumbs")).maxSizeBytes(100L * 1024 * 1024).build() }
        .build()
}
