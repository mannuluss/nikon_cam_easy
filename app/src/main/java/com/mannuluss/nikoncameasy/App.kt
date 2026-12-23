package com.mannuluss.nikoncameasy

import android.app.Application
import android.content.Context
import com.mannuluss.nikoncameasy.camera.CameraManager
import com.mannuluss.nikoncameasy.data.Settings
import com.mannuluss.nikoncameasy.log.AppLog
import com.mannuluss.nikoncameasy.storage.DownloadIndex
import com.mannuluss.nikoncameasy.storage.LocalLibrary
import com.mannuluss.nikoncameasy.storage.MediaSaver
import com.mannuluss.nikoncameasy.storage.ThumbCache

class AppContainer(ctx: Context) {
    val settings = Settings(ctx)
    val downloadIndex = DownloadIndex(ctx)
    val thumbCache = ThumbCache(ctx)
    val localLibrary = LocalLibrary(ctx)
    val mediaSaver = MediaSaver(ctx, settings)
    val camera = CameraManager(ctx, settings, thumbCache)
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(filesDir)
        container = AppContainer(applicationContext)
        AppLog.i("App", "Aplicación iniciada")
    }

    companion object {
        lateinit var container: AppContainer
            private set
    }
}
